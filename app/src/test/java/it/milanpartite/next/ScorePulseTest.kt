package it.milanpartite.next
import org.junit.Assert.*
import org.junit.Test
class ScorePulseTest {
    private val now=1_000_000L
    private val since=now-20_000
    private val m=Match("id","Serie A",now-100_000,"AC Milan","Como",1,0,"2H",73,source="fixture")
    private fun observation(match:Match=m,updated:Long=now-1000,stale:Boolean=false,visibleSince:Long=since,hidden:Boolean=false)=
        scoreObservation(Snapshot(listOf(match),updated,source=match.source,stale=stale),match,visibleSince,hidden,now)
    @Test fun noFirstOrRepeatPulse(){
        val t=ScorePulseTracker()
        assertFalse(t.observe(observation(),now))
        val next=observation(m.copy(homeGoals=2),now)
        assertTrue(t.observe(next,now))
        assertFalse(t.observe(next,now))
        assertFalse(ScorePulseTracker().observe(next,now))
    }
    @Test fun privacyStaleBackgroundAndUnknownDoNotPulse(){
        assertNull(observation(hidden=true));assertNull(observation(stale=true));assertNull(observation(visibleSince=0))
        assertNull(observation(updated=since-1));assertNull(observation(m.copy(status="FT")))
        assertNull(observation(m.copy(homeGoals=null)));assertNull(observation(updated=now+1))
        val t=ScorePulseTracker()
        assertFalse(t.observe(observation(),now));assertFalse(t.observe(null,now))
        assertFalse(t.observe(observation(m.copy(awayGoals=1),now),now))
    }
    @Test fun changedProviderFixtureOrCorrectionNeverPulse(){
        val t=ScorePulseTracker()
        assertFalse(t.observe(observation(),now))
        assertFalse(t.observe(observation(m.copy(homeGoals=0),now-900),now))
        assertFalse(t.observe(observation(m,now-800),now))
        assertFalse(t.observe(observation(m.copy(homeGoals=3),now-700),now))
        assertFalse(t.observe(observation(m.copy(homeGoals=4,id="other"),now-600),now))
        assertFalse(t.observe(observation(m.copy(homeGoals=5,id="other",source="alt"),now-500),now))
        assertFalse(t.observe(observation(m.copy(homeGoals=6,id="other",source="alt",minute=70),now-400),now))
    }
    @Test fun monotonicAwaySingleGoalOnlyWhileBothObservationsFresh(){
        val t=ScorePulseTracker();val next=m.copy(awayGoals=1)
        assertFalse(t.observe(observation(),now))
        assertTrue(t.observe(observation(next,now),now))
        assertFalse(t.observe(observation(next.copy(awayGoals=2),now),now))
        val t2=ScorePulseTracker()
        assertFalse(t2.observe(observation()!!.copy(expires=now),now))
        assertFalse(t2.observe(observation(next,now),now))
    }
}
