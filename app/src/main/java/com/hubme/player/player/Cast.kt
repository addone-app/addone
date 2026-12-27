package com.hubme.player.player

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaError
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.hubme.player.Graph
import com.hubme.player.data.DirectFile
import com.hubme.player.data.Links
import com.hubme.player.data.Stream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import com.hubme.player.data.tr

/**
 * Трансляция на Chromecast, телевизоры с Google Cast и (с 1.24) телевизоры с DLNA: Samsung, LG и другие, где Google Cast
 * нет. Им — свой путь: поиск и команды в Dlna, плеер TvPlayer, ролик до 4K одним файлом (WebMix), эфир — HLS.
 *
 * Google Cast. Приёмник — стандартный от Google. До 1.17 ему
 * отдавалась ссылка YouTube, и он не мог её открыть: YouTube не разрешает читать поток с чужой страницы, а приёмник —
 * страница. Теперь ролик раздаёт сам телефон (CastServer), а что именно — собирает CastFeed.
 *
 * Телефон — пульт: «Пауза», перемотка, скорость, «Следующий», очередь, шторка и кнопки громкости действуют на телевизор
 * (Engine, пока `castTo` не пусто). Отключились — ролик продолжается на телефоне с того же места.
 */
@OptIn(UnstableApi::class)
object Cast {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var cc: CastContext? = null
    private var ctx: Context? = null
    private var gcast: CastPlayer? = null
    /** телевизор с DLNA, если подключены к нему */
    private var dlna: TvPlayer? = null
    val player: Player? get() = dlna ?: gcast
    /** подключённому телевизору ролик идёт файлами WebM (до 4K) */
    val webm get() = dlna?.tv?.webm == true
    private var router: MediaRouter? = null
    private val selector = MediaRouteSelector.Builder()
        .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)).build()
    /** строка в списке «Транслировать на…» */
    class Dev(val name: String, val about: String, val on: Boolean, val go: () -> Unit)
    private val _devices = MutableStateFlow<List<Dev>>(emptyList())
    val devices: StateFlow<List<Dev>> = _devices.asStateFlow()
    private var tvs: List<Dlna.Tv> = emptyList()
    val available get() = ctx != null

    private val cb = object : MediaRouter.Callback() {
        override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
    }

    /** без Google Play Services — просто без трансляции */
    fun init(ctx: Context) {
        this.ctx = ctx
        try {
            @Suppress("DEPRECATION")
            val c = CastContext.getSharedInstance(ctx)
            cc = c
            router = MediaRouter.getInstance(ctx)
            c.sessionManager.addSessionManagerListener(sessions, CastSession::class.java)
            gcast = CastPlayer(c, Converter).apply {
                setSessionAvailabilityListener(object : SessionAvailabilityListener {
                    override fun onCastSessionAvailable() {
                        val s = c.sessionManager.currentCastSession
                        client = s?.remoteMediaClient?.also { it.registerCallback(tv) }
                        Graph.engine.toCast(s?.castDevice?.friendlyName ?: tr("телевизор"))
                    }
                    override fun onCastSessionUnavailable() {
                        client?.unregisterCallback(tv); client = null
                        if (dlna != null) return // перешли на телевизор с DLNA: трансляция продолжается там
                        forget()
                        Graph.engine.fromCast(lastPos)
                    }
                })
            }
        } catch (e: Exception) { Graph.engine.trace("трансляция недоступна: ${e.message}") }
    }

    /** искать устройства, пока открыт выбор (поиск расходует батарею — только тогда) */
    private var scanning = false
    private var fg = true
    fun startScan() { scanning = true; tvs = tvs.filter { it.id == dlna?.tv?.id }; scan(); refresh() }
    fun stopScan() { scanning = false; scan() }
    /** приложение ушло в фон с открытым выбором — поиск тоже останавливается, вернулись — снова */
    fun foreground(on: Boolean) { fg = on; scan() }
    private fun scan() {
        val go = scanning && fg
        router?.let { r -> if (go) r.addCallback(selector, cb, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY) else r.removeCallback(cb) }
        look?.cancel(); look = null
        if (go) look = scope.launch { lookAround() }
    }
    private fun refresh() {
        val cast = router?.routes.orEmpty().filter { !it.isDefault && it.isEnabled && it.matchesSelector(selector) }
            .map { r -> Dev(r.name, r.description?.takeIf { it.isNotBlank() } ?: "Chromecast", r.isSelected && dlna == null) { leaveTv(); router?.selectRoute(r) } }
        // телевизор с Google Cast отвечает и как DLNA — вторая строка ни к чему: Chromecast умеет больше
        _devices.value = cast + tvs.filter { t -> cast.none { it.name == t.name } }.map { t -> Dev(t.name, t.model, dlna?.tv?.id == t.id) { connect(t) } }
    }
    fun disconnect() { if (dlna != null) finish(true) else cc?.sessionManager?.endCurrentSession(true) }

    // ── телевизоры с DLNA ──
    private var look: Job? = null
    private var joining: Job? = null
    /** Wi‑Fi (или кабель): соединения с телевизором — только через него, даже если интернет сейчас по мобильной сети */
    private fun home(): android.net.Network? {
        val cm = ctx?.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { n -> cm.getNetworkCapabilities(n)?.let { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) } == true }
    }
    /** VPN забирает себе все соединения приложения — телевизор в домашней сети из‑за него может быть не виден */
    val vpn: Boolean get() { val cm = ctx?.getSystemService(ConnectivityManager::class.java) ?: return false; return cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    private val dial = Dlna.Dial { host, port ->
        java.net.Socket().apply {
            if (!host.isLoopbackAddress) try { home()?.bindSocket(this) } catch (_: java.io.IOException) { }
            try { connect(java.net.InetSocketAddress(host, port), 4000) } catch (e: java.io.IOException) { close(); throw e }
        }
    }
    /** ищем, пока список открыт: телевизор могли включить уже после */
    private suspend fun lookAround() = coroutineScope {
        // телевизор, который уже находили, — сразу, без поиска
        Graph.prefs.get("tvSeen", emptyList<String>()).forEach { u -> launch { try { found(InetAddress.getByName(java.net.URI(u).host), u, known = true) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { } } }
        var round = 0
        while (true) {
            val net = home()
            if (net == null) { if (round++ == 0) Graph.engine.trace("поиск телевизоров: нет Wi-Fi"); delay(2000); continue }
            val my = ctx?.getSystemService(ConnectivityManager::class.java)?.getLinkProperties(net)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address } as Inet4Address?
            val job = currentCoroutineContext()[Job]
            val stop = { job?.isActive == false }
            // VPN без разрешённых исключений не даёт выйти мимо него — тогда как есть
            var tied = true
            val tie = { s: java.net.Socket -> try { net.bindSocket(s) } catch (_: java.io.IOException) { tied = false } }
            val hits = java.util.concurrent.atomic.AtomicInteger()
            val ssdp = async(Dispatchers.IO) {
                try {
                    java.net.MulticastSocket(java.net.InetSocketAddress(my, 0)).use { s ->
                        try { net.bindSocket(s) } catch (_: java.io.IOException) { tied = false }
                        if (my != null) NetworkInterface.getByInetAddress(my)?.let { s.networkInterface = it }
                        s.timeToLive = 2
                        Dlna.search(s, 4000, stop) { host, url -> hits.incrementAndGet(); scope.launch { found(host, url) } }
                    }
                } catch (e: Exception) { Graph.engine.trace("поиск телевизоров: ${e.javaClass.simpleName} ${e.message?.take(60)}") }
            }
            delay(1200)
            val near = java.util.concurrent.atomic.AtomicInteger()
            if ((round == 0 || tvs.isEmpty()) && my != null) withContext(Dispatchers.IO) {
                try { Dlna.scan(my, tie, stop = stop) { host, url -> near.incrementAndGet(); scope.launch { found(host, url) } } }
                catch (e: Exception) { Graph.engine.trace("поиск по адресам: ${e.javaClass.simpleName} ${e.message?.take(60)}") }
            }
            ssdp.await()
            if (round++ < 2) Graph.engine.trace("поиск телевизоров: на запрос ответили ${hits.get()}, по адресам — ${near.get()}, VPN: ${if (vpn) "да" else "нет"}${if (tied) "" else ", мимо него не пускает"}")
            delay(3000)
        }
    }
    internal suspend fun found(host: InetAddress, url: String, known: Boolean = false) {
        val t = withContext(Dispatchers.IO) { try { Dlna.read(host, url, dial) } catch (e: Exception) { if (!known) Graph.engine.trace("телевизор: описание — ${e.javaClass.simpleName} ${e.message?.take(60)}"); null } } ?: return
        Graph.prefs.get("tvSeen", emptyList<String>()).let { l -> if (l.firstOrNull() != url) Graph.prefs.put("tvSeen", (listOf(url) + (l - url)).take(3)) }
        if (tvs.none { it.id == t.id }) Graph.engine.trace("телевизор найден: ${t.model}, 4K=${t.uhd}, webm=${t.webm}")
        tvs = if (tvs.any { it.id == t.id }) tvs.map { if (it.id == t.id) t else it } else tvs + t // место в списке не меняется: под пальцем не подменить
        refresh()
    }
    fun connect(t: Dlna.Tv) {
        joining?.cancel()
        joining = scope.launch {
            val p = TvPlayer(t, dial, Watch())
            if (!p.hello()) { p.drop(false); Graph.engine.flash(tr("Не удалось подключиться к телевизору. Попробуйте ещё раз")); return@launch }
            if (gcast?.isCastSessionAvailable == true) cc?.sessionManager?.endCurrentSession(true)
            dlna?.let { it.drop(it.tv.id != t.id); forget() }
            dlna = p; cap = null; stalls.clear()
            Graph.engine.listenTv(p)
            Graph.engine.toCast(t.name)
            refresh()
        }
    }
    /** уходим к другому приёмнику */
    private fun leaveTv() { if (dlna != null) finish(true) }
    private fun finish(stop: Boolean) {
        val p = dlna ?: return
        val at = pos()
        p.drop(stop)
        dlna = null
        forget()
        Graph.engine.fromCast(at)
        refresh()
    }
    /** что говорит телевизор с DLNA; прежний, уже отпущенный, не слушаем */
    private class Watch : TvPlayer.Events {
        private val mine get() = sent
        override fun started() { if (mine && !took) { took = true; job?.cancel(); Graph.engine.trace("трансляция: телевизор играет"); Graph.engine.castRate() } }
        override fun ended() { if (mine) { sent = false; Graph.engine.castEnded() } }
        override fun failed(why: String) = Cast.failed(why)
        override fun closed() { if (dlna != null) finish(false) }
        override fun stalled() = Cast.stalled()
    }
    /** потолок качества, если сеть не успевает: телевизор сам качество не снижает */
    private var cap: Int? = null
    private val stalls = ArrayDeque<Long>()
    private fun stalled() {
        val sh = show ?: return
        val now = SystemClock.elapsedRealtime()
        stalls.addLast(now); while (stalls.isNotEmpty() && now - stalls.first() > 90_000) stalls.removeFirst()
        Graph.engine.trace("трансляция: телевизор ждёт данных (${stalls.size})")
        if (stalls.size < 2 || way != 0) return
        val h = shown ?: return
        val next = sh.st.webm.filter { it.height > 0 }.map { Engine.qh(it.width, it.height) }.distinct().filter { it < h }.maxOrNull() ?: return
        cap = next; stalls.clear()
        Graph.engine.flash(tr("Сеть не успевает — на телевизоре {0}p", next))
        play(0, pos())
    }
    /** качество, которое сейчас на телевизоре с DLNA */
    private var shown: Int? = null

    private val sessions = object : SessionManagerListener<CastSession> {
        override fun onSessionStartFailed(s: CastSession, e: Int) {
            Graph.engine.trace("трансляция: не подключился, код $e")
            Graph.engine.flash(tr("Не удалось подключиться к телевизору. Попробуйте ещё раз"))
        }
        override fun onSessionStarting(s: CastSession) = Unit
        override fun onSessionStarted(s: CastSession, id: String) = Unit
        override fun onSessionEnding(s: CastSession) = Unit
        override fun onSessionEnded(s: CastSession, e: Int) = Unit
        override fun onSessionResuming(s: CastSession, id: String) = Unit
        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = Unit
        override fun onSessionResumeFailed(s: CastSession, e: Int) = Unit
        override fun onSessionSuspended(s: CastSession, why: Int) = Unit
    }

    // ── ролик на телевизоре ──
    private class Show(val st: Stream, val title: String, val lang: String?, /** null — лучшее для этого телевизора */ val maxH: Int?)
    private class Tag(val live: Boolean, val packedAudio: Boolean)
    @Volatile private var show: Show? = null
    private var client: RemoteMediaClient? = null
    private var job: Job? = null
    /** чем пробуем: 0 — DASH (телевизору с DLNA — один файл WebM до 4K), 1 — HLS, 2 — один файл 360p */
    private var way = 0
    /** ролик отдан телевизору, ждём его ответа */
    private var sent = false
    /** телевизор взялся за него (не IDLE) — с этого момента IDLE что-то значит */
    private var took = false
    private var startAt = 0L
    private var renewId: String? = null
    private var renews = 0
    /** последнее известное место на телевизоре, мс */
    var lastPos = 0L; private set
    /** место для шкалы: пока телевизор ролик не открыл — то, с которого он начнёт */
    fun pos(): Long = if (took) player?.currentPosition ?: lastPos else lastPos
    /** какой ролик на телевизоре */
    val nowId: String? get() = show?.st?.id

    private val server = CastServer({ Graph.engine.mediaHttp.newCall(it) }, log = { Graph.engine.trace(it) })

    /** отдать ролик на телевизор с места startMs; lang — язык звука, maxH — потолок качества */
    fun load(st: Stream, title: String, startMs: Long, lang: String?, maxH: Int?) {
        if (player == null) return
        if (renewId != st.id) { renewId = st.id; renews = 0 }
        show = Show(st, title, lang, maxH)
        lastPos = startMs.coerceAtLeast(0)
        play(0, lastPos)
    }

    private fun play(from: Int, pos: Long) {
        val sh = show ?: return
        job?.cancel()
        sent = false; took = false; startAt = pos
        hold(true)
        job = scope.launch {
            val addr = lan()
            if (addr == null) { Graph.engine.castFailed(tr("Телефон не в Wi‑Fi: подключите его к той же сети, что и телевизор")); return@launch }
            var item: MediaItem? = null
            way = from
            while (way < WAYS) {
                item = try { build(sh, way, addr) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Graph.engine.trace("трансляция: ${NAMES[way]} — ${e.javaClass.simpleName}"); null }
                if (item != null) break
                way++
            }
            val p = player
            if (item == null || p == null) { giveUp(tr("Этот ролик телевизору передать нельзя")); return@launch }
            Graph.engine.trace("трансляция: ${sh.st.id} — ${NAMES[way]}, с ${pos / 1000} с")
            // эфир — без указания места: тогда приёмник начинает с живого края, а с нулём (так шлёт библиотека) — с начала окна
            val c = client
            val d = dlna
            if (d != null) {
                val m = item.localConfiguration!!
                d.open(item, m.uri.toString(), m.mimeType ?: MimeTypes.VIDEO_MP4, sh.title, sh.st.thumb ?: Links.thumb(sh.st.id, true), if (sh.st.live) 0L else ((sh.st.duration ?: 0.0) * 1000).toLong(), pos)
            } else if (sh.st.live && c != null) c.queueLoad(arrayOf(Converter.toMediaQueueItem(item)), 0, MediaStatus.REPEAT_MODE_REPEAT_OFF, null)
            else { p.setMediaItem(item, pos); p.prepare(); p.playWhenReady = true }
            sent = true
            // приёмник молчит — чаще всего телевизор не видит телефон (гостевая сеть, изоляция клиентов в роутере)
            delay(25_000)
            if (!took) failed("нет ответа")
        }
    }

    /** собрать то, что отдадим; null — этим способом нельзя */
    /**
     * Раздача — только этому телевизору. Трансляцию могли закончить, пока ролик готовился: тогда порт не оставляем
     */
    private suspend fun share(addr: InetAddress) {
        currentCoroutineContext().ensureActive()
        // библиотека Google отвечает только на главном потоке, а ролик готовится в фоне
        val tv = withContext(Dispatchers.Main) { peer() }
        server.start(addr, tv)
        if (!addr.isLoopbackAddress && show == null) { server.stop(); throw kotlinx.coroutines.CancellationException("трансляция закончилась") }
    }
    /** адрес приёмника */
    private fun peer(): Inet4Address? = (dlna?.tv?.host ?: cc?.sessionManager?.currentCastSession?.castDevice?.inetAddress) as? Inet4Address
    private suspend fun build(sh: Show, way: Int, addr: InetAddress): MediaItem? = withContext(Dispatchers.IO) {
        val st = sh.st
        val d = dlna?.tv
        val maxH = minOf(sh.maxH ?: if (d?.uhd == true) 2160 else 1080, cap ?: Int.MAX_VALUE)
        shown = null
        val (url, mime, tag) = when (way) {
            0 -> if (d != null) { if (d.webm) mix(st, sh.lang, maxH, addr)?.let { Triple(it, MimeTypes.VIDEO_WEBM, Tag(live = false, packedAudio = false)) } else null } else dash(st, sh.lang, maxH, addr)?.let { Triple(it, MimeTypes.APPLICATION_MPD, Tag(live = false, packedAudio = false)) }
            1 -> hls(st, sh.lang, maxH, addr)?.let { Triple(it.first, MimeTypes.APPLICATION_M3U8, Tag(st.live, it.second)) }
            else -> st.progressive?.takeIf { !st.live }?.let { u -> share(addr); val f = server.feed(st.headers, false); f.file("v.mp4", "video/mp4", u); Triple(f.url("v.mp4"), MimeTypes.VIDEO_MP4, Tag(false, false)) }
        } ?: return@withContext null
        MediaItem.Builder().setUri(url).setMediaId(st.id).setMimeType(mime).setTag(tag)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(sh.title).setArtist(st.channel ?: "YouTube").setArtworkUri(Uri.parse(st.thumb ?: Links.thumb(st.id, true))).build())
            .build()
    }

    /** обычный ролик: DASH из прямых файлов; в каждом сначала находим указатель кусков */
    internal suspend fun dash(st: Stream, lang: String?, maxH: Int, addr: InetAddress): String? = coroutineScope {
        if (st.live) return@coroutineScope null
        val a = CastFeed.audio(st.direct, lang) ?: return@coroutineScope null
        val vs = CastFeed.videos(st.direct, maxH)
        val ax = async(Dispatchers.IO) { head(st, a) }
        val found = vs.map { v -> async(Dispatchers.IO) { head(st, v)?.let { v to it.first } } }.awaitAll().filterNotNull()
        val (ai, ab) = ax.await() ?: return@coroutineScope null
        if (found.isEmpty()) return@coroutineScope null
        // указатель звука целиком — из него настоящая длина ролика
        val sidx = if (ab.size > ai.index.last) ab.copyOfRange(ai.index.first.toInt(), ai.index.last.toInt() + 1) else part(st, a.url, ai.index)
        val sec = sidx?.let { CastFeed.seconds(it) } ?: st.duration ?: return@coroutineScope null
        share(addr)
        val f = server.feed(st.headers, false)
        f.links = links(st)
        found.forEachIndexed { i, (v, _) -> f.file("v$i.mp4", "video/mp4", v.url) }
        f.file("a.mp4", "audio/mp4", a.url)
        whole(f.links!!)
        f.text("v.mpd", "application/dash+xml", CastFeed.mpd(sec, found.mapIndexed { i, (v, x) -> Triple(v, x, f.root + "v$i.mp4") }, Triple(a, ai, f.root + "a.mp4")))
        f.url("v.mpd")
    }

    /** телевизору с DLNA: видео VP9 и звук Opus одним файлом WebM, до 4K; указатели — из начала обоих файлов */
    internal suspend fun mix(st: Stream, lang: String?, maxH: Int, addr: InetAddress): String? = coroutineScope {
        if (st.live) return@coroutineScope null
        val a = CastFeed.audio(st.webm, lang) ?: return@coroutineScope null
        val v = CastFeed.best(st.webm, maxH) ?: return@coroutineScope null
        val ax = async(Dispatchers.IO) { webHead(st, a) }
        val vx = webHead(st, v) ?: return@coroutineScope null
        val m = WebMix.make(vx, ax.await() ?: return@coroutineScope null) ?: return@coroutineScope null
        share(addr)
        val f = server.feed(st.headers, false)
        f.links = links(st)
        f.mix("v.webm", m, v.url, a.url)
        whole(f.links!!)
        shown = Engine.qh(v.width, v.height)
        Graph.engine.trace("трансляция: ${shown}p${if (v.hdr) " HDR" else ""} ${v.fps} к/с, ${v.bitrate / 1000} кбит/с")
        f.url("v.webm")
    }
    private fun links(st: Stream) = CastLinks(Graph.engine.mediaHttp, st.headers, { Graph.engine.trace("трансляция: $it") }) {
        try { runBlocking { Graph.ytdlp.resolve(st.id) }.let { n -> (n.webm + n.direct).map { it.url } } } catch (e: Exception) { Graph.engine.trace("трансляция: ссылки — ${e.message?.take(80)}"); null }
    }
    /** YouTube отдаёт только начало ролика? С начала — меняем ссылки, пока оно идёт; с середины — сперва ссылки, потом показ */
    private suspend fun whole(l: CastLinks) {
        val x = scope.async(Dispatchers.IO) { l.check() }
        if (startAt > 40_000) withTimeoutOrNull(20_000) { x.await() }
    }
    private fun webHead(st: Stream, f: DirectFile): WebMix.Src? {
        val b = part(st, f.url, 0L..8191L) ?: return null
        val n = WebMix.need(b) ?: return null
        return WebMix.parse(if (n <= b.size) b else part(st, f.url, 0L..(n - 1L)) ?: return null)
    }

    /** эфир и запасной путь: HLS через телефон; второе — звук отдельными кусками */
    internal suspend fun hls(st: Stream, lang: String?, maxH: Int, addr: InetAddress): Pair<String, Boolean>? = withContext(Dispatchers.IO) {
        val u = st.hls ?: return@withContext null
        val text = Graph.engine.mediaHttp.newCall(request(st, u).build()).execute().use { if (it.isSuccessful) it.body?.string() else { Graph.engine.trace("трансляция: список — YouTube ответил ${it.code}"); null } } ?: return@withContext null
        share(addr)
        val f = server.feed(st.headers, st.live)
        val m = CastFeed.master(text, lang, maxH) { url, audio -> f.hls(url, audio, list = true) } ?: return@withContext null
        f.text("m.m3u8", CastServer.M3U8, m.text)
        f.url("m.m3u8") to m.splitAudio
    }

    private fun request(st: Stream, url: String) = Request.Builder().url(url).apply { st.headers.forEach { (k, v) -> header(k, v) } }
    private fun part(st: Stream, url: String, r: LongRange): ByteArray? = try {
        Graph.engine.mediaHttp.newCall(request(st, url).header("Range", "bytes=${r.first}-${r.last}").header("Accept-Encoding", "identity").build()).execute().use { if (it.code == 206) it.body?.bytes() else { Graph.engine.trace("трансляция: файл — YouTube ответил ${it.code}"); null } }
    } catch (e: java.io.IOException) { Graph.engine.trace("трансляция: файл — ${e.javaClass.simpleName} ${e.message?.take(60)}"); null }
    private fun head(st: Stream, f: DirectFile): Pair<CastFeed.Index, ByteArray>? = part(st, f.url, 0L..4095L)?.let { b -> CastFeed.index(b)?.let { it to b } }

    /** ответы телевизора: библиотека (CastPlayer) не сообщает ни конец ролика, ни отказ — слушаем сами */
    private val tv = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val c = client ?: return
            if (!sent) return
            when (c.playerState) {
                MediaStatus.PLAYER_STATE_IDLE -> if (took) when (c.idleReason) {
                    MediaStatus.IDLE_REASON_FINISHED -> { sent = false; Graph.engine.castEnded() }
                    MediaStatus.IDLE_REASON_ERROR -> failed("ошибка воспроизведения")
                }
                MediaStatus.PLAYER_STATE_PLAYING, MediaStatus.PLAYER_STATE_PAUSED -> {
                    if (!took) { took = true; Graph.engine.trace("трансляция: телевизор играет"); Graph.engine.castRate() }
                    tick()
                }
                MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> Unit
            }
        }
        override fun onMediaError(e: MediaError) { if (sent) failed("${e.type ?: ""} ${e.reason ?: ""} ${e.detailedErrorCode ?: ""}".trim()) }
    }

    /** запомнить место (раз в секунду — Engine, и с каждым ответом телевизора) */
    fun tick() { if (took) player?.currentPosition?.takeIf { it > 0 }?.let { lastPos = it } }

    private fun failed(why: String) {
        if (!sent) return
        sent = false
        job?.cancel()
        val reached = server.hits > 0
        Graph.engine.trace("трансляция: ${NAMES[way]} не пошёл — $why, запросов ${server.hits}")
        when {
            // уже играло: скорее всего, ссылки YouTube устарели (живут 6 ч) — свежие, с того же места
            took && lastPos - startAt > 10_000 && renews < 3 -> { renews++; Graph.engine.recast(lastPos, fresh = true) }
            !reached -> giveUp(tr("Телевизор не видит телефон. Проверьте, что они в одной сети Wi‑Fi — не в гостевой"), again = false)
            way < WAYS - 1 -> play(way + 1, lastPos)
            else -> giveUp(tr("Телевизор не открыл этот ролик"))
        }
    }
    /** again — ещё одна попытка со свежими ссылками YouTube, потом говорим, в чём дело */
    private fun giveUp(msg: String, again: Boolean = true) {
        sent = false
        if (again && renews == 0) { renews++; Graph.engine.recast(lastPos, fresh = true) } else { hold(false); Graph.engine.castFailed(msg) }
    }

    /** убрать ролик с телевизора, трансляция остаётся */
    fun clear() { job?.cancel(); sent = false; show = null; dlna?.let { it.close(); hold(false); return }; player?.stop(); player?.clearMediaItems(); hold(false) }
    private fun forget() { job?.cancel(); sent = false; took = false; show = null; server.stop() /* show — раньше stop: см. share */; hold(false) }

    // ── телефон не засыпает, пока телевизор берёт у него ролик; пауза дольше 10 мин — отпускаем (батарея) ──
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var idle: Job? = null
    @SuppressLint("WakelockTimeout")
    private fun hold(on: Boolean) {
        idle?.cancel(); idle = null
        val c = ctx ?: return
        if (on) {
            if (wake == null) wake = c.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hubme:cast")?.apply { setReferenceCounted(false) }
            @Suppress("DEPRECATION")
            if (wifi == null) wifi = c.getSystemService(WifiManager::class.java)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "hubme:cast")?.apply { setReferenceCounted(false) }
            wake?.acquire(); wifi?.acquire()
        } else {
            wake?.takeIf { it.isHeld }?.release(); wifi?.takeIf { it.isHeld }?.release()
        }
    }
    fun playing(on: Boolean) {
        if (on) hold(true)
        else if (wake?.isHeld == true && idle == null) idle = scope.launch { delay(10 * 60_000L); idle = null; Graph.engine.trace("трансляция: пауза 10 мин — телефон может спать"); hold(false) }
    }

    /** адрес телефона в той же сети, где телевизор (не VPN и не мобильная сеть) */
    private fun lan(): InetAddress? {
        val tv = peer()
        if (tv != null) try {
            for (n in NetworkInterface.getNetworkInterfaces()) if (n.isUp && !n.isLoopback && !n.isPointToPoint) for (a in n.interfaceAddresses) {
                val my = a.address as? Inet4Address ?: continue
                if (sameNet(my.address, tv.address, a.networkPrefixLength.toInt())) return my
            }
        } catch (_: java.net.SocketException) { }
        val cm = ctx?.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstNotNullOfOrNull { n ->
            val k = cm.getNetworkCapabilities(n) ?: return@firstNotNullOfOrNull null
            if (k.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || !(k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || k.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return@firstNotNullOfOrNull null
            cm.getLinkProperties(n)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }
        }
    }
    internal fun sameNet(a: ByteArray, b: ByteArray, prefix: Int): Boolean {
        val i = { x: ByteArray -> x.fold(0L) { s, v -> (s shl 8) or (v.toLong() and 0xff) } }
        val mask = if (prefix <= 0) return false else (0xffffffffL shl (32 - prefix.coerceAtMost(32))) and 0xffffffffL
        return (i(a) and mask) == (i(b) and mask)
    }

    private const val WAYS = 3
    private val NAMES get() = arrayOf(if (dlna != null) "WebM" else "DASH", "HLS", "файл 360p", "ничего")

    /** эфир помечаем эфиром, а формат кусков HLS называем прямо: приёмник его не угадывает (звук YouTube — отдельный AAC) */
    private object Converter : MediaItemConverter {
        private val def = DefaultMediaItemConverter()
        /** на телевизор мог что-то поставить другой телефон: там нет наших данных, и разбор бросает исключение */
        override fun toMediaItem(q: MediaQueueItem): MediaItem = try { def.toMediaItem(q) } catch (_: RuntimeException) { MediaItem.EMPTY }
        override fun toMediaQueueItem(item: MediaItem): MediaQueueItem = def.toMediaQueueItem(item).also { q ->
            val tag = item.localConfiguration?.tag as? Tag ?: return@also
            val w = q.media?.writer ?: return@also
            if (tag.live) w.setStreamType(MediaInfo.STREAM_TYPE_LIVE)
            if (item.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8) {
                w.setHlsSegmentFormat(if (tag.packedAudio) HlsSegmentFormat.AAC else HlsSegmentFormat.TS)
                w.setHlsVideoSegmentFormat(HlsVideoSegmentFormat.MPEG2_TS)
            }
        }
    }
}
