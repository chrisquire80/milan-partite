package it.milanpartite.next

import org.junit.Assert.*
import org.junit.Test

class MatchDayTest {
    private val minute=60_000L
    private val start=1_800_000_000_000L
    private val scheduled=Match("alpha","Serie A",start,"AC Milan","AS Roma",null,null,"NS",null,source="one")
    private val live=scheduled.copy(homeGoals=0,awayGoals=0,status="1H",minute=1)
    @Test fun overdueSlotsAreCoalesced(){
        assertFalse(coalesceMatchDayWork(-1L,100L))
        assertTrue(coalesceMatchDayWork(100L,101L))
        assertTrue(coalesceMatchDayWork(100L,60100L))
        assertFalse(coalesceMatchDayWork(100L,60101L))
        assertFalse(coalesceMatchDayWork(100L,99L))
    }
    @Test fun boundedSlots(){
        assertEquals(start-75*minute,nextMatchDayCheck(scheduled,start-100*minute))
        assertEquals(start-67*minute,nextMatchDayCheck(scheduled,start-75*minute))
        assertEquals(start,nextMatchDayCheck(scheduled,start-minute))
        assertEquals(start+5*minute,nextMatchDayCheck(scheduled,start))
        assertEquals(start+3*minute,nextMatchDayCheck(live,start+minute))
        assertNull(nextMatchDayCheck(scheduled,start+90*minute))
        assertNull(nextMatchDayCheck(live,start+6*60*minute))
        assertNull(nextMatchDayCheck(live.copy(status="FT"),start+100*minute))
        assertNull(nextMatchDayCheck(scheduled.copy(status="PST"),start))
        assertFalse(matchDayWindow(scheduled,start-76*minute))
        assertTrue(matchDayWindow(scheduled,start-75*minute))
        assertTrue(matchDayWindow(live,start+60*minute))
    }
    @Test fun lateKickoffDoesNotReplay(){
        assertFalse(canNotifyKickoff(scheduled,start))
        assertTrue(canNotifyKickoff(live,start+2*minute))
        assertFalse(canNotifyKickoff(live,start+26*minute))
        assertFalse(canNotifyKickoff(live.copy(minute=35),start+10*minute))
        assertFalse(canNotifyKickoff(live.copy(status="HT",minute=null),start+10*minute))
        assertFalse(canNotifyKickoff(live.copy(status="FT"),start+10*minute))
        assertEquals(listOf(Change.FINAL),changes(live,live.copy(status="FT",minute=90)))
        assertTrue(changes(live.copy(status="FT"),live.copy(status="FT")).isEmpty())
    }
    @Test fun fixtureSelectionNeverPollsOldFinal(){
        val future=scheduled.copy(id="future",kickoff=start+7*24*60*minute)
        val snap=Snapshot(listOf(scheduled.copy(status="FT"),future))
        assertEquals(future,matchDayCandidate(snap,start+120*minute))
        assertEquals(future,matchDayCandidate(Snapshot(listOf(scheduled,future)),start+91*minute))
        assertEquals(live,matchDayCandidate(Snapshot(listOf(live,future)),start+30*minute))
        assertNull(matchDayCandidate(Snapshot(listOf(scheduled.copy(status="CANC"))),start))
    }
    @Test fun freshnessAndPrivacy(){
        val snap=Snapshot(listOf(live),start)
        assertTrue(matchDayFresh(snap,start+minute))
        assertFalse(matchDayFresh(snap,start+6*minute))
        assertFalse(matchDayFresh(snap.copy(stale=true),start+minute))
        assertFalse(matchDayFresh(snap,start-minute))
        assertFalse(matchDayAllowed(MatchDayEvent.KICKOFF,true,true,true))
        assertTrue(matchDayAllowed(MatchDayEvent.LINEUP,true,true,true))
        for(event in MatchDayEvent.entries){
            assertFalse(matchDayAllowed(event,false,true,false))
            assertFalse(matchDayAllowed(event,true,false,false))
            assertTrue(matchDayAllowed(event,true,true,false))
        }
    }
    @Test fun realMilanLineupOnly(){
        val players=(1..11).map{"Player $it"}
        val full=TeamLineup("AC Milan","4-3-3",players,emptyList())
        assertTrue(hasConfirmedMilanLineup(MatchDetail(lineups=listOf(full))))
        assertFalse(hasConfirmedMilanLineup(MatchDetail()))
        assertFalse(hasConfirmedMilanLineup(MatchDetail(lineups=listOf(full.copy(starters=players.take(10))))))
        assertFalse(hasConfirmedMilanLineup(MatchDetail(lineups=listOf(full.copy(team="AS Roma")))))
        assertFalse(hasConfirmedMilanLineup(MatchDetail(lineups=listOf(full.copy(team="AC Milan Women")))))
        assertFalse(hasConfirmedMilanLineup(MatchDetail(lineups=listOf(full.copy(starters=emptyList(),substitutes=players)))))
        assertFalse(hasConfirmedMilanLineup(MatchDetail(lineups=listOf(full.copy(starters=List(11){"Player"})))))
        assertTrue(canNotifyLineup(scheduled,start-60*minute))
        assertFalse(canNotifyLineup(live,start+minute))
        assertFalse(canNotifyLineup(scheduled,start))
    }
    @Test fun receiptRoundTripAndProviderSwitch(){
        val now=start-40*minute
        val rows=appendMatchDayReceipt(emptyList(),scheduled,MatchDayEvent.LINEUP,now)
        val persisted=decodeMatchDayReceipts(encodeMatchDayReceipts(rows))
        assertEquals(rows,persisted)
        val other=scheduled.copy(id="beta",source="two",home="Milan",away="Roma",kickoff=start+minute)
        assertTrue(recordedMatchDay(persisted,other,MatchDayEvent.LINEUP,now+minute))
        assertFalse(recordedMatchDay(persisted,other,MatchDayEvent.KICKOFF,now+minute))
        assertFalse(recordedMatchDay(persisted,other.copy(away="Como"),MatchDayEvent.LINEUP,now+minute))
        assertFalse(recordedMatchDay(persisted,other,MatchDayEvent.LINEUP,now+8*24*60*minute))
        assertTrue(decodeMatchDayReceipts("broken").isEmpty())
    }
}
