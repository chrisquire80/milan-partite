package it.milanpartite.next

import android.content.Context
import android.os.SystemClock
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/** Best-effort background refresh. No foreground service starts from the background,
 * no extra exact alarms or network calls outside the match window. */
class MatchDayWorker(c:Context,p:WorkerParameters):CoroutineWorker(c,p){
    override suspend fun doWork():Result=runLock.withLock{
        val c=applicationContext
        val s=Store(c)
        if(!s.matchDayEnabled)return@withLock Result.success()
        // If Doze releases several overdue slots together, one refresh is enough.
        if(coalesceMatchDayWork(lastCompletion,SystemClock.elapsedRealtime())){
            runCatching{schedule(c,s.snapshot)}
            return@withLock Result.success()
        }
        try {
            val now=System.currentTimeMillis()
            val candidate=matchDayCandidate(s.snapshot,now)
            if(candidate==null||!matchDayWindow(candidate,now))return@withLock Result.success()
            Repository.refresh(c,fast=true)
            var snap=s.snapshot
            val observed=System.currentTimeMillis()
            val current=matchDayCandidate(snap,observed)
            if(current!=null&&matchDayFresh(snap,observed)){
                Notifications.matchDay(c,current,MatchDayEvent.KICKOFF)
                if(canNotifyLineup(current,observed)&&Notifications.allowed(c)&&s.shouldCheckFormation(current,observed)){
                    val detail=Repository.detail(c,current)
                    // Re-read after the request: the fixture may have begun, been
                    // postponed, or the user may have disabled Match Day.
                    snap=s.snapshot
                    val at=System.currentTimeMillis()
                    val latest=matchDayCandidate(snap,at)
                    if(latest!=null&&equivalent(latest,current)&&matchDayFresh(snap,at)&&
                        canNotifyLineup(latest,at)&&DetailSection.LINEUPS !in detail.cachedSections&&hasConfirmedMilanLineup(detail)){
                        Notifications.matchDay(c,latest,MatchDayEvent.LINEUP)
                    }
                }
            }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){ /* A failed request never claims a notification. */ }
        finally { lastCompletion=SystemClock.elapsedRealtime();runCatching{schedule(c,s.snapshot)} }
        Result.success()
    }
    companion object {
        private const val TAG="milan-matchday"
        private val runLock=Mutex()
        private var lastCompletion=-1L
        fun schedule(c:Context,snapshot:Snapshot=Store(c).snapshot){
            val store=Store(c)
            if(!store.matchDayEnabled)return
            val now=System.currentTimeMillis()
            val m=matchDayCandidate(snapshot,now)?:return
            val whenMs=nextMatchDayCheck(m,now)?:return
            val req=OneTimeWorkRequestBuilder<MatchDayWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay((whenMs-now).coerceAtLeast(0L),TimeUnit.MILLISECONDS)
                .addTag(TAG).build()
            WorkManager.getInstance(c).enqueueUniqueWork("$TAG-$whenMs",ExistingWorkPolicy.KEEP,req)
        }
        fun stop(c:Context){WorkManager.getInstance(c).cancelAllWorkByTag(TAG)}
    }
}
