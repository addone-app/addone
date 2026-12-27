package com.hubme.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Списки HLS: какие варианты видит плеер и с какого места начинает (1.14). */
class PlaylistsTest {
    private val master = """
        #EXTM3U
        #EXT-X-INDEPENDENT-SEGMENTS
        #EXT-X-MEDIA:URI="https://m.example/audio/233",TYPE=AUDIO,GROUP-ID="233",NAME="Default",DEFAULT=YES,AUTOSELECT=YES
        #EXT-X-STREAM-INF:BANDWIDTH=2200000,CODECS="avc1.4D401F,mp4a.40.2",RESOLUTION=1280x720,FRAME-RATE=30,VIDEO-RANGE=SDR,AUDIO="233"
        https://m.example/v/avc1-720
        #EXT-X-STREAM-INF:BANDWIDTH=7700000,CODECS="vp09.00.41.08,mp4a.40.2",RESOLUTION=1920x1080,FRAME-RATE=60,VIDEO-RANGE=SDR,AUDIO="233"
        https://m.example/v/vp9-1080
        #EXT-X-STREAM-INF:BANDWIDTH=19100000,CODECS="vp09.00.51.08,mp4a.40.2",RESOLUTION=3840x2160,FRAME-RATE=60,VIDEO-RANGE=SDR,AUDIO="233"
        https://m.example/v/vp9-2160
        #EXT-X-STREAM-INF:BANDWIDTH=22300000,CODECS="vp09.02.51.10.01.09.16.09.00,mp4a.40.2",RESOLUTION=3840x2160,FRAME-RATE=60,VIDEO-RANGE=PQ,AUDIO="233"
        https://m.example/v/vp9-2160-hdr
        #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=900000,CODECS="vp09.02.51.10.01.09.16.09.00",RESOLUTION=3840x2160,VIDEO-RANGE=PQ,URI="https://m.example/i/hdr"
    """.trimIndent()

    @Test fun `варианты читаются с высотой, кодеком и признаком HDR`() {
        val vs = Playlists.variants(master)
        assertEquals(listOf(720, 1080, 2160, 2160), vs.map { it.height })
        assertEquals(listOf("avc1", "vp09", "vp09", "vp09"), vs.map { it.codec })
        assertEquals(listOf(false, false, false, true), vs.map { it.hdr })
        assertEquals(19_100_000L, vs[2].bandwidth)
        assertEquals("233", vs[0].audio)
    }

    @Test fun `HDR-варианты убираются, если есть обычные`() {
        val out = Playlists.sdrOnly(master.encodeToByteArray()).decodeToString()
        assertFalse(out.contains("VIDEO-RANGE=PQ"))
        assertFalse(out.contains("vp9-2160-hdr"))
        assertFalse(out.contains("https://m.example/i/hdr"))
        assertTrue(out.contains("https://m.example/v/vp9-2160"))
        assertEquals(3, Playlists.variants(out).size)
        // звук и служебные строки на месте
        assertTrue(out.contains("#EXT-X-INDEPENDENT-SEGMENTS"))
        assertTrue(out.contains("TYPE=AUDIO"))
    }

    @Test fun `список только из HDR или только из обычных не трогаем`() {
        val sdr = master.lines().filterNot { it.contains("PQ") || it.endsWith("-hdr") }.joinToString("\n")
        assertEquals(sdr, Playlists.sdrOnly(sdr.encodeToByteArray()).decodeToString())
        val hdr = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"vp09.02.51.10\",RESOLUTION=3840x2160,VIDEO-RANGE=PQ\nhttps://m.example/v/hdr"
        assertEquals(hdr, Playlists.sdrOnly(hdr.encodeToByteArray()).decodeToString())
    }

    // свежий ролик с дубляжом (2026-12-22): у YouTube нет ни списков звука, ни avc1 — только vp09
    private val dubbed = """
        #EXTM3U
        #EXT-X-INDEPENDENT-SEGMENTS
        #EXT-X-MEDIA:URI="https://m.example/a/233-en",TYPE=AUDIO,GROUP-ID="233",LANGUAGE="en-US",NAME="American English - dubbed-auto",DEFAULT=NO,AUTOSELECT=NO
        #EXT-X-MEDIA:URI="https://m.example/a/233-ru",TYPE=AUDIO,GROUP-ID="233",LANGUAGE="ru",NAME="Русский - original",DEFAULT=NO,AUTOSELECT=YES
        #EXT-X-MEDIA:URI="https://m.example/a/234-en",TYPE=AUDIO,GROUP-ID="234",LANGUAGE="en-US",NAME="American English - dubbed-auto",DEFAULT=NO,AUTOSELECT=NO
        #EXT-X-MEDIA:URI="https://m.example/a/234-ru",TYPE=AUDIO,GROUP-ID="234",LANGUAGE="ru",NAME="Русский - original",DEFAULT=NO,AUTOSELECT=YES
        #EXT-X-STREAM-INF:BANDWIDTH=310521,CODECS="avc1.4D4015,mp4a.40.5",RESOLUTION=426x240,FRAME-RATE=25,VIDEO-RANGE=SDR,AUDIO="233",CLOSED-CAPTIONS=NONE
        https://m.example/v/avc1-240
        #EXT-X-STREAM-INF:BANDWIDTH=2403765,CODECS="avc1.4D401F,mp4a.40.2",RESOLUTION=1280x720,FRAME-RATE=25,VIDEO-RANGE=SDR,AUDIO="234",CLOSED-CAPTIONS=NONE
        https://m.example/v/avc1-720
        #EXT-X-STREAM-INF:BANDWIDTH=240696,CODECS="vp09.00.20.08,mp4a.40.5",RESOLUTION=426x240,FRAME-RATE=25,VIDEO-RANGE=SDR,AUDIO="233",CLOSED-CAPTIONS=NONE
        https://m.example/v/vp9-240
        #EXT-X-STREAM-INF:BANDWIDTH=3187199,CODECS="vp09.00.40.08,mp4a.40.2",RESOLUTION=1920x1080,FRAME-RATE=25,VIDEO-RANGE=SDR,AUDIO="234",CLOSED-CAPTIONS=NONE
        https://m.example/v/vp9-1080
    """.trimIndent()

    @Test fun `нет звука и avc1 — остаётся только видео vp09 без ссылок на звук`() {
        val out = Playlists.repair(dubbed, setOf("avc1"), noAudio = true, deadAudio = emptySet())
        assertFalse(out.contains("TYPE=AUDIO"))
        assertFalse(out.contains("AUDIO=\""))
        assertFalse(out.contains("avc1"))
        assertFalse(out.contains("mp4a"))
        val vs = Playlists.variants(out)
        assertEquals(listOf(240, 1080), vs.map { it.height })
        assertEquals(listOf("vp09", "vp09"), vs.map { it.codec })
        assertEquals(listOf<String?>(null, null), vs.map { it.audio })
        assertTrue(out.contains("#EXT-X-STREAM-INF:BANDWIDTH=240696,CODECS=\"vp09.00.20.08\",RESOLUTION=426x240"))
        assertTrue(out.contains("#EXT-X-INDEPENDENT-SEGMENTS"))
    }

    @Test fun `мёртва одна группа звука — варианты переходят на живую`() {
        val out = Playlists.repair(dubbed, emptySet(), noAudio = false, deadAudio = setOf("https://m.example/a/233-ru", "https://m.example/a/233-en"))
        assertFalse(out.contains("GROUP-ID=\"233\""))
        assertTrue(out.contains("https://m.example/a/234-ru"))
        val vs = Playlists.variants(out)
        assertEquals(4, vs.size)
        assertTrue(vs.all { it.audio == "234" })
    }

    @Test fun `мёртвая дорожка тянет за собой всю свою группу — дубляж в ней не остаётся`() {
        val probed = setOf("https://m.example/a/233-ru", "https://m.example/a/234-ru")
        val dead = Playlists.deadGroups(dubbed, probed, setOf("https://m.example/a/233-ru"))
        assertEquals(setOf("https://m.example/a/233-ru", "https://m.example/a/233-en"), dead)
        val out = Playlists.repair(dubbed, emptySet(), noAudio = false, deadAudio = dead)
        assertFalse(out.contains("/a/233-"))
        assertTrue(out.contains("https://m.example/a/234-en"))
        assertTrue(Playlists.variants(out).all { it.audio == "234" })
    }

    @Test fun `всё на месте — список не меняется`() {
        assertEquals(dubbed, Playlists.repair(dubbed, emptySet(), noAudio = false, deadAudio = emptySet()))
    }

    private val media = """
        #EXTM3U
        #EXT-X-VERSION:6
        #EXT-X-PLAYLIST-TYPE:VOD
        #EXT-X-TARGETDURATION:8
        #EXT-X-MAP:URI="https://c.example/init"
        #EXTINF:3.754,
        https://c.example/1
        #EXTINF:3.587,
        https://c.example/2
        #EXTINF:4.087,
        https://c.example/3
        #EXTINF:6.799,
        https://c.example/4
        #EXT-X-ENDLIST
    """.trimIndent()

    @Test fun `место продолжения сдвигается к началу куска`() {
        // 9,0 с лежит в третьем куске (7,341–11,428): начало + 40 мс
        assertEquals(7_381L, Playlists.segmentStartIn(media, 9_000))
        // первый кусок начинается с нуля
        assertEquals(40L, Playlists.segmentStartIn(media, 2_000))
        // уже у самого начала куска — место не двигаем вперёд
        assertEquals(7_350L, Playlists.segmentStartIn(media, 7_350))
        // за концом ролика и в пустом списке — как было
        assertEquals(60_000L, Playlists.segmentStartIn(media, 60_000))
        assertEquals(5_000L, Playlists.segmentStartIn("#EXTM3U", 5_000))
    }
}
