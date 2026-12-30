package com.hubme.player.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min

/**
 * Сетка вещания телевизора. Чистая логика без сети и экрана — её проверяет AirPlanTest.
 *
 * Как у настоящего канала: эфир — это программа на день, одна для всех, кто включил. Она составляется из роликов канала
 * по времени суток (утром короткое и новое, днём средней длины, вечером главное и длинное, ночью длинное и спокойное) и
 * зависит только от списка роликов и дня. Поэтому включить канал — значит попасть на середину передачи, а не начать её.
 * Та же логика — в aDDone для Mac (src/tv/schedule.ts): при одинаковых роликах телефон и компьютер показывают одно и то же.
 */
@Serializable
data class Clip(
    val id: String, val title: String, val by: String = "", /** секунд */ val dur: Int,
    /** часов назад вышел */ val age: Int? = null, /** из популярных у автора */ val top: Boolean = false, /** уже видели */ val seen: Boolean = false,
)
/** передача: ролик на своём месте в эфире; [end] — начало следующей */
data class Programme(val id: String, val title: String, val by: String, val dur: Int, val at: Long, val end: Long, val isNew: Boolean = false)

/** mix — обычный канал; fresh — новости (каждый час заново, сначала самое свежее); long — длинное весь день; movie — кино;
 *  gala — праздничный: большие концерты и шоу, между ними несколько песен */
enum class AirMode { mix, fresh, long, movie, gala }

/** кусок эфира, который составляется за раз: у новостей — час, у остальных — день */
data class Block(val key: String, val from: Long, val to: Long)

object AirPlan {
    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    /** телевизионный день начинается в пять утра: ночной эфир относится ко вчерашнему дню */
    private const val DAY_START = 5
    /** главная передача вечера начинается около восьми, как в телевизоре */
    private const val PRIME = 20

    private fun local(t: Long): ZonedDateTime = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
    private fun ms(d: ZonedDateTime) = d.toInstant().toEpochMilli()
    private fun two(n: Int) = n.toString().padStart(2, '0')
    private fun dayKey(d: ZonedDateTime) = "${d.year}-${two(d.monthValue)}-${two(d.dayOfMonth)}"
    private fun clock(d: ZonedDateTime, h: Int) = d.withHour(h).withMinute(0).withSecond(0).withNano(0)

    fun blockAt(mode: AirMode, t: Long): Block {
        var d = local(t)
        if (mode == AirMode.fresh) { d = d.withMinute(0).withSecond(0).withNano(0); return Block("${dayKey(d)}T${two(d.hour)}", ms(d), ms(d) + HOUR) }
        if (d.hour < DAY_START) d = d.minusDays(1)
        d = clock(d, DAY_START)
        return Block(dayKey(d), ms(d), ms(d.plusDays(1)))
    }
    /** куски эфира, которыми закрывается промежуток */
    fun blocks(mode: AirMode, from: Long, to: Long): List<Block> {
        val out = ArrayList<Block>()
        var t = from
        while (t < to) { val b = blockAt(mode, t); out += b; t = b.to }
        return out
    }

    /** случайность, одинаковая у одинаковой строки: программа не меняется, сколько её ни считай */
    internal class Seeded(s: String) {
        private var h = 2166136261L.toInt()
        init { for (c in s) { h = h xor c.code; h *= 16777619 } }
        fun next(): Double {
            h += 0x6d2b79f5
            var t = (h xor (h ushr 15)) * (1 or h)
            t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
            return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0
        }
    }

    private fun sum(l: List<Clip>) = l.sumOf { it.dur.toLong() }
    /** что из списка годится каналу. Мало — правила ослабляются: лучше повтор и чужая длина, чем пустой экран */
    fun suitable(pool: List<Clip>, mode: AirMode): List<Clip> {
        fun List<Clip>.dur(lo: Double, hi: Int) = filter { it.dur >= lo * 60 && it.dur <= hi * 60 }
        fun enough(l: List<Clip>, h: Int) = l.size >= 3 && sum(l) >= h * 3600L
        val all = pool.dur(0.6, 240)
        if (mode == AirMode.fresh) {
            val short = all.dur(0.6, 25)
            for (h in listOf(24, 48, 96, 336)) { val l = short.filter { it.age != null && it.age <= h }; if (enough(l, 1)) return l }
            return short.ifEmpty { all }
        }
        if (mode == AirMode.gala) return all
        val l = when (mode) { AirMode.long -> all.dur(20.0, 240); AirMode.movie -> all.dur(20.0, 210); else -> all.dur(0.6, 100) }
        return if (enough(l, 3)) l else all
    }

    private class Part(val to: Int, val lo: Int, val hi: Int, val top: Boolean = false, val fresh: Boolean = false)
    // часы — от начала телевизионного дня в сторону роста: 23–29 — это с одиннадцати вечера до пяти утра
    private val PARTS = mapOf(
        AirMode.mix to listOf(Part(10, 2, 15, fresh = true), Part(18, 7, 35), Part(23, 18, 80, top = true), Part(29, 22, 100)),
        AirMode.long to listOf(Part(18, 25, 90), Part(23, 45, 180, top = true), Part(29, 60, 240)),
        AirMode.movie to listOf(Part(18, 60, 150), Part(23, 80, 200, top = true), Part(29, 60, 200)),
        AirMode.fresh to listOf(Part(29, 1, 10, fresh = true)),
        AirMode.gala to listOf(Part(12, 25, 90), Part(18, 45, 150), Part(23, 75, 215, top = true), Part(29, 60, 215)),
    )
    /** праздничный канал: песни между большими передачами и сколько их подряд */
    private val SONG = Part(29, 2, 8, top = true)
    private const val SONGS = 4
    private fun partAt(mode: AirMode, t: Long): Part { val h = local(t).hour; val x = if (h < DAY_START) h + 24 else h; val l = PARTS.getValue(mode); return l.firstOrNull { x < it.to } ?: l.last() }

    /** эфир на один кусок: передачи встык, от начала до конца */
    fun build(pool: List<Clip>, mode: AirMode, block: Block, seed: String): List<Programme> {
        val clips = suitable(pool, mode)
        val out = ArrayList<Programme>()
        if (clips.isEmpty()) return out
        class Was(val n: Int, val at: Long)
        val rnd = Seeded("$seed|${block.key}")
        val used = HashMap<String, Was>()
        val authors = clips.mapTo(HashSet()) { it.by }.size
        val newest = max(1, clips.maxOf { it.age ?: 0 })
        // новости: самое свежее — каждый час, остальное — по кругу раз в три часа, иначе каждый час шёл бы один и тот же выпуск
        val turns = if (mode == AirMode.fresh && sum(clips) > 4 * 3600) 3 else 1
        val turn = Math.floorMod(block.from / HOUR, turns)
        val heads = clips.sortedBy { it.age ?: newest }.take(4).mapTo(HashSet()) { it.id }
        val later = if (turns > 1) clips.filter { it.id !in heads && floor(Seeded(it.id).next() * turns).toInt() != turn }.mapTo(HashSet()) { it.id } else emptySet()
        val prime = ms(clock(local(block.from), PRIME))
        fun big(dur: Int) = dur > SONG.hi * 60
        var t = block.from
        while (t < block.to) {
            val last = out.lastOrNull()
            // граница, к которой хочется подойти ровно: конец часа у новостей, восемь вечера у остальных
            val mark = if (mode == AirMode.fresh) block.to else if (prime > t) prime else block.to
            val rem = (mark - t) / 1000.0
            // праздничный канал: после большой передачи — несколько песен; ими же добираем время до восьми, если концерт уже не
            // влезает; в восемь — сразу концерт
            val curtain = abs(t - prime - 5 * MIN) < 10 * MIN && out.none { big(it.dur) && it.at >= prime - 5 * MIN }
            val songs = mode == AirMode.gala && !curtain && (out.takeLast(SONGS).any { big(it.dur) } || clips.none { big(it.dur) && it.dur <= rem + 90 && it.id !in used })
            val part = if (songs) SONG else partAt(mode, t)
            var best: Clip? = null
            var top = Double.NEGATIVE_INFINITY
            for (c in clips) {
                val m = c.dur / 60.0
                val was = used[c.id]
                var s = rnd.next() * (if (mode == AirMode.fresh) 0.5 else 1.2)
                if (m >= part.lo && m <= part.hi) s += 1.3 else s -= min(2.5, abs(log2(m / (if (m < part.lo) part.lo else part.hi))))
                if (part.top && c.top) s += 0.7
                if (c.age != null && c.age <= 24 * 7) s += if (part.fresh) 0.6 else 0.3
                if (mode == AirMode.fresh) s += 1.4 * (1 - (c.age ?: newest).toDouble() / newest)
                if (c.id in later) s -= 4.0
                if (c.seen) s -= 1.6
                if (authors > 1 && last?.by == c.by) s -= 0.8
                if (was != null) s -= 3 * was.n + (if (t - was.at < 3 * HOUR) 100 else 0)
                if (c.dur > rem + 90) s -= min(2.5, (c.dur - rem) / 600) // залезет за границу
                else if (rem - c.dur < 45) s += 1.2 // встаёт ровно до неё
                // песня вместо концерта и концерт вместо песни — только если больше нечего
                if (mode == AirMode.gala && (songs == big(c.dur) || (!songs && c.dur > rem + 90))) s -= 6.0
                if (s > top) { top = s; best = c }
            }
            val c = best!!
            val end = min(block.to, t + c.dur * 1000L)
            // хвостик короче минуты отдельной передачей не делаем
            val e = if (block.to - end < MIN) block.to else end
            out += Programme(c.id, c.title, c.by, c.dur, t, e, c.age != null && c.age <= 48)
            used[c.id] = Was((used[c.id]?.n ?: 0) + 1, t)
            t = e
        }
        return out
    }

    /** ролик не открылся (закрыт, удалён) — на его место в сетке встаёт другой, время остальных не сдвигается */
    fun repair(list: List<Programme>, bad: Set<String>, pool: List<Clip>): List<Programme> {
        if (bad.isEmpty() || list.none { it.id in bad }) return list
        val busy = list.mapTo(HashSet()) { it.id }
        return list.map { p ->
            if (p.id !in bad) return@map p
            val len = (p.end - p.at) / 1000.0
            val c = pool.filter { it.id !in bad && it.id !in busy && it.dur >= 36 }.minByOrNull { if (it.dur >= len) it.dur - len else (len - it.dur) * 3 } ?: return@map p
            busy += c.id
            Programme(c.id, c.title, c.by, c.dur, p.at, p.end)
        }
    }

    /** что идёт сейчас */
    fun onAir(list: List<Programme>, t: Long): Programme? = list.firstOrNull { it.at <= t && t < it.end }
    /** что идёт после этой передачи (программу новостей за это время могли составить заново — ищем по времени) */
    fun after(list: List<Programme>, p: Programme): Programme? = list.firstOrNull { it.at > p.at }
    /** с какой секунды смотреть, если включить сейчас; замена короче места в сетке — сначала */
    fun offset(p: Programme, t: Long): Double { val s = (t - p.at) / 1000.0; return if (s < 3 || s > p.dur - 15) 0.0 else s }
    /** на сколько секунд отстаёте от эфира */
    fun lag(p: Programme, pos: Double, t: Long): Double = max(0.0, (t - p.at) / 1000.0 - pos)
    fun hm(t: Long): String { val d = local(t); return "${two(d.hour)}:${two(d.minute)}" }
    /** набор номера с пульта: ждать вторую цифру или номер уже полный */
    fun dial(buf: String, d: Char, count: Int): Pair<String, Boolean> {
        val s = (buf + d).trimStart('0').takeLast(3)
        return s to (s.isNotEmpty() && (s.toInt() * 10 > count || s.length >= count.toString().length))
    }

    private val AGO = Regex("(\\d+)?\\s*(\\p{L}+)[^\\d]*(назад|ago)", RegexOption.IGNORE_CASE)
    /** «3 дня назад», «2 hours ago» → часов: по этому новости отличаем от вчерашних, а новинки помечаем */
    fun ageHours(s: String?): Int? {
        val m = AGO.find(s ?: return null) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: 1
        val w = m.groupValues[2].lowercase()
        val h = when {
            w.startsWith("сек") || w.startsWith("мин") || w.startsWith("sec") || w.startsWith("min") -> 0
            w.startsWith("час") || w.startsWith("hour") -> 1
            w.startsWith("дн") || w.startsWith("ден") || w.startsWith("day") -> 24
            w.startsWith("нед") || w.startsWith("week") -> 168
            w.startsWith("мес") || w.startsWith("month") -> 730
            w.startsWith("год") || w.startsWith("лет") || w.startsWith("year") -> 8760
            else -> return null
        }
        return n * h
    }
}
