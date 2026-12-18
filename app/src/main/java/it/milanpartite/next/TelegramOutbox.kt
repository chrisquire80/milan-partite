package it.milanpartite.next

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class TelegramAlert(val id:String,val text:String,val created:Long,val attempts:Int=0)
class TelegramDelivery(val alert:TelegramAlert,val token:String,val chat:String)

/** FIFO retry queue. Never stores bot credentials or the chat id. */
object TelegramQueue {
    const val TTL_MS=2*60*60*1000L
    const val MAX_ATTEMPTS=6
    const val MAX_PENDING=64
    fun prune(q:List<TelegramAlert>,now:Long)=q.filter{it.created>0&&it.created<=now+60_000&&now-it.created<TTL_MS&&it.attempts in 0 until MAX_ATTEMPTS}.takeLast(MAX_PENDING)
    fun append(q:List<TelegramAlert>,texts:List<String>,now:Long)=
        prune(prune(q,now)+texts.map{TelegramAlert(UUID.randomUUID().toString(),it,now)},now)
    fun resolve(q:List<TelegramAlert>,id:String,remove:Boolean,now:Long):List<TelegramAlert>{
        // Only acknowledge the exact head; a preference change might have purged it.
        if(q.firstOrNull()?.id!=id)return prune(q,now)
        val head=q.first()
        return prune((if(remove)emptyList() else listOf(head.copy(attempts=head.attempts+1)))+q.drop(1),now)
    }
    fun encode(q:List<TelegramAlert>)=JSONArray(q.map{JSONObject().put("id",it.id).put("text",it.text).put("created",it.created).put("attempts",it.attempts)}).toString()
    fun decode(raw:String)=runCatching{JSONArray(raw).objects().mapNotNull{obj->
        runCatching{TelegramAlert(obj.getString("id"),obj.getString("text"),obj.getLong("created"),obj.optInt("attempts"))}.getOrNull()
    }}.getOrDefault(emptyList())
}

object TelegramOutbox{
    private const val NAME="milan-telegram-outbox"
    internal val drainLock=Mutex()
    fun schedule(context:Context,hasNewAlerts:Boolean){
        val request=OneTimeWorkRequestBuilder<TelegramOutboxWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        // A newly appended event gets a successor if the drain is already ending.
        // On startup/refresh only ensure a drain exists.
        WorkManager.getInstance(context).enqueueUniqueWork(NAME,if(hasNewAlerts)ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,request)
    }
}
class TelegramOutboxWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        TelegramOutbox.drainLock.withLock{
            val store=Store(applicationContext)
            repeat(TelegramQueue.MAX_PENDING){
                val delivery=store.telegramDelivery()?:return@withLock Result.success()
                if(!store.telegramStillCurrent(delivery))return@withLock Result.success()
                try{
                    Telegram.send(delivery.token,delivery.chat,delivery.alert.text)
                    if(!store.resolveTelegram(delivery.alert.id,true))return@withLock Result.retry()
                }catch(e:CancellationException){throw e}
                catch(e:Exception){
                    val permanent=e is IllegalArgumentException || (e is ApiFailure && e.code in setOf(400,401,403))
                    if(!store.resolveTelegram(delivery.alert.id,false,permanent))return@withLock Result.retry()
                    if(!permanent&&store.hasTelegramPending())return@withLock Result.retry()
                }
            }
            if(store.hasTelegramPending())Result.retry() else Result.success()
        }
    }
}
