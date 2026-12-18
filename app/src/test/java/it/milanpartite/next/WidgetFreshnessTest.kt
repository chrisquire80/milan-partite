package it.milanpartite.next

import org.junit.Assert.*
import org.junit.Test

class WidgetFreshnessTest {
    private val now=1_800_000_000_000L
    private val live=Match("id","Serie A",now-20*60_000,"AC Milan","Roma",1,0,"1H",20)
    @Test fun liveAgeAndExplicitFailure(){
        val recent=Snapshot(listOf(live),now-60_000)
        assertFalse(widgetLiveIsStale(recent,live,now))
        assertTrue(widgetLiveIsStale(recent.copy(stale=true),live,now))
        val old=recent.copy(updated=now-300_000)
        assertTrue(widgetLiveIsStale(old,live,now))
        assertEquals(now,widgetLiveStaleAt(old,live))
        assertTrue(widgetLiveIsStale(recent.copy(updated=0),live,now))
        assertTrue(widgetLiveIsStale(recent.copy(updated=now+1000),live,now))
        assertNull(widgetLiveStaleAt(recent.copy(stale=true),live))
    }
    @Test fun respectsQuotaAndNonLive(){
        val low=Snapshot(listOf(live),now-400_000,remaining=5)
        assertFalse(widgetLiveIsStale(low,live,now))
        assertTrue(widgetLiveIsStale(low,live,now+80_000))
        for(status in listOf("NS","FT")){
            val m=live.copy(status=status)
            assertFalse(widgetLiveIsStale(low.copy(stale=true),m,now))
            assertNull(widgetLiveStaleAt(low,m))
        }
    }
    @Test fun ageLabelAndRoundTrip(){
        assertEquals("ULTIMO DATO",widgetLastUpdateLabel(0,now))
        assertEquals("ULT. 18/12 21:15",widgetLastUpdateLabel(java.time.Instant.parse("2026-12-18T20:15:00Z").toEpochMilli(),java.time.Instant.parse("2026-12-18T20:20:00Z").toEpochMilli()))
        assertEquals("ULT. 17/12 21:15",widgetLastUpdateLabel(java.time.Instant.parse("2026-12-17T20:15:00Z").toEpochMilli(),java.time.Instant.parse("2026-12-18T20:20:00Z").toEpochMilli()))
        val s=Snapshot(listOf(live),now-5000,source="x",note="Offline",stale=true)
        assertEquals(s,Snapshot.read(s.json()))
        val legacy=s.json().apply{remove("note");remove("stale")}
        assertFalse(Snapshot.read(legacy).stale)
        assertEquals("",Snapshot.read(legacy).note)
    }
}
