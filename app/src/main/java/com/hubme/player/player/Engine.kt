package com.hubme.player.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import com.hubme.player.Graph
import com.hubme.player.data.Fmt
import com.hubme.player.data.Links
import com.hubme.player.data.Stream
import com.hubme.player.data.Track
import com.hubme.player.data.YtError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit
import com.hubme.player.data.tr
import com.hubme.player.data.trn

/** откуда брать следующий ролик, когда очередь кончилась */
enum class AutoSource(private val ru: String, private val why: String) {
    Similar(trn("Похожие"), trn("что YouTube советует после последнего ролика")),
    Rec(trn("Из рекомендаций"), trn("нужен вход в аккаунт")),
    Subs(trn("Новое в подписках"), trn("нужен вход в аккаунт")),
    Off(trn("Не продолжать"), "");
    val label get() = tr(ru)
    val hint get() = if (why.isEmpty()) "" else tr(why)
}

data class AudioOpt(val lang: String?, val name: String, val original: Boolean)
/** субтитры: загруженные автором (в HLS) или автоматические YouTube (распознанные и автоперевод) */
data class SubOpt(val id: String, val lang: String, val name: String, val auto: Boolean)
data class Upnext(val forId: String, val src: AutoSource, val items: List<Track>, val loading: Boolean, val err: Boolean = false)
data class Bump(val d: Int, val at: Long)

@Serializable
private data class Saved(val queue: List<Track> = emptyList(), val cur: Int = 0)

/**
 * Сколько видео держать в памяти про запас. Обычно Media3 берёт до 144 МБ — на слабых телефонах (Android 8–10, приложению
 * дают 128–192 МБ) от этого оно падало; им — не больше трети. Памяти вдоволь — как было.
 */
internal fun roomFor(max: Long): Int = if (max >= 400L shl 20) C.LENGTH_UNSET else (max / 3).coerceIn(12L shl 20, 96L shl 20).toInt()

data class PState(
    val queue: List<Track> = emptyList(),
    val cur: Int = 0,
    val stream: Stream? = null,
    val busy: Boolean = false,
    /** паузу нажали, пока ролик готовился: откроется на паузе, вместо кружка ожидания — «играть» */
    val hold: Boolean = false,
    val err: String? = null,
    /** сети нет — ролик ждёт её и продолжит сам (вместо ошибки) */
    val offline: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val audioOnly: Boolean = false,
    /** "best" — до самого высокого качества ролика (до 4K), по скорости сети; "auto" — по экрану и сети; иначе ровно эта высота */
    val quality: String = "best",
    val lang: String? = null,
    val rate: Float = 1f,
    val heights: List<Int> = emptyList(),
    val nowHeight: Int = 0,
    val audios: List<AudioOpt> = emptyList(),
    val curLang: String? = null,
    val auto: AutoSource = AutoSource.Similar,
    val upnext: Upnext? = null,
    val watched: Map<String, Long> = emptyMap(),
    val note: String? = null,
    /** кнопка в подсказке: надпись и что сделать («Вернуть» после пропуска рекламы) */
    val noteAct: Pair<String, () -> Unit>? = null,
    /** пропускать рекламу внутри роликов (SponsorBlock, выключено по умолчанию) и где она в этом ролике */
    val skipAds: Boolean = false,
    val ads: List<com.hubme.player.data.Ad> = emptyList(),
    val bump: Bump? = null,
    val aspect: Float = 16f / 9f,
    val subs: List<SubOpt> = emptyList(),
    /** выбранные субтитры (язык); null — выключены */
    val subLang: String? = null,
    val subAuto: Boolean = false,
    val curSub: String? = null,
    /** повтор ролика */
    val repeat: Boolean = false,
    /** таймер сна: когда остановить (мс) или «когда ролик закончится» */
    val sleepAt: Long? = null,
    val sleepEnd: Boolean = false,
    /** что играло в этом запуске («Назад»): не предлагать снова в «Дальше само» */
    val recent: List<String> = emptyList(),
    /** шаг перемотки двойным касанием и кнопками, с */
    val step: Int = 10,
    /** удерживают палец на видео — временно 2×; [keep] — палец повели вниз: скорость останется и без него */
    val boost: Boolean = false,
    val keep: Boolean = false,
    /** 2× закреплены жестом до конца ролика; здесь — скорость, к которой вернёмся */
    val rateBack: Float? = null,
    /** ровная громкость (компрессор на звуке ролика) */
    val stable: Boolean = false,
    /** качество в мобильной сети: 0 — как на Wi-Fi, иначе потолок по высоте; onCell — сейчас мобильная (платная) сеть */
    val mobileCap: Int = 0,
    val onCell: Boolean = false,
    /** субтитры: размер (множитель) и фон (0 — тёмная плашка, 1 — полупрозрачная, 2 — без фона, с тенью) */
    val subSize: Float = 1f,
    val subBg: Int = 0,
    /** идёт трансляция — на это устройство (Chromecast) */
    val castTo: String? = null,
    /** включён телевизор ([Air]): queue[0] — передача, дальше — очередь человека, она ждёт */
    val air: OnAir? = null,
) {
    val track: Track? get() = queue.getOrNull(cur)
    val hasNext: Boolean get() = air != null || queue.size > 1 || (auto != AutoSource.Off && upnextList().isNotEmpty())
    /** то, что уже в очереди после текущего (поставили сами) */
    val upcoming: List<Track> get() = queue.drop(1)

    /** что сыграет, когда очередь кончится: без досмотренного, без того, что уже в очереди, без эфиров */
    fun upnextList(): List<Track> {
        val u = upnext ?: return emptyList()
        if (auto == AutoSource.Off || u.src != auto) return emptyList()
        val inQ = queue.mapTo(HashSet()) { it.id }
        val rec = recent.toHashSet()
        // и без того, что уже смотрел: история аккаунта, начатое где угодно (Repo.seen)
        val hist = Graph.repo.histIds.value
        return u.items.filter { it.id !in inQ && it.id !in rec && !it.live && !Graph.repo.seen(it, watched, hist, cur = null) }
    }
}

/** 1,25 · 0,75 · 2 */
fun rateLabel(r: Float): String = (if (r * 100 % 10 == 0f) "%.1f".format(java.util.Locale.US, r) else "%.2f".format(java.util.Locale.US, r)).removeSuffix(".0").let(com.hubme.player.data.Fmt::point)

fun qualityLabel(q: String) = when (q) { "auto" -> tr("Авто"); "best" -> tr("Лучшее"); else -> "${q}p" }
fun qualityBadge(h: Int): String? = when { h >= 4320 -> "8K"; h >= 2160 -> "4K"; h >= 1440 -> "2K"; h >= 720 -> "HD"; else -> null }

/**
 * Плеер: очередь, поток, качество, язык звука, «только звук», место в каждом ролике, досмотренное, «Дальше само».
 * Один ExoPlayer на всё приложение: экран, мини-плеер, «картинка в картинке», шторка и экран блокировки (PlaybackService)
 * управляют одним и тем же плеером — при складывании и разворачивании телефона ролик не перезапускается.
 */
@OptIn(UnstableApi::class)
class Engine(private val ctx: Context) {
    private val prefs = Graph.prefs
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _s = MutableStateFlow(
        PState(
            queue = prefs.get("queue", Saved()).queue,
            cur = prefs.get("queue", Saved()).cur,
            audioOnly = prefs.get("audio", false),
            quality = prefs.get("quality", "best"),
            lang = prefs.get<String?>("lang", null),
            rate = prefs.get("rate", 1f),
            auto = runCatching { AutoSource.valueOf(prefs.get("auto", "Similar")) }.getOrDefault(AutoSource.Similar),
            watched = prefs.get("watched", emptyMap()),
            subLang = prefs.get<String?>("subLang", null),
            subAuto = prefs.get("subAuto", false),
            step = prefs.get("step", 10),
            stable = prefs.get("stable", false),
            skipAds = prefs.get("skipAds", false),
            mobileCap = prefs.get("mobileCap", 0),
            subSize = prefs.get("subSize", 1f),
            subBg = prefs.get("subBg", 0),
        )
    )
    /** строка субтитров на экране сейчас (отдельно от общего состояния: меняется часто) */
    private val _cues = MutableStateFlow<String?>(null)
    val cues: StateFlow<String?> = _cues.asStateFlow()
    val state: StateFlow<PState> = _s.asStateFlow()
    private val s get() = _s.value

    /** заголовки для ссылок YouTube (их даёт yt-dlp вместе с потоком) */
    @Volatile private var headers: Map<String, String> = emptyMap()
    // подключение — не дольше 6 с, потом повтор (errorPolicy): зависшее соединение с сервером видео держало первый кадр 18 с
    internal val mediaHttp = Hedged(OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()) {
        trace("сервер молчал или отказал — ответил запасной")
    }
    /**
     * Скорость сети: с чего начать ролик. Последняя измеренная запоминается отдельно для Wi-Fi и мобильной сети —
     * следующий запуск сразу начинает с подходящего качества, а не с «среднего по стране».
     */
    private val meter: DefaultBandwidthMeter = DefaultBandwidthMeter.Builder(ctx).apply {
        val saved = prefs.get<Map<String, Long>>("bw", emptyMap())
        // не ниже 2,5 Мбит/с на Wi-Fi и 1,5 в мобильной сети: одна неудачная минута не должна открывать следующий ролик в 240p
        (saved["wifi"]?.let { (it * 8 / 10).coerceAtLeast(2_500_000L) } ?: 12_000_000L).let { setInitialBitrateEstimate(C.NETWORK_TYPE_WIFI, it); setInitialBitrateEstimate(C.NETWORK_TYPE_ETHERNET, it) }
        saved["cell"]?.let { v -> intArrayOf(C.NETWORK_TYPE_4G, C.NETWORK_TYPE_5G_NSA, C.NETWORK_TYPE_5G_SA).forEach { setInitialBitrateEstimate(it, (v * 8 / 10).coerceAtLeast(1_500_000L)) } }
    }.build()
    /**
     * «Лучшее» и «Авто» — подстройка под сеть (как у YouTube): ролик стартует с качества, которое сеть тянет прямо
     * сейчас, и поднимается через 3 с запаса (по умолчанию у ExoPlayer — 10 с); уже скачанное в низком качестве дальше
     * 5 с от места просмотра заменяется на высокое (вплоть до 4K; по умолчанию ExoPlayer заменяет только то, что ниже 720p). До 1.14 «Лучшее» всегда начинало с самого тяжёлого потока (4K) —
     * долгий старт и зависания на обычной сети.
     */
    /**
     * «Мягкий» потолок качества — мини-плеер (1080p) и окошко поверх приложений (720p). Раньше потолок ставился через
     * параметры выбора дорожек: плеер при этом сбрасывал уже скачанное и ролик замирал на 0,6–1,2 с — при каждом
     * сворачивании и разворачивании (замер 2026-12-22: «догрузка 622 мс» при уходе в окошко). Теперь потолок живёт
     * внутри самой подстройки: потоки выше него на несколько секунд помечаются недоступными, и следующий кусок просто
     * берётся из потока пониже — скачанное доигрывается, ролик не замирает. Сняли потолок — качество так же плавно
     * поднимается. Работает в «Лучшее» и «Авто»; явно выбранное качество не трогаем.
     */
    @Volatile private var softCap = Int.MAX_VALUE
    /** скорость сети прямо сейчас и временный потолок битрейта, когда она не тянет выбранное качество (SlowNet) */
    private val slowNet = SlowNet()
    @Volatile private var slowRate = Int.MAX_VALUE
    @Volatile private var slowUntil = 0L
    private inner class Capped(
        group: androidx.media3.common.TrackGroup, tracks: IntArray, type: Int, bw: androidx.media3.exoplayer.upstream.BandwidthMeter,
        checkpoints: com.google.common.collect.ImmutableList<AdaptiveTrackSelection.AdaptationCheckpoint>,
    ) : AdaptiveTrackSelection(group, tracks, type, bw, 3_000, 25_000, 5_000, 3839, 2159, BW_FRACTION,
        DEFAULT_BUFFERED_FRACTION_TO_LIVE_EDGE_FOR_QUALITY_INCREASE, checkpoints, androidx.media3.common.util.Clock.DEFAULT) {
        private fun hold() {
            val cap = softCap
            val slow = if (SystemClock.elapsedRealtime() < slowUntil) slowRate else Int.MAX_VALUE
            if (cap == Int.MAX_VALUE && slow == Int.MAX_VALUE) return
            for (i in 0 until length()) { val f = getFormat(i); if (f.height > 0 && (qh(f.width, f.height) > cap || f.bitrate > slow)) excludeTrack(i, 2_000) }
        }
        private var chunk: androidx.media3.exoplayer.source.chunk.Chunk? = null
        private var dropped: androidx.media3.exoplayer.source.chunk.Chunk? = null
        private var droppedNow = false
        private var chunkAt = 0L
        private var firstByteAt = 0L
        /** куда перемотали (или откуда начали): кусок, начатый раньше этого места, ExoPlayer менять не даёт */
        private var jumpUs = C.TIME_UNSET
        private var segment = C.TIME_UNSET
        private var drops = 0
        /**
         * Кусок не успевает — бросить и взять качество, которое сеть тянет сейчас. Потолок держится 15 с: оценка сети у
         * ExoPlayer ещё помнит прежнюю скорость и без него снова выбрала бы 4K. Один кусок бросаем не больше двух раз.
         */
        override fun shouldCancelChunkLoad(
            playbackPositionUs: Long, loadingChunk: androidx.media3.exoplayer.source.chunk.Chunk,
            queue: List<androidx.media3.exoplayer.source.chunk.MediaChunk>,
        ): Boolean {
            val cur = loadingChunk.trackFormat
            if (cur.height <= 0) return false
            val now = SystemClock.elapsedRealtime()
            // отмена идёт не мгновенно, плеер успевает спросить ещё раз про тот же кусок — решение уже принято
            if (loadingChunk === dropped) return droppedNow
            if (loadingChunk !== chunk) { chunk = loadingChunk; chunkAt = now; firstByteAt = 0 }
            val loaded = loadingChunk.bytesLoaded()
            if (firstByteAt == 0L && loaded > 0) firstByteAt = now
            if (loadingChunk.startTimeUs != segment) { segment = loadingChunk.startTimeUs; drops = 0 }
            if (drops >= 2 || now - chunkAt < SlowNet.MIN_MS) return false
            val bps = if (firstByteAt > 0) slowNet.bps(firstByteAt, now) else 0L
            val ahead = (loadingChunk.startTimeUs - playbackPositionUs) / 1000
            val inside = jumpUs != C.TIME_UNSET && loadingChunk.startTimeUs < jumpUs
            if (inside && s.stream?.live == true) return false
            val rates = (0 until length()).map { getFormat(it).bitrate }
            val low = (if (firstByteAt == 0L) SlowNet.silent(rates, cur.bitrate, ahead, now - chunkAt)
                else SlowNet.lower(rates, cur.bitrate, (loadingChunk.endTimeUs - loadingChunk.startTimeUs) / 1000, ahead, loaded, now - firstByteAt, bps)) ?: return false
            drops++; dropped = loadingChunk
            slowRate = low; slowUntil = now + 15_000
            val to = (0 until length()).map { getFormat(it) }.firstOrNull { it.bitrate == low }
            trace("сеть не тянет ${qh(cur.width, cur.height)}p (сейчас ${"%.1f".format(bps / 1e6)} Мбит/с, скачано ${loaded / 1024} КБ, запас ${ahead / 1000} с) — беру ${to?.let { qh(it.width, it.height) }}p")
            /* Перемотка попала в середину куска: ExoPlayer не даёт сменить качество такого куска, даже брошенного
               (HlsChunkSource.shouldForceKeepCurrentTrackSelection) — качал бы 4K снова. Встаём на начало этого же куска:
               плеер забывает его и выбирает заново, уже под потолком. */
            if (inside) restart((loadingChunk.startTimeUs + 999) / 1000)
            droppedNow = !inside
            return droppedNow
        }
        override fun updateSelectedTrack(
            playbackPositionUs: Long, bufferedDurationUs: Long, availableDurationUs: Long,
            queue: List<androidx.media3.exoplayer.source.chunk.MediaChunk>, mediaChunkIterators: Array<out androidx.media3.exoplayer.source.chunk.MediaChunkIterator>,
        ) {
            hold()
            // старт и перемотка на нескачанное: первый кусок должен прийти примерно за 2 с — качество поднимется со следующих
            if (queue.isEmpty()) jumpUs = playbackPositionUs + maxOf(0L, bufferedDurationUs)
            if (queue.isEmpty() && bufferedDurationUs <= 0) {
                val first = meter.bitrateEstimate * START_FRACTION
                for (i in 0 until length()) { val f = getFormat(i); if (f.height > 0 && f.bitrate > first) excludeTrack(i, 300) }
            }
            super.updateSelectedTrack(playbackPositionUs, bufferedDurationUs, availableDurationUs, queue, mediaChunkIterators)
        }
        override fun evaluateQueueSize(playbackPositionUs: Long, queue: List<androidx.media3.exoplayer.source.chunk.MediaChunk>): Int {
            hold(); return super.evaluateQueueSize(playbackPositionUs, queue)
        }

    }
    private fun restart(startMs: Long) {
        val id = s.stream?.id
        scope.launch {
            val pos = player.currentPosition
            // за это время могли перемотать ещё раз или открыть другой ролик
            if (s.stream?.id != id || player.playbackState != Player.STATE_BUFFERING || pos < startMs || pos - startMs > 12_000) return@launch
            player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
            player.seekTo(startMs)
            // только что пропустили рекламу, а начало куска — ещё в ней: как докачается место после рекламы, сразу на него
            val ad = adDone?.takeIf { System.currentTimeMillis() - it.second < 15_000 }?.first?.takeIf { startMs in it.from until it.to } ?: return@launch
            repeat(250) {
                delay(60)
                if (s.stream?.id != id || ad in keptAds) return@launch
                if (player.bufferedPosition > ad.to + 500) {
                    if (player.currentPosition in ad.from until ad.to) { trace("реклама: остаток куска, ${Fmt.clock(player.currentPosition / 1000.0)} → ${Fmt.clock(ad.to / 1000.0)}"); player.seekTo(ad.to) }
                    return@launch
                }
            }
        }
    }
    private val trackSelector = DefaultTrackSelector(ctx, object : AdaptiveTrackSelection.Factory(3_000, 25_000, 5_000, 3839, 2159, BW_FRACTION) {
        override fun createAdaptiveTrackSelection(
            group: androidx.media3.common.TrackGroup, tracks: IntArray, type: Int, bandwidthMeter: androidx.media3.exoplayer.upstream.BandwidthMeter,
            adaptationCheckpoints: com.google.common.collect.ImmutableList<AdaptiveTrackSelection.AdaptationCheckpoint>,
        ): AdaptiveTrackSelection = Capped(group, tracks, type, bandwidthMeter, adaptationCheckpoints)
    })

    /** откуда плеер берёт данные: списки HLS — из памяти (Playlists), прямые файлы YouTube — кусками, скачанное — из кеша загрузок */
    private val dataFactory: androidx.media3.datasource.DataSource.Factory =
        ResolvingDataSource.Factory(OkHttpDataSource.Factory(mediaHttp).setUserAgent(UA).setTransferListener(slowNet)) { spec ->
            val h = headers
            if (h.isEmpty()) spec else spec.withAdditionalHeaders(h)
        }.let { f -> androidx.media3.datasource.DataSource.Factory { PlaylistDataSource(ChunkedDataSource(f.createDataSource())) } }
            // скачанное — из кеша загрузок (без сети); остальное мимо него, в кеш не пишем
            .let { up -> androidx.media3.datasource.cache.CacheDataSource.Factory().setCache(Downloads.cache).setUpstreamDataSourceFactory(up).setCacheWriteDataSinkFactory(null) }
    // кусок не скачался — до 6 повторов (≈15 с) прежде чем считать это ошибкой: короткие провалы сети ролик не роняют
    /**
     * …а на «403/410» повторов нет: ссылка YouTube устарела или отозвана, та же ссылка не оживёт — сразу свежий разбор
     * (onError). Замер 2026-12-22: сохранённая ссылка на звук отвечала 403, шесть повторов держали ролик 15 с.
     */
    private val errorPolicy = object : DefaultLoadErrorHandlingPolicy(6) {
        override fun getRetryDelayMsFor(loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (httpCode(loadErrorInfo.exception).let { it == 403 || it == 410 }) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
    }
    private val sourceFactory = DefaultMediaSourceFactory(dataFactory).setLoadErrorHandlingPolicy(errorPolicy)

    val player: ExoPlayer = ExoPlayer.Builder(ctx)
        .setRenderersFactory(DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))
        .setTrackSelector(trackSelector)
        .setBandwidthMeter(meter)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 60_000, 900, 2_000).setTargetBufferBytes(roomFor(Runtime.getRuntime().maxMemory())).build())
        .setMediaSourceFactory(sourceFactory)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()

    /** плеер для шторки, экрана блокировки и наушников: «вперёд/назад» — по нашей очереди */
    private val phoneSession: Player = SessionPlayer(player, this)
    private var tvSession: SessionPlayer? = null
    /** …а во время трансляции шторка, экран блокировки и кнопки громкости управляют телевизором (PlaybackService) */
    val sessionPlayer: Player get() = (if (s.castTo != null) Cast.player?.let { c -> tvSession?.takeIf { it.wrappedPlayer === c } ?: SessionPlayer(c, this).also { tvSession = it } } else null) ?: phoneSession

    // выше init: watchNetwork() ставит online там же, а объявление ниже по файлу возвращало «сеть есть» (аудит 1.18)
    @Volatile var online = true; private set
    // тоже выше init: watchAds() запускается там же и сразу
    /** отрезки, которые вы попросили вернуть: в этом ролике больше не пропускаются */
    private val keptAds = HashSet<com.hubme.player.data.Ad>()
    /** что и когда пропустили: перемотка на медленной сети может встать на начало куска, снова внутрь рекламы — второй раз не прыгаем */
    private var adDone: Pair<com.hubme.player.data.Ad, Long>? = null
    private var adJob: Job? = null
    /** ролик не загрузился из-за сети — загрузим сам, когда она появится (на паузе или нет — PState.hold) */
    private var pendingLoad = false

    init {
        if (prefs.get("qmodel", 1) < 2) {
            val sv = prefs.get("queue", Saved())
            _s.update { it.copy(queue = listOfNotNull(sv.queue.getOrNull(sv.cur)), cur = 0) }
            saveQueue(); prefs.put("qmodel", 2)
        }
        player.playbackParameters = player.playbackParameters.withSpeed(s.rate)
        // подстройка качества — по всем потокам, которые телефон декодирует, каким бы декодером ни игрался каждый
        // (на эмуляторе 60 кадров/с играет другой декодер, и без этого выбор шёл только из 144–480p)
        trackSelector.setParameters(trackSelector.buildUponParameters().setAllowVideoMixedDecoderSupportAdaptiveness(true))
        watchNetwork()
        // измеренная скорость — в настройки (не чаще раза в 30 с), отдельно для Wi-Fi и мобильной сети
        // первые 3 МБ после запуска не в счёт: по спискам и первым кускам (пока приложение ещё запускается) оценка
        // выходит случайной — замер 2026-12-22: записалось 1 Мбит/с при сети 15–50, и следующий запуск начинал с него
        var bwAt = 0L
        var bwBytes = 0L
        meter.addEventListener(android.os.Handler(android.os.Looper.getMainLooper())) { _, bytes, est ->
            val now = System.currentTimeMillis()
            bwBytes += bytes
            if (est > 0 && bwBytes > 3_000_000 && now - bwAt > 30_000) {
                bwAt = now
                val m = prefs.get<Map<String, Long>>("bw", emptyMap()).toMutableMap()
                m[if (s.onCell) "cell" else "wifi"] = est.coerceIn(300_000L, 200_000_000L)
                prefs.put("bw", m)
            }
        }
        // журнал: скорость сети, смена качества, пропуски кадров, сбои загрузки — то, по чему видно, отчего ролик «лагает»
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            var bwSaid = 0L
            override fun onBandwidthEstimate(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - bwSaid > 15_000) { bwSaid = now; trace("сеть ≈ ${mbps(bitrateEstimate)} Мбит/с") }
            }
            override fun onDownstreamFormatChanged(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData) {
                val f = mediaLoadData.trackFormat ?: return
                if (f.height > 0) trace("качество → ${qh(f.width, f.height)}p ${f.codecs?.take(4) ?: ""} ${mbps(f.bitrate.toLong())} Мбит/с (сеть ≈ ${mbps(meter.bitrateEstimate)})")
            }
            var dropN = 0; var dropFrom = 0L; var dropSaid = 0L
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                // не чаще раза в 10 с — суммой: иначе при настоящих подлагиваниях журнал забьётся одной этой строкой
                val now = android.os.SystemClock.elapsedRealtime()
                if (dropN == 0) dropFrom = now - elapsedMs
                dropN += droppedFrames
                if (now - dropSaid > 10_000) { trace("пропущено кадров: $dropN за ${(now - dropFrom) / 100 / 10.0} с (${qh(player.videoSize.width, player.videoSize.height)}p)"); dropSaid = now; dropN = 0 }
            }
            override fun onVideoDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                trace("декодер $decoderName, запуск $initializationDurationMs мс")
            }
            override fun onLoadError(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo, mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData, error: java.io.IOException, wasCanceled: Boolean) {
                if (!wasCanceled) trace("сбой загрузки (${kind(loadEventInfo.uri, mediaLoadData)}${what(loadEventInfo.uri)}): ${why(error)}")
            }
            override fun onLoadCompleted(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo, mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData) {
                // первые куски ролика — по ним видно, на что ушло время до первого кадра
                // …и куски во время догрузки и медленные (дольше 3 с): по ним видно, чего ждал ролик — видео или звука
                if ((loadAt > 0 || rebufAt > 0 || loadEventInfo.loadDurationMs > 3_000) && mediaLoadData.dataType == C.DATA_TYPE_MEDIA) trace("кусок ${mediaLoadData.trackFormat?.let { if (it.height > 0) "${qh(it.width, it.height)}p" else "звук" } ?: "файл звука"}: ${loadEventInfo.bytesLoaded / 1024} КБ за ${loadEventInfo.loadDurationMs} мс [${Fmt.clock(mediaLoadData.mediaStartTimeMs / 1000.0)}]")
            }
        })
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = applyStable()
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _s.update { it.copy(playing = isPlaying) }
                if (isPlaying && s.air != null && !between && (s.audioOnly || bgAudio)) Graph.air.picture()
                if (!isPlaying) savePos()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_BUFFERING && player.playWhenReady && loadAt == 0L && rebufAt == 0L) rebufAt = android.os.SystemClock.elapsedRealtime()
                if (state == Player.STATE_READY && rebufAt > 0) {
                    val ms = android.os.SystemClock.elapsedRealtime() - rebufAt
                    rebufAt = 0
                    if (ms > 250) trace("догрузка $ms мс на ${Fmt.clock(player.currentPosition / 1000.0)}${if (android.os.SystemClock.elapsedRealtime() - seekAt < ms + 1500) " (после перемотки)" else ""}${if (player.isCurrentMediaItemLive) " · эфир: отставание ${player.currentLiveOffset / 100 / 10.0} с, запас ${player.totalBufferedDuration / 100 / 10.0} с, скорость ${player.playbackParameters.speed}" else ""}")
                }
                _s.update { it.copy(buffering = state == Player.STATE_BUFFERING, offline = it.offline && state != Player.STATE_READY) }
                if (state == Player.STATE_BUFFERING) showOffline()
                watchStall(state == Player.STATE_BUFFERING && player.playWhenReady)
                if (state == Player.STATE_READY) { retried = null; stallStage = 0 }
                // пустой плеер после prepare() тоже говорит «конец»: «играть» с наушников сразу после запуска включало следующий ролик
                if (state == Player.STATE_ENDED && player.mediaItemCount > 0) onEnded()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // «открыть на паузе» — только до «играть». Раньше пауза, нажатая во время загрузки, помнилась и дальше:
                // на канале, который не переключают, каждая следующая передача вставала на 0:00 и ждала нажатия (до 1.31)
                if (playWhenReady && s.hold) _s.update { it.copy(hold = false) }
                if (!playWhenReady) watchStall(false)
            }
            override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val a = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    _s.update { it.copy(nowHeight = qh(videoSize.width, videoSize.height), aspect = a) }
                    trace("video ${videoSize.width}x${videoSize.height}")
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                trace("error ${error.errorCodeName} ${error.cause?.let { why(it) } ?: ""}")
                onError(error)
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) seekAt = android.os.SystemClock.elapsedRealtime()
            }
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                _cues.value = cueGroup.cues.mapNotNull { it.text?.toString()?.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n").ifEmpty { null }
                if (_cues.value != null && !cueSeen) { cueSeen = true; trace("субтитры пошли") }
            }
            override fun onRenderedFirstFrame() { if (s.air != null && !between) Graph.air.picture(); if (loadAt > 0) { trace("first-frame ${System.currentTimeMillis() - loadAt} мс"); loadAt = 0 } }
        })
        // каждую секунду: место в ролике, досмотренное, следующий ролик заранее
        scope.launch {
            var n = 0
            while (isActive) {
                delay(1000)
                s.sleepAt?.let { at -> if (System.currentTimeMillis() >= at) { pause(); _s.update { it.copy(sleepAt = null) }; flash(tr("Таймер сна: пауза")) } }
                if (!ctl.isPlaying) continue
                if (s.castTo != null) Cast.tick()
                if (s.ads.isNotEmpty()) adTick()
                n++
                if (n % 15 == 0) savePos(tick = true) // раз в 15 с: каждая запись — это запись на диск
                if (s.air != null) { if (!between) Graph.air.tick(positionMs(), durationMs()); continue }
                val st = s.stream ?: continue
                val pos = positionMs() / 1000.0
                val dur = durationMs().takeIf { it > 0 }?.div(1000.0) ?: continue
                if (!st.live && dur > 30 && (pos >= dur * 0.95 || dur - pos < 15)) markWatched(st.id)
                // вкус: что и когда смотрите и сколько досматриваете (просмотр считается, когда ролик правда играет)
                val incog = Graph.account.incognito
                if (!st.live && !incog && tasteId != st.id) { tasteId = st.id; Graph.repo.taste.start(s.track?.takeIf { it.id == st.id } ?: Track(st.id, st.title, st.channel, st.channelId, st.duration)) }
                if (!st.live && !incog && n % 5 == 0) Graph.repo.taste.progress(st.id, (pos / dur).toFloat(), st.channelId, st.channel, st.category)
                if (pos > 4) warmNext(st.id)
            }
        }
        watchAds()
        // «Дальше само» готовит Graph.wake(): здесь Graph.engine ещё не создан, и с «Из рекомендаций» приложение падало
        // при каждом запуске (аудит 1.18)
    }

    // ── сохранение ──
    /** в инкогнито очередь на диск не пишем: после перезапуска вернётся прежняя, а не то, что смотрели тайно */
    private fun saveQueue() { if (!Graph.account.incognito) prefs.put("queue", if (s.air != null) mine() else Saved(s.queue, s.cur)) }

    // ── телевизор: передачи играет тот же плеер, а выбирает их Air ──
    /** что человек смотрел до телевизора: выключит — вернётся */
    private var aside: Track? = null
    private var asideRate = 1f
    private fun mine() = Saved(listOfNotNull(aside) + s.queue.drop(1), 0)
    private fun enterAir() {
        if (s.air != null) return
        savePos()
        aside = s.track; asideRate = s.rateBack ?: s.rate
        upJob?.cancel()
        if (s.castTo == null) player.pause()
        _s.update { it.copy(rate = 1f, rateBack = null) } // эфир идёт с обычной скоростью; своя вернётся после него
    }
    /** канал переключили: на экране он уже новый, а передача ещё готовится; прежняя пока идёт, тише */
    fun airTune(a: OnAir) {
        enterAir()
        loadSeq++; loadJob?.cancel(); pendingLoad = false
        if (s.castTo == null) player.volume = .3f
        val t = Track(id = a.p.id, title = a.p.title, channel = a.p.by.ifEmpty { null }, duration = a.p.dur.takeIf { it > 0 }?.toDouble())
        _s.update { it.copy(air = a, queue = listOf(t) + it.queue.drop(1), cur = 0, stream = null, busy = true, hold = false, err = null, offline = false, upnext = null) }
        applyRepeat()
    }
    fun airPlay(t: Track, at: Double, a: OnAir) {
        enterAir()
        _s.update { it.copy(air = a, queue = listOf(t) + it.queue.drop(1), cur = 0) }
        applyRepeat()
        load(!s.hold, at)
    }
    /** связь обрывается: канал ждёт её сам; пауза, нажатая в это время, в силе */
    fun airWait() { _s.update { it.copy(busy = true, hold = !player.playWhenReady, err = null) } }
    /** показывать нечего: прежний канал не должен играть под сообщением */
    fun airFail(why: String) {
        loadSeq++
        if (s.castTo == null) player.pause()
        _s.update { it.copy(busy = false, err = why) }
    }
    /** ссылки передачи уже разобраны — включится сразу */
    fun ready(id: String) = fresh(id)
    /** в плеере ещё прежний канал */
    private val between get() = s.air != null && s.castTo == null && player.currentMediaItem?.mediaId != s.track?.id
    private fun leaveAir() {
        if (s.air == null) return
        Graph.air.stopped()
        aside = null
        player.volume = 1f
        _s.update { it.copy(air = null, stream = null, rate = asideRate, rateBack = null) }
        applyRepeat()
    }
    /** ролик не играет: обычный — сообщение с кнопкой, передачу телевизора сменит другая */
    private fun oops(why: String, net: Boolean = false) { if (s.air != null) Graph.air.dead(why, net) else _s.update { it.copy(busy = false, err = why) } }

    private fun positions(): MutableMap<String, Long> = prefs.get<Map<String, Long>>("pos", emptyMap()).toMutableMap()
    fun savedPos(id: String): Long? = positions()[id]
    fun savePos(done: Boolean = false, tick: Boolean = false) {
        val st = s.stream ?: return
        if (s.air != null) return // телевизор: ни места в ролике, ни истории
        val tv = s.castTo != null
        if (st.live || (if (tv) Cast.nowId else player.currentMediaItem?.mediaId) != st.id) return
        val pos = (if (tv) Cast.lastPos else player.currentPosition) / 1000
        val dur = (if (tv) durationMs() else player.duration).takeIf { it > 0 }?.div(1000) ?: return
        // место — в историю YouTube: на паузе и при смене ролика — если сдвинулось на 10 с, во время просмотра — раз в 2 мин
        if (!done) Graph.repo.tellProgress(st.id, pos, settled = !tick || !ctl.isPlaying)
        if (Graph.account.incognito) return // в инкогнито место в ролике не запоминаем
        val m = positions()
        if (!done && pos > 5 && pos < dur - 10) m[st.id] = pos else m.remove(st.id)
        while (m.size > 300) m.remove(m.keys.first())
        prefs.put("pos", m)
    }

    private var tasteId: String? = null

    private fun markWatched(id: String) {
        if (Graph.account.incognito) return // в инкогнито досмотренное не запоминаем ни здесь, ни в YouTube
        Graph.repo.markWatchedRemote(id) // и уже отмеченное здесь раньше: в YouTube оно могло не попасть (до 1.2)
        if (s.watched[id] != null) return
        val w = s.watched.toMutableMap()
        w[id] = System.currentTimeMillis()
        if (w.size > 3000) w.entries.sortedBy { it.value }.take(w.size - 3000).forEach { w.remove(it.key) }
        _s.update { it.copy(watched = w) }
        prefs.put("watched", w)
    }
    /** «Очистить историю» на телефоне: полоски просмотренного и места остановки — вместе с ней */
    fun forgetWatched() { _s.update { it.copy(watched = emptyMap()) }; prefs.put("watched", emptyMap<String, Long>()); prefs.put("pos", emptyMap<String, Long>()); posAt = 0L }
    /** сколько ролика уже посмотрено (0…1) — полоска на превью; досмотрен — 1 */
    fun progressOf(t: Track): Float {
        if (s.watched[t.id] != null || (t.pct ?: 0) >= 95) return 1f
        val yt = (t.pct ?: 0) / 100f
        val d = t.duration ?: return yt
        val p = posCache().get(t.id) ?: return yt
        return maxOf(yt, (p / d).toFloat().coerceIn(0f, 1f))
    }
    /** здесь посмотрено от 30 с (по сохранённому месту) — такого нет в «Рекомендациях» и «Дальше само» */
    fun startedHere(id: String): Boolean = (posCache()[id] ?: 0L) >= 30
    fun positionsSnapshot(): Map<String, Long> = positions()
    private var posAt = 0L
    private var posMap: Map<String, Long> = emptyMap()
    private fun posCache(): Map<String, Long> {
        if (System.currentTimeMillis() - posAt > 2000) { posMap = positions(); posAt = System.currentTimeMillis() }
        return posMap
    }

    // ── поток ──
    /**
     * Разобранные ссылки; последние шесть переживают перезапуск приложения (1.14): открыли приложение и нажали «играть»
     * на вчерашнем ролике — он идёт сразу, не дожидаясь запуска yt-dlp (на холодную это 5–9 с). Ссылки живут ~6 ч и
     * привязаны к адресу телефона; устарели или сеть другая — YouTube ответит отказом, и плеер разберёт ролик заново сам.
     */
    private val cache = LinkedHashMap<String, Stream>().apply {
        val now = System.currentTimeMillis()
        try { prefs.get<List<Stream>>("streams", emptyList()).filter { !it.live && now - it.at < STREAM_TTL }.forEach { put(it.id, it) } } catch (_: Exception) { }
    }
    private fun keepStreams() {
        if (Graph.account.incognito) return
        // текущий ролик — всегда (его и продолжат после перезапуска), остальное — последние разобранные
        val cur = s.track?.id
        val all = cache.values.filter { !it.live }
        prefs.put("streams", all.filter { it.id != cur }.takeLast(5) + all.filter { it.id == cur })
    }
    private val resolving = HashMap<String, Deferred<Stream>>()
    private fun fresh(id: String) = cache[id]?.let { System.currentTimeMillis() - it.at < STREAM_TTL } == true

    /** ролик, у которого потоки обычного клиента YouTube отвечают 403 и со свежими ссылками — дальше через запасной */
    private var spareFor: String? = null
    private suspend fun resolve(id: String, force: Boolean = false): Stream {
        if (!force && fresh(id)) return cache[id]!!.also { st ->
            // ссылки из прошлого запуска приложения: списков потоков в памяти ещё нет — берём их сразу
            st.hls?.let { if (!Playlists.has(it)) Playlists.warm(it, s.lang, st.headers["User-Agent"] ?: UA, st.live, if (s.audioOnly) null else ::pickWarm) }
        }
        if (!force) resolving[id]?.let { return it.await() }
        val d = scope.async {
            Graph.ytdlp.resolve(id, spare = spareFor == id).also { st ->
                // списки потоков — сразу и параллельно, пока плеер ещё готовится
                st.hls?.let { Playlists.warm(it, s.lang, st.headers["User-Agent"] ?: UA, st.live, if (s.audioOnly) null else ::pickWarm) }
            }
        }
        resolving[id] = d
        try {
            val v = d.await()
            cache.remove(id); cache[id] = v
            while (cache.size > 60) cache.remove(cache.keys.first())
            keepStreams()
            return v
        } finally { if (resolving[id] === d) resolving.remove(id) }
    }

    /** с какого варианта видео плеер начнёт (то же правило, что adaptiveSet) — его список качаем заранее */
    private fun pickWarm(vs: List<Playlists.Variant>): List<Playlists.Variant> {
        val q = s.quality
        val adaptive = q == "auto" || q == "best"
        val capH = minOf(maxDecodable, limit(q), if (adaptive) softCap else Int.MAX_VALUE)
        val okAll = vs.filter { it.height <= maxDecodable }.ifEmpty { vs }
        // обычная картинка (SDR), кодек — где качество выше; при равенстве — новее
        val sdr = okAll.filter { !it.hdr }.ifEmpty { okAll }
        val codec = sdr.groupBy { it.codec }.maxWithOrNull(compareBy<Map.Entry<String, List<Playlists.Variant>>>({ e -> e.value.maxOf { it.height } }, { codecRank(it.key) }))?.key ?: return emptyList()
        val fam = sdr.filter { it.codec == codec }
        val ok = fam.filter { it.height <= capH }.ifEmpty { listOfNotNull(fam.minByOrNull { it.height }) }
        if (!adaptive) { val t = ok.maxOf { it.height }; return listOfNotNull(ok.filter { it.height == t }.maxByOrNull { it.bandwidth }) }
        val allowed = minOf((meter.bitrateEstimate * START_FRACTION).toLong(), if (SystemClock.elapsedRealtime() < slowUntil) slowRate.toLong() else Long.MAX_VALUE)
        return listOfNotNull(ok.filter { it.bandwidth <= allowed }.maxByOrNull { it.bandwidth } ?: ok.minByOrNull { it.bandwidth })
    }
    /** потолок качества по высоте: выбор пользователя, мобильная сеть, для «Авто» — экран (окошко и мини-плеер — softCap) */
    private fun limit(q: String): Int = minOf(
        when (q) { "auto" -> screenCap(); "best" -> Int.MAX_VALUE; else -> q.toIntOrNull() ?: 1080 },
        cap() ?: Int.MAX_VALUE,
    )
    private fun codecRank(c: String) = when { c.startsWith("av01") -> 4; c.startsWith("hvc1") || c.startsWith("hev1") -> 3; c.startsWith("vp09") -> 2; else -> 1 }
    /** «Авто»: выше экрана качество не нужно — ближайшая ступень, покрывающая экран по длинной стороне */
    private fun screenCap(): Int {
        val dm = ctx.resources.displayMetrics
        val need = maxOf(dm.widthPixels, dm.heightPixels) * 9 / 16
        return STD.firstOrNull { it >= need } ?: Int.MAX_VALUE
    }

    /**
     * Предзагрузка: на Wi-Fi, пока смотрят ленту, два верхних ролика разбираются заранее (поток и
     * списки HLS) — открываются почти сразу. В мобильной сети и пока грузится другой ролик — нет.
     */
    private val prefetched = LinkedHashSet<String>()
    fun prefetchRecs(list: List<Track>) {
        if (s.onCell || s.busy || Graph.account.incognito) return
        scope.launch {
            for (t in list.take(2)) {
                if (t.live || t.id == s.track?.id || !prefetched.add(t.id) || fresh(t.id)) continue
                while (prefetched.size > 200) prefetched.remove(prefetched.first())
                if (s.busy || s.onCell) break
                try { resolve(t.id); trace("предзагрузка: ${t.id} готов") } catch (_: Exception) { }
            }
        }
    }

    /** поток ролика (из памяти, если свежий) — для загрузок */
    suspend fun streamFor(id: String): Stream = resolve(id)

    /** ролик разбирается заранее: следующий в очереди или первый из «Дальше само» (yt-dlp — 2–4 с) */
    fun prefetch(id: String) {
        if (fresh(id) || resolving.containsKey(id)) return
        scope.launch { try { resolve(id) } catch (_: Exception) { } }
    }
    private var warmedAfter = ""
    private fun warmNext(curId: String) {
        if (warmedAfter == curId) return
        warmedAfter = curId
        val nx = s.queue.getOrNull(s.cur + 1) ?: if (s.auto != AutoSource.Off) s.upnextList().firstOrNull() else null
        nx?.let { prefetch(it.id) }
    }

    private var loadSeq = 0
    private var tracksFor: String? = null

    /** загрузить текущий ролик очереди; at — с какой секунды (иначе — где остановились) */
    /** время из ссылки (t=…) — только на первое открытие: дальше ролик продолжается с места, где остановились */
    private fun dropStart(id: String) {
        if (s.queue.none { it.id == id && it.start != null }) return
        _s.update { cur -> cur.copy(queue = cur.queue.map { t -> if (t.id == id && t.start != null) t.copy(start = null) else t }) }
    }

    /** сколько роликов подряд пропустили, потому что они не открылись */
    private var skipped = 0
    /** ролик включился сам (кончился прежний) и не открылся — не молчать, а играть следующий; не больше трёх подряд */
    private fun skipBroken(track: Track, why: String?): Boolean {
        if (!autoStarted || !online || s.castTo != null || skipped >= 3 || !s.hasNext) return false
        skipped++
        trace("${track.id}: включился сам и не открылся (${why ?: "?"}) — следующий")
        flash(tr("Пропустил «{0}»: {1}", track.title.ifBlank { tr("ролик") }.take(40), why ?: tr("не открылся")), 4500)
        if (s.queue.size > 1) next(auto = true) else autoNext(skip = track.id)
        return true
    }
    /** нынешний ролик включился сам, а не нажатием */
    private var autoStarted = false

    /** идёт load(): от нажатия до ролика в плеере — дольше, чем busy (после разбора ещё проверяются списки потока) */
    private var loadJob: Job? = null

    fun load(autoplay: Boolean, at: Double? = null, auto: Boolean = false) {
        val track = s.track ?: return
        if (keepId != track.id) dropKeep()
        val seq = ++loadSeq
        val air = s.air
        autoStarted = auto
        val same = (if (s.castTo != null) Cast.nowId else player.currentMediaItem?.mediaId) == track.id
        val keepAt = at ?: if (air != null && !same) com.hubme.player.data.AirPlan.offset(air.p, System.currentTimeMillis()) else if (same) (if (s.castTo != null) Cast.lastPos else player.currentPosition) / 1000.0 else track.start ?: savedPos(track.id)?.toDouble()
        pendingLoad = false
        // другой ролик — прежний замолкает сразу: раньше он звучал, пока готовились ссылки, а если новый не открылся — и дальше
        // телевизор: прежний канал идёт, пока не готов новый, — тише и темнее, без тишины и чёрного экрана
        if (!same && s.castTo == null && player.playWhenReady) if (air != null) player.volume = .3f else player.pause()
        if (s.err != null || errRunId != track.id) { errRun = 0; errRunId = null; errTimes.clear() }
        _s.update { it.copy(busy = true, hold = !autoplay, err = null, offline = false, stream = if (it.stream?.id == track.id) it.stream else null) }
        Graph.repo.onVideo(track)
        val t0 = System.currentTimeMillis()
        val warm = if (fresh(track.id)) "готов заранее" else if (resolving.containsKey(track.id)) "разбирался заранее" else "с нуля"
        loadJob = scope.launch {
            // скачан — играем скачанное, без сети и без yt-dlp
            if (s.castTo == null) Downloads.offline(track.id)?.let { (st, item) ->
                trace("${track.id}: скачан, играю из памяти телефона")
                localItem = true
                _s.update { it.copy(stream = st, busy = false) }
                applyRate()
                tracksFor = null
                preTracks()
                val startMs = if (keepAt != null && keepAt > 0) (keepAt * 1000).toLong() else C.TIME_UNSET
                loadAt = t0
                awaitScreen()
                if (seq != loadSeq) return@launch
                player.volume = 1f
                player.setMediaItem(item, startMs); player.prepare(); player.playWhenReady = !s.hold
                dropStart(track.id); saveQueue()
                if (air == null) Graph.repo.addHistory(s.track ?: track)
                return@launch
            }
            val st = try { resolve(track.id).also { trace("resolve ${track.id} ${System.currentTimeMillis() - t0} мс, $warm, hls=${it.hls != null}") } } catch (e: Exception) {
                trace("resolve ${track.id}: не вышло за ${System.currentTimeMillis() - t0} мс — ${e.message}")
                if (seq != loadSeq) return@launch
                // сети нет — не ошибка: ролик откроется сам, когда она появится
                if (!online) { pendingLoad = true; _s.update { it.copy(busy = false, offline = true, err = null) }; probe() }
                else if (skipBroken(track, (e as? YtError)?.message)) Unit
                else oops((e as? YtError)?.message ?: tr("Ролик не открылся. Попробуйте ещё раз"))
                return@launch
            }
            if (seq != loadSeq) return@launch
            skipped = 0
            _s.update { cur ->
                cur.copy(stream = st, busy = false, queue = cur.queue.map { t ->
                    if (t.id == st.id && (t.title.isBlank() || t.channel == null)) t.copy(title = st.title, channel = st.channel, channelId = st.channelId, duration = st.duration) else t
                })
            }
            dropStart(track.id)
            saveQueue()
            keepStreams()
            applyRate()
            localItem = false
            headers = st.headers
            tracksFor = null
            // трансляция: ролик — на телевизор, телефон не играет
            if (s.castTo != null) {
                _s.update { it.copy(buffering = true) }
                // разобран до 1.17 — прямых файлов для телевизора в разборе ещё нет
                val cs = if ((st.direct.isEmpty() || Cast.webm && st.webm.isEmpty()) && !st.live && warm != "с нуля") try { resolve(track.id, force = true) } catch (_: Exception) { st } else st
                if (seq != loadSeq || s.castTo == null) return@launch
                if (cs !== st) _s.update { it.copy(stream = cs) }
                if (air != null) Graph.air.picture()
                Cast.load(cs, s.track?.title?.ifBlank { null } ?: cs.title, if (keepAt != null && keepAt > 0 && !cs.live) (keepAt * 1000).toLong() else 0L, s.lang, s.quality.toIntOrNull())
                if (air == null) Graph.repo.addHistory(s.track ?: track)
                return@launch
            }
            // все ли списки ролика на месте у YouTube (у свежих роликов звука и части видео в HLS может не быть)
            val health = if (st.hls != null && !st.live) Playlists.health(st.hls) else null
            if (seq != loadSeq) return@launch
            // звука в HLS нет — берём его прямой ссылкой, видео — из живых списков; нет и видео — запасной файл 360p
            val split = health?.noAudio == true && !health.noVideo && st.audio != null
            // ссылки разобраны не сейчас (заранее или в прошлом запуске): прямая ссылка на звук могла устареть (403) —
            // один короткий запрос; мертва — сразу свежий разбор, а не 15 с ожидания внутри плеера
            if (split && warm != "с нуля" && retried != st.id && !alive(st.audio!!, st.headers)) {
                trace("${st.id}: ссылка на звук устарела — беру свежие")
                retried = st.id
                cache.remove(st.id)
                if (seq == loadSeq) load(!s.hold, at ?: keepAt, auto)
                return@launch
            }
            val broken = health != null && (health.noVideo || (health.noAudio && st.audio == null))
            if (broken) trace("${st.id}: в HLS нет ${if (health!!.noVideo) "видео" else "звука"}${if (st.progressive != null) " — играю запасной файл" else ""}")
            if (broken && st.progressive == null && !(s.audioOnly && st.audio != null)) {
                oops(tr("YouTube ещё не подготовил этот ролик: в потоке нет {0}. Попробуйте позже", if (health!!.noVideo) tr("видео") else tr("звука")))
                return@launch
            }
            val item = mediaItem(if (broken) st.copy(hls = null) else st) ?: run { oops(tr("У ролика нет потока, который можно проиграть")); return@launch }
            preTracks()
            // продолжаем с сохранённого места — с начала куска потока (на 0–8 с раньше): первый кадр сразу, см. seekTo
            val at0 = if (keepAt != null && keepAt > 0 && !st.live) (keepAt * 1000).toLong() else C.TIME_UNSET
            val startMs = if (at0 != C.TIME_UNSET && st.hls != null && !s.audioOnly) Playlists.segmentStart(st.hls, at0) else at0
            if (seq != loadSeq) return@launch
            if (startMs != at0) trace("с места ${Fmt.clock(at0 / 1000.0)}: начинаю с ${Fmt.clock(startMs / 1000.0)} — начало куска")
            loadAt = t0
            awaitScreen()
            if (seq != loadSeq) return@launch
            player.volume = 1f
            if (split) {
                // и в «только звук» так же: видео просто выключено выбором дорожек, включить его можно без перезагрузки
                trace("${st.id}: звука в HLS нет — звук отдельным файлом")
                val audio = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(dataFactory)
                    // чаще спрашивать, не пора ли уступить канал видео (по умолчанию — раз в 1 МБ, это минута звука)
                    .setContinueLoadingCheckIntervalBytes(128 * 1024)
                    .setLoadErrorHandlingPolicy(errorPolicy)
                    .createMediaSource(MediaItem.Builder().setUri(st.audio).setMimeType(MimeTypes.AUDIO_MP4).build())
                // первым — HLS: по нему название, обложка и номер ролика; длительности подравниваются по короткой
                player.setMediaSource(androidx.media3.exoplayer.source.MergingMediaSource(true, true, sourceFactory.createMediaSource(item), audio), startMs)
            } else player.setMediaItem(item, startMs)
            player.prepare()
            player.playWhenReady = !s.hold // «пауза» и «играть», нажатые во время загрузки, в силе
            if (air == null && !same && keepAt != null && keepAt > 15 && !st.live) flash(tr("С {0} — с того места, где остановились", Fmt.clock(keepAt)))
            if (air == null) Graph.repo.addHistory(s.track ?: track)
        }
    }

    /** со страницы ролика пришло название по-русски (поток yt-dlp — на языке автора): очередь, шторка, мини-плеер */
    fun updateTitle(id: String, title: String, channel: String?) {
        if (title.isBlank()) return
        _s.update { cur -> cur.copy(queue = cur.queue.map { t -> if (t.id == id && t.title != title) t.copy(title = title, channel = channel ?: t.channel) else t }) }
        saveQueue()
        val item = player.currentMediaItem ?: return
        if (item.mediaId != id || item.mediaMetadata.title == title) return
        val meta = item.mediaMetadata.buildUpon().setTitle(title).setDisplayTitle(title).apply { channel?.let { setArtist(it) } }.build()
        player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(meta).build())
    }

    private fun mediaItem(st: Stream): MediaItem? {
        val (uri, mime) = when {
            st.hls != null -> st.hls to MimeTypes.APPLICATION_M3U8
            s.audioOnly && st.audio != null -> st.audio to MimeTypes.AUDIO_MP4
            st.progressive != null -> st.progressive to MimeTypes.VIDEO_MP4
            st.audio != null -> st.audio to MimeTypes.AUDIO_MP4
            else -> return null
        }
        val thumb = st.thumb ?: Links.thumb(st.id, hq = true)
        val title = s.queue.firstOrNull { it.id == st.id }?.title?.ifBlank { null } ?: st.title
        // автоматические субтитры к ролику не подключаем — их грузит startCaptions, и только когда они включены
        return MediaItem.Builder().setMediaId(st.id).setUri(uri).setMimeType(mime)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title).setArtist(s.air?.let { com.hubme.player.data.AirList.nameOf(it.ch) } ?: st.channel ?: "YouTube").setDisplayTitle(title)
                    .setArtworkUri(Uri.parse(thumb)).build()
            ).build()
    }

    // ── качество и язык звука: выбор дорожек ExoPlayer ──
    private var bgAudio = false
    /** экран плеера перед глазами (не в фоне) */
    private var visible = false
    /**
     * Декодер запускается, только когда экран плеера готов. Скачанный ролик и заранее разобранный поток готовы за треть
     * секунды — раньше экрана; декодер стартовал без него, и после подключения картинка оставалась чёрной, звук шёл.
     * Приложение не на экране (пуск с наушников) или только звук — не ждём.
     */
    private suspend fun awaitScreen() {
        if (s.audioOnly || bgAudio) return
        val t = android.os.SystemClock.elapsedRealtime()
        while (player.surfaceSize.width <= 0) {
            val dt = android.os.SystemClock.elapsedRealtime() - t
            if (dt > (if (visible) 4_000 else 300)) { if (visible) trace("экран плеера не готов за $dt мс"); return }
            delay(16)
        }
    }
    /** звук идёт, а кадры на экран не приходят ([com.hubme.player.ui.VideoSurface]): подключить экран заново, потом сбросить декодер */
    fun pictureLost(v: android.view.TextureView, tries: Int) {
        trace("картинка встала, звук идёт — ${if (tries == 1) "подключаю экран заново" else "сбрасываю декодер"} на ${Fmt.clock(player.currentPosition / 1000.0)}")
        player.clearVideoTextureView(v); player.setVideoTextureView(v)
        if (tries > 1) player.seekTo(player.currentPosition)
    }
    /** окошко поверх других приложений: в нём больше 720p не видно, а качать и декодировать 4K — батарея */
    private var pip = false
    fun pip(on: Boolean) { if (pip != on) { pip = on; trace(if (on) "окошко: до 720p" else "окошко закрыто"); soft() } }
    private fun soft() { softCap = if (pip) 720 else if (miniCap) 1080 else Int.MAX_VALUE }
    /**
     * Ролик свёрнут в мини-плеер (окошко 80–96 dp): через 2 с — не выше 1080p; развернули — потолок снимается сразу,
     * скачанное наперёд заменяется на высокое (дальше 5 с от места просмотра). 4K в окошке с ноготь — лишняя работа
     * декодера и сети, пока листают ленту. Работает в «Лучшее» и «Авто»; явно выбранное качество не трогаем.
     */
    private var miniCap = false
    private var miniJob: Job? = null
    fun mini(on: Boolean) {
        miniJob?.cancel()
        if (!on) { if (miniCap) { miniCap = false; trace("развёрнут: качество без потолка"); soft() }; return }
        if (miniCap) return
        miniJob = scope.launch { delay(2_000); miniCap = true; trace("мини-плеер: до 1080p"); soft() }
    }

    /** до загрузки: «Лучшее» — без ограничения размером экрана, «Авто» — по экрану и сети */
    private fun preTracks() {
        val b = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, s.audioOnly || bgAudio)
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO).clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearVideoSizeConstraints()
        val q = s.quality
        b.clearViewportSizeConstraints()
        if (q == "auto" || q == "best") {
            b.setForceHighestSupportedBitrate(false)
            limit(q).takeIf { it < Int.MAX_VALUE }?.let { m -> (m * 16 / 9 + 2).let { b.setMaxVideoSize(it, it) } }
        } else b.setMaxVideoSize(Int.MAX_VALUE, q.toIntOrNull() ?: 1080).setForceHighestSupportedBitrate(true)
        s.lang?.let { b.setPreferredAudioLanguage(it) }
        b.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, s.subLang == null)
        s.subLang?.let { b.setPreferredTextLanguage(it) }
        player.trackSelectionParameters = b.build()
    }

    /** точный выбор, когда дорожки известны: нужная высота (лучший поток этой высоты), язык звука */
    private fun applyTracks() {
        val tracks = player.currentTracks
        val b = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, s.audioOnly || bgAudio)
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        val q = s.quality
        val cap = cap() ?: Int.MAX_VALUE
        if (q == "auto" || q == "best") {
            b.clearVideoSizeConstraints().clearViewportSizeConstraints().setForceHighestSupportedBitrate(false)
            // набор для подстройки задаём сами: обычная картинка, один кодек, до потолка (adaptiveSet)
            val lim = limit(q)
            lim.takeIf { it < Int.MAX_VALUE }?.let { m -> (m * 16 / 9 + 2).let { b.setMaxVideoSize(it, it) } }
            adaptiveSet(tracks, lim)?.let { (g, idx) ->
                val now = (0 until g.length).filter { g.isTrackSelected(it) }
                if (now.isNotEmpty() && now != idx) trace("набор потоков: плеер взял ${now.size}, нужно ${idx.size}")
                b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, idx))
            }
        } else {
            b.clearVideoSizeConstraints().clearViewportSizeConstraints()
            val hs = s.heights
            val want = minOf(q.toIntOrNull() ?: 1080, cap)
            val target = hs.filter { it <= want }.maxOrNull() ?: hs.minOrNull()
            var best: Pair<Tracks.Group, Int>? = null
            var bestRate = -1
            // тот же кодек, что при подстройке (adaptiveSet): по нему заранее качается список потока (pickWarm) —
            // до 1.14 здесь брался самый тяжёлый поток высоты (чаще avc1), а заранее качался vp09: лишние 0,5–0,8 с старта
            adaptiveSet(tracks, Int.MAX_VALUE)?.let { (g, idx) ->
                val h = { i: Int -> g.getTrackFormat(i).let { f -> qh(f.width, f.height) } }
                val t = idx.map(h).filter { it <= want }.maxOrNull() ?: idx.minOf(h)
                idx.filter { h(it) == t }.maxByOrNull { g.getTrackFormat(it).bitrate }?.let { best = g to it }
            }
            if (best == null && target != null) for (g in tracks.groups) {
                if (g.type != C.TRACK_TYPE_VIDEO) continue
                for (i in 0 until g.length) {
                    val f = g.getTrackFormat(i)
                    if (!g.isTrackSupported(i) || qh(f.width, f.height) != target) continue
                    // обычная картинка (SDR) — раньше HDR: в TextureView HDR всё равно сводится к обычной (см. adaptiveSet)
                    val rate = f.bitrate.coerceAtLeast(0) + if (hdrCodec(f.codecs)) 0 else 1_000_000_000
                    if (rate > bestRate) { bestRate = rate; best = g to i }
                }
            }
            best?.let { (g, i) -> b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)) } ?: b.setForceHighestSupportedBitrate(true)
        }
        val want = s.lang ?: s.audios.firstOrNull { it.original }?.lang
        if (want != null) b.setPreferredAudioLanguage(want)
        applyText(b, tracks)
        player.trackSelectionParameters = b.build()
    }

    /**
     * Из чего плеер выбирает качество по скорости сети («Лучшее», «Авто»): потоки одного кодека с обычной картинкой
     * (SDR), которые телефон декодирует, не выше потолка maxH.
     * — HDR-варианты (vp09.02, PQ) не берём: видео рисуется в TextureView, HDR там всё равно сводится к обычной
     *   картинке, а поток на 15–20 % тяжелее. До 1.14 «Лучшее» брало самый тяжёлый поток нужной высоты — то есть HDR.
     * — Кодек: у которого качество выше (у YouTube выше 1080p — только VP9), при равенстве — более новый.
     * — Сам ExoPlayer делит потоки по тому, каким декодером их играть, и может остаться в «нижней» группе (так на
     *   эмуляторе: 60 кадров/с играет другой декодер, и выбор шёл только из 144–480p). Явный набор от этого не зависит.
     */
    private fun adaptiveSet(tracks: Tracks, maxH: Int): Pair<Tracks.Group, List<Int>>? {
        var best: Triple<Tracks.Group, List<Int>, Int>? = null
        for (g in tracks.groups) {
            if (g.type != C.TRACK_TYPE_VIDEO) continue
            val h = { i: Int -> g.getTrackFormat(i).let { f -> qh(f.width, f.height) } }
            val ok = (0 until g.length).filter { i -> g.isTrackSupported(i) && g.getTrackFormat(i).bitrate > 0 && h(i) > 0 }
            if (ok.isEmpty()) continue
            val sdr = ok.filter { !hdrCodec(g.getTrackFormat(it).codecs) }.ifEmpty { ok }
            val fam = sdr.groupBy { g.getTrackFormat(it).codecs?.take(4) ?: "" }
                .maxWithOrNull(compareBy<Map.Entry<String, List<Int>>>({ e -> e.value.maxOf { h(it) } }, { codecRank(it.key) }))?.value ?: continue
            val set = fam.filter { h(it) <= maxH }.ifEmpty { listOfNotNull(fam.minByOrNull { h(it) }) }
            val top = set.maxOf { h(it) }
            if (best == null || top > best.third) best = Triple(g, set, top)
        }
        return best?.let { it.first to it.second }
    }

    /**
     * Субтитры: выбранный язык — сначала загруженные автором (они идут в самом потоке), нет — автоматические; нет и
     * их — выключены. Автоматические плеер не трогает: их файл (youtube.com/api/timedtext) приложение качает само и
     * только когда они включены (startCaptions). До 1.14 оба файла подключались к каждому ролику и качались при старте
     * даже с выключенными субтитрами; YouTube на них часто отвечает отказом 429 — ролик ждал повторов 5–15 с, а то и не
     * открывался вовсе.
     */
    private fun applyText(b: androidx.media3.common.TrackSelectionParameters.Builder, tracks: Tracks) {
        b.clearOverridesOfType(C.TRACK_TYPE_TEXT)
        val lang = s.subLang
        if (lang == null) { b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true); stopCaptions(); return }
        val want = lang.substringBefore('-').lowercase()
        var pick: Pair<Tracks.Group, Int>? = null
        for (g in tracks.groups) {
            if (g.type != C.TRACK_TYPE_TEXT || pick != null) continue
            for (i in 0 until g.length) {
                if (g.getTrackFormat(i).language?.substringBefore('-')?.lowercase() == want) { pick = g to i; break }
            }
        }
        val st = s.stream?.takeIf { it.id == player.currentMediaItem?.mediaId }
        val auto = st?.autoCaptions?.firstOrNull { it.lang.substringBefore('-').lowercase() == want }
        // просили автоматические — они первые; иначе — авторские, а автоматические только когда авторских нет
        if (st != null && auto != null && (s.subAuto || pick == null)) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            startCaptions(st, auto)
            return
        }
        stopCaptions()
        if (pick == null) { b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true); trace("субтитры: нет языка $lang"); return }
        trace("субтитры: ${pick.first.getTrackFormat(pick.second).id}")
        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(pick.first.mediaTrackGroup, pick.second))
    }

    // ── автоматические субтитры: свой файл, свой показ ──
    private class CapCue(val from: Long, val to: Long, val text: String)
    private var capVideo: String? = null
    private var capSub: String? = null
    private var capCues: List<CapCue>? = null
    private var capLoad: Job? = null
    private var capTick: Job? = null
    private fun capId(c: com.hubme.player.data.Caption) = if (c.translated) "auto-tr-${c.lang}" else "auto-${c.lang}"

    private fun startCaptions(st: Stream, c: com.hubme.player.data.Caption) {
        val id = capId(c)
        if (capVideo == st.id && capSub == id) { tickCaptions(); return }
        stopCaptions()
        capVideo = st.id; capSub = id
        _s.update { it.copy(curSub = id) }
        capLoad = scope.launch {
            val cues = loadCaptions(c.url, st.headers["User-Agent"] ?: UA)
            if (capVideo != st.id || capSub != id) return@launch
            if (cues == null) { flash(tr("Субтитры не загрузились: YouTube ограничил запросы. Попробуйте чуть позже")); return@launch }
            trace("субтитры: $id, реплик ${cues.size}")
            capCues = cues
            tickCaptions()
        }
    }
    private fun stopCaptions() {
        val was = capSub != null
        capLoad?.cancel(); capTick?.cancel()
        capLoad = null; capTick = null; capCues = null; capVideo = null; capSub = null
        if (was) _cues.value = null
    }
    /** файл субтитров: до четырёх попыток с паузами (на 429 YouTube просит подождать); ролик при этом играет */
    private suspend fun loadCaptions(url: String, ua: String): List<CapCue>? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        for ((n, wait) in longArrayOf(0, 2_000, 6_000, 15_000).withIndex()) {
            delay(wait)
            try {
                val bytes = mediaHttp.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", ua).build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.bytes() else { trace("субтитры: HTTP ${r.code}, попытка ${n + 1}"); null }
                }
                if (bytes != null) return@withContext parseVtt(bytes)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { trace("субтитры: ${e.javaClass.simpleName}, попытка ${n + 1}") }
        }
        null
    }
    private fun parseVtt(bytes: ByteArray): List<CapCue> {
        val out = ArrayList<CapCue>()
        androidx.media3.extractor.text.webvtt.WebvttParser().parse(bytes, androidx.media3.extractor.text.SubtitleParser.OutputOptions.allCues()) { w ->
            val text = w.cues.mapNotNull { it.text?.toString()?.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
            if (text.isNotEmpty() && w.durationUs > 0) out += CapCue(w.startTimeUs / 1000, (w.startTimeUs + w.durationUs) / 1000, text)
        }
        out.sortBy { it.from }
        return out
    }
    /** показ по месту в ролике; на экране ничего нет (фон, «только звук») — не тикает */
    private fun tickCaptions() {
        val cues = capCues ?: return
        val video = capVideo
        if (capTick?.isActive == true || bgAudio) return
        capTick = scope.launch {
            var shown: String? = null
            while (isActive) {
                if (player.currentMediaItem?.mediaId != video) break
                val pos = player.currentPosition
                // последняя реплика, начавшаяся не позже pos
                var lo = 0; var hi = cues.size - 1; var at = -1
                while (lo <= hi) { val mid = (lo + hi) ushr 1; if (cues[mid].from <= pos) { at = mid; lo = mid + 1 } else hi = mid - 1 }
                val cur = cues.getOrNull(at)?.takeIf { pos < it.to }
                if (cur?.text != shown) { shown = cur?.text; _cues.value = shown; if (shown != null && !cueSeen) { cueSeen = true; trace("субтитры пошли") } }
                val next = cur?.to ?: cues.getOrNull(at + 1)?.from ?: (pos + 500)
                delay(if (!player.isPlaying) 300L else ((next - pos) / player.playbackParameters.speed).toLong().coerceIn(40L, 500L))
            }
        }
    }

    fun setSubs(o: SubOpt?) {
        _s.update { it.copy(subLang = o?.lang, subAuto = o?.auto == true) }
        prefs.put("subLang", o?.lang); prefs.put("subAuto", o?.auto == true)
        if (o == null) _cues.value = null
        stopCaptions() // выбрали заново — и файл автоматических качаем заново (в прошлый раз мог не загрузиться)
        val b = player.trackSelectionParameters.buildUpon()
        applyText(b, player.currentTracks)
        player.trackSelectionParameters = b.build()
        flash(if (o == null) tr("Субтитры выключены") else tr("Субтитры: {0}", o.name))
    }
    /** кнопка CC: выключить или включить — язык телефона, затем загруженные автором, затем любые */
    fun toggleCC() {
        if (s.subLang != null) { setSubs(null); return }
        val mine = Locale.getDefault().language
        val o = s.subs.firstOrNull { !it.auto && it.lang.startsWith(mine) } ?: s.subs.firstOrNull { it.auto && it.lang.startsWith(mine) }
            ?: s.subs.firstOrNull { !it.auto } ?: s.subs.firstOrNull()
        if (o == null) flash(tr("У ролика нет субтитров")) else setSubs(o)
    }
    fun setRepeat(on: Boolean) {
        _s.update { it.copy(repeat = on) }
        applyRepeat()
        flash(if (on) tr("Повтор ролика включён") else tr("Повтор выключен"))
    }
    /** таймер сна: минуты (0 — выключить), -1 — когда ролик закончится */
    /** «в конце ролика» сильнее повтора: при повторе плеер конца ролика не сообщает, и таймер сна не срабатывал никогда */
    private fun applyRepeat() { player.repeatMode = if (s.repeat && !s.sleepEnd && s.air == null) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    fun setSleep(min: Int) {
        _s.update { it.copy(sleepAt = if (min > 0) System.currentTimeMillis() + min * 60_000L else null, sleepEnd = min == -1) }
        applyRepeat()
        flash(when { min > 0 -> tr("Таймер сна: через {0} мин", min); min == -1 -> tr("Таймер сна: в конце ролика"); else -> tr("Таймер сна выключен") })
    }

    private fun subName(lang: String, auto: Boolean, translated: Boolean): String {
        val n = Locale.forLanguageTag(lang).getDisplayName(com.hubme.player.data.Lang.locale).replaceFirstChar { it.uppercase() }.ifBlank { lang }
        return when { translated -> tr("{0} (автоперевод)", n); auto -> tr("{0} (автоматические)", n); else -> n }
    }

    private fun readTracks(tracks: Tracks) {
        val hs = sortedSetOf<Int>(compareByDescending { it })
        val auds = LinkedHashMap<String, AudioOpt>()
        var curLang: String? = null
        val subs = LinkedHashMap<String, SubOpt>()
        var curSub: String? = null
        for (g in tracks.groups) {
            when (g.type) {
                C.TRACK_TYPE_VIDEO -> for (i in 0 until g.length) {
                    val f = g.getTrackFormat(i)
                    val h = qh(f.width, f.height)
                    if (h > 0 && g.isTrackSupported(i)) hs += h
                }
                C.TRACK_TYPE_TEXT -> for (i in 0 until g.length) {
                    val f = g.getTrackFormat(i)
                    val lang = f.language ?: continue
                    val id = f.id ?: lang
                    if (g.isTrackSelected(i)) curSub = id
                    if (!subs.containsKey(id)) subs[id] = SubOpt(id, lang, subName(lang, false, false), false)
                }
                C.TRACK_TYPE_AUDIO -> for (i in 0 until g.length) {
                    val f = g.getTrackFormat(i)
                    val key = f.language ?: f.label ?: continue
                    if (g.isTrackSelected(i)) curLang = f.language
                    if (!auds.containsKey(key)) auds[key] = AudioOpt(f.language, audioName(f), isOriginal(f))
                }
            }
        }
        // автоматические — из разбора ролика (к плееру они не подключены)
        val stNow = s.stream?.takeIf { it.id == player.currentMediaItem?.mediaId }
        stNow?.autoCaptions?.forEach { c -> val id = capId(c); if (!subs.containsKey(id)) subs[id] = SubOpt(id, c.lang, subName(c.lang, true, c.translated), true) }
        if (curSub == null && stNow != null && capVideo == stNow.id) curSub = capSub
        val all = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { g -> (0 until g.length).map { i -> g.getTrackFormat(i).let { f -> "${qh(f.width, f.height)}${f.codecs?.take(4) ?: ""}${if (g.isTrackSupported(i)) "" else "✗"}${if (g.isTrackSelected(i)) "•" else ""}@${f.bitrate / 1000}${if (f.frameRate > 0) "/" + f.frameRate.toInt() else ""}" } } }
        val texts = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { g -> (0 until g.length).map { i -> g.getTrackFormat(i).let { f -> "${f.id}/${f.language}/${f.sampleMimeType}" } } }
        trace("text tracks=${texts.size} ${texts.take(6)} groups=${tracks.groups.map { it.type }.distinct()} auto=${s.stream?.autoCaptions?.size}")
        trace("tracks all=$all heights=${hs.toList()} audios=${auds.values.map { (it.lang ?: "?") + (if (it.original) "*" else "") }}")
        if (hs.isNotEmpty() && hs.first() != maxDecodable && tracks.groups.any { g -> g.type == C.TRACK_TYPE_VIDEO && (0 until g.length).any { !g.isTrackSupported(it) } }) {
            maxDecodable = hs.first(); prefs.put("maxDecodable", maxDecodable) // выше этого телефон не декодирует
        }
        // оригинал первым, затем язык телефона, дальше по алфавиту
        val mine = Locale.getDefault().language
        val list = auds.values.sortedWith(compareBy<AudioOpt>({ !it.original }, { it.lang?.substringBefore('-') != mine }, { it.name.lowercase() }))
        val mineL = Locale.getDefault().language
        val subList = subs.values.sortedWith(compareBy<SubOpt>({ it.auto }, { it.lang.substringBefore('-') != mineL }, { it.name.lowercase() }))
        _s.update { it.copy(heights = hs.toList(), audios = if (list.size > 1) list else emptyList(), curLang = curLang, subs = subList, curSub = curSub) }
        val id = player.currentMediaItem?.mediaId
        if (id != null && tracksFor != id && tracks.groups.isNotEmpty()) { tracksFor = id; applyTracks() }
    }

    private fun isOriginal(f: Format) = (f.label ?: "").lowercase().let { it.contains("original") || it.contains("оригинал") } ||
        (f.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0
    /** «Немецкий», «Русский» — по-русски, как в YouTube; YouTube подписывает «Deutsch - dubbed» */
    private fun audioName(f: Format): String {
        val lang = f.language
        if (lang != null) {
            val n = Locale.forLanguageTag(lang).getDisplayName(com.hubme.player.data.Lang.locale)
            if (n.isNotBlank() && !n.equals(lang, true)) return n.replaceFirstChar { it.uppercase() }
        }
        return f.label?.substringBefore(" - ")?.trim()?.takeIf { it.isNotBlank() && !it.equals("Default", true) } ?: lang ?: tr("Звук")
    }

    fun setQuality(q: String) {
        _s.update { it.copy(quality = q) }
        prefs.put("quality", q)
        if (s.audioOnly) setAudioOnly(false) else applyTracks()
        recast()
        flash(tr("Качество: {0}", if (q == "best" && s.heights.isNotEmpty()) tr("лучшее · до {0}p", s.heights.max()) else com.hubme.player.data.Lang.inner(qualityLabel(q))))
    }
    fun setLang(lang: String?) {
        _s.update { it.copy(lang = lang) }
        prefs.put("lang", lang)
        val a = s.audios.firstOrNull { it.lang == lang } ?: s.audios.firstOrNull { it.original }
        flash(if (a != null) tr("Звук: {0}{1}", a.name, if (a.original) tr(" · оригинал") else "") else tr("Звук: исходный"))
        applyTracks()
        recast()
    }
    /** «только звук»: видео не качается; обратно — видео с того же места */
    fun setAudioOnly(on: Boolean) {
        if (s.audioOnly == on) return
        _s.update { it.copy(audioOnly = on) }
        prefs.put("audio", on)
        val st = s.stream
        if (st != null && st.hls == null) { load(player.playWhenReady, player.currentPosition / 1000.0); return }
        applyTracks()
    }
    /**
     * Скорость — на плеер. Прямой эфир быстрее 1× не идёт: ускоренный он за секунды догоняет «край» и дальше замирает
     * на каждом куске (замер 2026-12-22: при 1,5× — остановка на 1,5 с каждые 5 с). Настройка при этом не меняется:
     * следующий обычный ролик снова пойдёт на выбранной скорости.
     */
    private fun applyRate(boost: Boolean = false) {
        if (keepId != s.track?.id) dropKeep()
        val want = if (boost) maxOf(2f, s.rate) else s.rate
        val r = if (s.stream?.live == true) minOf(want, 1f) else want
        if (player.playbackParameters.speed != r) player.playbackParameters = player.playbackParameters.withSpeed(r)
        cast?.let { c -> if (c.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) && c.playbackParameters.speed != r) c.playbackParameters = androidx.media3.common.PlaybackParameters(r) }
    }
    fun setRate(r0: Float, quiet: Boolean = false) {
        // 0,25–2× с шагом 0,05
        val r = (Math.round(r0.coerceIn(0.25f, 2f) * 20) / 20f)
        _s.update { it.copy(rate = r, boost = false, keep = false, rateBack = null) }
        if (s.air == null) prefs.put("rate", r)
        applyRate()
        if (!quiet) flash(if (r != 1f && cast?.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) == false) tr("Этот телевизор играет только с обычной скоростью") else if (s.stream?.live == true && r > 1f) tr("Прямой эфир идёт на обычной скорости") else if (r == 1f) tr("Скорость обычная") else tr("Скорость {0}×", rateLabel(r)))
    }

    /** держат палец на видео — 2×, отпустили — как было; закрепили движением вниз ([keepBoost]) — остаётся до конца ролика */
    fun boost(on: Boolean) {
        if (on == s.boost) return
        if (!on && !s.keep) dropKeep() // закреплённое снимается таким же удержанием без движения вниз
        _s.update { it.copy(boost = on, keep = false) }
        applyRate(on)
    }
    private var keepId: String? = null
    /** 2× держат и ведут палец вниз — скорость остаётся без пальца. Своей настройки это не меняет. false — закреплять нечего */
    fun keepBoost(): Boolean {
        if (!s.boost || s.keep || s.stream?.live == true || (s.rate >= 2f && s.rateBack == null)) return false
        if (cast?.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) == false) return false
        keepId = s.track?.id
        _s.update { it.copy(keep = true, rateBack = it.rateBack ?: it.rate, rate = 2f) }
        return true
    }
    /** снять закреплённые 2× */
    fun releaseRate() {
        if (!dropKeep()) return
        applyRate()
        flash(if (s.rate == 1f) tr("Скорость обычная") else tr("Скорость {0}×", rateLabel(s.rate)))
    }
    private fun dropKeep(): Boolean {
        val r = s.rateBack ?: return false
        _s.update { it.copy(rate = r, rateBack = null, keep = false) }
        return true
    }

    fun setStep(sec: Int) { _s.update { it.copy(step = sec) }; prefs.put("step", sec) }
    /** ± шаг: двойное касание, кнопки, шторка */
    fun stepSkip(dir: Int) = skip(dir * s.step)

    fun setSubStyle(size: Float? = null, bg: Int? = null) {
        size?.let { v -> _s.update { it.copy(subSize = v) }; prefs.put("subSize", v) }
        bg?.let { v -> _s.update { it.copy(subBg = v) }; prefs.put("subBg", v) }
    }

    // ── трафик: в мобильной сети — потолок качества ──
    fun setMobileCap(h: Int) {
        _s.update { it.copy(mobileCap = h) }
        prefs.put("mobileCap", h)
        if (s.stream != null) applyTracks()
    }
    private fun cap(): Int? = if (s.onCell && s.mobileCap > 0) s.mobileCap else null
    /** потолок рамкой по большей стороне: годится и для горизонтальных, и для вертикальных роликов */
    private fun capBox(): Int? = cap()?.let { it * 16 / 9 + 2 }
    /**
     * Сети нет, а ролик ждёт данные — сразу говорим об этом, не дожидаясь, пока плеер переберёт свои повторы
     * (до 1.14 это были 15–20 с чёрного экрана с колёсиком). Скачанный ролик сети не ждёт — его не трогаем.
     */
    private var localItem = false
    /** когда пропала сеть; вернулась позже [longGap], а экран не открыт — звук сам не включается, ролик ждёт на паузе */
    private var offAt = 0L
    private val longGap = if (com.hubme.player.BuildConfig.DEBUG) 20_000L else 600_000L
    private fun showOffline() {
        if (online || localItem || s.castTo != null || s.track == null || s.offline) return
        if (player.playbackState == Player.STATE_BUFFERING && player.playWhenReady) _s.update { it.copy(offline = true, err = null) }
    }

    private fun watchNetwork() {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        try {
            online = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onLost(n: android.net.Network) { online = false; offAt = System.currentTimeMillis(); trace("сеть: пропала"); Graph.dropNet(); scope.launch { showOffline() } }
                override fun onCapabilitiesChanged(n: android.net.Network, c: android.net.NetworkCapabilities) {
                    val cell = !c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    val ok = c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    if (ok) scope.launch { val was = online; online = true; if (!was || s.offline || pendingLoad) netBack() }
                    scope.launch {
                        if (cell == s.onCell) return@launch
                        _s.update { it.copy(onCell = cell) }
                        Downloads.holdSmart(cell)
                        trace("сеть: ${if (cell) "мобильная" else "Wi-Fi"}")
                        // ссылки на потоки привязаны к адресу телефона: разобранное заранее в другой сети отдаст отказ
                        val keep = s.stream?.id
                        cache.keys.retainAll { it == keep }; prefetched.clear(); keepStreams()
                        if (s.stream != null) applyTracks()
                        if (cell && s.mobileCap > 0 && s.stream != null && !s.audioOnly) flash(tr("Мобильная сеть — качество до {0}p", s.mobileCap))
                    }
                }
            })
        } catch (e: Exception) { trace("сеть: не слежу (${e.message})") }
    }

    // ── ровная громкость: компрессор и ограничитель на звуке ролика ──
    private var dyn: android.media.audiofx.DynamicsProcessing? = null
    /** выравнивание громкости умеет Android 9 и новее */
    val hasStable get() = android.os.Build.VERSION.SDK_INT >= 28
    fun setStable(on: Boolean) {
        _s.update { it.copy(stable = on) }
        prefs.put("stable", on)
        applyStable()
        flash(if (on) tr("Ровная громкость включена") else tr("Ровная громкость выключена"))
    }
    private fun applyStable() {
        try { dyn?.release() } catch (_: Exception) { }
        dyn = null
        if (!s.stable || android.os.Build.VERSION.SDK_INT < 28) return
        val sid = player.audioSessionId
        if (sid == C.AUDIO_SESSION_ID_UNSET || sid == 0) return
        try {
            val cfg = android.media.audiofx.DynamicsProcessing.Config.Builder(
                android.media.audiofx.DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                false, 0, true, 1, false, 0, true,
            ).build()
            val d = android.media.audiofx.DynamicsProcessing(0, sid, cfg)
            // тихое подтягивается, громкое прижимается: порог −30 дБ, 3:1, +9 дБ после; сверху — ограничитель −1 дБ
            d.setMbcBandAllChannelsTo(0, android.media.audiofx.DynamicsProcessing.MbcBand(true, 20000f, 15f, 300f, 3f, -30f, 8f, -90f, 1f, 0f, 9f))
            d.setLimiterAllChannelsTo(android.media.audiofx.DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1f, 0f))
            d.enabled = true
            dyn = d
            trace("ровная громкость: включена (сессия $sid)")
        } catch (e: Exception) { trace("ровная громкость: не вышло (${e.message})") }
    }

    /** приложение ушло в фон без «картинки в картинке»: через 30 с перестаём качать видео, звук играет дальше */
    private var bgJob: Job? = null
    fun background(on: Boolean) {
        visible = !on
        bgJob?.cancel()
        if (on) {
            bgJob = scope.launch { delay(30_000); if (!bgAudio) { bgAudio = true; trace("фон: только звук"); capTick?.cancel(); applyTracks() } }
        } else if (bgAudio) { bgAudio = false; trace("снова на экране: видео"); applyTracks(); tickCaptions() }
    }

    // ── сторож: поток встал ──
    private var stallJob: Job? = null
    private var stallStage = 0
    private var stallId: String? = null
    /**
     * Поток встал: через 15 с — свежие ссылки, ещё через 15 с — «Авто», и если и через 2 минуты не пошёл — пауза.
     * Пока плеер ждёт данные с «играть», он держит процессор и Wi-Fi; раньше после второй попытки это длилось
     * бесконечно (2026-12-11, батарея в фоне). Ступень сбрасывается, только когда поток пошёл или ролик другой.
     */
    private fun watchStall(on: Boolean) {
        stallJob?.cancel()
        if (!on) return
        stallJob = scope.launch {
            while (true) {
                delay(if (stallStage < 2) 15_000 else 120_000)
                if (player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady) return@launch
                val st = s.stream ?: return@launch
                if (stallId != st.id) { stallId = st.id; stallStage = 0 }
                stallStage++
                when {
                    stallStage == 1 -> { cache.remove(st.id); load(true, player.currentPosition / 1000.0) }
                    stallStage == 2 -> if (s.quality != "auto" && s.quality != "best") { flash(tr("Поток завис — играю «Авто»")); _s.update { it.copy(quality = "auto") }; applyTracks() }
                    else -> { trace("поток стоит больше 2 мин — пауза"); flash(tr("Поток не идёт — пауза")); player.pause(); return@launch }
                }
            }
        }
    }

    private var retried: String? = null
    private val errTimes = ArrayDeque<Long>()
    private var errRunId: String? = null
    private var errRun = 0
    private var errRunAt = -100.0
    /** сеть есть (по системе): нет — ролик ждёт её, а не показывает ошибку */
    /** ролик не успел открыться без сети — открыть, когда появится */
    /** отвечает ли прямая ссылка (первые два байта): false — только при явном отказе сервера, сбой сети не в счёт */
    private suspend fun alive(url: String, h: Map<String, String>): Boolean {
        // не дольше 2 с: сервер молчит — играем как есть, отказ поймает onError
        val d = scope.async(Dispatchers.IO) {
            try {
                val rq = okhttp3.Request.Builder().url(url).header("Range", "bytes=0-1").header("User-Agent", h["User-Agent"] ?: UA).build()
                mediaHttp.newCall(rq).execute().use { it.code != 403 && it.code != 404 && it.code != 410 }
            } catch (_: Exception) { true }
        }
        return withTimeoutOrNull(2_000) { d.await() } ?: true
    }
    /** код ответа сервера из ошибки загрузки (и из её причин), иначе null */
    private fun httpCode(e: Throwable?): Int? {
        var c = e
        repeat(6) {
            if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) return (c as androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException).responseCode
            c = c?.cause ?: return null
        }
        return null
    }
    private fun netError(e: PlaybackException) = e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT || e.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED

    /**
     * Поток оборвался. По порядку:
     * — прямой эфир отстал от окна — догнать;
     * — сети нет — ждать её (netBack), ролик продолжится сам с того же места;
     * — сбой сети при живых ссылках — подготовить заново с того же места, без yt-dlp;
     * — иначе свежие ссылки (истекли, сменился адрес телефона: Wi-Fi ↔ мобильная сеть);
     * — больше трёх обрывов за минуту — ошибка с кнопкой, а не перезагрузка по кругу.
     */
    private fun onError(e: PlaybackException) {
        if (between) return // сбился прежний канал — новый уже готовится
        val st = s.stream ?: run { oops(tr("Ролик не играет")); return }
        val at = player.currentPosition / 1000.0
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { trace("эфир: догоняю"); player.seekToDefaultPosition(); player.prepare(); return }
        if (!online && netError(e)) {
            trace("сети нет — жду")
            _s.update { it.copy(offline = true, err = null) }
            probe()
            return
        }
        val now = System.currentTimeMillis()
        errTimes.addLast(now)
        while (errTimes.isNotEmpty() && now - errTimes.first() > 60_000) errTimes.removeFirst()
        // третий сбой подряд на одном и том же месте ролика — дальше перезагружать бессмысленно, говорим прямо
        // (до 1.15 ролик с отсутствующим у YouTube звуком перезагружался по кругу каждые 20 с без единого слова)
        if (errRunId == st.id && kotlin.math.abs(at - errRunAt) < 10) errRun++ else { errRunId = st.id; errRun = 1 }
        errRunAt = at
        if (errRun >= 3) {
            val code = httpCode(e)
            trace("третий сбой подряд на ${Fmt.clock(at)} — останавливаюсь")
            oops(if (code == 404 || code == 410 || code == 403) tr("Ролик не играет: YouTube не отдаёт его поток (ответ {0}). Попробуйте позже", code) else if (netError(e)) tr("Ролик не играет: связь с YouTube обрывается") else tr("Ролик не играет: YouTube оборвал поток"), netError(e))
            return
        }
        if (errTimes.size > 3) { oops(if (netError(e)) tr("Ролик не играет: связь с YouTube обрывается") else tr("Ролик не играет: YouTube оборвал поток"), netError(e)); return }
        val gone = httpCode(e).let { it == 403 || it == 410 }
        if (gone) trace("ссылки устарели (ответ ${httpCode(e)}) — беру свежие")
        if (!gone && netError(e) && errTimes.size == 1 && fresh(st.id) && !st.live) { trace("сбой сети — продолжаю с того же места"); player.prepare(); return }
        // сбой декодера (не потока): ссылки целы — продолжаем с того же места, а не разбираем ролик заново
        if (e.errorCode in setOf(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED) && errTimes.size == 1) { trace("сбой декодера — продолжаю с того же места"); player.prepare(); return }
        // свежие ссылки тоже отвечают 403 — дело не в ссылках, а в клиенте YouTube: берём запасной
        if (httpCode(e) == 403 && errRun >= 2 && spareFor != st.id) { spareFor = st.id; trace("свежие ссылки тоже 403 — запасной клиент YouTube") }
        retried = st.id
        cache.remove(st.id)
        load(player.playWhenReady, at) // на паузе — и свежие ссылки остаются на паузе (раньше ролик сам начинал играть)
    }

    private var probeJob: Job? = null
    /**
     * Есть ли интернет, Android после сбоя проверяет всё реже — до раза в 10 минут: связь уже вернулась, а ролик всё ждал
     * (1.31). Пока он ждёт, спрашиваем сами: пустая страница YouTube раз в 15 с, не дольше 10 минут.
     */
    private fun probe() {
        if (probeJob?.isActive == true) return
        probeJob = scope.launch {
            repeat(40) {
                delay(15_000)
                if (online || !s.offline && !pendingLoad) return@launch
                val ok = scope.async(Dispatchers.IO) {
                    try { (java.net.URL("https://www.youtube.com/generate_204").openConnection() as java.net.HttpURLConnection).run { connectTimeout = 5_000; readTimeout = 5_000; useCaches = false; try { responseCode == 204 } finally { disconnect() } } }
                    catch (_: java.io.IOException) { false }
                }.await()
                if (ok && !online) { trace("связь есть, хотя система её ещё не видит"); online = true; netBack(); return@launch }
            }
        }
    }
    /** сеть вернулась: ролик, который её ждал, продолжается сам */
    private fun netBack() {
        if (!s.offline && !pendingLoad) return
        // сети не было долго, на экран никто не смотрит — звук из кармана через час не нужен (аудит 1.18)
        val late = !visible && offAt > 0 && System.currentTimeMillis() - offAt > longGap
        trace(if (late) "сеть вернулась поздно — жду на паузе" else "сеть вернулась — продолжаю")
        if (late) player.pause()
        val reload = pendingLoad
        pendingLoad = false
        _s.update { it.copy(offline = false) }
        if (s.air != null && (reload || s.stream == null)) { if (!late) Graph.air.goLive() } else if (reload || s.stream == null) load(!s.hold && !late) else player.prepare()
        if (s.upnext?.err == true) prepareUpnext(force = true)
    }

    private fun onEnded() {
        if (between) return
        savePos(done = true)
        if (s.air == null) s.stream?.takeIf { !it.live }?.let { markWatched(it.id) }
        if (s.sleepEnd) { _s.update { it.copy(sleepEnd = false) }; applyRepeat(); flash(tr("Таймер сна: ролик закончился")); return }
        if (s.air != null) { _s.update { it.copy(hold = false) }; Graph.air.advance(); return } // передача доиграла сама — следующая тоже играет
        if (s.queue.size > 1) next(auto = true) else autoNext()
    }

    // ── управление ──
    // ── трансляция: пока идёт, управление — телевизором (Cast.player), телефон молчит ──
    private val cast: Player? get() = if (s.castTo != null) Cast.player else null
    private val ctl: Player get() = cast ?: player
    fun toCast(name: String) {
        val pos = if (player.currentMediaItem?.mediaId == s.track?.id) player.currentPosition / 1000.0 else null
        savePos()
        // эфир на паузе плеер продолжает качать — телефон тянул бы его дважды, для себя и для телевизора
        if (s.stream?.live == true) player.stop() else player.pause()
        _s.update { it.copy(castTo = name) }
        trace("трансляция: начата")
        flash(tr("Трансляция на «{0}»", name))
        if (s.track != null) load(true, pos)
    }
    /** трансляция закончилась: тот же ролик — с места, где он остановился на телевизоре, на паузе */
    fun fromCast(pos: Long) {
        if (s.castTo == null) return
        _s.update { it.copy(castTo = null, playing = false, buffering = false, err = null) }
        applyRate()
        val t = s.track
        if (t != null) {
            // на телевизоре уже шёл другой ролик — в телефоне остался старый, его не включаем
            if (player.currentMediaItem?.mediaId == t.id && player.playbackState != Player.STATE_IDLE) { if (s.stream?.live != true) player.seekTo(pos) }
            else load(false, pos.takeIf { it > 0 }?.div(1000.0))
        }
        trace("трансляция: закончилась на ${pos / 1000} с")
        flash(tr("Трансляция завершена — продолжите на телефоне"))
    }
    /** отдать ролик телевизору заново: сменили качество или язык, устарели ссылки (fresh) */
    fun recast(pos: Long = Cast.lastPos, fresh: Boolean = false) {
        if (s.castTo == null) return
        val id = s.track?.id ?: return
        if (fresh) cache.remove(id)
        load(true, pos / 1000.0)
    }
    fun castRate() = applyRate(s.boost)
    fun castEnded() { if (s.castTo != null) { _s.update { it.copy(playing = false, buffering = false) }; onEnded() } }
    fun castFailed(msg: String) { if (s.castTo != null) _s.update { it.copy(err = msg, busy = false, buffering = false, playing = false) } }

    fun toggle() {
        cast?.let { c -> if (c.isPlaying || c.playWhenReady) c.pause() else c.play(); return }
        if (preparing) { _s.update { it.copy(hold = !it.hold) }; if (s.hold) player.pause(); return }
        if (stale || player.playbackState == Player.STATE_IDLE && s.err != null) { load(true); return }
        if (airDone) { Graph.air.advance(); return }
        if (player.playbackState == Player.STATE_ENDED) { player.seekTo(0); player.play(); return }
        if (player.isPlaying || player.playWhenReady) player.pause() else player.play()
    }
    /** ролик ещё готовится (или ждёт сеть) — «играть» и «пауза» решают, каким он откроется */
    private val preparing get() = s.castTo == null && (s.busy || pendingLoad || loadJob?.isActive == true)
    /** в плеере прежний ролик: новый не открылся — «играть» открывает его заново, а не включает старый звук */
    private val stale get() = player.currentMediaItem == null || player.currentMediaItem?.mediaId != s.track?.id
    fun play() {
        cast?.let { it.play(); return }
        if (preparing) { _s.update { it.copy(hold = false) }; return }
        if (airDone) { Graph.air.advance(); return }
        if (stale) load(true) else player.play()
    }
    /** таймер сна остановил канал в конце передачи: «играть» — следующая, а не эта же с начала */
    val airDone get() = s.air != null && !between && player.playbackState == Player.STATE_ENDED
    fun pause() {
        cast?.let { it.pause(); return }
        trace("пауза${if (preparing) " (ролик готовится)" else ""}")
        if (preparing) _s.update { it.copy(hold = true) }
        player.pause()
    }
    /**
     * Перемотка. По полосе, главам и отметкам времени — с начала куска потока, в который попали (на 0–8 с раньше):
     * кусок у YouTube начинается с опорного кадра, и картинка появляется сразу. При точной перемотке декодер сперва
     * прогоняет все кадры от начала куска до нужного места — на 4K и 60 кадрах/с это 1–3 с пустого экрана на каждую
     * перемотку (до 1.14 так было всегда). Шаг ±10 с — точный, чтобы шаги складывались ровно; на тяжёлых потоках
     * (от 1440p или от 50 кадров/с) — к ближайшему началу куска.
     */
    fun seekTo(ms: Long, how: androidx.media3.exoplayer.SeekParameters = androidx.media3.exoplayer.SeekParameters.PREVIOUS_SYNC) {
        val c = ctl
        val d = c.duration
        // «только звук»: опорных кадров нет — перемотка точная
        if (c === player) player.setSeekParameters(if (s.audioOnly) androidx.media3.exoplayer.SeekParameters.EXACT else how)
        c.seekTo(if (d > 0) ms.coerceIn(0, d - 500) else ms.coerceAtLeast(0))
    }
    /** перемотка с подсказкой поверх видео; повторные нажатия в ту же сторону складываются, как в YouTube */
    private var bumpJob: Job? = null
    fun skip(d: Int) {
        if (s.stream?.live == true) return
        val f = player.videoFormat
        val heavy = f != null && !s.audioOnly && (qh(f.width, f.height) >= 1440 || f.frameRate >= 50f)
        seekTo(positionMs() + d * 1000L, if (heavy) androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC else androidx.media3.exoplayer.SeekParameters.EXACT)
        val b = s.bump
        val now = System.currentTimeMillis()
        val sameDir = b != null && (b.d > 0) == (d > 0) && now - b.at < 1000
        _s.update { it.copy(bump = Bump(if (sameDir) b!!.d + d else d, now)) }
        bumpJob?.cancel()
        bumpJob = scope.launch { delay(900); _s.update { it.copy(bump = null) } }
    }
    // ── очередь: queue[0] — что играет сейчас,
    // дальше — только то, что вы сами поставили («В очередь», «Играть следующим», «Воспроизвести все»). Открытый ролик
    // в очередь не попадает, досмотренное из неё уходит; «Назад» — по роликам этого запуска ──
    private val played = ArrayDeque<Track>()
    private fun pushPlayed() {
        val t = (if (s.air != null) aside else s.track) ?: return
        played.removeAll { it.id == t.id }
        played.addLast(t)
        while (played.size > 50) played.removeFirst()
        _s.update { it.copy(recent = played.map { p -> p.id }) }
    }

    /** играть ролик i очереди: он становится текущим, прежний — в «Назад», остальное в очереди остаётся */
    fun playAt(i: Int) {
        if (i !in s.queue.indices) return
        if (i == 0) { load(true); return }
        savePos(); pushPlayed(); leaveAir()
        _s.update { it.copy(queue = listOf(it.queue[i]) + it.queue.drop(1).filterIndexed { j, _ -> j != i - 1 }, cur = 0) }
        saveQueue(); load(true); prepareUpnext()
    }
    fun next(auto: Boolean = false) {
        if (s.air != null) { Graph.air.zap(1); return }
        if (s.queue.size <= 1) { autoNext(); return }
        savePos(); pushPlayed()
        _s.update { it.copy(queue = it.queue.drop(1), cur = 0) }
        saveQueue(); load(true, auto = auto); prepareUpnext()
    }
    fun prev() {
        if (s.air != null) { Graph.air.zap(-1); return }
        // эфир — сразу к прежнему ролику (0 — это начало окна эфира); новый не открылся — в плеере ещё старый, его место не в счёт
        val here = cast != null || !stale
        if (played.isEmpty() || (here && s.stream?.live != true && positionMs() > 5000)) { if (here && s.stream?.live != true) seekTo(0); return }
        savePos()
        val t = played.removeLast()
        _s.update { it.copy(queue = listOf(t) + it.queue.filter { q -> q.id != t.id }, cur = 0, recent = played.map { p -> p.id }) }
        saveQueue(); load(true); prepareUpnext()
    }

    /** play — играть сейчас (очередь не трогается), queue — в конец очереди, audio — сейчас и только звук */
    fun add(items: List<Track>, mode: String = "play") {
        if (items.isEmpty()) return
        if (mode == "audio" && !s.audioOnly) { _s.update { it.copy(audioOnly = true) }; prefs.put("audio", true) }
        if (mode == "queue") {
            if (s.queue.isEmpty()) {
                _s.update { it.copy(queue = items, cur = 0) }; saveQueue()
                flash(tr("В очереди: {0}", items[0].title.ifBlank { tr("ролик") }))
                load(false); prepareUpnext(); return
            }
            val fresh = items.filter { t -> s.queue.none { it.id == t.id } }
            _s.update { it.copy(queue = it.queue + fresh) }; saveQueue()
            flash(if (fresh.size > 1) tr("В очереди: {0}", Fmt.videos(fresh.size)) else if (fresh.isNotEmpty()) tr("В очереди: {0}", fresh[0].title.ifBlank { tr("ролик") }) else tr("Уже в очереди"))
            prepareUpnext(); return
        }
        savePos()
        if (s.air != null || s.track?.id != items[0].id) pushPlayed()
        leaveAir()
        val upcoming = s.queue.drop(1).filter { q -> items.none { it.id == q.id } }
        _s.update { it.copy(queue = items + upcoming, cur = 0) }
        saveQueue()
        load(true, items[0].start)
        prepareUpnext()
    }
    fun playNext(t: Track) {
        if (s.queue.isEmpty()) { _s.update { it.copy(queue = listOf(t), cur = 0) }; saveQueue(); load(false); prepareUpnext(); return }
        if (s.track?.id == t.id) return
        _s.update { it.copy(queue = listOf(it.queue[0], t) + it.queue.drop(1).filter { q -> q.id != t.id }, cur = 0) }
        saveQueue()
        flash(tr("Следующим: {0}", t.title.ifBlank { tr("ролик") }))
        prepareUpnext()
    }
    fun removeAt(i: Int) {
        if (i !in s.queue.indices) return
        if (i == 0) { if (s.queue.size > 1) next() else close(); return }
        _s.update { it.copy(queue = it.queue.filterIndexed { j, _ -> j != i }) }
        saveQueue(); prepareUpnext()
    }
    fun move(from: Int, to: Int) {
        if (from !in s.queue.indices || to !in s.queue.indices || from == to || from == 0 || to == 0) return
        val q = s.queue.toMutableList()
        q.add(to, q.removeAt(from))
        _s.update { it.copy(queue = q) }
        saveQueue(); prepareUpnext()
    }
    /** «Очистить очередь» — всё, кроме того, что играет. Возвращает прежнюю — для «Вернуть» */
    fun clearQueue(): Pair<List<Track>, Int> {
        val before = s.queue to 0
        _s.update { it.copy(queue = it.queue.take(1), cur = 0) }
        saveQueue(); prepareUpnext()
        return before
    }
    fun restoreQueue(before: Pair<List<Track>, Int>) {
        val curT = s.track
        _s.update { it.copy(queue = listOfNotNull(curT) + before.first.drop(1).filter { t -> t.id != curT?.id }, cur = 0) }
        saveQueue(); prepareUpnext()
    }
    /** крестик мини-плеера: остановить и закрыть (очередь тоже — как в YouTube) */
    fun close() {
        // телевизор выключили: возвращается то, что смотрели до него
        if (s.air != null) { stopAll(mine()); saveQueue(); prepareUpnext(); return }
        savePos(); pushPlayed()
        stopAll(Saved())
        saveQueue()
    }
    /** вышли из инкогнито: что там играло — закрываем, возвращается очередь, которая была до него */
    fun leaveIncognito() {
        stopAll(prefs.get("queue", Saved()))
        // «Назад» и разобранные ссылки — тоже: иначе ролик из инкогнито открылся бы кнопкой и записался на телефон
        played.clear(); cache.clear()
        _s.update { it.copy(recent = emptyList()) }
        prepareUpnext()
    }
    private fun stopAll(next: Saved) {
        leaveAir()
        loadSeq++
        pendingLoad = false
        stopCaptions()
        player.stop(); player.clearMediaItems()
        if (s.castTo != null) Cast.clear()
        _s.update { it.copy(queue = next.queue, cur = next.cur, stream = null, busy = false, hold = false, err = null, offline = false, upnext = null) }
    }

    /** ссылка (поделились, открыли) — играть ролик или плейлист; t=… — с этого места */
    fun openLink(text: String, mode: String = "play"): Boolean {
        val url = Links.find(text) ?: text.trim().takeIf { Links.isYouTube(it) } ?: return false
        val id = Links.id(url)
        val list = Links.playlist(url)
        if (id != null && (list == null || list.startsWith("RD"))) {
            add(listOf(Track(id = id, start = Links.start(url).takeIf { it > 0 })), mode)
            return true
        }
        if (list != null) scope.launch {
            _s.update { it.copy(busy = true) }
            flash(tr("Открываю плейлист…"), 15_000)
            val items = try { Graph.api.playlist(list, id) } catch (e: Exception) {
                try { Graph.ytdlp.flat("https://www.youtube.com/playlist?list=$list", 200) } catch (_: Exception) { emptyList() }
            }
            _s.update { it.copy(busy = false) }
            val start = Links.start(url).takeIf { it > 0 }
            // плейлист закрыт или ролика в нём нет, а ссылка — на ролик: открываем сам ролик
            if (id != null && items.none { it.id == id }) {
                flash(if (items.isEmpty()) tr("Плейлист закрыт — открываю ролик") else tr("Ролика нет в плейлисте — открываю один"))
                add(listOf(Track(id = id, start = start)), mode); return@launch
            }
            if (items.isEmpty()) { flash(tr("Плейлист пустой или закрыт")); return@launch }
            flash(tr("Плейлист: {0}", Fmt.videos(items.size)))
            val from = id?.let { v -> items.indexOfFirst { it.id == v } }?.takeIf { it >= 0 } ?: 0
            add(items.drop(from).mapIndexed { i, t -> if (i == 0 && start != null) t.copy(start = start) else t }, mode)
            com.hubme.player.ui.Ui.openWatch()
        }
        return true
    }

    // ── «Дальше само» ──
    private var upJob: Job? = null
    fun setAuto(a: AutoSource) {
        _s.update { it.copy(auto = a) }
        prefs.put("auto", a.name)
        flash(if (a == AutoSource.Off) tr("Автопродолжение выключено") else tr("Дальше играть: {0}", com.hubme.player.data.Lang.inner(a.label)))
        prepareUpnext()
    }
    fun refreshUpnext() = prepareUpnext(force = true)

    fun prepareUpnext(force: Boolean = false) {
        if (s.air != null) return
        val seed = s.queue.lastOrNull()
        val src = s.auto
        if (seed == null || src == AutoSource.Off) { _s.update { it.copy(upnext = null) }; return }
        val u = s.upnext
        if (!force && u != null && u.src == src && u.forId == seed.id && (u.loading || u.items.isNotEmpty())) return
        upJob?.cancel()
        _s.update { it.copy(upnext = Upnext(seed.id, src, if (u?.src == src && u.forId == seed.id) u.items else emptyList(), true)) }
        upJob = scope.launch {
            var bad = false
            val items: List<Track> = try {
                when (src) {
                    AutoSource.Similar -> {
                        val p = Graph.repo.pageFor(seed.id)
                        val rel = p.related
                        val first = p.autoplay?.let { a -> rel.firstOrNull { it.id == a } }
                        val list = listOfNotNull(first) + rel.filter { it.id != first?.id }
                        list.ifEmpty { Graph.ytdlp.flat("https://www.youtube.com/watch?v=${seed.id}&list=RD${seed.id}", 25).filter { it.id != seed.id } }
                    }
                    AutoSource.Rec -> Graph.repo.feedItems(com.hubme.player.data.FeedKey.Rec)
                    AutoSource.Subs -> Graph.repo.feedItems(com.hubme.player.data.FeedKey.Subs)
                    AutoSource.Off -> emptyList()
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { bad = true; emptyList() }
            _s.update { it.copy(upnext = Upnext(seed.id, src, items, false, bad)) }
        }
    }

    private var autoBusy = false
    private fun autoNext(skip: String? = null) {
        if (autoBusy || s.auto == AutoSource.Off) return
        autoBusy = true
        scope.launch {
            try {
                var list = s.upnextList()
                if (list.isEmpty()) { prepareUpnext(force = true); upJob?.join(); list = s.upnextList() }
                val t = list.firstOrNull { it.id != skip }
                if (t == null) { flash(tr("Дальше пока нечего — выберите другую подборку")); return@launch }
                savePos(); pushPlayed()
                _s.update { it.copy(queue = listOf(t) + it.queue.drop(1), cur = 0) }
                saveQueue()
                flash(tr("Дальше: {0}", t.title.ifBlank { tr("ролик") }))
                load(true, auto = true)
                prepareUpnext()
            } finally { autoBusy = false }
        }
    }

    // ── реклама внутри ролика (SponsorBlock, включается в настройках) ──

    fun setSkipAds(on: Boolean) {
        prefs.put("skipAds", on)
        _s.update { it.copy(skipAds = on) }
        flash(if (on) tr("Рекламу внутри роликов пропускаю") else tr("Реклама внутри роликов не пропускается"))
    }
    /** разметка — когда ролик открыт; запуск её не ждёт */
    private fun watchAds() {
        scope.launch {
            _s.map { p -> p.stream?.takeIf { p.skipAds && !it.live }?.let { it.id to it.duration } }.distinctUntilChanged().collectLatest { v ->
                keptAds.clear(); adDone = null; adJob?.cancel()
                if (s.ads.isNotEmpty()) _s.update { it.copy(ads = emptyList()) }
                if (v == null) return@collectLatest
                val ads = com.hubme.player.data.Sponsor.load(v.first, v.second)
                trace(if (ads == null) "реклама в ролике: SponsorBlock не ответил" else "реклама в ролике: ${ads.size} ${if (ads.isEmpty()) "" else ads.joinToString(", ") { "${Fmt.clock(it.from / 1000.0)}–${Fmt.clock(it.to / 1000.0)}" }}")
                if (!ads.isNullOrEmpty()) _s.update { it.copy(ads = ads) }
            }
        }
    }
    /** раз в секунду: внутри рекламы — прыжок сразу, до неё меньше секунды — точно к её началу */
    private fun adTick() {
        if (adJob?.isActive == true) return
        val pos = positionMs()
        val rate = ctl.playbackParameters.speed.coerceAtLeast(0.25f)
        val ad = s.ads.firstOrNull { pos < it.to - 1000 && pos >= it.from - 1100 * rate && it !in keptAds } ?: return
        if (adDone?.let { it.first == ad && System.currentTimeMillis() - it.second < 15_000 } == true) {
            // вернулись назад сами, дальше одного куска, — значит, хотите посмотреть
            if (pos in ad.from..(ad.to - 9_000)) keptAds.add(ad)
            return
        }
        if (pos >= ad.from) skipAd(ad)
        else adJob = scope.launch {
            delay(((ad.from - pos) / rate).toLong())
            val now = positionMs()
            if (ctl.isPlaying && ad in s.ads && now >= ad.from - 300 && now < ad.to) skipAd(ad)
        }
    }
    private fun skipAd(ad: com.hubme.player.data.Ad) {
        val id = s.stream?.id
        val from = positionMs()
        adDone = ad to System.currentTimeMillis()
        // точно: с начала куска было бы ещё до 8 с рекламы
        seekTo(ad.to, androidx.media3.exoplayer.SeekParameters.EXACT)
        val sec = ((ad.to - from) / 1000).coerceAtLeast(1)
        trace("реклама: пропуск ${Fmt.clock(from / 1000.0)} → ${Fmt.clock(ad.to / 1000.0)}")
        flash(tr("Реклама пропущена · {0}", Fmt.clock(sec.toDouble())), 6_000, tr("Вернуть") to {
            if (s.stream?.id == id) { keptAds.add(ad); seekTo(ad.from, androidx.media3.exoplayer.SeekParameters.EXACT); _s.update { it.copy(note = null, noteAct = null) } }
        })
    }

    // ── подсказки поверх видео ──
    private var noteJob: Job? = null
    fun flash(t: String, ms: Long = 2800, act: Pair<String, () -> Unit>? = null) {
        _s.update { it.copy(note = t, noteAct = act) }
        noteJob?.cancel()
        noteJob = scope.launch { delay(ms); _s.update { if (it.note == t) it.copy(note = null, noteAct = null) else it } }
    }

    private var loadAt = 0L
    private var cueSeen = false
    /** самое высокое качество, которое декодирует этот телефон (узнаём по первому ролику) — для подготовки списков */
    private var maxDecodable: Int = prefs.get("maxDecodable", Int.MAX_VALUE)
    /** журнал плеера (logcat «HubmePlayer»): без ссылок и без входа */
    fun trace(msg: String) = com.hubme.player.data.Journal.log(msg)
    /** что грузилось: список потоков или кусок видео/звука — без адреса */
    /** что за адрес не открылся — без подписи, IP и номера ролика: только вид списка, itag и язык */
    private fun what(u: android.net.Uri): String {
        val seg = u.pathSegments
        val keep = setOf("itag", "xtags", "lang", "tlang", "kind", "fmt", "type")
        val parts = ArrayList<String>()
        seg.firstOrNull { it.startsWith("hls_") || it == "timedtext" }?.let { parts += it }
        for (i in 0 until seg.size - 1) if (seg[i] in keep) parts += "${seg[i]}=${seg[i + 1].take(60)}"
        runCatching { for (k in keep) u.getQueryParameter(k)?.let { parts += "$k=${it.take(60)}" } }
        return if (parts.isEmpty()) "" else " · " + parts.joinToString(" ")
    }
    private fun kind(u: Uri, d: androidx.media3.exoplayer.source.MediaLoadData): String = when {
        u.host?.startsWith("manifest.") == true -> "список"
        d.dataType == C.DATA_TYPE_MEDIA -> d.trackFormat?.let { if (it.height > 0) "видео ${qh(it.width, it.height)}p" else "звук" } ?: "кусок"
        else -> "данные ${d.dataType}"
    }
    private var rebufAt = 0L
    private var seekAt = 0L
    private fun mbps(bps: Long) = if (bps <= 0) "?" else String.format(Locale.US, "%.1f", bps / 1_000_000.0)
    /** причина сбоя коротко и без адресов: «HTTP 403», «SocketTimeoutException ← …» */
    private fun why(e: Throwable) = generateSequence(e) { it.cause }.take(3).joinToString(" ← ") { c ->
        (c as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.let { "HTTP ${it.responseCode}" }
            ?: (c.javaClass.simpleName + (c.message?.let { m -> ": " + m.replace(Regex("https?://\\S+"), "…").take(80) } ?: ""))
    }

    /** новый ролик ещё готовится или не открылся — в плеере прежний, его место и длина к новому не относятся */
    fun positionMs() = if (cast != null) Cast.pos() else if (stale) 0L else player.currentPosition
    fun durationMs() = (if (cast == null && stale) 0L else ctl.duration).takeIf { it > 0 } ?: ((s.stream?.duration ?: s.track?.duration ?: 0.0) * 1000).toLong()
    /** место для экрана: ролик из прошлого запуска ещё не загружен — показываем, где остановились, а не 0:00 */
    fun shownPosMs(): Long {
        if (cast == null && stale) return ((s.track?.let { it.start ?: savedPos(it.id)?.toDouble() } ?: 0.0) * 1000).toLong()
        return positionMs()
    }
    fun bufferedMs() = ctl.bufferedPosition

    /** слушать телевизор: играет ли, кончился ли ролик (тогда — следующий, как на телефоне) */
    fun watchCast() { Cast.player?.let { listenTv(it) } }
    fun listenTv(p: Player) {
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (s.castTo == null) return
                _s.update { it.copy(playing = isPlaying) }
                Cast.playing(isPlaying)
                if (!isPlaying) savePos()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (s.castTo == null) return
                // конец ролика и отказ телевизора библиотека не сообщает — их слушает Cast
                if (state != Player.STATE_IDLE) _s.update { it.copy(buffering = state == Player.STATE_BUFFERING, err = null) }
            }
        })
    }

    companion object {
        /** потолок для окошка поверх приложений: 720p рамкой по большей стороне */
        /** HDR по строке кодека: VP9 профиль 2/3, HEVC Main10, AV1 10 бит */
        fun hdrCodec(c: String?): Boolean = c != null && (c.startsWith("vp09.02") || c.startsWith("vp09.03") || c.startsWith("hvc1.2") || c.startsWith("hev1.2") || (c.startsWith("av01") && c.split('.').getOrNull(3) == "10"))
        /** доля измеренной скорости сети, на которую плеер рассчитывает при выборе качества */
        private const val BW_FRACTION = 0.75f
        /** …и на первый кусок после старта и перемотки, когда запаса нет: кусок ~5 с должен прийти примерно за 2 с */
        private const val START_FRACTION = 0.45f
        private val STD = intArrayOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)
        /** качество, как его называет YouTube: 3840×1920 — 2160p, 1080×1920 (вертикальное) — 1080p */
        fun qh(w: Int, h: Int): Int {
            if (w <= 0 || h <= 0) return maxOf(w, h, 0)
            val short = minOf(w, h)
            val long = maxOf(w, h)
            val v = maxOf(short, long * 9 / 16)
            return STD.minByOrNull { kotlin.math.abs(it - v) } ?: v
        }
        const val STREAM_TTL = 4 * 3600_000L // ссылки YouTube живут ~6 ч — берём свежие раньше
        const val UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
    }
}
