package com.nullclass.sync

import com.nullclass.core.model.DefaultTimetable
import com.nullclass.importer.BlockDto
import com.nullclass.importer.ImportProvenance
import com.nullclass.importer.ScheduleDocument
import com.nullclass.importer.currentStamp
import java.util.UUID

/**
 * 导入对齐：把「同名学期」认成同一个学期，避免每次重新导入都复制一份课表。
 *
 * **只对「每次导入都重铸 UUID」的来源**（[ImportProvenance.isFreshIdImport]：教务适配器、
 * WakeUp / 拾光迁移、扫码分享包）生效。这类来源的记录 ID 每次都变，纯按 ID 做 LWW 会让「一键刷新」
 * 变成再追加一份；这里在合并**之前**把新数据对齐到本地已有记录上：
 *
 * - 学期按 `name` 对齐，**只在 ID 不同**（说明是新生成的一份）时复用本地 ID，内容取这次导入
 *   的（纠正过的开学日 / 总周数才写得进去）。名字匹配**限定在 [targetTimetableId] 这张课表内**
 *   ——教务/WakeUp/扫码导入落在当前课表，别的课表里同名学期（不同人的）不该被认成同一个；
 * - **当前学期标记换成新导入的那个学期**（载荷里开学日最新的一个）：教务导入的语义是「开始
 *   用这份新学期的课表」，所以不论它是不是本地已有的同名学期（「一键刷新」同一学期、纠正
 *   开学日），还是新认领的学期，标记都落到这次导入的学期上；**只对教务适配器**（`jw-*`）
 *   —— WakeUp 迁移与扫码分享包在 [TransferViewModel] 里按学期名单独激活，走不到这里；
 * - 课程按 `(name, teacher)` 对齐，复用本地 ID，并保留用户改过的 `note` / `colorIndex`；
 * - 课块按内容（星期、节次、周次、类型、地点）对齐，内容没变就复用 ID；
 * - 对齐到的学期里，本地多出来的课程/课块**作废**（打墓碑）——学校改了时间或教室时，
 *   旧课块不会变成幽灵课；节次表的 `termId` 一并重映射（它随学期整体取新）。
 *
 * 其余来源（`.nullclass` 备份，deviceId = 导出设备；以及 v1/v2 旧扫码）沿用记录原有 ID，
 * 原样返回走纯 LWW —— 导入一份旧备份不会把本地较新的记录作废，WebDAV 同步也不经过这里。
 */
object ImportAligner {

    data class Aligned(
        val local: ScheduleDocument,
        val incoming: ScheduleDocument,
    )

    fun align(
        local: ScheduleDocument,
        incoming: ScheduleDocument,
        now: Long,
        /** 教务/WakeUp 导入的目标课表（= 本地当前课表）；null = 本地还没有课表，无从对齐。 */
        targetTimetableId: String? = null,
    ): Aligned {
        // 只有重铸 ID 的导入才需要（也应该）做替换式对齐；备份与 v1/v2 旧扫码保持纯 LWW
        if (!ImportProvenance.isFreshIdImport(incoming.deviceId)) return Aligned(local, incoming)

        // 教务导入 = 「开始用这份课表」，它带的那个学期（开学日最新者）合并后必须成为当前学期。
        // WakeUp 迁移 / 扫码分享同样重铸 ID，但它们是单学期书包、由 UI 层按学期名单独激活，这里不插手。
        // 先按**改名前**的 id 记下它——同名对齐会把 id 换成本地那份（见下面的 activationId）。
        val activateTermId = if (incoming.deviceId.startsWith(ImportProvenance.JW_PREFIX)) {
            incoming.terms.filter { it.deletedAt == null }.maxByOrNull { it.firstDayEpochDay }?.id
        } else {
            null
        }

        // 这类导入全部落目标课表（对齐到的沿用本地归属，新学期也指过去）
        val scoped = if (targetTimetableId != null) {
            incoming.copy(terms = incoming.terms.map { it.copy(timetableId = targetTimetableId) })
        } else {
            incoming
        }

        val localByName = local.terms
            .filter { it.deletedAt == null && targetTimetableId != null && it.timetableId == targetTimetableId }
            .associateBy { it.name }
        if (localByName.isEmpty()) {
            return activate(local, scoped, activateTermId, now)
        }

        // 1) 学期：同名且 ID 不同 → 复用本地 ID
        val termIdMap = HashMap<String, String>()
        val alignedTerms = scoped.terms.map { term ->
            val match = localByName[term.name]?.takeIf { term.deletedAt == null && it.id != term.id }
            if (match == null) {
                term
            } else {
                termIdMap[term.id] = match.id
                term.copy(
                    id = match.id,
                    createdAt = match.createdAt,
                    isCurrent = match.isCurrent,
                    currentSince = match.currentStamp,
                )
            }
        }
        if (termIdMap.isEmpty()) {
            return activate(local, scoped, activateTermId, now)
        }
        // 这次导入的学期被同名对齐换成了本地那份：激活要认对齐后的 id
        val activationId = termIdMap[activateTermId] ?: activateTermId

        // 2) 课程：只在被对齐的学期里按 (name, teacher) 复用本地 ID
        val localCourses = local.courses.filter { it.deletedAt == null }
        val courseIdMap = HashMap<String, String>()
        val alignedCourses = scoped.courses.map { course ->
            val termId = termIdMap[course.termId] ?: course.termId
            val match = if (course.deletedAt == null && termIdMap.containsKey(course.termId)) {
                localCourses.firstOrNull {
                    it.termId == termId && it.name == course.name && it.teacher == course.teacher
                }
            } else {
                null
            }
            if (match == null) {
                course.copy(termId = termId)
            } else {
                courseIdMap[course.id] = match.id
                course.copy(
                    id = match.id,
                    termId = termId,
                    createdAt = match.createdAt,
                    note = match.note,
                    colorIndex = match.colorIndex,
                )
            }
        }

        // 3) 课块：内容一致就复用本地 ID
        val localBlocks = local.blocks.filter { it.deletedAt == null }
        val localBlocksByCourse = localBlocks.groupBy { it.courseId }
        val alignedBlocks = scoped.blocks.map { block ->
            val courseId = courseIdMap[block.courseId] ?: block.courseId
            val termId = termIdMap[block.termId] ?: block.termId
            val match = if (block.deletedAt == null && courseIdMap.containsKey(block.courseId)) {
                localBlocksByCourse[courseId].orEmpty().firstOrNull { sameContent(it, block) }
            } else {
                null
            }
            if (match == null) {
                block.copy(courseId = courseId, termId = termId)
            } else {
                block.copy(id = match.id, courseId = courseId, termId = termId, createdAt = match.createdAt)
            }
        }

        // 考试跟随课程 ID：教务/WakeUp 每次会重铸课程 UUID，考试不能因此脱离原课程。
        val alignedExams = scoped.exams.map { exam ->
            exam.copy(courseId = courseIdMap[exam.courseId] ?: exam.courseId)
        }

        // 节次表随学期走：termId 必须跟着重映射，否则 mergePeriodTimes 在新 ID 下取不到
        // 对应节次、又被「学期 updatedAt 较新」判给 remote，结果是整表被清空
        val alignedPeriodTimes = scoped.periodTimes.map { period ->
            val termId = termIdMap[period.termId]
            if (termId == null) period else period.copy(termId = termId)
        }

        // 4) 作废：对齐到的学期里，本地有而新数据没覆盖到的课程与课块
        val alignedTermIds = termIdMap.values.toSet()
        val keptCourseIds = alignedCourses.map { it.id }.toSet()
        val keptBlockIds = alignedBlocks.map { it.id }.toSet()
        val droppedCourseIds = localCourses
            .filter { it.termId in alignedTermIds && it.id !in keptCourseIds }
            .map { it.id }
            .toSet()
        val droppedBlockIds = localBlocks
            .filter { it.termId in alignedTermIds && it.id !in keptBlockIds }
            .map { it.id }
            .toSet()

        val alignedLocal = if (droppedCourseIds.isEmpty() && droppedBlockIds.isEmpty()) {
            local
        } else {
            local.copy(
                courses = local.courses.map {
                    if (it.id in droppedCourseIds) it.copy(deletedAt = now, updatedAt = now) else it
                },
                blocks = local.blocks.map {
                    if (it.id in droppedBlockIds) it.copy(deletedAt = now, updatedAt = now) else it
                },
                // 课程被教务刷新作废时，挂在这门课上的考试也不能在同步后变成孤儿。
                exams = local.exams.map {
                    if (it.courseId in droppedCourseIds && it.deletedAt == null) {
                        it.copy(deletedAt = now, updatedAt = now)
                    } else {
                        it
                    }
                },
            )
        }

        return activate(
            local = alignedLocal,
            incoming = scoped.copy(
                terms = alignedTerms,
                courses = alignedCourses,
                blocks = alignedBlocks,
                exams = alignedExams,
                periodTimes = alignedPeriodTimes,
            ),
            activationId = activationId,
            now = now,
        )
    }

    /**
     * 把这次导入的学期标成当前学期（[activationId]；null = 不动标记）。只改 incoming 一侧：
     *  - `currentSince` 取 [now] 与本地最大值之后的较大者：归一化按它挑当前学期，别的设备时钟偏快也让位得了；
     *  - `updatedAt` = [now]：**内容也取自这次导入**（「一键刷新」纠正的开学日 / 总周数才写得进去）。
     *
     * 本地那份一个字节都不许动：`SyncEngine.mergeByKey` 相等取本地，一旦 bump 了本地时间戳，
     * 导入的内容就永远进不来。
     */
    private fun activate(
        local: ScheduleDocument,
        incoming: ScheduleDocument,
        activationId: String?,
        now: Long,
    ): Aligned {
        val since = maxOf(now, (local.terms.maxOfOrNull { it.currentStamp } ?: 0L) + 1)
        return Aligned(
            local = local,
            incoming = incoming.copy(
                terms = incoming.terms.map {
                    if (it.id == activationId) it.copy(isCurrent = true, updatedAt = now, currentSince = since) else it
                },
            ),
        )
    }

    /**
     * v2 升级上来的用户课表 id 都是 [DefaultTimetable.ID]，导入别人的备份会把两人的课表按 id 合成一张。
     * 该课表下学期 id 毫无重合 = 别人的数据：换成由对方 deviceId 推出的固定 id
     * （同一份文件重复导入收敛到同一张课表）。有重合是同一用户的多台设备，照常合并。
     * 只用于文件导入，WebDAV 同步不经过这里。
     */
    fun separateForeignTimetable(local: ScheduleDocument, incoming: ScheduleDocument): ScheduleDocument {
        val shared = DefaultTimetable.ID
        if (ImportProvenance.isFreshIdImport(incoming.deviceId) || incoming.deviceId == local.deviceId) return incoming
        if (local.timetables.none { it.id == shared } || incoming.timetables.none { it.id == shared }) return incoming
        val theirs = incoming.terms.filter { it.timetableId == shared }.map { it.id }.toSet()
        val mine = local.terms.filter { it.timetableId == shared }.map { it.id }.toSet()
        if (theirs.isEmpty() || theirs.any { it in mine }) return incoming
        val separate = UUID.nameUUIDFromBytes("timetable:${incoming.deviceId}".toByteArray()).toString()
        return incoming.copy(
            timetables = incoming.timetables.map { if (it.id == shared) it.copy(id = separate) else it },
            terms = incoming.terms.map { if (it.timetableId == shared) it.copy(timetableId = separate) else it },
        )
    }

    private fun sameContent(a: BlockDto, b: BlockDto): Boolean =
        a.dayOfWeek == b.dayOfWeek &&
            a.startPeriod == b.startPeriod &&
            a.endPeriod == b.endPeriod &&
            a.startWeek == b.startWeek &&
            a.endWeek == b.endWeek &&
            a.weekType == b.weekType &&
            a.location == b.location
}
