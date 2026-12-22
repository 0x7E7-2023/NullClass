package com.nullclass.feature.schedule

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class DateTickerTest {

    @Test
    fun `跨天才发出新日期`() = runTest {
        val sunday = LocalDate.of(2026, 9, 13)
        val dates = dateTicker { if (currentTime < 180_000) sunday else sunday.plusDays(1) }
            .take(2)
            .toList()
        assertEquals(listOf(sunday, sunday.plusDays(1)), dates)
        assertEquals(180_000, currentTime)
    }

    @Test
    fun `翻到本周等于继续跟随今天，翻到别的周记住`() {
        val numbering = WeekNumbering("t", 0)
        assertNull(selectionFor(3, numbering, todayWeek = 3))
        assertEquals(SelectedWeek(numbering, 5), selectionFor(5, numbering, todayWeek = 3))
    }
}
