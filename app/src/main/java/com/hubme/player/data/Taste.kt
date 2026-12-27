package com.hubme.player.data

import kotlinx.serialization.Serializable
import java.util.Calendar
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/** один просмотр на этом телефоне: что, чей канал, какая категория YouTube, когда и сколько досмотрено (0…1) */
@Serializable
data class Seen(val id: String, val ch: String? = null, val name: String? = null, val cat: String? = null, val at: Long, val frac: Float = 0f)

/** канал в подборке — добавлен вами (⋮ у ролика → «В подборку») */
@Serializable
data class MixChannel(val id: String, val name: String? = null, val avatar: String? = null)

/**
 * Подборка — что смотреть в своё время: «К еде» — комедийное, утром — свежие новости, на ночь — интересное. Ролики берутся из поиска по словам, с каналов подборки и с каналов, которые вы сами смотрите
 * в эти часы (учится по просмотрам); категории YouTube — чтобы учиться только на подходящем.
 */
@Serializable
data class Mix(
    val id: String,
    val title: String,
    /** часы (0–23), когда подборка к месту; пусто — в любое время */
    val hours: List<Int> = emptyList(),
    /** что искать — шоу, темы */
    val queries: List<String> = emptyList(),
    val channels: List<MixChannel> = emptyList(),
    /** только свежее — за сутки-двое (новости) */
    val fresh: Boolean = false,
    /** категории YouTube (как в yt-dlp: Comedy, News & Politics…), по которым подборка учится сама */
    val cats: List<String> = emptyList(),
    /** сама предлагать себя на «Главной» в свои часы — только если включить */
    val suggest: Boolean = false,
)

/** с чего начать — примеры; всё меняется в настройке подборки */
val DEFAULT_MIXES get() = if (Lang.code == "ru") RU_MIXES else listOf(
    Mix("food", "With a meal", hours = listOf(12, 13, 14, 18, 19, 20), queries = listOf("stand-up comedy", "talk show"), cats = listOf("Comedy", "Entertainment")),
    Mix("morning", "Morning news", hours = listOf(6, 7, 8, 9, 10), queries = listOf("news today"), fresh = true, cats = listOf("News & Politics")),
    Mix("night", "Before sleep", hours = listOf(22, 23, 0, 1, 2), queries = listOf("documentary", "travel"), cats = listOf("Education", "Science & Technology", "Travel & Events", "Film & Animation")),
)
internal val RU_MIXES = listOf(
    Mix("food", "К еде", hours = listOf(12, 13, 14, 18, 19, 20), queries = listOf("Токсики", "Нахальная Катя"), cats = listOf("Comedy", "Entertainment")),
    Mix("morning", "Утро: новости", hours = listOf(6, 7, 8, 9, 10), queries = listOf("новости"), fresh = true, cats = listOf("News & Politics")),
    Mix("night", "На ночь", hours = listOf(22, 23, 0, 1, 2), queries = listOf("GEO", "Топлес"), cats = listOf("Education", "Science & Technology", "Travel & Events", "Film & Animation")),
)

/** откуда ролик-кандидат: лента YouTube, похожие на досмотренное, подписки, поиск подборки, канал подборки */
enum class Src(val base: Float, val span: Float) { Home(1f, 12f), Related(.8f, 6f), Subs(.75f, 10f), Query(.85f, 8f), Channel(.9f, 5f) }

data class Cand(val t: Track, val src: Src, val pos: Int)

/**
 * Вкус — чему учится лента. Только на этом телефоне (в prefs), никуда не отправляется.
 * Сигналы: какие каналы вы досматриваете (а какие бросаете с первых секунд), в какое время суток что смотрите,
 * история аккаунта YouTube (со всех устройств — с какими каналами), «Не интересует» и «Не рекомендовать канал»,
 * и что лента уже показывала, а вы не открыли (такое опускается ниже — лента не застаивается).
 */
class Taste(private val prefs: Prefs?) {
    // prefs = null — только в памяти (тесты)
    private val seen = (prefs?.get<List<Seen>>("taste", emptyList()) ?: emptyList()).toMutableList()
    private val chanCat = (prefs?.get<Map<String, String>>("chanCat", emptyMap()) ?: emptyMap()).toMutableMap()
    private val nope = LinkedHashSet(prefs?.get<List<String>>("nope", emptyList()) ?: emptyList())
    private val blocked = (prefs?.get<Map<String, String>>("blockedCh", emptyMap()) ?: emptyMap()).toMutableMap()
    private val shown = (prefs?.get<Map<String, Int>>("shown", emptyMap()) ?: emptyMap()).toMutableMap()
    private var acct: Map<String, Float> = prefs?.get<Map<String, Float>>("acctCh", emptyMap()) ?: emptyMap()
    private var savedAt = 0L
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var cache: Pair<Long, Map<String, Float>>? = null

    val blockedChannels: Map<String, String> get() = blocked.toMap()
    fun catOf(ch: String?): String? = ch?.let { chanCat[it] }

    // ── запись ──
    fun start(t: Track) {
        val now = System.currentTimeMillis()
        val i = seen.indexOfFirst { it.id == t.id }
        val old = if (i >= 0) seen.removeAt(i) else null
        // тот же ролик снова в течение 6 ч — тот же просмотр; иначе новый (время суток — новое)
        val keep = old?.takeIf { now - it.at < 6 * 3600_000L }
        seen.add(0, Seen(t.id, t.channelId ?: old?.ch, t.channel ?: old?.name, old?.cat ?: t.channelId?.let { chanCat[it] }, keep?.at ?: now, keep?.frac ?: 0f))
        if (old != null && keep == null) seen.add(1, old)
        while (seen.size > 1200) seen.removeAt(seen.lastIndex)
        shown.remove(t.id)
        cache = null
        save(force = true)
    }

    fun progress(id: String, frac: Float, ch: String?, name: String?, cat: String?) {
        val i = seen.indexOfFirst { it.id == id }
        if (i < 0) return
        val s = seen[i]
        if (cat != null && ch != null) chanCat[ch] = cat
        seen[i] = s.copy(frac = maxOf(s.frac, frac.coerceIn(0f, 1f)), ch = s.ch ?: ch, name = s.name ?: name, cat = cat ?: s.cat)
        cache = null
        save()
    }

    fun notInterested(id: String) { nope.add(id); while (nope.size > 3000) nope.remove(nope.first()); cache = null; save(force = true) }
    fun block(ch: String, name: String?) { blocked[ch] = name ?: ""; cache = null; save(force = true) }
    fun unblockAll() { blocked.clear(); save(force = true) }

    /** лента показала верхние ролики — если их так и не откроют, в следующий раз они ниже */
    fun markShown(ids: List<String>) {
        ids.forEach { shown[it] = (shown[it] ?: 0) + 1 }
        if (shown.size > 2000) shown.keys.take(shown.size - 2000).forEach { shown.remove(it) }
        save(force = true)
    }

    /** история аккаунта YouTube (со всех устройств): какие каналы вы смотрите — пока на телефоне своей истории мало */
    fun setAccountHistory(items: List<Track>) {
        val m = HashMap<String, Float>()
        items.forEachIndexed { i, t -> t.channelId?.let { m[it] = (m[it] ?: 0f) + 1f / (1f + i / 40f) } }
        acct = m
        cache = null
        prefs?.put("acctCh", m)
    }

    private fun save(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - savedAt < 30_000) return
        savedAt = now
        val p = prefs ?: return
        // снимок здесь, запись (JSON на 1200 просмотров) — в своём потоке: не на главном, когда ролик начинает играть
        val a = seen.toList(); val b = chanCat.toMap(); val c = nope.toList(); val d = blocked.toMap(); val e = shown.toMap()
        writer.execute { p.put("taste", a); p.put("chanCat", b); p.put("nope", c); p.put("blockedCh", d); p.put("shown", e) }
    }
    fun flush() = save(force = true)

    // ── чтение ──
    /** вес просмотра: досмотрел — да, бросил с первых секунд — скорее нет */
    private fun weight(s: Seen, now: Long): Float {
        val w = when {
            s.frac >= .6f -> 1f
            s.frac >= .3f -> .6f
            s.frac >= .1f -> .25f
            now - s.at > 10 * 60_000L && s.frac < .04f -> -.35f
            else -> 0f
        }
        return w * .5f.pow((now - s.at) / (30f * 86400_000f))
    }

    /** любовь к каналам, 0…1 */
    private fun channels(): Map<String, Float> {
        val now = System.currentTimeMillis()
        cache?.takeIf { now - it.first < 60_000 }?.let { return it.second }
        val m = HashMap<String, Float>()
        seen.forEach { s -> s.ch?.let { m[it] = (m[it] ?: 0f) + weight(s, now) } }
        val am = acct.values.maxOrNull() ?: 0f
        if (am > 0) acct.forEach { (k, v) -> m[k] = (m[k] ?: 0f) + .6f * v / am * 3f }
        val mx = m.values.maxOrNull()?.takeIf { it > 0 } ?: 1f
        val out = m.mapValues { (it.value / mx).coerceIn(-1f, 1f) }
        cache = now to out
        return out
    }

    private val tz = java.util.TimeZone.getDefault()
    /** близость часа просмотра к часу h (по кругу суток), 0…1; без Calendar — это тысячи вызовов на одну сборку ленты */
    private fun near(at: Long, h: Int): Float {
        val day = 86_400_000L
        val x = (((at + tz.getOffset(at)) % day + day) % day) / 3_600_000f
        val d = min(kotlin.math.abs(x - h - .5f), 24f - kotlin.math.abs(x - h - .5f))
        return exp(-(d * d) / (2f * 1.6f * 1.6f))
    }

    /** что вы смотрите в эти часы: канал → вес, категория → вес */
    private fun byHours(hours: List<Int>): Pair<Map<String, Float>, Map<String, Float>> {
        val now = System.currentTimeMillis()
        val ch = HashMap<String, Float>(); val cat = HashMap<String, Float>()
        seen.forEach { s ->
            val w = weight(s, now).takeIf { it > 0 } ?: return@forEach
            val k = hours.maxOfOrNull { near(s.at, it) } ?: 0f
            if (k < .15f) return@forEach
            s.ch?.let { ch[it] = (ch[it] ?: 0f) + w * k }
            (s.cat ?: s.ch?.let { chanCat[it] })?.let { cat[it] = (cat[it] ?: 0f) + w * k }
        }
        fun norm(m: Map<String, Float>) = (m.values.maxOrNull()?.takeIf { it > 0 } ?: 1f).let { mx -> m.mapValues { it.value / mx } }
        return norm(ch) to norm(cat)
    }

    /** каналы, которые вы смотрите в часы подборки (и подходят ей по категории) — подборка учится сама */
    fun learnedChannels(m: Mix, n: Int): List<String> {
        val (ch, _) = byHours(m.hours.ifEmpty { (0..23).toList() })
        val pinned = m.channels.map { it.id }.toSet()
        return ch.entries.asSequence()
            .filter { it.key !in pinned && it.key !in blocked && it.value > .2f }
            .filter { e -> m.cats.isEmpty() || chanCat[e.key]?.let { it in m.cats } ?: false }
            .sortedByDescending { it.value }.take(n).map { it.key }.toList()
    }

    /** что вы недавно досмотрели (в эти часы, если заданы) — от них «похожие» */
    fun seeds(n: Int, hours: List<Int>? = null): List<String> {
        val now = System.currentTimeMillis()
        return seen.asSequence().filter { it.frac >= .45f && it.ch !in blocked }
            .filter { s -> hours.isNullOrEmpty() || hours.any { near(s.at, it) > .5f } }
            .filter { now - it.at < 21 * 86400_000L }
            .distinctBy { it.ch }.take(n).map { it.id }.toList()
    }

    /** уже смотрел (история аккаунта, начатое где угодно) — задаёт Repo */
    var seenCheck: (Track) -> Boolean = { false }

    /**
     * Пересматриваемое — музыка (категория Music, «… - Topic», VEVO): её из ленты как просмотренную не убираем.
     */
    fun rewatchable(t: Track): Boolean =
        t.channelId?.let { chanCat[it] } == "Music" || t.channel?.let { it.endsWith(" - Topic") || it.contains("VEVO", ignoreCase = true) } == true

    fun isOut(t: Track, watched: Map<String, Long>): Boolean =
        t.id in nope || t.channelId?.let { it in blocked } == true || (t.duration != null && t.duration < 61) ||
            (!rewatchable(t) && (watched[t.id] != null || (t.pct ?: 0) >= 90 || bouncedRecently(t.id) || seenCheck(t)))

    private fun bouncedRecently(id: String): Boolean {
        val s = seen.firstOrNull { it.id == id } ?: return false
        val now = System.currentTimeMillis()
        return s.frac < .04f && now - s.at in 10 * 60_000L..3 * 86400_000L
    }

    /**
     * Порядок ленты. Очки ролика: место у источника (YouTube знает много — его порядок важен), любовь к каналу,
     * совпадение с тем, что вы смотрите в это время суток, свежесть, подписка; минус — уже показан и не открыт.
     * Потом разнообразие: второй ролик того же канала — заметно ниже, третий — ещё ниже.
     */
    fun rank(cands: List<Cand>, watched: Map<String, Long>, mix: Mix? = null, subs: Set<String> = emptySet(), limit: Int = 120): List<Track> {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val love = channels()
        val (hCh, hCat) = byHours(mix?.hours?.ifEmpty { null } ?: listOf(hour))
        val pinned = mix?.channels?.map { it.id }?.toSet().orEmpty()
        data class S(val t: Track, var score: Float, val ch: String)
        val by = LinkedHashMap<String, S>()
        for (c in cands) {
            val t = c.t
            if (t.live && c.src != Src.Subs) continue
            if (isOut(t, watched)) continue
            val base = c.src.base / (1f + c.pos / c.src.span)
            val prev = by[t.id]
            if (prev != null) { prev.score += base * .35f; continue } // ролик из нескольких источников — подтверждение
            val ch = t.channelId ?: t.channel ?: t.id
            var s = base
            s += .8f * (love[ch] ?: 0f)
            s += (if (mix != null) 1f else .6f) * (hCh[ch] ?: 0f)
            val cat = chanCat[ch]
            if (cat != null) s += .4f * (hCat[cat] ?: 0f)
            if (mix != null && cat != null && mix.cats.isNotEmpty()) s += if (cat in mix.cats) .5f else -.4f
            if (ch in pinned) s += .7f
            if (ch in subs) s += .2f
            val age = ageHours(t.published)
            s += when {
                mix?.fresh == true -> when { age == null -> 0f; age <= 24 -> 1f; age <= 48 -> .5f; age <= 96 -> -.3f; else -> -2f }
                age == null -> 0f
                age <= 24 -> .35f
                age <= 72 -> .15f
                age > 24 * 365 * 3 -> -.15f
                else -> 0f
            }
            if (mix?.fresh == true && age != null && age > 24 * 7) continue
            s *= .78f.pow(shown[t.id] ?: 0)
            by[t.id] = S(t, s, ch)
        }
        // исследование: каналы, которых вы ещё не смотрели (не в подписках), — кандидаты на каждое 10-е место
        val explore = by.values.filter { (love[it.ch] ?: 0f) <= 0f && it.ch !in subs && it.ch !in pinned }.sortedByDescending { it.score }.map { it.t.id }.toMutableList()
        // разнообразие: жадно берём лучший с учётом того, сколько уже взяли с его канала
        val pool = by.values.toMutableList()
        val per = HashMap<String, Int>()
        val out = ArrayList<Track>()
        while (pool.isNotEmpty() && out.size < limit) {
            var bi = 0; var bv = Float.NEGATIVE_INFINITY
            for (i in pool.indices) { val v = pool[i].score * .55f.pow(per[pool[i].ch] ?: 0); if (v > bv) { bv = v; bi = i } }
            val p = pool.removeAt(bi)
            per[p.ch] = (per[p.ch] ?: 0) + 1
            out += p.t
        }
        if (love.isEmpty() || explore.isEmpty()) return out
        val res = LinkedHashMap<String, Track>()
        val byId = out.associateBy { it.id }
        for (t in out) {
            if (res.size % 10 == 9) explore.firstOrNull { it !in res }?.let { id -> byId[id]?.let { res[id] = it } }
            if (t.id !in res) res[t.id] = t
        }
        return res.values.toList()
    }

    companion object {
        private val AGE = Regex("(\\d+)\\s*(сек|мин|час|дн|день|дня|нед|мес|год|лет|second|minute|hour|day|week|month|year|(?:mo|min|s|m|h|d|w|y)\\b)", RegexOption.IGNORE_CASE)
        /** «3 часа назад», «1mo ago», «2 недели назад», «Трансляция закончилась 5 дней назад» → часы */
        fun ageHours(s: String?): Float? {
            val m = AGE.find(s ?: return null) ?: return null
            val n = m.groupValues[1].toFloatOrNull() ?: return null
            val u = m.groupValues[2].lowercase()
            return n * when {
                u.startsWith("сек") || u.startsWith("s") -> 1f / 3600
                u.startsWith("мес") || u.startsWith("mo") -> 24f * 30
                u.startsWith("мин") || u.startsWith("m") -> 1f / 60
                u.startsWith("час") || u.startsWith("h") -> 1f
                u.startsWith("д") || u.startsWith("d") -> 24f
                u.startsWith("нед") || u.startsWith("w") -> 24f * 7
                else -> 24f * 365
            }
        }

        /** подборка «сейчас»: включено «предлагать» и час попадает в её часы */
        fun current(mixes: List<Mix>, hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Mix? = mixes.firstOrNull { it.suggest && hour in it.hours }
    }
}
