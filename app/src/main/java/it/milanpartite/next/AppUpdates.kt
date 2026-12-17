package it.milanpartite.next

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class AppUpdate(val version:String,val code:Long,val url:String,val sha256:String,val bytes:Long)
object UpdateCatalog {
    private val tag=Regex("^android-v(2)\\.(\\d{1,2})\\.(\\d{1,2})(-test)?$")
    fun newest(releases:JSONArray,currentCode:Long,testChannel:Boolean):AppUpdate? =
        releases.objects().mapNotNull{r->
            if(r.optBoolean("draft"))return@mapNotNull null
            val t=r.optString("tag_name")
            val m=tag.matchEntire(t)?:return@mapNotNull null
            val isTest=m.groupValues[4].isNotEmpty()
            if(isTest!=testChannel||(!testChannel&&r.optBoolean("prerelease")))return@mapNotNull null
            val version=m.groupValues.subList(1,4).joinToString(".")
            val code=20000L+m.groupValues[2].toInt()*100+m.groupValues[3].toInt()
            if(code<=currentCode)return@mapNotNull null
            val file="milan-partite-$version"+(if(isTest)"-test" else "")+".apk"
            val expected="https://github.com/chrisquire80/milan-partite/releases/download/$t/$file"
            val asset=r.optJSONArray("assets")?.objects().orEmpty().firstOrNull{it.optString("name")==file&&it.optString("browser_download_url")==expected}?:return@mapNotNull null
            val digest=asset.optString("digest").removePrefix("sha256:").lowercase()
            val bytes=asset.optLong("size")
            if(!digest.matches(Regex("[a-f0-9]{64}"))||bytes !in 1..100_000_000L)return@mapNotNull null
            AppUpdate(version,code,expected,digest,bytes)
        }.maxByOrNull{it.code}
}
object AppUpdates {
    private const val endpoint="https://api.github.com/repos/chrisquire80/milan-partite/releases?per_page=50"
    private val hosts=setOf("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com")
    fun check():AppUpdate?{
        val conn=URL(endpoint).openConnection() as HttpURLConnection
        conn.connectTimeout=10000;conn.readTimeout=16000;conn.instanceFollowRedirects=false
        conn.setRequestProperty("Accept","application/vnd.github+json")
        conn.setRequestProperty("User-Agent","MilanPartite")
        try {
            if(conn.responseCode!=200)throw ApiFailure(conn.responseCode,"GitHub non disponibile")
            val raw=conn.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192)
                while(true){val n=input.read(buf);if(n<0)break;if(out.size()+n>2_000_000)throw ApiFailure(413,"Elenco versioni troppo grande");out.write(buf,0,n)}
                out.toString("UTF-8")
            }
            return UpdateCatalog.newest(JSONArray(raw),BuildConfig.VERSION_CODE.toLong(),BuildConfig.APPLICATION_ID.endsWith(".test"))
        }finally{conn.disconnect()}
    }
    fun download(context:Context,update:AppUpdate):File{
        val dir=File(context.cacheDir,"updates").apply{mkdirs()}
        val out=File(dir,"milan-partite-${update.version}.apk")
        val tmp=File(dir,"update-part.apk")
        tmp.delete()
        try{
            var url=URL(update.url)
            for(i in 0..5){
                require(url.protocol=="https"&&url.host in hosts&&url.userInfo==null)
                val c=url.openConnection() as HttpURLConnection
                c.connectTimeout=15000;c.readTimeout=25000;c.instanceFollowRedirects=false
                c.setRequestProperty("User-Agent","MilanPartite")
                try{
                    val status=c.responseCode
                    if(status in 300..399){
                        url=URL(url,c.getHeaderField("Location")?:throw ApiFailure(502,"Download non disponibile"))
                        continue
                    }
                    if(status!=200)throw ApiFailure(status,"Download non disponibile")
                    val hash=MessageDigest.getInstance("SHA-256");var count=0L
                    c.inputStream.use{input->tmp.outputStream().use{output->
                        val buf=ByteArray(32768)
                        while(true){val n=input.read(buf);if(n<0)break;count+=n;if(count>update.bytes)throw ApiFailure(413,"Dimensione APK non valida");hash.update(buf,0,n);output.write(buf,0,n)}
                    }}
                    val sum=hash.digest().joinToString(""){"%02x".format(it)}
                    if(count!=update.bytes||sum!=update.sha256)throw ApiFailure(400,"Verifica integrità APK non riuscita")
                    verifyPackage(context,tmp,update)
                    out.delete()
                    if(!tmp.renameTo(out))throw ApiFailure(500,"Impossibile salvare APK")
                    return out
                }finally{c.disconnect()}
            }
            throw ApiFailure(502,"Troppi reindirizzamenti")
        }finally{tmp.delete()}
    }
    @Suppress("DEPRECATION")
    private fun verifyPackage(context:Context,file:File,update:AppUpdate){
        val pm=context.packageManager
        val flag=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val apk=pm.getPackageArchiveInfo(file.absolutePath,flag)?:throw ApiFailure(400,"APK non riconosciuto")
        val installed=pm.getPackageInfo(context.packageName,flag)
        val version=if(Build.VERSION.SDK_INT>=28)apk.longVersionCode else apk.versionCode.toLong()
        if(apk.packageName!=context.packageName||version!=update.code||version<=BuildConfig.VERSION_CODE)throw ApiFailure(400,"APK non compatibile")
        val a=if(Build.VERSION.SDK_INT>=28)apk.signingInfo?.apkContentsSigners else apk.signatures
        val b=if(Build.VERSION.SDK_INT>=28)installed.signingInfo?.apkContentsSigners else installed.signatures
        if(a.isNullOrEmpty()||b.isNullOrEmpty()||a.toSet()!=b.toSet())throw ApiFailure(403,"Firma diversa: serve una reinstallazione con la chiave definitiva.")
    }
    fun install(context:Context,file:File,update:AppUpdate){
        verifyPackage(context,file,update)
        val uri=FileProvider.getUriForFile(context,"${context.packageName}.updates",file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
