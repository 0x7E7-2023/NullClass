package com.nullclass.feature.settings.transfer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

/** 文件的显示名。content URI 的末段多半只是文档编号（如 msf:1000），文件名要向提供方查。会跨进程，别在主线程调。 */
internal fun Context.displayNameOf(uri: Uri): String? {
    val queried = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        null // 提供方不支持查询或已收回授权，名字只用于展示
    }
    return queried?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')
}

/**
 * 拾光的导出文件名是 `shiguangschedule_yyyyMMdd_HHmmss.json`（没有课表名，重复下载还会带上「 (1)」），
 * 用户自己改过名才有信息量——认得出自动名就交回解析器的默认学期名。
 */
internal fun termNameFromShiguangFile(displayName: String?): String? {
    val base = displayName?.substringBeforeLast('.')?.trim().orEmpty()
    return base.takeUnless { it.isEmpty() || SHIGUANG_AUTO_NAME.matches(it) }
}

private val SHIGUANG_AUTO_NAME =
    Regex("""^shiguangschedule[_-]?\d*[_-]?\d*(\s*\(\d+\))?$""", RegexOption.IGNORE_CASE)
