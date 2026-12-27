package com.hubme.player.data

import com.hubme.player.ui.hoursLabel
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteTest {
    private fun t(id: String, ch: String, dur: Double = 600.0, published: String? = null) = Track(id = id.padEnd(11, 'x'), title = id, channel = ch, channelId = "UC$ch", duration = dur, published = published)

    @Test fun ageHours() {
        assertEquals(3f, Taste.ageHours("3 часа назад")!!, .01f)
        assertEquals(336f, Taste.ageHours("2 недели назад")!!, .01f)
        assertEquals(120f, Taste.ageHours("Трансляция закончилась 5 дней назад")!!, .01f)
        assertEquals(8760f, Taste.ageHours("1 year ago")!!, .01f)
        assertEquals(.5f, Taste.ageHours("30 минут назад")!!, .01f)
        assertEquals(720f, Taste.ageHours("1mo ago")!!, .01f); assertEquals(18 * 8760f, Taste.ageHours("18y ago")!!, 1f)
        assertEquals(5f, Taste.ageHours("5h ago")!!, .01f); assertEquals(.5f, Taste.ageHours("30m ago")!!, .01f); assertEquals(504f, Taste.ageHours("3w ago")!!, .01f)
        assertEquals(48f, Taste.ageHours("Streamed 2 days ago")!!, .01f); assertEquals(720f, Taste.ageHours("1 месяц назад")!!, .01f)
        assertNull(Taste.ageHours(null))
        assertNull(Taste.ageHours("Премьера"))
    }

    @Test fun hours() {
        assertEquals("12–15, 18–21", hoursLabel(listOf(12, 13, 14, 18, 19, 20)))
        assertEquals("22–3", hoursLabel(listOf(22, 23, 0, 1, 2)))
        assertEquals("в любое время", hoursLabel(emptyList()))
        assertEquals("весь день", hoursLabel((0..23).toList()))
    }

    /** один канал не забивает ленту: ролик другого канала поднимается в первые три */
    @Test fun diversity() {
        val c = (0 until 5).map { Cand(t("a$it", "A"), Src.Home, it) } + Cand(t("b0", "B"), Src.Home, 5)
        val r = Taste(null).rank(c, emptyMap())
        assertTrue(r.take(3).any { it.channel == "B" })
        assertEquals(6, r.size)
    }

    /** досмотренное, отвергнутое, канал «не рекомендовать», короткое и прямой эфир — не показываем */
    @Test fun filters() {
        val ts = Taste(null)
        val c = listOf(t("ok", "A"), t("seen", "A"), t("nope", "B"), t("blk", "C"), t("short", "D", dur = 40.0), t("pct", "E").copy(pct = 95), t("live", "F").copy(live = true))
        ts.notInterested(c[2].id)
        ts.block("UCC", "C")
        val r = ts.rank(c.mapIndexed { i, x -> Cand(x, Src.Home, i) }, mapOf(c[1].id to 1L))
        assertEquals(listOf(c[0].id), r.map { it.id })
    }

    /** музыку пересматривают: досмотренный клип из ленты не убираем */
    @Test fun musicStays() {
        val ts = Taste(null)
        val m = t("clip", "M")
        ts.start(m)
        ts.progress(m.id, 1f, "UCM", "M", "Music")
        val r = ts.rank(listOf(Cand(m, Src.Home, 0), Cand(t("other", "X"), Src.Home, 1)), mapOf(m.id to 1L))
        assertTrue(r.any { it.id == m.id })
        assertTrue(ts.rewatchable(Track(id = "x".repeat(11), channel = "Artist - Topic")))
    }

    /** свежая подборка (новости): старое не попадает, новое — выше */
    @Test fun freshMix() {
        val m = Mix("n", "Утро", fresh = true)
        val c = listOf(Cand(t("old", "A", published = "2 недели назад"), Src.Query, 0), Cand(t("new", "B", published = "3 часа назад"), Src.Query, 5), Cand(t("mid", "C", published = "2 дня назад"), Src.Query, 1))
        val r = Taste(null).rank(c, emptyMap(), m)
        assertEquals(listOf("new", "mid"), r.map { it.title })
    }

    /** то, что лента уже показывала, а вы не открыли, — ниже */
    @Test fun shownSinks() {
        val ts = Taste(null)
        val a = t("a", "A"); val b = t("b", "B")
        val c = listOf(Cand(a, Src.Home, 0), Cand(b, Src.Home, 1))
        assertEquals(a.id, ts.rank(c, emptyMap()).first().id)
        repeat(3) { ts.markShown(listOf(a.id)) }
        assertEquals(b.id, ts.rank(c, emptyMap()).first().id)
    }

    @Test fun feedback() {
        val v = J.parseToJsonElement("""{"menu":{"menuRenderer":{"items":[
            {"menuServiceItemRenderer":{"text":{"runs":[{"text":"Не интересует"}]},"serviceEndpoint":{"feedbackEndpoint":{"feedbackToken":"T1"}}}},
            {"menuServiceItemRenderer":{"text":{"runs":[{"text":"Не рекомендовать видео с этого канала"}]},"serviceEndpoint":{"feedbackEndpoint":{"feedbackToken":"T2"}}}},
            {"menuServiceItemRenderer":{"text":{"runs":[{"text":"Добавить в очередь"}]},"serviceEndpoint":{"signalServiceEndpoint":{}}}}]}}}""") as JsonObject
        assertEquals(Feedback("T1", "T2"), feedbackTokens(v))
        val w = J.parseToJsonElement("""{"x":{"listItemViewModel":{"title":{"content":"Not interested"},"rendererContext":{"commandContext":{"onTap":{"innertubeCommand":{"feedbackEndpoint":{"feedbackToken":"N"}}}}}}}}""") as JsonObject
        assertEquals(Feedback("N"), feedbackTokens(w))
        assertFalse(feedbackTokens(J.parseToJsonElement("{}") as JsonObject).nope != null)
        // ролик в истории аккаунта: «Удалить из истории просмотра»
        val hv = J.parseToJsonElement("""{"menu":{"menuRenderer":{"topLevelButtons":[{"buttonRenderer":{"accessibilityData":{},"accessibility":{"label":"Удалить из истории просмотра"},"serviceEndpoint":{"feedbackEndpoint":{"feedbackToken":"H"}}}}]}}}""") as JsonObject
        assertEquals("H", feedbackTokens(hv).unhist)
    }

    /** кнопки страницы истории: «Очистить всю историю», «Приостановить» */
    @Test fun historyActions() {
        val j = J.parseToJsonElement("""{"secondaryContents":{"browseFeedActionsRenderer":{"contents":[
            {"buttonRenderer":{"text":{"runs":[{"text":"Очистить всю историю просмотра"}]},"navigationEndpoint":{"confirmDialogEndpoint":{"content":{"confirmDialogRenderer":{"confirmButton":{"buttonRenderer":{"serviceEndpoint":{"feedbackEndpoint":{"feedbackToken":"C"}}}}}}}}}},
            {"buttonViewModel":{"title":"Приостановить сохранение истории","onTap":{"innertubeCommand":{"feedbackEndpoint":{"feedbackToken":"P"}}}}}
        ]}}}""")
        assertEquals(mapOf("clear" to "C", "pause" to "P"), parseHistoryActions(j))
    }
}
