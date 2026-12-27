package com.hubme.player.player

import com.hubme.player.data.DirectFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/** Что получает телевизор (1.17): DASH из прямых файлов, для эфира — HLS с хвостом окна. */
class CastFeedTest {
    private fun box(type: String, body: ByteArray) = ByteArrayOutputStream().also { o -> DataOutputStream(o).run { writeInt(8 + body.size); writeBytes(type); write(body) } }.toByteArray()
    private fun sidx(scale: Int, vararg durs: Int) = box("sidx", ByteArrayOutputStream().also { o ->
        DataOutputStream(o).run {
            writeInt(0); writeInt(1); writeInt(scale); writeInt(0); writeInt(0); writeShort(0); writeShort(durs.size)
            durs.forEach { writeInt(1000); writeInt(it); writeInt(0) }
        }
    }.toByteArray())

    @Test fun `указатель кусков находится сразу за заголовком`() {
        val f = box("ftyp", ByteArray(20)) + box("moov", ByteArray(706)) + sidx(1000, 5000, 5000, 2500)
        val x = CastFeed.index(f)!!
        assertEquals(0L..741L, x.init)
        assertEquals(742L, x.index.first)
        assertEquals(f.size - 1L, x.index.last)
        // самого указателя в начале файла может не хватить — достаточно его заголовка
        assertEquals(x, CastFeed.index(f.copyOf(760)))
        assertEquals(12.5, CastFeed.seconds(f.copyOfRange(742, f.size))!!, 0.0001)
        assertNull(CastFeed.seconds(f.copyOfRange(742, 760)))
    }
    @Test fun `мусор вместо файла — отказ, а не зависание`() {
        assertNull(CastFeed.index(ByteArray(4096)))
        assertNull(CastFeed.index("<html>403 Forbidden</html>".toByteArray()))
        assertNull(CastFeed.index(ByteArray(0)))
    }

    private fun v(h: Int, w: Int = h * 16 / 9) = DirectFile("https://r1.googlevideo.com/v$h?a=1&b=2", "avc1.64002a", h * 4000, w, h, 30)
    private fun a(lang: String?, orig: Boolean, br: Int = 129_000) = DirectFile("https://r1.googlevideo.com/a-$lang", "mp4a.40.2", br, lang = lang, original = orig)

    @Test fun `потолок качества и вертикальные ролики`() {
        val all = listOf(v(1080), v(360), v(720), a("en", true))
        assertEquals(listOf(360, 720, 1080), CastFeed.videos(all, 2160).map { it.height })
        assertEquals(listOf(360, 720), CastFeed.videos(all, 720).map { it.height })
        assertEquals(listOf(360), CastFeed.videos(all, 144).map { it.height })
        assertEquals(1, CastFeed.videos(listOf(v(1920, 1080)), 1080).size)
    }
    @Test fun `звук — выбранный язык, иначе исходный`() {
        val all = listOf(v(720), a("en-US", false), a("ru", true), a("es", false))
        assertEquals("ru", CastFeed.audio(all, null)!!.lang)
        assertEquals("es", CastFeed.audio(all, "es")!!.lang)
        assertEquals("en-US", CastFeed.audio(all, "en")!!.lang)
        assertEquals("ru", CastFeed.audio(all, "de")!!.lang)
        assertNull(CastFeed.audio(listOf(v(720)), null))
    }
    @Test fun `MPD — правильный XML с адресами телефона`() {
        val x = CastFeed.Index(0L..741L, 742L..2249L)
        val s = CastFeed.mpd(634.567, listOf(Triple(v(720), x, "/k/1/v0.mp4")), Triple(a("ru", true), x, "/k/1/a.mp4?x=1&y=2"))
        val d = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(s.byteInputStream())
        assertEquals("PT634.567S", d.documentElement.getAttribute("mediaPresentationDuration"))
        assertEquals(2, d.getElementsByTagName("Representation").length)
        assertEquals("742-2249", (d.getElementsByTagName("SegmentBase").item(0) as org.w3c.dom.Element).getAttribute("indexRange"))
        assertEquals("/k/1/a.mp4?x=1&y=2", d.getElementsByTagName("BaseURL").item(1).textContent)
        assertFalse(s.contains("googlevideo"))
    }

    private val master = """
        #EXTM3U
        #EXT-X-INDEPENDENT-SEGMENTS
        #EXT-X-MEDIA:URI="https://manifest.googlevideo.com/a233",TYPE=AUDIO,GROUP-ID="233",NAME="Default",DEFAULT=YES,AUTOSELECT=YES
        #EXT-X-MEDIA:URI="https://manifest.googlevideo.com/en",TYPE=AUDIO,GROUP-ID="234",NAME="English",LANGUAGE="en"
        #EXT-X-MEDIA:URI="https://manifest.googlevideo.com/ru",TYPE=AUDIO,GROUP-ID="234",NAME="Russian - original",LANGUAGE="ru"
        #EXT-X-STREAM-INF:BANDWIDTH=269034,CODECS="avc1.42C00B,mp4a.40.5",RESOLUTION=256x144,FRAME-RATE=15,VIDEO-RANGE=SDR,AUDIO="233",CLOSED-CAPTIONS=NONE
        https://manifest.googlevideo.com/v144
        #EXT-X-STREAM-INF:BANDWIDTH=9561186,CODECS="vp09.00.51.08,mp4a.40.2",RESOLUTION=3840x2160,FRAME-RATE=30,AUDIO="234"
        https://manifest.googlevideo.com/vp9
        #EXT-X-STREAM-INF:BANDWIDTH=4561186,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=1920x1080,FRAME-RATE=30,AUDIO="234"
        https://manifest.googlevideo.com/v1080
        #EXT-X-STREAM-INF:BANDWIDTH=962461,CODECS="avc1.4D401E,mp4a.40.2",RESOLUTION=640x360,FRAME-RATE=30,AUDIO="234"
        https://manifest.googlevideo.com/v360
    """.trimIndent()

    @Test fun `общий список — только H264 и одна дорожка звука`() {
        val m = CastFeed.master(master, null, 1080) { u, audio -> (if (audio) "A:" else "V:") + u.substringAfterLast('/') }!!
        assertTrue(m.splitAudio)
        assertEquals(1, Regex("#EXT-X-MEDIA").findAll(m.text).count())
        assertTrue(m.text.contains("URI=\"A:ru\""))
        assertTrue(m.text.contains("V:v1080") && m.text.contains("V:v360"))
        assertFalse(m.text.contains("vp9") || m.text.contains("v144") || m.text.contains("googlevideo"))
        assertTrue(CastFeed.master(master, "en", 1080) { u, _ -> u.substringAfterLast('/') }!!.text.contains("URI=\"en\""))
        assertFalse(CastFeed.master(master, null, 480) { u, _ -> u.substringAfterLast('/') }!!.text.contains("v1080"))
        assertNull(CastFeed.master("#EXTM3U\n", null, 1080) { u, _ -> u })
    }

    private fun live(n: Int) = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:5\n#EXT-X-MEDIA-SEQUENCE:5592\n#EXT-X-PROGRAM-DATE-TIME:2026-12-22T14:06:55.067+00:00\n")
        repeat(n) { i -> if (i == 1) append("#EXT-X-DATERANGE:ID=\"AD\"\n#EXT-X-CUEPOINT:TYPE=AD\n#EXT-X-DISCONTINUITY\n"); append("#EXTINF:5.0,\nhttps://r1.googlevideo.com/s$i\n") }
    }
    @Test fun `эфир — хвост окна, номер и время первого куска пересчитаны`() {
        val t = CastFeed.list(live(720), live = true, keep = 24) { "/k/" + it.substringAfterLast('/') }
        assertEquals(24, Regex("#EXTINF").findAll(t).count())
        assertTrue(t.contains("#EXT-X-MEDIA-SEQUENCE:${5592 + 696}\n"))
        assertTrue(t.contains("#EXT-X-DISCONTINUITY-SEQUENCE:1\n"))
        assertTrue(t, t.contains("#EXT-X-PROGRAM-DATE-TIME:2026-12-22T15:04:55.067+00:00\n#EXTINF:5.0,\n/k/s696\n"))
        assertFalse(t.contains("DATERANGE") || t.contains("CUEPOINT") || t.contains("googlevideo") || t.contains("ENDLIST"))
        assertTrue(t.trimEnd().endsWith("/k/s719"))
    }
    @Test fun `запись — список целиком, с концом`() {
        val t = CastFeed.list(live(50) + "#EXT-X-ENDLIST\n", live = true, keep = 24) { "/k/" + it.substringAfterLast('/') }
        assertEquals(50, Regex("#EXTINF").findAll(t).count())
        assertTrue(t.contains("#EXT-X-MEDIA-SEQUENCE:5592\n") && t.trimEnd().endsWith("#EXT-X-ENDLIST"))
    }
    @Test fun `телефон и телевизор в одной сети`() {
        fun ip(s: String) = s.split('.').map { it.toInt().toByte() }.toByteArray()
        assertTrue(Cast.sameNet(ip("192.168.1.20"), ip("192.168.1.200"), 24))
        assertFalse(Cast.sameNet(ip("192.168.1.20"), ip("192.168.2.200"), 24))
        assertTrue(Cast.sameNet(ip("192.168.1.20"), ip("192.168.2.200"), 22))
        assertFalse(Cast.sameNet(ip("10.8.0.2"), ip("192.168.1.5"), 0))
    }
}
