package it.milanpartite.next

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** GitHub checks are independent of the football provider quota. Never downloads/install automatically. */
object UpdateMonitor {
    private const val CHANNEL="app_updates"
    private const val NOTIFICATION=4203
    private val lock=Mutex()
    private val notificationLock=Any()
    private fun prefs(c:Context)=c.applicationContext.getSharedPreferences("milan_update_state",Context.MODE_PRIVATE)
    fun enabled(c:Context)=prefs(c).getBoolean("automatic",true)
    fun setEnabled(c:Context,enabled:Boolean):Unit=synchronized(notificationLock){
        prefs(c).edit().putBoolean("automatic",enabled).apply()
        if(!enabled)c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
    }
    private fun view(c:Context)=updatePreferenceView(prefs(c).all,System.currentTimeMillis(),BuildConfig.VERSION_CODE,BuildConfig.APPLICATION_ID.endsWith(".test"))
    fun lastSuccess(c:Context)=view(c).lastSuccess
    fun fresh(c:Context)=view(c).fresh
    fun allowsAutomatic(c:Context,u:AppUpdate)=view(c).allowsAutomatic(u,System.currentTimeMillis())
    fun skip(c:Context,u:AppUpdate)=synchronized(notificationLock){
        prefs(c).edit().putLong("skipped_code",u.code).apply()
        c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
    }
    fun later(c:Context,u:AppUpdate)=synchronized(notificationLock){
        prefs(c).edit().putLong("snoozed_code",u.code).putLong("snoozed_until",System.currentTimeMillis()+UPDATE_SNOOZE_MS).apply()
        c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
    }
    fun cached(c:Context):AppUpdate?=view(c).update
    fun confirmed(c:Context,u:AppUpdate)=view(c).update?.identity==u.identity
    private fun cancelNotice(c:Context)=synchronized(notificationLock){c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)}
    /** A failed explicit install verification cannot leave the same cached release eligible.
     * Do not invalidate a different candidate that a concurrent check has just confirmed. */
    fun invalidateCandidate(c:Context,u:AppUpdate):Unit=synchronized(notificationLock){
        val raw=prefs(c).all["available"] as? String
        val cached=runCatching{raw?.let{UpdateCatalog.fromCache(JSONObject(it),BuildConfig.VERSION_CODE.toLong(),BuildConfig.APPLICATION_ID.endsWith(".test"))}}.getOrNull()
        if(cached?.identity==u.identity){
            prefs(c).edit().putBoolean("check_invalid",true).apply()
            c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
        }
    }
    suspend fun check(c:Context,force:Boolean=false):AppUpdate?=withContext(Dispatchers.IO){
        lock.withLock{
            val p=prefs(c);val now=System.currentTimeMillis();val before=view(c)
            if(!force&&!before.enabled)return@withLock before.update
            if(!force&&before.checkedBuild==BuildConfig.VERSION_CODE&&(before.fresh||now-before.lastAttempt in 0L until 15*60000L)){
                val saved=before.update
                if(saved!=null)notifyNew(c,saved) else cancelNotice(c)
                return@withLock saved
            }
            val attempt=p.edit().putInt("checked_build",BuildConfig.VERSION_CODE).putLong("last_attempt",now)
            // While a check is in flight or failed, do not treat an old cache as confirmed.
            attempt.putBoolean("check_invalid",true)
            synchronized(notificationLock){attempt.apply()}
            val found=try{AppUpdates.check()}catch(e:Exception){cancelNotice(c);throw e}
            synchronized(notificationLock){
                val e=p.edit().putLong("last_success",System.currentTimeMillis()).putBoolean("check_invalid",false)
                if(found==null)e.remove("available")
                else e.putString("available",found.json().toString())
                e.apply()
            }
            if(found==null)cancelNotice(c)
            else if(!force&&enabled(c))notifyNew(c,found)
            found
        }
    }
    private fun notifyNew(c:Context,u:AppUpdate)=synchronized(notificationLock){
        val confirmed=view(c)
        if(!confirmed.allowsAutomatic(u,System.currentTimeMillis())||!Notifications.allowed(c))return@synchronized
        val p=prefs(c)
        if(confirmed.notifiedCode>=u.code)return@synchronized
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Aggiornamenti app",NotificationManager.IMPORTANCE_DEFAULT))
        if(manager.getNotificationChannel(CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE)return@synchronized
        val intent=Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("milan_target","updates")
        val pending=PendingIntent.getActivity(c,43,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(NOTIFICATION,NotificationCompat.Builder(c,CHANNEL)
            .setSmallIcon(R.drawable.ic_diavolo_notification).setContentTitle("Milan Partite · Nuova versione ${u.displayVersion} disponibile").setSubText("Milan Partite")
            .setContentText("Apri per verificare e installare l'aggiornamento.").setContentIntent(pending)
            .setAutoCancel(true).setColor(android.graphics.Color.rgb(238,51,70)).build())
        p.edit().putLong("notified_code",u.code).apply()
    }
}
class UpdateWorker(c:Context,p:WorkerParameters):CoroutineWorker(c,p){
    override suspend fun doWork():Result{
        if(!UpdateMonitor.enabled(applicationContext))return Result.success()
        return try{UpdateMonitor.check(applicationContext);Result.success()}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Result.retry()}
    }
    companion object{
        private const val NAME="milan-app-update-check"
        fun schedule(c:Context){
            if(!UpdateMonitor.enabled(c))return
            val work=PeriodicWorkRequestBuilder<UpdateWorker>(6,TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork(NAME,ExistingPeriodicWorkPolicy.KEEP,work)
        }
        fun cancel(c:Context){WorkManager.getInstance(c).cancelUniqueWork(NAME)}
    }
}
