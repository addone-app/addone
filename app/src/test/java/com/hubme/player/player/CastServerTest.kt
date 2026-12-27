package com.hubme.player.player

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** Раздача с телефона (1.17). Вместо YouTube — вторая такая же раздача: заголовки, куски, отказ чужим. */
class CastServerTest {
    private val http = OkHttpClient()
    private val lo = InetAddress.getByName("127.0.0.1")
    private val data = ByteArray(300_000) { (it * 7).toByte() }
    // «YouTube»: сам умеет отдавать только целиком, поэтому куски проверяем по проброшенному заголовку
    private val seen = java.util.concurrent.CopyOnWriteArrayList<Request>()
    private val up = OkHttpClient.Builder().addInterceptor { c ->
        val r = c.request(); seen += r
        val b = okhttp3.ResponseBody.Companion
        val range = r.header("Range")?.removePrefix("bytes=")?.split('-')?.map { it.toInt() }
        val p = r.url.encodedPath
        val res = okhttp3.Response.Builder().request(r).protocol(okhttp3.Protocol.HTTP_1_1)
        when {
            p == "/dead" -> res.code(403).message("Forbidden").body(b.run { ByteArray(0).toResponseBody(null) })
            p == "/list" -> res.code(200).message("OK").body(b.run { "#EXTM3U\n#EXTINF:5.0,\nhttps://r1.googlevideo.com/file\n#EXT-X-ENDLIST\n".toByteArray().toResponseBody(null) })
            p == "/huge" -> res.code(200).message("OK").body(b.run { ByteArray(9 * 1024 * 1024).toResponseBody(null) })
            p == "/nolen" -> res.code(200).message("OK").body(object : okhttp3.ResponseBody() { override fun contentLength() = -1L; override fun contentType() = null; override fun source() = okio.Buffer().write(data) })
            range != null -> { val x = data.copyOfRange(range[0], range[1] + 1); res.code(206).message("Partial").header("Content-Range", "bytes ${range[0]}-${range[1]}/${data.size}").header("Content-Length", "${x.size}").body(b.run { x.toResponseBody(null) }) }
            else -> res.code(200).message("OK").header("Content-Length", "${data.size}").body(b.run { data.toResponseBody(null) })
        }.build()
    }.build()
    private val s = CastServer(up).apply { start(lo) }
    private val feed = s.feed(mapOf("User-Agent" to "UA"), live = false)

    @After fun stop() = s.stop()
    private fun get(url: String, range: String? = null, method: String = "GET") = http.newCall(Request.Builder().url(url).method(method, null).apply { if (range != null) header("Range", range) }.build()).execute()

    @Test fun `приёмнику разрешено читать, кусок приходит ровно тот`() {
        feed.file("v0.mp4", "video/mp4", "https://r1.googlevideo.com/file")
        get(feed.url("v0.mp4"), "bytes=1000-250999").use { r ->
            assertEquals(206, r.code)
            assertEquals("*", r.header("Access-Control-Allow-Origin"))
            assertTrue(r.header("Access-Control-Expose-Headers")!!.contains("Content-Range"))
            assertEquals("bytes 1000-250999/300000", r.header("Content-Range"))
            assertEquals("video/mp4", r.header("Content-Type"))
            assertArrayEquals(data.copyOfRange(1000, 251_000), r.body!!.bytes())
        }
        assertEquals("UA", seen.last().header("User-Agent"))
        assertTrue(s.hits > 0)
        get(feed.url("v0.mp4"), method = "OPTIONS").use { assertEquals(204, it.code); assertTrue(it.header("Access-Control-Allow-Headers")!!.contains("Range")) }
        get(feed.url("v0.mp4"), method = "HEAD").use { assertEquals("300000", it.header("Content-Length")) }
    }
    @Test fun `список HLS — с нашими адресами, и куски по ним открываются`() {
        val base = "http://${s.host}:${s.port}"
        val t = get(base + feed.hls("https://manifest.googlevideo.com/list", audio = false, list = true)).use { assertEquals(CastServer.M3U8, it.header("Content-Type")); it.body!!.string() }
        val seg = t.lines().first { it.startsWith("/") }
        assertTrue(!t.contains("googlevideo"))
        get(base + seg).use { assertEquals("video/mp2t", it.header("Content-Type")); assertArrayEquals(data, it.body!!.bytes()) }
    }
    @Test fun `Samsung - часть списка частью, кусок без длины - с длиной`() {
        feed.text("m.m3u8", CastServer.M3U8, "0123456789")
        get(feed.url("m.m3u8"), "bytes=4-").use { assertEquals(206, it.code); assertEquals("bytes 4-9/10", it.header("Content-Range")); assertEquals("456789", it.body!!.string()) }
        get(feed.url("m.m3u8"), "bytes=40-").use { assertEquals(416, it.code) }
        feed.file("s.ts", "video/mp2t", "https://r1.googlevideo.com/nolen")
        get(feed.url("s.ts")).use { assertEquals("300000", it.header("Content-Length")); assertArrayEquals(data, it.body!!.bytes()) }
    }
    @Test fun `слушаем только телевизор`() {
        s.start(lo, java.net.InetAddress.getByName("192.168.1.50"))
        val f = s.feed(emptyMap(), live = false); f.text("v.mpd", "application/dash+xml", "<MPD/>")
        assertTrue(runCatching { get(f.url("v.mpd")).use { it.code } }.isFailure)
        s.start(lo, lo)
        assertEquals(200, get(f.url("v.mpd")).use { it.code })
    }
    @Test fun `огромный «список» не читаем, YouTube — только видео`() {
        val base = "http://${s.host}:${s.port}"
        assertEquals(502, get(base + feed.hls("https://r1.googlevideo.com/huge", audio = false, list = true)).use { it.code })
        assertEquals(404, get(base + feed.hls("https://www.youtube.com/logout", audio = false, list = false)).use { it.code })
    }
    @Test fun `чужим и на чужие адреса — отказ`() {
        val base = "http://${s.host}:${s.port}"
        feed.text("v.mpd", "application/dash+xml", "<MPD/>")
        assertEquals(200, get(feed.url("v.mpd")).use { it.code })
        assertEquals(404, get("$base/v.mpd").use { it.code })
        assertEquals(404, get("$base/${"0".repeat(32)}/1/v.mpd").use { it.code })
        assertEquals(404, get(base + feed.hls("https://192.168.1.1/admin", audio = false, list = false)).use { it.code })
        assertEquals(404, get(base + feed.hls("http://r1.googlevideo.com/x", audio = false, list = false)).use { it.code })
        assertEquals(404, get(base + feed.hls("https://googlevideo.com.evil.ru/x", audio = false, list = false)).use { it.code })
    }
    @Test fun `отказ YouTube доходит до телевизора как есть, с разрешением на чтение`() {
        feed.file("a.mp4", "audio/mp4", "https://r1.googlevideo.com/dead")
        get(feed.url("a.mp4"), "bytes=0-10").use { assertEquals(403, it.code); assertEquals("*", it.header("Access-Control-Allow-Origin")) }
    }
    @Test fun `старые ролики забываются, после остановки не отвечает`() {
        feed.text("v.mpd", "application/dash+xml", "<MPD/>")
        val old = feed.url("v.mpd")
        s.feed(emptyMap(), false)
        assertEquals(200, get(old).use { it.code })
        s.feed(emptyMap(), false)
        assertEquals(404, get(old).use { it.code })
        s.stop()
        assertTrue(try { get(old).close(); false } catch (_: java.io.IOException) { true })
    }
}
