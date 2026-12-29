package it.milanpartite.next

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Public MCP service, free for personal non-commercial use; no API-Football key is sent. */
object LiveScoreMcp {
    private var session:String?=null
    private var protocol="2025-03-26"
    private var requestId=0
    @Synchronized fun tool(name:String,args:JSONObject):JSONObject {
        if(session==null){
            val init=rpc("initialize",JSONObject().put("protocolVersion",protocol).put("capabilities",JSONObject())
                .put("clientInfo",JSONObject().put("name","Milan Partite").put("version","2.0.1")))
            protocol=init.optString("protocolVersion",protocol)
            rpc("notifications/initialized",JSONObject(),true)
        }
        try {
            val result=rpc("tools/call",JSONObject().put("name",name).put("arguments",args))
            if(result.optBoolean("isError"))throw ApiFailure(502,"LiveScore MCP: dati non disponibili")
            return result
        } catch(e:Exception){session=null;throw e}
    }
    private fun rpc(method:String,params:JSONObject,notification:Boolean=false):JSONObject {
        val id=++requestId
        val body=JSONObject().put("jsonrpc","2.0").put("method",method).put("params",params)
        if(!notification)body.put("id",id)
        val c=URL("https://livescoremcp.com/mcp").openConnection() as HttpURLConnection
        c.connectTimeout=12000;c.readTimeout=16000;c.instanceFollowRedirects=false
        c.requestMethod="POST";c.doOutput=true
        c.setRequestProperty("Accept","application/json, text/event-stream")
        c.setRequestProperty("Content-Type","application/json")
        c.setRequestProperty("MCP-Protocol-Version",protocol)
        session?.let{c.setRequestProperty("Mcp-Session-Id",it)}
        try{
            c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
            val status=c.responseCode
            if(status !in 200..299)throw ApiFailure(status,"LiveScore MCP: HTTP $status")
            c.getHeaderField("Mcp-Session-Id")?.let{session=it}
            if(notification)return JSONObject()
            val response=c.inputStream.bufferedReader(Charsets.UTF_8).use{reader->
                if(c.contentType.orEmpty().contains("text/event-stream")){
                    var found:JSONObject?=null
                    var total=0
                    while(found==null){
                        val line=reader.readLine()?:break
                        total+=line.length
                        if(total>2_000_000)throw ApiFailure(413,"Risposta LiveScore troppo grande")
                        if(line.startsWith("data:")){
                            val row=runCatching{JSONObject(line.substringAfter("data:").trim())}.getOrNull()
                            if(row?.optInt("id")==id)found=row
                        }
                    }
                    found?:throw ApiFailure(502,"Risposta LiveScore incompleta")
                }else{
                    val b=CharArray(4096);val out=StringBuilder()
                    while(true){val n=reader.read(b);if(n<0)break;if(out.length+n>2_000_000)throw ApiFailure(413,"Risposta LiveScore troppo grande");out.append(b,0,n)}
                    JSONObject(out.toString())
                }
            }
            return response.optJSONObject("result")?:throw ApiFailure(502,"Risposta LiveScore non valida")
        }finally{c.disconnect()}
    }
}
class LiveScore:Provider {
    override val name="LiveScore MCP"
    private fun request(tool:String,args:JSONObject)=LiveScoreMcp.tool(tool,args.put("format","text").put("language","en"))
    private fun content(result:JSONObject)=result.optJSONArray("content")?.objects().orEmpty().firstOrNull{it.optString("type")=="text"}?.optString("text").orEmpty()
    override fun schedule():Pair<List<Match>,Int?> {
        val matches=parseTeam(content(request("get_team",JSONObject().put("id","11938").put("squad",false).put("timezone","UTC"))))
        if(matches.isEmpty())throw ApiFailure(502,"LiveScore: calendario non disponibile")
        return matches to null
    }
    private fun matchText(id:String)=content(request("get_match",JSONObject().put("id",id).put("h2h",false).put("timezone","UTC")))
    override fun live(existing:Match):Pair<List<Match>,Int?> {
        val id=if(existing.source==name)existing.id else existing.liveScoreId
        if(id.isBlank())return schedule()
        val match=parseMatch(matchText(id),existing.copy(id=id,source=name,liveScoreId=id))
        return listOf(match) to null
    }
    override fun detail(match:Match):MatchDetail {
        val id=if(match.source==name)match.id else match.liveScoreId
        return if(id.isBlank())MatchDetail() else parseDetail(matchText(id),match)
    }
    override fun standings(leagueId:Int,season:Int):List<Standing> {
        val data=request("get_standings",JSONObject().put("league_key","ItalySerieA"))
            .optJSONObject("structuredContent")?:throw ApiFailure(502,"Classifica LiveScore non disponibile")
        return parseStandingsTable(data)
    }
    companion object {
        internal fun parseStandingsTable(data:JSONObject):List<Standing> =
            data.optJSONArray("table")?.objects().orEmpty().mapNotNull{row->
                val name=row.optString("team").takeIf{it.isNotBlank()&&it!="null"}?:return@mapNotNull null
                val rank=strictTableInt(row,"position")?.takeIf{it>0}?:return@mapNotNull null
                val played=strictTableInt(row,"played")?.takeIf{it>=0}?:return@mapNotNull null
                val difference=strictTableInt(row,"goalDifference")?:return@mapNotNull null
                val points=strictTableInt(row,"points")?:return@mapNotNull null
                val form=row.optString("form").takeIf{parseLeagueForm(it).isNotEmpty()}.orEmpty()
                Standing(rank,name,played,difference,points,form=form)
            }

        private val dateTime=DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm")
        private val line=Regex("^- (\\d{2}/\\d{2}/\\d{4}) ([^·]+) · (.+?) · match ([A-Za-z0-9_]+) · https://football-mania\\.com/[^ ]+ \\((.+)\\)$")
        private val score=Regex("^(.+?) (\\d+) - (\\d+) (.+)$")
        private fun kickoff(date:String,time:String)=runCatching{LocalDateTime.parse("$date $time",dateTime).toInstant(ZoneOffset.UTC).toEpochMilli()}.getOrDefault(0L)
        private fun milan(s:String)=s.equals("AC Milan",true)||s.equals("Milan",true)
        fun parseTeam(text:String):List<Match> = text.lineSequence().mapNotNull{row->
            val m=line.matchEntire(row.trim())?:return@mapNotNull null
            val (date,phase,teams,id,competition)=m.destructured
            val scored=score.matchEntire(teams)
            val split=teams.split(" vs ",limit=2)
            val h=scored?.groupValues?.get(1)?:split.getOrNull(0).orEmpty()
            val a=scored?.groupValues?.get(4)?:split.getOrNull(1).orEmpty()
            if(!milan(h)&&!milan(a))return@mapNotNull null
            val timed=Regex("\\d{2}:\\d{2}").matches(phase.trim())
            val at=kickoff(date,if(timed)phase.trim() else "12:00")
            if(at==0L)return@mapNotNull null
            val status=if(timed)"NS" else phase.trim().uppercase()
            Match(id,competition,at,h,a,scored?.groupValues?.get(2)?.toIntOrNull(),scored?.groupValues?.get(3)?.toIntOrNull(),status,null,source="LiveScore MCP",liveScoreId=id)
        }.distinctBy{it.id}.sortedBy{it.kickoff}.toList()
        fun parseMatch(text:String,base:Match):Match {
            if(text.isBlank())throw ApiFailure(502,"LiveScore: dettaglio non disponibile")
            val lines=text.lines()
            val head=lines.firstOrNull().orEmpty().split(" · ",limit=2)
            val s=score.matchEntire(head.firstOrNull().orEmpty())
            val phase=head.getOrNull(1)?.trim().orEmpty()
            val status=when {
                phase in setOf("FT","AET","PEN","HT","NS","TBD","CANC","PST","ABD")->phase
                phase.contains("live",true)||Regex("\\d+.*'").containsMatchIn(phase)->"LIVE"
                phase.equals("Finished",true)->"FT"
                else->base.status
            }
            val minute=Regex("^(\\d+)").find(phase)?.groupValues?.get(1)?.toIntOrNull()
            val date=Regex("(\\d{2}/\\d{2}/\\d{4}) (\\d{2}:\\d{2}) UTC").find(lines.getOrNull(1).orEmpty())
            return base.copy(kickoff=date?.let{kickoff(it.groupValues[1],it.groupValues[2])}?.takeIf{it>0}?:base.kickoff,
                homeGoals=s?.groupValues?.get(2)?.toIntOrNull()?:base.homeGoals,awayGoals=s?.groupValues?.get(3)?.toIntOrNull()?:base.awayGoals,status=status,minute=minute)
        }
        fun parseDetail(text:String,match:Match):MatchDetail {
            val events=mutableListOf<Event>();val teams=mutableListOf<TeamLineup>();val stats=mutableListOf<TeamStats>()
            fun validTeam(s:String)=sameTeam(s,match.home)||sameTeam(s,match.away)
            val title=text.lineSequence().firstOrNull().orEmpty().substringBefore(" · ")
            val scored=score.matchEntire(title)
            val names=if(scored!=null)listOf(scored.groupValues[1],scored.groupValues[4]) else title.split(" vs ",limit=2)
            // Refuse a recognized header belonging to another fixture.
            if(names.size==2&&(!sameTeam(names[0],match.home)||!sameTeam(names[1],match.away)))return MatchDetail()
            var section=""
            for(raw in text.lines()){
                val row=raw.trim()
                if(row.isEmpty())continue
                if(row.endsWith(":")&&!row.startsWith("-") ){
                    section=when(row.lowercase()){
                        "events:"->"events"
                        "line-ups:","lineups:","line-ups (confirmed):"->"lineups"
                        "statistics (home - away):","statistics (home – away):"->"stats"
                        else->""
                    };continue
                }
                when(section){
                    "events"->Regex("^-\\s+(\\d+(?:\\+\\d+)?)['’]\\s+(Own goal|Yellow red card|Second yellow card|Yellow card|Red card|Goal|Penalty|Substitution|VAR)\\s+(.+?) \\((.+?)\\)(.*)$",RegexOption.IGNORE_CASE).matchEntire(row)?.let{m->
                        if(validTeam(m.groupValues[4]))events+=Event(m.groupValues[1],m.groupValues[2],m.groupValues[3],m.groupValues[4],m.groupValues[5].trim())
                    }
                    "lineups"->{
                        val parts=row.removePrefix("- ").split(": ",limit=2)
                        if(parts.size==2&&validTeam(parts[0])){
                            val players=parts[1].split(",").mapNotNull{rawPlayer->
                                val p=rawPlayer.trim()
                                if(p.isBlank()||p.lowercase() in setOf("n/a","none","unknown","not available","—","-","null"))return@mapNotNull null
                                val numbered=Regex("^(\\d{1,3})\\s+(.+)$").matchEntire(p)
                                ListedPlayer(numbered?.groupValues?.get(2)?:p,numbered?.groupValues?.get(1)?.toIntOrNull(),"")
                            }
                            if(players.isNotEmpty())teams+=TeamLineup(parts[0],"",players.map{it.name},emptyList(),players)
                        }
                    }
                    "stats"->Regex("^-\\s+(.+?):\\s+(.+?)\\s+[-–]\\s+(.+)$").matchEntire(row)?.let{m->
                        fun missing(s:String)=s.trim().lowercase() in setOf("","n/a","null","none","-","—")
                        val h=if(missing(m.groupValues[2]))"—" else m.groupValues[2]
                        val a=if(missing(m.groupValues[3]))"—" else m.groupValues[3]
                        if(h!="—"||a!="—")stats+=TeamStats(m.groupValues[1],h,a)
                    }
                }
            }
            return MatchDetail(events.distinct(),teams.groupBy{normalize(it.team)}.values.map{rows->rows.maxBy{it.starters.size}},stats.distinctBy{it.label.lowercase()})
        }
    }
}
