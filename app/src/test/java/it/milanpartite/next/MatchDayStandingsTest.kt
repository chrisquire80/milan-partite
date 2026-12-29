package it.milanpartite.next

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MatchDayStandingsTest {
    @Test fun apiTableRequiresExactCompetitionAndSeasonAndKeepsSourceForm() {
        val raw=JSONObject("""{"response":[{"league":{"id":135,"season":2026,"standings":[[
          {"rank":2,"team":{"id":489,"name":"AC Milan"},"all":{"played":17},"goalsDiff":13,"points":35,"form":"WWDLW"},
          {"rank":3,"team":{"id":505,"name":"Inter"},"all":{"played":17},"goalsDiff":8,"points":34,"form":null},
          {"rank":4,"team":{"id":1,"name":"Absent points"},"all":{"played":17},"goalsDiff":5}
        ]]}}]}""")
        val rows=ApiFootball.parseStandingsResponse(raw,135,2026)
        assertEquals(2,rows.size)
        assertEquals("WWDLW",rows.first().form)
        assertEquals("",rows.last().form)
        assertTrue(ApiFootball.parseStandingsResponse(raw,135,2025).isEmpty())
        assertTrue(ApiFootball.parseStandingsResponse(raw,2,2026).isEmpty())
    }

    @Test fun liveScoreRejectsMissingNumbersInsteadOfZeroAndDoesNotInventForm() {
        val raw=JSONObject("""{"table":[{"position":1,"team":"Milan","played":17,"goalDifference":13,"points":35},
          {"position":2,"team":"Inter","played":17,"goalDifference":8,"points":"oops"},
          {"position":3,"team":"Roma","played":0,"goalDifference":0,"points":0,"form":"WLDWW"}]}""")
        val rows=LiveScore.parseStandingsTable(raw)
        assertEquals(listOf("Milan","Roma"),rows.map{it.team})
        assertEquals("",rows.first().form)
        assertEquals("WLDWW",rows.last().form)
    }
}
