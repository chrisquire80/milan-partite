package it.milanpartite.next

import java.time.Instant
import java.time.Duration
import org.json.JSONArray
import org.json.JSONObject

data class Match(val id: String, val competition: String, val kickoff: Long, val home: String, val away: String,
    val homeGoals: Int?, val awayGoals: Int?, val status: String, val minute: Int?, val venue: String = "", val tv: String = "",
    val source: String = "", val leagueId: Int = 0, val season: Int = 0, val liveScoreId: String = "", val homeLogoId:Int=0, val awayLogoId:Int=0) {
    val live get() = status in setOf("1H","2H","HT","ET","BT","P","LIVE","IN_PLAY","PAUSED")
    val finished get() = status in setOf("FT","AET","PEN","FINISHED")
    val scheduled get() = status in setOf("NS","TBD","SCHEDULED","TIMED")
    val score get() = if (homeGoals != null && awayGoals != null) "$homeGoals – $awayGoals" else "—"
    fun json() = JSONObject().put("id",id).put("competition",competition).put("kickoff",kickoff)
        .put("home",home).put("away",away).put("h",homeGoals ?: JSONObject.NULL).put("a",awayGoals ?: JSONObject.NULL)
        .put("status",status).put("minute",minute ?: JSONObject.NULL).put("venue",venue).put("tv",tv)
        .put("source",source).put("league",leagueId).put("season",season).put("liveScoreId",liveScoreId).put("homeLogoId",homeLogoId).put("awayLogoId",awayLogoId)
    companion object {
        fun fromJson(o: JSONObject)=Match(o.getString("id"),o.optString("competition"),o.getLong("kickoff"),
            o.optString("home"),o.optString("away"),o.intOrNull("h"),o.intOrNull("a"),o.optString("status"),
            o.intOrNull("minute"),o.optString("venue"),o.optString("tv"),o.optString("source"),o.optInt("league"),o.optInt("season"),o.optString("liveScoreId"),o.optInt("homeLogoId"),o.optInt("awayLogoId"))
    }
}
fun normalize(s:String)=s.lowercase().replace(Regex("[^a-z0-9 ]")," ").split(Regex("\\s+")).filter { it.isNotBlank() && it !in setOf("fc","ac","as","ssc","us","calcio","club","football","cf") }.joinToString(" ")
fun sameTeam(a:String,b:String):Boolean {
    val x=normalize(a);val y=normalize(b)
    if(x.isBlank()||y.isBlank()) return false
    return x==y || (x.length>=4 && y.startsWith("$x ")) || (y.length>=4 && x.startsWith("$y "))
}
fun equivalent(a:Match,b:Match)=sameTeam(a.home,b.home)&&sameTeam(a.away,b.away) &&
    ((a.liveScoreId.isNotBlank()&&a.liveScoreId==b.liveScoreId) || (a.id.isNotBlank()&&a.id==b.id&&a.source==b.source) ||
        (a.kickoff>0&&b.kickoff>0&&kotlin.math.abs(a.kickoff-b.kickoff)<=Duration.ofMinutes(90).toMillis()))
// Do not turn a delayed alternative feed into a false VAR cancellation or reopen a completed match.
fun isProviderRegression(before:Match?,after:Match):Boolean {
    if(before==null||!equivalent(before,after))return false
    if(before.finished&&!after.finished&&after.status !in setOf("CANC","ABD"))return true
    if(before.source==after.source)return false
    if(before.live&&after.scheduled)return true
    if(before.minute!=null&&after.minute!=null&&after.minute<before.minute&&!after.finished)return true
    val known=before.homeGoals!=null&&before.awayGoals!=null
    if(known&&after.live&&(after.homeGoals==null||after.awayGoals==null))return true
    return known&&after.homeGoals!=null&&after.awayGoals!=null&&
        (after.homeGoals<before.homeGoals!!||after.awayGoals<before.awayGoals!!)
}
fun JSONObject.intOrNull(k:String)= if (!has(k)||isNull(k)) null else optInt(k)
fun JSONArray.objects()=(0 until length()).mapNotNull{optJSONObject(it)}
fun epoch(s:String)=runCatching{ Instant.parse(s).toEpochMilli() }.getOrDefault(0L)
data class Event(val minute:String,val type:String,val player:String,val team:String,val detail:String="")
data class ListedPlayer(val name:String,val number:Int?,val grid:String)
data class TeamLineup(val team:String,val formation:String,val starters:List<String>,val substitutes:List<String>,val positioned:List<ListedPlayer> = emptyList())
data class TeamStats(val label:String,val home:String,val away:String)
enum class DetailSection { EVENTS, STATS, LINEUPS }
data class DetailOrigin(val source:String,val observedAt:Long)
data class MatchDetail(val events:List<Event> = emptyList(),val lineups:List<TeamLineup> = emptyList(),val stats:List<TeamStats> = emptyList(),
    val origins:Map<DetailSection,DetailOrigin> = emptyMap(), val attemptedAt:Long=0, val cachedSections:Set<DetailSection> = emptySet()) {
    val hasData get()=events.isNotEmpty()||lineups.isNotEmpty()||stats.isNotEmpty()
    val complete get()=events.isNotEmpty()&&stats.isNotEmpty()&&lineups.size>=2&&lineups.all{it.starters.size>=11}
}
data class Standing(val rank:Int,val team:String,val played:Int,val difference:Int,val points:Int,val logoId:Int=0,val form:String="")
data class Snapshot(val matches:List<Match> = emptyList(),val updated:Long=0,val source:String="",val remaining:Int?=null,val note:String="",val stale:Boolean=false) {
    val active get()=matches.firstOrNull{it.live}
    val next get()=matches.filter{it.scheduled && it.kickoff>=System.currentTimeMillis()-3600000}.minByOrNull{it.kickoff}
    val recent get()=matches.filter{it.finished}.maxByOrNull{it.kickoff}
    fun json()=JSONObject().put("matches",JSONArray(matches.map{it.json()})).put("updated",updated).put("source",source).put("remaining",remaining?:JSONObject.NULL).put("note",note).put("stale",stale)
    companion object {
        fun read(o:JSONObject)=Snapshot(o.getJSONArray("matches").objects().map{Match.fromJson(it)},o.optLong("updated"),o.optString("source"),o.intOrNull("remaining"),o.optString("note"),o.optBoolean("stale",false))
    }
}
enum class Change{GOAL,CORRECTION,FINAL}
fun changes(before:Match?,after:Match):List<Change>{
    if(before==null||!equivalent(before,after)||before.finished||isProviderRegression(before,after))return emptyList()
    val result=mutableListOf<Change>()
    if(before.homeGoals!=null&&before.awayGoals!=null&&after.homeGoals!=null&&after.awayGoals!=null&&(after.live||after.finished)){
        if(after.homeGoals<before.homeGoals||after.awayGoals<before.awayGoals)result+=Change.CORRECTION
        else if(after.homeGoals>before.homeGoals||after.awayGoals>before.awayGoals)result+=Change.GOAL
    }
    if(after.finished)result+=Change.FINAL
    return result
}
fun refreshSeconds(remaining:Int?,status:String?):Long=when{
    status !in setOf("1H","2H","HT","ET","BT","P","LIVE","IN_PLAY","PAUSED","WAITING")->300
    status=="HT"->180
    remaining==null->110
    remaining<=10->240
    remaining<30->160
    remaining<60->120
    else->95
}

/** Display rounded-up minutes so an ongoing countdown never reads zero before kickoff. */
fun widgetCountdown(delta:Long):String {
    val total=(delta.coerceAtLeast(0L)+59999L)/60000L
    val days=total/1440
    val hours=(total%1440)/60
    val minutes=total%60
    return if(days>0) "${days}g ${hours}h ${minutes}m" else "${hours}h ${minutes}m"
}

/** A live result is only current while the cache is younger than two expected
 * refresh intervals, with a five-minute floor for normal network delays.
 * Scheduled fixtures and final scores are not marked stale by cache age. */
fun widgetLiveStaleAt(snapshot:Snapshot,match:Match?):Long? {
    if(match?.live!=true||snapshot.stale||snapshot.updated<=0L)return null
    return snapshot.updated+(maxOf(300L,2*refreshSeconds(snapshot.remaining,match.status))*1000L)
}
fun widgetLiveIsStale(snapshot:Snapshot,match:Match?,now:Long):Boolean =
    match?.live==true&&(snapshot.stale||snapshot.updated<=0L||snapshot.updated>now||
        (widgetLiveStaleAt(snapshot,match)?.let{now>=it}==true))
/** Absolute time, unlike a relative age, stays truthful while the widget is not repainted. */
fun widgetLastUpdateLabel(updated:Long,now:Long):String {
    if(updated<=0L||updated>now)return "ULTIMO DATO"
    val zone=java.time.ZoneId.of("Europe/Rome")
    val time=Instant.ofEpochMilli(updated).atZone(zone)
    return "ULT. "+time.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm"))
}
