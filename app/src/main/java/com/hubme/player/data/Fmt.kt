package com.hubme.player.data

/** Числа и время на языке приложения: «1,2 млн просмотров» или «1.2M views», «12:04». */
object Fmt {
    fun plural(n: Long, one: String, few: String, many: String): String {
        if (Lang.code != "ru") { // словарь: "ролик|ролика|роликов" → "video|videos"
            val forms = Lang.find("$one|$few|$many")?.split('|')
            if (forms != null) return if (n == 1L) forms.first() else forms.last()
        }
        val k = n % 10
        val h = n % 100
        return if (k == 1L && h != 11L) one else if (k in 2..4 && (h < 12 || h > 14)) few else many
    }

    private fun f(x: Double) = if (x < 10) "%.1f".format(x).replace(',', '.').replace(".0", "").let { if (Lang.code == "ru") it.replace('.', ',') else it } else Math.round(x).toString()

    fun short(n: Long): String = when {
        n >= 1_000_000_000 -> tr("{0} млрд", f(n / 1e9))
        n >= 1_000_000 -> tr("{0} млн", f(n / 1e6))
        n >= 1_000 -> tr("{0} тыс.", f(n / 1e3))
        else -> n.toString()
    }

    fun views(n: Long): String = when {
        n >= 1_000 -> tr("{0} просмотров", short(n))
        else -> "$n ${plural(n, "просмотр", "просмотра", "просмотров")}"
    }

    fun clock(sec: Double): String {
        val s = if (sec.isFinite() && sec > 0) sec.toLong() else 0L
        val h = s / 3600
        val m = (s % 3600) / 60
        val x = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, x) else "%d:%02d".format(m, x)
    }

    fun clockMs(ms: Long) = clock(ms / 1000.0)

    fun videos(n: Int) = "$n ${plural(n.toLong(), "ролик", "ролика", "роликов")}"
}
