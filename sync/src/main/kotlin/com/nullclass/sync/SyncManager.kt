package com.nullclass.sync

import com.nullclass.core.data.repository.TimetableRepository
import com.nullclass.importer.ScheduleDocument
import com.nullclass.importer.sanitized
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** 同步结果（设置页展示用）。 */
sealed interface SyncResult {
    data class Success(
        /** 合并后从远端采纳的记录数（新增+更新）。 */
        val adoptedFromRemote: Int,
        val rev: Long,
    ) : SyncResult

    data object NotConfigured : SyncResult

    data class Error(val failure: SyncFailure) : SyncResult
}

/** 导入合并结果（confirmMerge / UI 消息用）。 */
data class MergeImportResult(
    val merged: ScheduleDocument,
    val adopted: Int,
    /** 本次导入**新增**的课表（本地没有的 id）：导入同学的备份会多出一张课表，UI 要指明去哪了。 */
    val newTimetableNames: List<String> = emptyList(),
)

/**
 * 同步管理器：Pull → Merge → Apply → Push（手动/自动触发，互斥防重入）。
 * 本地库读写委托 [SnapshotCodec]（与导入导出共用同一套语义）。
 */
@Singleton
class SyncManager @Inject constructor(
    private val settings: SyncSettingsRepository,
    private val codec: SnapshotCodec,
    private val timetableRepository: TimetableRepository,
) {

    private val mutex = Mutex()

    suspend fun sync(): SyncResult = mutex.withLock {
        val config = settings.getConfig()
            ?: return SyncResult.NotConfigured
        config.validate()?.let { return SyncResult.Error(SyncFailure(it)) }

        val client = WebDavClient(config)
        return try {
            val now = System.currentTimeMillis()
            val deviceId = settings.deviceId()
            // 先下载再读本地库：下载可能要几十秒，期间的编辑不能被旧数据盖回去
            var remote = client.download()
            var adopted = 0
            var unconditional = false
            var conflicts = 0
            val rev: Long
            while (true) {
                // activeTimetableId：旧版本写的快照里学期没有课表归属，合并时落到当前课表
                val activeTimetableId = timetableRepository.getActiveId()
                val snapshot = remote?.snapshot
                val merged = codec.inTransaction {
                    val local = codec.dump(deviceId, now)
                    if (snapshot == null) {
                        // 远端为空：首次同步，直接上传本地
                        local.sanitized()
                    } else {
                        val result = SyncEngine.merge(local, snapshot, now, activeTimetableId).sanitized()
                        adopted += codec.countAdopted(local, result)
                        codec.apply(result)
                        result
                    }
                }

                val previousRev = remote?.manifest?.rev ?: settings.getLastRev()
                if (client.upload(merged, previousRev, ifMatch = remote?.etag.takeUnless { unconditional })) {
                    rev = previousRev + 1
                    break
                }
                if (++conflicts > MAX_CONFLICTS) {
                    throw SyncException(SyncFailure(SyncError.UPLOAD_SNAPSHOT_FAILED, "HTTP 412"))
                }
                val next = client.download()
                // 远端根本没变却仍 412：服务器的 If-Match 不可靠，退回无条件上传
                unconditional = next?.etag == remote?.etag || next?.snapshot == remote?.snapshot
                remote = next
            }
            settings.setLastSync(now, rev)
            SyncResult.Success(adoptedFromRemote = adopted, rev = rev)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 协程取消必须重抛，不能伪装成同步失败（B4）
            throw e
        } catch (e: Exception) {
            // 带原因码的异常原样传出；其余归入 UNEXPECTED，原始信息留在 detail 里
            if (e is SyncException) {
                SyncResult.Error(e.failure)
            } else {
                SyncResult.Error(
                    SyncFailure(SyncError.UNEXPECTED, e.message ?: e.javaClass.simpleName),
                )
            }
        }
    }

    /**
     * 导入合并（B9）：与同步同一把锁串行化。
     * 用户确认导入与后台 SyncWorker 各自做全库 dump→merge→apply 读改写，
     * 不加锁交错时 periodTimes 的 deleteAll+insert 会把对方刚写入的学期节次表
     * 整体清掉，且 isCurrent 归一化基于各自的过期 dump —— 谁后写谁生效。
     */
    suspend fun mergeImport(document: ScheduleDocument): MergeImportResult = mutex.withLock {
        val now = System.currentTimeMillis()
        val deviceId = settings.deviceId()
        val activeTimetableId = timetableRepository.getActiveId()
        codec.inTransaction {
            val local = codec.dump(deviceId, now)
            val plan = planImport(local, document, now, activeTimetableId)
            val adopted = codec.countAdopted(plan.alignedLocal, plan.merged)
            codec.apply(plan.merged)
            val localLiveIds = local.timetables.filter { it.deletedAt == null }.map { it.id }.toSet()
            MergeImportResult(
                merged = plan.merged,
                adopted = adopted,
                newTimetableNames = plan.merged.timetables
                    .filter { it.deletedAt == null && it.id !in localLiveIds }
                    .map { it.name },
            )
        }
    }

    /** 导入预览用：按真正的导入流程跑一遍（不写库），数本机会被删掉的记录。 */
    suspend fun countImportDeletions(document: ScheduleDocument): Int {
        val now = System.currentTimeMillis()
        val local = codec.dump(settings.deviceId(), now)
        val plan = planImport(local, document, now, timetableRepository.getActiveId())
        return countDeletedRecords(local, plan.merged)
    }

    suspend fun testConnection(): WebDavResult {
        val config = settings.getConfig()
            ?: return WebDavResult.Error(SyncFailure(SyncError.NOT_CONFIGURED))
        config.validate()?.let { return WebDavResult.Error(SyncFailure(it)) }
        return WebDavClient(config).testConnection()
    }

    private companion object {
        /** 上传撞上并发修改时最多重新合并几次。 */
        const val MAX_CONFLICTS = 3
    }
}

internal class ImportPlan(val alignedLocal: ScheduleDocument, val merged: ScheduleDocument)

/** 导入合并的纯计算部分，预览与实际导入共用。 */
internal fun planImport(
    local: ScheduleDocument,
    document: ScheduleDocument,
    now: Long,
    activeTimetableId: String?,
): ImportPlan {
    val incoming = ImportAligner.separateForeignTimetable(local, document.sanitized())
    // 适配器/WakeUp 每次导入都生成全新 UUID，纯按 ID 合并会让「一键刷新」复制一份课表；
    // 先按名字对齐到本地记录（详见 ImportAligner——名字匹配限定在当前课表内），再走常规 LWW。
    val aligned = ImportAligner.align(local, incoming, now, activeTimetableId)
    // 写库前的最后一道范围校验
    val merged = SyncEngine.merge(aligned.local, aligned.incoming, now, activeTimetableId).sanitized()
    return ImportPlan(aligned.local, merged)
}

/** [before] 里活着、[after] 里成了墓碑的记录数。 */
internal fun countDeletedRecords(before: ScheduleDocument, after: ScheduleDocument): Int {
    fun <T> count(old: List<T>, new: List<T>, id: (T) -> String, deletedAt: (T) -> Long?): Int {
        val dead = new.filter { deletedAt(it) != null }.map(id).toSet()
        return old.count { deletedAt(it) == null && id(it) in dead }
    }
    return count(before.timetables, after.timetables, { it.id }, { it.deletedAt }) +
        count(before.terms, after.terms, { it.id }, { it.deletedAt }) +
        count(before.courses, after.courses, { it.id }, { it.deletedAt }) +
        count(before.blocks, after.blocks, { it.id }, { it.deletedAt }) +
        count(before.exams, after.exams, { it.id }, { it.deletedAt })
}
