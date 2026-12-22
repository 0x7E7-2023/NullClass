package com.nullclass.core.model

/** 提醒排算的一个输出：一门课的一次具体上课时刻。 */
data class UpcomingClass(
    val course: Course,
    val block: ScheduleBlock,
    /** 开课时刻（epoch millis，含时区换算） */
    val startAtMillis: Long,
    val endAtMillis: Long,
)

/**
 * 提醒排算纯函数：给定学期课表与节次表，展开未来 [horizonDays] 天内的全部上课时刻。
 * 提醒调度（WorkManager）与「下一节课」展示共用，保证口径一致。
 */
object ReminderPlanner {

    /** 迟发补发的窗口：开课超过此时长的课不再补「已开始」通知（太晚没有意义）。 */
    const val LATE_CATCHUP_WINDOW_MS: Long = 30L * 60_000

    /**
     * 已发送键匹配容差。键是 blockId:startAt（墙钟 epoch），时区切换后同一节课
     * 重算出的 epoch 会漂移（最大约 26h），精确匹配失效 → TIMEZONE_CHANGED 触发
     * 重排时重复通知。容差取 24h 覆盖现实中的时区漂移；同一 block 的课每周最多
     * 一次（间隔 ≥7 天），不会误伤上周/下周的课。
     */
    const val SENT_KEY_TOLERANCE_MS: Long = 24L * 3600 * 1000

    /** 单次调课挪进来的那次课的提醒键后缀（后面接 [ClassMove.id]），见 [upcoming]。 */
    const val MOVED_KEY_SUFFIX = "#moved"

    /**
     * 「这一节课」的提醒是否已经发过：同 blockId 且 startAt 相差在
     * [SENT_KEY_TOLERANCE_MS] 内的已发送键都算（同时覆盖时钟回拨场景——epoch 不变
     * 的精确匹配是它的特例）。
     *
     * 串课把同一个 block 排到相邻两天时（来源日本身没放假），两次开课正好差 24h
     * ——容差是**严格小于**，刚好不误判成同一节。无夏令时的时区都如此；
     * 有夏令时的地区那两天相差 23h/25h，其中 23h 的一边会被当成已发过而少发一次。
     */
    fun isAlreadySent(upcoming: UpcomingClass, sentKeys: Set<String>): Boolean {
        val prefix = "${upcoming.block.id}:"
        val start = upcoming.startAtMillis
        // 旧版本给挪入的课记的键不带调课 id：只认时刻完全一致的，免得升级后再发一次
        if (MOVED_KEY_SUFFIX in upcoming.block.id) {
            val legacyId = upcoming.block.id.substringBefore(MOVED_KEY_SUFFIX) + MOVED_KEY_SUFFIX
            if ("$legacyId:$start" in sentKeys) return true
        }
        return sentKeys.any { key ->
            if (!key.startsWith(prefix)) return@any false
            val epoch = key.removePrefix(prefix).toLongOrNull() ?: return@any false
            kotlin.math.abs(epoch - start) < SENT_KEY_TOLERANCE_MS
        }
    }

    /**
     * 迟发补发判定：提醒时刻已过（没赶上）的一节课要不要补发「已开始」通知。
     *
     * - 课还没开始（还在提前量窗口内）→ 不补：调度方会把任务重新入队立即发
     * - 已开课但下课了 → 不补（下课了才知道没意义）
     * - 开课超过 [LATE_CATCHUP_WINDOW_MS] → 不补（迟太久）
     * - 已发过 → 不补（[isAlreadySent] 容差匹配，防止每次重排都复活已划掉的通知）
     */
    fun shouldSendLate(
        upcoming: UpcomingClass,
        nowMillis: Long,
        sentKeys: Set<String>,
        windowMs: Long = LATE_CATCHUP_WINDOW_MS,
    ): Boolean {
        if (upcoming.startAtMillis > nowMillis) return false
        if (upcoming.endAtMillis <= nowMillis) return false
        if (nowMillis - upcoming.startAtMillis > windowMs) return false
        return !isAlreadySent(upcoming, sentKeys)
    }

    /**
     * 考试 / 日程提醒任务过了这个时刻才执行（长时间关机后开机）就不再发。
     * 提前提醒：开始了就作废；准点提醒本来就在开始时刻触发，给 [LATE_CATCHUP_WINDOW_MS] 的余量。
     */
    fun reminderExpiresAt(startAtMillis: Long, remindAtMillis: Long): Long =
        if (remindAtMillis < startAtMillis) startAtMillis else startAtMillis + LATE_CATCHUP_WINDOW_MS

    /** 通知 tag（也是已发送去重键）：blockId:startAt。 */
    fun reminderTag(upcoming: UpcomingClass): String =
        "${upcoming.block.id}:${upcoming.startAtMillis}"

    /**
     * 排算 [fromMillis, fromMillis + horizonDays 天] 内的全部上课时刻，按开始时间升序。
     *
     * - 学期外的日期跳过（weekOf == null）
     * - [skipDates] 里的日期跳过（节假日/手动跳过：这天不上课）
     * - [dayOverrides] 串课表（date → source date，见 [DayOverrides]）：被串过的那天
     *   排来源日的课，时刻仍按这一天的墙钟算
     * - [classMoves] 单次调课（见 [ClassMoves]）：挪走的那一次不排，挪进来的按新节次排
     * - 节次表缺该 block 起止节次对应行 → 静默跳过（用户改过节次表的防御）
     * - 今天已结束（endAt <= fromMillis）的课不出现；进行中/未开始的保留
     */
    fun upcoming(
        term: Term,
        schedule: List<CourseWithBlocks>,
        periodTimes: List<PeriodTime>,
        fromMillis: Long,
        horizonDays: Int = 14,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
        skipDates: Set<Long> = emptySet(),
        dayOverrides: Map<Long, Long> = emptyMap(),
        classMoves: List<ClassMove> = emptyList(),
    ): List<UpcomingClass> {
        require(horizonDays >= 0) { "horizonDays must be >= 0" }

        val fromDay = java.time.Instant.ofEpochMilli(fromMillis).atZone(zone).toLocalDate()
        val timesByIndex = periodTimes.associateBy { it.periodIndex }
        val result = mutableListOf<UpcomingClass>()

        for (dayOffset in 0..horizonDays) {
            val day = fromDay.plusDays(dayOffset.toLong())
            if (day.toEpochDay() in skipDates) continue
            // 学期外整天没课：串课和单次调课都不凭空造课（同 [DayOverrides.originOf] 口径）
            if (term.weekOf(day.toEpochDay()) == null) continue
            // 串课：课取自来源日那一格，[dayStart] 仍是这一天的零点；来源日在学期外时串来的课为空
            val base = DayOverrides.blocksOn(term, schedule, dayOverrides, day.toEpochDay())
            val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()

            // 挪进来的每次课各用一个提醒键：同键会被 [isAlreadySent] 的 24h 容差当成同一节
            // （原来那次、或同一课块的另一次调课发过后，这次就静默不提醒了）。block.id 在提醒里只当键用。
            val movedIn = classMoves.filter { it.toEpochDay == day.toEpochDay() }.flatMap { move ->
                ClassMoves.movedIn(term, schedule, listOf(move), day.toEpochDay())
                    .map { it.copy(block = it.block.copy(id = it.block.id + MOVED_KEY_SUFFIX + move.id)) }
            }
            val placedToday = ClassMoves.withoutMovedAway(base, classMoves, day.toEpochDay()) + movedIn
            for (placed in placedToday) {
                val startTime = timesByIndex[placed.block.startPeriod] ?: continue
                val endTime = timesByIndex[placed.block.endPeriod] ?: continue
                val startAt = dayStart + startTime.startMinuteOfDay * 60_000L
                val endAt = dayStart + endTime.endMinuteOfDay * 60_000L
                if (endAt <= fromMillis) continue // 今天已结束的
                result.add(UpcomingClass(placed.course, placed.block, startAt, endAt))
            }
        }
        return result.sortedBy { it.startAtMillis }
    }
}
