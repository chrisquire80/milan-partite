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
    fun lastSuccess(c:Context)=prefs(c).getLong("last_success",0)
    fun fresh(c:Context):Boolean{
        val p=prefs(c)
        if(p.getBoolean("check_invalid",false)||!freshUpdateCheck(System.currentTimeMillis(),lastSuccess(c),p.getLong("last_attempt",0),p.getInt("checked_build",0),BuildConfig.VERSION_CODE))return false
        val raw=p.getString("available",null)?:return true
        return runCatching{UpdateCatalog.fromCache(JSONObject(raw),BuildConfig.VERSION_CODE.toLong(),BuildConfig.APPLICATION_ID.endsWith(".test"))!=null}.getOrDefault(false)
    }
    private fun dismissals(c:Context):UpdateDismissals{
        val p=prefs(c)
        return UpdateDismissals(p.getLong("skipped_code",0),p.getLong("snoozed_code",0),p.getLong("snoozed_until",0))
    }
    fun allowsAutomatic(c:Context,u:AppUpdate)=enabled(c)&&confirmed(c,u)&&dismissals(c).allows(u.code,System.currentTimeMillis(),false)
    fun skip(c:Context,u:AppUpdate)=synchronized(notificationLock){
        prefs(c).edit().putLong("skipped_code",u.code).apply()
        c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
    }
    fun later(c:Context,u:AppUpdate)=synchronized(notificationLock){
        prefs(c).edit().putLong("snoozed_code",u.code).putLong("snoozed_until",System.currentTimeMillis()+UPDATE_SNOOZE_MS).apply()
        c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
    }
    fun cached(c:Context):AppUpdate?=runCatching{
        if(!fresh(c))return null
        val raw=prefs(c).getString("available",null)?:return null
        UpdateCatalog.fromCache(JSONObject(raw),BuildConfig.VERSION_CODE.toLong(),BuildConfig.APPLICATION_ID.endsWith(".test"))
    }.getOrNull()
    fun confirmed(c:Context,u:AppUpdate)=cached(c)?.identity==u.identity
    suspend fun check(c:Context,force:Boolean=false):AppUpdate?=withContext(Dispatchers.IO){
        lock.withLock{
            val p=prefs(c);val now=System.currentTimeMillis()
            if(!force&&!enabled(c))return@withLock cached(c)
            if(!force&&p.getInt("checked_build",0)==BuildConfig.VERSION_CODE&&(fresh(c)||now-p.getLong("last_attempt",0) in 0L until 15*60000L)){
                val saved=cached(c)
                if(saved!=null)notifyNew(c,saved)
                return@withLock saved
            }
            val attempt=p.edit().putInt("checked_build",BuildConfig.VERSION_CODE).putLong("last_attempt",now)
            // While a check is in flight or failed, do not treat an old cache as confirmed.
            attempt.putBoolean("check_invalid",true)
            attempt.apply()
            val found=AppUpdates.check()
            val e=p.edit().putLong("last_success",System.currentTimeMillis()).putBoolean("check_invalid",false)
            if(found==null)e.remove("available")
            else e.putString("available",found.json().toString())
            e.apply()
            if(found==null)c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
            else if(!force&&enabled(c))notifyNew(c,found)
            found
        }
    }
    private fun notifyNew(c:Context,u:AppUpdate)=synchronized(notificationLock){
        if(!allowsAutomatic(c,u)||!confirmed(c,u)||!Notifications.allowed(c))return@synchronized
        val p=prefs(c)
        if(p.getLong("notified_code",0)>=u.code)return@synchronized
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
