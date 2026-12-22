package com.nullclass.feature.settings.jw

import com.nullclass.importer.jw.ocr.OcrBox
import com.nullclass.importer.jw.ocr.OcrPage
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JwImageOcrTest {

    private lateinit var source: MockWebServer
    private lateinit var target: MockWebServer

    @Test
    fun `超限图片按 2 的幂缩小到规范上限内`() {
        assertEquals(1, JwImageOcr.sampleSize(4096, 4096))
        assertEquals(2, JwImageOcr.sampleSize(4097, 100))
        assertEquals(2, JwImageOcr.sampleSize(6000, 6000))
        assertEquals(8, JwImageOcr.sampleSize(20000, 20000))
    }

    @Test
    fun `缩小后识别的坐标换算回原图`() {
        val page = JwImageOcr.toOriginal(OcrPage(3000, 2000, listOf(OcrBox("周一", 10, 20, 30, 40))), 6000, 4000)
        assertEquals(OcrPage(6000, 4000, listOf(OcrBox("周一", 20, 40, 60, 80))), page)
    }

    @BeforeTest
    fun setUp() {
        source = MockWebServer()
        target = MockWebServer()
        source.start()
        target.start()
    }

    @AfterTest
    fun tearDown() {
        source.shutdown()
        target.shutdown()
    }

    @Test
    fun `重定向到未声明主机时不发起后续请求`() {
        val initialUrl = "http://localhost:${source.port}/image"
        val targetUrl = "http://127.0.0.1:${target.port}/image"
        source.enqueue(MockResponse().setResponseCode(302).addHeader("Location", targetUrl))
        val cookieRequests = mutableListOf<String>()

        val bytes = JwImageOcr.download(initialUrl, listOf("localhost")) { url ->
            cookieRequests += url
            "session=secret"
        }

        assertNull(bytes)
        assertEquals(1, source.requestCount)
        assertEquals(0, target.requestCount)
        assertEquals(listOf(initialUrl), cookieRequests)
    }

    @Test
    fun `允许的跨主机重定向重新校验并改用目标主机 Cookie`() {
        val initialUrl = "http://localhost:${source.port}/image"
        val targetUrl = "http://127.0.0.1:${target.port}/image"
        source.enqueue(MockResponse().setResponseCode(302).addHeader("Location", targetUrl))
        target.enqueue(MockResponse().setBody("image-bytes"))

        val bytes = JwImageOcr.download(initialUrl, listOf("localhost", "127.0.0.1")) { url ->
            if (url.startsWith("http://localhost:")) "session=source" else "session=target"
        }

        assertContentEquals("image-bytes".encodeToByteArray(), bytes)
        assertEquals("session=source", source.takeRequest().getHeader("Cookie"))
        assertEquals("session=target", target.takeRequest().getHeader("Cookie"))
    }
}
