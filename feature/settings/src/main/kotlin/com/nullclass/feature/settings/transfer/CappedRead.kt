package com.nullclass.feature.settings.transfer

import com.nullclass.core.ui.i18n.UiText
import com.nullclass.core.ui.i18n.UiTextException
import com.nullclass.feature.settings.R
import java.io.ByteArrayOutputStream
import java.io.InputStream

internal class FileTooLargeException(maxBytes: Int) : UiTextException(
    UiText.Res(R.string.settings_file_too_large, maxBytes / (1024 * 1024)),
    "file exceeds $maxBytes bytes",
)

/**
 * 读完整个流，超过 [maxBytes] 即抛 [FileTooLargeException]。
 *
 * 选文件器放行任意类型，误选的大视频整读进内存抛的是 OutOfMemoryError，`catch (Exception)` 接不住。
 */
internal fun InputStream.readCapped(maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val read = read(buffer)
        if (read < 0) return out.toByteArray()
        if (out.size() + read > maxBytes) throw FileTooLargeException(maxBytes)
        out.write(buffer, 0, read)
    }
}
