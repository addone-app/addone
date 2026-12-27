package com.hubme.player.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Списки потоков HLS — заранее и сразу все нужные («видео долго грузятся»).
 * manifest.googlevideo.com отвечает на каждый список ~1 с, а плеер берёт их по очереди: общий → видео → звук.
 * Как только ролик разобран, качаем общий список и параллельно — видео нужного качества и звук по умолчанию;
 * плеер получает их из памяти. Сами куски видео идут с googlevideo.com напрямую.
 */
object Playlists {
    /** once — отдать плееру один раз (прямой эфир: его списки меняются каждые несколько секунд) */
    private class Cell(val at: Long, val d: CompletableDeferred<ByteArray?>, val once: Boolean)
    /** вариант видео из общего списка: высота, пик потока (бит/с), семейство кодека («vp09», «avc1»), HDR ли, адрес, группа звука */
    class Variant(val height: Int, val bandwidth: Long, val codec: String, val hdr: Boolean, val url: String, val audio: String?)
    private val cells = ConcurrentHashMap<String, Cell>()
    /**
     * Списки, которых у YouTube нет (HTTP 404/410). У свежих роликов так бывает с целыми семействами: 2026-12-22 у
     * ролика 16 часов от роду не было ни одного списка звука и ни одного avc1 — только vp09, а прямой файл звука был
     * на месте. Плеер ждал звук, через 17 с падал и перезагружался по кругу («ролик не открывается, без ошибки»).
     */
    private val dead = ConcurrentHashMap<String, Long>()
    /**
     * Что выяснилось о ролике, пока качались его списки: noAudio — в HLS нет живого звука (его надо брать прямой
     * ссылкой), noVideo — нет ни одного живого списка видео. Общий список в памяти к этому моменту уже исправлен:
     * мёртвые семейства видео и мёртвый звук из него убраны.
     */
    class Health(val noAudio: Boolean, val noVideo: Boolean, /** каких-то списков нет (загрузка такого ролика оборвётся) */ val partial: Boolean = noAudio || noVideo)
    private val healthFor = ConcurrentHashMap<String, CompletableDeferred<Health>>()
    private val OK = Health(noAudio = false, noVideo = false)
    // списки качаются по 9 сразу с одного сервера — потолок OkHttp «5 на сервер» поднят
    private val http = Hedged(OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 24 }).build())
    private const val TTL = 4 * 3600_000L

    private fun fetch(url: String, ua: String, once: Boolean = false, map: ((ByteArray) -> ByteArray)? = null): CompletableDeferred<ByteArray?> {
        val now = System.currentTimeMillis()
        cells.entries.removeIf { now - it.value.at > TTL }
        if (cells.size > 60) cells.keys.take(20).forEach { cells.remove(it) }
        cells[url]?.let { return it.d }
        val d = CompletableDeferred<ByteArray?>()
        cells[url] = Cell(now, d, once)
        thread(isDaemon = true, name = "hls-warm") {
            val b = try {
                http.newCall(Request.Builder().url(url).header("User-Agent", ua).build()).execute().use {
                    if (it.code == 404 || it.code == 410) { if (dead.size > 400) dead.clear(); dead[url] = now }
                    if (it.isSuccessful) it.body?.bytes() else null
                }
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } // длинный ролик — список в мегабайты: на слабом телефоне плеер возьмёт его сам
            if (b == null) cells.remove(url)
            d.complete(if (b != null && map != null) try { map(b) } catch (_: Exception) { b } catch (_: OutOfMemoryError) { b } else b)
        }
        return d
    }

    private val RES = Regex("RESOLUTION=(\\d+)x(\\d+)")
    private val BW = Regex("[:,]BANDWIDTH=(\\d+)")
    private val COD = Regex("CODECS=\"([^\"]+)\"")
    private val AUD = Regex("AUDIO=\"([^\"]+)\"")
    private val GRP = Regex("GROUP-ID=\"([^\"]+)\"")
    private val URI_ = Regex("URI=\"([^\"]+)\"")
    private val NAME_ = Regex("NAME=\"([^\"]+)\"")
    /** общий список уже у плеера, а списки видео и звука ещё раскладываются — плеер ждёт эти миллисекунды */
    @Volatile private var parsing: CompletableDeferred<Unit>? = null
    /** с каким User-Agent брали последний общий список (у каждого клиента YouTube свой) */
    @Volatile private var lastUa: String = Engine.UA

    /**
     * Общий список, а как только он пришёл — сразу и вместе списки видео, которые выберет `pick` (с какого качества
     * плеер начнёт), и звук `lang` (null — звук по умолчанию). Адреса списков у YouTube свои в каждом ответе, поэтому
     * берём их из того же общего списка, который получит плеер. Плеер сам качает звук только после видео — так выходит
     * на секунду быстрее. Прямой эфир: только общий список и один раз — списки кусков эфира меняются каждые несколько
     * секунд, из памяти их отдавать нельзя (до 1.14 эфир обрывался через 10–15 с и перезагружался по кругу).
     */
    fun warm(master: String, lang: String?, ua: String, live: Boolean, pick: ((List<Variant>) -> List<Variant>)?) {
        lastUa = ua
        val d = fetch(master, ua, once = live, map = ::sdrOnly)
        if (live) return
        val p = CompletableDeferred<Unit>()
        parsing = p
        val ch = CompletableDeferred<List<String>>()
        val hl = CompletableDeferred<Health>()
        if (chosenFor.size > 40) chosenFor.clear()
        if (healthFor.size > 40) healthFor.clear()
        chosenFor[master] = ch
        healthFor[master] = hl
        thread(isDaemon = true, name = "hls-warm-m") {
            // «только звук» (pick == null): видео заранее не нужно, но звук и исправность списков проверяем так же
            val urls = try { parse(d, pick ?: { emptyList() }, lang, ua) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            ch.complete(urls?.chosen ?: emptyList())
            p.complete(Unit)
            hl.complete(try { if (urls != null) check(master, urls) else OK } catch (_: Exception) { OK })
        }
    }

    /** ждать, пока станет ясно, все ли списки ролика на месте (плееру нужны они же — старт это не задерживает) */
    suspend fun health(master: String, waitMs: Long = 6_000): Health? = healthFor[master]?.let { withTimeoutOrNull(waitMs) { it.await() } }

    private class Probe(val text: String, val vs: List<Variant>, val chosen: List<String>, val audio: List<String>, val probes: List<String>)

    /**
     * Дождаться списков, скачанных заранее, и посмотреть, каких у YouTube нет. Семейство кодека считается мёртвым,
     * если мёртвы все его проверенные списки; звук — если мёртвы все списки звука нужного языка. Общий список в памяти
     * заменяется исправленным: плеер не тратит секунды на перебор мёртвых вариантов и не падает на звуке.
     */
    private fun check(master: String, pr: Probe): Health {
        // не дольше 3 с: список, который ещё не ответил, считаем живым (плеер дождётся его сам)
        runBlocking { withTimeoutOrNull(3_000) { pr.probes.forEach { cells[it]?.d?.await() } } }
        if (pr.probes.none { dead.containsKey(it) }) return OK
        val byUrl = pr.vs.associateBy { it.url }
        val probedFam = pr.probes.mapNotNull { byUrl[it] }.groupBy { it.codec }
        val deadFam = probedFam.filter { (_, l) -> l.all { dead.containsKey(it.url) } }.keys
        val noVideo = pr.vs.isNotEmpty() && pr.vs.map { it.codec }.toSet().all { it in deadFam }
        val noAudio = pr.audio.isNotEmpty() && pr.audio.all { dead.containsKey(it) }
        val deadAudio = deadGroups(pr.text, pr.audio.toSet(), pr.audio.filter { dead.containsKey(it) }.toSet())
        com.hubme.player.data.Journal.log("hls: у YouTube нет списков — видео ${deadFam.joinToString().ifEmpty { "все на месте" }}, звук ${if (noAudio) "весь" else if (deadAudio.isEmpty()) "на месте" else "${deadAudio.size} из ${pr.audio.size}"}")
        if (!noVideo) {
            val fixed = repair(pr.text, deadFam, noAudio, deadAudio).encodeToByteArray()
            cells[master] = Cell(System.currentTimeMillis(), CompletableDeferred<ByteArray?>(fixed), false)
        }
        return Health(noAudio, noVideo, partial = true)
    }

    /**
     * Списки звука, которых нет, — вместе с соседями по группе: проверяем только дорожку нужного языка, но если она
     * мертва, мертва вся группа (один itag). Иначе в группе оставался непроверенный дубляж и плеер упирался в его 404.
     */
    fun deadGroups(text: String, probed: Set<String>, dead: Set<String>): Set<String> {
        val byGroup = text.lines().filter { it.startsWith("#EXT-X-MEDIA") && it.contains("TYPE=AUDIO") }
            .mapNotNull { l -> URI_.find(l)?.groupValues?.get(1)?.let { u -> (GRP.find(l)?.groupValues?.get(1) ?: "") to u } }
            .groupBy({ it.first }, { it.second })
        return dead + byGroup.values.filter { g -> g.any { it in probed } && g.filter { it in probed }.all { it in dead } }.flatten()
    }

    /**
     * Общий список без того, чего нет: варианты мёртвых семейств кодека убраны; если мёртв весь звук — убраны все
     * дорожки звука и ссылки на них (вариант остаётся «только видео», звук плеер берёт прямой ссылкой); если мёртва
     * часть дорожек звука — убраны только они, а варианты, чья группа звука опустела, переведены на живую группу.
     */
    fun repair(text: String, deadFam: Set<String>, noAudio: Boolean, deadAudio: Set<String>): String {
        val lines = text.lines()
        fun fam(l: String) = COD.find(l)?.groupValues?.get(1)?.split(',')?.map { it.trim() }?.firstOrNull { !audioCodec(it) }?.take(4) ?: ""
        val audioLine = { l: String -> l.startsWith("#EXT-X-MEDIA") && l.contains("TYPE=AUDIO") }
        val keptAudio = lines.filter { audioLine(it) && !noAudio && URI_.find(it)?.groupValues?.get(1) !in deadAudio }
        val liveGroups = keptAudio.mapNotNull { GRP.find(it)?.groupValues?.get(1) }.toSet()
        val out = ArrayList<String>(lines.size)
        var skip = false
        for (l in lines) {
            if (skip) { skip = false; if (!l.startsWith("#")) continue }
            when {
                audioLine(l) -> if (l in keptAudio) out += l
                l.startsWith("#EXT-X-I-FRAME-STREAM-INF") -> if (fam(l) !in deadFam) out += l
                l.startsWith("#EXT-X-STREAM-INF") -> {
                    if (fam(l) in deadFam) { skip = true; continue }
                    val g = AUD.find(l)?.groupValues?.get(1)
                    out += when {
                        g == null || g in liveGroups -> l
                        // группа звука опустела, но живая есть — на неё
                        liveGroups.isNotEmpty() -> l.replace("AUDIO=\"$g\"", "AUDIO=\"${liveGroups.first()}\"")
                        // звука в HLS нет вовсе: вариант — только видео
                        else -> noAudioAttrs(l)
                    }
                }
                else -> out += l
            }
        }
        return out.joinToString("\n")
    }
    private fun audioCodec(c: String) = c.startsWith("mp4a") || c.startsWith("opus") || c.startsWith("ac-3") || c.startsWith("ec-3")
    private fun noAudioAttrs(l: String): String {
        var r = l.replace(Regex(",?AUDIO=\"[^\"]*\""), "")
        COD.find(r)?.let { m ->
            val only = m.groupValues[1].split(',').map { it.trim() }.filter { !audioCodec(it) }
            if (only.isNotEmpty()) r = r.replace(m.value, "CODECS=\"${only.joinToString(",")}\"")
        }
        return r.replace("#EXT-X-STREAM-INF:,", "#EXT-X-STREAM-INF:")
    }

    /** общий список → списки видео, выбранные для старта (как только разобраны) */
    private val chosenFor = ConcurrentHashMap<String, CompletableDeferred<List<String>>>()

    /**
     * Начало куска потока, в который попадает место ms, — по списку видео, с которого плеер начнёт. Кусок у YouTube
     * (3–8 с) начинается с опорного кадра: если начать с его начала, картинка появляется сразу; если с середины —
     * декодер сначала прогоняет все кадры до нужного места (на 4K и 60 кадрах/с — секунды). Списки ждём до waitMs:
     * плееру нужны они же, так что ожидание старт не задерживает; не дождались — место остаётся как было.
     */
    suspend fun segmentStart(master: String, ms: Long, waitMs: Long = 6_000): Long {
        if (ms <= 0) return ms
        val text = withTimeoutOrNull(waitMs) {
            val url = chosenFor[master]?.await()?.firstOrNull() ?: return@withTimeoutOrNull null
            cells[url]?.d?.await()?.decodeToString()
        } ?: return ms
        return segmentStartIn(text, ms)
    }
    fun segmentStartIn(playlist: String, ms: Long): Long {
        var t = 0.0
        for (l in playlist.lineSequence()) {
            if (!l.startsWith("#EXTINF:")) continue
            val d = l.substring(8).substringBefore(',').trim().toDoubleOrNull() ?: return ms
            // +40 мс: ровно на границе плеер из-за округления может взять предыдущий кусок целиком
            if ((t + d) * 1000 > ms) return minOf(ms, (t * 1000).toLong() + 40)
            t += d
        }
        return ms
    }

    /**
     * Общий список без HDR-вариантов (VIDEO-RANGE=PQ/HLG, vp09.02): видео рисуется в TextureView, HDR там всё равно
     * сводится к обычной картинке, а поток на 15–20 % тяжелее. До 1.14 «Лучшее» брало самый тяжёлый поток нужной высоты —
     * то есть HDR. Если обычных вариантов нет — список остаётся как есть.
     */
    fun sdrOnly(bytes: ByteArray): ByteArray {
        val lines = bytes.decodeToString().lines()
        fun hdr(l: String) = l.contains("VIDEO-RANGE=PQ") || l.contains("VIDEO-RANGE=HLG") ||
            (COD.find(l)?.groupValues?.get(1)?.split(',')?.any { Engine.hdrCodec(it.trim()) } == true)
        val infs = lines.filter { it.startsWith("#EXT-X-STREAM-INF") }
        if (infs.none { hdr(it) } || infs.all { hdr(it) }) return bytes
        val out = ArrayList<String>(lines.size)
        var skip = false
        for (l in lines) {
            if (skip) { skip = false; if (!l.startsWith("#")) continue }
            if ((l.startsWith("#EXT-X-STREAM-INF") || l.startsWith("#EXT-X-I-FRAME-STREAM-INF")) && hdr(l)) { skip = l.startsWith("#EXT-X-STREAM-INF"); continue }
            out += l
        }
        return out.joinToString("\n").encodeToByteArray()
    }

    fun variants(text: String): List<Variant> {
        val lines = text.lines()
        val out = ArrayList<Variant>()
        for (i in lines.indices) {
            val l = lines[i]
            if (!l.startsWith("#EXT-X-STREAM-INF")) continue
            val res = RES.find(l)?.let { Engine.qh(it.groupValues[1].toInt(), it.groupValues[2].toInt()) } ?: continue
            val uri = lines.getOrNull(i + 1)?.trim()?.takeIf { it.startsWith("https://") } ?: continue
            val codec = COD.find(l)?.groupValues?.get(1)?.split(',')?.map { it.trim() }?.firstOrNull { !it.startsWith("mp4a") && !it.startsWith("opus") && !it.startsWith("ac-3") && !it.startsWith("ec-3") }?.take(4) ?: ""
            val full = COD.find(l)?.groupValues?.get(1)?.split(',')?.map { it.trim() }?.firstOrNull { it.startsWith(codec) } ?: codec
            val hdr = l.contains("VIDEO-RANGE=PQ") || l.contains("VIDEO-RANGE=HLG") || Engine.hdrCodec(full)
            out += Variant(res, BW.find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L, codec, hdr, uri, AUD.find(l)?.groupValues?.get(1))
        }
        return out
    }

    private fun parse(d: CompletableDeferred<ByteArray?>, pick: (List<Variant>) -> List<Variant>, lang: String?, ua: String): Probe? {
        val text = runBlocking { withTimeoutOrNull(15_000) { d.await() } }?.decodeToString() ?: return null
        val vs = variants(text)
        if (vs.isEmpty()) return null
        val chosen = try { pick(vs) } catch (_: Exception) { emptyList() }
        val groups = chosen.mapNotNull { it.audio }.toSet()
        val media = text.lines().filter { it.startsWith("#EXT-X-MEDIA") && it.contains("TYPE=AUDIO") }.sortedBy { if (GRP.find(it)?.groupValues?.get(1) in groups) 0 else 1 }
        // у роликов с дубляжом ни одна дорожка не помечена DEFAULT=YES — тогда исходная («… - original»), потом AUTOSELECT
        // (до 1.15 у таких роликов звук заранее не качался вовсе: «звук 0»)
        val want = (if (lang != null) media.filter { it.contains("LANGUAGE=\"$lang\"") } else emptyList())
            .ifEmpty { media.filter { it.contains("DEFAULT=YES") } }
            .ifEmpty { media.filter { l -> NAME_.find(l)?.groupValues?.get(1)?.lowercase()?.let { it.contains("original") || it.contains("оригинал") } == true } }
            .ifEmpty { media.filter { it.contains("AUTOSELECT=YES") } }
            .ifEmpty { media.take(2) }
        val audio = want.mapNotNull { URI_.find(it)?.groupValues?.get(1) }
        // первый вариант списка плеер берёт всегда — с него он начинает подготовку; по одному списку от каждого
        // другого семейства кодека — чтобы знать, живо ли оно (check)
        val reps = vs.groupBy { it.codec }.values.map { it.first().url }
        val urls = (listOf(vs.first().url) + chosen.map { it.url } + audio + reps).distinct().take(9)
        com.hubme.player.data.Journal.log("hls заранее: ${urls.size} списков (видео ${chosen.joinToString { "${it.height}p ${it.codec}" }}, звук ${audio.size})")
        urls.forEach { fetch(it, ua) }
        return Probe(text, vs, chosen.map { it.url }, audio.filter { it in urls }, urls)
    }

    fun has(url: String) = cells.containsKey(url)

    /** готовый список из памяти (подождать, если ещё качается) */
    fun take(url: String): ByteArray? {
        if (cells[url] == null) parsing?.let { p -> runBlocking { withTimeoutOrNull(300) { p.await() } } }
        // общий список, которого нет в памяти (ссылки разобраны давно), — тоже через нас: без HDR-вариантов, как и свежий
        if (cells[url] == null && url.contains("/hls_variant/")) fetch(url, lastUa, map = ::sdrOnly)
        // общий список отдаём после проверки его списков: если каких-то у YouTube нет, в памяти уже исправленный
        healthFor[url]?.let { h -> runBlocking { withTimeoutOrNull(5_000) { h.await() } } }
        val c = cells[url] ?: return null
        if (c.once) cells.remove(url)
        return runBlocking { withTimeoutOrNull(10_000) { c.d.await() } }
    }
}

/** источник для плеера: списки HLS — из памяти, всё остальное — как обычно */
@OptIn(UnstableApi::class)
class PlaylistDataSource(private val up: DataSource) : DataSource {
    private var bytes: ByteArray? = null
    private var pos = 0
    private var left = 0
    private var uri: Uri? = null

    override fun addTransferListener(transferListener: TransferListener) = up.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val t0 = System.currentTimeMillis()
        val isList = dataSpec.uri.host?.startsWith("manifest.") == true
        val b = if (isList) Playlists.take(dataSpec.uri.toString()) else null
        // в журнал — только ожидание: в прямом эфире списки обновляются каждые 2–5 с, и строка «из сети» забила бы его целиком
        if (isList && System.currentTimeMillis() - t0 > 50) com.hubme.player.data.Journal.log("hls ${if (b != null) "из памяти" else "из сети"} ${dataSpec.uri.path?.substringAfter("/api/manifest/")?.take(12)} ждал ${System.currentTimeMillis() - t0} мс")
        if (b != null && dataSpec.position <= b.size) {
            bytes = b
            pos = dataSpec.position.toInt()
            left = if (dataSpec.length == C.LENGTH_UNSET.toLong()) b.size - pos else minOf(dataSpec.length.toInt(), b.size - pos)
            return left.toLong()
        }
        bytes = null
        return up.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val b = bytes ?: return up.read(buffer, offset, length)
        if (left <= 0) return C.RESULT_END_OF_INPUT
        val n = minOf(length, left)
        System.arraycopy(b, pos, buffer, offset, n)
        pos += n; left -= n
        return n
    }

    override fun getUri(): Uri? = if (bytes != null) uri else up.uri
    override fun getResponseHeaders(): Map<String, List<String>> = if (bytes != null) emptyMap() else up.responseHeaders
    override fun close() { if (bytes != null) bytes = null else up.close() }
}

/**
 * Прямая ссылка YouTube на файл (videoplayback?…&clen=…): запрос «от места и до конца» сервер отдаёт со скоростью
 * просмотра (замер 2026-12-22: 25 КБ/с), а куском с известным концом — на полной (2,6–24 МБ/с). Поэтому файл читается
 * кусками по 2 МБ подряд. Куски HLS (адрес другого вида, без clen) и всё остальное идут как обычно.
 */
@OptIn(UnstableApi::class)
class ChunkedDataSource(private val up: DataSource, private val chunk: Long = 2L shl 20) : DataSource {
    private var spec: DataSpec? = null
    private var pos = 0L
    private var end = -1L
    private var left = 0L
    private var opened = false
    private var plain = true

    override fun addTransferListener(transferListener: TransferListener) = up.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val total = if (dataSpec.uri.path == "/videoplayback") runCatching { dataSpec.uri.getQueryParameter("clen")?.toLongOrNull() }.getOrNull() else null
        plain = total == null || dataSpec.length != C.LENGTH_UNSET.toLong()
        if (plain) return up.open(dataSpec)
        spec = dataSpec
        pos = dataSpec.position
        end = total!!
        left = 0
        if (pos < end) next()
        return (end - pos).coerceAtLeast(0)
    }

    private fun next() {
        val len = minOf(chunk, end - pos)
        val n = up.open(spec!!.buildUpon().setPosition(pos).setLength(len).build())
        opened = true
        left = if (n == C.LENGTH_UNSET.toLong()) len else minOf(n, len)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (plain) return up.read(buffer, offset, length)
        if (length == 0) return 0
        if (left <= 0L) {
            if (pos >= end) return C.RESULT_END_OF_INPUT
            if (opened) { opened = false; up.close() }
            next()
        }
        val n = up.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (n == C.RESULT_END_OF_INPUT) {
            // сервер отдал кусок короче обещанного: файл кончился раньше, чем сказано в адресе
            end = pos; left = 0
            return C.RESULT_END_OF_INPUT
        }
        pos += n; left -= n
        return n
    }

    override fun getUri(): Uri? = up.uri ?: spec?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders
    override fun close() {
        if (plain) { up.close(); return }
        if (opened) { opened = false; up.close() }
    }
}
