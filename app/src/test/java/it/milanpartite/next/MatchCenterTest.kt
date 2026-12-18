package it.milanpartite.next

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MatchCenterTest {
    private val now=1_800_000_000_000L
    private val m=Match("12","Serie A",now,"AC Milan","AS Roma",0,0,"NS",null,source="API-Football")
    private val goal=Event("45+2","Goal","Giocatore","AC Milan")
    private val row=TeamStats("Possession","60%","40%")
    private fun lineup(team:String,n:Int)=TeamLineup(team,"",List(n){"Player ${it+1}"},emptyList())

    @Test fun fallbackFillsMissingSectionsWithoutMixingChronologiesOrStats(){
        val first=addDetailSection(MatchDetail(),MatchDetail(events=listOf(goal),lineups=listOf(lineup("AC Milan",3))),"Primary",now)
        val second=addDetailSection(first,MatchDetail(events=listOf(goal.copy(minute="40")),stats=listOf(row),lineups=listOf(lineup("AC Milan",11),lineup("Roma",11))),"Secondary",now+1)
        assertEquals(listOf(goal),second.events)
        assertEquals(listOf(row),second.stats)
        assertEquals("Primary",second.origins[DetailSection.EVENTS]?.source)
        assertEquals("Secondary",second.origins[DetailSection.STATS]?.source)
        assertEquals("Secondary",second.origins[DetailSection.LINEUPS]?.source)
        assertTrue(second.complete)
    }
    @Test fun emptyResponseRetainsLastDataAndMarksItAsCached(){
        val old=addDetailSection(MatchDetail(),MatchDetail(events=listOf(goal)),"Primary",now)
        val result=retainMissingSections(MatchDetail(),old,now+60000)
        assertEquals(listOf(goal),result.events)
        assertEquals(now,result.origins[DetailSection.EVENTS]?.observedAt)
        assertEquals(now+60000,result.attemptedAt)
        assertTrue(DetailSection.EVENTS in result.cachedSections)
        assertFalse(DetailSection.STATS in result.cachedSections)
        assertTrue(result.stats.isEmpty())
    }
    @Test fun olderCompleteLineupsAreNotRelabelledAfterPartialResponse(){
        val old=addDetailSection(MatchDetail(),MatchDetail(lineups=listOf(lineup("AC Milan",11),lineup("Roma",11))),"Primary",now)
        val fresh=addDetailSection(MatchDetail(),MatchDetail(lineups=listOf(lineup("AC Milan",3))),"Primary",now+60000)
        val result=retainMissingSections(fresh,old,now+60000)
        assertEquals(2,result.lineups.size)
        assertEquals(now,result.origins[DetailSection.LINEUPS]?.observedAt)
        assertTrue(DetailSection.LINEUPS in result.cachedSections)
    }
    @Test fun liveAndLineupWindowAvoidHourLongCache(){
        assertEquals(120000L,matchCenterCacheMillis(m.copy(status="LIVE"),now))
        assertEquals(180000L,matchCenterCacheMillis(m.copy(kickoff=now+60*60000),now))
        assertEquals(900000L,matchCenterCacheMillis(m.copy(kickoff=now+180*60000),now))
        assertTrue(eventMinuteOrder(goal)>eventMinuteOrder(goal.copy(minute="45")))
        assertTrue(eventMinuteOrder(goal)<eventMinuteOrder(goal.copy(minute="46")))
        assertNull(comparableStatRatio("—","20"))
        assertNull(comparableStatRatio("5","3%"))
        assertNull(comparableStatRatio("0","0"))
        assertEquals(0.6f,comparableStatRatio("60%","40%")!!,0.001f)
    }
    @Test fun liveScoreKeepsNamesWithoutNumbersAndRejectsOtherFixture(){
        val text="""AC Milan vs AS Roma · NS
Serie A
Line-ups:
AC Milan: Maignan, 19 T. Hernandez
AS Roma: N/A
Events:
- 45+2' VAR Player (AC Milan) [Goal overturned]
- 46' Goal Other (Other Team)
Statistics (home - away):
- Possession: N/A - —
- Corners: 3 - 1"""
        val result=LiveScore.parseDetail(text,m)
        assertEquals(listOf("Maignan","T. Hernandez"),result.lineups.single().starters)
        assertNull(result.lineups.single().positioned.first().number)
        assertEquals("VAR",result.events.single().type)
        assertEquals("Corners",result.stats.single().label)
        assertFalse(LiveScore.parseDetail(text.replace("AC Milan vs AS Roma","Inter vs AS Roma"),m).hasData)
    }
    @Test fun apiFootballValidatesFixtureAndStatsTeamsRatherThanOrder(){
        val fixture=JSONObject("""{
            "fixture":{"id":12,"timestamp":1800000000,"status":{"short":"2H"}},
            "teams":{"home":{"id":489,"name":"AC Milan"},"away":{"id":497,"name":"AS Roma"}},
            "events":[{"time":{"elapsed":45,"extra":2},"team":{"name":"AC Milan"},"type":"Goal","player":{"name":"Giocatore"}},{"time":{},"team":{"name":"Wrong"},"type":"Goal"}],
            "statistics":[{"team":{"name":"AS Roma"},"statistics":[{"type":"Possession","value":"40%"},{"type":"Shots","value":null}]},{"team":{"name":"AC Milan"},"statistics":[{"type":"Possession","value":"60%"},{"type":"Shots","value":null}]}],
            "lineups":[{"team":{"name":"AC Milan"},"formation":"4-3-3","startXI":[{"player":{"name":"Giocatore","number":9,"grid":"1:1"}},{"player":{"name":null}}]}]
        }""")
        val detail=ApiFootball.parseDetail(fixture,m)
        assertEquals("45+2",detail.events.single().minute)
        assertEquals("60%",detail.stats.single().home)
        assertEquals("40%",detail.stats.single().away)
        assertEquals(listOf("Giocatore"),detail.lineups.single().starters)
        assertEquals("1:1",detail.lineups.single().positioned.single().grid)
        assertFalse(ApiFootball.parseDetail(fixture,m.copy(id="99")).hasData)
    }
}
