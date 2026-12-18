package it.milanpartite.next

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*

/** Only compare two consecutive, fresh observations of one provider fixture in the current visible session. */
data class LiveScoreObservation(val match:Match,val updated:Long,val expires:Long)

fun scoreObservation(snapshot:Snapshot?,m:Match,visibleSince:Long,hidden:Boolean,now:Long):LiveScoreObservation? {
    if(snapshot==null||hidden||visibleSince<=0||snapshot.updated<visibleSince||!m.live||
        m.id.isBlank()||m.source.isBlank()||m.kickoff<=0||m.homeGoals==null||m.awayGoals==null||
        m.homeGoals<0||m.awayGoals<0||widgetLiveIsStale(snapshot,m,now)||
        snapshot.matches.none{it==m})return null
    return LiveScoreObservation(m,snapshot.updated,widgetLiveStaleAt(snapshot,m)?:return null)
}

class ScorePulseTracker {
    private var previous:LiveScoreObservation?=null
    private var maxHome=0
    private var maxAway=0
    fun observe(next:LiveScoreObservation?,now:Long):Boolean{
        val before=previous
        previous=next
        if(next==null){maxHome=0;maxAway=0;return false}
        val m=next.match
        val h=m.homeGoals?:return false
        val a=m.awayGoals?:return false
        val old=before?.match
        if(before==null||old==null||old.id!=m.id||old.source!=m.source||old.kickoff!=m.kickoff||
            !sameTeam(old.home,m.home)||!sameTeam(old.away,m.away)){
            maxHome=h;maxAway=a;return false
        }
        val oh=old.homeGoals?:return false
        val oa=old.awayGoals?:return false
        val single=(h==oh+1&&a==oa&&h>maxHome)||(a==oa+1&&h==oh&&a>maxAway)
        val valid=single&&next.updated>before.updated&&now<before.expires&&now<next.expires&&
            !(old.minute!=null&&m.minute!=null&&m.minute<old.minute)
        maxHome=maxOf(maxHome,h);maxAway=maxOf(maxAway,a)
        return valid
    }
}

/** Accent only: the new score appears immediately, with no delayed old text, sound or accessibility announcement. */
@Composable
fun liveScorePulse(snapshot:Snapshot?,m:Match,visibleSince:Long,hidden:Boolean):Float{
    val tracker=remember(visibleSince){ScorePulseTracker()}
    val alpha=remember(visibleSince){Animatable(0f)}
    LaunchedEffect(snapshot,m,visibleSince,hidden){
        val now=System.currentTimeMillis()
        val observation=scoreObservation(snapshot,m,visibleSince,hidden,now)
        val pulse=tracker.observe(observation,now)
        alpha.snapTo(0f)
        if(pulse&&ValueAnimator.areAnimatorsEnabled()){
            alpha.animateTo(1f,tween(100))
            alpha.animateTo(0f,tween(350))
        }
    }
    return if(hidden||visibleSince<=0||snapshot==null||widgetLiveIsStale(snapshot,m,System.currentTimeMillis())||
        !m.live||!ValueAnimator.areAnimatorsEnabled())0f else alpha.value
}
