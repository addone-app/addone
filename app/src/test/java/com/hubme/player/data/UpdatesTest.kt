package com.hubme.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val sha = "A".repeat(64)
    private fun body(extra: String = "") = """{"code":21,"name":"1.20","url":"https://x/a.apk","sha256":"$sha","size":100,"notes":["Раз","Два"]$extra}"""

    @Test fun `читает выпуск`() {
        val r = Updates.parse(body(), 35)!!
        assertEquals(21, r.code); assertEquals("1.20", r.name); assertEquals(listOf("Раз", "Два"), r.notes); assertEquals(100L, r.size); assertEquals(sha.lowercase(), r.sha256)
    }
    @Test fun `что нового — на языке приложения`() {
        val r = Updates.parse(body(""","notesEn":["One"]"""), 35)!!
        try { assertEquals(listOf("Раз", "Два"), r.news); Lang.use("en", emptyMap()); assertEquals(listOf("One"), r.news); assertEquals(emptyList<String>(), Updates.parse(body(), 35)!!.news) } finally { Lang.use("ru", emptyMap()) }
    }
    @Test fun `новее только больший номер`() {
        val r = Updates.parse(body(), 35)
        assertTrue(Updates.newer(r, 20)); assertFalse(Updates.newer(r, 21)); assertFalse(Updates.newer(r, 22)); assertFalse(Updates.newer(null, 1))
    }
    @Test fun `не для этого Android`() { assertNull(Updates.parse(body(""","minSdk":36"""), 35)); assertEquals(21, Updates.parse(body(""","minSdk":31"""), 35)?.code) }
    @Test fun `32-битному телевизору — его файл`() {
        val tv = body(""","apk32":{"url":"https://x/tv.apk","sha256":"${"B".repeat(64)}","size":200}""")
        val r = Updates.parse(tv, 35, only32 = true)!!
        assertEquals("https://x/tv.apk", r.url); assertEquals("b".repeat(64), r.sha256); assertEquals(200L, r.size); assertEquals(21, r.code)
        assertEquals("https://x/a.apk", Updates.parse(tv, 35, only32 = false)?.url)
        assertNull("для него сборки нет", Updates.parse(body(), 35, only32 = true))
    }
    @Test fun `мусор и неполный файл`() {
        assertNull(Updates.parse("")); assertNull(Updates.parse("<html>404</html>")); assertNull(Updates.parse("[]")); assertNull(Updates.parse("""{"code":21,"name":"1.20","url":"https://x"}"""))
        assertNull(Updates.parse(body().replace(sha, "abc")))
    }

    /** новые ролики: днём каждые 15 минут, ночью, в энергосбережении и с дайджестом — раз в час */
    @Test fun notifPace() {
        assertTrue(NotifCenter.due(15, night = false, saver = false, digest = false)); assertTrue(!NotifCenter.due(2, false, false, false))
        for ((n, s, d) in listOf(Triple(true, false, false), Triple(false, true, false), Triple(false, false, true))) { assertTrue(!NotifCenter.due(45, n, s, d)); assertTrue(NotifCenter.due(60, n, s, d)) }
        assertTrue("часы перевели назад", NotifCenter.due(-30, true, true, true))
    }

    @Test fun `плашка «обновлено» — только после обновления`() {
        assertTrue(Updates.upgraded(28, 29, over = true))
        assertTrue("с версии, которая себя не записывала", Updates.upgraded(0, 29, over = true))
        assertFalse("свежая установка", Updates.upgraded(0, 29, over = false))
        assertFalse("вернули прежнюю", Updates.upgraded(30, 29, over = true))
    }
}
