package com.nullclass.core.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * v2 审计三列约定（全业务表一致）：
 *  - updatedAt：同步 LWW 冲突判定
 *  - deletedAt：软删除墓碑，同步时传播删除；业务查询一律过滤 IS NULL
 */
@Entity(
    tableName = "terms",
    indices = [Index("deletedAt"), Index("timetableId")],
)
data class TermEntity(
    @PrimaryKey val id: String,
    /** 所属课表。v2 老数据迁移后归到固定 UUID 的「我的课表」；不因同步出现空值（见 SyncEngine）。 */
    val timetableId: String,
    val name: String,
    val firstDayEpochDay: Long,
    val totalWeeks: Int,
    val isCurrent: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    /** 何时被设为当前学期，跨设备决定「当前学期是哪个」；0 = 从未设过。 */
    val currentSince: Long = 0L,
)
