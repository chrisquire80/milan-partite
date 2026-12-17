package it.milanpartite.next

import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

class ApiFailure(val code:Int, message:String):Exception(message)
data class Payload(val json:JSONObject,val remaining:Int?)
object Http {
    fun json(url:String,headers:Map<String,String> = emptyMap(),body:JSONObject?=null):Payload {
        require(url.startsWith("https://"))
        val conn=URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout=12000;conn.readTimeout=16000
        conn.instanceFollowRedirects=false
        conn.setRequestProperty("Accept","application/json")
        headers.forEach{(key,value)->conn.setRequestProperty(key,value)}
        try {
            if(body!=null){conn.requestMethod="POST";conn.doOutput=true;conn.setRequestProperty("Content-Type","application/json");conn.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}}
            val code=conn.responseCode
            if(code !in 200..299)throw ApiFailure(code,when(code){401,403->"Credenziale non valida o accesso negato";429->"Limite richieste raggiunto";else->"Servizio non disponibile (HTTP $code)"})
            val bytes=conn.inputStream.use{stream-> val out=java.io.ByteArrayOutputStream(); val buf=ByteArray(8192);while(true){val n=stream.read(buf);if(n<0)break;if(out.size()+n>6_000_000)throw ApiFailure(413,"Risposta troppo grande");out.write(buf,0,n)};out.toString("UTF-8")}
            return Payload(JSONObject(bytes),conn.getHeaderField("x-ratelimit-requests-remaining")?.toIntOrNull())
        } finally {conn.disconnect()}
    }
}
interface Provider {
    val name:String
    fun schedule():Pair<List<Match>,Int?>
    fun live(existing:Match):Pair<List<Match>,Int?> = schedule()
    fun detail(match:Match)=MatchDetail()
    fun standings(leagueId:Int,season:Int)=emptyList<Standing>()
}
class ApiFootball(private val token:String, private val quota:(Int?)->Unit = {}):Provider {
    override val name="API-Football"
    private fun get(path:String):Payload {
        val p=Http.json("https://v3.football.api-sports.io/$path",mapOf("x-apisports-key" to token))
        quota(p.remaining)
        val e=p.json.opt("errors")
        if((e is JSONObject && e.length()>0)||(e is JSONArray && e.length()>0)){
            val msg=e.toString().lowercase()
            if(msg.contains("free plans")||msg.contains("season"))throw ApiFailure(403,"API-Football: dati non inclusi nel piano corrente; chiave non necessariamente errata")
            if(msg.contains("token")||msg.contains("key"))throw ApiFailure(401,"API-Football: chiave non valida")
            throw ApiFailure(if(listOf("limit","quota","requests","rate").any{msg.contains(it)})429 else 400,"API-Football: richiesta non disponibile (quota, stagione o chiave)")
        }
        return p
    }
    private fun fixtures(path:String):Pair<List<Match>,Int?> {
        val p=get(path)
        return (p.json.optJSONArray("response")?:JSONArray()).objects().mapNotNull(::parse) to p.remaining
    }
    override fun schedule():Pair<List<Match>,Int?>{
        val now=LocalDate.now();val season=if(now.monthValue>=7)now.year else now.year-1
        return fixtures("fixtures?team=489&season=$season&from=${now.minusDays(50)}&to=${now.plusDays(90)}")
    }
    override fun live(existing:Match):Pair<List<Match>,Int?> {
        if(existing.source==name)return fixtures("fixtures?id=${existing.id}")
        val date=java.time.Instant.ofEpochMilli(existing.kickoff).atZone(java.time.ZoneId.of("Europe/Rome")).toLocalDate()
        val today=LocalDate.now(java.time.ZoneId.of("Europe/Rome"))
        if(kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(today,date))>1)throw ApiFailure(403,"API-Football: partita fuori dalla finestra live")
        val (rows,remaining)=fixtures("fixtures?date=$date&timezone=Europe/Rome")
        return rows.filter{equivalent(it,existing)}.map{it.copy(liveScoreId=existing.liveScoreId.ifBlank{if(existing.source=="LiveScore MCP")existing.id else ""})} to remaining
    }
    fun testKey():String {
        val data=get("status").json.optJSONObject("response")?:throw ApiFailure(502,"Stato chiave non disponibile")
        val sub=data.optJSONObject("subscription")?:JSONObject()
        if(!sub.optBoolean("active"))throw ApiFailure(403,"Abbonamento API-Football non attivo")
        val requests=data.optJSONObject("requests")?:JSONObject()
        return "Chiave valida · ${sub.optString("plan")} · ${requests.optInt("current")}/${requests.optInt("limit_day")} richieste"
    }
    override fun detail(match:Match):MatchDetail {
        if(match.source!=name)return MatchDetail()
        val p=get("fixtures?id=${match.id}").json.optJSONArray("response")?.optJSONObject(0)?:return MatchDetail()
        val events=p.optJSONArray("events")?.objects().orEmpty().map{e->
            val t=e.optJSONObject("time")?:JSONObject()
            Event(t.optString("elapsed")+(if(t.isNull("extra")||!t.has("extra"))"" else "+${t.optInt("extra")}"),e.optString("type"),e.optJSONObject("player")?.optString("name").orEmpty(),e.optJSONObject("team")?.optString("name").orEmpty(),e.optString("detail"))
        }
        val lineups=p.optJSONArray("lineups")?.objects().orEmpty().map{l->
            fun names(k:String)=l.optJSONArray(k)?.objects().orEmpty().mapNotNull{it.optJSONObject("player")?.optString("name")}
            TeamLineup(l.optJSONObject("team")?.optString("name").orEmpty(),l.optString("formation"),names("startXI"),names("substitutes"),l.optJSONArray("startXI")?.objects().orEmpty().mapNotNull{it.optJSONObject("player")}.map{ListedPlayer(it.optString("name"),it.intOrNull("number"),it.optString("grid"))})
        }
        val all=p.optJSONArray("statistics")?.objects().orEmpty()
        fun stats(i:Int)=all.getOrNull(i)?.optJSONArray("statistics")?.objects().orEmpty().associate{it.optString("type") to if(it.isNull("value"))"—" else it.optString("value")}
        val home=all.indexOfFirst{sameTeam(it.optJSONObject("team")?.optString("name").orEmpty(),match.home)}
        val away=all.indexOfFirst{sameTeam(it.optJSONObject("team")?.optString("name").orEmpty(),match.away)}
        val h=stats(home);val a=stats(away)
        return MatchDetail(events,lineups,(h.keys+a.keys).map{TeamStats(it,h[it]?:"—",a[it]?:"—")})
    }
    override fun standings(leagueId:Int,season:Int):List<Standing>{
        val response=get("standings?league=$leagueId&season=$season").json.optJSONArray("response")?:return emptyList()
        val table=response.optJSONObject(0)?.optJSONObject("league")?.optJSONArray("standings")?.optJSONArray(0)?:return emptyList()
        return table.objects().map{Standing(it.optInt("rank"),it.optJSONObject("team")?.optString("name").orEmpty(),it.optJSONObject("all")?.optInt("played")?:0,it.optInt("goalsDiff"),it.optInt("points"),it.optJSONObject("team")?.optInt("id")?:0)}
    }
    companion object {
        fun parse(o:JSONObject):Match? {
            val f=o.optJSONObject("fixture")?:return null;val teams=o.optJSONObject("teams")?:return null
            val h=teams.optJSONObject("home")?:return null;val a=teams.optJSONObject("away")?:return null
            if(h.optInt("id")!=489&&a.optInt("id")!=489)return null
            val goals=o.optJSONObject("goals")?:JSONObject();val l=o.optJSONObject("league")?:JSONObject();val s=f.optJSONObject("status")?:JSONObject()
            return Match(f.optInt("id").toString(),l.optString("name"),f.optLong("timestamp")*1000,h.optString("name"),a.optString("name"),goals.intOrNull("home"),goals.intOrNull("away"),s.optString("short"),s.intOrNull("elapsed"),f.optJSONObject("venue")?.optString("name").orEmpty(),source="API-Football",leagueId=l.optInt("id"),season=l.optInt("season"),homeLogoId=h.optInt("id"),awayLogoId=a.optInt("id"))
        }
    }
}
class FootballData(private val token:String):Provider {
    override val name="football-data.org"
    override fun schedule():Pair<List<Match>,Int?> {
        val now=LocalDate.now()
        val p=Http.json("https://api.football-data.org/v4/teams/98/matches?dateFrom=${now.minusDays(50)}&dateTo=${now.plusDays(90)}",mapOf("X-Auth-Token" to token))
        return p.json.optJSONArray("matches")?.objects().orEmpty().mapNotNull(::parse) to null
    }
    companion object {
        fun parse(o:JSONObject):Match?{
            val h=o.optJSONObject("homeTeam")?:return null;val a=o.optJSONObject("awayTeam")?:return null
            if(h.optInt("id")!=98&&a.optInt("id")!=98)return null
            val sc=o.optJSONObject("score")?.optJSONObject("fullTime")?:JSONObject()
            return Match(o.optInt("id").toString(),o.optJSONObject("competition")?.optString("name").orEmpty(),epoch(o.optString("utcDate")),h.optString("name"),a.optString("name"),sc.intOrNull("home"),sc.intOrNull("away"),o.optString("status"),o.intOrNull("minute"),source="football-data.org")
        }
    }
}
// Optional authorised HTTPS feed, normalized to the Match JSON schema. No scraping or secret forwarding.
class AuthorizedFeed(private val url:String):Provider {
    override val name="Feed autorizzato"
    override fun schedule():Pair<List<Match>,Int?> {
        val p=Http.json(url)
        val rows=p.json.getJSONArray("matches").objects().map{Match.fromJson(it).copy(source=name)}
        return rows.filter{it.kickoff>0&&(sameTeam(it.home,"Milan")||sameTeam(it.away,"Milan"))} to null
    }
}
