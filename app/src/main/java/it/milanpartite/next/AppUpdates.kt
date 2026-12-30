package it.milanpartite.next

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.FileProvider
import org.json.JSONArray
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

internal class UpdateOfficialUnconfirmed(message:String):Exception(message)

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
                val out=ByteArrayOutputStream();val buf=ByteArray(8192)
                while(true){val n=input.read(buf);if(n<0)break;if(out.size()+n>2_000_000)throw ApiFailure(413,"Elenco versioni troppo grande");out.write(buf,0,n)}
                out.toString("UTF-8")
            }
            val releases=JSONArray(raw);val current=BuildConfig.VERSION_CODE.toLong();val testChannel=BuildConfig.APPLICATION_ID.endsWith(".test")
            val newest=UpdateCatalog.newest(releases,current,testChannel)
            if(UpdateCatalog.latestEligibleCode(releases,current,testChannel)!=newest?.code)
                throw ApiFailure(400,"Metadati dell’aggiornamento incompleti. Riprova.")
            return newest
        }finally{conn.disconnect()}
    }
    private fun metadata(update:AppUpdate){
        require(UpdateCatalog.fromCache(update.json(),BuildConfig.VERSION_CODE.toLong(),BuildConfig.APPLICATION_ID.endsWith(".test"))?.identity==update.identity){"Metadati APK non validi"}
    }
    private inline fun <T> asset(start:String,cancel:()->Unit,read:(HttpURLConnection)->T):T{
        var url=URL(start)
        for(i in 0..5){
            cancel()
            require(url.protocol=="https"&&url.host in hosts&&url.userInfo==null&&(url.port==-1||url.port==443)&&url.ref==null)
            val c=url.openConnection() as HttpURLConnection
            c.connectTimeout=15000;c.readTimeout=25000;c.instanceFollowRedirects=false;c.setRequestProperty("User-Agent","MilanPartite")
            try{
                val status=c.responseCode
                if(status in 300..399){url=URL(url,c.getHeaderField("Location")?:throw ApiFailure(502,"Download non disponibile"));continue}
                if(status!=200)throw ApiFailure(status,"Download non disponibile")
                return read(c)
            }finally{c.disconnect()}
        }
        throw ApiFailure(502,"Troppi reindirizzamenti")
    }
    private fun MessageDigest.hex()=digest().joinToString(""){"%02x".format(it)}
    private fun checkSidecar(update:AppUpdate,cancel:()->Unit){
        val data=asset(update.sidecarUrl,cancel){c->
            c.inputStream.use{input->
                val out=ByteArrayOutputStream();val buf=ByteArray(1024)
                while(true){cancel();val n=input.read(buf);if(n<0)break;if(out.size()+n>update.sidecarBytes||out.size()+n>4096)throw ApiFailure(413,"Dimensione checksum non valida");out.write(buf,0,n)}
                out.toByteArray()
            }
        }
        val sum=MessageDigest.getInstance("SHA-256").apply{update(data)}.hex()
        if(data.size.toLong()!=update.sidecarBytes||sum!=update.sidecarSha256||!validUpdateSidecar(data.toString(Charsets.UTF_8),update.sha256,update.filename))
            throw ApiFailure(400,"Checksum della release non valido")
    }
    // Each operation owns only its UUID-like temporary file, never any shared file or user data.
    internal class StagedApk internal constructor(internal val file:File,internal val update:AppUpdate){
        fun discard(){file.delete()}
    }
    internal fun download(context:Context,update:AppUpdate,cancel:()->Unit,progress:(Int)->Unit):StagedApk{
        metadata(update);checkSidecar(update,cancel);cancel()
        val dir=File(context.cacheDir,"updates").apply{mkdirs()}.canonicalFile
        require(dir.isDirectory)
        val tmp=File.createTempFile("milan-update-",".part",dir)
        val out=File(dir,tmp.name.removeSuffix(".part")+".apk")
        var promoted=false;var returned=false
        try{
            asset(update.url,cancel){c->
                val hash=MessageDigest.getInstance("SHA-256");var count=0L;var last=-1
                c.inputStream.use{input->tmp.outputStream().use{output->
                    val buf=ByteArray(32768)
                    while(true){
                        cancel();val n=input.read(buf);if(n<0)break;count+=n
                        if(count>update.bytes)throw ApiFailure(413,"Dimensione APK non valida")
                        hash.update(buf,0,n);output.write(buf,0,n)
                        val pc=(count*100/update.bytes).toInt().coerceIn(0,99)
                        if(pc!=last){last=pc;progress(pc)}
                    }
                }}
                if(count!=update.bytes||hash.hex()!=update.sha256)throw ApiFailure(400,"Verifica integrità APK non riuscita")
            }
            cancel()
            // Inspect the exact private APK before marking the download ready. No overwrite.
            Files.move(tmp.toPath(),out.toPath());promoted=true
            verifyPackage(context,out,update);cancel()
            returned=true;return StagedApk(out,update)
        }finally{tmp.delete();if(promoted&&!returned)out.delete()}
    }
    @Suppress("DEPRECATION")
    private fun verifyPackage(context:Context,file:File,update:AppUpdate){
        val pm=context.packageManager
        val flag=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val apk=pm.getPackageArchiveInfo(file.absolutePath,flag)?:throw ApiFailure(400,"APK non riconosciuto")
        val installed=pm.getPackageInfo(context.packageName,flag)
        val version=if(Build.VERSION.SDK_INT>=28)apk.longVersionCode else apk.versionCode.toLong()
        if(apk.packageName!=context.packageName||version!=update.code||version<=BuildConfig.VERSION_CODE||apk.versionName!=update.displayVersion)throw ApiFailure(400,"APK non compatibile")
        val a=if(Build.VERSION.SDK_INT>=28)apk.signingInfo?.apkContentsSigners else apk.signatures
        val b=if(Build.VERSION.SDK_INT>=28)installed.signingInfo?.apkContentsSigners else installed.signatures
        if(a.isNullOrEmpty()||b.isNullOrEmpty()||a.toSet()!=b.toSet())throw ApiFailure(403,"Firma APK diversa da quella installata. Aggiornamento bloccato.")
    }
    private fun stamp(context:Context,file:File):UpdateFileStamp{
        val directory=File(context.cacheDir,"updates").canonicalFile
        require(file.absoluteFile==file.canonicalFile&&file.parentFile==directory&&file.name.startsWith("milan-update-")&&file.name.endsWith(".apk"))
        val attrs=Files.readAttributes(file.toPath(),BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
        require(attrs.isRegularFile)
        return UpdateFileStamp(attrs.size(),attrs.lastModifiedTime().toMillis(),attrs.fileKey()?.toString().orEmpty())
    }
    // Called on IO only after an explicit install click. Rehash and recheck identity/signers;
    // the resulting one-use authorization is bound to the exact staged APK and expires promptly.
    internal fun prepareInstall(context:Context,staged:StagedApk,update:AppUpdate,foregroundEpoch:Long,cancel:()->Unit):InstallAuthorization{
        metadata(update);require(staged.update.identity==update.identity);cancel()
        // Re-resolve the official release on every explicit installation tap. A cached or
        // previously verified APK cannot authorize an install if the release was withdrawn,
        // replaced, superseded or its checksum changed. Fail closed on network errors.
        try{
            if(!sameCurrentUpdateForInstall(update,check()))throw ApiFailure(400,"Versione non più confermata su GitHub. Controlla di nuovo.")
            checkSidecar(update,cancel)
        }catch(e:CancellationException){throw e}
        catch(e:Exception){throw UpdateOfficialUnconfirmed(if(e is ApiFailure)e.message.orEmpty().ifBlank{"Versione non confermata da GitHub. Controlla di nuovo."} else "Impossibile confermare la versione su GitHub. Controlla di nuovo.")}
        cancel()
        val before=stamp(context,staged.file)
        if(before.bytes!=update.bytes)throw ApiFailure(400,"Dimensione APK non valida")
        val hash=MessageDigest.getInstance("SHA-256");var count=0L
        staged.file.inputStream().use{input->val buf=ByteArray(32768);while(true){cancel();val n=input.read(buf);if(n<0)break;count+=n;if(count>update.bytes)throw ApiFailure(413,"Dimensione APK non valida");hash.update(buf,0,n)}}
        if(count!=update.bytes||hash.hex()!=update.sha256)throw ApiFailure(400,"Verifica integrità APK non riuscita")
        verifyPackage(context,staged.file,update);cancel()
        if(stamp(context,staged.file)!=before)throw ApiFailure(400,"APK cambiato durante la verifica")
        return InstallAuthorization(update.identity,before,SystemClock.elapsedRealtime(),foregroundEpoch)
    }
    internal fun launchInstaller(context:Context,staged:StagedApk,update:AppUpdate,authorization:InstallAuthorization,foreground:Boolean,currentEpoch:Long,launch:(Intent)->Unit){
        require(staged.update.identity==update.identity&&context.packageManager.canRequestPackageInstalls())
        if(!authorization.consume(update.identity,stamp(context,staged.file),SystemClock.elapsedRealtime(),foreground,currentEpoch))
            throw ApiFailure(400,"Verifica scaduta. Riprova l’installazione.")
        val uri=FileProvider.getUriForFile(context,"${context.packageName}.updates",staged.file)
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
