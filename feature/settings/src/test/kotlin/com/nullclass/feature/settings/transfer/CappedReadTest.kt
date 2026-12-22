package com.nullclass.feature.settings.transfer

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class CappedReadTest {

    @Test
    fun `上限以内原样读出，超出即拒绝`() {
        val data = ByteArray(40_000) { it.toByte() }
        assertContentEquals(data, data.inputStream().readCapped(data.size))
        assertFailsWith<FileTooLargeException> { data.inputStream().readCapped(data.size - 1) }
    }
}
