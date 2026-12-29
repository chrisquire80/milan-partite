package it.milanpartite.next

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore
import org.json.JSONObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Store(context:Context){
    private val app=context.applicationContext
    private val p=app.getSharedPreferences("milan2",Context.MODE_PRIVATE)
    companion object { private val outboxLock=Any(); private const val OUTBOX="telegram_outbox_v1";private const val MATCH_DAY_RECEIPTS="match_day_receipts_v1" }
    /** Serialize notification visibility and user preference changes. */
    fun <T> withAlertPreferences(block:()->T):T=synchronized(outboxLock){block()}
    private fun setAlertPreference(name:String,v:Boolean,clear:Boolean)=synchronized(outboxLock){
        val e=p.edit().putBoolean(name,v); if(clear)e.remove(OUTBOX); e.apply()
    }
    var noSpoiler:Boolean get()=p.getBoolean("noSpoiler",false)
        set(v){synchronized(outboxLock){
            setAlertPreference("noSpoiler",v,v)
            if(v){
                // Restore/backup and direct settings changes must remove old scores too.
                app.getSystemService(android.app.NotificationManager::class.java).cancelAll()
                app.stopService(android.content.Intent(app,MatchPollService::class.java))
            }
            runCatching{MatchWidget.refresh(app,requestCrests=false)}
            Unit
        }}
    var reminder:Int get()=p.getInt("reminder",30)
        set(v){p.edit().putInt("reminder",v).apply()}
    var reminderEnabled:Boolean get()=p.getBoolean("reminderEnabled",true)
        set(v){p.edit().putBoolean("reminderEnabled",v).apply()}
    var telegramEnabled:Boolean get()=p.getBoolean("telegramEnabled",false)
        set(v){setAlertPreference("telegramEnabled",v,!v)}
    var goalEnabled:Boolean get()=p.getBoolean("goalEnabled",true)
        set(v){setAlertPreference("goalEnabled",v,!v)}
    var matchDayEnabled:Boolean get()=p.getBoolean("matchDayEnabled",true)
        set(v){setAlertPreference("matchDayEnabled",v,false)}
    var matchDayLineup:Boolean get()=p.getBoolean("matchDayLineup",true)
        set(v){setAlertPreference("matchDayLineup",v,false)}
    var matchDayKickoff:Boolean get()=p.getBoolean("matchDayKickoff",true)
        set(v){setAlertPreference("matchDayKickoff",v,false)}
    // Never import a lock screen disclosure setting from backup onto another phone.
    var lockScreenScore:Boolean get()=p.getBoolean("lockScreenScore",false)
        set(v){synchronized(outboxLock){
            val changed=v!=lockScreenScore
            setAlertPreference("lockScreenScore",v,false)
            if(changed&&!v){
                app.stopService(android.content.Intent(app,MatchPollService::class.java))
                val manager=app.getSystemService(android.app.NotificationManager::class.java)
                manager.cancel(Notifications.LIVE)
                manager.activeNotifications.filter{it.notification.channelId in setOf("events","goal_popup","goal_normal")&&it.notification.visibility==android.app.Notification.VISIBILITY_PUBLIC}.forEach{manager.cancel(it.tag,it.id)}
            }
        }}
    var floatingGoals:Boolean get()=p.getBoolean("floatingGoals",true)
        set(v){setAlertPreference("floatingGoals",v,false)}
    var compactWatchAlerts:Boolean get()=p.getBoolean("compactWatchAlerts",true)
        set(v){setAlertPreference("compactWatchAlerts",v,false)}
    private fun receipts()=decodeMatchDayReceipts(p.getString(MATCH_DAY_RECEIPTS,"[]").orEmpty())
    private fun matchDayPref(event:MatchDayEvent)=matchDayAllowed(event,matchDayEnabled,
        if(event==MatchDayEvent.LINEUP)matchDayLineup else matchDayKickoff,noSpoiler)
    fun shouldCheckFormation(m:Match,now:Long):Boolean=synchronized(outboxLock){
        matchDayPref(MatchDayEvent.LINEUP)&&!recordedMatchDay(receipts(),m,MatchDayEvent.LINEUP,now)
    }
    fun claimMatchDay(m:Match,event:MatchDayEvent,now:Long):Boolean=synchronized(outboxLock){
        val rows=receipts()
        if(!matchDayPref(event)||recordedMatchDay(rows,m,event,now))return@synchronized false
        p.edit().putString(MATCH_DAY_RECEIPTS,encodeMatchDayReceipts(appendMatchDayReceipt(rows,m,event,now))).commit()
    }
    var feed:String get()=p.getString("feed","").orEmpty()
        set(v){p.edit().putString("feed",v).apply()}
    var chatId:String get()=p.getString("chatId","").orEmpty()
        set(v){synchronized(outboxLock){val e=p.edit().putString("chatId",v);if(v.trim()!=chatId.trim())e.remove(OUTBOX);e.apply()}}
    var cooldown:Long get()=p.getLong("cooldown",0)
        set(v){p.edit().putLong("cooldown",v).apply()}
    var remaining:Int? get()=p.getInt("remaining",-1).takeIf{it>=0}
        set(v){p.edit().putInt("remaining",v?:-1).apply()}
    var snapshot:Snapshot get()=runCatching{Snapshot.read(JSONObject(p.getString("snapshot","{}")!!))}.getOrDefault(Snapshot())
        set(v){p.edit().putString("snapshot",v.json().toString()).commit()}
    private fun telegramAllowed() = !noSpoiler && goalEnabled && telegramEnabled
    private fun outbox()=TelegramQueue.decode(p.getString(OUTBOX,"[]").orEmpty())
    /** A single synchronous preference transaction persists the new score and its alerts. */
    fun commitScoreAndAlerts(fresh:Snapshot, texts:List<String>,now:Long):Boolean=synchronized(outboxLock){
        val q=if(telegramAllowed()) TelegramQueue.append(outbox(),texts,now) else emptyList()
        check(p.edit().putString("snapshot",fresh.json().toString()).putString(OUTBOX,TelegramQueue.encode(q)).commit()){"Salvataggio locale non riuscito"}
        q.isNotEmpty()
    }
    fun hasTelegramPending():Boolean=synchronized(outboxLock){
        val q=if(telegramAllowed())TelegramQueue.prune(outbox(),System.currentTimeMillis()) else emptyList()
        if(q!=outbox())p.edit().putString(OUTBOX,TelegramQueue.encode(q)).commit()
        q.isNotEmpty()
    }
    fun telegramDelivery():TelegramDelivery?=synchronized(outboxLock){
        if(!hasTelegramPending())return@synchronized null
        TelegramDelivery(outbox().first(),secret("telegram").trim(),chatId.trim())
    }
    fun telegramStillCurrent(delivery:TelegramDelivery):Boolean=synchronized(outboxLock){
        telegramAllowed()&&outbox().firstOrNull()?.id==delivery.alert.id&&chatId.trim()==delivery.chat&&secret("telegram").trim()==delivery.token
    }
    fun resolveTelegram(id:String,success:Boolean,permanent:Boolean=false):Boolean=synchronized(outboxLock){
        val q=outbox()
        if(q.firstOrNull()?.id!=id)return@synchronized true
        p.edit().putString(OUTBOX,TelegramQueue.encode(TelegramQueue.resolve(q,id,success||permanent,System.currentTimeMillis()))).commit()
    }
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        val existing=ks.getKey("milan2.credentials",null) as? SecretKey
        if(existing!=null)return existing
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder("milan2.credentials",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun secret(name:String):String=runCatching{
        val value=p.getString("secure_$name",null)?:return ""
        val parts=value.split(":"); val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)))
        c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }.getOrDefault("")
    fun setSecret(name:String,v:String)=synchronized(outboxLock){
        val changed=name=="telegram"&&secret(name).trim()!=v.trim()
        if(v.isBlank()){val e=p.edit().remove("secure_$name");if(changed)e.remove(OUTBOX);e.apply();return@synchronized}
        val c=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key())}
        val encrypted=Base64.encodeToString(c.iv,Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(v.toByteArray()),Base64.NO_WRAP)
        val e=p.edit().putString("secure_$name",encrypted);if(changed)e.remove(OUTBOX);e.apply()
    }
    fun backup()=JSONObject().put("schema",1).put("noSpoiler",noSpoiler).put("reminder",reminder).put("reminderEnabled",reminderEnabled).put("goalEnabled",goalEnabled)
        .put("matchDayEnabled",matchDayEnabled).put("matchDayLineup",matchDayLineup).put("matchDayKickoff",matchDayKickoff).put("compactWatchAlerts",compactWatchAlerts)
    fun restore(o:JSONObject){
        require(o.optInt("schema")==1)
        noSpoiler=o.optBoolean("noSpoiler");reminder=o.optInt("reminder",30).takeIf{it in listOf(15,30,60,120)}?:30
        reminderEnabled=o.optBoolean("reminderEnabled",true);goalEnabled=o.optBoolean("goalEnabled",true)
        // Old backups did not contain Match Day or watch settings; keep current choices.
        if(o.has("matchDayEnabled"))matchDayEnabled=o.optBoolean("matchDayEnabled",true)
        if(o.has("matchDayLineup"))matchDayLineup=o.optBoolean("matchDayLineup",true)
        if(o.has("matchDayKickoff"))matchDayKickoff=o.optBoolean("matchDayKickoff",true)
        if(o.has("compactWatchAlerts"))compactWatchAlerts=o.optBoolean("compactWatchAlerts",true)
        if(matchDayEnabled)MatchDayWorker.schedule(app,snapshot) else MatchDayWorker.stop(app)
    }
}
object Repository {
    private val lock=Mutex()
    private var lastAttempt=0L
    private val details=linkedMapOf<String,Pair<Match,MatchDetail>>()
    private var tableCache:MatchDayTable?=null
    private var previewCache:MatchDayTable?=null
    private var previewAttempt:Pair<Int,Long>?=null
    private fun providers(s:Store):List<Provider> = buildList{
        val key=s.secret("football")
        if(key.isNotBlank()&&System.currentTimeMillis()>=s.cooldown)add(ApiFootball(key){remaining-> if(remaining!=null){s.remaining=remaining;if(remaining==0)s.cooldown=nextUtcDay()}})
        add(LiveScore())
        val fallback=s.secret("secondary")
        if(fallback.isNotBlank())add(FootballData(fallback))
        if(s.feed.startsWith("https://"))add(AuthorizedFeed(s.feed))
    }
    suspend fun refresh(context:Context,fast:Boolean=false,force:Boolean=false):Snapshot=withContext(Dispatchers.IO){
        lock.withLock{
            val store=Store(context);val old=store.snapshot;val now=System.currentTimeMillis()
            if(store.hasTelegramPending())runCatching{TelegramOutbox.schedule(context,false)}
            val minAge=if(fast) refreshSeconds(store.remaining,old.active?.status?:"WAITING")*1000 else 60000L
            if(old.updated>0 && now-old.updated<(if(force)60000L else minAge))return@withLock old
            if(now-lastAttempt<15000L)return@withLock old.copy(note="Aggiornamento recente · attendi",stale=old.stale||old.updated==0L)
            lastAttempt=now
            val tracked=old.active?:old.next?.takeIf{it.kickoff<=now+15*60_000}
            val polling=tracked!=null
            val list=providers(store).let{configured->
                if(polling)configured.sortedBy{if(it.name=="API-Football")0 else if(it.name=="LiveScore MCP")1 else 2}
                else configured.sortedBy{if(it.name=="LiveScore MCP")0 else if(it.name=="API-Football")2 else 1}
            };var message=""
            for(provider in list){
                try {
                    if(provider.name=="API-Football"&&!polling)continue
                    val (received,remaining)=if(tracked!=null)provider.live(tracked) else provider.schedule()
                    val rows=received.map{after->
                        val before=old.matches.firstOrNull{equivalent(it,after)}
                        if(before!=null)after.copy(
                            kickoff=if(after.finished&&after.source=="LiveScore MCP"&&before.source=="API-Football")before.kickoff else after.kickoff,
                            homeLogoId=after.homeLogoId.takeIf{it>0}?:before.homeLogoId,
                            awayLogoId=after.awayLogoId.takeIf{it>0}?:before.awayLogoId
                        ) else after
                    }.filterNot{after->isProviderRegression(old.matches.firstOrNull{equivalent(it,after)},after)}
                    if(rows.isEmpty()){message="Nessun dato aggiornato da ${provider.name}";continue}
                    if(tracked!=null&&rows.none{equivalent(tracked,it)}){
                        message="La fonte ${provider.name} non conferma ancora la partita live"
                        continue
                    }
                    if(provider.name=="API-Football"&&remaining!=null){store.remaining=remaining;if(remaining==0)store.cooldown=nextUtcDay()}
                    // Replace equivalent fixtures, preserve cache from competitions absent in secondary source.
                    val retained=old.matches.filter{a->rows.none{b->equivalent(a,b)} && a.kickoff>now-120L*86400000 && !(a.live&&(a.kickoff<now-6*3600000 || rows.any{it.live}))}
                    val merged=(rows+retained).sortedBy{it.kickoff}
                    val fresh=Snapshot(merged,now,provider.name,store.remaining,message)
                    val alerts=rows.filter{it.kickoff in (now-6*3600000)..(now+15*60000)}.flatMap{after->
                        val before=old.matches.firstOrNull{equivalent(it,after)}
                        changes(before,after).map{after to it}
                    }
                    val pending=store.commitScoreAndAlerts(fresh,alerts.map{(m,c)->Notifications.text(m,c)},now)
                    if(pending)runCatching{TelegramOutbox.schedule(context,alerts.isNotEmpty())}
                    // Kickoff is emitted once, only when a fresh provider really observes live.
                    rows.filter{canNotifyKickoff(it,now)}.forEach{m->runCatching{Notifications.matchDay(context,m,MatchDayEvent.KICKOFF)}}
                    runCatching{MatchDayWorker.schedule(context,fresh)}
                    // The score and alert queue are already committed. A failed
                    // local notification/widget must not replay this provider result.
                    if(!store.noSpoiler&&store.goalEnabled) for((m,c) in alerts){
                        // If the feed jumps directly to final, post a single local final notification.
                        if(c!=Change.FINAL&&alerts.any{(other,kind)->kind==Change.FINAL&&equivalent(other,m)})continue
                        runCatching{Notifications.event(context,m,c)}
                    }
                    runCatching{Reminder.schedule(context,fresh.next)}
                    runCatching{MatchWidget.refresh(context)}
                    return@withLock fresh
                }catch(e:Exception){
                    if(e is kotlinx.coroutines.CancellationException)throw e
                    message=if(e is ApiFailure)e.message.orEmpty() else "Connessione o risposta non disponibile"
                    if(provider.name=="API-Football"&&e is ApiFailure&&e.code==429){
                        store.cooldown=if(store.remaining!=null&&store.remaining!!<=0)nextUtcDay() else now+15*60_000
                    }
                }
            }
            val stale=old.copy(note=if(list.isEmpty())"Configura una fonte dati in Impostazioni" else message,stale=true)
            store.snapshot=stale
            runCatching{MatchDayWorker.schedule(context,stale)}
            runCatching{MatchWidget.refresh(context)}
            stale
        }
    }
    private fun nextUtcDay()=java.time.LocalDate.now(java.time.ZoneOffset.UTC).plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    suspend fun detail(context:Context,m:Match,force:Boolean=false):MatchDetail=withContext(Dispatchers.IO){
        lock.withLock{
            val store=Store(context);val key=detailKey(m);val now=System.currentTimeMillis()
            val old=details[key]?.takeIf{equivalent(it.first,m)}
            val phaseChanged=old?.first?.let{it.status!=m.status||it.homeGoals!=m.homeGoals||it.awayGoals!=m.awayGoals}==true
            old?.second?.let{
                val age=now-it.attemptedAt
                if(age in 0L..29_999L||(!force&&!phaseChanged&&age in 0L until matchCenterCacheMillis(m,now)))return@withLock it
            }
            val candidates=providers(store).filter{p->
                p.name==m.source ||
                (p.name=="LiveScore MCP"&&m.liveScoreId.isNotBlank()) ||
                (p.name=="API-Football"&&m.kickoff>0&&kotlin.math.abs(now-m.kickoff)<86_400_000L&&(store.remaining?:100)>10)
            }.sortedBy{if(it.name==m.source)0 else if(it.name=="LiveScore MCP")1 else 2}
            var fresh=MatchDetail()
            for(p in candidates){
                // Before kickoff there cannot be meaningful live stats/chronology yet; only try to fill lineups.
                if(fresh.complete || (m.scheduled&&fresh.lineups.size>=2&&fresh.lineups.all{it.starters.size>=11}))break
                try{
                    val providerMatch=if(p.name=="API-Football"&&m.source!=p.name){
                        val located=p.live(m).first.singleOrNull{equivalent(it,m)}?:continue
                        if(store.remaining!=null&&store.remaining!!<=0)continue
                        located
                    }else m
                    val value=p.detail(providerMatch)
                    fresh=addDetailSection(fresh,value,p.name,System.currentTimeMillis())
                }catch(e:Exception){
                    if(e is kotlinx.coroutines.CancellationException)throw e
                    if(p.name=="API-Football"&&e is ApiFailure&&e.code==429){
                        store.cooldown=if(store.remaining!=null&&store.remaining!!<=0)nextUtcDay() else now+15*60_000
                    }
                }
            }
            val result=retainMissingSections(fresh,old?.second,System.currentTimeMillis())
            details[key]=m to result
            if(details.size>40)details.remove(details.keys.first())
            result
        }
    }
    /** The same free current-season table also backs the existing Classifica screen. */
    private fun liveScoreTable(now:Long,season:Int):MatchDayTable {
        tableCache?.takeIf{it.season==season&&now-it.observedAt in 0L until 1_800_000L}?.let{return it}
        val table=MatchDayTable(LiveScore().standings(135,season),"LiveScore MCP",System.currentTimeMillis(),season)
        tableCache=table
        return table
    }

    suspend fun standings(context:Context):List<Standing> = withContext(Dispatchers.IO){
        lock.withLock{
            val now=System.currentTimeMillis()
            liveScoreTable(now,seasonAt(now)).rows
        }
    }

    /** Preview only: no extra polling, no guesswork from a different competition.
     * A known quota above ten is required before requesting the optional API table. */
    internal suspend fun matchDayTable(context:Context,m:Match,hidden:Boolean):MatchDayTable?=withContext(Dispatchers.IO){
        lock.withLock{
            val now=System.currentTimeMillis()
            if(!matchDayTableEligible(m,now,hidden))return@withLock null
            val store=Store(context)
            val season=seasonAt(now)
            previewCache?.takeIf{it.season==season&&now-it.observedAt in 0L until 1_800_000L}?.let{return@withLock it}
            if(previewAttempt?.let{it.first==season&&now-it.second in 0L until 1_800_000L}==true)return@withLock null
            previewAttempt=season to now
            val api=if(matchDayApiAllowed(store.remaining,hidden))providers(store).filterIsInstance<ApiFootball>().firstOrNull() else null
            if(api!=null){
                try{
                    val rows=api.standings(135,season)
                    if(rows.isNotEmpty()){
                        return@withLock MatchDayTable(rows,api.name,System.currentTimeMillis(),season).also{previewCache=it}
                    }
                }catch(e:Exception){
                    if(e is kotlinx.coroutines.CancellationException){previewAttempt=null;throw e}
                    if(e is ApiFailure&&e.code==429)store.cooldown=if(store.remaining!=null&&store.remaining!!<=0)nextUtcDay()else now+15*60_000
                }
            }
            try{
                liveScoreTable(now,season).takeIf{it.rows.isNotEmpty()}?.also{previewCache=it}
            }catch(e:Exception){
                if(e is kotlinx.coroutines.CancellationException){previewAttempt=null;throw e}
                null
            }
        }
    }
}
object Telegram{
    fun send(store:Store,text:String){
        send(store.secret("telegram").trim(),store.chatId.trim(),text)
    }
    fun send(token:String,chat:String,text:String){
        require(token.matches(Regex("[0-9]+:[A-Za-z0-9_-]+"))&&chat.matches(Regex("-?[0-9]+"))){"Configura bot e chat numerica"}
        val result=Http.json("https://api.telegram.org/bot$token/sendMessage",body=JSONObject().put("chat_id",chat).put("text",text))
        require(result.json.optBoolean("ok")){"Invio Telegram non riuscito"}
    }
}
