package com.nullclass.sync

import com.nullclass.importer.BlockDto
import com.nullclass.importer.CourseDto
import com.nullclass.importer.ManifestDto
import com.nullclass.importer.NullClassCodec
import com.nullclass.importer.PeriodTimeDto
import com.nullclass.importer.ScheduleDocument
import com.nullclass.importer.TermDto

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** WebDAV 连接配置。 */
data class WebDavConfig(
    val url: String,
    val username: String,
    val password: String,
) {
    /**
     * 校验：必须 https；http 仅允许私网地址（局域网 NAS 场景）。
     * @return 出错原因，null 表示合法。文案由界面层按 [SyncError] 取。
     */
    fun validate(): SyncError? {
        val normalized = url.trim()
        if (normalized.isBlank()) return SyncError.URL_EMPTY
        val isHttps = normalized.startsWith("https://", ignoreCase = true)
        val isHttp = normalized.startsWith("http://", ignoreCase = true)
        if (!isHttps && !isHttp) return SyncError.URL_SCHEME
        // 主机名以 OkHttp 实际解析的为准：手工截取会被 `http://10.0.0.1:80@evil.com` 绕过
        val parsed = normalized.toHttpUrlOrNull() ?: return SyncError.URL_INVALID
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return SyncError.URL_INVALID
        if (isHttp && !isPrivateHost(parsed.host)) {
            return SyncError.URL_INSECURE
        }
        if (username.isBlank()) return SyncError.USERNAME_EMPTY
        return null
    }

    /**
     * 严格 IPv4 字面量 / localhost 才算私网。
     * 整段主机名匹配（matchEntire），杜绝 "10.0.0.1.evil.com" 这类公网域名绕过（B5）。
     */
    internal fun isPrivateHost(host: String): Boolean {
        if (host.equals("localhost", ignoreCase = true) || host == "127.0.0.1") return true
        val match = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""").matchEntire(host)
            ?: return false
        val octets = match.destructured.toList().map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        return octets[0] == 10 ||
            (octets[0] == 192 && octets[1] == 168) ||
            (octets[0] == 172 && octets[1] in 16..31)
    }

    /** 远端目录：{url}/nullclass/。 */
    internal fun baseUrl(): String {
        var base = url.trim().trimEnd('/')
        if (base.startsWith("http://", true).not() && base.startsWith("https://", true).not()) {
            base = "https://$base"
        }
        return "$base/nullclass"
    }
}

sealed interface WebDavResult {
    data object Ok : WebDavResult
    data class Error(val failure: SyncFailure) : WebDavResult
}

/**
 * 轻量 WebDAV 客户端（OkHttp 自实现，覆盖 PUT/GET/MKCOL/DELETE，Basic Auth）。
 * 不引第三方 DAV 库，保持 F-Droid 友好。
 */
class WebDavClient(private val config: WebDavConfig) {

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // manifest.json 专用（同步指针，不进 .nullclass 文件）；
    // snapshot 走 NullClassCodec —— v2 格式契约唯一入口（encodeDefaults + 未来版本守卫，B7）
    private val manifestJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun authHeader(): String = Credentials.basic(config.username, config.password, Charsets.UTF_8)

    /**
     * 测试连接：建目录（已存在也算成功）→ 写探测文件 → 读回比对 → 清理。
     */
    suspend fun testConnection(): WebDavResult = withContext(Dispatchers.IO) {
        try {
            mkcol("${config.baseUrl()}/")
            val probePath = "${config.baseUrl()}/probe.txt"
            val probeContent = "nullclass-probe-${System.currentTimeMillis()}"
            http.newCall(
                Request.Builder()
                    .url(probePath)
                    .header("Authorization", authHeader())
                    .put(probeContent.toRequestBody("text/plain".toMediaType()))
                    .build(),
            ).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext WebDavResult.Error(
                        SyncFailure(SyncError.WRITE_TEST_FAILED, httpDetail(response.code)),
                    )
                }
            }
            http.newCall(
                Request.Builder()
                    .url(probePath)
                    .header("Authorization", authHeader())
                    .get()
                    .build(),
            ).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext WebDavResult.Error(
                        SyncFailure(SyncError.READ_TEST_FAILED, httpDetail(response.code)),
                    )
                }
                val body = response.body?.string().orEmpty()
                if (!body.startsWith("nullclass-probe-")) {
                    return@withContext WebDavResult.Error(SyncFailure(SyncError.CONTENT_MISMATCH))
                }
            }
            http.newCall(
                Request.Builder()
                    .url(probePath)
                    .header("Authorization", authHeader())
                    .delete()
                    .build(),
            ).execute().use { response ->
                if (!response.isSuccessful && response.code != 404) {
                    return@withContext WebDavResult.Error(
                        SyncFailure(SyncError.CLEANUP_FAILED, httpDetail(response.code)),
                    )
                }
            }
            WebDavResult.Ok
        } catch (e: IOException) {
            WebDavResult.Error(
                SyncFailure(SyncError.CONNECT_FAILED, e.message ?: e.javaClass.simpleName),
            )
        }
    }

    /**
     * 下载远端快照与 manifest。
     * @return null 表示远端为空（首次同步）
     */
    suspend fun download(): Downloaded? = withContext(Dispatchers.IO) {
        val manifest = downloadManifest() ?: return@withContext null
        val (snapshot, etag) = downloadSnapshot() ?: return@withContext null
        Downloaded(manifest, snapshot, etag)
    }

    /** [etag] 只记强 ETag；服务器不给时为 null（上传不带条件）。 */
    data class Downloaded(val manifest: ManifestDto, val snapshot: ScheduleDocument, val etag: String? = null)

    private suspend fun downloadManifest(): ManifestDto? = withContext(Dispatchers.IO) {
        http.newCall(
            Request.Builder()
                .url("${config.baseUrl()}/manifest.json")
                .header("Authorization", authHeader())
                .get()
                .build(),
        ).execute().use { response ->
            when {
                response.code == 404 -> null
                response.isSuccessful -> response.body?.string()?.let { manifestJson.decodeFromString<ManifestDto>(it) }
                else -> throw SyncException(
                    SyncFailure(SyncError.DOWNLOAD_MANIFEST_FAILED, httpDetail(response.code)),
                )
            }
        }
    }

    private suspend fun downloadSnapshot(): Pair<ScheduleDocument, String?>? = withContext(Dispatchers.IO) {
        http.newCall(
            Request.Builder()
                .url("${config.baseUrl()}/snapshot.json")
                .header("Authorization", authHeader())
                // 服务器压缩响应时常会改写 ETag，带回去的 If-Match 就对不上了
                .header("Accept-Encoding", "identity")
                .get()
                .build(),
        ).execute().use { response ->
            when {
                response.code == 404 -> null
                response.isSuccessful -> response.body?.string()?.let { body ->
                    NullClassCodec.decode(body) to response.header("ETag")?.takeUnless { it.startsWith("W/") }
                }
                else -> throw SyncException(
                    SyncFailure(SyncError.DOWNLOAD_SNAPSHOT_FAILED, httpDetail(response.code)),
                )
            }
        }
    }

    /**
     * 上传合并后的快照与 manifest（rev+1）。
     * @return false 表示 [ifMatch] 不匹配（远端已被别人改过），什么都没写
     */
    suspend fun upload(snapshot: ScheduleDocument, previousRev: Long, ifMatch: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            val body = NullClassCodec.encode(snapshot).toRequestBody(jsonMedia)
            val request = Request.Builder()
                .url("${config.baseUrl()}/snapshot.json")
                .header("Authorization", authHeader())
                .apply { if (ifMatch != null) header("If-Match", ifMatch) }
                .put(body)
                .build()
            var code = http.newCall(request).execute().use { it.code }
            // 目录还没建（没点过「测试连接」）：建好再传一次。不每次都 MKCOL——有些服务器对已有目录返回怪异状态码
            if (code == 404 || code == 409) {
                mkcol("${config.baseUrl()}/")
                code = http.newCall(request).execute().use { it.code }
            }
            if (code == 412 && ifMatch != null) return@withContext false
            if (code !in 200..299) {
                throw SyncException(SyncFailure(SyncError.UPLOAD_SNAPSHOT_FAILED, httpDetail(code)))
            }
            uploadManifest(snapshot, previousRev)
            true
        }

    private fun uploadManifest(snapshot: ScheduleDocument, previousRev: Long) {
        val manifest = ManifestDto(
            deviceId = snapshot.deviceId,
            generatedAt = snapshot.generatedAt,
            rev = previousRev + 1,
        )
        http.newCall(
            Request.Builder()
                .url("${config.baseUrl()}/manifest.json")
                .header("Authorization", authHeader())
                .put(manifestJson.encodeToString(manifest).toRequestBody(jsonMedia))
                .build(),
        ).execute().use { response ->
            if (!response.isSuccessful) {
                throw SyncException(
                    SyncFailure(SyncError.UPLOAD_MANIFEST_FAILED, httpDetail(response.code)),
                )
            }
        }
    }

    /** MKCOL 建目录；已存在（405）视为成功。 */
    private fun mkcol(url: String) {
        val body = "".toRequestBody(null)
        http.newCall(
            Request.Builder()
                .url(url)
                .header("Authorization", authHeader())
                .method("MKCOL", body)
                .build(),
        ).execute().use { response ->
            if (!response.isSuccessful && response.code != 405 && response.code != 301) {
                throw SyncException(
                    SyncFailure(SyncError.CREATE_DIR_FAILED, httpDetail(response.code)),
                )
            }
        }
    }
}

/** HTTP 状态码作为错误详情附在文案后面，便于反馈问题。 */
private fun httpDetail(code: Int): String = "HTTP $code"
