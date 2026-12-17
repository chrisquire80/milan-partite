package it.milanpartite.next

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Club marks identify teams only. Public API-Sports media URLs need no API token. */
object TeamCrests {
    private val known=mapOf("milan" to 489,"como" to 895,"como 1907" to 895,"inter" to 505,
        "internazionale" to 505,"inter milan" to 505,"napoli" to 492,"juventus" to 496,"roma" to 497,
        "atalanta" to 499,"lazio" to 487,"bologna" to 500,"fiorentina" to 502,"udinese" to 494,
        "torino" to 503,"sassuolo" to 488,"genoa" to 495,"parma" to 523,"venezia" to 517,
        "cagliari" to 490,"lecce" to 867,"frosinone" to 512,"monza" to 1579,
        "verona" to 504,"hellas verona" to 504)
    fun idFor(name:String)=known[normalize(name)]
    private val memory=LruCache<Int,Bitmap>(40)
    fun cached(id:Int):Bitmap?=memory.get(id)
    private val mutex=Mutex()
    private val failed=mutableMapOf<Int,Long>()
    private fun decode(bytes:ByteArray):Bitmap?{
        if(bytes.isEmpty()||bytes.size>262144)return null
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        if(bounds.outWidth<=0||bounds.outHeight<=0||bounds.outWidth>1024||bounds.outHeight>1024)return null
        val options=BitmapFactory.Options().apply{inSampleSize=if(maxOf(bounds.outWidth,bounds.outHeight)>512)2 else 1}
        return BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
    }
    suspend fun load(context:Context,id:Int):Bitmap?=withContext(Dispatchers.IO){
        if(id<=0)return@withContext null
        memory.get(id)?.let{return@withContext it}
        mutex.withLock{
            memory.get(id)?.let{return@withLock it}
            val dir=File(context.cacheDir,"team_crests").apply{mkdirs()}
            val file=File(dir,"$id.png")
            val local=runCatching{if(file.isFile&&file.length()<=262144)decode(file.readBytes()) else null}.getOrNull()
            if(local!=null&&System.currentTimeMillis()-file.lastModified()<30L*86400000){memory.put(id,local);return@withLock local}
            if((failed[id]?:0)>System.currentTimeMillis()-600000)return@withLock local
            val bitmap=runCatching{
                val conn=URL("https://media.api-sports.io/football/teams/$id.png").openConnection() as HttpURLConnection
                conn.connectTimeout=6000;conn.readTimeout=6000;conn.instanceFollowRedirects=false
                conn.setRequestProperty("Accept","image/png")
                try{
                    require(conn.responseCode==200)
                    val bytes=conn.inputStream.use{input->
                        val out=ByteArrayOutputStream();val buffer=ByteArray(4096)
                        while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=262144);out.write(buffer,0,n)}
                        out.toByteArray()
                    }
                    val result=decode(bytes)?:error("Invalid crest")
                    runCatching{file.writeBytes(bytes);dir.listFiles()?.sortedByDescending{it.lastModified()}?.drop(80)?.forEach{it.delete()}}
                    result
                }finally{conn.disconnect()}
            }.getOrNull()
            if(bitmap!=null){memory.put(id,bitmap);failed.remove(id);bitmap}
            else{failed[id]=System.currentTimeMillis();local}
        }
    }
}
