package com.nullclass.importer.wakeup

import com.nullclass.core.model.DefaultPeriodTimes
import com.nullclass.core.model.MAX_TOTAL_WEEKS
import com.nullclass.importer.BlockDto
import com.nullclass.importer.ImportNotice
import com.nullclass.importer.ImportNoticeEntry
import com.nullclass.importer.ImportProvenance
import com.nullclass.importer.ScheduleFileError
import com.nullclass.importer.ScheduleFileException
import com.nullclass.importer.CourseDto
import com.nullclass.importer.PeriodTimeDto
import com.nullclass.importer.TermDto
import com.nullclass.importer.ScheduleDocument
import com.nullclass.importer.shiguang.ShiguangParser
import com.nullclass.importer.shiguang.ShiguangParser.MAX_PERIOD_INDEX
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs

/**
 * WakeUp 课表（.wakeup_schedule）解析器。
 *
 * 真实格式为**逐行 JSON**（每行一个独立 JSON 文档）：
 * 作息表对象 / 节次时间数组 / 学期设置对象 / CourseInfo 数组（课名+颜色）/ Course 数组（时间安排），
 * 有的版本另带版本号字符串行。
 * **红线：不得依赖行号**——各版本 WakeUp 行数与顺序有差异，逐行尝试解析、按内容特征分类。
 */
object WakeUpParser {

    /** 与 core:ui CoursePalette 同源的 12 色 RGB（纯 JVM 模块不依赖 Compose，复制一份）。 */
    private val PaletteRgb = intArrayOf(
        0xE8595B, 0xE64980, 0x9C36B5, 0x6741D9, 0x3B5BDB, 0x1C7ED6,
        0x0CA678, 0x2F9E44, 0x74B816, 0xF59F00, 0xE8590C, 0x846358,
    )

    /** 节次表补齐时用的课长与课间（分钟），与默认节次模板一致。 */
    private const val CLASS_DURATION = 45
    private const val BREAK_DURATION = 10

    /** WakeUp 新建课表的默认名。 */
    private const val UNNAMED_TABLE = "未命名"

    /** WakeUp 写的开学日可能不补零（2020-9-7），ISO_LOCAL_DATE 认不了。 */
    private val DateFormat = DateTimeFormatter.ofPattern("yyyy-M-d")

    data class WakeUpResult(
        val term: TermDto,
        val courses: List<CourseDto>,
        val blocks: List<BlockDto>,
        val periodTimes: List<PeriodTimeDto>,
        /** 跳过了什么、替成了什么。只带标识与参数，文案由界面层按当前语言取。 */
        val warnings: List<ImportNoticeEntry>,
    )

    /**
     * @param today 缺开学日时的推算基准（测试注入）
     * @param now 审计时间戳（测试注入）。必须是真实时间：重新导入同名学期按时间戳合并，0 永远输给本地旧值
     * @throws IllegalArgumentException 带用户可读 message
     */
    fun parse(
        raw: String,
        today: LocalDate = LocalDate.now(),
        now: Long = System.currentTimeMillis(),
    ): WakeUpResult {
        val warnings = mutableListOf<ImportNoticeEntry>()
        val json = Json { ignoreUnknownKeys = true }

        var settings: JsonObject? = null
        var periodRows: List<JsonObject>? = null
        var courseInfoRows: List<JsonObject>? = null
        var courseRows: List<JsonObject>? = null

        for ((index, line) in raw.lineSequence().map { it.trim() }.withIndex()) {
            if (line.isEmpty()) continue
            val element: JsonElement = try {
                json.parseToJsonElement(line)
            } catch (e: kotlinx.serialization.SerializationException) {
                warnings.add(
                    ImportNoticeEntry(ImportNotice.WAKEUP_LINE_UNPARSABLE, listOf(index + 1)),
                )
                continue
            }
            when (element) {
                is JsonPrimitive -> continue // 版本号行，忽略
                is JsonObject ->
                    // 学期设置（TableBean；courseTableName/startTime 是旧键名），按内容特征认，不看行号
                    if (element.containsKey("tableName") ||
                        element.containsKey("courseTableName") ||
                        ((element.containsKey("startDate") || element.containsKey("startTime")) &&
                            element.containsKey("maxWeek"))
                    ) {
                        settings = element
                    } else if (!element.containsKey("courseLen") && !element.containsKey("sameLen")) {
                        // 带这两个键的是作息表对象（TimeTableBean），里面没有要读的东西
                        warnings.add(
                            ImportNoticeEntry(ImportNotice.WAKEUP_LINE_NOT_OBJECT, listOf(index + 1)),
                        )
                    }

                is JsonArray -> when {
                    element.jsonArray.all { it is JsonObject } -> {
                        val objects = element.jsonArray.map { it.jsonObject }
                        when {
                            objects.any { it.containsKey("courseName") } ->
                                courseInfoRows = (courseInfoRows ?: emptyList()) + objects

                            objects.any { it.containsKey("startNode") } ->
                                courseRows = (courseRows ?: emptyList()) + objects

                            objects.any { it.containsKey("node") && it.containsKey("startTime") } ->
                                periodRows = (periodRows ?: emptyList()) + objects

                            else -> warnings.add(
                                ImportNoticeEntry(ImportNotice.WAKEUP_LINE_NOT_ARRAY, listOf(index + 1)),
                            )
                        }
                    }

                    else -> warnings.add(
                        ImportNoticeEntry(ImportNotice.WAKEUP_LINE_NOT_ARRAY, listOf(index + 1)),
                    )
                }
            }
        }

        if (courseRows == null) {
            throw ScheduleFileException(ScheduleFileError.WAKEUP_NO_SCHEDULE)
        }
        if (courseInfoRows == null) {
            throw ScheduleFileException(ScheduleFileError.WAKEUP_NO_COURSES)
        }

        // ---- 学期 ----
        val settingsObj = settings
        val startDate = parseDate(settingsObj?.str("startDate") ?: settingsObj?.str("startTime"))
        // 兜底学期名是**写进数据库的数据**（会同步到其他设备、也是合并的对齐键），
        // 不是界面文案，所以保留中文字面量、不随界面语言变化。
        // 带上开学日：否则两个学期的无名课表会被认成同一个，上学期的课被打墓碑。
        // 没改过名的课表导出来就叫「未命名」，同样当作无名
        val termName = (settingsObj?.str("tableName") ?: settingsObj?.str("courseTableName"))
            ?.takeIf { it.isNotBlank() && it != UNNAMED_TABLE }
            ?: if (startDate == null) "导入的课表" else "导入的课表 $startDate"
        val rawWeeks = settingsObj?.int("maxWeek") ?: 20
        val totalWeeks = rawWeeks.coerceIn(1, MAX_TOTAL_WEEKS)
        if (totalWeeks != rawWeeks) {
            warnings.add(
                ImportNoticeEntry(ImportNotice.WAKEUP_WEEKS_TRUNCATED, listOf(rawWeeks, totalWeeks)),
            )
        }
        val firstDayEpochDay = mondayOf(startDate ?: today)
        val termId = UUID.randomUUID().toString()
        val term = TermDto(
            id = termId, name = termName, firstDayEpochDay = firstDayEpochDay, totalWeeks = totalWeeks,
            isCurrent = false, createdAt = now, updatedAt = now,
        )

        // ---- 节次表（WakeUp 自带的优先） ----
        val tablePeriods = linkedMapOf<Int, PeriodTimeDto>()
        periodRows?.forEachIndexed { i, row ->
            val index = row.int("node")
            val start = parseHm(row.str("startTime"))
            val end = parseHm(row.str("endTime"))
            // WakeUp 默认作息表把没设置的节次写成 00:00-00:00，不算错误
            if (start == 0 && end == 0) return@forEachIndexed
            if (index == null || index !in 1..MAX_PERIOD_INDEX || start == null || end == null || end <= start) {
                // B8：不再静默丢弃
                warnings.add(
                    ImportNoticeEntry(ImportNotice.WAKEUP_PERIOD_ROW_INVALID, listOf(i + 1)),
                )
                return@forEachIndexed
            }
            tablePeriods[index] = PeriodTimeDto(
                termId = termId, periodIndex = index,
                startMinuteOfDay = start, endMinuteOfDay = end,
                session = sessionOf(start), updatedAt = now,
            )
        }

        // nodes 是 TableBean 的每天节数，nodesPerDay 是旧键名。节次表总是写满 60 行，超出每天节数的是用不到的占位
        val declaredNodes = (settingsObj?.int("nodes") ?: settingsObj?.int("nodesPerDay") ?: 0)
            .coerceIn(0, MAX_PERIOD_INDEX)
        val shownPeriods = tablePeriods.values.filter { declaredNodes == 0 || it.periodIndex <= declaredNodes }

        // ---- 课程（CourseInfo × 去重 id）----
        val nameById = linkedMapOf<Int, Pair<String, Int>>() // wakeup id -> (课名, colorIndex)
        val noteById = mutableMapOf<Int, String>()
        for (row in courseInfoRows) {
            val id = row.int("id")
            val name = row.str("courseName")
            if (id == null || name.isNullOrBlank()) continue
            val colorIndex = nearestColor(row.str("color"))
            nameById[id] = name to colorIndex
            row.str("note")?.takeIf { it.isNotBlank() }?.let { noteById[id] = it }
        }
        if (nameById.isEmpty()) throw ScheduleFileException(ScheduleFileError.WAKEUP_EMPTY_COURSES)

        // Course 行里出现但 CourseInfo 没有的 id → 生成占位课名
        courseRows.forEach { row ->
            val id = row.int("id") ?: return@forEach
            if (id !in nameById) {
                warnings.add(
                    ImportNoticeEntry(ImportNotice.WAKEUP_COURSE_NO_NAME, listOf(id)),
                )
                // 同上：补出来的课名会进数据库，属数据不属文案
                nameById[id] = "课程 $id" to id.mod(PaletteRgb.size)
            }
        }

        val courses = nameById.map { (wakeupId, nameAndColor) ->
            CourseDto(
                id = UUID.randomUUID().toString(),
                termId = termId,
                name = nameAndColor.first,
                teacher = courseRows.filter { it.int("id") == wakeupId }
                    .mapNotNull { row -> row.str("teacher")?.takeIf { it.isNotBlank() } }
                    .lastOrNull(),
                note = noteById[wakeupId],
                colorIndex = nameAndColor.second,
                createdAt = now, updatedAt = now,
            )
        }

        // ---- 安排（每条 Course 行一块）----
        val courseIdByWakeupId = nameById.keys.zip(courses.map { it.id }).toMap()
        var customTimeDropped = 0
        val blocks = courseRows.mapIndexedNotNull { i, row ->
            val wakeupId = row.int("id")
            val day = row.int("day")
            val startNode = row.int("startNode")
            if (wakeupId == null || day == null || startNode == null) {
                // B8：不再静默丢弃
                warnings.add(
                    ImportNoticeEntry(ImportNotice.WAKEUP_BLOCK_MISSING_FIELD, listOf(i + 1)),
                )
                return@mapIndexedNotNull null
            }
            val rawStep = row.int("step") ?: 1
            // step=0/负数会让 endPeriod = startNode+step-1 倒挂，过大会溢出或撑爆节次表，按 1 节保留该课（B8）
            val stepOk = rawStep >= 1 && rawStep - 1 <= MAX_PERIOD_INDEX - startNode.coerceIn(1, MAX_PERIOD_INDEX)
            if (!stepOk) {
                warnings.add(
                    ImportNoticeEntry(
                        ImportNotice.WAKEUP_BLOCK_BAD_STEP,
                        listOf(i + 1, rawStep.toString()),
                    ),
                )
            }
            val step = if (stepOk) rawStep else 1
            val startWeek = (row.int("startWeek") ?: 1).coerceIn(1, totalWeeks)
            val endWeek = (row.int("endWeek") ?: totalWeeks).coerceIn(1, totalWeeks)
            if (day !in 1..7) {
                warnings.add(
                    ImportNoticeEntry(ImportNotice.WAKEUP_BLOCK_BAD_DAY, listOf(i + 1, day.toString())),
                )
                return@mapIndexedNotNull null
            }
            if (startNode !in 1..MAX_PERIOD_INDEX) {
                warnings.add(
                    ImportNoticeEntry(
                        ImportNotice.WAKEUP_BLOCK_BAD_START,
                        listOf(i + 1, startNode.toString()),
                    ),
                )
                return@mapIndexedNotNull null
            }
            // 自定义时间的课，WakeUp 只按时间显示，startNode/step 是没改过的默认值
            val customStart = if (row.str("ownTime") == "true") parseHm(row.str("startTime")) else null
            val customPeriods = customStart?.let { nearestPeriods(shownPeriods, it, parseHm(row.str("endTime"))) }
            if (customStart != null && customPeriods == null) customTimeDropped++
            if (customStart != null && customPeriods != null) {
                warnings.add(
                    ImportNoticeEntry(
                        ImportNotice.SHIGUANG_CUSTOM_TIME_NEAREST,
                        listOf(
                            nameById.getValue(wakeupId).first,
                            ShiguangParser.formatHm(customStart),
                            customPeriods.first,
                        ),
                    ),
                )
            }
            BlockDto(
                id = UUID.randomUUID().toString(),
                courseId = courseIdByWakeupId[wakeupId] ?: return@mapIndexedNotNull null,
                termId = termId,
                startWeek = minOf(startWeek, endWeek),
                endWeek = maxOf(startWeek, endWeek),
                weekType = when (row.int("type")) {
                    1 -> "ODD"
                    2 -> "EVEN"
                    else -> "ALL" // 0 或缺失
                },
                dayOfWeek = day,
                startPeriod = customPeriods?.first ?: startNode,
                endPeriod = customPeriods?.last ?: (startNode + step - 1),
                location = row.str("room")?.takeIf { it.isNotBlank() },
                createdAt = now, updatedAt = now,
            )
        }

        if (customTimeDropped > 0) {
            warnings.add(ImportNoticeEntry(ImportNotice.SHIGUANG_CUSTOM_TIME_DROPPED, listOf(customTimeDropped)))
        }

        // ---- 节次表补齐：课块不能落在没有时间的节上 ----
        val maxEnd = blocks.maxOfOrNull { it.endPeriod } ?: 0
        val periodTimes = if (tablePeriods.isEmpty()) {
            warnings.add(ImportNoticeEntry(ImportNotice.WAKEUP_NO_PERIOD_TABLE))
            buildDefaultPeriods(termId, maxOf(declaredNodes, maxEnd, 1), now)
        } else {
            val table = tablePeriods.values
                .filter { declaredNodes == 0 || it.periodIndex <= maxOf(declaredNodes, maxEnd) }
                .ifEmpty { tablePeriods.values }
                .sortedBy { it.periodIndex }
            extend(table, maxOf(maxEnd, table.last().periodIndex), termId, now).also {
                if (it.size > table.size) {
                    warnings.add(
                        ImportNoticeEntry(
                            ImportNotice.SHIGUANG_PERIODS_EXTENDED,
                            listOf(maxOf(maxEnd, table.last().periodIndex), table.size, CLASS_DURATION, BREAK_DURATION),
                        ),
                    )
                }
            }
        }

        return WakeUpResult(term, courses, blocks, periodTimes, warnings)
    }

    /** 便捷方法：直接产出可进 ImportPreview 的 ScheduleDocument。 */
    fun parseToDocument(raw: String): ScheduleDocument {
        val result = parse(raw)
        return ScheduleDocument(
            deviceId = ImportProvenance.WAKEUP_IMPORT,
            generatedAt = System.currentTimeMillis(),
            terms = listOf(result.term),
            courses = result.courses,
            blocks = result.blocks,
            periodTimes = result.periodTimes,
        )
    }

    // ---- 内部工具 ----

    /** 起止时间各取最接近的一节；上课时间和哪一节都对不上时返回 null。 */
    private fun nearestPeriods(periods: List<PeriodTimeDto>, start: Int, end: Int?): IntRange? {
        val first = periods.minByOrNull { abs(it.startMinuteOfDay - start) }
            ?.takeIf { abs(it.startMinuteOfDay - start) <= ShiguangParser.NEAREST_PERIOD_TOLERANCE }
            ?: return null
        val last = periods.filter { it.periodIndex >= first.periodIndex }
            .minByOrNull { abs(it.endMinuteOfDay - (end ?: first.endMinuteOfDay)) } ?: first
        return first.periodIndex..last.periodIndex
    }

    private fun extend(periods: List<PeriodTimeDto>, max: Int, termId: String, now: Long): List<PeriodTimeDto> =
        ShiguangParser.extendPeriods(periods, max, CLASS_DURATION, BREAK_DURATION, termId, now)

    /** 默认模板取前 [count] 节，超出模板的部分补齐（保证不越过 24:00）。 */
    private fun buildDefaultPeriods(termId: String, count: Int, now: Long): List<PeriodTimeDto> {
        val template = DefaultPeriodTimes.create(termId).take(count).map {
            PeriodTimeDto(termId, it.periodIndex, it.startMinuteOfDay, it.endMinuteOfDay, it.session, now)
        }
        return extend(template, count, termId, now)
    }

    // 类型不符（"id":{}）按缺字段处理；jsonPrimitive 会直接抛
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    /** "HH:mm" / "HH：mm" → 分钟数；不合法返回 null。 */
    private fun parseHm(text: String?): Int? {
        val m = Regex("""^\s*(\d{1,2})[:：](\d{2})\s*$""").matchEntire(text ?: return null) ?: return null
        val hour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = m.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    private fun parseDate(text: String?): LocalDate? = try {
        text?.trim()?.let { LocalDate.parse(it, DateFormat) }
    } catch (e: java.time.format.DateTimeParseException) {
        null
    }

    /** 回退到所在周周一的 epoch day。 */
    private fun mondayOf(date: LocalDate): Long = date.with(DayOfWeek.MONDAY).toEpochDay()

    /** 与 core:model Session 对齐：0 上午 / 1 下午 / 2 晚上。 */
    private fun sessionOf(startMinuteOfDay: Int): Int = when {
        startMinuteOfDay < 12 * 60 -> 0
        startMinuteOfDay < 18 * 60 -> 1
        else -> 2
    }

    /** "#AARRGGBB"/"AARRGGBB"/"#RRGGBB" → 调色板欧氏最近色下标；解析失败返回 0。 */
    internal fun nearestColor(color: String?): Int {
        val hex = color?.removePrefix("#")?.takeLast(6) ?: return 0
        val rgb = hex.toIntOrNull(16) ?: return 0
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        var best = 0
        var bestDist = Int.MAX_VALUE
        PaletteRgb.forEachIndexed { index, palette ->
            val pr = (palette shr 16) and 0xFF
            val pg = (palette shr 8) and 0xFF
            val pb = palette and 0xFF
            val dist = (r - pr) * (r - pr) + (g - pg) * (g - pg) + (b - pb) * (b - pb)
            if (dist < bestDist) {
                bestDist = dist
                best = index
            }
        }
        return best
    }

}
