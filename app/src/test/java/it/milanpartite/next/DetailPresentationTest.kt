package it.milanpartite.next

import org.junit.Assert.*
import org.junit.Test

class DetailPresentationTest {
    private val now = 1_800_000_000_000L
    private val section = DetailSection.EVENTS
    private val goal = Event("45", "Goal", "Giocatore", "AC Milan")
    private fun observed(events: List<Event>, at: Long = now, source: String = "LiveScore MCP") =
        addDetailSection(MatchDetail(), MatchDetail(events = events), source, at).copy(attemptedAt = at)

    @Test fun tabsDistinguishCheckingUnavailableReceivedAndRetained() {
        val current = observed(listOf(goal))
        assertEquals(DetailFreshness.CHECKING, detailFreshness(MatchDetail(), section, true, false))
        assertEquals(DetailFreshness.UNAVAILABLE, detailFreshness(MatchDetail(), section, false, false))
        assertEquals(DetailFreshness.UNAVAILABLE, detailFreshness(current, DetailSection.STATS, false, false))
        assertEquals(DetailFreshness.RECEIVED, detailFreshness(current, section, false, false))
        assertEquals(DetailFreshness.LAST_KNOWN, detailFreshness(current, section, true, false))
        assertEquals(DetailFreshness.LAST_KNOWN, detailFreshness(current, section, false, true))
        assertEquals(DetailFreshness.LAST_KNOWN, detailFreshness(retainMissingSections(MatchDetail(),current,now+1), section, false, false))
        assertEquals(DetailFreshness.UNVERIFIED, detailFreshness(MatchDetail(events=listOf(goal)), section, false, false))
    }

    @Test fun motionOnlyForExplicitDifferentVisibleTab() {
        assertTrue(detailTabMotion(section, DetailSection.STATS, true, now, true))
        assertFalse(detailTabMotion(section, section, true, now, true))
        assertFalse(detailTabMotion(section, DetailSection.STATS, false, now, true))
        assertFalse(detailTabMotion(section, DetailSection.STATS, true, 0, true))
        assertFalse(detailTabMotion(section, DetailSection.STATS, true, now, false))
    }

    @Test fun freshChangedSelectedSectionCanPulseOnlyInCurrentVisibleSession() {
        val old = observed(listOf(goal))
        val next = observed(listOf(goal, goal.copy(minute="60")),now+2)
        assertTrue(detailRefreshMotion(old,next,section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(MatchDetail(),next,section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,observed(listOf(goal),now+2),section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,next,DetailSection.STATS,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,next,section,now+1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,next,section,0,now+3,true,true))
        assertFalse(detailRefreshMotion(old,next,section,now-1,now+3,false,true))
        assertFalse(detailRefreshMotion(old,next,section,now-1,now+3,true,false))
    }

    @Test fun duplicateOlderFutureCachedOrProviderSwitchedObservationNeverPulses() {
        val old = observed(listOf(goal))
        val changed = listOf(goal,goal.copy(minute="60"))
        val next = observed(changed,now+2)
        assertFalse(detailRefreshMotion(old,observed(changed,now),section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,observed(changed,now-1),section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,observed(changed,now+4),section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,next.copy(cachedSections=setOf(section)),section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old.copy(cachedSections=setOf(section)),next,section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,observed(changed,now+2,"API-Football"),section,now-1,now+3,true,true))
    }
    @Test fun reorderAndMalformedOriginDoNotMasqueradeAsChangedData() {
        val old = observed(listOf(goal,goal.copy(minute="60")))
        val reordered = observed(old.events.reversed(),now+2)
        assertFalse(detailRefreshMotion(old,reordered,section,now-1,now+3,true,true))
        val changed = observed(listOf(goal.copy(minute="90")),now+2)
        assertFalse(detailRefreshMotion(old,changed.copy(attemptedAt=now),section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,changed.copy(origins=mapOf(section to DetailOrigin("",now+2))),section,now-1,now+3,true,true))
        assertFalse(detailRefreshMotion(old,changed.copy(attemptedAt=now+4),section,now-1,now+3,true,true))
    }

}
