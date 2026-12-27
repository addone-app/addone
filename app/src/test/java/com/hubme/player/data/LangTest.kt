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
    /** все словари приложения: русский — язык самого кода, у остальных по файлу */
    private val all by lazy { Lang.ALL.map { it.first }.filter { it != "ru" }.associateWith { l -> File(main, "assets/lang/$l.json").let { f -> assertTrue("нет словаря $l", f.isFile); Lang.parse(f.readText()) } } }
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

    @Test fun everyPhraseIsTranslated() { assertTrue(keys.size > 500); all.forEach { (l, d) -> assertEquals(l, emptySet<String>(), keys - d.keys) } }
    @Test fun nothingExtra() = all.forEach { (l, d) -> assertEquals(l, emptySet<String>(), d.keys - keys) }
    @Test fun placeholdersMatch() {
        val ph = Regex("""\{\d\}""")
        all.forEach { (l, d) -> d.forEach { (k, v) ->
            assertEquals("$l: $k", ph.findAll(k).map { it.value }.sorted().toList(), ph.findAll(v).map { it.value }.sorted().toList())
            assertTrue("$l: $k → $v", v.isNotBlank() && (l == "uk" || l == "kk" || !cyr.containsMatchIn(v)))
        } }
    }
    /** форм слова после числа — сколько нужно языку: одна, две или три */
    @Test fun pluralFormsMatch() {
        val one = setOf("uz", "kk", "tr", "id", "vi", "ja", "ko"); val three = setOf("uk", "pl")
        all.forEach { (l, d) -> d.filterKeys { it.count { c -> c == '|' } == 2 }.forEach { (k, v) -> assertEquals("$l: $k → $v", if (l in one) 1 else if (l in three) 3 else 2, v.split('|').size) } }
    }
    /** язык есть в списке → он есть и в настройках телефона, и в ресурсах */
    @Test fun everywhereTheSameLanguages() {
        val cfg = Regex("""android:name="(\w+)"""").findAll(File(main, "res/xml/locales_config.xml").readText()).map { it.groupValues[1] }.toSet()
        assertEquals(Lang.ALL.map { it.first }.toSet(), cfg)
        Lang.ALL.map { it.first }.filter { it != "en" }.forEach { l -> assertTrue("нет values-$l", File(main, "res/values-${if (l == "id") "in" else l}/strings.xml").isFile) }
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
    @Test fun numbersInRussian() { assertEquals("1,2\u00a0млн просмотров", Fmt.views(1_200_000)); assertEquals("21 ролик", Fmt.videos(21)); assertEquals("199\u00a0млн просмотров", shortViews("199 454 464 просмотра")) }
    @Test fun phoneLanguage() { listOf("ru" to "ru", "uz" to "uz", "de" to "de", "in" to "id", "ky" to "ru", "sv" to "en", "zh" to "en").forEach { (phone, app) -> assertEquals(phone, app, Lang.of(phone)) } }
    @Test fun viewsInOtherLanguages() {
        fun v(l: String, s: String) = Lang.use(l, all.getValue(l)).let { shortViews(s) }
        assertEquals("조회수 62억회", v("ko", "조회수 6,185,205,762회")); assertEquals("62億回視聴", v("ja", "6,185,205,762回視聴"))
        assertEquals("16\u00a0Mio. Aufrufe", v("de", "16.302.097 Aufrufe")); assertEquals("3\u00a0603 tomoshabin", v("uz", "3\u00a0603 tomoshabin"))
    }
}
