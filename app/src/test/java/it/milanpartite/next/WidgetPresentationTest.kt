package it.milanpartite.next
import org.junit.Assert.*
import org.junit.Test

class WidgetPresentationTest {
    private val now=1_800_000_000_000L
    private val match=Match("live","Serie A",now-3600000,"AC Milan","Inter",2,1,"2H",67)
    private fun snapshot(m:Match=match,age:Long=0)=Snapshot(listOf(m),now-age)
    @Test fun observedProgressNeverExtrapolatesOrRevealsHiddenState(){
        assertEquals(67,observedMatchProgress(snapshot(),match,now,false))
        assertEquals(67,observedMatchProgress(snapshot(),match,now+60000,false))
        assertNull(observedMatchProgress(snapshot(),match,now,true))
        assertNull(observedMatchProgress(snapshot(age=600000),match,now,false))
        for(m in listOf(match.copy(minute=null),match.copy(minute=-1),match.copy(status="ET",minute=110),match.copy(status="1H",minute=67),match.copy(status="P",minute=120),match.copy(status="FT",minute=90)))
            assertNull(observedMatchProgress(snapshot(m),m,now,false))
        val added=match.copy(minute=95)
        assertEquals(90,observedMatchProgress(snapshot(added),added,now,false))
    }
    @Test fun calendarOnlyFutureMilanFixturesSortedDeduplicatedAndLimited(){
        fun fixture(id:String,offset:Long,home:String="AC Milan",status:String="NS")=match.copy(id=id,kickoff=now+offset,home=home,status=status,homeGoals=null,awayGoals=null)
        val a=fixture("a",7200000);val b=fixture("b",86400000);val c=fixture("c",172800000);val d=fixture("d",259200000)
        val unknown=fixture("unknown",-now,status="TBD")
        assertEquals(listOf(a,b,c),calendarFixtures(Snapshot(listOf(d,c,a,b,a,fixture("past",-1),fixture("other",1,"Roma"),fixture("postponed",1,status="PST"),unknown)),now))
        assertTrue(calendarFixtures(Snapshot(listOf(match,unknown)),now).isEmpty())
    }
    @Test fun lockScreenConsentAndNoSpoilerDoNotLeakScoreOrMinute(){
        val private=liveSurface(snapshot(), match,now,false,false,true)
        assertEquals("Diretta in corso",private.title)
        assertFalse(private.body.contains("67")); assertNull(private.progress)
        val public=liveSurface(snapshot(),match,now,false,true,true)
        assertEquals(67,public.progress)
        val hidden=liveSurface(snapshot(),match,now,true,true,true)
        assertNull(hidden.progress);assertFalse(hidden.promote)
        assertNull(liveSurface(snapshot(age=600000),match,now,false,true,true).progress)
    }
}
