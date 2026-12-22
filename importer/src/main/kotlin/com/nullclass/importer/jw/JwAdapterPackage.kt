package com.nullclass.importer.jw

import java.io.File

/** 适配器来源：随 APK 内置，或用户自行导入（zip / 仓库）。 */
enum class JwAdapterSource { BUILTIN, USER }

/** 用户适配器的安装来源（内置适配器为 null）。 */
@kotlinx.serialization.Serializable
data class JwInstallInfo(
    val sourceUrl: String? = null,
    val fileName: String? = null,
    val sha256: String? = null,
    val installedAt: Long = 0L,
)

/**
 * 一个可运行的适配器：清单 + 两段脚本 + 包内全部文件。
 *
 * [files] 的键是**适配器根之下的相对路径**（`manifest.json` / `extract.js` / `fixtures/a.json`），
 * 用户库用它落盘，内置库用它做完整性校验。
 */
data class JwAdapter(
    val manifest: JwManifest,
    val source: JwAdapterSource,
    val extractScript: String,
    val parseScript: String?,
    val files: Map<String, ByteArray>,
    val installInfo: JwInstallInfo? = null,
    val rootDir: File? = null,
) {
    val key: String get() = manifest.key
    val displayName: String get() = manifest.name

    /** 学校地址由用户现场输入（通用适配器），应用要先弹输入框。 */
    val promptsForStartUrl: Boolean get() = manifest.startUrlPrompt

    /** 兜底适配器：列表置底展示。 */
    val isFallback: Boolean get() = manifest.fallback

    /** 桥注入与宿主图片下载可用的域名：登录页主机 + 清单声明。 */
    fun allowedHosts(loginHost: String?): List<String> =
        (listOfNotNull(loginHost) + manifest.allowHosts).map { it.lowercase() }.distinct()

    /**
     * 没有记住的页面时首次打开的地址。
     *
     * 自装适配器的 [JwManifest.scheduleUrlHint] 只有与登录页同主机或命中 allowHosts 才用：
     * 安装时给用户看的是这两项，否则可以借它把人带到仿冒的登录页。
     */
    val startUrl: String
        get() {
            val hint = manifest.scheduleUrlHint ?: return manifest.loginUrl
            if (source == JwAdapterSource.BUILTIN) return hint
            val host = hostOf(hint) ?: return manifest.loginUrl
            val trusted = host == hostOf(manifest.loginUrl) || JwHostAllowlist.matches(host, manifest.allowHosts)
            return if (trusted) hint else manifest.loginUrl
        }

    private fun hostOf(url: String): String? = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull()

    /**
     * 相等性必须**带上内容**：只比 key + 来源的话，用同一个 key 重装（库更新）
     * 得到的新对象与旧对象相等 → `MutableStateFlow` 判定状态没变、不发新值 →
     * 界面继续用旧脚本，直到杀进程才生效。用户会以为「更新了却没生效」。
     */
    override fun equals(other: Any?): Boolean =
        other is JwAdapter &&
            other.key == key &&
            other.source == source &&
            other.manifest == manifest &&
            other.extractScript == extractScript &&
            other.parseScript == parseScript

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + source.hashCode()
        result = 31 * result + manifest.hashCode()
        result = 31 * result + extractScript.hashCode()
        result = 31 * result + (parseScript?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "JwAdapter(${source.name.lowercase()}:$key@${manifest.version})"
}

/** 一个 zip / 目录解析出的内容：可能含多个适配器（整个库的压缩包）。 */
data class JwPackage(val adapters: List<JwAdapter>, val libraryName: String? = null)

/**
 * 适配器包或适配器库不合法。消息是中文原文（日志、适配器作者看）；
 * 用户会碰到的几类带 [code]，界面按码取词条（见 [JwCodedError]）。
 */
class JwPackageException(
    message: String,
    override val code: JwErrorCode? = null,
    override val codeArgs: List<Any> = emptyList(),
) : IllegalArgumentException(message), JwCodedError
