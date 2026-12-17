package it.milanpartite.next

import android.Manifest
import android.app.*
import android.appwidget.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.*
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

object Notifications{
    const val LIVE=4201
    fun channels(c:Context){
        val n=c.getSystemService(NotificationManager::class.java)
        n.createNotificationChannels(listOf(
            NotificationChannel("live","Partita in diretta",NotificationManager.IMPORTANCE_DEFAULT).apply{setSound(null,null);enableVibration(false)},
            NotificationChannel("events","Gol e fine partita",NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel("reminders","Promemoria",NotificationManager.IMPORTANCE_DEFAULT)))
    }
    fun open(c:Context)=PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun allowed(c:Context)=Build.VERSION.SDK_INT<33||ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
    fun ongoing(c:Context,m:Match?,stale:Boolean=false):Notification{
        val hidden=Store(c).noSpoiler
        val title=if(hidden)"Milan Partite · No Spoiler" else if(m!=null)"${m.home} ${m.score} ${m.away}" else "Monitoraggio partita"
        val body=if(hidden)"Risultato nascosto" else if(stale)"Connessione assente · ultimo dato noto" else if(m!=null)"${m.competition} · ${m.minute?.let{"$it'"}?:m.status}" else "In attesa del calcio d'inizio"
        val b=NotificationCompat.Builder(c,"live").setSmallIcon(R.drawable.ic_milan_notification).setContentTitle(title).setContentText(body)
            .setColor(android.graphics.Color.rgb(238,51,70)).setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false).setContentIntent(open(c))
            .setVisibility(if(hidden)NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0,"Termina",PendingIntent.getService(c,9,Intent(c,MatchPollService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE))
        if(m?.live==true&&!hidden&&!stale&&Build.VERSION.SDK_INT>=36){
            val h=m.homeGoals;val a=m.awayGoals
            val short=if(h!=null&&a!=null){
                if(sameTeam(m.home,"AC Milan"))"MIL $h-$a" else if(sameTeam(m.away,"AC Milan"))"MIL $a-$h" else "$h-$a"
            }else "LIVE"
            b.setRequestPromotedOngoing(true).setShortCriticalText(short.take(12))
        }
        return b.build()
    }
    fun text(m:Match,c:Change)=when(c){Change.GOAL->"⚽ Gol · ${m.home} ${m.score} ${m.away}";Change.CORRECTION->"Risultato rettificato · ${m.home} ${m.score} ${m.away}";Change.FINAL->"Fine partita · ${m.home} ${m.score} ${m.away}"}+(m.minute?.let{" · $it'"}?:"")
    fun event(c:Context,m:Match,change:Change){
        if(!allowed(c)||Store(c).noSpoiler)return
        channels(c)
        val title=when(change){Change.GOAL->"Gol!";Change.CORRECTION->"Risultato rettificato";Change.FINAL->"Fine partita"}
        val id=("${m.home}:${m.away}:${m.kickoff}:${m.score}:$change").hashCode()
        c.getSystemService(NotificationManager::class.java).notify(id,NotificationCompat.Builder(c,"events").setSmallIcon(R.drawable.ic_milan_notification).setColor(android.graphics.Color.rgb(238,51,70)).setContentTitle(title).setContentText(text(m,change)).setStyle(NotificationCompat.BigTextStyle().bigText(text(m,change))).setContentIntent(open(c)).setAutoCancel(true).build())
    }
    fun reminder(c:Context,title:String){
        if(!allowed(c)||!Store(c).reminderEnabled)return
        channels(c)
        c.getSystemService(NotificationManager::class.java).notify(4202,NotificationCompat.Builder(c,"reminders").setSmallIcon(R.drawable.ic_milan_notification).setContentTitle("Il Milan sta per giocare").setContentText(title).setContentIntent(open(c)).setAutoCancel(true).build())
    }
}
class MatchPollService:Service(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var job:Job?=null
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="STOP"){stopSelf();return START_NOT_STICKY}
        Notifications.channels(this)
        ServiceCompat.startForeground(this,Notifications.LIVE,Notifications.ongoing(this,Store(this).snapshot.active),if(Build.VERSION.SDK_INT>=29)ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if(job?.isActive!=true)job=scope.launch{
            val start=System.currentTimeMillis();var tracked=Store(this@MatchPollService).snapshot.active
            while(isActive&&System.currentTimeMillis()-start<5*3600000){
                val s=Repository.refresh(this@MatchPollService,fast=true)
                if(tracked!=null&&s.matches.any{equivalent(it,tracked!!)&&it.finished}){stopSelf();break}
                tracked=s.active?:tracked
                val notification=Notifications.ongoing(this@MatchPollService,s.active,s.stale)
                getSystemService(NotificationManager::class.java).notify(Notifications.LIVE,notification)
                // No continuous polling outside a plausible match window.
                val next=s.next
                if(s.active==null&&(next==null||next.kickoff>System.currentTimeMillis()+30*60000)&&tracked==null){stopSelf();break}
                delay(refreshSeconds(s.remaining,s.active?.status?:"WAITING")*1000)
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int){stopSelf()}
    override fun onDestroy(){scope.cancel();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
object Reminder{
    private fun pending(c:Context,m:Match?=null):PendingIntent {
        val i=Intent(c,ReminderReceiver::class.java)
        if(m!=null){i.putExtra("title","${m.home} – ${m.away}");i.putExtra("kickoff",m.kickoff)}
        return PendingIntent.getBroadcast(c,31,i,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    fun schedule(c:Context,m:Match?){
        val manager=c.getSystemService(AlarmManager::class.java);manager.cancel(pending(c))
        val s=Store(c)
        if(!s.reminderEnabled||m==null)return
        val time=m.kickoff-s.reminder*60000L
        if(time<=System.currentTimeMillis())return
        val p=pending(c,m)
        try{
            if(Build.VERSION.SDK_INT<31||manager.canScheduleExactAlarms())manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,p)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,p)
        }catch(_:SecurityException){manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,p)}
    }
}
class ReminderReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){
        val kickoff=i.getLongExtra("kickoff",0L)
        if(kickoff>System.currentTimeMillis())Notifications.reminder(c,i.getStringExtra("title")?:"Prossima partita")
    }
}
class BootReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){Reminder.schedule(c,Store(c).snapshot.next);SyncWorker.schedule(c)}
}
class SyncWorker(c:Context,p:WorkerParameters):CoroutineWorker(c,p){
    override suspend fun doWork():Result{
        val s=Repository.refresh(applicationContext)
        return if(s.stale&&s.matches.isNotEmpty())Result.retry() else Result.success()
    }
    companion object{
        fun schedule(c:Context){
            val req=PeriodicWorkRequestBuilder<SyncWorker>(30,TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("milan-refresh",ExistingPeriodicWorkPolicy.KEEP,req)
        }
    }
}
class MatchWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,manager:AppWidgetManager,ids:IntArray){refresh(c)}
    companion object{
        fun refresh(c:Context){
            val manager=AppWidgetManager.getInstance(c)
            val ids=manager.getAppWidgetIds(ComponentName(c,MatchWidget::class.java))
            val store=Store(c);val snap=store.snapshot;val m=snap.active?:snap.next?:snap.recent
            for(id in ids){
                val views=RemoteViews(c.packageName,R.layout.match_widget)
                views.setTextViewText(R.id.widget_title,when{m==null->"Nessuna partita";store.noSpoiler->"${m.home} – ${m.away}";m.live||m.finished->"${m.home} ${m.score} ${m.away}";else->"${m.home} – ${m.away}"})
                views.setTextViewText(R.id.widget_status,when{store.noSpoiler->"NO SPOILER";m?.live==true->m.minute?.let{"LIVE · $it’"}?:"LIVE";m?.finished==true->"FINALE";m?.scheduled==true->"PROSSIMA";else->"PARTITE"})
                views.setTextColor(R.id.widget_status,android.graphics.Color.parseColor(if(m?.live==true&&!store.noSpoiler)"#FF3650" else "#F0B56D"))
                views.setTextViewText(R.id.widget_detail,when{store.noSpoiler->"Apri l'app per i dettagli";m==null->"Configura una fonte dati";m.live->m.competition;else->"${m.competition} · ${formatDate(m.kickoff)}"})
                views.setOnClickPendingIntent(R.id.widget_root,Notifications.open(c));manager.updateAppWidget(id,views)
            }
        }
    }
}
