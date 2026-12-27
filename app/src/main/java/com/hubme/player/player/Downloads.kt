package com.hubme.player.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hubme.player.Graph
import com.hubme.player.R
import com.hubme.player.data.FeedKey
import com.hubme.player.data.J
import com.hubme.player.data.Links
import com.hubme.player.data.Stream
import com.hubme.player.data.Taste
import com.hubme.player.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import com.hubme.player.data.tr

/** что скачано: ролик (для списка и плеера), высота, умная ли загрузка (её можно удалить самим) */
@Serializable
data class DlMeta(val t: Track, val height: Int, val smart: Boolean = false, val at: Long = System.currentTimeMillis(), val thumb: String? = null)

/** строка списка загрузок: состояние, процент, сколько занято */
data class DlInfo(val id: String, val meta: DlMeta, val state: Int, val pct: Float, val bytes: Long) {
    val done get() = state == Download.STATE_COMPLETED
    val failed get() = state == Download.STATE_FAILED
}

/**
 * Загрузки: ролик в память телефона, в выбранном качестве — только внутри приложения (своя папка
 * приложения, недоступная другим), играет без сети. HLS качает Media3 DownloadManager: нужный вариант видео + звук
 * оригинала, куски — в SimpleCache. Ссылки YouTube живут ~6 ч: загрузка, прерванная дольше, начинается заново.
 * Умные загрузки: по Wi-Fi и на зарядке — свежее из подписок и верх рекомендаций в пределах квоты; просмотренное удаляется.
 */
@OptIn(UnstableApi::class)
object Downloads {
    lateinit var cache: SimpleCache; private set
    lateinit var manager: DownloadManager; private set
    @Volatile var headers: Map<String, String> = emptyMap()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _list = MutableStateFlow<List<DlInfo>>(emptyList())
    val list: StateFlow<List<DlInfo>> = _list.asStateFlow()

    fun init(ctx: Context) {
        val db = StandaloneDatabaseProvider(ctx)
        cache = SimpleCache(File(ctx.noBackupFilesDir, "downloads"), NoOpCacheEvictor(), db)
        manager = DownloadManager(ctx, db, cache, dataSource(), Executors.newFixedThreadPool(3)).apply { maxParallelDownloads = 2 }
        manager.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(m: DownloadManager, d: Download, e: Exception?) { refresh(); tick(); if (d.state == Download.STATE_COMPLETED) Graph.engine.trace("загрузка: ${d.request.id} готова, ${d.bytesDownloaded / 1_000_000} МБ") }
            override fun onDownloadRemoved(m: DownloadManager, d: Download) = refresh()
            override fun onInitialized(m: DownloadManager) { refresh(); tick() }
        })
    }

    /**
     * проценты меняются без событий — пока что-то правда качается, раз в секунду; ждёт Wi-Fi или зарядку — молчит.
     * Раньше секундный опрос базы шёл всё время жизни процесса, пока в очереди хоть что-то было.
     */
    private var ticker: kotlinx.coroutines.Job? = null
    private fun downloading() = manager.currentDownloads.any { it.state == Download.STATE_DOWNLOADING }
    private fun tick() {
        if (ticker?.isActive == true || !downloading()) return
        ticker = scope.launch { while (isActive && downloading()) { delay(1000); refresh() } }
    }

    fun dataSource() = ResolvingDataSource.Factory(OkHttpDataSource.Factory(OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()).setUserAgent(Engine.UA)) { spec ->
        val h = headers
        if (h.isEmpty()) spec else spec.withAdditionalHeaders(h)
    }

    private fun meta(d: Download): DlMeta? = try { J.decodeFromString(DlMeta.serializer(), d.request.data.decodeToString()) } catch (_: Exception) { null }

    fun refresh() {
        val out = ArrayList<DlInfo>()
        try {
            manager.downloadIndex.getDownloads().use { c ->
                while (c.moveToNext()) { val d = c.download; meta(d)?.let { out += DlInfo(d.request.id, it, d.state, d.percentDownloaded, d.bytesDownloaded) } }
            }
        } catch (_: Exception) { }
        val live = manager.currentDownloads.associateBy { it.request.id }
        _list.value = out.map { i -> live[i.id]?.let { d -> i.copy(state = d.state, pct = d.percentDownloaded, bytes = d.bytesDownloaded) } ?: i }.sortedByDescending { it.meta.at }
    }

    fun done(id: String): Download? = try { manager.downloadIndex.getDownload(id)?.takeIf { it.state == Download.STATE_COMPLETED } } catch (_: Exception) { null }
    fun usedBytes(): Long = _list.value.sumOf { it.bytes }

    /** скачанный ролик для плеера: те же адреса, что при загрузке (куски — из SimpleCache), только скачанные варианты */
    fun offline(id: String): Pair<Stream, MediaItem>? {
        val d = done(id) ?: return null
        val m = meta(d) ?: return null
        val st = Stream(
            id = id, title = m.t.title, channel = m.t.channel, channelId = m.t.channelId, duration = m.t.duration, thumb = m.thumb,
            live = false, hls = d.request.uri.toString(), audio = null, progressive = null, heights = listOf(m.height), headers = emptyMap(), chapters = emptyList(),
        )
        val item = d.request.toMediaItem().buildUpon().setMimeType(MimeTypes.APPLICATION_M3U8)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(m.t.title).setDisplayTitle(m.t.title).setArtist(m.t.channel ?: "YouTube").setArtworkUri(Uri.parse(m.thumb ?: Links.thumb(id, true))).build())
            .build()
        return st to item
    }

    /** скачать ролик в качестве height (по большей стороне — как потолок в мобильной сети) */
    fun start(ctx: Context, t: Track, height: Int, smart: Boolean = false, fromWork: Boolean = false): kotlinx.coroutines.Job? {
        if (done(t.id) != null) { if (!smart) Graph.engine.flash(tr("Уже скачано")); return null }
        return scope.launch {
            try {
                if (!smart) Graph.engine.flash(tr("Готовлю загрузку…"))
                val st = Graph.engine.streamFor(t.id)
                val hls = st.hls ?: throw IllegalStateException(tr("у ролика нет потока для загрузки"))
                // у свежих роликов части списков (звук, avc1) у YouTube может ещё не быть — загрузка оборвалась бы на середине
                if (Playlists.health(hls)?.partial == true) throw IllegalStateException(tr("YouTube ещё не подготовил этот ролик для загрузки — попробуйте позже"))
                headers = st.headers
                val item = MediaItem.Builder().setUri(hls).setMimeType(MimeTypes.APPLICATION_M3U8).setMediaId(t.id).build()
                val helper = DownloadHelper.forMediaItem(ctx, item, DefaultRenderersFactory(ctx), dataSource())
                suspendCancellableCoroutine { k ->
                    helper.prepare(object : DownloadHelper.Callback {
                        override fun onPrepared(h: DownloadHelper, tracksInfoAvailable: Boolean) { k.resume(Unit) }
                        override fun onPrepareError(h: DownloadHelper, e: java.io.IOException) { k.resumeWithException(e) }
                    })
                }
                val m = height * 16 / 9 + 2
                val orig = st.lists.firstOrNull { it.original }?.lang
                val params = TrackSelectionParameters.Builder().setMaxVideoSize(m, m).setForceHighestSupportedBitrate(true)
                    .apply { orig?.let { setPreferredAudioLanguage(it) } }.setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true).build()
                for (i in 0 until helper.periodCount) { helper.clearTrackSelections(i); helper.addTrackSelection(i, params) }
                val meta = DlMeta(t.copy(title = t.title.ifBlank { st.title }, channel = t.channel ?: st.channel, channelId = t.channelId ?: st.channelId, duration = t.duration ?: st.duration, nope = null, noChannel = null, unhist = null), height, smart, thumb = st.thumb)
                val req = helper.getDownloadRequest(t.id, J.encodeToString(DlMeta.serializer(), meta).encodeToByteArray())
                helper.release()
                // по расписанию приложение закрыто, службу из фона Android не даёт — качает сам менеджер, пока идёт задача
                if (fromWork) { manager.addDownload(req); manager.resumeDownloads() }
                else DownloadService.sendAddDownload(ctx, HubmeDownloadService::class.java, req, false)
                if (!smart) Graph.engine.flash(tr("Скачиваю «{0}» · {1}p", meta.t.title.take(40), height))
                Graph.engine.trace("загрузка: ${t.id} ${height}p${if (smart) " (умная)" else ""} поставлена")
            } catch (e: Exception) {
                Graph.engine.trace("загрузка: ${t.id} не вышла: ${e.message}")
                if (!smart) Graph.engine.flash(tr("Не скачалось: {0}", e.message ?: tr("ошибка")))
            }
        }
    }

    /** загрузки, прерванные выгрузкой приложения, продолжить: менеджер сам стоит на паузе, пока не запущена служба */
    fun resume(ctx: Context) {
        scope.launch {
            delay(3_000) // сначала ролик и лента
            refresh()
            if (_list.value.any { !it.done && !it.failed }) try { DownloadService.start(ctx, HubmeDownloadService::class.java) } catch (e: Exception) { Graph.engine.trace("загрузки: не продолжились (${e.javaClass.simpleName})") }
        }
    }

    /** умные загрузки — только по Wi-Fi: на мобильной сети незаконченные ждут (ролики, поставленные руками, качаются) */
    fun holdSmart(cell: Boolean) {
        _list.value.filter { it.meta.smart && !it.done && !it.failed }.forEach { manager.setStopReason(it.id, if (cell) 1 else Download.STOP_REASON_NONE) }
    }

    fun remove(ctx: Context, id: String) { DownloadService.sendRemoveDownload(ctx, HubmeDownloadService::class.java, id, false) }

    // ── умные загрузки ──
    val smartOn get() = Graph.prefs.get("smartDl", false)
    val quotaGb get() = Graph.prefs.get("smartQuota", 5)
    val smartHeight get() = Graph.prefs.get("smartHeight", 720)
    fun setSmart(ctx: Context, on: Boolean) { Graph.prefs.put("smartDl", on); scheduleSmart(ctx) ; if (on) Graph.engine.flash(tr("Умные загрузки: по Wi-Fi и на зарядке")) }
    fun setQuota(gb: Int) = Graph.prefs.put("smartQuota", gb)
    fun setSmartHeight(h: Int) = Graph.prefs.put("smartHeight", h)

    fun scheduleSmart(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!smartOn) { wm.cancelUniqueWork("hubme-smart"); return }
        val req = PeriodicWorkRequestBuilder<SmartWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build())
            .build()
        wm.enqueueUniquePeriodicWork("hubme-smart", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** МБ в минуту ролика — чтобы прикинуть, влезет ли в квоту */
    private fun mbPerMin(h: Int) = when { h <= 360 -> 4; h <= 480 -> 6; h <= 720 -> 11; else -> 20 }

    /**
     * Прогон умных загрузок: убрать посмотренное и старше недели (только умные), потом добрать свежее из подписок и
     * верх рекомендаций (не смотренное, до часа длиной), пока помещается в квоту.
     */
    suspend fun smartRun(ctx: Context, fromWork: Boolean = false) {
        if (!smartOn) return
        if (Graph.engine.state.value.onCell) { if (!fromWork) Graph.engine.flash(tr("Умные загрузки — только по Wi-Fi")); return }
        if (!fromWork) Graph.engine.flash(tr("Собираю: свежее из подписок и рекомендации"))
        refresh()
        val now = System.currentTimeMillis()
        _list.value.filter { it.meta.smart && (Graph.repo.seen(it.meta.t, cur = null) || now - it.meta.at > 7 * 86400_000L || it.failed) }.forEach { if (fromWork) manager.removeDownload(it.id) else remove(ctx, it.id) }
        delay(500); refresh()
        val quota = quotaGb * 1_000_000_000L
        var used = usedBytes()
        val have = _list.value.mapTo(HashSet()) { it.id }
        val subs = if (Graph.account.loggedIn) try { Graph.repo.feedItems(FeedKey.Subs).filter { (Taste.ageHours(it.published) ?: 999f) <= 48 } } catch (_: Exception) { emptyList() } else emptyList()
        val rec = try { Graph.repo.feedItems(FeedKey.Rec).take(15) } catch (_: Exception) { emptyList() }
        val cands = (subs + rec).distinctBy { it.id }.filter { it.id !in have && !it.live && !Graph.repo.seen(it, cur = null) && (it.duration ?: 0.0) in 60.0..3600.0 }
        var n = 0
        for (t in cands) {
            val est = ((t.duration ?: 600.0) / 60.0 * mbPerMin(smartHeight) * 1_000_000).toLong()
            if (used + est > quota) continue
            val job = start(ctx, t, smartHeight, smart = true, fromWork = fromWork)
            used += est; n++
            if (n >= 12) break
            job?.join() // yt-dlp не перегружать: по одному
            delay(1000)
        }
        Graph.engine.trace("умные загрузки: поставлено $n, занято ${used / 1_000_000} МБ из ${quota / 1_000_000}")
    }
}

@OptIn(UnstableApi::class)
class HubmeDownloadService : DownloadService(FOREGROUND_ID, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, CHANNEL, R.string.channel_downloads, 0) {
    override fun getDownloadManager(): DownloadManager = Downloads.manager
    override fun getScheduler(): Scheduler? = null
    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): android.app.Notification =
        DownloadNotificationHelper(this, CHANNEL).buildProgressNotification(this, R.drawable.ic_stat_hubme, null, null, downloads, notMetRequirements)
    /** Android 15+: загрузки в фоне — до 6 ч в сутки, потом систему надо послушаться сразу, иначе она роняет приложение */
    override fun onTimeout(startId: Int, fgsType: Int) { Graph.engine.trace("загрузки: система остановила (6 ч в сутки)"); stopSelf() }
    companion object { private const val FOREGROUND_ID = 7; private const val CHANNEL = "downloads" }
}

class SmartWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        kotlinx.coroutines.withContext(Dispatchers.Main) { Downloads.smartRun(applicationContext, fromWork = true) }
        // задача живёт, пока качается (до 9 мин из 10 разрешённых); не успело — продолжится следующим заходом, снова по Wi-Fi
        val left = { Downloads.list.value.any { it.meta.smart && !it.done && !it.failed } }
        kotlinx.coroutines.withTimeoutOrNull(9 * 60_000L) { Downloads.manager.resumeDownloads(); while (left()) delay(3_000) }
        return if (left() && runAttemptCount < 12) Result.retry() else Result.success()
    }
}
