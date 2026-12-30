package it.milanpartite.next

import android.content.Context
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Main-thread controller, independent of an Activity's composition. Download completion only
 * changes state to READY; Android installation can be launched solely by requestInstall(). */
internal object UpdateSession {
    data class Snapshot(val update:AppUpdate?=null,val transfer:UpdateTransfer=UpdateTransfer())
    private val mutable=MutableStateFlow(Snapshot())
    val state=mutable.asStateFlow()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var staged:AppUpdates.StagedApk?=null
    private var operation:Job?=null
    private fun message(e:Exception,fallback:String)=if(e is ApiFailure||e is UpdateOfficialUnconfirmed)e.message?.takeIf{it.isNotBlank()}?:fallback else fallback
    fun download(context:Context,u:AppUpdate){
        val current=mutable.value.transfer
        if(current.busy||current.canInstall(u.identity))return
        val next=current.start(u.identity);val generation=next.generation
        mutable.value=Snapshot(u,next)
        if(!UpdateMonitor.confirmed(context,u)){
            mutable.value=Snapshot(u,next.fail(generation,"Disponibilità da verificare. Controlla gli aggiornamenti e riprova."));return
        }
        staged?.discard();staged=null
        val app=context.applicationContext
        operation=scope.launch{
            // Keep a reference even if cancellation arrives after IO produced the file but
            // before the dispatcher resumes the main-thread continuation.
            var produced:AppUpdates.StagedApk?=null;var accepted=false
            try{
                withContext(Dispatchers.IO){
                    val coroutine=currentCoroutineContext()
                    produced=AppUpdates.download(app,u,{coroutine.ensureActive()}){percent->
                        scope.launch{
                            val old=mutable.value
                            if(old.update?.identity==u.identity&&old.transfer.generation==generation)
                                mutable.value=old.copy(transfer=old.transfer.advance(generation,percent))
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                val old=mutable.value
                if(old.update?.identity==u.identity&&old.transfer.generation==generation&&old.transfer.stage==UpdateTransferStage.DOWNLOADING){
                    staged=produced?:throw ApiFailure(500,"Download non completato")
                    accepted=true;mutable.value=old.copy(transfer=old.transfer.ready(generation))
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                val old=mutable.value
                if(old.update?.identity==u.identity)mutable.value=old.copy(transfer=old.transfer.fail(generation,message(e,"Download non riuscito. Riprova.")))
            }finally{if(!accepted)produced?.discard()}
        }
    }
    fun cancelOrDiscard(u:AppUpdate){
        val old=mutable.value
        if(old.update?.identity!=u.identity||(old.transfer.stage==UpdateTransferStage.INSTALLING||old.transfer.stage==UpdateTransferStage.HANDOFF))return
        mutable.value=Snapshot(transfer=old.transfer.cancel())
        operation?.cancel();operation=null;staged?.discard();staged=null
    }
    fun installerReturned(){
        val old=mutable.value
        mutable.value=old.copy(transfer=old.transfer.installerReturned())
    }
    fun requestInstall(activity:MainActivity,u:AppUpdate,notify:(String)->Unit){
        val old=mutable.value;val file=staged?:return
        if(!old.transfer.canInstall(u.identity)||file.update.identity!=u.identity)return
        if(!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
        if(!UpdateMonitor.confirmed(activity,u)){
            notify("Versione da verificare di nuovo. Controlla gli aggiornamenti prima di installare.");return
        }
        if(!activity.packageManager.canRequestPackageInstalls()){
            runCatching{activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,android.net.Uri.parse("package:${activity.packageName}")))}
                .onSuccess{notify("Consenti l’installazione da Milan Partite, poi premi di nuovo Installa aggiornamento.")}
                .onFailure{notify("Impostazioni installazione non disponibili")}
            return
        }
        val next=old.transfer.installing();mutable.value=old.copy(transfer=next)
        val generation=next.generation;val app=activity.applicationContext;val foregroundEpoch=activity.updateForegroundEpoch
        operation=scope.launch{
            try{
                val authorization=withContext(Dispatchers.IO){val coroutine=currentCoroutineContext();AppUpdates.prepareInstall(app,file,u,foregroundEpoch){coroutine.ensureActive()}}
                val now=mutable.value
                if(now.update?.identity!=u.identity||now.transfer.generation!=generation||now.transfer.stage!=UpdateTransferStage.INSTALLING)return@launch
                // No delayed installer after rotation/background. Another explicit click is necessary.
                if(activity.updateForegroundEpoch!=foregroundEpoch||!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)||activity.isFinishing||activity.isDestroyed||!UpdateMonitor.confirmed(app,u)){
                    mutable.value=now.copy(transfer=now.transfer.returnToReady());return@launch
                }
                // Keep the URI and file alive, and block duplicate install, until Android's
                // ActivityResult callback actually returns; a pause/resume alone is not enough.
                mutable.value=now.copy(transfer=now.transfer.handoff())
                AppUpdates.launchInstaller(activity,file,u,authorization,true,activity.updateForegroundEpoch,activity::launchUpdateInstaller)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                val now=mutable.value
                if(now.update?.identity==u.identity&&now.transfer.generation==generation){
                    if(e is UpdateOfficialUnconfirmed)UpdateMonitor.invalidateCandidate(app,u)
                    staged?.discard();staged=null
                    mutable.value=now.copy(transfer=now.transfer.fail(generation,message(e,"Verifica finale o installazione non riuscita. Controlla di nuovo.")))
                }
            }
        }
    }
}
