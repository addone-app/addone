package com.hubme.player.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Словарь полон: каждая фраза из кода переведена, подстановки на месте, лишнего нет. */
class LangTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val en by lazy { Lang.parse(File(main, "assets/lang/en.json").readText()) }
    private val cyr = Regex("[а-яё]", RegexOption.IGNORE_CASE)
    private fun unescape(s: String) = Regex("""\\u([0-9A-Fa-f]{4})""").replace(s) { it.groupValues[1].toInt(16).toChar().toString() }.replace("\\\"", "\"").replace("\\n", "\n")
    private val keys by lazy {
        File(main, "java").walk().filter { it.extension == "kt" && it.name != "Lang.kt" }.flatMap { f ->
            val s = f.readText()
            Regex("""\btrn?\("((?:[^"\\]|\\.)*)"""").findAll(s).map { unescape(it.groupValues[1]) } +
                Regex("""plural\([^"\n]*"([^"]*)"\s*,\s*"([^"]*)"\s*,\s*"([^"]*)"\)""").findAll(s).map { it.groupValues.drop(1).joinToString("|") }
        }.filter { cyr.containsMatchIn(it) }.toSet()
    }
    @After fun back() = Lang.use("ru", emptyMap())

    @Test fun everyPhraseIsTranslated() { assertTrue(keys.size > 500); assertEquals(emptySet<String>(), keys - en.keys) }
    @Test fun nothingExtra() = assertEquals(emptySet<String>(), en.keys - keys)
    @Test fun placeholdersMatch() {
        val ph = Regex("""\{\d\}""")
        en.forEach { (k, v) -> assertEquals(k, ph.findAll(k).map { it.value }.sorted().toList(), ph.findAll(v).map { it.value }.sorted().toList()); assertTrue(v, !cyr.containsMatchIn(v) && v.isNotBlank()) }
    }
    /** на экранах не осталось русских слов мимо словаря (журнал и разбор ответов YouTube — не экран) */
    @Test fun noBareRussianOnScreens() {
        val bare = File(main, "java/com/hubme/player/ui").listFiles()!!.filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l ->
                val code = l.replace(Regex("""(?<!:)//.*"""), "").replace(Regex("""\btrn?\("(?:[^"\\]|\\.)*""""), "").replace(Regex("""plural\([^)]*\)[^)]*\)"""), "")
                    .replace(Regex("""contains\("[^"]*""""), "")
                if (Regex(""""[^"]*[а-яё][^"]*"""", RegexOption.IGNORE_CASE).containsMatchIn(code) && !code.contains("trace(") && !code.contains("Journal.log(") && !code.trim().startsWith("*")) "${f.name}:${i + 1} ${code.trim().take(90)}" else null
            }
        }
        assertEquals("", bare.joinToString("\n"))
    }
    @Test fun numbersInEnglish() {
        Lang.use("en", en)
        assertEquals("1.2M views", Fmt.views(1_200_000)); assertEquals("1 view", Fmt.views(1)); assertEquals("21 videos", Fmt.videos(21))
        assertEquals("199M views", shortViews("199,454,464 views")); assertEquals("1.2M views", shortViews("1.2M views"))
        assertEquals("Ad skipped · 1:10", tr("Реклама пропущена · {0}", "1:10"))
    }
    @Test fun numbersInRussian() { assertEquals("1,2 млн просмотров", Fmt.views(1_200_000)); assertEquals("21 ролик", Fmt.videos(21)); assertEquals("199 млн просмотров", shortViews("199 454 464 просмотра")) }
    @Test fun phoneLanguage() { assertEquals("ru", Lang.of("ru")); assertEquals("ru", Lang.of("uz")); assertEquals("en", Lang.of("en")); assertEquals("en", Lang.of("de")) }
}
