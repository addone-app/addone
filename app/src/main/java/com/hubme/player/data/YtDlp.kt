package com.hubme.player.data

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedWriter
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * yt-dlp на телефоне (youtubedl-android: Python + yt-dlp + QuickJS для задач YouTube на JavaScript).
 * - сначала клиент visionos — тот же HLS со всеми качествами до 4K и языками звука, быстрее
 *   набора клиентов по умолчанию; нет HLS или ошибка — набор по умолчанию; возраст и «только со входом» — со входом;
 * - Python с yt-dlp живёт всё время работы приложения (assets/ytserver.py): ролик открывается без запуска Python заново;
 * - yt-dlp обновляется сам: раз в сутки и сразу после ошибки разбора; сумма SHA-256 сверяется с опубликованной на GitHub.
 */
/** самый длинный ответ yt-dlp, который читаем (знаков): дальше — пропуск, а не OutOfMemory */
private const val LINE_LIMIT = 6_000_000
/** сколько выпуск yt-dlp должен пролежать, прежде чем поставить его без спроса */
private const val FRESH = 48 * 3600_000L

class YtDlp(private val ctx: Context, private val account: Account) {
    sealed interface St {
        data object Preparing : St
        data class Ready(val version: String?) : St
        data class Failed(val message: String) : St
    }

    private val _state = MutableStateFlow<St>(St.Preparing)
    val state: StateFlow<St> = _state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val base get() = File(ctx.noBackupFilesDir, YoutubeDL.baseName)
    private val ytdlpFile get() = File(File(base, YoutubeDL.ytdlpDirName), YoutubeDL.ytdlpBin)
    /** прежняя версия — пока новая не доказала, что запускается */
    private val prevFile get() = File(ytdlpFile.path + ".prev")
    private fun back() { if (prevFile.exists()) { ytdlpFile.delete(); prevFile.renameTo(ytdlpFile) } }
    private val pythonDir get() = File(File(base, "packages"), "python")
    private val nativeDir get() = File(ctx.applicationInfo.nativeLibraryDir)
    private val cacheDir get() = File(ctx.cacheDir, "ytdlp").apply { mkdirs() }
    private val limit = Semaphore(3)
    @Volatile var version: String? = null; private set

    private val started = java.util.concurrent.atomic.AtomicBoolean(false)
    /** запустить Python один раз: при открытии приложения или при первом запросе (загрузки, ролик из шторки) */
    fun start() { if (started.compareAndSet(false, true)) boot() }

    private fun boot() = scope.launch {
        try {
            // приложение обновилось, а модуль ещё ни разу сам не обновлялся — остался бы из прежнего APK, годовалый:
            // первая попытка открыть ролик с ним уходила впустую. Берём тот, что приехал с приложением
            if (!File(base, "yt-dlp.version").exists() && ytdlpFile.exists() && ytdlpFile.length() != ctx.resources.openRawResource(com.hubme.player.R.raw.ytdlp).use { it.available().toLong() }) { prevFile.delete(); ytdlpFile.delete() }
            YoutubeDL.getInstance().init(ctx)
            if (prevFile.exists()) back() // обновление оборвалось до проверки — прежняя версия
            startServer()
            try { withTimeout(40_000) { serverUp.await() } } catch (_: Exception) { }
            _state.value = St.Ready(version)
        } catch (e: Exception) {
            _state.value = St.Failed(tr("Плеер не подготовился: {0}", e.message ?: e))
            return@launch
        }
        delay(8_000)
        try { update(force = false) } catch (_: Exception) { }
    }

    fun retry() { if (_state.value is St.Failed) { _state.value = St.Preparing; boot() } }

    private suspend fun awaitReady() {
        start()
        val s = withTimeout(120_000) { state.first { it !is St.Preparing } }
        if (s is St.Failed) throw YtError(s.message)
    }

    // ── постоянный процесс Python ──
    private var proc: Process? = null
    private var writer: BufferedWriter? = null
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<JsonElement>>()
    private val seq = AtomicInteger()
    private var serverUp = CompletableDeferred<Boolean>()

    @Synchronized private fun startServer() {
        proc?.destroy()
        serverUp = CompletableDeferred()
        val script = File(ctx.noBackupFilesDir, "ytserver.py")
        ctx.assets.open("ytserver.py").use { i -> script.outputStream().use { i.copyTo(it) } }
        val pb = ProcessBuilder(File(nativeDir, "libpython.so").absolutePath, script.absolutePath, ytdlpFile.absolutePath)
        pb.environment().apply {
            put("LD_LIBRARY_PATH", File(pythonDir, "usr/lib").absolutePath)
            put("SSL_CERT_FILE", File(pythonDir, "usr/etc/tls/cert.pem").absolutePath)
            put("PYTHONHOME", File(pythonDir, "usr").absolutePath)
            put("HOME", File(pythonDir, "usr").absolutePath)
            put("TMPDIR", ctx.cacheDir.absolutePath)
            put("PATH", (System.getenv("PATH") ?: "") + ":" + nativeDir.absolutePath)
            put("PYTHONIOENCODING", "utf-8")
        }
        val p = pb.start()
        proc = p
        writer = p.outputStream.bufferedWriter()
        val up = serverUp
        Thread({
            fun handle(line: String) {
                val j = try { J.parseToJsonElement(line) } catch (_: Exception) { return }
                j.o("ready")?.let { version = it.s; up.complete(true); return }
                val id = (j.o("id") as? JsonPrimitive)?.content?.toIntOrNull() ?: return
                val d = waiting.remove(id) ?: return
                val ok = j.o("ok")
                if (ok != null) d.complete(ok) else d.completeExceptionally(YtError(friendly(j.o("err").s ?: "")))
            }
            // строки читаем сами, с потолком: слишком длинный ответ (десятки МБ) пропускаем, а не падаем по памяти —
            // такой запрос кончится по времени и пойдёт запасным путём (2026-12-07: OutOfMemory на строке в 33 МБ)
            try {
                val r = p.inputStream.reader(Charsets.UTF_8)
                val buf = CharArray(64 * 1024)
                val sb = StringBuilder()
                var over = false
                while (true) {
                    val n = r.read(buf)
                    if (n < 0) break
                    var start = 0
                    for (i in 0 until n) if (buf[i] == '\n') {
                        if (!over) { sb.append(buf, start, i - start); handle(sb.toString()) }
                        sb.setLength(0); over = false; start = i + 1
                    }
                    if (!over && start < n) {
                        sb.append(buf, start, n - start)
                        if (sb.length > LINE_LIMIT) { over = true; sb.setLength(0); Journal.log("yt-dlp: ответ длиннее ${LINE_LIMIT / 1_000_000} млн знаков — пропущен") }
                    }
                }
            } catch (_: Exception) { }
            up.complete(false)
            synchronized(this) { if (proc === p) { proc = null; writer = null } }
            waiting.keys.toList().forEach { k -> waiting.remove(k)?.completeExceptionally(YtError(tr("yt-dlp остановился"))) }
        }, "ytserver-out").apply { isDaemon = true }.start()
        Thread({ try { p.errorStream.bufferedReader().forEachLine { } } catch (_: Exception) { } }, "ytserver-err").apply { isDaemon = true }.start()
    }

    private suspend fun serverCall(args: List<String>, url: String, timeoutMs: Long): JsonElement {
        if (proc == null) withContext(Dispatchers.IO) { startServer() }
        if (!withTimeout(30_000) { serverUp.await() }) throw YtError(tr("yt-dlp не запустился"))
        val id = seq.incrementAndGet()
        val d = CompletableDeferred<JsonElement>()
        waiting[id] = d
        val line = buildJsonObject {
            put("id", id); put("url", url)
            putJsonArray("args") { args.forEach { add(it) } }
        }.toString()
        withContext(Dispatchers.IO) {
            synchronized(this@YtDlp) { val w = writer ?: throw YtError(tr("yt-dlp не запустился")); w.write(line); w.newLine(); w.flush() }
        }
        // тайм-аут — обычная ошибка разбора (YtError), а не отмена: иначе запасной путь не срабатывает
        return try { kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { d.await() } ?: throw YtError(tr("YouTube долго не отвечает. Попробуйте ещё раз")) } finally { waiting.remove(id) }
    }

    /** запасной путь — новый процесс на каждый запрос (так работает сама youtubedl-android) */
    private fun execCall(args: List<String>, url: String): JsonElement {
        val r = YoutubeDLRequest(url)
        var i = 0
        while (i < args.size) {
            val a = args[i]
            if (i + 1 < args.size && !args[i + 1].startsWith("--")) { r.addOption(a, args[i + 1]); i += 2 } else { r.addOption(a); i++ }
        }
        r.addOption("-J")
        val res = try { YoutubeDL.getInstance().execute(r) } catch (e: Exception) {
            throw YtError(friendly(e.message?.lines()?.lastOrNull { it.contains("ERROR") } ?: e.message ?: ""))
        }
        return J.parseToJsonElement(res.out)
    }

    /** yt-dlp → JSON (то же, что `yt-dlp -J`); cookies — вход аккаунта, временным файлом на один запуск */
    suspend fun json(args: List<String>, url: String, cookies: Boolean = false, timeoutMs: Long = 60_000): JsonElement {
        awaitReady()
        val jar = if (cookies) account.tempNetscapeFile() else null
        try {
            val all = buildList {
                addAll(listOf("--ignore-config", "--no-warnings", "--no-progress", "--cache-dir", cacheDir.absolutePath))
                add("--js-runtimes"); add("quickjs:" + File(nativeDir, "libqjs.so").absolutePath)
                if (jar != null) { add("--cookies"); add(jar.absolutePath) }
                addAll(args)
            }
            return limit.withPermit {
                try { serverCall(all, url, timeoutMs) }
                catch (e: YtError) {
                    if (e.message == tr("yt-dlp остановился") || e.message == tr("yt-dlp не запустился")) withContext(Dispatchers.IO) { execCall(all, url) } else throw e
                }
            }
        } finally { jar?.delete() }
    }

    // ── поток ролика ──
    /**
     * spare — потоки обычного клиента YouTube отвечают 403 и со свежими ссылками: взять их у запасного (до 1080p).
     * У yt-dlp такой сбой visionos открыт 25.12.2026 (yt-dlp#18323); запасной играет и без JavaScript, проверено 27.12.2026
     */
    suspend fun resolve(id: String, spare: Boolean = false): Stream {
        val url = "https://www.youtube.com/watch?v=$id"
        if (spare) try {
            val s = pick(json(listOf("--no-playlist", "--extractor-args", "youtube:player_client=default,ios_producer,-visionos"), url, timeoutMs = 30_000))
            if (s.hls != null && s.heights.isNotEmpty()) { Journal.log("запасной клиент YouTube: до ${s.heights.max()}p"); return s }
            Journal.log("запасной клиент YouTube: потока нет")
        } catch (e: YtError) { Journal.log("запасной клиент YouTube: ${e.message}") }
        var ended = false
        val first = try {
            var info = json(listOf("--no-playlist", "--extractor-args", "youtube:player_client=visionos"), url, timeoutMs = 30_000)
            var s = pick(info)
            if (s.hls != null && s.heights.isNotEmpty()) return s
            // ролик открылся, а список потоков HLS — нет: он качается отдельным запросом и теряется при плохой связи.
            // Повторяем сразу: раньше шли к другим клиентам, и рабочий ролик объявлялся «удалён или закрыт» (аудит 1.18)
            if (info.o("live_status").s != "post_live" && info.o("formats").arr.any { it.o("protocol").s == "https" }) {
                Journal.log("visionos: список потоков не пришёл${notes(info)} — ещё раз")
                info = json(listOf("--no-playlist", "--extractor-args", "youtube:player_client=visionos"), url, timeoutMs = 30_000)
                s = pick(info)
                if (s.hls != null && s.heights.isNotEmpty()) return s
                val b = try { pick(json(listOf("--no-playlist", "--extractor-args", "youtube:player_client=default,ios_producer,-visionos"), url, timeoutMs = 30_000)) } catch (_: YtError) { null }
                if (b?.hls != null && b.heights.isNotEmpty()) { Journal.log("запасной клиент YouTube: до ${b.heights.max()}p"); return b }
            }
            ended = info.o("live_status").s == "post_live"
            Journal.log("visionos: hls=${s.hls != null} heights=${s.heights} formats=${info.o("formats").arr.size} protocols=${info.o("formats").arr.mapNotNull { it.o("protocol").s }.distinct()}")
            null
        } catch (e: YtError) { Journal.log("visionos: ${e.message}"); e }
        // эфир только что закончился: потока записи у YouTube ещё нет ни у одного клиента — сказать сразу, а не перебирать их
        if (ended) throw YtError(tr("Эфир закончился — YouTube ещё готовит запись. Попробуйте позже"))
        return try { pick(json(listOf("--no-playlist"), url)).also { if (it.hls == null && it.progressive == null && it.audio == null) throw YtError(tr("Ролик недоступен: удалён или закрыт в этой стране")) } } catch (e: YtError) {
            val m = (e.message ?: "") + " " + (first?.message ?: "")
            if (account.loggedIn && m in walls()) {
                return pick(json(listOf("--no-playlist"), url, cookies = true))
            }
            if (update(force = true) == Upd.Done) return pick(json(listOf("--no-playlist", "--extractor-args", "youtube:player_client=visionos"), url))
            throw e
        }
    }

    /** предупреждения yt-dlp к разбору — в журнал, без адресов: в них подпись и IP */
    private fun notes(info: JsonElement): String = info.o("_hubme_log").arr.mapNotNull { it.s }.filter { "WARN" in it }.takeLast(2)
        .joinToString("; ") { it.replace(Regex("https?://\\S+"), "…").take(160) }.let { if (it.isEmpty()) "" else " ($it)" }

    fun pick(info: JsonElement): Stream {
        val fmts = info.o("formats").arr
        val manifestFmt = fmts.firstOrNull { it.o("manifest_url").s?.contains("hls_variant") == true }
            ?: fmts.firstOrNull { it.o("manifest_url").s != null }
        val heights = fmts.filter { it.o("protocol").s == "m3u8_native" && (it.o("vcodec").s ?: "none") != "none" }
            .mapNotNull { (it.o("height") as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() }
            .distinct().sortedDescending()
        val byId = { fid: String -> fmts.firstOrNull { it.o("format_id").s == fid }?.o("url").s }
        val m4a = fmts.lastOrNull { it.o("vcodec").s == "none" && it.o("protocol").s == "https" && it.o("ext").s == "m4a" }?.o("url").s
        val headers = ((manifestFmt?.o("http_headers") ?: info.o("http_headers")) as? JsonObject)
            ?.mapNotNull { (k, v) -> v.s?.let { k to it } }?.toMap().orEmpty()
            .filterKeys { it.equals("User-Agent", true) || it.equals("Referer", true) || it.equals("Origin", true) }
        val chapters = info.o("chapters").arr.mapNotNull { c ->
            val t = (c.o("start_time") as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            Chapter(t, c.o("title").s ?: "")
        }
        val lists = fmts.filter { it.o("protocol").s == "m3u8_native" }.mapNotNull { f ->
            val u = f.o("url").s ?: return@mapNotNull null
            val video = (f.o("vcodec").s ?: "none") != "none"
            val note = f.o("format_note").s ?: ""
            HlsList(
                url = u,
                height = if (video) (f.o("height") as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: 0 else 0,
                audioGroup = if (video) null else f.o("format_id").s?.substringBefore('-'),
                lang = f.o("language").s,
                original = note.lowercase().contains("original") || ((f.o("language_preference") as? JsonPrimitive)?.content?.toIntOrNull() ?: 0) >= 10,
            )
        }
        // файлы для телевизора: H.264 и обычный AAC (139 — сжатый, -drc — с выровненной громкостью — не берём)
        val direct = fmts.filter { it.o("protocol").s == "https" && it.o("ext").s in setOf("mp4", "m4a") }.mapNotNull { f ->
            val u = f.o("url").s ?: return@mapNotNull null
            val num = { k: String -> (f.o(k) as? JsonPrimitive)?.content?.toDoubleOrNull() }
            val v = f.o("vcodec").s ?: "none"
            val a = f.o("acodec").s ?: "none"
            val fid = f.o("format_id").s ?: ""
            when {
                v.startsWith("avc1") && a == "none" -> DirectFile(u, v, ((num("tbr") ?: num("vbr") ?: 0.0) * 1000).toInt(), num("width")?.toInt() ?: 0, num("height")?.toInt() ?: 0, num("fps")?.toInt() ?: 0)
                    .takeIf { it.width > 0 && it.height > 0 }
                v == "none" && a.startsWith("mp4a.40.2") && !fid.contains("drc") -> DirectFile(u, a, ((num("tbr") ?: num("abr") ?: 0.0) * 1000).toInt(), lang = f.o("language").s,
                    original = (f.o("format_note").s ?: "").lowercase().contains("original") || (num("language_preference") ?: 0.0) >= 10)
                else -> null
            }
        }
        // то же в WebM: VP9 до 4K и Opus — телевизору с DLNA (Samsung) одним файлом (WebMix)
        val webm = fmts.filter { it.o("protocol").s == "https" && it.o("ext").s == "webm" }.mapNotNull { f ->
            val u = f.o("url").s ?: return@mapNotNull null
            val num = { k: String -> (f.o(k) as? JsonPrimitive)?.content?.toDoubleOrNull() }
            val v = f.o("vcodec").s ?: "none"
            val a = f.o("acodec").s ?: "none"
            val br = ((num("tbr") ?: num("vbr") ?: num("abr") ?: 0.0) * 1000).toInt()
            when {
                v.startsWith("vp") && !v.startsWith("vp8") && a == "none" -> DirectFile(u, v, br, num("width")?.toInt() ?: 0, num("height")?.toInt() ?: 0, num("fps")?.toInt() ?: 0,
                    hdr = f.o("dynamic_range").s?.startsWith("HDR") == true || v.startsWith("vp9.2") || v.startsWith("vp09.02")).takeIf { it.width > 0 && it.height > 0 }
                v == "none" && a == "opus" && !(f.o("format_id").s ?: "").contains("drc") -> DirectFile(u, a, br, lang = f.o("language").s,
                    original = (f.o("format_note").s ?: "").lowercase().contains("original") || (num("language_preference") ?: 0.0) >= 10)
                else -> null
            }
        }
        // автоматические субтитры: распознанные на языке ролика («-orig») и автоперевод на русский; формат WebVTT
        val auto = info.o("automatic_captions") as? JsonObject
        val vtt = { list: JsonElement? -> list.arr.firstOrNull { it.o("ext").s == "vtt" }?.o("url").s }
        val autoCaptions = buildList {
            val orig = auto?.entries?.firstOrNull { it.key.endsWith("-orig") }
            orig?.let { (k, v) -> vtt(v)?.let { add(Caption(k.removeSuffix("-orig"), "", it, translated = false)) } }
            // ролик и так на русском — «автоперевод на русский» тот же текст, второй строкой в меню он не нужен
            Lang.code.let { l -> if (orig?.key?.removeSuffix("-orig") != l) auto?.get(l)?.let { v -> vtt(v)?.let { add(Caption(l, "", it, translated = true)) } } }
        }
        return Stream(
            autoCaptions = autoCaptions,
            lists = lists,
            direct = direct,
            webm = webm,
            id = info.o("id").s ?: "",
            title = info.o("title").s ?: "",
            channel = info.o("channel").s ?: info.o("uploader").s,
            channelId = info.o("channel_id").s,
            duration = (info.o("duration") as? JsonPrimitive)?.doubleOrNull,
            thumb = info.o("thumbnail").s,
            live = info.o("is_live").b == true,
            hls = manifestFmt?.o("manifest_url").s,
            audio = byId("140") ?: m4a,
            progressive = byId("18"),
            heights = heights,
            headers = headers,
            chapters = chapters,
            category = info.o("categories").arr.firstOrNull().s,
            storyboard = storyboard(info),
            heatmap = info.o("heatmap").arr.mapNotNull { (it.o("value") as? JsonPrimitive)?.doubleOrNull?.toFloat() },
        )
    }

    /** раскадровка из форматов yt-dlp (sb0…sb3): самая крупная, но не шире 320 */
    private fun storyboard(info: JsonElement?): Storyboard? {
        val f = info.o("formats").arr.filter { it.o("format_note").s == "storyboard" }
            .maxByOrNull { (it.o("width") as? JsonPrimitive)?.intOrNull?.takeIf { w -> w <= 320 } ?: 0 } ?: return null
        val n = { k: String -> (f.o(k) as? JsonPrimitive)?.intOrNull ?: 0 }
        val sheets = f.o("fragments").arr.mapNotNull { fr -> fr.o("url").s?.let { u -> u to ((fr.o("duration") as? JsonPrimitive)?.doubleOrNull ?: 0.0) } }
        if (n("width") <= 0 || n("rows") <= 0 || n("columns") <= 0 || sheets.isEmpty()) return null
        return Storyboard(n("width"), n("height"), n("rows"), n("columns"), sheets)
    }

    /**
     * Записать просмотр в историю аккаунта YouTube (штатный --mark-watched yt-dlp, нужен вход). Итог — по журналу yt-dlp:
     * «Marking fully watched» без «Unable to mark» — записано (yt_dlp/extractor/youtube/_video.py, _mark_watched).
     * null — не узнать (запасной путь без постоянного процесса журнал не отдаёт).
     */
    suspend fun markWatched(id: String): Pair<Boolean?, String> {
        val v = json(listOf("--no-playlist", "--skip-download", "--mark-watched"), "https://www.youtube.com/watch?v=$id", cookies = true, timeoutMs = 90_000)
        val log = v.o("_hubme_log").arr.mapNotNull { it.s }
        if (log.isEmpty()) return null to "журнала нет"
        val fail = log.firstOrNull { it.contains("Unable to mark") }
        return when {
            fail != null -> false to fail.take(160)
            log.any { it.contains("Marking fully watched") } -> true to "записано"
            else -> false to log.last().take(160)
        }
    }

    // ── запасные пути для списков (если ответ сайта не разобрался) ──
    private fun entries(v: JsonElement): List<Track> = v.o("entries").arr.mapNotNull { e ->
        val id = e.o("id").s ?: return@mapNotNull null
        if (id.length != 11) return@mapNotNull null
        Track(
            id = id, title = e.o("title").s ?: "", channel = e.o("channel").s ?: e.o("uploader").s,
            channelId = e.o("channel_id").s,
            duration = (e.o("duration") as? JsonPrimitive)?.doubleOrNull,
            views = (e.o("view_count") as? JsonPrimitive)?.doubleOrNull?.let { Fmt.views(it.toLong()) },
            live = e.o("live_status").s == "is_live",
        )
    }
    suspend fun search(q: String, n: Int = 30): List<Track> = entries(json(listOf("--flat-playlist"), "ytsearch$n:$q"))
    suspend fun flat(url: String, n: Int = 60, cookies: Boolean = false): List<Track> =
        entries(json(listOf("--flat-playlist", "--yes-playlist", "--playlist-end", "$n"), url, cookies))
    suspend fun comments(id: String): List<Comment> {
        val v = json(listOf("--no-playlist", "--skip-download", "--write-comments", "--extractor-args", "youtube:max_comments=60,60,0,0;comment_sort=top"), "https://www.youtube.com/watch?v=$id", timeoutMs = 90_000)
        return v.o("comments").arr.filter { it.o("parent").s == "root" }.map { c ->
            Comment(
                id = c.o("id").s ?: "", author = c.o("author").s ?: "", authorId = c.o("author_id").s, text = c.o("text").s ?: "",
                likes = (c.o("like_count") as? JsonPrimitive)?.doubleOrNull?.toLong()?.takeIf { it > 0 }?.let { Fmt.short(it) },
                ago = c.o("_time_text").s, avatar = c.o("author_thumbnail").s, pinned = c.o("is_pinned").b == true,
                byCreator = c.o("author_is_uploader").b == true,
            )
        }
    }

    // ── обновление yt-dlp ──
    private val gh = OkHttpClient.Builder().followRedirects(false).connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val ghFollow = gh.newBuilder().followRedirects(true).build()

    /** Done — поставлена новая версия, Latest — новее нет, Failed — проверить не удалось (нет связи, файл не сошёлся с суммой) */
    enum class Upd { Done, Latest, Failed }
    private var triedAt = 0L

    /** вышла новая версия — скачать, сверить сумму, поставить и перезапустить; force — не ждать суток (после ошибки) */
    suspend fun update(force: Boolean, byHand: Boolean = false): Upd {
        // «проверено» — только после ответа GitHub: раньше сбой сети съедал суточную проверку, а кнопка говорила «последняя
        // версия»; сбой не бросается дальше — иначе вместо «ролик закрыт автором» показывалась бы ошибка GitHub
        if (!byHand && System.currentTimeMillis() - triedAt < 600_000L) return Upd.Failed
        triedAt = System.currentTimeMillis()
        return try { download(force, byHand) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Journal.log("обновление yt-dlp: не вышло — ${e.javaClass.simpleName}"); Upd.Failed }
    }

    private suspend fun download(force: Boolean, byHand: Boolean): Upd = withContext(Dispatchers.IO) {
        val stamp = File(base, "yt-dlp.checked")
        val age = System.currentTimeMillis() - stamp.lastModified()
        if (stamp.exists() && age < (if (force) 600_000L else 86_400_000L)) return@withContext Upd.Latest
        val latest = gh.newCall(Request.Builder().url("https://github.com/yt-dlp/yt-dlp/releases/latest").build()).execute().use { r ->
            r.header("Location")?.substringAfterLast('/')
        } ?: return@withContext Upd.Failed
        val cur = version ?: File(base, "yt-dlp.version").takeIf { it.exists() }?.readText()?.trim()
        if (latest.isBlank()) return@withContext Upd.Failed
        if (cur == latest) { stamp.writeText(""); return@withContext Upd.Latest }
        val badFile = File(base, "yt-dlp.bad")
        if (!byHand && badFile.exists() && badFile.readText().trim() == latest) { stamp.writeText(""); return@withContext Upd.Latest } // уже пробовали: не запускается
        val dl = "https://github.com/yt-dlp/yt-dlp/releases/download/$latest"
        val sums = ghFollow.newCall(Request.Builder().url("$dl/SHA2-256SUMS").build()).execute().use { it.body?.string() } ?: return@withContext Upd.Failed
        val want = sums.lines().firstOrNull { it.trim().endsWith(" yt-dlp") }?.trim()?.split(Regex("\\s+"))?.firstOrNull()
            ?: return@withContext Upd.Failed
        val tmp = File(ctx.cacheDir, "yt-dlp.new")
        ghFollow.newCall(Request.Builder().url("$dl/yt-dlp").build()).execute().use { r ->
            if (!r.isSuccessful) return@withContext Upd.Failed
            // само — только то, что пролежало два дня: взломанный выпуск за это время снимают. После ошибки ролика и по кнопке — сразу
            val age2 = r.headers.getDate("Last-Modified")?.let { System.currentTimeMillis() - it.time }
            if (!force && (age2 == null || age2 < FRESH)) { stamp.writeText(""); return@withContext Upd.Latest }
            r.body?.byteStream()?.use { i -> tmp.outputStream().use { i.copyTo(it) } } ?: return@withContext Upd.Failed
        }
        val got = MessageDigest.getInstance("SHA-256").digest(tmp.readBytes()).joinToString("") { "%02x".format(it) }
        if (!got.equals(want, ignoreCase = true)) { tmp.delete(); return@withContext Upd.Failed } // повреждён или подменён — не ставим
        ytdlpFile.parentFile?.mkdirs()
        // ролик как раз открывается — дождаться: перезапуск оборвал бы его разбор
        kotlinx.coroutines.withTimeoutOrNull(60_000) { while (waiting.isNotEmpty()) delay(300) }
        prevFile.delete()
        if (ytdlpFile.exists() && !ytdlpFile.renameTo(prevFile)) return@withContext Upd.Failed
        if (!tmp.renameTo(ytdlpFile)) { tmp.copyTo(ytdlpFile, overwrite = true); tmp.delete() }
        startServer()
        if (kotlinx.coroutines.withTimeoutOrNull(30_000) { serverUp.await() } != true) {
            // новая не запустилась — вернуть прежнюю, иначе плеер не откроет ни одного ролика до следующего выпуска
            Journal.log("обновление yt-dlp: $latest не запускается — вернул прежнюю")
            back(); badFile.writeText(latest)
            startServer()
            kotlinx.coroutines.withTimeoutOrNull(30_000) { serverUp.await() }
            _state.value = St.Ready(version)
            return@withContext Upd.Failed
        }
        prevFile.delete(); badFile.delete()
        File(base, "yt-dlp.version").writeText(latest)
        stamp.writeText("")
        _state.value = St.Ready(version)
        Upd.Done
    }

    companion object {
        /** отказы, при которых помогает вход или другой клиент */
        private fun walls() = listOf(tr("Ролик с ограничением по возрасту: YouTube показывает его только после входа"), tr("Ролик закрыт автором"),
            tr("YouTube просит подтвердить, что вы не робот. Попробуйте позже"), tr("Ролик недоступен: удалён или закрыт в этой стране"), tr("Нужен вход в аккаунт YouTube"))
        fun friendly(e: String): String {
            val l = e.lowercase()
            return when {
                l.contains("sign in to confirm your age") || l.contains("age-restricted") -> tr("Ролик с ограничением по возрасту: YouTube показывает его только после входа")
                l.contains("private video") -> tr("Ролик закрыт автором")
                l.contains("members-only") || l.contains("join this channel") -> tr("Ролик только для спонсоров канала")
                l.contains("sign in to confirm") || l.contains("rate-limited") -> tr("YouTube просит подтвердить, что вы не робот. Попробуйте позже")
                l.contains("video unavailable") || l.contains("not available") -> tr("Ролик недоступен: удалён или закрыт в этой стране")
                l.contains("login") || l.contains("sign in") -> tr("Нужен вход в аккаунт YouTube")
                l.contains("unable to download") || l.contains("timed out") || l.contains("connection") || l.contains("network") -> tr("Нет связи с YouTube")
                else -> e.replace("ERROR: ", "").replace(Regex("\\[youtube] [\\w-]+: "), "").trim().take(220).ifEmpty { tr("YouTube не отдал ролик") }
            }
        }
    }
}
