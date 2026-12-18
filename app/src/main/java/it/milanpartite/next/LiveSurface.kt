package it.milanpartite.next

/** Pure presentation policy; no synthetic score or clock. */
data class LiveSurface(val title:String,val body:String,val publicScore:Boolean,val promote:Boolean,val chip:String?)
fun liveSurface(snapshot:Snapshot,match:Match?,now:Long,hidden:Boolean,lockScore:Boolean,promotionAllowed:Boolean):LiveSurface {
    if(hidden)return LiveSurface("Milan Partite · No Spoiler","Risultato nascosto",false,false,null)
    if(match?.live!=true)return LiveSurface("Milan Partite · Monitoraggio partita","In attesa del calcio d'inizio",false,false,null)
    val stale=widgetLiveIsStale(snapshot,match,now)
    val known=match.homeGoals!=null&&match.awayGoals!=null
    val phase=if(match.status=="HT")"Intervallo" else match.minute?.let{"$it′"}?:"Diretta"
    val body=if(stale)"Ultimo dato noto · "+widgetLastUpdateLabel(snapshot.updated,now) else "${match.competition} · $phase"
    val short=if(known&&sameTeam(match.home,"AC Milan"))"M${match.homeGoals}-${match.awayGoals}"
        else if(known&&sameTeam(match.away,"AC Milan"))"M${match.awayGoals}-${match.homeGoals}" else "LIVE"
    val promote=promotionAllowed&&!stale
    return LiveSurface("${match.home} ${match.score} ${match.away}",body,lockScore&&known,promote,if(promote)if(lockScore)short.takeIf{it.length<=6}?:"LIVE" else "LIVE" else null)
}
/** A correction/final is never routed as a goal popup. */
fun goalPopup(change:Change,enabled:Boolean)=change==Change.GOAL&&enabled
