package it.milanpartite.next

import org.json.JSONArray
import org.json.JSONObject

enum class MatchDayEvent { LINEUP, KICKOFF }
data class MatchDayReceipt(val match: Match, val event: MatchDayEvent, val at:Long)
private const val MINUTE=60_000L
private const val PRE_MATCH=75*MINUTE
private const val MAX_MATCH=6*60*MINUTE

/** Match Day is bounded to the relevant fixture; do not wake for a final,
 * postponed or abandoned match, nor repeatedly poll historical cached data. */
fun matchDayCandidate(snapshot:Snapshot, now:Long):Match? {
    val live=snapshot.matches.filter{it.live&&it.kickoff in (now-MAX_MATCH)..(now+5*MINUTE)}.minByOrNull{it.kickoff}
    return live?:snapshot.matches.filter{it.scheduled&&it.kickoff>0&&it.kickoff>now-90*MINUTE}.minByOrNull{it.kickoff}
}
fun matchDayWindow(m:Match,now:Long):Boolean =
    m.kickoff>0&&now>=m.kickoff-PRE_MATCH&&
        ((m.live&&now<m.kickoff+MAX_MATCH)||(m.scheduled&&now<m.kickoff+90*MINUTE))

/** Absolute fixture-relative slots, so repeated refreshes deduplicate work.
 * Android can defer background work; slots are best effort, not exact alarms. */
fun nextMatchDayCheck(m:Match,now:Long):Long? {
    if(!m.scheduled&&!m.live||m.kickoff<=0)return null
    val start=m.kickoff-PRE_MATCH
    if(now<start)return start
    if(!matchDayWindow(m,now))return null
    if(now<m.kickoff)return minOf(m.kickoff,start+((now-start)/(8*MINUTE)+1)*(8*MINUTE))
    val interval=if(m.live)3*MINUTE else 5*MINUTE
    val end=m.kickoff+if(m.live)MAX_MATCH else 90*MINUTE
    return (m.kickoff+((now-m.kickoff)/interval+1)*interval).takeIf{it<end}
}
fun matchDayFresh(snapshot:Snapshot, now:Long)=!snapshot.stale&&snapshot.updated>0&&now-snapshot.updated in 0..5*MINUTE

/** Do not mistake partial feed data or a list of substitutes for a lineup. */
fun hasConfirmedMilanLineup(detail:MatchDetail):Boolean = detail.lineups.any { l ->
    normalize(l.team)=="milan" && l.starters.map{it.trim().lowercase()}.filter{it.isNotBlank()&&it!="—"}.distinct().size>=11
}
fun canNotifyLineup(match:Match,now:Long)=match.scheduled&&now in (match.kickoff-PRE_MATCH) until match.kickoff
fun canNotifyKickoff(match:Match,now:Long)=match.live&&now in (match.kickoff-5*MINUTE)..(match.kickoff+25*MINUTE)&&
    (match.minute==null||match.minute<=25)&&match.status !in setOf("2H","HT","ET","BT","P","PAUSED")
fun matchDayAllowed(event:MatchDayEvent,enabled:Boolean,eventEnabled:Boolean,hidden:Boolean)=
    enabled&&eventEnabled&&(event==MatchDayEvent.LINEUP||!hidden)
fun recordedMatchDay(receipts:List<MatchDayReceipt>,m:Match,event:MatchDayEvent,now:Long)=
    receipts.any{it.event==event&&now-it.at in 0..7*24*60*MINUTE&&equivalent(it.match,m)}
fun encodeMatchDayReceipts(rows:List<MatchDayReceipt>):String = JSONArray(rows.map{r->
    JSONObject().put("match",r.match.copy(homeGoals=null,awayGoals=null,minute=null).json()).put("kind",r.event.name).put("at",r.at)
}).toString()
fun decodeMatchDayReceipts(raw:String):List<MatchDayReceipt> = runCatching{
    JSONArray(raw).objects().mapNotNull{ o -> runCatching{MatchDayReceipt(Match.fromJson(o.getJSONObject("match")),MatchDayEvent.valueOf(o.getString("kind")),o.getLong("at"))}.getOrNull() }
}.getOrDefault(emptyList())
fun appendMatchDayReceipt(rows:List<MatchDayReceipt>,m:Match,event:MatchDayEvent,now:Long):List<MatchDayReceipt> =
    (rows.filter{now-it.at in 0..7*24*60*MINUTE}+MatchDayReceipt(m,event,now)).takeLast(40)

/** Collapse overdue WorkManager slots released in a burst, using monotonic time. */
fun coalesceMatchDayWork(previousElapsed:Long,nowElapsed:Long)=previousElapsed>=0&&nowElapsed-previousElapsed in 0..MINUTE
