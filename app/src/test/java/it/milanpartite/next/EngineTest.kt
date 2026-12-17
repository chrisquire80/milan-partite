package it.milanpartite.next
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class EngineTest {
    private val first=Match("one","Test",1000000,"AC Milan","AS Roma",1,0,"1H",15,source="one")
    @Test fun crossProviderIdentity(){assertTrue(equivalent(first,first.copy(id="other",source="two",home="Milan",away="Roma")));assertFalse(equivalent(first,first.copy(away="Torino")))}
    @Test fun goalsAndCorrections(){
        assertEquals(listOf(Change.GOAL),changes(first,first.copy(homeGoals=2)))
        assertEquals(emptyList<Change>(),changes(first,first.copy(source="two",id="other")))
        assertEquals(listOf(Change.CORRECTION),changes(first,first.copy(homeGoals=0)))
        assertEquals(listOf(Change.GOAL,Change.FINAL),changes(first,first.copy(awayGoals=1,status="FT")))
        assertEquals(emptyList<Change>(),changes(null,first))
        assertEquals(emptyList<Change>(),changes(first.copy(status="FT"),first.copy(status="FT")))
    }
    @Test fun fallbackCannotRegressScore(){
        val delayed=first.copy(id="other",source="two",homeGoals=0,minute=5)
        assertTrue(isProviderRegression(first,delayed))
        assertTrue(changes(first,delayed).isEmpty())
        assertFalse(isProviderRegression(first,first.copy(id="other",source="two",homeGoals=2,minute=20)))
        assertFalse(isProviderRegression(first,first.copy(homeGoals=0)))
        assertTrue(isProviderRegression(first.copy(status="FT"),first.copy(source="two",status="2H")))
    }
    @Test fun quota(){assertTrue(refreshSeconds(5,"2H")>refreshSeconds(90,"2H"));assertTrue(refreshSeconds(5,"ET")>60)}
    @Test fun roundTrip(){assertEquals(first,Match.fromJson(first.json()));assertNull(Match.fromJson(first.copy(homeGoals=null).json()).homeGoals)}
    @Test fun parseFootball(){
        val o=JSONObject("""{"fixture":{"id":12,"timestamp":12345,"status":{"short":"2H","elapsed":52}},"league":{"id":135,"name":"Test","season":2009},"teams":{"home":{"id":489,"name":"AC Milan"},"away":{"id":999,"name":"Test FC"}},"goals":{"home":2,"away":1}}""")
        val m=ApiFootball.parse(o)!!;assertTrue(m.live);assertEquals("2 – 1",m.score);assertEquals(52,m.minute)
    }
    @Test fun parseFallback(){
        val o=JSONObject("""{"id":44,"utcDate":"2009-01-02T18:00:00Z","status":"IN_PLAY","homeTeam":{"id":98,"name":"AC Milan"},"awayTeam":{"id":999,"name":"Test FC"},"score":{"fullTime":{"home":1,"away":0}}}""")
        val m=FootballData.parse(o)!!;assertEquals("1 – 0",m.score);assertTrue(m.live)
    }
}
