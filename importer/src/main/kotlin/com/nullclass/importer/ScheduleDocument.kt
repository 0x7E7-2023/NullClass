package com.nullclass.importer

import com.nullclass.core.model.MAX_TOTAL_WEEKS
import com.nullclass.core.model.MINUTES_PER_DAY
import kotlinx.serialization.Serializable

/**
 * 空课课表文档（formatVersion 2）。
 *
 * **线上契约**：`.nullclass` 文件与 WebDAV 同步的 snapshot.json 完全同构
 * （.nullclass 文件 = snapshot.json 的内容），每条记录携带完整审计字段，
 * 支持逐记录 LWW 合并与删除传播——导入 = 一次单向同步。
 *
 * 线上格式一旦发布就是契约，必须独立于应用内部模型演进；
 * v2 起新增字段必须给默认值（codec 配置 encodeDefaults + ignoreUnknownKeys，旧版本可读可写）。
 * 「课表」（[TimetableDto] / [TermDto.timetableId]）就是按这个约定加的：
 * 旧版本写的快照里没有这些字段 → 归属为空 → 由 SyncEngine 解析到当前课表。
 * 考试记录同样作为文档末尾的可选字段加入，旧版本读取时会得到空列表。
 */
@Serializable
data class ScheduleDocument(
    val formatVersion: Int = FORMAT_VERSION,
    val deviceId: String,
    val generatedAt: Long,
    val timetables: List<TimetableDto> = emptyList(),
    val terms: List<TermDto>,
    val courses: List<CourseDto>,
    val blocks: List<BlockDto>,
    val periodTimes: List<PeriodTimeDto>,
    /** 课程考试；旧快照没有该字段时按空列表读取。 */
    val exams: List<ExamDto> = emptyList(),
) {
    companion object {
        const val FORMAT_VERSION = 2
    }
}

/**
 * 导入来源标记（[ScheduleDocument.deviceId] 的取值约定）。
 *
 * `jw-*`（教务适配器）、[WAKEUP_IMPORT]（WakeUp 迁移）、[SHIGUANG_IMPORT]（拾光迁移）
 * 与 [QR_IMPORT]（扫码分享包）这类来源**每次导入都重新生成记录 UUID**，纯按 ID 合并会让
 * 重复导入变成复制一份—— :sync 的 ImportAligner 靠这个标记决定要不要先做「同名学期对齐」。
 * 其余来源（`.nullclass` 备份，deviceId = 导出设备）沿用记录原有 ID，走纯 LWW 即可。
 */
object ImportProvenance {
    /** 教务适配器：`jw-<schoolKey>`。 */
    const val JW_PREFIX = "jw-"

    /** WakeUp 迁移。 */
    const val WAKEUP_IMPORT = "wakeup-import"

    /** 拾光课程表导出文件（shiguangschedule_*.json）迁移。 */
    const val SHIGUANG_IMPORT = "shiguang-import"

    /** 扫码分享包（NULLCLASS3，重铸 ID 的当前学期书包）。 */
    const val QR_IMPORT = "qr-import"

    fun isFreshIdImport(deviceId: String): Boolean =
        deviceId.startsWith(JW_PREFIX) || deviceId == WAKEUP_IMPORT ||
            deviceId == SHIGUANG_IMPORT || deviceId == QR_IMPORT
}

/** 课表（顶层容器，v2 格式的后加字段；旧版本快照里没有）。 */
@Serializable
data class TimetableDto(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
data class TermDto(
    val id: String,
    val name: String,
    val firstDayEpochDay: Long,
    val totalWeeks: Int,
    val isCurrent: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    /** 所属课表 id；空串 = 旧版本写的（归属解析见 SyncEngine）。放在末尾让既有按位构造不破。 */
    val timetableId: String = "",
    /**
     * 何时被设为当前学期（与内容的 [updatedAt] 分开，切换当前学期不该让整条学期和节次表在 LWW 里胜出）。
     * 0 = 从未设过；null = 旧版本写的快照没有这个字段，读取一律走 [currentStamp]。
     */
    val currentSince: Long? = null,
)

/** 旧版本切换当前学期时刷新的是 updatedAt，所以缺字段的当前学期拿它顶上。 */
val TermDto.currentStamp: Long
    get() = currentSince ?: if (isCurrent) updatedAt else 0L

@Serializable
data class CourseDto(
    val id: String,
    val termId: String,
    val name: String,
    val teacher: String? = null,
    val note: String? = null,
    val colorIndex: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
data class BlockDto(
    val id: String,
    val courseId: String,
    val termId: String,
    val startWeek: Int,
    val endWeek: Int,
    /** "ALL" | "ODD" | "EVEN" */
    val weekType: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val location: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

/** 随所属 term 整体合并，无墓碑。 */
@Serializable
data class PeriodTimeDto(
    val termId: String,
    val periodIndex: Int,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val session: Int,
    val updatedAt: Long,
)

/** 一门课程的一次考试；courseId 是唯一归属来源。 */
@Serializable
data class ExamDto(
    val id: String,
    val courseId: String,
    val title: String,
    val dateEpochDay: Long,
    val startMinuteOfDay: Int? = null,
    val endMinuteOfDay: Int? = null,
    val location: String? = null,
    val seat: String? = null,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

/** manifest.json：WebDAV 远端版本指针（同步专用，不进 .nullclass 文件）。 */
@Serializable
data class ManifestDto(
    val formatVersion: Int = ScheduleDocument.FORMAT_VERSION,
    val deviceId: String,
    val generatedAt: Long,
    val rev: Long,
)

/** 能让 LocalDate 运算和换算毫秒都不溢出的日期范围（epoch day，约公元前 768 年到 4707 年）。 */
private val SAFE_EPOCH_DAYS = -1_000_000L..1_000_000L

/**
 * 把文档收拾到领域模型 init 能接受的范围。文件、二维码、远端快照和第三方导入都是外部数据，
 * 越界值一旦写库，每次读取都会抛异常。
 *
 * 学期只夹不丢（丢了整学期课程就没了）；课块周次先夹，仍不合法才丢。
 */
fun ScheduleDocument.sanitized(): ScheduleDocument = copy(
    terms = terms.map {
        it.copy(
            totalWeeks = it.totalWeeks.coerceIn(1, MAX_TOTAL_WEEKS),
            firstDayEpochDay = it.firstDayEpochDay.coerceIn(SAFE_EPOCH_DAYS),
        )
    },
    blocks = blocks.mapNotNull { block ->
        val startWeek = block.startWeek.coerceIn(1, MAX_TOTAL_WEEKS)
        val endWeek = block.endWeek.coerceIn(1, MAX_TOTAL_WEEKS)
        block.copy(startWeek = startWeek, endWeek = endWeek).takeIf {
            startWeek <= endWeek && block.dayOfWeek in 1..7 &&
                block.startPeriod >= 1 && block.startPeriod <= block.endPeriod
        }
    },
    periodTimes = periodTimes.filter {
        it.periodIndex >= 1 && it.startMinuteOfDay >= 0 && it.endMinuteOfDay <= MINUTES_PER_DAY &&
            it.startMinuteOfDay < it.endMinuteOfDay
    },
    exams = exams.map {
        it.copy(
            dateEpochDay = it.dateEpochDay.coerceIn(SAFE_EPOCH_DAYS),
            startMinuteOfDay = it.startMinuteOfDay?.takeIf { m -> m in 0 until MINUTES_PER_DAY },
            endMinuteOfDay = it.endMinuteOfDay?.takeIf { m -> m in 0..MINUTES_PER_DAY },
        )
    },
)
