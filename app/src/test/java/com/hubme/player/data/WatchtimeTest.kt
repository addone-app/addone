package com.hubme.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchtimeTest {
    @Test fun sts() {
        assertEquals(20774, Watchtime.parseSts("""...,"STS":20774,"rtl":false..."""))
        assertNull(Watchtime.parseSts("<html>нет</html>"))
    }

    /** свои параметры заменяют прежние; чужой адрес или не https — null (cookies туда не шлём) */
    @Test fun query() {
        val u = Watchtime.withQuery("https://s.youtube.com/api/stats/watchtime?ns=yt&el=embedded&cpn=OLD&docid=abc", listOf("cpn" to "NEW", "el" to "detailpage", "cmt" to "31.000"))!!
        assertTrue(u, u.contains("cpn=NEW") && !u.contains("cpn=OLD") && u.contains("el=detailpage") && !u.contains("el=embedded") && u.contains("cmt=31.000") && u.contains("docid=abc"))
        assertNull(Watchtime.withQuery("https://evil.example.com/api/stats/watchtime?x=1", listOf("cpn" to "A")))
        assertNull(Watchtime.withQuery("http://s.youtube.com/api/stats/watchtime", listOf("cpn" to "A")))
        assertNull(Watchtime.withQuery("https://youtube.com.evil.com/x", listOf("cpn" to "A")))
    }
}
