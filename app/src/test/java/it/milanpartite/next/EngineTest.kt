package it.milanpartite.next
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class EngineTest {
    @Test fun widgetCountdownMinutes(){
        assertEquals("1g 19h 13m",widgetCountdown((24+19)*3600000L+13*60000L))
        assertEquals("0h 1m",widgetCountdown(1000L))
        assertEquals("0h 0m",widgetCountdown(-1000L))
        assertEquals("1g 0h 0m",widgetCountdown(86400000L))
    }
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
        val m=ApiFootball.parse(o)!!;assertTrue(m.live);assertEquals("2 – 1",m.score);assertEquals(52,m.minute);assertEquals(489,m.homeLogoId);assertEquals(999,m.awayLogoId);assertEquals(m,Match.fromJson(m.json()))
    }
    @Test fun parseFallback(){
        val o=JSONObject("""{"id":44,"utcDate":"2009-01-02T18:00:00Z","status":"IN_PLAY","homeTeam":{"id":98,"name":"AC Milan"},"awayTeam":{"id":999,"name":"Test FC"},"score":{"fullTime":{"home":1,"away":0}}}""")
        val m=FootballData.parse(o)!!;assertEquals("1 – 0",m.score);assertTrue(m.live)
    }
    @Test fun liveScoreCalendar(){
        val text="""Recent results (UTC):
- 13/12/2026 FT · SSC Napoli 1 - 1 AC Milan · match 3860187 · https://football-mania.com/match/ssc-napoli-vs-ac-milan-3860187 (Serie A)
Next matches (UTC):
- 19/12/2026 17:00 · AC Milan vs Como 1907 · match 3860190 · https://football-mania.com/match/ac-milan-vs-como-1907-3860190 (Serie A)
- 20/12/2026 17:00 · AC Milan Women vs Como · match 99 · https://football-mania.com/match/ac-milan-women-99 (Serie A)"""
        val rows=LiveScore.parseTeam(text)
        assertEquals(2,rows.size);assertTrue(rows.first().finished);assertEquals("1 – 1",rows.first().score)
        assertEquals(java.time.Instant.parse("2026-12-19T17:00:00Z").toEpochMilli(),rows.last().kickoff)
        assertEquals("3860190",rows.last().liveScoreId)
        assertTrue(equivalent(rows.last(),rows.last().copy(id="api-id",source="API-Football")))
    }
    @Test fun liveScoreMatch(){
        val base=first.copy(source="LiveScore MCP",liveScoreId="3860187",id="3860187",home="SSC Napoli",away="AC Milan")
        val text="""SSC Napoli 1 - 1 AC Milan · FT
Serie A · 13/12/2026 19:45 UTC · round 15

Events:
- 46' Goal C. Pulisic (AC Milan) [0 - 1]

Line-ups:
SSC Napoli: 32 V. Milinkovic-Savic
AC Milan: 16 M. Maignan

Statistics (home - away):
- Possession: 52% - 48%"""
        val match=LiveScore.parseMatch(text,base)
        val d=LiveScore.parseDetail(text,match)
        assertTrue(match.finished);assertEquals("1 – 1",match.score)
        assertEquals(1,d.events.size);assertEquals(2,d.lineups.size);assertEquals("52%",d.stats.first().home)
    }
    @Test fun updateChannelAndVersion(){
        val digest="sha256:"+"a".repeat(64)
        fun release(v:String,test:Boolean):JSONObject{
            val suffix=if(test)"-test" else ""
            val tag="android-v$v$suffix"
            val name="milan-partite-$v$suffix.apk"
            return JSONObject().put("tag_name",tag).put("prerelease",test).put("assets",org.json.JSONArray().put(JSONObject().put("name",name).put("browser_download_url","https://github.com/chrisquire80/milan-partite/releases/download/$tag/$name").put("digest",digest).put("size",100)).put(JSONObject().put("name","SHA256SUMS.txt").put("browser_download_url","https://github.com/chrisquire80/milan-partite/releases/download/$tag/SHA256SUMS.txt").put("digest",digest).put("size",96)))
        }
        val rows=org.json.JSONArray().put(release("2.0.3",true)).put(release("2.0.5",true)).put(release("2.1.0",false))
        assertEquals("2.0.5",UpdateCatalog.newest(rows,20004,true)?.version)
        assertEquals("2.1.0",UpdateCatalog.newest(rows,20004,false)?.version)
        assertNull(UpdateCatalog.newest(rows,20005,true))
    }
}
