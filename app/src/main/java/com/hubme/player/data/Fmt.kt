package com.hubme.player.data

/** Числа и время на языке приложения: «1,2 млн просмотров» или «1.2M views», «12:04». */
object Fmt {
    /** тысячи, миллионы, миллиарды — как их сокращает сам YouTube; первая буква — неразрывный пробел перед словом */
    private val UNITS = mapOf(
        "ru" to listOf(1e9 to "\u00a0млрд", 1e6 to "\u00a0млн", 1e3 to "\u00a0тыс."),
        "uk" to listOf(1e9 to "\u00a0млрд", 1e6 to "\u00a0млн", 1e3 to "\u00a0тис."),
        "kk" to listOf(1e9 to "\u00a0млрд", 1e6 to "\u00a0млн", 1e3 to "\u00a0мың"),
        "uz" to listOf(1e9 to "\u00a0mlrd", 1e6 to "\u00a0mln", 1e3 to "\u00a0ming"),
        "de" to listOf(1e9 to "\u00a0Mrd.", 1e6 to "\u00a0Mio.", 1e3 to "\u00a0Tsd."),
        "fr" to listOf(1e9 to "\u00a0Md", 1e6 to "\u00a0M", 1e3 to "\u00a0k"),
        "es" to listOf(1e9 to "\u00a0MRD", 1e6 to "\u00a0M", 1e3 to "\u00a0K"),
        "it" to listOf(1e9 to "\u00a0Mld", 1e6 to "\u00a0Mln", 1e3 to "\u00a0K"),
        "pl" to listOf(1e9 to "\u00a0mld", 1e6 to "\u00a0mln", 1e3 to "\u00a0tys."),
        "pt" to listOf(1e9 to "\u00a0bi", 1e6 to "\u00a0mi", 1e3 to "\u00a0mil"),
        "tr" to listOf(1e9 to "\u00a0Mr", 1e6 to "\u00a0Mn", 1e3 to "\u00a0B"),
        "id" to listOf(1e9 to "\u00a0M", 1e6 to "\u00a0jt", 1e3 to "\u00a0rb"),
        "vi" to listOf(1e9 to "\u00a0T", 1e6 to "\u00a0Tr", 1e3 to "\u00a0N"),
        "hi" to listOf(1e9 to "\u00a0अ॰", 1e7 to "\u00a0क॰", 1e5 to "\u00a0लाख", 1e3 to "\u00a0हज़ार"),
        "ja" to listOf(1e8 to "億", 1e4 to "万"), "ko" to listOf(1e8 to "억", 1e4 to "만", 1e3 to "천"),
    )
    private val EN = listOf(1e9 to "B", 1e6 to "M", 1e3 to "K")
    private val DOT = setOf("en", "hi", "ja", "ko")

    /** формы слова в словаре: одна (японский, турецкий), две (английский) или три (русский, украинский, польский) */
    fun plural(n: Long, one: String, few: String, many: String): String {
        val f = if (Lang.code == "ru") listOf(one, few, many) else Lang.find("$one|$few|$many")?.split('|') ?: listOf(one, few, many)
        val k = n % 10
        val h = n % 100
        return when {
            f.size == 1 -> f[0]
            f.size == 2 -> if (n == 1L || n == 0L && Lang.code in setOf("fr", "pt", "hi")) f[0] else f[1]
            if (Lang.code == "pl") n == 1L else k == 1L && h != 11L -> f[0]
            k in 2..4 && (h < 12 || h > 14) -> f[1]
            else -> f[2]
        }
    }

    /** дробь — как пишут на языке приложения: 1.5 или 1,5 */
    fun point(s: String) = if (Lang.code in DOT) s else s.replace('.', ',')
    private fun f(x: Double) = if (x < 10) "%.1f".format(java.util.Locale.ROOT, x).removeSuffix(".0").let(::point) else Math.round(x).toString()

    fun short(n: Long): String = (UNITS[Lang.code] ?: EN).firstOrNull { n >= it.first }?.let { f(n / it.first) + it.second } ?: n.toString()

    fun views(n: Long): String {
        val w = plural(n, "просмотр", "просмотра", "просмотров")
        // слово одно на все числа — и место у него своё: «조회수 52회», «52回視聴»
        return if (n >= 1_000 || Lang.code != "ru" && Lang.find("просмотр|просмотра|просмотров")?.contains('|') == false) tr("{0} просмотров", short(n)) else "$n $w"
    }

    fun clock(sec: Double): String {
        val s = if (sec.isFinite() && sec > 0) sec.toLong() else 0L
        val h = s / 3600
        val m = (s % 3600) / 60
        val x = s % 60
        return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, x) else "%d:%02d".format(java.util.Locale.ROOT, m, x)
    }

    fun clockMs(ms: Long) = clock(ms / 1000.0)

    /** «12 роликов»; где число стоит внутри («동영상 12개»), его место в словаре отмечает # */
    fun count(n: Long, word: String) = if ('#' in word) word.replace("#", "$n") else "$n $word"

    fun videos(n: Int) = count(n.toLong(), plural(n.toLong(), "ролик", "ролика", "роликов"))
}
