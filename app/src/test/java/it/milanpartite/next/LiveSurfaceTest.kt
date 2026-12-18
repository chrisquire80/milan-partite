package it.milanpartite.next
import org.junit.Assert.*
import org.junit.Test
class LiveSurfaceTest {
    private val now=1_000_000L
    private val m=Match("id","Serie A",now-1000,"AC Milan","Como",2,1,"2H",73)
    private fun s(m:Match=this.m,age:Long=0,stale:Boolean=false)=Snapshot(listOf(m),now-age,stale=stale)
    @Test fun liveNativeScoreAndMinute(){
        val x=liveSurface(s(),m,now,false,true,true)
        assertEquals("AC Milan 2 – 1 Como",x.title); assertTrue(x.body.contains("73′"))
        assertTrue(x.promote); assertTrue(x.publicScore); assertEquals("M2-1",x.chip)
    }
    @Test fun privacyDefaultAndNoSpoiler(){
        assertFalse(liveSurface(s(),m,now,false,false,true).publicScore)
        assertEquals("LIVE",liveSurface(s(),m,now,false,false,true).chip)
        val x=liveSurface(s(),m,now,true,true,true)
        assertFalse(x.publicScore); assertFalse(x.promote); assertNull(x.chip); assertFalse(x.title.contains("2"))
    }
    @Test fun staleNoChipAndFallback(){
        val x=liveSurface(s(age=600_000),m,now,false,true,true)
        assertFalse(x.promote);assertNull(x.chip);assertTrue(x.body.contains("Ultimo dato noto"))
        assertFalse(liveSurface(s(),m,now,false,true,false).promote)
    }
    @Test fun awayMilanChipAndUnknown(){
        val away=m.copy(home="Como",away="AC Milan",homeGoals=1,awayGoals=2)
        assertEquals("M2-1",liveSurface(s(away),away,now,false,true,true).chip)
        val missing=m.copy(homeGoals=null)
        assertEquals("LIVE",liveSurface(s(missing),missing,now,false,true,true).chip)
        assertFalse(liveSurface(s(missing),missing,now,false,true,true).publicScore)
    }
    @Test fun terminalNoLiveAndOnlyGoalsPopup(){
        val finished=m.copy(status="FT")
        assertFalse(liveSurface(s(finished),finished,now,false,true,true).promote)
        assertTrue(goalPopup(Change.GOAL,true));assertFalse(goalPopup(Change.GOAL,false))
        assertFalse(goalPopup(Change.FINAL,true));assertFalse(goalPopup(Change.CORRECTION,true))
    }
}
