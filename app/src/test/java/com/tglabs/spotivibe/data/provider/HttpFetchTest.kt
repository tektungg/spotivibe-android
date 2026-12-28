package com.tglabs.spotivibe.data.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Pembatalan dan kegagalan di tengah body, yang tidak terlihat dari luar provider. */
class HttpFetchTest {

    private val url = "https://contoh.test/".toHttpUrl()

    private fun client(body: (Call) -> Source) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("")
            .body(body(chain.call()).buffer().asResponseBody())
            .build()
    }.build()

    private class FakeBody(private val onRead: () -> Long) : Source {
        override fun read(sink: Buffer, byteCount: Long): Long = onRead()
        override fun timeout(): Timeout = Timeout.NONE
        override fun close() = Unit
    }

    /**
     * REGRESI: `/search` yang kalah dibatalkan, tapi pemanggilnya menunggu
     * coroutine itu benar-benar selesai. Kalau body dibaca di luar jangkauan
     * pembatalan, lirik yang sudah siap tertahan sampai timeout baca.
     */
    @Test
    fun `pembatalan di tengah body yang lambat memutus request`() {
        val reading = CountDownLatch(1)
        val sawCancel = CountDownLatch(1)
        val http = client { call ->
            FakeBody {
                reading.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (!call.isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
                if (call.isCanceled()) sawCancel.countDown()
                throw IOException("body berhenti")
            }
        }
        runBlocking {
            val job = launch(Dispatchers.IO) { http.fetch(url) }
            assertTrue("body harus mulai dibaca", reading.await(5, TimeUnit.SECONDS))
            job.cancelAndJoin()
        }
        assertTrue("request harus dibatalkan", sawCancel.await(1, TimeUnit.SECONDS))
    }

    @Test
    fun `body yang putus di tengah dilempar ke pemanggil`() {
        val http = client { FakeBody { throw IOException("putus") } }
        val error = assertThrows(IOException::class.java) { runBlocking { http.fetch(url) } }
        assertEquals("putus", error.message)
    }
}
