package com.hubme.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Разметка рекламы внутри роликов: вид ответа — как у SponsorBlock 2026-12-27 (по началу шифра приходят и чужие ролики). */
class SponsorTest {
    private fun seg(a: Double, b: Double, votes: Int = 0, cat: String = "sponsor", dur: Double = 600.0, locked: Int = 0, type: String = "skip") =
        """{"category":"$cat","actionType":"$type","segment":[$a,$b],"UUID":"x","videoDuration":$dur,"locked":$locked,"votes":$votes,"description":""}"""
    private fun body(vararg v: Pair<String, List<String>>) = v.joinToString(",", "[", "]") { (id, s) -> """{"videoID":"$id","segments":${s.joinToString(",", "[", "]")}}""" }

    @Test fun onlyThisVideo() {
        val b = body("aaaaaaaaaaa" to listOf(seg(1.0, 50.0)), "bbbbbbbbbbb" to listOf(seg(238.4, 330.0)))
        assertEquals(listOf(Ad(238_400, 330_000)), Sponsor.parse(b, "bbbbbbbbbbb", 600.0))
        assertTrue(Sponsor.parse(b, "ccccccccccc", 600.0).isEmpty())
        assertTrue(Sponsor.parse("[]", "ccccccccccc", null).isEmpty())
    }

    @Test fun dropsBadMarks() {
        // отклонено зрителями · своё, а не реклама · другая длина ролика (перемонтирован) · короче 2 с · другое действие
        val b = body("v" to listOf(seg(10.0, 20.0, votes = -1), seg(30.0, 40.0, cat = "selfpromo"), seg(50.0, 60.0, dur = 700.0), seg(70.0, 71.0), seg(80.0, 90.0, type = "mute")))
        assertTrue(Sponsor.parse(b, "v", 600.0).isEmpty())
        // проверено модератором, хоть и с минусом; длина не указана — тоже годится
        assertEquals(2, Sponsor.parse(body("v" to listOf(seg(10.0, 20.0, votes = -1, locked = 1), seg(50.0, 60.0, dur = 0.0))), "v", 600.0).size)
    }

    @Test fun mergesOverlaps() {
        val b = body("v" to listOf(seg(320.0, 334.0), seg(238.0, 330.0), seg(334.5, 340.0), seg(400.0, 420.0)))
        assertEquals(listOf(Ad(238_000, 340_000), Ad(400_000, 420_000)), Sponsor.parse(b, "v", 600.0))
    }

    /** сам номер ролика наружу не уходит — только 4 знака шифра */
    @Test fun urlHidesVideo() {
        val u = Sponsor.url("dQw4w9WgXcQ")
        assertFalse(u.contains("dQw4w9WgXcQ"))
        assertTrue(u, Regex("https://sponsor\\.ajay\\.app/api/skipSegments/[0-9a-f]{4}\\?categories=.*").matches(u))
    }
}
