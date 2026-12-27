package com.hubme.player.player

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Запасное подключение (1.15): сервер принял соединение и молчит — ответ берём со второго. */
class HedgeTest {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val held = CopyOnWriteArrayList<Socket>()
    private val hits = AtomicInteger()
    private var answer: (Int) -> String? = { "200 OK" }
    private val http = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
    private val url get() = "http://127.0.0.1:${server.localPort}/x"

    init {
        Thread {
            while (true) {
                val s = try { server.accept() } catch (_: IOException) { return@Thread }
                held += s
                Thread {
                    try {
                        val r = s.getInputStream().bufferedReader()
                        while (true) {
                            val head = r.readLine() ?: return@Thread
                            while (r.readLine()?.isNotEmpty() == true) Unit
                            if (head.isEmpty()) continue
                            val n = hits.incrementAndGet()
                            val a = answer(n) ?: continue
                            s.getOutputStream().apply { write("HTTP/1.1 $a\r\nContent-Length: 2\r\n\r\n$n\n".toByteArray()); flush() }
                        }
                    } catch (_: IOException) { }
                }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
    }

    @After fun stop() { server.close(); held.forEach { try { it.close() } catch (_: IOException) { } } }

    private fun get(f: Hedged) = f.newCall(Request.Builder().url(url).build()).execute().use { it.code to it.body!!.string().trim() }

    @Test fun `первое соединение молчит — отвечает второе`() {
        answer = { n -> if (n == 1) null else "200 OK" }
        var won = 0
        val t = System.nanoTime()
        assertEquals(200 to "2", get(Hedged(http, 200) { won++ }))
        val ms = (System.nanoTime() - t) / 1_000_000
        assertTrue("ждали $ms мс", ms in 150..2_500)
        assertEquals(1, won)
    }

    @Test fun `сервер отвечает сразу — второго запроса нет`() {
        assertEquals(200 to "1", get(Hedged(http, 200)))
        Thread.sleep(400)
        assertEquals(1, hits.get())
    }

    @Test fun `отказ сервера отдаётся сразу, без второго запроса`() {
        answer = { "403 Forbidden" }
        assertEquals(403, get(Hedged(http, 200)).first)
        Thread.sleep(400)
        assertEquals(1, hits.get())
    }

    // второй сервер — тот же приёмник под другим именем: важно, кого спросили
    private val hosts = CopyOnWriteArrayList<String>()
    private val both = http.newBuilder().addInterceptor { c -> hosts += c.request().url.host; c.proceed(c.request()) }.build()
    private fun two(ms: Long = 200, win: () -> Unit = {}) = Hedged(both, 5_000, ms, { u -> u.newBuilder().host(if (u.host == "localhost") "127.0.0.1" else "localhost").build() }) { win() }

    @Test fun `сервер молчит — отвечает второй сервер, и следующий запрос идёт сразу к нему`() {
        answer = { n -> if (n == 1) null else "200 OK" }
        var won = 0
        val f = two { won++ }
        assertEquals(200 to "2", get(f))
        assertEquals(listOf("127.0.0.1", "localhost"), hosts.toList())
        assertEquals(200 to "3", get(f))
        assertEquals("localhost", hosts.last())
        assertEquals(3, hits.get())
        assertEquals(1, won)
    }

    @Test fun `отказ сервера — сразу ко второму`() {
        answer = { n -> if (n == 1) "403 Forbidden" else "206 Partial" }
        val t = System.nanoTime()
        assertEquals(206 to "2", get(two(3_000)))
        assertTrue((System.nanoTime() - t) / 1_000_000 < 1_500)
        // отказ — не молчание: первым остаётся прежний
        assertEquals(206, get(two(3_000)).first)
    }

    @Test fun `отказали оба — отдаём отказ, без третьего запроса`() {
        answer = { n -> if (n == 1) "403 Forbidden" else "503 Busy" }
        assertEquals(403 to "1", get(two()))
        Thread.sleep(400)
        assertEquals(2, hits.get())
    }

    @Test fun `первый отказал, второй молчит — отказ, а не вечное ожидание`() {
        answer = { n -> if (n == 1) "403 Forbidden" else null }
        val f = Hedged(both.newBuilder().readTimeout(500, TimeUnit.MILLISECONDS).retryOnConnectionFailure(false).build(), 5_000, 200, { it.newBuilder().host("localhost").build() })
        assertEquals(403, get(f).first)
    }

    @Test fun `второй сервер берётся из ссылки YouTube`() {
        val q = "https://rr3---sn-aaa.googlevideo.com/videoplayback?expire=1&mn=sn-aaa%2Csn-bbb&fvip=5&sig=x%3D%3D"
        assertEquals("https://rr5---sn-bbb.googlevideo.com/videoplayback?expire=1&mn=sn-aaa%2Csn-bbb&fvip=5&sig=x%3D%3D", Hedged.secondServer(q.toHttpUrl()).toString())
        val p = "https://rr6---sn-aaa.googlevideo.com/videoplayback/id/7/mn/sn-aaa%2Csn-bbb/fvip/2/sig/z%3D/file/seg.ts"
        assertEquals("https://rr2---sn-bbb.googlevideo.com/videoplayback/id/7/mn/sn-aaa%2Csn-bbb/fvip/2/sig/z%3D/file/seg.ts", Hedged.secondServer(p.toHttpUrl()).toString())
        assertNull(Hedged.secondServer("https://rr8---sn-aaa.googlevideo.com/videoplayback/mn/sn-aaa/x/1".toHttpUrl()))
        assertNull(Hedged.secondServer("https://manifest.googlevideo.com/api/manifest/mn/sn-aaa,sn-bbb/fvip/1/x".toHttpUrl()))
        assertNull(Hedged.secondServer("https://i.ytimg.com/vi/x/hq.jpg".toHttpUrl()))
    }

    @Test fun `отмена снимает и ожидание, и запасной запрос`() {
        answer = { null }
        val c = Hedged(http, 300).newCall(Request.Builder().url(url).build())
        Thread { Thread.sleep(100); c.cancel() }.start()
        val t = System.nanoTime()
        try { c.execute().close(); throw AssertionError("ответа быть не должно") } catch (_: IOException) { }
        assertTrue((System.nanoTime() - t) / 1_000_000 < 2_000)
        Thread.sleep(400)
        assertEquals(1, hits.get())
    }

    @Test fun `молчат оба — ошибка, а не вечное ожидание`() {
        answer = { null }
        val f = Hedged(http.newBuilder().readTimeout(600, TimeUnit.MILLISECONDS).retryOnConnectionFailure(false).build(), 200)
        try { get(f); throw AssertionError("ответа быть не должно") } catch (_: IOException) { }
        assertEquals(2, hits.get())
    }
}
