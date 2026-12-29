package it.milanpartite.next

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class MatchDayPresentationTest {
    private val now = Instant.parse("2026-12-29T15:00:00Z").toEpochMilli()
    private val upcoming = Match("next","Serie A",now+86_400_000,"AC Milan","Inter",null,null,"NS",null,leagueId=135,season=2026)
    private fun finished(id:String, at:Long, home:String, away:String, h:Int?, a:Int?, status:String="FT") =
        Match(id,"Serie A",at,home,away,h,a,status,null,source="fixture")

    @Test fun comparisonOnlyForCurrentLeagueAndVisibleScheduledMatch() {
        assertTrue(matchDayTableEligible(upcoming,now,false))
        assertFalse(matchDayTableEligible(upcoming,now,true))
        assertFalse(matchDayTableEligible(upcoming.copy(competition="Coppa Italia",leagueId=137),now,false))
        assertFalse(matchDayTableEligible(upcoming.copy(season=2025),now,false))
        assertFalse(matchDayTableEligible(upcoming.copy(kickoff=now-1),now,false))
        assertFalse(matchDayTableEligible(upcoming.copy(status="LIVE"),now,false))
        assertTrue(matchDayTableEligible(upcoming.copy(competition="Italy Serie A",leagueId=0,season=0),now,false))
    }

    @Test fun formUsesOnlyVerifiedFootballResultCodes() {
        assertEquals(listOf("V","N","P","V","V"),parseLeagueForm("WDLWW"))
        assertTrue(parseLeagueForm("W?L").isEmpty())
        assertTrue(parseLeagueForm("null").isEmpty())
        assertTrue(parseLeagueForm("").isEmpty())
        assertEquals(listOf("V","P"),parseLeagueForm("WL"))
    }

    @Test fun recentFormExcludesUnknownFutureAndPenaltyResults() {
        val games = listOf(
            finished("1",now-4000,"Milan","Roma",2,1),
            finished("2",now-3000,"Napoli","Milan",0,0),
            finished("3",now-2000,"Milan","Lazio",0,1),
            finished("4",now-1000,"Milan","Inter",null,2),
            finished("5",now+1000,"Milan","Juventus",1,0),
            finished("6",now-500,"Milan","Atalanta",1,1,"PEN"))
        assertEquals(listOf("V","N","P"),recentVerifiedForm(games,"AC Milan",now))
        assertTrue(recentVerifiedForm(games,"Como",now).isEmpty())
    }

    @Test fun standingsCannotSelectAmbiguousOrUnrelatedTeams() {
        val rows=listOf(Standing(2,"AC Milan",17,13,35,489,"WWDLW"),Standing(3,"Inter",17,11,34,505,"DWWLW"))
        assertEquals(listOf("AC Milan","Inter"),matchDayComparison(upcoming,rows,false).map{it.team})
        assertTrue(matchDayComparison(upcoming,rows,true).isEmpty())
        assertEquals(listOf("Inter"),matchDayComparison(upcoming,rows+rows.first().copy(rank=4),false).map{it.team})
        assertTrue(matchDayComparison(upcoming.copy(competition="Champions League",leagueId=2),rows,false).isEmpty())
    }

    @Test fun priorityStatsPreserveValuesAndNeverInventMissingRows() {
        val rows=listOf(TeamStats("Corners","3","1"),TeamStats("Total Shots","10","7"),TeamStats("Ball Possession","56%","44%"),TeamStats("Shots on Goal","4","3"))
        assertEquals(listOf("Ball Possession","Total Shots","Shots on Goal","Corners"),matchDayOrderedStats(rows).map{it.label})
        assertEquals(rows[0],matchDayOrderedStats(listOf(rows[0])).single())
        assertTrue(matchDayOrderedStats(emptyList()).isEmpty())
    }

    @Test fun optionalProviderNeverConsumesUnconfirmedOrReservedQuota() {
        assertFalse(matchDayApiAllowed(null,false))
        assertFalse(matchDayApiAllowed(10,false))
        assertFalse(matchDayApiAllowed(99,true))
        assertTrue(matchDayApiAllowed(11,false))
    }

    @Test fun milanColorsFollowTeamRatherThanHomeSide() {
        assertTrue(milanIsHome(upcoming))
        assertFalse(milanIsHome(upcoming.copy(home="Inter",away="AC Milan")))
    }
}
