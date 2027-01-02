package com.hubme.player.player

import android.content.Context
import com.hubme.player.Graph
import com.hubme.player.data.AirAuthor
import com.hubme.player.data.AirChannel
import com.hubme.player.data.AirList
import com.hubme.player.data.AirMode
import com.hubme.player.data.AirPlan
import com.hubme.player.data.Clip
import com.hubme.player.data.FeedKey
import com.hubme.player.data.J
import com.hubme.player.data.Lang
import com.hubme.player.data.Programme
import com.hubme.player.data.Track
import com.hubme.player.data.YtError
import com.hubme.player.data.tr
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/** что показывает телевизор прямо сейчас: канал, его номер и передача (от эфира можно и отстать) */
data class OnAir(val ch: AirChannel, val n: Int, val p: Programme)

/** список роликов канала; [stamp] — на какой день (у новостей — час) он составлен */
class AirPool(val stamp: String, val clips: List<Clip>)

data class AirState(
    /** включённый канал и предыдущий */
    val key: String = "", val prev: String? = null,
    /** спрятанные человеком, показанные вопреки языку и добавленные им самим */
    val hidden: Set<String> = emptySet(), val shown: Set<String> = emptySet(), val own: List<AirChannel> = emptyList(),
    val pools: Map<String, AirPool> = emptyMap(), val errs: Map<String, String> = emptyMap(),
    /** не открылись — на их месте другие */
    val bad: Set<String> = emptySet(),
    /** переключаемся: новая картинка ещё не пошла; прежняя пока на экране, темнее */
    val tuning: Boolean = false,
    /** на экране есть изображение, пусть и прежнего канала */
    val picture: Boolean = false,
    /** когда переключили: номер и название на экране — ещё несколько секунд */
    val zapAt: Long = 0L,
    /** набранные на пульте цифры */
    val digits: String = "",
)

/**
 * Телевизор: каналы, что на них идёт и переключение. Саму передачу играет [Engine] — тот же плеер, что и обычные ролики;
 * то, что человек смотрел до этого, отложено, его очередь остаётся. В историю YouTube и в «где остановились» эфир не пишется.
 */
class Air(private val ctx: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs get() = Graph.prefs
    private val e get() = Graph.engine

    @Serializable private data class Saved(val key: String = "", val prev: String? = null, val hidden: Set<String> = emptySet(), val shown: Set<String> = emptySet(), val own: List<AirChannel> = emptyList())
    private val _s = MutableStateFlow(prefs.get("air", Saved()).let { AirState(it.key, it.prev, it.hidden, it.shown, it.own) })
    val state: StateFlow<AirState> = _s.asStateFlow()
    private val s get() = _s.value
    private fun save() = prefs.put("air", Saved(s.key, s.prev, s.hidden, s.shown, s.own))

    // ── каналы ──
    private val all: List<AirChannel> by lazy { AirList.parse(ctx.assets.open("air.json").bufferedReader().use { it.readText() }) }
    /** каналы на русском — тем, у кого телефон или приложение на русском (или на языке, где русский обычно знают) */
    private fun russian(): Boolean {
        val l = android.content.res.Resources.getSystem().configuration.locales
        return Lang.code in setOf("ru", "kk", "uk", "uz") || (0 until l.size()).any { l[it].language == "ru" }
    }
    /** весь список: и спрятанные */
    fun every(): List<AirChannel> = AirList.order(all, System.currentTimeMillis()).filter { it.key != "mine" || !Graph.account.incognito } + s.own
    fun visible(c: AirChannel, st: AirState = s): Boolean = c.key !in st.hidden && (!c.ru || c.key in st.shown || russian()) && (c.key != "mine" || knows())
    /** «Моё» собирается из подписок и просмотренного: у того, кто ещё ничего не смотрел и не вошёл, этого канала нет */
    private fun knows() = Graph.account.loggedIn || Graph.repo.history.value.isNotEmpty()
    /** каналы, которые есть у человека, по порядку: место в списке и есть номер */
    fun channels(st: AirState = s): List<AirChannel> = every().filter { visible(it, st) }
    fun channel(key: String): AirChannel? = all.firstOrNull { it.key == key } ?: s.own.firstOrNull { it.key == key }

    // ── ролики каналов ──
    private val dir by lazy { File(ctx.filesDir, "air").apply { mkdirs() } }
    @Serializable private data class Disk(val stamp: String, val items: List<Clip>)
    private fun cached(id: String): Disk? = try { J.decodeFromString(Disk.serializer(), File(dir, "$id.json").readText()) } catch (_: Exception) { null }
    private fun keep(id: String, d: Disk) { try { File(dir, "$id.json").writeText(J.encodeToString(Disk.serializer(), d)) } catch (_: Exception) { } }
    /** одновременных запросов к YouTube — не больше четырёх: каналов на экране много, а сеть и батарея одни */
    private val gate = Semaphore(4)
    private suspend fun list(id: String): List<Clip> = gate.withPermit {
        Graph.api.airList(id, if (russian()) "ru" else "en").mapNotNull { t ->
            val d = t.duration?.toInt() ?: return@mapNotNull null // длины нет — трансляция или анонс премьеры
            if (t.live || d <= 0 || t.title.isBlank()) null else Clip(t.id, t.title.trim(), dur = d, age = AirPlan.ageHours(t.published))
        }
    }
    /**
     * Ролики автора: два готовых списка YouTube — «новые» (UULF…) и «популярные» (UULP…); в них только обычные ролики, без
     * Shorts и трансляций, сразу с длиной. Лежат на диске до конца дня (у новостей — часа): программа в течение дня не меняется.
     */
    private suspend fun author(id: String, stamp: String): List<Clip> = withContext(Dispatchers.IO) {
        val old = cached(id)
        if (old?.stamp == stamp) return@withContext old.items
        var whole = true
        suspend fun part(x: String) = try { list(x) } catch (c: CancellationException) { throw c } catch (_: Exception) { whole = false; emptyList() }
        val items = LinkedHashMap<String, Clip>()
        if (id.startsWith("PL")) part(id).forEach { items.putIfAbsent(it.id, it) } else {
            val (new, top) = listOf("UULF", "UULP").map { async { part(it + id.drop(2)) } }.awaitAll()
            new.forEach { items.putIfAbsent(it.id, it) }
            top.forEach { items[it.id] = (items[it.id] ?: it).copy(top = true) }
        }
        val l = items.values.toList()
        // не ответил ни один список — играем по вчерашним; ответила половина — на диск не пишем, спросим ещё раз
        if (l.isEmpty()) old?.items.orEmpty() else l.also { if (whole) keep(id, Disk(stamp, l)) }
    }
    private suspend fun theirs(ch: AirChannel, stamp: String): List<Clip> = withContext(Dispatchers.IO) {
        val ru = russian()
        val got = ch.authors.filter { !it.ru || ru }.map { a -> async { author(a.id, stamp).map { it.copy(by = a.name) } } }.awaitAll().flatten().distinctBy { it.id }
        val only = ch.only?.toRegex(RegexOption.IGNORE_CASE); val skip = ch.skip?.toRegex(RegexOption.IGNORE_CASE)
        val fit = got.filter { !SHORTS.containsMatchIn(it.title) && (only == null || only.containsMatchIn(it.title)) && skip?.containsMatchIn(it.title) != true }
        val l = if (fit.size >= 10) fit else got
        val ids = l.mapTo(HashSet()) { it.id }
        // отобранное поштучно идёт как есть, сверх того, что нашлось у авторов
        l + ch.picks.filter { it.id !in ids }
    }
    /** «Моё»: подписки и рекомендации; без входа — то, что приложение подобрало само */
    private suspend fun mine(stamp: String): List<Clip> {
        withContext(Dispatchers.IO) { cached("mine") }?.takeIf { it.stamp == stamp && it.items.isNotEmpty() }?.let { return it.items }
        val subs = if (Graph.account.loggedIn) Graph.repo.feedItems(FeedKey.Subs) else emptyList()
        fun clip(t: Track, top: Boolean) = if (t.live || t.duration == null) null else Clip(t.id, t.title, t.channel.orEmpty(), t.duration.toInt(), if (top) null else 100, top)
        val l = (subs.mapNotNull { clip(it, false) } + Graph.repo.feedItems(FeedKey.Rec).mapNotNull { clip(it, true) }).distinctBy { it.id }
        if (l.isNotEmpty()) withContext(Dispatchers.IO) { keep("mine", Disk(stamp, l)) }
        return l
    }
    /** просмотренное в эфир по возможности не ставим; берём то, что видели до начала дня: иначе программа менялась бы на глазах */
    private fun seenBefore(t: Long): Set<String> = (e.state.value.watched.entries + prefs.get<Map<String, Long>>("airSeen", emptyMap()).entries).filter { it.value < t }.mapTo(HashSet()) { it.key }
    private fun markSeen(id: String) {
        if (Graph.account.incognito) return
        val m = LinkedHashMap(prefs.get<Map<String, Long>>("airSeen", emptyMap()))
        if (m.putIfAbsent(id, System.currentTimeMillis()) != null) return
        while (m.size > 1500) m.remove(m.keys.first())
        prefs.put("airSeen", m)
    }

    private val flight = HashMap<String, Deferred<Unit>>()
    /** список роликов канала на сегодня (у новостей — на этот час) и программа по нему */
    fun ensure(ch: AirChannel): Deferred<Unit>? {
        val now = System.currentTimeMillis()
        val stamp = AirPlan.blockAt(ch.mode, now).key
        if (s.pools[ch.key]?.stamp == stamp) return null
        flight[ch.key]?.let { return it }
        return scope.async {
            try {
                val raw = if (ch.key == "mine") mine(stamp) else theirs(ch, stamp)
                if (raw.isEmpty()) throw YtError(if (e.online) tr("Сейчас показывать нечего") else tr("Нет сети"))
                val seen = seenBefore(AirPlan.blockAt(AirMode.mix, now).from)
                val pool = AirPool(stamp, raw.map { if (it.id in seen) it.copy(seen = true) else it })
                withContext(Dispatchers.Default) { AirPlan.blocks(ch.mode, now, now + 25 * 3600_000L).forEach { planOf(ch, pool, it) } }
                _s.update { it.copy(pools = it.pools + (ch.key to pool), errs = it.errs - ch.key) }
            } catch (c: CancellationException) { throw c } catch (x: Exception) {
                _s.update { it.copy(errs = it.errs + (ch.key to ((x as? YtError)?.message ?: tr("Не загрузилось — проверьте связь.")))) }
            } finally { flight.remove(ch.key) }
            Unit
        }.also { if (it.isActive) flight[ch.key] = it }
    }

    // ── программа ──
    private val built = ConcurrentHashMap<String, List<Programme>>()
    private fun planOf(ch: AirChannel, pool: AirPool, b: com.hubme.player.data.Block): List<Programme> {
        if (built.size > 600) built.clear()
        return built.getOrPut("${ch.key}|${pool.stamp}|${b.key}") { AirPlan.build(pool.clips, ch.mode, b, ch.key) }
    }
    /** передачи канала на промежутке; составленное запоминается */
    fun guide(ch: AirChannel, from: Long, to: Long, st: AirState = s): List<Programme> {
        val pool = st.pools[ch.key] ?: return emptyList()
        return AirPlan.repair(AirPlan.blocks(ch.mode, from, to).flatMap { planOf(ch, pool, it) }, st.bad, pool.clips).filter { it.end > from && it.at < to }
    }
    fun now(ch: AirChannel, t: Long = System.currentTimeMillis(), st: AirState = s): Programme? = AirPlan.onAir(guide(ch, t, t + 1, st), t)
    fun next(ch: AirChannel, p: Programme): Programme? = AirPlan.after(guide(ch, p.at, p.at + 30 * 3600_000L), p)

    // ── переключение ──
    private var job: Job? = null
    private var dir1 = 1
    private var fails = 0
    private var waits = 0
    private var flipping = false
    private var warmed = ""
    private fun num(key: String) = channels().indexOfFirst { it.key == key } + 1
    private fun start(ch: AirChannel, p: Programme, at: Double) {
        warmed = ""
        e.airPlay(Track(id = p.id, title = p.title, channel = p.by, duration = p.dur.toDouble()), at, OnAir(ch, num(ch.key), p))
    }
    /** включить канал: прежняя картинка остаётся на экране, темнее, пока её не сменит новая */
    fun tune(key: String, flip: Boolean = false) {
        val ch = channel(key) ?: return
        fails = 0; waits = 0; flipping = flip
        _s.update { it.copy(key = key, prev = if (it.key != key) it.key.ifEmpty { null } else it.prev, tuning = true, zapAt = System.currentTimeMillis(), digits = "") }
        save()
        job?.cancel()
        val ready = now(ch)
        // программы ещё нет — на экране уже новый канал, что на нём, узнаем через секунду
        e.airTune(OnAir(ch, num(key), ready ?: Programme("", "", "", 0, 0, 0)))
        job = scope.launch {
            // каналы листают подряд — ролик на каждый не разбираем
            if (ready == null || !e.ready(ready.id)) delay(280)
            ensure(ch)?.await()
            val t = System.currentTimeMillis()
            val p = now(ch, t)
            if (p != null) start(ch, p, AirPlan.offset(p, t)) else e.airFail(s.errs[key] ?: tr("Сейчас показывать нечего"))
        }
    }
    fun zap(d: Int) {
        val l = channels(); if (l.isEmpty()) return
        dir1 = if (d < 0) -1 else 1
        tune(l[Math.floorMod(l.indexOfFirst { it.key == s.key }.coerceAtLeast(0) + dir1, l.size)].key, flip = true)
    }
    /** прежний канал — как «возврат» на пульте */
    fun back() { s.prev?.takeIf { k -> channels().any { it.key == k } }?.let { tune(it) } }
    private var dialJob: Job? = null
    /** цифра с пульта: одна или две — номер канала */
    fun digit(c: Char) {
        val l = channels()
        val (buf, done) = AirPlan.dial(s.digits, c, l.size)
        _s.update { it.copy(digits = buf) }
        dialJob?.cancel()
        if (buf.isEmpty()) return
        dialJob = scope.launch {
            if (!done) delay(1300)
            _s.update { it.copy(digits = "") }
            val ch = l.getOrNull(buf.toInt() - 1)
            if (ch != null) tune(ch.key) else e.flash(tr("Канала {0} нет, всего их {1}", buf, l.size))
        }
    }
    /** передачу — сначала; эфир уходит вперёд, вернуться к нему можно в любой момент */
    fun restart() { e.seekTo(0); e.play() }
    /** вернуться в эфир */
    fun goLive() {
        val a = e.state.value.air ?: return
        val t = System.currentTimeMillis()
        val p = now(a.ch, t) ?: return
        if (p.at == a.p.at && p.id == a.p.id && e.state.value.stream != null) { e.seekTo((AirPlan.offset(p, t) * 1000).toLong()); e.play() } else start(a.ch, p, AirPlan.offset(p, t))
    }
    /** смотрите не то, что идёт сейчас: отстали или включили передачу, до которой эфир ещё не дошёл */
    fun offAir(a: OnAir, posMs: Long, t: Long = System.currentTimeMillis()) = a.p.dur > 0 && (a.p.at > t + 1000 || a.p.end <= t || ((t - a.p.at) / 1000.0).let { it <= a.p.dur - 15 && kotlin.math.abs(it - posMs / 1000.0) >= 45 })
    /** передачу включённого канала — с начала, прошедшую или будущую; та, что сейчас в эфире, — с того же места, что у всех */
    fun watch(ch: AirChannel, p: Programme) {
        val t = System.currentTimeMillis()
        job?.cancel(); fails = 0; flipping = false
        _s.update { it.copy(key = ch.key, tuning = true) }; save()
        start(ch, p, if (p.at <= t && t < p.end) AirPlan.offset(p, t) else 0.0)
    }
    /** эту передачу — обычным роликом, с того же места: с описанием, комментариями и похожими */
    fun openVideo() {
        val a = e.state.value.air ?: return
        if (a.p.id.isEmpty()) return
        e.add(listOf(Track(id = a.p.id, title = a.p.title, channel = a.p.by, duration = a.p.dur.toDouble(), start = e.positionMs() / 1000.0)), "play")
    }
    /** телевизор выключили или открыли обычный ролик */
    fun stopped() { job?.cancel(); dialJob?.cancel(); _s.update { it.copy(tuning = false, picture = false, digits = "") } }

    /** передача кончилась — следующая */
    fun advance() {
        val a = e.state.value.air ?: return
        markSeen(a.p.id)
        job?.cancel()
        job = scope.launch {
            // у новостей мог начаться новый час — программу берём уже новую, но долго её не ждём
            withTimeoutOrNull(4000) { ensure(a.ch)?.await() }
            val p = next(a.ch, a.p) ?: now(a.ch)
            if (p != null) start(a.ch, p, 0.0)
        }
    }
    /** ролик не открылся — на его месте другой. Подряд не открылись четыре, или YouTube просит подождать — дело не в роликах */
    fun dead(why: String, net: Boolean = false) {
        val a = e.state.value.air ?: return
        e.trace("тв: ${a.p.id} не открылся — ${why.take(80)}")
        // оборвалась связь, а не передача: ждём и продолжаем её же с того же места, до пяти минут. Раньше её сменяла другая,
        // а после четырёх обрывов подряд канал вставал совсем
        if (net && a.p.id.isNotEmpty() && waits < 12) {
            waits++
            val at = e.positionMs() / 1000.0
            e.airWait()
            job?.cancel()
            job = scope.launch { delay(10_000); if (e.state.value.air?.p == a.p) start(a.ch, a.p, at) }
            return
        }
        val stop = why == tr("YouTube просит подтвердить, что вы не робот. Попробуйте позже") || ++fails >= 4
        if (stop || a.p.id.isEmpty()) { _s.update { st -> st.copy(tuning = false, bad = if (fails >= 4) st.bad - st.bad.toList().takeLast(3).toSet() else st.bad) }; e.airFail(why); return }
        _s.update { it.copy(bad = LinkedHashSet(it.bad) + a.p.id) }
        val t = System.currentTimeMillis()
        val x = guide(a.ch, a.p.at, a.p.end).firstOrNull { it.at == a.p.at }
        if (x != null && x.id != a.p.id) start(a.ch, x, AirPlan.offset(x, t)) else { _s.update { it.copy(tuning = false) }; e.airFail(why) }
    }
    /** картинка пошла */
    fun picture() { if (e.state.value.air == null) return; fails = 0; waits = 0; if (s.tuning || !s.picture) _s.update { it.copy(tuning = false, picture = true, zapAt = if (it.tuning) System.currentTimeMillis() else it.zapAt) } }
    /** раз в секунду, пока идёт передача: следующая и соседний канал — заранее */
    fun tick(posMs: Long, durMs: Long) {
        val a = e.state.value.air ?: return
        if (a.p.id.isEmpty() || e.state.value.busy) return
        val rem = (if (durMs > 0) durMs else a.p.dur * 1000L) - posMs
        if (rem in 1..90_000 && !e.state.value.sleepEnd) next(a.ch, a.p)?.let { e.prefetch(it.id) }
        // соседний канал в ту же сторону — готов до нажатия; в мобильной сети — нет: это трафик на то, чего могут и не включить
        if (warmed != a.p.id && posMs > 0 && System.currentTimeMillis() - s.zapAt > 1500 && !e.state.value.onCell) {
            warmed = a.p.id
            val l = channels(); val i = l.indexOfFirst { it.key == a.ch.key }
            if (i >= 0 && l.size > 1) scope.launch {
                val c = l[Math.floorMod(i + dir1, l.size)]
                ensure(c)?.await()
                if (e.state.value.air?.ch?.key == a.ch.key && !s.tuning) now(c)?.let { e.prefetch(it.id) }
            }
        }
    }

    // ── свои каналы и скрытые ──
    fun setVisible(c: AirChannel, on: Boolean) {
        _s.update { st -> if (on) st.copy(hidden = st.hidden - c.key, shown = if (c.ru) st.shown + c.key else st.shown) else st.copy(hidden = st.hidden + c.key, shown = st.shown - c.key) }
        save()
        if (!on && s.key == c.key && e.state.value.air != null) zap(1)
    }
    fun hasOwn(id: String) = s.own.any { it.key == "own-$id" }
    /** автор YouTube — своим каналом телевизора */
    fun addOwn(id: String, name: String, avatar: String?) {
        val ch = AirChannel("own-$id", name, "me", AirMode.mix, listOf(AirAuthor(id, name)), logo = avatar, icon = "tv", own = true)
        _s.update { it.copy(own = it.own.filter { c -> c.key != ch.key } + ch, hidden = it.hidden - ch.key) }; save()
        ensure(ch)
    }
    fun removeOwn(key: String) {
        if (s.key == key && e.state.value.air != null) zap(1)
        _s.update { it.copy(own = it.own.filter { c -> c.key != key }, hidden = it.hidden - key, prev = it.prev?.takeIf { p -> p != key }) }; save()
    }
    // «| BBC Earth»: перевод названия на YouTube сломан, само название пропало — в программе такому не место
    private companion object { val SHORTS = Regex("#shorts?\\b|^\\s*\\|", RegexOption.IGNORE_CASE) }
}
