package it.milanpartite.next

/** A successful check is not proof every section was received. Keep each section's status independent. */
internal enum class DetailFreshness(val label: String) {
    CHECKING("In controllo"), UNAVAILABLE("Non disponibile"), RECEIVED("Dati ricevuti"),
    LAST_KNOWN("Ultimo dato"), UNVERIFIED("Fonte non indicata")
}

private fun MatchDetail.rows(section: DetailSection): List<Any> = when (section) {
    DetailSection.EVENTS -> events
    DetailSection.STATS -> stats
    DetailSection.LINEUPS -> lineups
}

internal fun detailFreshness(detail: MatchDetail, section: DetailSection, loading: Boolean, failed: Boolean): DetailFreshness {
    if (detail.rows(section).isEmpty()) return if (loading && !failed) DetailFreshness.CHECKING else DetailFreshness.UNAVAILABLE
    val origin = detail.origins[section]
    if (origin == null || origin.source.isBlank() || origin.observedAt <= 0) return DetailFreshness.UNVERIFIED
    return if (loading || failed || section in detail.cachedSections) DetailFreshness.LAST_KNOWN else DetailFreshness.RECEIVED
}

/** Only called from the tab's explicit click handler, never from initial selection or rendering. */
internal fun detailTabMotion(old: DetailSection, next: DetailSection, contentVisible: Boolean, visibleSince: Long, animationsEnabled: Boolean) =
    old != next && contentVisible && visibleSince > 0 && animationsEnabled

/** A later, same-source observation of changed data can accent the active section, without animating cached sections. */
internal fun detailRefreshMotion(old: MatchDetail, next: MatchDetail, section: DetailSection,
    visibleSince: Long, now: Long, freshSnapshot: Boolean, animationsEnabled: Boolean): Boolean {
    if (!freshSnapshot || !animationsEnabled || visibleSince <= 0 ||
        detailFreshness(old,section,false,false) != DetailFreshness.RECEIVED ||
        detailFreshness(next,section,false,false) != DetailFreshness.RECEIVED) return false
    val before = old.origins[section] ?: return false
    val after = next.origins[section] ?: return false
    if (before.source != after.source || before.observedAt < visibleSince || after.observedAt <= before.observedAt ||
        after.observedAt > now || next.attemptedAt <= old.attemptedAt ||
        after.observedAt > next.attemptedAt || next.attemptedAt > now || before.observedAt > old.attemptedAt) return false
    // Reordering the same rows is not a data change. Keep member order inside a lineup meaningful.
    return old.rows(section).toSet() != next.rows(section).toSet()
}
