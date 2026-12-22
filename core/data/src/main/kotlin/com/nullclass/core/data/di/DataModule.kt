package com.nullclass.core.data.di

import android.content.Context
import androidx.room.Room
import com.nullclass.core.data.db.NullClassDatabase
import com.nullclass.core.data.db.MIGRATION_2_3
import com.nullclass.core.data.db.MIGRATION_3_4
import com.nullclass.core.data.db.MIGRATION_4_5
import com.nullclass.core.data.db.MIGRATION_5_6
import com.nullclass.core.data.db.MIGRATION_6_7
import com.nullclass.core.data.db.MIGRATION_7_8
import com.nullclass.core.data.db.MIGRATION_8_9
import com.nullclass.core.data.db.dao.CalendarEventDao
import com.nullclass.core.data.db.dao.CourseDao
import com.nullclass.core.data.db.dao.DayOverrideDao
import com.nullclass.core.data.db.dao.ExamDao
import com.nullclass.core.data.db.dao.PeriodTimeDao
import com.nullclass.core.data.db.dao.SkipDateDao
import com.nullclass.core.data.db.dao.SyncStateDao
import com.nullclass.core.data.db.dao.TermDao
import com.nullclass.core.data.db.dao.TimetableDao
import com.nullclass.core.data.repository.CourseRepository
import com.nullclass.core.data.repository.CourseRepositoryImpl
import com.nullclass.core.data.repository.ExamRepository
import com.nullclass.core.data.repository.ExamRepositoryImpl
import com.nullclass.core.data.repository.TermRepository
import com.nullclass.core.data.repository.TermRepositoryImpl
import com.nullclass.core.data.repository.TimetableRepository
import com.nullclass.core.data.repository.TimetableRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import androidx.room.RoomDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object DataModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): NullClassDatabase =
        Room.databaseBuilder(context, NullClassDatabase::class.java, NullClassDatabase.NAME)
            // 本应用写入频率低（编辑课表），不需要 WAL 的并发读写；rollback journal 在部分
            // 模拟器（LDPlayer）上更稳：WAL 的跨连接失效通知与未 checkpoint 数据在这些环境不可靠
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            // v2 已发布上线：漏写迁移必须当场崩，绝不能静默清空用户的课表
            // （v1→v2 的破坏性迁移只服务过没有存量的开发期，随 v3 一并移除）
            .addMigrations(MIGRATION_2_3)
            .addMigrations(MIGRATION_3_4)
            .addMigrations(MIGRATION_4_5)
            .addMigrations(MIGRATION_5_6)
            .addMigrations(MIGRATION_6_7)
            .addMigrations(MIGRATION_7_8)
            .addMigrations(MIGRATION_8_9)
            .build()

    @Provides
    fun provideTimetableDao(db: NullClassDatabase): TimetableDao = db.timetableDao()

    @Provides
    fun provideTermDao(db: NullClassDatabase): TermDao = db.termDao()

    @Provides
    fun provideCourseDao(db: NullClassDatabase): CourseDao = db.courseDao()

    @Provides
    fun provideExamDao(db: NullClassDatabase): ExamDao = db.examDao()

    @Provides
    fun providePeriodTimeDao(db: NullClassDatabase): PeriodTimeDao = db.periodTimeDao()

    @Provides
    fun provideSyncStateDao(db: NullClassDatabase): SyncStateDao = db.syncStateDao()

    @Provides
    fun provideSkipDateDao(db: NullClassDatabase): SkipDateDao = db.skipDateDao()

    @Provides
    fun provideDayOverrideDao(db: NullClassDatabase): DayOverrideDao = db.dayOverrideDao()

    @Provides
    fun provideCalendarEventDao(db: NullClassDatabase): CalendarEventDao = db.calendarEventDao()
}

@Module
@InstallIn(SingletonComponent::class)
internal interface RepositoryModule {

    @Binds
    fun bindCourseRepository(impl: CourseRepositoryImpl): CourseRepository

    @Binds
    fun bindExamRepository(impl: ExamRepositoryImpl): ExamRepository

    @Binds
    fun bindTermRepository(impl: TermRepositoryImpl): TermRepository

    @Binds
    fun bindTimetableRepository(impl: TimetableRepositoryImpl): TimetableRepository
}
