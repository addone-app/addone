package com.hubme.player.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Когда бросать тяжёлый кусок и что брать вместо него (1.16). */
class SlowNetTest {
    private val r = listOf(18_767_000, 9_454_000, 3_187_000, 2_096_000, 1_065_000, 668_000, 240_000, 145_000)
    private fun mb(x: Double) = (x * 1_000_000).toLong()
    private fun low(cur: Int, ahead: Long, loaded: Long, ms: Long, mbps: Double) = SlowNet.lower(r, cur, 5_000, ahead, loaded, ms, mb(mbps))

    @Test fun `после перемотки 4K на 4 Мбит — сразу качество, которое успевает`() {
        assertEquals(1_065_000, low(18_767_000, 0, 600_000, 1_300, 4.0))
    }
    @Test fun `на 10 Мбит — 720p`() { assertEquals(2_096_000, low(18_767_000, 0, 1_500_000, 1_300, 10.0)) }
    @Test fun `запас большой — качество почти не падает`() { assertEquals(9_454_000, low(18_767_000, 12_000, 600_000, 1_300, 6.0)) }
    @Test fun `кусок успевает — не трогаем`() {
        assertNull(low(18_767_000, 0, 3_000_000, 1_300, 80.0))
        assertNull(low(18_767_000, 20_000, 1_000_000, 2_000, 8.0))
    }
    @Test fun `сеть быстрее битрейта — играет по мере загрузки, не трогаем`() {
        assertNull(low(3_187_000, 0, 300_000, 1_300, 4.2))
        // перемотка на 4 с внутрь куска: до места просмотра ещё долго — берём легче
        assertEquals(1_065_000, SlowNet.lower(r, 3_187_000, 5_000, -4_000, 100_000, 1_300, mb(3.6)))
        // уже почти дошло — ждём
        assertNull(SlowNet.lower(r, 3_187_000, 5_000, -4_000, 1_400_000, 3_000, mb(3.6)))
    }
    @Test fun `почти докачан — не бросаем`() { assertNull(low(18_767_000, 0, 11_000_000, 9_000, 6.0)) }
    @Test fun `первую секунду не судим`() { assertNull(low(18_767_000, 0, 10_000, 900, 0.1)) }
    @Test fun `легче некуда — ждём`() { assertNull(low(145_000, 0, 0, 10_000, 0.02)) }
    @Test fun `сеть совсем плохая — самое лёгкое`() { assertEquals(145_000, low(3_187_000, 0, 5_000, 2_000, 0.1)) }
    @Test fun `сервер молчит — это не медленная сеть - ждём запасное подключение, потом 480p, а не 144p`() {
        assertNull(low(9_454_000, 0, 0, 5_000, 0.0))
        assertNull(SlowNet.silent(r, 9_454_000, 0, 3_000))
        assertEquals(1_065_000, SlowNet.silent(r, 9_454_000, 0, 5_600))
        assertEquals(145_000, SlowNet.silent(r, 240_000, 0, 5_600))
        assertNull(SlowNet.silent(r, 9_454_000, 9_000, 5_600))
        assertNull(SlowNet.silent(r, 145_000, 0, 9_000))
    }
    @Test fun `скорость — по свежим байтам этого куска`() {
        val n = SlowNet()
        for (t in 0L until 5_000 step 100) n.add(500_000, 100_000 + t)          // быстро: 40 Мбит/с
        for (t in 0L until 2_000 step 100) n.add(12_500, 105_000 + t)           // потом 1 Мбит/с
        val v = n.bps(105_000, 107_000)
        assertTrue("$v", v in 900_000..1_100_000)
        assertEquals(0L, n.bps(107_000, 107_100))
        assertEquals(0L, n.bps(120_000, 125_000))
    }
}
