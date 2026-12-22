package com.nullclass.feature.settings.jw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.CookieManager
import com.nullclass.importer.jw.JwHostAllowlist
import com.nullclass.importer.jw.JwImageRef
import com.nullclass.importer.jw.JwScriptContract
import com.nullclass.importer.jw.ocr.OcrPage
import com.nullclass.ocr.OcrEngines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * 图片课表的取图 + 识别。
 *
 * 图片可能是适配器给的 URL（用 WebView 的 Cookie 下载，教务多半要登录态），
 * 也可能是适配器直接从页面里取到的 data URL。
 *
 * **信任边界**：初始 URL 与每次重定向都只允许 https/http，且主机必须在适配器白名单内
 * （同源或 `allowHosts`）；每一跳都重新取当前地址的 Cookie，不把来源主机的 Cookie 带给其他主机。
 * 否则第三方适配器能把宿主的 Cookie 当成盲 SSRF 打内网。
 */
object JwImageOcr {

    /**
     * 图片读不出来：不在白名单内、下载失败，或数据本身损坏。
     *
     * 不在这里拼文案 —— 它既会回给适配器脚本（协议通道），也会直接显示在提取状态里，
     * 两条路径的措辞不同，由各自的调用方按当前语言取。
     */
    class JwImageUnreadableException : IllegalArgumentException("image unreadable")

    private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024

    /** 识别用位图的边长上限（规范 §5.1）；总像素上限见 [JwScriptContract.OCR_MAX_PIXELS]。 */
    private const val MAX_SIDE = 4096

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun recognize(
        context: Context,
        image: JwImageRef,
        allowedHosts: List<String>,
        cookieManager: CookieManager,
    ): OcrPage {
        val decoded = loadBitmap(image, allowedHosts, cookieManager) ?: throw JwImageUnreadableException()
        val page = try {
            OcrEngines.default(context).recognize(decoded.bitmap)
        } catch (e: OutOfMemoryError) {
            throw JwImageUnreadableException()
        }
        return toOriginal(page, decoded.width, decoded.height)
    }

    /** 缩小后识别的坐标换算回原图：脚本拿坐标对照的是它给的那张图。 */
    internal fun toOriginal(page: OcrPage, width: Int, height: Int): OcrPage {
        if (page.width == width && page.height == height) return page
        val sx = width.toDouble() / page.width
        val sy = height.toDouble() / page.height
        return OcrPage(
            width,
            height,
            page.boxes.map {
                it.copy(
                    left = (it.left * sx).roundToInt(),
                    top = (it.top * sy).roundToInt(),
                    right = (it.right * sx).roundToInt(),
                    bottom = (it.bottom * sy).roundToInt(),
                )
            },
        )
    }

    /** 让解码结果落在上限内的 `inSampleSize`（2 的幂）。 */
    internal fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (true) {
            val w = (width + sample - 1) / sample
            val h = (height + sample - 1) / sample
            if (w <= MAX_SIDE && h <= MAX_SIDE && w.toLong() * h <= JwScriptContract.OCR_MAX_PIXELS) return sample
            sample *= 2
        }
    }

    /** 解码出的位图（可能缩小过）与原图尺寸。 */
    class Decoded(val bitmap: Bitmap, val width: Int, val height: Int)

    /** 桥接口用：输入是 URL 或 data URL。 */
    suspend fun recognizeInput(
        context: Context,
        input: String,
        allowedHosts: List<String>,
        cookieManager: CookieManager,
    ): OcrPage {
        val image = if (input.startsWith("data:")) JwImageRef(data = input) else JwImageRef(url = input)
        return recognize(context, image, allowedHosts, cookieManager)
    }

    suspend fun loadBitmap(
        image: JwImageRef,
        allowedHosts: List<String>,
        cookieManager: CookieManager,
    ): Decoded? = withContext(Dispatchers.IO) {
        val data = image.data
        val url = image.url
        val bytes = when {
            !data.isNullOrBlank() -> decodeDataUrl(data)
            !url.isNullOrBlank() -> download(url, allowedHosts, cookieManager)
            else -> null
        } ?: return@withContext null
        decodeWithCap(bytes)
    }

    private fun decodeDataUrl(dataUrl: String): ByteArray? {
        val comma = dataUrl.indexOf(',')
        if (!dataUrl.startsWith("data:") || comma < 0) return null
        return try {
            Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            null
        }?.takeIf { it.size <= MAX_IMAGE_BYTES }
    }

    private const val MAX_REDIRECTS = 5
    private val REDIRECT_CODES = setOf(300, 301, 302, 303, 307, 308)

    private fun download(url: String, allowedHosts: List<String>, cookieManager: CookieManager): ByteArray? =
        download(url, allowedHosts, cookieManager::getCookie)

    internal fun download(url: String, allowedHosts: List<String>, cookieFor: (String) -> String?): ByteArray? {
        var currentUrl = url
        var redirectCount = 0
        return try {
            repeat(MAX_REDIRECTS + 1) {
                val uri = runCatching { URI(currentUrl) }.getOrNull() ?: return null
                val scheme = uri.scheme?.lowercase()
                if (scheme != "http" && scheme != "https") return null
                val host = uri.host?.lowercase() ?: return null
                if (!JwHostAllowlist.matches(host, allowedHosts)) return null

                val cookie = cookieFor(currentUrl)
                val request = Request.Builder()
                    .url(currentUrl)
                    .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
                    .build()
                http.newCall(request).execute().use { response ->
                    if (response.code in REDIRECT_CODES) {
                        val location = response.header("Location") ?: return null
                        if (redirectCount >= MAX_REDIRECTS) return null
                        currentUrl = uri.resolve(location).toString()
                        redirectCount++
                        return@use
                    }
                    if (!response.isSuccessful) return null
                    val body = response.body
                    if (body.contentLength() > MAX_IMAGE_BYTES) return null
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            if (out.size() > MAX_IMAGE_BYTES) return null
                        }
                    }
                    return out.toByteArray()
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    private fun decodeWithCap(bytes: ByteArray): Decoded? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
        return try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?.let { Decoded(it, bounds.outWidth, bounds.outHeight) }
        } catch (e: OutOfMemoryError) {
            null
        }
    }
}
