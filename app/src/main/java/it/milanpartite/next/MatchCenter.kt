package it.milanpartite.next

import java.time.Duration

/** Fill whole sections rather than combining chronologies or stats from different snapshots. */
fun addDetailSection(current:MatchDetail,incoming:MatchDetail,source:String,now:Long):MatchDetail {
    val origins=current.origins.toMutableMap()
    val events=if(current.events.isEmpty()&&incoming.events.isNotEmpty()){
        origins[DetailSection.EVENTS]=DetailOrigin(source,now);incoming.events
    }else current.events
    val stats=if(current.stats.isEmpty()&&incoming.stats.isNotEmpty()){
        origins[DetailSection.STATS]=DetailOrigin(source,now);incoming.stats
    }else current.stats
    // Prefer a complete pair when the primary source has only a partial list.
    val lineupCount={rows:List<TeamLineup>->rows.count{it.starters.size>=11}}
    val lineups=if(incoming.lineups.isNotEmpty()&&(current.lineups.isEmpty()||lineupCount(incoming.lineups)>lineupCount(current.lineups))){
        origins[DetailSection.LINEUPS]=DetailOrigin(source,now);incoming.lineups
    }else current.lineups
    return MatchDetail(events,lineups,stats,origins,current.attemptedAt)
}

/** Cached sections may remain visible if the current request lacks them; retain their original timestamps. */
fun retainMissingSections(fresh:MatchDetail,old:MatchDetail?,now:Long):MatchDetail {
    if(old==null)return fresh.copy(attemptedAt=now)
    val origins=fresh.origins.toMutableMap()
    val cached=mutableSetOf<DetailSection>()
    fun preserve(section:DetailSection){old.origins[section]?.let{origins[section]=it;cached+=section}}
    val events=fresh.events.ifEmpty{preserve(DetailSection.EVENTS);old.events}
    val stats=fresh.stats.ifEmpty{preserve(DetailSection.STATS);old.stats}
    val lineups=if(fresh.lineups.isEmpty()||old.lineups.count{it.starters.size>=11}>fresh.lineups.count{it.starters.size>=11}){
        preserve(DetailSection.LINEUPS);old.lineups
    }else fresh.lineups
    return MatchDetail(events,lineups,stats,origins,now,cached)
}

fun matchCenterCacheMillis(m:Match,now:Long):Long=when {
    m.live -> 120_000L
    m.scheduled && m.kickoff>0 && m.kickoff-now<Duration.ofMinutes(90).toMillis() -> 180_000L
    m.scheduled -> 900_000L
    else -> 3_600_000L
}
fun detailKey(m:Match):String=m.liveScoreId.takeIf{it.isNotBlank()}?.let{"LiveScore MCP:$it"}?:m.source+":"+m.id
fun eventMinuteOrder(event:Event):Int {
    val m=Regex("^(\\d{1,3})(?:\\+(\\d{1,2}))?$").matchEntire(event.minute.trim())
    return m?.let{it.groupValues[1].toInt()*100+(it.groupValues[2].toIntOrNull()?:0)}?:-1
}
fun eventTypeItalian(raw:String):String=when(raw.trim().lowercase()){
    "goal"->"Gol"
    "own goal","own goal (og)"->"Autogol"
    "yellow card"->"Ammonizione"
    "red card"->"Espulsione"
    "yellow red card","second yellow card"->"Doppia ammonizione"
    "card"->"Cartellino"
    "subst","substitution"->"Sostituzione"
    "penalty"->"Rigore"
    "var"->"VAR"
    else->raw
}
fun statLabelItalian(raw:String):String=when(raw.trim().lowercase()){
    "ball possession","possession"->"Possesso palla"
    "shots on goal","shots on target"->"Tiri in porta"
    "shots off goal","shots off target"->"Tiri fuori"
    "total shots","shots"->"Tiri totali"
    "corner kicks","corners"->"Calci d’angolo"
    "fouls"->"Falli"
    "offsides"->"Fuorigioco"
    "yellow cards"->"Ammonizioni"
    "red cards"->"Espulsioni"
    "goalkeeper saves","saves"->"Parate"
    "total passes","passes"->"Passaggi"
    "passes accurate","accurate passes"->"Passaggi riusciti"
    else->raw
}
fun comparableStatRatio(home:String,away:String):Float? {
    val a=home.removeSuffix("%").toFloatOrNull()?:return null
    val b=away.removeSuffix("%").toFloatOrNull()?:return null
    return if(a.isFinite()&&b.isFinite()&&a>=0&&b>=0&&a+b>0&&home.endsWith("%")==away.endsWith("%"))a/(a+b) else null
}
