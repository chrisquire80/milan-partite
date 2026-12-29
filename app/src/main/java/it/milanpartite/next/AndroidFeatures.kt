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
            NotificationChannel("reminders","Promemoria",NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel("matchday","Match Day · formazioni e calcio d\'inizio",NotificationManager.IMPORTANCE_DEFAULT)))
        val old=n.getNotificationChannel("events")
        for((id,title,importance) in listOf(
                Triple("goal_popup","Gol · avviso flottante",NotificationManager.IMPORTANCE_HIGH),
                Triple("goal_normal","Gol · notifica normale",NotificationManager.IMPORTANCE_DEFAULT))){
            if(n.getNotificationChannel(id)==null)n.createNotificationChannel(NotificationChannel(id,title,minOf(importance,old.importance)).apply{
                setSound(old.sound,old.audioAttributes);enableVibration(old.shouldVibrate())
            })
        }
    }
    fun open(c:Context,m:Match?=null):PendingIntent {
        val intent=Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if(m!=null){intent.putExtra("milan_target","match:${m.id}");intent.data=android.net.Uri.Builder().scheme("milanpartite").authority("match").appendPath(m.source).appendPath(m.id).build()}
        return PendingIntent.getActivity(c,m?.let{("notification:${it.source}:${it.id}").hashCode()}?:0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    private fun publicVersion(c:Context,channel:String)=NotificationCompat.Builder(c,channel)
        .setSmallIcon(R.drawable.ic_diavolo_notification).setContentTitle("Milan Partite")
        .setContentText("Apri l'app per i dettagli").setSilent(true).build()
    fun allowed(c:Context)=Build.VERSION.SDK_INT<33||ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
    fun canPromote(c:Context)=Build.VERSION.SDK_INT>=36&&c.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
    fun ongoing(c:Context,snapshot:Snapshot):Notification{
        val store=Store(c);val m=snapshot.active
        val hidden=store.noSpoiler
        val surface=liveSurface(snapshot,m,System.currentTimeMillis(),hidden,store.lockScreenScore,canPromote(c))
        val stop=PendingIntent.getService(c,9,Intent(c,MatchPollService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE)
        val b=NotificationCompat.Builder(c,"live").setSmallIcon(R.drawable.ic_diavolo_notification)
            .setContentTitle(surface.title).setSubText("Milan Partite").setContentText(surface.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(surface.body))
            .setColor(android.graphics.Color.rgb(238,51,70)).setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false).setContentIntent(open(c,if(hidden)null else m))
            .setVisibility(if(hidden)NotificationCompat.VISIBILITY_SECRET else if(surface.publicScore)NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0,"Rimuovi diretta",stop).setDeleteIntent(stop)
        if(!surface.publicScore)b.setPublicVersion(publicVersion(c,"live"))
        if(Build.VERSION.SDK_INT>=36&&surface.progress!=null){
            b.setStyle(NotificationCompat.ProgressStyle()
                .setProgressSegments(listOf(
                    NotificationCompat.ProgressStyle.Segment(45).setColor(android.graphics.Color.rgb(238,51,70)),
                    NotificationCompat.ProgressStyle.Segment(45).setColor(android.graphics.Color.rgb(238,51,70))))
                .setProgressPoints(listOf(NotificationCompat.ProgressStyle.Point(45)))
                .setProgress(surface.progress))
        }
        if(surface.publicScore&&m!=null&&!widgetLiveIsStale(snapshot,m,System.currentTimeMillis())){
            liveCrestPair(m)?.let{b.setLargeIcon(it)}
        }
        if(!hidden&&m!=null)b.addAction(0,"Apri partita",open(c,m))
        if(surface.promote)b.setRequestPromotedOngoing(true).setShortCriticalText(surface.chip.orEmpty())
        return b.build()
    }
    fun text(m:Match,c:Change)=when(c){Change.GOAL->"⚽ Gol · ${m.home} ${m.score} ${m.away}";Change.CORRECTION->"Risultato rettificato · ${m.home} ${m.score} ${m.away}";Change.FINAL->"Fine partita · ${m.home} ${m.score} ${m.away}"}+(m.minute?.let{" · $it'"}?:"")
    fun event(c:Context,m:Match,change:Change){
        val store=Store(c)
        store.withAlertPreferences{
            if(!allowed(c)||store.noSpoiler||!store.goalEnabled)return@withAlertPreferences
            channels(c)
            val title=when(change){Change.GOAL->"Gol!";Change.CORRECTION->"Risultato rettificato";Change.FINAL->"Fine partita"}
            val id=("${m.home}:${m.away}:${m.kickoff}:${m.score}:$change").hashCode()
            val concise=if(store.compactWatchAlerts)"${m.home} ${m.score} ${m.away}"+(m.minute?.let{" · $it'"}?:"") else text(m,change)
            val manager=c.getSystemService(NotificationManager::class.java)
            // Preserve a previously disabled event channel; never bypass the user's choice.
            if(manager.getNotificationChannel("events").importance==NotificationManager.IMPORTANCE_NONE)return@withAlertPreferences
            val channel=when{goalPopup(change,store.floatingGoals)->"goal_popup";change==Change.GOAL->"goal_normal";else->"events"}
            val showOnLock=store.lockScreenScore
            val b=NotificationCompat.Builder(c,channel)
                .setSmallIcon(R.drawable.ic_diavolo_notification).setColor(android.graphics.Color.rgb(238,51,70))
                .setContentTitle(if(store.compactWatchAlerts)title else "Milan Partite · $title").setSubText("Milan Partite")
                .setContentText(concise).setStyle(NotificationCompat.BigTextStyle().bigText(text(m,change)))
                .setCategory(NotificationCompat.CATEGORY_EVENT).setVisibility(if(showOnLock)NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
                .setLocalOnly(false).setOnlyAlertOnce(true)
                .setContentIntent(open(c,m)).setAutoCancel(true)
            if(!showOnLock)b.setPublicVersion(publicVersion(c,channel))
            manager.notify(id,b.build())
        }
    }
    /** Share one phone notification via Android/Wear mirroring; never send a parallel
     * alert to the watch. Lineup announcements contain no player, score or live state. */
    fun matchDay(c:Context,m:Match,event:MatchDayEvent){
        val store=Store(c)
        store.withAlertPreferences{
            if(!allowed(c))return@withAlertPreferences
            val now=System.currentTimeMillis()
            val snapshot=store.snapshot
            if(!matchDayFresh(snapshot,now))return@withAlertPreferences
            val latest=snapshot.matches.firstOrNull{equivalent(it,m)}?:return@withAlertPreferences
            if(event==MatchDayEvent.LINEUP&&!canNotifyLineup(latest,now))return@withAlertPreferences
            if(event==MatchDayEvent.KICKOFF&&!canNotifyKickoff(latest,now))return@withAlertPreferences
            if(!store.claimMatchDay(latest,event,now))return@withAlertPreferences
            channels(c)
            val title=if(event==MatchDayEvent.LINEUP)"Formazione disponibile" else "Calcio d'inizio"
            val body="${latest.home} – ${latest.away}"
            val id=("matchday:${latest.kickoff}:${normalize(latest.home)}:${normalize(latest.away)}:$event").hashCode()
            c.getSystemService(NotificationManager::class.java).notify(id,NotificationCompat.Builder(c,"matchday")
                .setSmallIcon(R.drawable.ic_diavolo_notification).setColor(android.graphics.Color.rgb(238,51,70))
                .setContentTitle(if(store.compactWatchAlerts)title else "Milan Partite · $title").setSubText("Milan Partite").setContentText(body)
                .setCategory(NotificationCompat.CATEGORY_EVENT).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion(c,"matchday")).setLocalOnly(false).setOnlyAlertOnce(true)
                .setContentIntent(open(c,latest)).setAutoCancel(true).build())
        }
    }
    fun reminder(c:Context,title:String){
        if(!allowed(c)||!Store(c).reminderEnabled)return
        channels(c)
        c.getSystemService(NotificationManager::class.java).notify(4202,NotificationCompat.Builder(c,"reminders").setSmallIcon(R.drawable.ic_diavolo_notification).setColor(android.graphics.Color.rgb(238,51,70)).setContentTitle("Milan Partite · Il Milan sta per giocare").setSubText("Milan Partite").setContentText(title).setContentIntent(open(c)).setAutoCancel(true).build())
    }
}
class MatchPollService:Service(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var job:Job?=null
    @Volatile private var dismissed=false
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="STOP"){
            Store(this).withAlertPreferences{
                dismissed=true;job?.cancel();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
            }
            return START_NOT_STICKY
        }
        if(dismissed){stopSelf();return START_NOT_STICKY}
        Notifications.channels(this)
        Store(this).withAlertPreferences{
            ServiceCompat.startForeground(this,Notifications.LIVE,Notifications.ongoing(this,Store(this).snapshot),if(Build.VERSION.SDK_INT>=29)ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }
        if(job?.isActive!=true)job=scope.launch{
            val start=System.currentTimeMillis();var tracked=Store(this@MatchPollService).snapshot.let{it.active?:it.next?.takeIf{m->m.kickoff<=start+30*60_000}}
            while(isActive&&System.currentTimeMillis()-start<5*3600000){
                val s=Repository.refresh(this@MatchPollService,fast=true)
                if(tracked!=null&&s.matches.any{equivalent(it,tracked!!)&&(it.finished||it.status in setOf("CANC","ABD","PST"))}){stopSelf();break}
                tracked=s.active?:tracked
                Store(this@MatchPollService).withAlertPreferences{
                    if(!isActive||dismissed||Store(this@MatchPollService).noSpoiler)return@withAlertPreferences
                    val notification=Notifications.ongoing(this@MatchPollService,s)
                    getSystemService(NotificationManager::class.java).notify(Notifications.LIVE,notification)
                }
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
    override fun onReceive(c:Context,i:Intent){val snapshot=Store(c).snapshot;Reminder.schedule(c,snapshot.next);SyncWorker.schedule(c);MatchDayWorker.schedule(c,snapshot)}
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
class WidgetRefreshReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,i:Intent){
        MatchWidget.refresh(c)
        WidgetRefreshWorker.request(c)
    }
}
class WidgetRefreshWorker(c:Context,p:WorkerParameters):CoroutineWorker(c,p){
    override suspend fun doWork():Result{
        try{Repository.refresh(applicationContext,force=true)}catch(e:CancellationException){throw e}catch(_:Exception){}
        MatchWidget.refresh(applicationContext)
        return Result.success()
    }
    companion object{
        private fun work(delay:Long=0)=OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delay.coerceAtLeast(0L),TimeUnit.MILLISECONDS).build()
        fun request(c:Context)=WorkManager.getInstance(c).enqueueUniqueWork("milan-widget-refresh",ExistingWorkPolicy.KEEP,work())
        fun atKickoff(c:Context,kickoff:Long){
            val delta=kickoff-System.currentTimeMillis()
            if(delta>0)WorkManager.getInstance(c).enqueueUniqueWork("milan-widget-kickoff-$kickoff",ExistingWorkPolicy.KEEP,work(delta))
        }
    }
}
/** Repaint elapsed-time labels even without connectivity. Android may defer
 * WorkManager jobs in Doze, so this is a best-effort deadline, not an alarm. */
class WidgetClockWorker(c:Context,p:WorkerParameters):CoroutineWorker(c,p){
    override suspend fun doWork():Result{
        MatchWidget.refresh(applicationContext,requestCrests=false)
        return Result.success()
    }
    companion object{
        fun at(c:Context,whenMs:Long){
            val delay=whenMs-System.currentTimeMillis()
            if(delay<=0L)return
            val req=OneTimeWorkRequestBuilder<WidgetClockWorker>()
                .setInitialDelay(delay,TimeUnit.MILLISECONDS).build()
            WorkManager.getInstance(c).enqueueUniqueWork("milan-widget-clock-$whenMs",ExistingWorkPolicy.KEEP,req)
        }
    }
}
/** Crest loading is independent of football API quota and never runs on a widget broadcast thread. */
class WidgetCrestWorker(c:Context,p:WorkerParameters):CoroutineWorker(c,p){
    override suspend fun doWork():Result{
        val s=Store(applicationContext).snapshot
        val m=s.active?:s.next?:s.recent
        (listOfNotNull(m)+calendarFixtures(s,System.currentTimeMillis())).flatMap{fixture->
            listOf(MatchWidget.crestId(fixture.home,fixture.homeLogoId),MatchWidget.crestId(fixture.away,fixture.awayLogoId))
        }.filter{it>0}.distinct().forEach{TeamCrests.load(applicationContext,it)}
        MatchWidget.refresh(applicationContext,requestCrests=false)
        return Result.success()
    }
    companion object{
        fun request(c:Context){
            val req=OneTimeWorkRequestBuilder<WidgetCrestWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(c).enqueueUniqueWork("milan-widget-crests",ExistingWorkPolicy.KEEP,req)
        }
    }
}
class MatchWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,manager:AppWidgetManager,ids:IntArray){refresh(c);WidgetRefreshWorker.request(c)}
    override fun onAppWidgetOptionsChanged(c:Context,manager:AppWidgetManager,appWidgetId:Int,newOptions:Bundle){refresh(c)}
    companion object{
        fun crestId(name:String,id:Int)=id.takeIf{it>0}?:TeamCrests.idFor(name)?:0
        internal fun badge(v:RemoteViews,team:String,id:Int,logo:Int,fallback:Int,name:Int){
            val bitmap=if(id>0)TeamCrests.cached(id) else null
            val small=bitmap?.let{
                val scale=minOf(1f,128f/maxOf(it.width,it.height))
                if(scale==1f)it else android.graphics.Bitmap.createScaledBitmap(it,(it.width*scale).toInt().coerceAtLeast(1),(it.height*scale).toInt().coerceAtLeast(1),true)
            }
            v.setViewVisibility(logo,if(small!=null)android.view.View.VISIBLE else android.view.View.GONE)
            v.setViewVisibility(fallback,if(small==null)android.view.View.VISIBLE else android.view.View.GONE)
            if(small!=null)v.setImageViewBitmap(logo,small)
            v.setTextViewText(fallback,normalize(team).take(3).uppercase().ifBlank{"—"})
            v.setTextViewText(name,team.ifBlank{"—"})
        }
        fun refresh(c:Context,requestCrests:Boolean=true){
            val manager=AppWidgetManager.getInstance(c)
            val ids=manager.getAppWidgetIds(ComponentName(c,MatchWidget::class.java))
            val squareIds=manager.getAppWidgetIds(ComponentName(c,SquareMatchWidget::class.java))
            val calendarIds=manager.getAppWidgetIds(ComponentName(c,CalendarMatchWidget::class.java))
            if(ids.isEmpty()&&squareIds.isEmpty()&&calendarIds.isEmpty())return
            val store=Store(c)
            store.withAlertPreferences{
                val snap=store.snapshot;val m=snap.active?:snap.next?:snap.recent
                val now=System.currentTimeMillis()
                val delta=if(m?.scheduled==true&&m.kickoff>0)m.kickoff-now else 0L
                val hidden=store.noSpoiler&&m!=null&&!m.scheduled
                val staleLive=widgetLiveIsStale(snap,m,now)
                if(delta>0&&m!=null){
                    WidgetRefreshWorker.atKickoff(c,m.kickoff)
                    WidgetClockWorker.at(c,m.kickoff)
                }
                if(!hidden&&!staleLive)widgetLiveStaleAt(snap,m)?.let{WidgetClockWorker.at(c,it)}
                val hid=crestId(m?.home.orEmpty(),m?.homeLogoId?:0)
                val aid=crestId(m?.away.orEmpty(),m?.awayLogoId?:0)
                val upcoming=calendarFixtures(snap,now)
                val calendarCrests=if(calendarIds.isNotEmpty())upcoming.flatMap{listOf(crestId(it.home,it.homeLogoId),crestId(it.away,it.awayLogoId))} else emptyList()
                if(requestCrests&&(listOf(hid,aid)+calendarCrests).any{it>0&&TeamCrests.cached(it)==null})WidgetCrestWorker.request(c)
                upcoming.firstOrNull()?.let{WidgetClockWorker.at(c,it.kickoff)}
                val refresh=PendingIntent.getBroadcast(c,45,Intent(c,WidgetRefreshReceiver::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                for(id in ids+squareIds){
                    val square=id in squareIds
                    val compact=!square&&manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,110)<105
                    val views=matchWidgetViews(c,snap,m,now,hidden,square,compact,refresh)
                    manager.updateAppWidget(id,views)
                }
                for(id in calendarIds)manager.updateAppWidget(id,calendarWidgetViews(c,snap,upcoming,now,refresh))
            }
        }
    }
}

internal fun matchWidgetViews(c:Context,snap:Snapshot,m:Match?,now:Long,hidden:Boolean,square:Boolean,compact:Boolean,refresh:PendingIntent):RemoteViews{
    val delta=if(m?.scheduled==true&&m.kickoff>0)m.kickoff-now else 0L
    val staleLive=widgetLiveIsStale(snap,m,now)
    val hid=MatchWidget.crestId(m?.home.orEmpty(),m?.homeLogoId?:0)
    val aid=MatchWidget.crestId(m?.away.orEmpty(),m?.awayLogoId?:0)
    val views=RemoteViews(c.packageName,when{square->R.layout.match_widget_square;compact->R.layout.match_widget_compact;else->R.layout.match_widget})
    val count=delta>0&&delta<86400000L&&!square
    val status=when{
        hidden->"NO SPOILER"
        staleLive->if(compact)widgetLastUpdateLabel(snap.updated,now) else "ULTIMO DATO"
        m?.live==true->if(m.status=="HT")"INTERVALLO" else m.minute?.takeIf{it in 0..150}?.let{"● LIVE · $it'"}?:"● LIVE"
        m?.finished==true->"FINALE"
        m?.scheduled==true&&m.kickoff<=0->"DATA DA DEFINIRE"
        m?.scheduled==true&&delta<=0->"IN ATTESA"
        m?.scheduled==true&&compact->java.time.Instant.ofEpochMilli(m.kickoff).atZone(java.time.ZoneId.of("Europe/Rome")).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM · HH:mm"))
        m?.scheduled==true->"AL CALCIO D'INIZIO"
        else->"MILAN PARTITE"
    }
    val accent=android.graphics.Color.parseColor(if(m?.live==true&&!hidden&&!staleLive)"#FF526A" else if(m?.scheduled==true||(!hidden&&staleLive))"#FFB567" else "#DDD7DE")
    views.setTextViewText(R.id.widget_status,status)
    views.setTextColor(R.id.widget_status,accent)
    views.setTextColor(R.id.widget_score,if(m?.scheduled==true)accent else android.graphics.Color.WHITE)
    views.setViewVisibility(R.id.widget_countdown,if(count)android.view.View.VISIBLE else android.view.View.GONE)
    views.setViewVisibility(R.id.widget_score,if(count)android.view.View.GONE else android.view.View.VISIBLE)
    views.setChronometerCountDown(R.id.widget_countdown,true)
    views.setChronometer(R.id.widget_countdown,android.os.SystemClock.elapsedRealtime()+delta.coerceAtLeast(0L),null,count)
    val score=when{
        hidden->"•• – ••"
        m==null->"—"
        m.live||m.finished->m.score
        delta>0->widgetCountdown(delta)
        m.scheduled->"—"
        else->"—"
    }
    views.setTextViewText(R.id.widget_score,score)
    if(square){
        val rowScores=m!=null&&(m.live||m.finished)
        views.setViewVisibility(R.id.widget_score,if(rowScores)android.view.View.GONE else android.view.View.VISIBLE)
        views.setViewVisibility(R.id.square_home_score,if(rowScores)android.view.View.VISIBLE else android.view.View.GONE)
        views.setViewVisibility(R.id.square_away_score,if(rowScores)android.view.View.VISIBLE else android.view.View.GONE)
        views.setTextViewText(R.id.square_home_score,if(hidden)"••" else if(rowScores)m?.homeGoals?.toString()?:"—" else "—")
        views.setTextViewText(R.id.square_away_score,if(hidden)"••" else if(rowScores)m?.awayGoals?.toString()?:"—" else "—")
    }
    MatchWidget.badge(views,m?.home.orEmpty(),hid,R.id.widget_home_logo,R.id.widget_home_fallback,R.id.widget_home_name)
    MatchWidget.badge(views,m?.away.orEmpty(),aid,R.id.widget_away_logo,R.id.widget_away_fallback,R.id.widget_away_name)
    views.setTextViewText(R.id.widget_detail,when{m==null->"Nessuna partita disponibile";staleLive&&!hidden->if(snap.updated<=0L||snap.updated>now)"Ultimo dato noto" else "Ultimo dato noto · ${widgetLastUpdateLabel(snap.updated,now).removePrefix("ULT. ")}";m.live&&!hidden->widgetLastUpdateLabel(snap.updated,now);square&&m.scheduled->formatDate(m.kickoff);else->"${m.competition} · ${formatDate(m.kickoff)}"})
    if(!compact){
        val progress=observedMatchProgress(snap,m,now,hidden)
        views.setViewVisibility(R.id.widget_progress_wrap,if(progress!=null)android.view.View.VISIBLE else android.view.View.GONE)
        views.setViewVisibility(R.id.widget_progress,if(progress!=null)android.view.View.VISIBLE else android.view.View.GONE)
        views.setProgressBar(R.id.widget_progress,90,progress?:0,false)
    }
    views.setOnClickPendingIntent(R.id.widget_root,Notifications.open(c,if(hidden)null else m))
    views.setOnClickPendingIntent(R.id.widget_refresh,refresh)
    return views
}
