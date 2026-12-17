package music.luma

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.TimeoutCancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException

// Only display fixed diagnostics. The original exception may contain a key or signed URL.
internal class SourceFailure(val detail:String):IOException(detail)
internal fun scriptFailure(e:Throwable):String {
    val message=e.message.orEmpty()
    Regex("LX_HTTP_([45][0-9]{2})").find(message)?.let{return "音源接口返回 HTTP "+it.groupValues[1]}
    return when {
        e is SourceFailure -> e.detail
        "LX_NO_LISTENER" in message -> "音源未注册播放请求"
        e is TimeoutCancellationException || Regex("timeout|timed out|超时",RegexOption.IGNORE_CASE).containsMatchIn(message) -> "音源请求超时"
        Regex("401|403|卡密|密钥|过期|unauthori|forbidden",RegexOption.IGNORE_CASE).containsMatchIn(message) -> "音源拒绝请求，请核对卡密和权限"
        Regex("429|频繁|限流").containsMatchIn(message) -> "音源请求过于频繁"
        "HTTPS" in message -> "脚本请求需要 HTTPS"
        "ReferenceError" in message || "TypeError" in message -> "脚本接口不兼容"
        "UnknownHost" in message || "Unable to resolve host" in message -> "音源域名解析失败"
        "SSL" in message -> "音源安全连接失败"
        else -> "脚本未能解析歌曲"
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun streamSpec(spec:DataSpec, value:Any):DataSpec {
    val root=value as? JSONObject
    val data=root?.opt("data")
    val nested=data as? JSONObject
    val raw=when(value){
        is String -> value
        else -> (root?.opt("url") as? String) ?: (nested?.opt("url") as? String) ?: (data as? String)
    }?.trim().orEmpty()
    if(raw.isBlank())throw SourceFailure("音源未返回播放地址")
    val address=if(raw.startsWith("//"))"https:$raw" else raw
    val url=address.toHttpUrlOrNull() ?: throw SourceFailure("音源返回的地址无效")
    if(url.username.isNotEmpty() || url.password.isNotEmpty())throw SourceFailure("播放地址格式不支持")
    // Never transmit signed URLs over cleartext. Try the same CDN over TLS.
    val secure=if(url.isHttps)address else url.newBuilder().scheme("https").build().toString()
    val headers=mutableMapOf<String,String>()
    for(obj in listOfNotNull(root,nested)){
        val h=obj.optJSONObject("headers")?:obj.optJSONObject("header")?:continue
        for(key in h.keys()){
            val v=h.optString(key)
            if(key.lowercase() in setOf("user-agent","referer","origin") && v.length in 1..2048 && v.all{it.code in 32..126})
                headers[key]=v
        }
    }
    return spec.withUri(Uri.parse(secure)).withAdditionalHeaders(headers)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun playbackFailure(error:PlaybackException):String {
    for(cause in generateSequence<Throwable>(error){it.cause}){
        when(cause){
            is SourceFailure -> return cause.detail
            is HttpDataSource.InvalidResponseCodeException -> return "音频服务器返回 HTTP ${cause.responseCode}"
            is java.net.UnknownHostException -> return "音频域名解析失败"
            is javax.net.ssl.SSLException -> return "音频服务器 HTTPS 连接失败"
            is java.net.SocketTimeoutException -> return "音频下载超时"
        }
    }
    return when(error.errorCode){
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "返回内容无法识别为音频"
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> "音频跳转到非 HTTPS 地址"
        else -> "音频加载或解码失败（${error.errorCode}）"
    }
}
