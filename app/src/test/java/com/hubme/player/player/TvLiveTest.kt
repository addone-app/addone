package com.hubme.player.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Настоящий телевизор и настоящий ролик, тем же кодом, что в приложении, но с компьютера. Обычно пропускается.
 * TV_INFO=ответ `yt-dlp -J` · TV_ROW=315+251 · TV_SAVE=файл — собрать ролик на диск, без телевизора; иначе — показать на
 * найденном телевизоре TV_SEC секунд с перемоткой на TV_SEEK и остановить.
 */
class TvLiveTest {
    private val http = OkHttpClient()
    private val dial = Dlna.Dial { h, p -> Socket().apply { connect(InetSocketAddress(h, p), 4000) } }

    /** TV_SCAN=1 — найти телевизоры по адресам сети, как телефон, когда общий запрос теряется */
    @Test fun `поиск по адресам`() {
        assumeTrue(System.getenv("TV_SCAN") != null)
        val my = DatagramSocket().use { it.connect(InetAddress.getByName("239.255.255.250"), 9); it.localAddress as java.net.Inet4Address }
        val dial = Dlna.Dial { h, p -> java.net.Socket().apply { connect(java.net.InetSocketAddress(h, p), 2000) } }
        repeat(3) { val t0 = System.nanoTime(); val got = ArrayList<String>()
            Dlna.scan(my, { }) { h, u -> Dlna.read(h, u, dial)?.let { got += "${it.name} · ${it.model} через ${(System.nanoTime() - t0) / 1_000_000} мс" } }
            println("$got, всего ${(System.nanoTime() - t0) / 1_000_000} мс") }
    }
    @Test fun real() {
        val info = System.getenv("TV_INFO"); assumeTrue(info != null)
        val row = System.getenv("TV_ROW") ?: "315+251"
        val fm = Json.parseToJsonElement(File(info!!).readText()).jsonObject["formats"]!!.jsonArray.map { it.jsonObject }
        if (row.startsWith("hls")) return hls(fm.firstNotNullOf { f -> f["manifest_url"]?.jsonPrimitive?.content?.takeIf { "hls_variant" in it } }, live = row == "hls-live")
        val (vf, af) = row.split('+')
        val url = { id: String -> fm.first { it["format_id"]!!.jsonPrimitive.content == id }["url"]!!.jsonPrimitive.content }
        val head = { u: String -> var n = 4096; var b: ByteArray
            while (true) { b = http.newCall(Request.Builder().url(u).header("Range", "bytes=0-${n - 1}").build()).execute().use { it.body!!.bytes() }; val k = WebMix.need(b)!!; if (k <= b.size) break; n = k }; b }
        val v = WebMix.parse(head(url(vf)))!!
        val a = WebMix.parse(head(url(af)))!!
        val m = WebMix.make(v, a)!!
        println("длина ${m.length}, куски ${v.cues.size}+${a.cues.size}")
        val sv = CastServer(http, log = { println("  $it") })
        val out = System.getenv("TV_SAVE")
        val tvs = ArrayList<Dlna.Tv>()
        if (out == null) DatagramSocket().use { s -> Dlna.search(s, 3000) { h, u -> Dlna.read(h, u, dial)?.let { tvs += it } } }
        val tv = tvs.firstOrNull()
        if (tv != null) println("${tv.name} · ${tv.model} · 4K=${tv.uhd} webm=${tv.webm}") else println("телевизора нет")
        val me = if (tv == null) InetAddress.getByName("127.0.0.1") else DatagramSocket().use { it.connect(tv.host, 9); it.localAddress }
        sv.start(me, tv?.host)
        val f = sv.feed(emptyMap(), false)
        f.mix("v.webm", m, url(vf), url(af))
        val u = f.url("v.webm")
        if (out != null) {
            val t0 = System.nanoTime()
            http.newCall(Request.Builder().url(u).build()).execute().use { r -> File(out).outputStream().use { o -> r.body!!.byteStream().copyTo(o) } }
            val s = (System.nanoTime() - t0) / 1e9
            println("сохранено ${File(out).length()} за %.1f с, %.0f Мбит/с".format(s, File(out).length() * 8 / s / 1e6))
            // любое место файла — те же байты, что при чтении подряд
            java.io.RandomAccessFile(out, "r").use { x -> val rnd = java.util.Random(7)
                repeat(12) { val p = (rnd.nextDouble() * (m.length - 70_000)).toLong(); val b = ByteArray(60_000); x.seek(p); x.readFully(b)
                    val g = http.newCall(Request.Builder().url(u).header("Range", "bytes=$p-${p + b.size - 1}").build()).execute().use { it.body!!.bytes() }
                    check(g.contentEquals(b)) { "разошлось на $p" } } }
            println("12 случайных мест совпали")
        } else if (tv != null) show(tv, u, "video/webm", v.cues.last().first) { sv.hits }
        sv.stop()
    }

    /** эфир и запасной путь: список YouTube, пересобранный телефоном */
    private fun hls(manifest: String, live: Boolean) {
        val sv = CastServer(http, log = { println("  $it") })
        val tvs = ArrayList<Dlna.Tv>()
        val dump = System.getenv("TV_DUMP")
        if (dump == null) DatagramSocket().use { s -> Dlna.search(s, 3000) { h, u -> Dlna.read(h, u, dial)?.let { tvs += it } } }
        val tv = tvs.firstOrNull()
        sv.start(if (tv == null) InetAddress.getByName("127.0.0.1") else DatagramSocket().use { it.connect(tv.host, 9); it.localAddress }, tv?.host)
        val f = sv.feed(emptyMap(), live)
        val t0 = System.nanoTime(); sv.onHit = { println("    %.1f ← $it".format((System.nanoTime() - t0) / 1e9)) }
        val text = http.newCall(Request.Builder().url(manifest).build()).execute().use { it.body!!.string() }
        f.text("m.m3u8", CastServer.M3U8, CastFeed.master(text, null, 1080) { url, audio -> f.hls(url, audio, list = true) }!!.text)
        dump?.let { d -> // что уходит телевизору: списки и заголовки ответов — на диск, без показа
            val http1 = { u: String, r: String? -> http.newCall(Request.Builder().url(u).apply { if (r != null) header("Range", r) }.build()).execute() }
            val base = "http://${sv.host}:${sv.port}"
            val m = http1(f.url("m.m3u8"), null).use { it.headers.toString() + "\n" + it.body!!.string() }
            File(d, "d-master.txt").writeText(m)
            Regex("/\\w+/\\d+/(l[av])/[\\w-]+").findAll(m).map { it.value }.toList().let { l -> listOf(l.first { "/la/" in it }, l.first { "/lv/" in it }) }.forEachIndexed { i, u ->
                val t = http1(base + u, null).use { it.headers.toString() + "\n" + it.body!!.string() }
                File(d, "d-list$i.txt").writeText(t)
                http1(base + t.lines().first { it.startsWith("/") }, null).use { File(d, "d-seg$i.txt").writeText("${it.code} ${it.message}\n${it.headers}"); File(d, "d-seg$i.bin").writeBytes(it.body!!.bytes()) }
            }
            sv.stop(); return
        }
        show(tv!!, f.url("m.m3u8"), System.getenv("TV_MIME") ?: "application/x-mpegURL", 0) { sv.hits }
        sv.stop()
    }

    private fun show(tv: Dlna.Tv, u: String, mime: String, ms: Long, hits: () -> Int) {
        val c = { a1: String, args: List<Pair<String, String>> -> try { Dlna.call(tv.host, tv.av, a1, dial, args) } catch (e: Dlna.Refused) { mapOf("ошибка" to "${e.code}") } }
        val t0 = System.nanoTime(); val now = { "%.1f".format((System.nanoTime() - t0) / 1e9) }
        println("открыть ${c("SetAVTransportURI", listOf("CurrentURI" to u, "CurrentURIMetaData" to Dlna.about("aDDone", u, mime, ms, null)))["ошибка"] ?: "ок"}")
        println("играть ${c("Play", listOf("Speed" to "1"))["ошибка"] ?: "ок"}")
        var last = ""; var sought = System.getenv("TV_SEEK") == null; val sec = (System.getenv("TV_SEC") ?: "25").toInt()
        while ((System.nanoTime() - t0) / 1e9 < sec) {
            val st = c("GetTransportInfo", emptyList())["CurrentTransportState"]; val p = c("GetPositionInfo", emptyList())
            val s = "$st ${p["RelTime"]}/${p["TrackDuration"]}"; if (s != last) println("  ${now()} $s"); last = s
            if (!sought && st == "PLAYING" && (Dlna.ms(p["RelTime"]) ?: 0) > 3000) { sought = true; println("  перемотка ${c("Seek", listOf("Unit" to "REL_TIME", "Target" to System.getenv("TV_SEEK")))["ошибка"] ?: "ок"}") }
            Thread.sleep(700)
        }
        println("стоп ${c("Stop", emptyList())["ошибка"] ?: "ок"}, запросов ${hits()}")
    }
}
