package com.nullclass.app.notification

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nullclass.core.data.prefs.UserPreferencesRepository
import com.nullclass.core.data.repository.CourseRepository
import com.nullclass.core.data.repository.DayOverrideRepository
import com.nullclass.core.data.repository.HolidayRepository
import com.nullclass.core.data.repository.TermRepository
import com.nullclass.core.model.ReminderPlanner
import com.nullclass.app.R
import com.nullclass.core.model.ScheduleFormat
import com.nullclass.core.ui.i18n.ScheduleText
import com.nullclass.core.ui.R as CoreR
import com.nullclass.core.model.UpcomingClass
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 课程提醒编排：排算未来 14 天的上课时刻，按配置走两条投递路径之一。
 *
 * - WorkManager（默认）：持久化、免权限；Doze 下误差 0~15 分钟
 * - 精确闹钟（可选，默认关）：开关开且系统授权后到点准时；未授权/关回落 WorkManager
 * - 跳过日期（节假日/手动）里的课不排（[ReminderPlanner.upcoming] 过滤）
 * - 串课（调休）当天排的是来源日的课，时刻按当天的作息（同上，口径在 core:model）
 * - uniqueWork 名 / 闹钟 URI 都含 blockId+startAt 保证幂等；先入队、再按名单取消不再需要的
 * - 精确路径另留一份晚 [EXACT_FALLBACK_DELAY_MS] 的 WorkManager 兜底：收回精确闹钟授权时系统
 *   取消全部闹钟、结束进程且不发广播。[ClassStartWorker] 执行前查已发送键，正常情况不双发
 * - remindAt 已过但课未开始 → WorkManager 任务（精确路径下是兜底任务）补入队；
 *   课已开始 → 按 [ReminderPlanner.shouldSendLate] 判定补发「已开始」迟发通知
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val termRepository: TermRepository,
    private val courseRepository: CourseRepository,
    private val userPrefs: UserPreferencesRepository,
    private val holidayRepository: HolidayRepository,
    private val dayOverrideRepository: DayOverrideRepository,
    private val exactAlarmScheduler: ExactAlarmScheduler,
    private val examReminderScheduler: ExamReminderScheduler,
    private val eventReminderScheduler: EventReminderScheduler,
) {

    /**
     * 日程提醒放在 finally：课程/考试那段抛错（WorkManager/Room 瞬时故障）时日程照排，
     * 原异常照样抛给调用方（每日维护据此 retry）。
     */
    suspend fun reschedule() {
        try {
            rescheduleClassesAndExams()
        } finally {
            // 日程提醒每条自带提前量、不挂学期，同样搭这套触发点
            eventReminderScheduler.reschedule()
        }
    }

    private suspend fun rescheduleClassesAndExams() {
        val wm = WorkManager.getInstance(context)
        val leadMinutes = userPrefs.reminderLeadMinutes.first()
        val term = termRepository.getCurrent()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val sentKeys = userPrefs.sentReminderKeys.first()

        // 先入队、后按名单取消：取消与入队之间有多个 suspend 点（DataStore/Room 读），
        // 「先全 cancel 再入队」中途进程被杀会留下空窗——全部提醒丢失到下次触发。
        val desired = mutableSetOf<String>()
        if (leadMinutes != 0 && term != null) {
            val schedule = courseRepository.observeSchedule(term.id).first()
            val times = termRepository.getPeriodTimes(term.id)
            val skipDates = holidayRepository.skipEpochDays()
            val dayOverrides = dayOverrideRepository.indexNow()
            val classMoves = dayOverrideRepository.movesNow()

            val planned = ReminderPlanner.upcoming(
                term, schedule, times, now,
                horizonDays = HORIZON_DAYS, zone = zone, skipDates = skipDates,
                dayOverrides = dayOverrides,
                classMoves = classMoves,
            )

            if (exactAlarmScheduler.canUseExact()) {
                // 精确路径：排闹钟 + 兜底任务；非兜底的旧任务不在 desired 里，末尾取消。
                // remindAt 已过的不再补排闹钟，由兜底任务发；迟发补发判定两条路径共用。
                val pending = planned
                    .filter { it.startAtMillis > now }
                    .filter { !ReminderPlanner.isAlreadySent(it, sentKeys) }
                exactAlarmScheduler.reschedule(pending.map { it.toExactReminder(leadMinutes, zone) }, now)
                pending.forEach { upcoming ->
                    val remindAt = upcoming.startAtMillis - leadMinutes * 60_000L
                    val data = upcoming.toWorkData(zone)
                    // 名字带上触发时刻和内容：没变化的重排靠 KEEP 原样保留，改了就换名、旧的被取消
                    val name = uniqueNameOf(upcoming.block.id, upcoming.startAtMillis) +
                        "_fallback_${(data.keyValueMap + ("remindAt" to remindAt)).hashCode()}"
                    enqueueClassWork(
                        wm, name, ExistingWorkPolicy.KEEP,
                        remindAt + EXACT_FALLBACK_DELAY_MS - now, data,
                    )
                    desired += name
                }
                planned
                    .filter { it.startAtMillis <= now }
                    .forEach { sendLateIfNeeded(it, sentKeys) }
            } else {
                exactAlarmScheduler.cancelAll()
                planned.forEach { upcoming ->
                    val remindAt = upcoming.startAtMillis - leadMinutes * 60_000L
                    if (upcoming.startAtMillis <= now) {
                        // 课已开始：迟发补发（进行中且未发过才补）
                        sendLateIfNeeded(upcoming, sentKeys)
                        return@forEach
                    }
                    if (ReminderPlanner.isAlreadySent(upcoming, sentKeys)) {
                        // 已发过（±24h 容差匹配：时区切换后同一节课重算的 epoch 也能对上；
                        // 时钟回拨时 remindAt 会重新大于 now，同样不能再入队）——
                        // 重入队会复活已划掉的通知，或换时区后立即重复通知
                        return@forEach
                    }
                    val name = uniqueNameOf(upcoming.block.id, upcoming.startAtMillis)
                    // remindAt 已过（原任务被压住）时入队即发，
                    // 迟到几分钟的「9:00 · 高数」也比静默丢失强
                    enqueueClassWork(wm, name, ExistingWorkPolicy.REPLACE, remindAt - now, upcoming.toWorkData(zone))
                    desired += name
                }
            }
        } else {
            // 提醒关闭 / 无学期：两条路径全清
            exactAlarmScheduler.cancelAll()
        }

        // 只取消不再需要的（课被删 / 换学期 / 提前量改档 / 提醒关闭 desired 为空全取消）。
        // 只看 ENQUEUED：已执行（SUCCEEDED）和正在跑的（RUNNING）不碰。
        wm.getWorkInfosByTag(TAG_CLASS_REMINDER).get()
            .filter { it.state == WorkInfo.State.ENQUEUED }
            .forEach { info ->
                if (info.tags.none { it in desired }) {
                    wm.cancelWorkById(info.id)
                }
            }

        // 考试提醒使用独立提前量和通知渠道，但与课程提醒共用同一套重排触发点。
        examReminderScheduler.reschedule()
    }

    private fun enqueueClassWork(
        wm: WorkManager,
        name: String,
        policy: ExistingWorkPolicy,
        delayMillis: Long,
        data: Data,
    ) {
        wm.enqueueUniqueWork(
            name,
            policy,
            OneTimeWorkRequestBuilder<ClassStartWorker>()
                .setInitialDelay(Duration.ofMillis(delayMillis.coerceAtLeast(0)))
                .setInputData(data)
                .addTag(TAG_CLASS_REMINDER)
                // 名单标记：取消阶段据此识别这条 work 还需不需要
                .addTag(name)
                .build(),
        )
    }

    private fun UpcomingClass.toWorkData(zone: ZoneId): Data {
        val startMinuteOfDay = Instant.ofEpochMilli(startAtMillis)
            .atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }
        return workDataOf(
            ClassStartWorker.KEY_COURSE_NAME to course.name,
            ClassStartWorker.KEY_LOCATION to (block.location ?: ""),
            ClassStartWorker.KEY_PERIOD_LABEL to ScheduleText.periodRange(context, block),
            ClassStartWorker.KEY_START_TIME_LABEL to ScheduleFormat.minuteLabel(startMinuteOfDay),
            ClassStartWorker.KEY_BLOCK_ID to block.id,
            ClassStartWorker.KEY_START_AT to startAtMillis,
            ClassStartWorker.KEY_END_AT to endAtMillis,
        )
    }

    /** 迟发补发：判定过的课直接投「已开始」通知并落键；没赶上的静默跳过。 */
    private suspend fun sendLateIfNeeded(upcoming: UpcomingClass, sentKeys: Set<String>) {
        val now = System.currentTimeMillis()
        if (!ReminderPlanner.shouldSendLate(upcoming, now, sentKeys)) return
        val tag = ReminderPlanner.reminderTag(upcoming)
        val text = listOf(
            ScheduleText.periodRange(context, upcoming.block),
            upcoming.block.location ?: "",
        ).filter { it.isNotBlank() }
            .joinToString(context.getString(CoreR.string.common_separator))
        val title = context.getString(R.string.app_class_started, upcoming.course.name)
        if (ReminderNotifier.post(context, tag, title, text)) {
            userPrefs.markRemindersSent(listOf(tag))
        }
    }

    /** 精确提醒 payload：标题/正文与 ClassStartWorker 的格式完全一致。 */
    private fun UpcomingClass.toExactReminder(leadMinutes: Int, zone: ZoneId): ExactReminder {
        val startMinuteOfDay = Instant.ofEpochMilli(startAtMillis)
            .atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }
        val separator = context.getString(CoreR.string.common_separator)
        return ExactReminder(
            tag = ReminderPlanner.reminderTag(this),
            remindAtMillis = startAtMillis - leadMinutes * 60_000L,
            title = "${ScheduleFormat.minuteLabel(startMinuteOfDay)}$separator${course.name}",
            text = listOf(
                ScheduleText.periodRange(context, block),
                block.location ?: "",
            ).filter { it.isNotBlank() }.joinToString(separator),
        )
    }

    companion object {
        const val TAG_CLASS_REMINDER = "class_reminder"
        const val HORIZON_DAYS = 14
        private const val EXACT_FALLBACK_DELAY_MS = 5L * 60_000

        fun uniqueNameOf(blockId: String, startAtMillis: Long): String =
            "class_reminder_$blockId" + "_$startAtMillis"
    }
}
