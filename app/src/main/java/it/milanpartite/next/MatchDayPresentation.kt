package it.milanpartite.next

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

internal data class MatchDayTable(val rows:List<Standing>,val source:String,val observedAt:Long,val season:Int)

internal fun seasonAt(time:Long):Int {
    val date=Instant.ofEpochMilli(time).atZone(ZoneId.of("Europe/Rome")).toLocalDate()
    return if(date.monthValue>=7)date.year else date.year-1
}
internal fun isSerieAMatch(match:Match)=when {
    match.leagueId==135 -> normalize(match.competition) in setOf("","serie a","italy serie a","serie a italy","italia serie a")
    match.leagueId!=0 -> false
    else -> normalize(match.competition) in setOf("serie a","italy serie a","serie a italy","italia serie a")
}
internal fun matchDayTableEligible(match:Match, now:Long, hidden:Boolean):Boolean =
    !hidden && match.scheduled && match.kickoff>now && isSerieAMatch(match) &&
        seasonAt(match.kickoff)==seasonAt(now) && (match.season==0||match.season==seasonAt(now))

internal fun parseLeagueForm(raw:String):List<String> {
    val form=raw.trim().uppercase(Locale.ROOT)
    if(form.length !in 1..5 || form.any{it !in "WDL"})return emptyList()
    return form.map{when(it){'W'->"V";'D'->"N";else->"P"}}
}

private fun teamKey(team:String)=when(val n=normalize(team)){
    "internazionale","inter milan","internazionale milano"->"inter"
    "hellas verona"->"verona"
    else->n
}
private fun samePreviewTeam(a:String,b:String)=teamKey(a).let{it.isNotBlank()&&it==teamKey(b)}

internal fun recentVerifiedForm(matches:List<Match>, team:String, cutoff:Long):List<String> {
    val valid=matches.filter{m->
        m.finished&&m.status!="PEN"&&m.kickoff>0&&m.kickoff<cutoff&&
            m.homeGoals!=null&&m.homeGoals>=0&&m.awayGoals!=null&&m.awayGoals>=0&&
            (samePreviewTeam(m.home,team) xor samePreviewTeam(m.away,team))
    }.sortedByDescending{it.kickoff}
    val used=mutableListOf<Match>()
    val results=mutableListOf<String>()
    for(m in valid){
        if(used.any{equivalent(it,m)})continue
        used+=m
        // Disagreeing duplicates cannot produce a verified result.
        if(valid.any{equivalent(it,m)&&(it.homeGoals!=m.homeGoals||it.awayGoals!=m.awayGoals)})continue
        val diff=if(samePreviewTeam(m.home,team))m.homeGoals!!-m.awayGoals!! else m.awayGoals!!-m.homeGoals!!
        results+=when{diff>0->"V";diff<0->"P";else->"N"}
        if(results.size==5)break
    }
    return results.asReversed()
}
internal fun matchDayComparison(match:Match, rows:List<Standing>, hidden:Boolean):List<Standing> {
    if(hidden||!isSerieAMatch(match)||samePreviewTeam(match.home,match.away))return emptyList()
    return listOf(match.home,match.away).mapNotNull{team->matchDayStandingForTeam(team,rows)}
}
internal fun matchDayStandingForTeam(team:String,rows:List<Standing>):Standing? =
    rows.filter{samePreviewTeam(it.team,team)}.singleOrNull()?.takeIf{it.rank in 1..30&&it.played>=0}

internal fun matchDayOrderedStats(rows:List<TeamStats>):List<TeamStats> =
    rows.sortedBy{when(statLabelItalian(it.label)){
        "Possesso palla"->0
        "Tiri totali"->1
        "Tiri in porta"->2
        else->3
    }}
internal fun milanIsHome(match:Match)=samePreviewTeam(match.home,"AC Milan")
internal fun matchDayApiAllowed(remaining:Int?,hidden:Boolean)=!hidden&&(remaining?:0)>10
