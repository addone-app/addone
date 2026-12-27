package com.hubme.player.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StoryboardTest {
    /** лист 3×3 кадра на 9 с: кадр — 1 с; второй лист — дальше */
    @Test fun frameAt() {
        val sb = Storyboard(320, 180, 3, 3, listOf("a" to 9.0, "b" to 9.0))
        assertEquals(Triple("a", 0, 0), sb.at(0.0))
        assertEquals(Triple("a", 1, 1), sb.at(4.5))
        assertEquals(Triple("a", 2, 2), sb.at(8.9))
        assertEquals(Triple("b", 0, 0), sb.at(9.2))
        assertEquals(Triple("b", 2, 2), sb.at(40.0))
    }
}
