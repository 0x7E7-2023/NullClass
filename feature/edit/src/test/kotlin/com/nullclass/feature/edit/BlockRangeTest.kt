package com.nullclass.feature.edit

import kotlin.test.Test
import kotlin.test.assertEquals

/** 学期周数 / 节次数缩小后，旧课块越过上限时步进器的取值范围。 */
class BlockRangeTest {

    @Test
    fun `课块整段越界时区间不颠倒，能一步调回`() {
        // 第 11–18 周，总周数改成 8
        assertEquals(1..8, startRange(end = 18, total = 8))
        assertEquals(8..8, endRange(start = 11, total = 8))
    }

    @Test
    fun `未越界时与原范围一致`() {
        assertEquals(1..10, startRange(end = 10, total = 20))
        assertEquals(3..20, endRange(start = 3, total = 20))
    }
}
