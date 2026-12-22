package com.nullclass.feature.settings.transfer

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DisplayNameTest {

    class FakeDocuments : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
            if (uri.lastPathSegment == "denied") throw SecurityException("no grant")
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf("大三上.json")) }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, v: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private val context: Context = RuntimeEnvironment.getApplication()

    @Test
    fun `文档编号形式的 URI 取提供方给的文件名`() {
        Robolectric.setupContentProvider(FakeDocuments::class.java, "fake.documents")
        assertEquals("大三上.json", context.displayNameOf(Uri.parse("content://fake.documents/document/msf%3A1000")))
    }

    @Test
    fun `拾光自动文件名不当学期名，重复下载的副本也认得出`() {
        assertEquals(null, termNameFromShiguangFile("shiguangschedule_20260920_101530.json"))
        assertEquals(null, termNameFromShiguangFile("shiguangschedule_20260920_101530 (1).json"))
        assertEquals("大三上", termNameFromShiguangFile("大三上.json"))
    }

    @Test
    fun `查不到时退回路径末段，不抛异常`() {
        Robolectric.setupContentProvider(FakeDocuments::class.java, "fake.documents")
        assertEquals("denied", context.displayNameOf(Uri.parse("content://fake.documents/document/denied")))
        assertEquals("a.json", context.displayNameOf(Uri.parse("file:///sdcard/Download/a.json")))
    }
}
