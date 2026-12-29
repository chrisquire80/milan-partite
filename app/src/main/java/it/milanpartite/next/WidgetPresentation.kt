package it.milanpartite.next

/** Normal-time indication: never extrapolate from wall time, infer missing minutes,
 * or label extra time/penalties as ordinary ninety-minute progress. */
fun observedMatchProgress(snapshot:Snapshot,match:Match?,now:Long,hidden:Boolean):Int? {
    if(hidden || match?.live!=true || widgetLiveIsStale(snapshot,match,now))return null
    val minute=match.minute?:return null
    return when(match.status){
        "1H"->minute.takeIf{it in 0..60}?.coerceAtMost(45)
        "HT"->minute.takeIf{it in 45..60}?.let{45}
        "2H"->minute.takeIf{it in 45..110}?.coerceAtMost(90)
        else->null
    }
}

/** Only dated, upcoming first-team fixtures from the existing snapshot. */
fun calendarFixtures(snapshot:Snapshot,now:Long):List<Match>{
    val sorted=snapshot.matches.filter{it.scheduled && it.status!="TBD" && it.kickoff>now &&
        (normalize(it.home)=="milan"||normalize(it.away)=="milan")}.sortedBy{it.kickoff}
    val unique=mutableListOf<Match>()
    for(m in sorted){
        if(unique.none{equivalent(it,m) || (it.id==m.id && it.source==m.source)})unique.add(m)
        if(unique.size==3)break
    }
    return unique
}
