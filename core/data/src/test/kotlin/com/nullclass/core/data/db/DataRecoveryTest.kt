package com.nullclass.core.data.db

import androidx.room.Room
import com.nullclass.core.data.db.entity.CourseEntity
import com.nullclass.core.data.db.entity.ExamEntity
import com.nullclass.core.data.db.entity.PeriodTimeEntity
import com.nullclass.core.data.db.entity.ScheduleBlockEntity
import com.nullclass.core.data.db.entity.TermEntity
import com.nullclass.core.data.holiday.HttpHolidaySource
import com.nullclass.core.data.holiday.HolidayYear
import com.nullclass.core.data.repository.CourseRepositoryImpl
import com.nullclass.core.data.repository.ExamRepositoryImpl
import com.nullclass.core.data.repository.toModel
import com.nullclass.core.data.repository.toModelOrNull
import com.nullclass.core.model.DataError
import com.nullclass.core.model.DataException
import com.nullclass.core.model.Exam
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.json.JSONObject
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataRecoveryTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun memoryDb() = Room.inMemoryDatabaseBuilder(context, NullClassDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    private suspend fun NullClassDatabase.insertCourse() {
        termDao().upsert(TermEntity("t", "tt", "t", 1, 20, createdAt = 1, updatedAt = 1))
        courseDao().upsertCourse(CourseEntity("c", "t", "高数", null, null, 0, 1, 1))
    }

    /** 按入库的 8.json 造一个旧库，再让 Room 迁移并做 schema 校验。 */
    @Test
    fun `8 到 9 迁移通过 schema 校验，当前学期拿 updatedAt 当时间戳`() = runBlocking {
        val name = "migration-8-9.db"
        val schema = JSONObject(File("schemas/${NullClassDatabase::class.java.name}/8.json").readText())
            .getJSONObject("database")
        context.openOrCreateDatabase(name, 0, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL(
                "INSERT INTO terms (id, timetableId, name, firstDayEpochDay, totalWeeks, isCurrent, " +
                    "createdAt, updatedAt) VALUES ('a','tt','a',1,20,1,1,77), ('b','tt','b',1,20,0,1,99)",
            )
            db.version = 8
        }

        val room = Room.databaseBuilder(context, NullClassDatabase::class.java, name)
            .addMigrations(MIGRATION_8_9)
            .allowMainThreadQueries()
            .build()
        val stamps = room.termDao().getAllTerms().associate { it.id to it.currentSince }
        room.close()

        assertEquals(mapOf("a" to 77L, "b" to 0L), stamps)
    }

    @Test
    fun `库里的越界行读取时夹住或跳过`() = runBlocking {
        val db = memoryDb()
        val term = TermEntity("t", "tt", "t", Long.MAX_VALUE, 40, createdAt = 1, updatedAt = 1)
        assertEquals(30, term.toModel().totalWeeks)
        assertNull(PeriodTimeEntity("t", 0, 480, 525, 0, 1).toModelOrNull())

        db.insertCourse()
        fun block(id: String, day: Int) =
            ScheduleBlockEntity(id, "c", "t", 0, 45, "ALL", day, 1, 2, null, 1, 1)
        db.courseDao().upsertBlocks(listOf(block("ok", 1), block("bad", 0)))
        val repository = CourseRepositoryImpl(db, db.courseDao(), db.examDao())

        val blocks = repository.observeSchedule("t").first().single().blocks
        assertEquals(listOf("ok"), blocks.map { it.id })
        assertEquals(1..30, blocks.single().startWeek..blocks.single().endWeek)
        assertEquals(blocks, repository.getSchedule("t").single().blocks)
        db.close()
    }

    @Test
    fun `已删除的考试不能靠保存复活`() = runBlocking {
        val db = memoryDb()
        db.insertCourse()
        db.examDao().upsert(ExamEntity("e", "c", "期末", 1, null, null, null, null, null, 1, 2, deletedAt = 2))
        val repository = ExamRepositoryImpl(db, db.examDao(), db.courseDao())

        val error = assertFailsWith<DataException> { repository.upsert(Exam(id = "e", courseId = "c")) }

        assertEquals(DataError.EXAM_DELETED, error.error)
        assertEquals(2L, db.examDao().getById("e")?.deletedAt)
        db.close()
    }

    @Test
    fun `节假日响应体读到一半断开时返回 null`() = runBlocking {
        val broken = object : ResponseBody() {
            override fun contentType(): MediaType? = null
            override fun contentLength() = -1L
            override fun source() = object : Source {
                override fun read(sink: Buffer, byteCount: Long): Long = throw IOException("reset")
                override fun timeout() = Timeout.NONE
                override fun close() = Unit
            }.buffer()
        }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(broken).build()
        }.build()
        val source = object : HttpHolidaySource(client) {
            override val name = "test"
            override fun urlOf(year: Int) = "http://localhost/$year"
            override fun parse(body: String, year: Int) = HolidayYear(emptyList(), emptyList())
        }

        assertNull(source.fetchYear(2026))
    }
}
