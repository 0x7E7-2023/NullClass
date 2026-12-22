package com.nullclass.importer.wakeup

import com.nullclass.importer.ImportNotice
import com.nullclass.importer.ImportNoticeEntry
import com.nullclass.importer.ScheduleFileError
import com.nullclass.importer.ScheduleFileException
import com.nullclass.importer.wakeup.WakeUpParser.WakeUpResult
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 全部以 docs/samples 的真实样本断言（6 门课 / 7 条安排，覆盖矩阵见
 * docs/samples/wakeup_schedule_sample.md）。
 */
class WakeUpParserTest {

    private fun sample(): String =
        javaClass.classLoader!!.getResourceAsStream("wakeup_sample1.json")!!
            .readBytes().toString(Charsets.UTF_8)

    private fun parseSample(): WakeUpResult = WakeUpParser.parse(sample())

    /** 提示里是否出现过某类问题（标识是稳定契约，断言不绑文案）。 */
    private fun List<ImportNoticeEntry>.has(notice: ImportNotice): Boolean =
        any { it.notice == notice }

    @Test
    fun `样本解析 - 学期信息正确`() {
        val result = parseSample()
        assertEquals("2026-2027-1", result.term.name)
        // startTime=2026-09-07 本身就是周一
        assertEquals(LocalDate.of(2026, 9, 7).toEpochDay(), result.term.firstDayEpochDay)
        assertEquals(20, result.term.totalWeeks)
    }

    @Test
    fun `样本解析 - 节次时间来自 WakeUp 行2（12 节，含晚上）`() {
        val result = parseSample()
        assertEquals(12, result.periodTimes.size)
        val p1 = result.periodTimes.first { it.periodIndex == 1 }
        assertEquals(480, p1.startMinuteOfDay) // 08:00
        assertEquals(525, p1.endMinuteOfDay)   // 08:45
        assertEquals(0, p1.session)            // 上午
        val p5 = result.periodTimes.first { it.periodIndex == 5 }
        assertEquals(900, p5.startMinuteOfDay) // 15:00
        assertEquals(1, p5.session)            // 下午
        val p9 = result.periodTimes.first { it.periodIndex == 9 }
        assertEquals(1130, p9.startMinuteOfDay) // 18:50
        assertEquals(2, p9.session)             // 晚上
    }

    @Test
    fun `节次时间支持中文全角冒号`() {
        val raw = sample()
            .replace("\"startTime\":\"08:00\"", "\"startTime\":\"08：00\"")
            .replace("\"endTime\":\"08:45\"", "\"endTime\":\"08：45\"")
        val period = WakeUpParser.parse(raw).periodTimes.first { it.periodIndex == 1 }
        assertEquals(8 * 60, period.startMinuteOfDay)
        assertEquals(8 * 60 + 45, period.endMinuteOfDay)
    }

    @Test
    fun `样本解析 - 课程数去重为 6，安排数 7`() {
        val result = parseSample()
        assertEquals(6, result.courses.size)
        assertEquals(7, result.blocks.size)
        // 同课多安排归并：高等数学(上) 有 2 条安排共享同一 courseId
        val math = result.courses.first { it.name == "高等数学(上)" }
        assertEquals(2, result.blocks.count { it.courseId == math.id })
        assertEquals("张三", math.teacher)
    }

    @Test
    fun `样本解析 - 连堂映射 startNode+step`() {
        val result = parseSample()
        val physics = result.blocks.first { it.location == "C303" }
        assertEquals(9, physics.startPeriod) // startNode=9
        assertEquals(10, physics.endPeriod)  // step=2
        assertEquals(7, physics.dayOfWeek)   // 周日
        assertEquals(3, physics.startWeek)
        assertEquals(18, physics.endWeek)
        assertEquals("EVEN", physics.weekType) // type=2 双周
    }

    @Test
    fun `样本解析 - 单双周 type 映射`() {
        val result = parseSample()
        val english = result.blocks.first { it.location == "B202" }
        assertEquals("ODD", english.weekType) // type=1
        val ds = result.blocks.first { it.location == "实验楼404" }
        assertEquals("EVEN", ds.weekType)     // type=2
        val math = result.blocks.first { it.location == "A101" }
        assertEquals("ALL", math.weekType)    // type=0
    }

    @Test
    fun `样本解析 - 颜色欧氏最近映射`() {
        val result = parseSample()
        // #FFEF5350 → RGB EF5350 与调色板红 0xE8595B 最近
        val math = result.courses.first { it.name == "高等数学(上)" }
        assertEquals(0, math.colorIndex)
        // #FF42A5F5 与蓝 0x1C7ED6 最近
        val english = result.courses.first { it.name == "大学英语(一)" }
        assertEquals(5, english.colorIndex)
    }

    @Test
    fun `首周缺课课的 startWeek 保留`() {
        val result = parseSample()
        val pe = result.blocks.first { it.location == "东区操场" }
        assertEquals(2, pe.startWeek) // startWeek=2（首周缺课）
        assertEquals(20, pe.endWeek)
    }

    @Test
    fun `行序打乱 - 仍可解析（不依赖行号）`() {
        val lines = sample().lineSequence().filter { it.isNotBlank() }.toMutableList()
        lines.shuffle(java.util.Random(42))
        val result = WakeUpParser.parse(lines.joinToString("\n"))
        assertEquals(6, result.courses.size)
        assertEquals(7, result.blocks.size)
        assertEquals("2026-2027-1", result.term.name)
    }

    @Test
    fun `非 WakeUp 内容 - 抛带原因码的错误`() {
        assertFailsWith<ScheduleFileException> {
            WakeUpParser.parse("{\"hello\":\"world\"}")
        }
        val e = assertFailsWith<ScheduleFileException> {
            WakeUpParser.parse("[{\"node\":1,\"startTime\":\"08:00\"}]") // 只有节次表，无课程安排
        }
        assertEquals(ScheduleFileError.WAKEUP_NO_SCHEDULE, e.error)
    }

    @Test
    fun `type 缺失按每周处理`() {
        val raw = """
            "3"
            {"courseTableName":"t","startTime":"2026-09-07","maxWeek":20}
            [{"endTime":"08:45","node":1,"startTime":"08:00"}]
            [{"color":"#FFEF5350","courseName":"课","id":1}]
            [{"day":1,"endWeek":20,"id":1,"room":"A","startNode":1,"startWeek":1,"step":2}]
        """.trimIndent()
        val result = WakeUpParser.parse(raw)
        assertEquals("ALL", result.blocks.single().weekType)
    }

    @Test
    fun `step 非法 - 按 1 节保留并给出警告`() {
        // B8：step=0 曾产生 endPeriod < startPeriod 的倒挂块
        val raw = """
            "3"
            {"courseTableName":"t","startTime":"2026-09-07","maxWeek":20}
            [{"endTime":"08:45","node":1,"startTime":"08:00"}]
            [{"color":"#FFEF5350","courseName":"课","id":1}]
            [{"day":1,"endWeek":20,"id":1,"room":"A","startNode":3,"startWeek":1,"step":0}]
        """.trimIndent()
        val result = WakeUpParser.parse(raw)
        val block = result.blocks.single()
        assertEquals(3, block.startPeriod)
        assertEquals(3, block.endPeriod) // 不再倒挂
        assertTrue(result.warnings.has(ImportNotice.WAKEUP_BLOCK_BAD_STEP))
    }

    @Test
    fun `缺关键字段的安排行 - 跳过并警告（不再静默丢弃）`() {
        // B8：同数组里缺 startNode 的行曾无声消失（注意行分类靠内容特征，
        // 缺 startNode 的行必须与合法行同数组才会进入 Course 行处理）
        val raw = """
            "3"
            {"courseTableName":"t","startTime":"2026-09-07","maxWeek":20}
            [{"endTime":"08:45","node":1,"startTime":"08:00"}]
            [{"color":"#FFEF5350","courseName":"课","id":1}]
            [{"day":1,"endWeek":20,"id":1,"room":"A","startNode":1,"startWeek":1,"step":2},{"day":2,"endWeek":20,"id":1,"room":"B","startWeek":1,"step":2}]
        """.trimIndent()
        val result = WakeUpParser.parse(raw)
        assertEquals(1, result.blocks.size)
        assertTrue(result.warnings.has(ImportNotice.WAKEUP_BLOCK_MISSING_FIELD))
    }

    @Test
    fun `startNode 非法 - 跳过并警告`() {
        val raw = """
            "3"
            {"courseTableName":"t","startTime":"2026-09-07","maxWeek":20}
            [{"endTime":"08:45","node":1,"startTime":"08:00"}]
            [{"color":"#FFEF5350","courseName":"课","id":1}]
            [{"day":1,"endWeek":20,"id":1,"room":"A","startNode":0,"startWeek":1,"step":2}]
        """.trimIndent()
        val result = WakeUpParser.parse(raw)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.warnings.has(ImportNotice.WAKEUP_BLOCK_BAD_START))
    }

    @Test
    fun `节次表缺失 - 退化默认模板并覆盖所需节数`() {
        val raw = """
            {"courseTableName":"t","startTime":"2026-09-07","maxWeek":20,"nodesPerDay":14}
            [{"color":"#FFEF5350","courseName":"课","id":1}]
            [{"day":1,"endWeek":20,"id":1,"room":"A","startNode":13,"startWeek":1,"step":2}]
        """.trimIndent()
        val result = WakeUpParser.parse(raw)
        assertEquals(14, result.periodTimes.size) // max(nodesPerDay=14, startNode+step-1=14)
        assertEquals(ImportNotice.WAKEUP_NO_PERIOD_TABLE, result.warnings.single().notice)
        assertEquals(13, result.blocks.single().startPeriod)
    }

    @Test
    fun `开学日非周一 - 回退所在周周一`() {
        val raw = """
            {"courseTableName":"t","startTime":"2026-09-09","maxWeek":20}
            [{"endTime":"08:45","node":1,"startTime":"08:00"}]
            [{"color":"#FFEF5350","courseName":"课","id":1}]
            [{"day":1,"endWeek":20,"id":1,"room":"A","startNode":1,"startWeek":1,"step":2}]
        """.trimIndent()
        val result = WakeUpParser.parse(raw)
        assertEquals(LocalDate.of(2026, 9, 7).toEpochDay(), result.term.firstDayEpochDay) // 09-09(三) → 09-07(一)
    }

    @Test
    fun `parseToDocument - 产出可导入的 ScheduleDocument`() {
        val doc = WakeUpParser.parseToDocument(sample())
        assertEquals(1, doc.terms.size)
        assertEquals(6, doc.courses.size)
        assertEquals(7, doc.blocks.size)
        assertEquals(12, doc.periodTimes.size)
        assertEquals(2, doc.formatVersion)
    }

    private fun realExport(
        periods: String = """[{"node":1,"startTime":"08:00","endTime":"08:45"}]""",
        table: String = """{"tableName":"大三上","nodes":20,"startDate":"2020-9-7","maxWeek":18}""",
        detail: String = """[{"id":1,"day":1,"startNode":1,"step":2,"startWeek":1,"endWeek":18}]""",
    ): String = listOf(
        """{"id":1,"name":"默认","sameLen":true,"courseLen":45}""",
        periods,
        table,
        """[{"id":1,"courseName":"课","color":"#FFEF5350"}]""",
        detail,
    ).joinToString("\n")

    @Test
    fun `真实导出 - 学期名、不补零开学日、总周数与时间戳`() {
        val result = WakeUpParser.parse(
            realExport(periods = """[{"node":1,"startTime":"08:00","endTime":"08:45"},{"node":2,"startTime":"08:55","endTime":"09:40"}]"""),
            now = 1234L,
        )
        assertEquals("大三上", result.term.name)
        assertEquals(LocalDate.of(2020, 9, 7).toEpochDay(), result.term.firstDayEpochDay)
        assertEquals(18, result.term.totalWeeks)
        assertEquals(1234L, result.term.updatedAt)
        assertTrue(result.periodTimes.all { it.updatedAt == 1234L })
        assertTrue(result.blocks.all { it.updatedAt == 1234L })
        assertTrue(result.warnings.isEmpty(), "作息表对象不该触发提示：${result.warnings}")
    }

    @Test
    fun `占位节次静默丢弃，非法节次丢弃并提示`() {
        val result = WakeUpParser.parse(
            realExport(
                periods = """[{"node":1,"startTime":"08:00","endTime":"08:45"},{"node":2,"startTime":"08:55","endTime":"09:40"},""" +
                    """{"node":3,"startTime":"00:00","endTime":"00:00"},{"node":0,"startTime":"07:00","endTime":"07:45"},""" +
                    """{"node":4,"startTime":"11:00","endTime":"10:00"}]""",
            ),
        )
        assertEquals(listOf(1, 2), result.periodTimes.map { it.periodIndex })
        assertEquals(2, result.warnings.count { it.notice == ImportNotice.WAKEUP_PERIOD_ROW_INVALID })
    }

    @Test
    fun `课程用到被丢掉的节次 - 补齐节次时间`() {
        val result = WakeUpParser.parse(
            realExport(
                periods = """[{"node":1,"startTime":"08:00","endTime":"08:45"},{"node":2,"startTime":"00:00","endTime":"00:00"}]""",
                detail = """[{"id":1,"day":1,"startNode":3,"step":2,"startWeek":1,"endWeek":18}]""",
            ),
        )
        assertEquals(listOf(1, 2, 3, 4), result.periodTimes.map { it.periodIndex })
        assertTrue(result.periodTimes.all { it.startMinuteOfDay < it.endMinuteOfDay })
        assertTrue(result.warnings.has(ImportNotice.SHIGUANG_PERIODS_EXTENDED))
    }

    @Test
    fun `节次表全是占位行 - 走默认模板`() {
        val result = WakeUpParser.parse(realExport(periods = """[{"node":1,"startTime":"00:00","endTime":"00:00"}]"""))
        assertEquals(20, result.periodTimes.size) // nodes=20
        assertTrue(result.warnings.has(ImportNotice.WAKEUP_NO_PERIOD_TABLE))
    }

    @Test
    fun `极端数值与错误类型 - 不崩溃也不无限分配`() {
        val result = WakeUpParser.parse(
            realExport(
                periods = """[{"node":{},"startTime":[],"endTime":"08:45"},{"node":999999999,"startTime":"08:00","endTime":"08:45"}]""",
                table = """{"tableName":[],"nodes":1000000000,"startDate":{},"maxWeek":[]}""",
                detail = """[{"id":1,"day":1,"startNode":2,"step":2147483647},{"id":{},"day":1,"startNode":1},{"id":1,"day":1,"startNode":2147483647,"step":2}]""",
            ),
            today = LocalDate.of(2026, 9, 9),
        )
        assertEquals(LocalDate.of(2026, 9, 7).toEpochDay(), result.term.firstDayEpochDay)
        assertEquals(2, result.blocks.single().endPeriod)
        assertTrue(result.periodTimes.size <= 60)
    }

    /** WakeUp 6.1.06「导出为备份」的原始文件：3 门课，含单双周、跳周、自定义时间、备注和空老师。 */
    private fun export6106(): String =
        javaClass.classLoader!!.getResourceAsStream("wakeup_export_6.1.06.wakeup_schedule")!!
            .readBytes().toString(Charsets.UTF_8)

    @Test
    fun `6点1点06 导出 - 每天节数按 nodes，不带入多余的占位节次`() {
        val result = WakeUpParser.parse(export6106())
        assertEquals((1..20).toList(), result.periodTimes.map { it.periodIndex })
        assertEquals(20 * 60 + 30, result.periodTimes[10].startMinuteOfDay)
    }

    @Test
    fun `6点1点06 导出 - 默认名未命名按开学日区分学期`() {
        val raw = export6106()
        assertEquals("导入的课表 2025-09-01", WakeUpParser.parse(raw).term.name)
        assertEquals(
            "导入的课表 2026-03-02",
            WakeUpParser.parse(raw.replace("2025-9-1", "2026-3-2")).term.name,
        )
    }

    @Test
    fun `6点1点06 导出 - 后面的时段没填老师时保留前面填的，备注一并导入`() {
        val courses = WakeUpParser.parse(export6106()).courses
        assertEquals(listOf("张老师", null, null), courses.map { it.teacher })
        assertEquals(listOf(null, "带听力耳机", null), courses.map { it.note })
    }

    @Test
    fun `6点1点06 导出 - 自定义时间按时间找节次并提示`() {
        val result = WakeUpParser.parse(export6106())
        // 09:00-10:30，文件里的节次仍是没改过的第 1-2 节
        val english = result.blocks.single { it.weekType == "EVEN" }
        assertEquals(2 to 3, english.startPeriod to english.endPeriod)
        val notice = result.warnings.single()
        assertEquals(ImportNotice.SHIGUANG_CUSTOM_TIME_NEAREST, notice.notice)
        assertEquals(listOf<Any>("大学英语", "09:00", 2), notice.args)
    }

    @Test
    fun `自定义时间和哪一节都对不上 - 按原节次保留并提示`() {
        val result = WakeUpParser.parse(export6106().replace("\"startTime\":\"09:00\",\"startWeek\"", "\"startTime\":\"05:00\",\"startWeek\""))
        val english = result.blocks.single { it.weekType == "EVEN" }
        assertEquals(1 to 2, english.startPeriod to english.endPeriod)
        assertEquals(ImportNotice.SHIGUANG_CUSTOM_TIME_DROPPED, result.warnings.single().notice)
    }

    @Test
    fun `6点1点06 导出 - 跳周拆成三段`() {
        val blocks = WakeUpParser.parse(export6106()).blocks.filter { it.dayOfWeek == 4 }
        assertEquals(listOf(1 to 2, 5 to 5, 8 to 10), blocks.map { it.startWeek to it.endWeek })
        assertTrue(blocks.all { it.startPeriod == 11 && it.endPeriod == 12 })
    }
}
