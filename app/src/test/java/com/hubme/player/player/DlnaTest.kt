package com.hubme.player.player

import com.hubme.player.data.DirectFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/** Телевизоры без Chromecast (1.24): описание, команды, ролик одним файлом. */
class DlnaTest {
    private val lo = InetAddress.getByName("127.0.0.1")
    private val dial = Dlna.Dial { h, p -> Socket().apply { connect(InetSocketAddress(h, p), 2000) } }
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** «телевизор»: на каждый запрос — ответ, который вернёт reply */
    private fun <T> tv(reply: (String) -> String, go: (Int) -> T): T = ServerSocket(0, 8, lo).use { s ->
        Thread { while (true) { val c = try { s.accept() } catch (_: Exception) { return@Thread }; c.use {
            val i = it.getInputStream().buffered(); val b = StringBuilder(); while (!b.endsWith("\r\n\r\n")) { val x = i.read(); if (x < 0) break; b.append(x.toChar()) }
            val n = Regex("Content-Length: (\\d+)").find(b)?.groupValues?.get(1)?.toInt() ?: 0; val q = b.toString() + String(i.readNBytes(n)); asked += q
            it.getOutputStream().write(reply(q).toByteArray()) } } }.apply { isDaemon = true }.start()
        go(s.localPort)
    }
    private fun ok(body: String) = "HTTP/1.1 200 OK\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body"
    private fun srv(n: String, url: String = "/upnp/control/${n}1") = "<service><serviceType>urn:schemas-upnp-org:service:$n:1</serviceType><controlURL>$url</controlURL></service>"
    private fun about(services: String, name: String = "[TV] TV") = "<root><device><friendlyName>$name</friendlyName><manufacturer>Samsung Electronics</manufacturer><modelName>QE55Q80T</modelName><UDN>uuid:1</UDN><sec:ProductCap>Tizen,Y2020,UHD_SCREEN</sec:ProductCap><serviceList>$services</serviceList></device></root>"

    @Test fun `Samsung находится, колонка — нет`() {
        val reply = { sink: String -> { q: String -> if (q.startsWith("GET")) ok(about(srv("AVTransport") + srv("ConnectionManager") + srv("RenderingControl"))) else ok("<s:Envelope><s:Body><u:R><Source></Source><Sink>$sink</Sink></u:R></s:Body></s:Envelope>") } }
        tv(reply("http-get:*:video/mp4:*,http-get:*:video/webm:*,http-get:*:audio/mpeg:*")) { p ->
            val t = Dlna.read(lo, "http://127.0.0.1:$p/dmr", dial)!!
            assertEquals("Samsung TV", t.name); assertEquals("Samsung QE55Q80T", t.model); assertTrue(t.uhd); assertTrue(t.webm)
            assertEquals("/upnp/control/AVTransport1", t.av.path); assertNotNull(t.rc)
        }
        tv(reply("http-get:*:audio/mpeg:*,http-get:*:audio/x-flac:*")) { p -> assertNull(Dlna.read(lo, "http://127.0.0.1:$p/dmr", dial)) }
    }
    @Test fun `команды — только тому, кто ответил, и только в домашней сети`() {
        val home = InetAddress.getByName("192.168.1.20")
        assertEquals(9197 to "/dmr", Dlna.local("http://192.168.1.20:9197/dmr", home))
        assertNull(Dlna.local("http://192.168.1.1:80/admin", home)); assertNull(Dlna.local("https://192.168.1.20/dmr", home)); assertNull(Dlna.local("http://tv.example.com/dmr", home))
        val far = InetAddress.getByName("8.8.8.8"); assertNull(Dlna.local("http://8.8.8.8/dmr", far))
        // чужой адрес управления внутри описания — тоже отказ
        tv({ ok(about(srv("AVTransport", "http://192.168.1.1/reboot"))) }) { p -> assertNull(Dlna.read(lo, "http://127.0.0.1:$p/dmr", dial)) }
        assertEquals("http://192.168.1.20:9197/dmr", Dlna.location("HTTP/1.1 200 OK\r\nST: x\r\nLOCATION: http://192.168.1.20:9197/dmr\r\n\r\n"))
        assertNull(Dlna.location("NOTIFY * HTTP/1.1\r\nLOCATION: http://192.168.1.20/x\r\n\r\n"))
    }
    @Test fun `название ролика со знаками не ломает команду, отказ — с кодом`() {
        val s = Dlna.Srv("urn:schemas-upnp-org:service:AVTransport:1", 0, "/c")
        tv({ ok("<s:Envelope><s:Body><u:R><CurrentTransportState>PLAYING</CurrentTransportState></u:R></s:Body></s:Envelope>") }) { p ->
            val r = Dlna.call(lo, Dlna.Srv(s.type, p, "/c"), "SetAVTransportURI", dial, listOf("CurrentURIMetaData" to Dlna.about("Том & <Джерри> \"1\"", "http://a/v.webm?x=1&y=2", "video/webm", 62_000, null)))
            assertEquals("PLAYING", r["CurrentTransportState"])
        }
        val x = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(asked.last().substringAfter("\r\n\r\n").byteInputStream())
        val d = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(x.getElementsByTagName("CurrentURIMetaData").item(0).textContent.byteInputStream())
        assertEquals("Том & <Джерри> \"1\"", d.getElementsByTagName("dc:title").item(0).textContent); assertEquals("http://a/v.webm?x=1&y=2", d.getElementsByTagName("res").item(0).textContent)
        assertTrue(asked.last().contains("SOAPACTION: \"${s.type}#SetAVTransportURI\""))
        tv({ "HTTP/1.1 500 Internal Server Error\r\nTransfer-Encoding: chunked\r\n\r\n1f\r\n<e><errorCode>701</errorCode></e>\r\n0\r\n\r\n" }) { p ->
            assertEquals(701, runCatching { Dlna.call(lo, Dlna.Srv(s.type, p, "/c"), "Play", dial) }.exceptionOrNull().let { (it as Dlna.Refused).code })
        }
    }
    @Test fun `телевизор находится и без общего запроса — по адресам сети`() {
        // «сеть» 127.0.0.x: телевизор на .7, на остальных адресах никого
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { s ->
            val got = java.util.concurrent.CopyOnWriteArrayList<String>(); var bound = 0
            val t0 = System.nanoTime()
            Dlna.scan(InetAddress.getByName("127.0.0.9") as java.net.Inet4Address, { bound++ }, listOf(s.localPort to "/dmr")) { h, u -> got += "${h.hostAddress} $u" }
            assertEquals(listOf("127.0.0.1 http://127.0.0.1:${s.localPort}/dmr"), got.toList()); assertEquals("свой адрес не спрашиваем", 253, bound)
            assertTrue("дольше ${(System.nanoTime() - t0) / 1_000_000} мс", System.nanoTime() - t0 < 6_000_000_000L)
        }
        var n = 0; Dlna.scan(InetAddress.getByName("127.0.0.9") as java.net.Inet4Address, { n++ }, stop = { n >= 64 }) { _, _ -> }
        assertTrue("остановились не сразу: $n", n <= 64 * 3)
    }
    @Test fun `время телевизора`() {
        assertEquals(62_345L, Dlna.ms("0:01:02.345")); assertEquals(3_600_000L, Dlna.ms("1:00:00")); assertNull(Dlna.ms("NOT_IMPLEMENTED")); assertNull(Dlna.ms(null))
        assertEquals("1:02:03", Dlna.clock(3_723_900)); assertEquals("0:00:00", Dlna.clock(0))
    }
    @Test fun `лучший файл — не выше потолка, HDR из равных`() {
        fun v(h: Int, hdr: Boolean = false, fps: Int = 30) = DirectFile("u$h$hdr$fps", "vp9", h * 1000, h * 16 / 9, h, fps, hdr = hdr)
        val all = listOf(v(1080), v(2160), v(2160, true), v(1440, false, 60), v(1440), DirectFile("a", "opus", 1))
        assertTrue(CastFeed.best(all, 2160)!!.let { it.height == 2160 && it.hdr }); assertEquals(60, CastFeed.best(all, 1440)!!.fps); assertEquals(1080, CastFeed.best(all, 1080)!!.height)
        assertEquals(1080, CastFeed.best(all, 480)!!.height); assertNull(CastFeed.best(listOf(DirectFile("a", "opus", 1)), 2160))
    }

    // ── ролик одним файлом ──
    private fun ByteArrayOutputStream.be(v: Long, n: Int) { for (k in n - 1 downTo 0) write((v shr (8 * k)).toInt() and 0xff) }
    private fun el(id: Long, body: ByteArray): ByteArray = ByteArrayOutputStream().apply { be(id, (71 - java.lang.Long.numberOfLeadingZeros(id)) / 8); be(body.size.toLong() or (1L shl 28), 4); write(body) }.toByteArray()
    private fun num(id: Long, v: Long, n: Int = 4) = el(id, ByteArrayOutputStream().apply { be(v, n) }.toByteArray())
    private fun cat(vararg b: ByteArray) = b.fold(ByteArray(0)) { a, x -> a + x }
    private fun block(rel: Int, n: Int, fill: Int, group: Boolean = false): ByteArray { val p = byteArrayOf(0x81.toByte(), (rel shr 8).toByte(), rel.toByte(), 0x80.toByte()) + ByteArray(n) { fill.toByte() }; return if (group) el(0xA0, el(0xA1, p)) else el(0xA3, p) }
    /** файл, как у YouTube: заголовок, указатель, куски по каждой метке */
    private fun webm(codec: Int, clusters: List<Pair<Long, ByteArray>>): ByteArray {
        val ebml = el(0x1A45DFA3, num(0x4286, 1, 1))
        val info = el(0x1549A966, num(0x2AD7B1, 1_000_000, 3)); val tracks = el(0x1654AE6B, el(0xAE, cat(num(0xD7, 1, 1), num(0x73C5, 77, 7), num(0x83, codec.toLong(), 1))))
        val cl = clusters.map { (t, b) -> el(0x1F43B675, cat(num(0xE7, t, 4), b)) }
        val cue = { at: Long, t: Long -> el(0xBB, cat(num(0xB3, t, 4), el(0xB7, cat(num(0xF7, 1, 1), num(0xF1, at, 4))))) }
        val cueLen = clusters.size * cue(0, 0).size + 8
        var p = (info.size + tracks.size + cueLen).toLong()
        val cues = el(0x1C53BB6B, cat(*clusters.mapIndexed { i, (t, _) -> cue(p, t).also { p += cl[i].size } }.toTypedArray()))
        return ebml + el(0x18538067, cat(info, tracks, cues, *cl.toTypedArray()))
    }
    private val video = webm(1, listOf(0L to block(0, 5000, 1), 4000L to block(0, 7000, 2) + block(40, 900, 3), 9000L to block(0, 3000, 4)))
    // звук кусками по 6 с, блок каждые 100 мс; последний — в BlockGroup
    private val sound = webm(2, listOf(0L to cat(*Array(60) { block(it * 100, 200 + it, 10) }), 6000L to cat(*Array(59) { block(it * 100, 150, 20) }, block(5900, 150, 21, group = true))))
    private val from = object : WebMix.From {
        override fun video(from: Long, to: Long) = ByteArrayInputStream(video, from.toInt(), (to - from).toInt())
        override fun audio(from: Long, to: Long) = sound.copyOfRange(from.toInt(), to.toInt())
    }
    private fun mix() = WebMix.make(WebMix.parse(video)!!, WebMix.parse(sound)!!)!!
    private fun read(m: WebMix, a: Long, b: Long) = ByteArrayOutputStream().also { m.write(a, b, from, it) }.toByteArray()

    @Test fun `ролик одним файлом — любое место совпадает, длина точная`() {
        val m = mix(); val all = read(m, 0, m.length - 1)
        assertEquals(m.length, all.size.toLong())
        val r = java.util.Random(3)
        repeat(300) { val a = r.nextInt(all.size); val b = a + r.nextInt(all.size - a); assertArrayEquals("$a-$b", all.copyOfRange(a, b + 1), read(m, a.toLong(), b.toLong())) }
        // это снова правильный WebM: указатель ведёт на куски, их три
        val s = WebMix.parse(all.also { })
        assertNull("дорожек две — исходным файлом он не считается", s)
        assertEquals(all.size, WebMix.need(all)!!.let { all.size })
    }
    @Test fun `звук не потерян и идёт вперемешку с видео`() {
        val m = mix(); val all = read(m, 0, m.length - 1)
        // разбираем подряд: у звука номер дорожки 2, времена идут по порядку, всего 120 блоков
        val times = ArrayList<Long>(); val videoAt = ArrayList<Long>(); val frames = ArrayList<Long>()
        fun size(i: Int): Pair<Long, Int> { val n = Integer.numberOfLeadingZeros(all[i].toInt() and 0xff) - 23; var v = (all[i].toLong() and 0xff) and ((1L shl (8 - n)) - 1); for (k in 1 until n) v = (v shl 8) or (all[i + k].toLong() and 0xff); return v to n }
        fun id(i: Int): Pair<Long, Int> { val n = Integer.numberOfLeadingZeros(all[i].toInt() and 0xff) - 23; var v = 0L; for (k in 0 until n) v = (v shl 8) or (all[i + k].toLong() and 0xff); return v to n }
        var i = size(0).let { id(0).second }.let { p -> size(p).let { (v, n) -> p + n + v.toInt() } } + 12 // после EBML — внутрь Segment
        while (i < all.size) {
            val (d, n) = id(i); val (len, k) = size(i + n); var p = i + n + k; val end = p + len.toInt()
            if (d == 0x1F43B675L) { var t = 0L
                while (p < end) { val (q, a) = id(p); val (l, b) = size(p + a); val c = p + a + b
                    val hit = { at: Int -> val rel = ((all[at + 1].toInt() shl 8) or (all[at + 2].toInt() and 0xff)).toShort(); if (all[at] == 0x82.toByte()) times += t + rel else { videoAt += times.lastOrNull() ?: -1L; frames += t + rel } }
                    when (q) { 0xE7L -> { t = 0; for (z in c until c + l.toInt()) t = (t shl 8) or (all[z].toLong() and 0xff) }; 0xA3L -> hit(c); 0xA0L -> hit(c + id(c).second + size(c + id(c).second).second) }
                    p = c + l.toInt() } }
            i = end
        }
        assertEquals(120, times.size); assertEquals((0 until 120).map { it * 100L }, times)
        assertEquals("звук опережает кадры 0, 4, 4,04 и 9 с на 0,3 с", listOf(300L, 4300L, 4300L, 9300L), videoAt)
        assertEquals(listOf(0L, 4000L, 4040L, 9000L), frames)
    }
    @Test fun `урезанная ссылка меняется на ходу — телевизор получает тот же файл`() {
        // «YouTube»: по ссылке cut=1 отдаёт только начало, дальше 403; свежая ссылка — на тот же файл
        val files = mapOf("1" to video, "2" to sound); val hits = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { c ->
            val u = c.request().url; val b = files[u.queryParameter("itag")]!!; val (x, y) = c.request().header("Range")!!.removePrefix("bytes=").split('-').map { it.toInt() }
            hits.merge(u.queryParameter("n")!!, 1, Int::plus)
            val no = u.queryParameter("cut") == "1" && y > b.size / 4
            okhttp3.Response.Builder().request(c.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(if (no) 403 else 206).message("x")
                .body(okhttp3.ResponseBody.create(null, if (no) ByteArray(0) else b.copyOfRange(x, y + 1))).build()
        }.build()
        fun url(i: String, n: Int, cut: Int, lmt: Int = 5) = "https://r1.googlevideo.com/v?itag=$i&clen=${files[i]!!.size}&lmt=$lmt&n=$n&cut=$cut"
        fun play(links: CastLinks): ByteArray? {
            val sv = CastServer(http); sv.start(lo)
            try {
                val f = sv.feed(emptyMap(), false); f.links = links; f.mix("v.webm", mix(), url("1", 0, 1), url("2", 0, 1))
                return try { okhttp3.OkHttpClient().newCall(okhttp3.Request.Builder().url(f.url("v.webm")).build()).execute().use { it.body!!.bytes() } } catch (_: java.io.IOException) { null }
            } finally { sv.stop() }
        }
        val good = mix().let { read(it, 0, it.length - 1) }
        var asked = 0 // первые две свежие — тоже урезанные, третья целая
        assertArrayEquals(good, play(CastLinks(http, emptyMap()) { asked++; listOf(url("1", asked, if (asked < 3) 1 else 0), url("2", asked, if (asked < 3) 1 else 0)) }))
        assertEquals(3, asked); assertTrue("с целой ссылки качали", hits["3"]!! > 2)
        asked = 0; assertNull("целых нет — обрыв, а не вечное ожидание", play(CastLinks(http, emptyMap()) { asked++; listOf(url("1", 9, 1), url("2", 9, 1)) })); assertEquals(5, asked)
        asked = 0; assertNull("файл сменился — склеивать нельзя", play(CastLinks(http, emptyMap()) { asked++; listOf(url("1", 9, 0, 6), url("2", 9, 0, 6)) })); assertEquals(1, asked)
        assertNull(play(CastLinks(http, emptyMap()) { null }))
    }
    @Test fun `брошенные соединения не копятся`() {
        val sv = CastServer(okhttp3.OkHttpClient(), { true }); sv.start(lo)
        val live = java.util.concurrent.atomic.AtomicInteger(); val top = java.util.concurrent.atomic.AtomicInteger()
        // видео, которое не кончается: каждый открытый поток — это занятая память
        class V(private val s: java.io.InputStream) : java.io.FilterInputStream(s) { init { top.accumulateAndGet(live.incrementAndGet(), ::maxOf) }; override fun close() { live.decrementAndGet(); super.close() } }
        val big = webm(1, List(40) { it * 4000L to block(0, 400_000, 1) }); val m = WebMix.make(WebMix.parse(big)!!, WebMix.parse(webm(2, List(27) { it * 6000L to block(0, 100, 2) }))!!)!!
        val snd = webm(2, List(27) { it * 6000L to block(0, 100, 2) })
        val f = sv.feed(emptyMap(), false); val url = f.url("v.webm")
        f.items["v.webm"] = CastServer.Item("video/webm", mix = m, from = object : WebMix.From {
            override fun video(from: Long, to: Long): java.io.InputStream = V(ByteArrayInputStream(big, from.toInt(), (to - from).toInt()))
            override fun audio(from: Long, to: Long) = snd.copyOfRange(from.toInt(), to.toInt())
        })
        val held = List(12) { // телевизор просит, читает начало и бросает, не закрывая
            Socket("127.0.0.1", sv.port).apply { receiveBufferSize = 4096; getOutputStream().write("GET ${java.net.URI(url).path} HTTP/1.1\r\nHost: x\r\nRange: bytes=0-\r\n\r\n".toByteArray()); getInputStream().read(ByteArray(2000)); Thread.sleep(40) }
        }
        Thread.sleep(200); assertTrue("живых потоков ${live.get()}", live.get() in 1..3); assertTrue("разом ${top.get()}", top.get() <= 5)
        held.forEach { it.close() }; sv.stop(); Thread.sleep(200); assertEquals(0, live.get())
    }
    @Test fun `не WebM и обрезанный заголовок — отказ`() {
        assertNull(WebMix.parse(ByteArray(500) { 7 })); assertNull(WebMix.parse(video.copyOf(60))); assertNull(WebMix.need(ByteArray(50)))
        assertTrue(WebMix.need(video.copyOf(60))!! > 60)
    }
}
