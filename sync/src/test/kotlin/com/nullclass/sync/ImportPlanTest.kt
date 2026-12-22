package com.nullclass.sync

import com.nullclass.core.model.DefaultTimetable
import com.nullclass.importer.BlockDto
import com.nullclass.importer.CourseDto
import com.nullclass.importer.ImportProvenance
import com.nullclass.importer.ScheduleDocument
import com.nullclass.importer.TermDto
import com.nullclass.importer.TimetableDto
import kotlin.test.Test
import kotlin.test.assertEquals

/** 导入计划（预览与实际导入共用）以及「当前学期」独立时间戳的合并规则。 */
class ImportPlanTest {

    private val now = 5_000_000L
    private val tt = DefaultTimetable.ID

    private fun term(id: String, updatedAt: Long = 1, isCurrent: Boolean = false, since: Long? = null, weeks: Int = 20) =
        TermDto(
            id = id, name = "2026-1", firstDayEpochDay = 20671, totalWeeks = weeks, isCurrent = isCurrent,
            createdAt = 1, updatedAt = updatedAt, timetableId = tt, currentSince = since,
        )

    private fun doc(deviceId: String, termId: String, courses: List<String>) = ScheduleDocument(
        deviceId = deviceId,
        generatedAt = now,
        timetables = listOf(TimetableDto(tt, "我的课表", createdAt = 1, updatedAt = 1)),
        terms = listOf(term(termId, isCurrent = true)),
        courses = courses.map { CourseDto("$termId-$it", termId, it, colorIndex = 0, createdAt = 1, updatedAt = 1) },
        blocks = courses.map {
            BlockDto("$termId-b-$it", "$termId-$it", termId, 1, 16, "ALL", 1, 1, 2, null, 1, 1)
        },
        periodTimes = emptyList(),
    )

    @Test
    fun `同名学期对齐作废的记录计入删除数，内容没变的重复导入为 0`() {
        val local = doc("me", "t1", listOf("高数", "手动加的课"))

        val fewer = planImport(local, doc(ImportProvenance.QR_IMPORT, "x", listOf("高数")), now, tt)
        assertEquals(2, countDeletedRecords(local, fewer.merged)) // 课程 + 课块

        val same = planImport(local, doc(ImportProvenance.QR_IMPORT, "y", listOf("高数", "手动加的课")), now, tt)
        assertEquals(0, countDeletedRecords(local, same.merged))
    }

    @Test
    fun `别人的默认课表另存一张，重复导入收敛`() {
        val local = doc("me", "mine", listOf("高数"))
        val friend = doc("friend", "theirs", listOf("英语"))

        val once = planImport(local, friend, now, tt).merged
        assertEquals(2, once.timetables.size)
        assertEquals(tt, once.terms.single { it.id == "mine" }.timetableId)
        assertEquals(once.timetables, planImport(once.copy(deviceId = "me"), friend, now + 1, tt).merged.timetables)

        // 学期 id 有重合 = 同一用户的另一台设备，照常合并
        assertEquals(1, planImport(local, doc("my-tablet", "mine", emptyList()), now, tt).merged.timetables.size)
    }

    @Test
    fun `切换当前学期不冲掉另一台设备的编辑`() {
        val edited = doc("a", "t1", emptyList()).copy(
            terms = listOf(term("t1", updatedAt = 200, weeks = 18), term("t2", isCurrent = true, since = 100)),
        )
        val switched = doc("b", "t1", emptyList()).copy(
            terms = listOf(term("t1", isCurrent = true, since = 300), term("t2")),
        )

        val merged = SyncEngine.merge(switched, edited, now)

        assertEquals(18, merged.terms.single { it.id == "t1" }.totalWeeks)
        assertEquals("t1", merged.terms.single { it.isCurrent }.id)
    }

    @Test
    fun `越界字段在写库前被收拾掉`() {
        val bad = doc("friend", "t9", listOf("高数")).let {
            it.copy(
                terms = listOf(term("t9", weeks = 40)),
                blocks = it.blocks.map { b -> b.copy(endWeek = 45) } + it.blocks.map { b -> b.copy(id = "z", dayOfWeek = 0) },
            )
        }

        val merged = planImport(doc("me", "mine", emptyList()), bad, now, tt).merged

        assertEquals(30, merged.terms.single { it.id == "t9" }.totalWeeks)
        assertEquals(listOf(30), merged.blocks.map { it.endWeek })
    }
}
