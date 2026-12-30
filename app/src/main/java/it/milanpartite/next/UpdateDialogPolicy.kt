package it.milanpartite.next

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

private val updateHash=Regex("[a-f0-9]{64}")
private const val releaseRoot="https://github.com/chrisquire80/milan-partite/releases/download/"

data class AppUpdate(val version:String,val code:Long,val url:String,val sha256:String,val bytes:Long,
                     val sidecarUrl:String,val sidecarSha256:String,val sidecarBytes:Long,val notes:String=""){
    val displayVersion get()=version+if(url.endsWith("-test.apk"))"-test" else ""
    val filename get()=url.substringAfterLast('/')
    // Notes are presentation only, not part of the transfer identity.
    val identity get()="$code|$url|$sha256|$bytes|$sidecarUrl|$sidecarSha256|$sidecarBytes"
    fun json()=JSONObject().put("version",version).put("code",code).put("url",url).put("sha256",sha256).put("bytes",bytes)
        .put("sidecar_url",sidecarUrl).put("sidecar_sha256",sidecarSha256).put("sidecar_bytes",sidecarBytes).put("notes",notes)
}
internal fun boundedUpdateNotes(raw:String):String=raw.asSequence()
    .filter{it=='\n'||it=='\t'||(!it.isISOControl()&&Character.getType(it)!=Character.FORMAT.toInt())}
    .take(6000).joinToString("").trim()

object UpdateCatalog {
    private val tag=Regex("^android-v(2)\\.(\\d{1,2})\\.(\\d{1,2})(-test)?$")
    private data class Candidate(val version:String,val code:Long,val tag:String,val file:String)
    private fun candidate(r:JSONObject,currentCode:Long,testChannel:Boolean):Candidate?{
        if(r.optBoolean("draft"))return null
        val t=r.optString("tag_name");val m=tag.matchEntire(t)?:return null
        val isTest=m.groupValues[4].isNotEmpty()
        if(isTest!=testChannel||r.optBoolean("prerelease")!=isTest)return null
        val version=m.groupValues.subList(1,4).joinToString(".")
        val code=20000L+m.groupValues[2].toInt()*100+m.groupValues[3].toInt()
        if(code<=currentCode)return null
        val file="milan-partite-$version"+(if(isTest)"-test" else "")+".apk"
        return Candidate(version,code,t,file)
    }
    fun latestEligibleCode(releases:JSONArray,currentCode:Long,testChannel:Boolean):Long?=
        releases.objects().mapNotNull{candidate(it,currentCode,testChannel)?.code}.maxOrNull()
    fun newest(releases:JSONArray,currentCode:Long,testChannel:Boolean):AppUpdate? =
        releases.objects().mapNotNull{r->
            val c=candidate(r,currentCode,testChannel)?:return@mapNotNull null
            val base=releaseRoot+c.tag+"/";val expected=base+c.file
            val assets=r.optJSONArray("assets")?.objects().orEmpty()
            val asset=assets.singleOrNull{it.optString("name")==c.file&&it.optString("browser_download_url")==expected}?:return@mapNotNull null
            val sidecar=assets.singleOrNull{it.optString("name")=="SHA256SUMS.txt"&&it.optString("browser_download_url")==base+"SHA256SUMS.txt"}?:return@mapNotNull null
            val digest=asset.optString("digest").removePrefix("sha256:").lowercase();val bytes=asset.optLong("size")
            val sideHash=sidecar.optString("digest").removePrefix("sha256:").lowercase();val sideBytes=sidecar.optLong("size")
            if(!digest.matches(updateHash)||bytes !in 1..100_000_000L||!sideHash.matches(updateHash)||sideBytes !in 1..4096L)return@mapNotNull null
            AppUpdate(c.version,c.code,expected,digest,bytes,base+"SHA256SUMS.txt",sideHash,sideBytes,boundedUpdateNotes(if(r.isNull("body"))"" else r.optString("body")))
        }.maxByOrNull{it.code}

    fun fromCache(o:JSONObject,currentCode:Long,testChannel:Boolean):AppUpdate?=runCatching{
        val version=o.getString("version");val code=o.getLong("code");val suffix=if(testChannel)"-test" else ""
        val file="milan-partite-$version$suffix.apk";val t="android-v$version$suffix"
        fun asset(name:String,urlKey:String,hashKey:String,bytesKey:String)=JSONObject().put("name",name).put("browser_download_url",o.getString(urlKey)).put("digest","sha256:"+o.getString(hashKey)).put("size",o.getLong(bytesKey))
        val release=JSONObject().put("tag_name",t).put("prerelease",testChannel).put("body",o.optString("notes"))
            .put("assets",JSONArray().put(asset(file,"url","sha256","bytes")).put(asset("SHA256SUMS.txt","sidecar_url","sidecar_sha256","sidecar_bytes")))
        newest(JSONArray().put(release),currentCode,testChannel)?.takeIf{it.code==code}
    }.getOrNull()
}

internal fun validUpdateSidecar(raw:String,expectedSha:String,expectedFilename:String):Boolean{
    if(raw.length>4096||!expectedSha.matches(updateHash))return false
    val single=raw.removeSuffix("\n").removeSuffix("\r")
    return single=="$expectedSha  $expectedFilename"||single=="$expectedSha *$expectedFilename"
}
internal const val UPDATE_FRESH_MS=6*60*60*1000L
internal const val UPDATE_SNOOZE_MS=24*60*60*1000L
internal fun freshUpdateCheck(now:Long,lastSuccess:Long,lastAttempt:Long,checkedBuild:Int,installedBuild:Int)=
    checkedBuild==installedBuild&&lastSuccess>0&&lastSuccess>=lastAttempt&&now>=lastSuccess&&now-lastSuccess<UPDATE_FRESH_MS
internal data class UpdateDismissals(val skippedCode:Long=0,val snoozedCode:Long=0,val snoozedUntil:Long=0){
    fun allows(code:Long,now:Long,manual:Boolean)=manual||(code!=skippedCode&&(code!=snoozedCode||snoozedUntil<=now||snoozedUntil-now>UPDATE_SNOOZE_MS))
}
internal fun autoOfferUpdate(enabled:Boolean,foreground:Boolean,safeHome:Boolean,fresh:Boolean,shown:Boolean)=
    enabled&&foreground&&safeHome&&fresh&&!shown

internal enum class UpdateTransferStage{IDLE,DOWNLOADING,READY,INSTALLING,ERROR}
internal data class UpdateTransfer(val key:String="",val generation:Long=0,val stage:UpdateTransferStage=UpdateTransferStage.IDLE,val progress:Int=0,val error:String=""){
    val busy get()=stage==UpdateTransferStage.DOWNLOADING||stage==UpdateTransferStage.INSTALLING
    fun start(key:String)=if(busy)this else UpdateTransfer(key,generation+1,UpdateTransferStage.DOWNLOADING)
    fun advance(id:Long,percent:Int)=if(id==generation&&stage==UpdateTransferStage.DOWNLOADING)copy(progress=percent.coerceIn(progress,99)) else this
    fun ready(id:Long)=if(id==generation&&stage==UpdateTransferStage.DOWNLOADING)copy(stage=UpdateTransferStage.READY,progress=100) else this
    fun fail(id:Long,message:String)=if(id==generation&&busy)copy(stage=UpdateTransferStage.ERROR,error=message,progress=0) else this
    fun cancel()=UpdateTransfer(generation=generation+1)
    fun canInstall(key:String)=this.key==key&&stage==UpdateTransferStage.READY
    fun installing()=if(stage==UpdateTransferStage.READY)copy(stage=UpdateTransferStage.INSTALLING)else this
    fun returnToReady()=if(stage==UpdateTransferStage.INSTALLING)copy(stage=UpdateTransferStage.READY)else this
}
internal data class UpdateFileStamp(val bytes:Long,val modified:Long,val fileKey:String)
internal class InstallAuthorization(private val key:String,private val stamp:UpdateFileStamp,private val issuedAt:Long){
    private val consumed=AtomicBoolean(false)
    fun consume(key:String,stamp:UpdateFileStamp,now:Long,foreground:Boolean):Boolean=
        consumed.compareAndSet(false,true)&&foreground&&this.key==key&&this.stamp==stamp&&now>=issuedAt&&now-issuedAt<15000L
}
