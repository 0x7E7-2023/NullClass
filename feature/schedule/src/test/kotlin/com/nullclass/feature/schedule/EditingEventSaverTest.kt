package com.nullclass.feature.schedule

import androidx.compose.runtime.saveable.SaverScope
import com.nullclass.core.model.CalendarEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EditingEventSaverTest {

    private fun save(event: CalendarEvent?): Any? = with(EditingEventSaver) { SaverScope { true }.save(event) }

    @Test
    fun `草稿与已有日程都能原样恢复，没在编辑时不保存`() {
        listOf(
            CalendarEvent(id = "new", dateEpochDay = 20_000, startMinuteOfDay = 540, remindLeadMinutes = 15),
            CalendarEvent(id = "old", title = "答辩", dateEpochDay = 20_001, note = "带电脑"),
        ).forEach { assertEquals(it, EditingEventSaver.restore(save(it)!!)) }
        assertNull(save(null))
    }
}
