package music.luma

import android.app.Service
import android.content.*
import android.os.*
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.*
import java.io.File
import java.security.MessageDigest
import java.util.Base64

private val client=http.newBuilder().dns(object:Dns { override fun lookup(host:String):List<java.net.InetAddress> =
    Dns.SYSTEM.lookup(host).also { ips ->
        require(ips.none { it.isLoopbackAddress || it.isLinkLocalAddress || it.isSiteLocalAddress ||
            it.isAnyLocalAddress || it.isMulticastAddress || it.hostAddress.orEmpty().startsWith("fd",true) })
    }
}).followSslRedirects(false).build()

private val cardClient=client.newBuilder().followRedirects(false).build()

internal fun ceruUrl(input:String):HttpUrl {
    val key=input.filterNot{it.isWhitespace() || it=='\u200B'}
    require(Regex("CERU_KEY-[A-Za-z0-9_-]{16,256}").matches(key)){"请粘贴完整的 CERU_KEY- 卡密"}
    return "https://source.shiqianjiang.cn/api/script/lx".toHttpUrl()
        .newBuilder().addQueryParameter("key",key).build()
}

internal fun ceruScript(input:String):String {
    val request=Request.Builder().url(ceruUrl(input)).header("Cache-Control","no-store").build()
    return try{
        cardClient.newCall(request).execute().use { response ->
            when(response.code){
                401,403 -> error("卡密无效、已过期或没有下载权限")
                429 -> error("请求过于频繁，请稍后重试")
            }
            check(response.isSuccessful){"插件下载失败（${response.code}）"}
            val source=response.body!!.source()
            check(!source.request(2_097_153)){"插件过大"}
            val raw=source.readUtf8().removePrefix("\uFEFF").trimStart()
            check(raw.length in 1..1048576 && !raw.startsWith("<") &&
                !raw.startsWith("{\"") && raw.contains("lx")){"未取得洛雪脚本，请检查卡密或联系服务商"}
            raw
        }
    }catch(_:java.io.IOException){error("无法连接聆澜，请检查网络后重试")}
}

fun download(url:String,options:JSONObject=JSONObject()):String {
    val req=Request.Builder().url(url)
    require(req.build().isHttps) { "仅支持 HTTPS" }
    options.optJSONObject("headers")?.let { headers ->
        for(k in headers.keys()) req.header(k,headers.getString(k))
    }
    val method=options.optString("method","GET").uppercase()
    val form=options.optJSONObject("form")
    val body=when {
        method=="GET" || method=="HEAD" -> null
        form!=null -> FormBody.Builder().apply{ for(k in form.keys())add(k,form.getString(k)) }.build()
        else -> options.optString("body").toRequestBody("application/json".toMediaType())
    }
    return client.newCall(req.method(method,body).build()).execute().use { response ->
        val source=response.body!!.source()
        require(!source.request(2_097_153)) { "响应过大" }
        val raw=source.readUtf8()
        val value=if(raw.trimStart().firstOrNull() in listOf('{','['))
            runCatching { JSONTokener(raw).nextValue() }.getOrDefault(raw) else raw
        JSONObject().put("body",value).put("statusCode",response.code).put("statusMessage",response.message)
            .put("headers",JSONObject(response.headers.toMultimap().mapValues { it.value.joinToString(",") })).toString()
    }
}
private fun transform(args:Array<Any?>):String {
    val op=args.first().toString()
    fun bytes(i:Int)=Base64.getDecoder().decode(args[i].toString())
    val output=when(op){
        "random" -> ByteArray(args[1].toString().toInt().also{require(it in 1..65536)}).apply{
            java.security.SecureRandom().nextBytes(this)
        }
        "aes" -> {
            val mode=args[2].toString().substringAfterLast('-').uppercase()
            require(mode=="CBC" || mode=="ECB")
            val cipher=javax.crypto.Cipher.getInstance("AES/$mode/PKCS5Padding")
            val key=javax.crypto.spec.SecretKeySpec(bytes(3),"AES")
            if(mode=="CBC")cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,key,javax.crypto.spec.IvParameterSpec(bytes(4)))
            else cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,key)
            cipher.doFinal(bytes(1))
        }
        "rsa" -> {
            val pem=args[2].toString().replace("-----BEGIN PUBLIC KEY-----","").replace("-----END PUBLIC KEY-----","")
            val key=java.security.KeyFactory.getInstance("RSA").generatePublic(
                java.security.spec.X509EncodedKeySpec(Base64.getMimeDecoder().decode(pem))) as java.security.interfaces.RSAPublicKey
            val size=(key.modulus.bitLength()+7)/8
            require(size in 128..512)
            val data=bytes(1)
            val cipher=javax.crypto.Cipher.getInstance("RSA/ECB/NoPadding")
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,key)
            cipher.doFinal(ByteArray(size-data.size)+data)
        }
        "inflate","deflate" -> {
            val stream=bytes(1).inputStream()
            val compressed=if(op=="inflate")java.util.zip.InflaterInputStream(stream) else java.util.zip.DeflaterInputStream(stream)
            compressed.use { input ->
                val buffer=ByteArray(8192)
                val out=java.io.ByteArrayOutputStream()
                while(true){
                    val count=input.read(buffer)
                    if(count<0)break
                    require(out.size()+count<=524288)
                    out.write(buffer,0,count)
                }
                out.toByteArray()
            }
        }
        else -> error("未知转换")
    }
    return Base64.getEncoder().encodeToString(output)
}
private fun convert(a:Array<Any?>):String {
    val value=a[1].toString()
    val encoding=a[2].toString()
    if(a[0]=="md5")return MessageDigest.getInstance("MD5").digest(value.toByteArray()).joinToString(""){"%02x".format(it)}
    if(a[0]=="decode"){
        val bytes=when(encoding){
            "base64" -> Base64.getDecoder().decode(value)
            "hex" -> value.chunked(2).map{it.toInt(16).toByte()}.toByteArray()
            else -> value.toByteArray()
        }
        return bytes.joinToString(",", "[","]"){(it.toInt() and 255).toString()}
    }
    val arr=JSONArray(value)
    val bytes=ByteArray(arr.length()){arr.getInt(it).toByte()}
    return when(encoding){
        "base64" -> Base64.getEncoder().encodeToString(bytes)
        "hex" -> bytes.joinToString(""){"%02x".format(it)}
        else -> String(bytes)
    }
}
fun Context.scriptFile(id:String):File {
    require(id.matches(Regex("[a-z0-9-]{1,64}")))
    return File(filesDir,"$id.js")
}
fun metadata(code:String):JSONObject = JSONObject().apply {
    for(k in listOf("name","author","version","description","homepage"))
        put(k,Regex("@"+k+"[ \\t]+([^\\r\\n*]+)").find(code)?.groupValues?.get(1)?.trim().orEmpty())
}

class ScriptService:Service(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    override fun onBind(intent:Intent)=Messenger(Handler(mainLooper){ msg ->
        val reply=msg.replyTo
        val args=msg.data
        scope.launch {
            val out=Bundle()
            try{
                val result=withTimeout(16000){
                    val script=scriptFile(args.getString("id")!!).readText()
                    val js=QuickJs.create(Dispatchers.IO)
                    try {
                        js.memoryLimit=32L*1024*1024
                        js.evaluationTimeoutMillis=2000
                        js.asyncFunction<String>("network"){ a:Array<Any?> -> download(a[0].toString(),JSONObject(a[1].toString())) }
                        js.asyncFunction<Boolean>("sleepMs"){ a:Array<Any?> -> delay((a[0] as Number).toLong().coerceIn(0,5000));true }
                        js.function<String>("transform"){ a:Array<Any?> -> transform(a) }
                        js.function<String>("codec"){ a:Array<Any?> -> convert(a) }
                        val bridge=assets.open("lx.js").bufferedReader().use{it.readText()}
                        val input=args.getString("input")
                        val meta=metadata(script).put("rawScript",script)
                        js.evaluate<Any?>("const scriptInfo=$meta;\n$bridge\n;(()=>{\n$script\n})();\nglobalThis.__lxResult = await dispatch($input);",asModule=true)
                        js.evaluate<String>("globalThis.__lxResult")
                    } finally { js.close() }
                }
                require(result.length<100000) { "脚本结果过大" }
                out.putString("ok",result)
            }catch(e:Throwable){ out.putString("error",e.message?.replace(Regex("CERU_KEY-[A-Za-z0-9_-]+"),"CERU_KEY-***")?.take(200)?:"脚本运行失败") }
            runCatching{reply.send(Message.obtain().apply{data=out})}
        }
        true
    }).binder
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}

suspend fun Context.execute(id:String,song:Song?=null,action:String="musicUrl",type:String="128k"):Any = withTimeout(18000) {
    val result=CompletableDeferred<String>()
    val conn=object:ServiceConnection{
        override fun onServiceConnected(name:ComponentName,binder:IBinder){
            val input=song?.let{JSONObject().put("source",it.platform).put("action",action)
                .put("info",JSONObject().put("musicInfo",it.data).put("type",type))}
            val message=Message.obtain().apply {
                data=Bundle().apply{putString("id",id);putString("input",input.toString())}
                replyTo=Messenger(Handler(mainLooper){
                    val v=it.data.getString("ok")
                    if(v!=null)result.complete(v) else result.completeExceptionally(Exception(it.data.getString("error")))
                    true
                })
            }
            runCatching{Messenger(binder).send(message)}.onFailure{result.completeExceptionally(it)}
        }
        override fun onServiceDisconnected(name:ComponentName){result.completeExceptionally(Exception("脚本进程退出"))}
    }
    check(bindService(Intent(this@execute,ScriptService::class.java),conn,Context.BIND_AUTO_CREATE))
    try { JSONTokener(result.await()).nextValue() } finally { unbindService(conn) }
}

