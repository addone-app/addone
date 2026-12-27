package com.hubme.player.player

import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Телевизор с DLNA как обычный плеер Media3: шторка, кнопки громкости и Engine управляют им так же, как Chromecast.
 * Сам телевизор о себе не сообщает — раз в секунду спрашиваем, что он делает и где; пультом его тоже могут остановить.
 */
@OptIn(UnstableApi::class)
class TvPlayer(val tv: Dlna.Tv, private val dial: Dlna.Dial, private val on: Events) : SimpleBasePlayer(Looper.getMainLooper()) {
    interface Events {
        /** телевизор взялся за ролик */
        fun started()
        fun ended()
        fun failed(why: String)
        /** ролик закрыли пультом, телевизор выключили или он пропал из сети */
        fun closed()
        /** остановился докачать, хотя его не трогали */
        fun stalled()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** команды и вопросы — строго по одному */
    private val wire = Dispatchers.IO.limitedParallelism(1)
    private var item: MediaItem? = null
    private var play = false
    private var state = Player.STATE_IDLE
    private var pos = 0L
    private var posAt = 0L
    private var len = 0L
    private var vol = 0
    private var muted = false
    private var volMax = 100
    private var took = false
    private var opened = 0L
    /** до этого времени ответы телевизора о «играет/пауза» и месте не важнее только что нажатого */
    private var quiet = 0L
    private var watch: Job? = null
    private var opening: Job? = null

    private suspend fun ask(s: Dlna.Srv?, action: String, vararg a: Pair<String, String>): Map<String, String> =
        if (s == null) emptyMap() else withContext(wire) { Dlna.call(tv.host, s, action, dial, a.toList()) }
    private suspend fun quietly(s: Dlna.Srv?, action: String, vararg a: Pair<String, String>): Map<String, String>? =
        try { ask(s, action, *a) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    /** команда, без которой нельзя: отказали — ещё дважды с паузой */
    private suspend fun sure(s: Dlna.Srv?, action: String, vararg a: Pair<String, String>): Map<String, String> {
        repeat(2) { try { return ask(s, action, *a) } catch (e: Dlna.Refused) { if (e.code == 701) throw e; delay(400) } }
        return ask(s, action, *a)
    }

    /** отвечает ли телевизор; заодно — его громкость */
    suspend fun hello(): Boolean {
        // отказ — тоже ответ: Samsung после простоя на первую команду отвечает 402, а дальше слушается
        val ok = try { sure(tv.av, "GetTransportInfo"); true } catch (e: CancellationException) { throw e } catch (_: Dlna.Refused) { true } catch (_: Exception) { false }
        if (ok) quietly(tv.rc, "GetVolume", "Channel" to "Master")?.get("CurrentVolume")?.toIntOrNull()?.let { vol = it; invalidateState() }
        return ok
    }

    /** показать ролик с места start; ms — длина (0 — эфир) */
    fun open(m: MediaItem, url: String, mime: String, title: String, thumb: String?, ms: Long, start: Long) {
        opening?.cancel(); watch?.cancel()
        item = m; play = true; state = Player.STATE_BUFFERING; pos = start; posAt = 0; len = ms; took = false
        opened = SystemClock.elapsedRealtime()
        invalidateState()
        opening = scope.launch {
            try {
                sure(tv.av, "SetAVTransportURI", "CurrentURI" to url, "CurrentURIMetaData" to Dlna.about(title, url, mime, ms, thumb))
                // Samsung начинает сам, как только открыл, и на «играть» тогда отвечает отказом 701 — это не ошибка
                try { sure(tv.av, "Play", "Speed" to "1") } catch (e: Dlna.Refused) { if (e.code != 701) throw e }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { state = Player.STATE_IDLE; invalidateState(); on.failed(e.message ?: "нет связи"); return@launch }
            watch = scope.launch { follow(start) }
        }
    }

    private suspend fun follow(start: Long) {
        var lost = 0
        /** где телевизор встал докачивать: продолжил с этого же места — не успевает сеть, с другого — мотали пультом */
        var stuck: Long? = null
        var goTo = start.takeIf { it > 1500 && len > 0 }
        while (scope.isActive) {
            val asked = SystemClock.elapsedRealtime()
            val t = try { ask(tv.av, "GetTransportInfo") } catch (e: CancellationException) { throw e } catch (_: Dlna.Refused) { emptyMap() } catch (_: Exception) { null }
            val now = SystemClock.elapsedRealtime()
            if (t == null) { if (++lost >= 6) { on.closed(); return }; delay(1500); continue }
            lost = 0
            when (t["CurrentTransportState"]) {
                "PLAYING" -> {
                    if (!took) { took = true; state = Player.STATE_READY; mark(if (goTo == null) 0L else start); on.started() }
                    if (goTo != null) { quiet = now + 4000; quietly(tv.av, "Seek", "Unit" to "REL_TIME", "Target" to Dlna.clock(goTo)); mark(goTo); goTo = null }
                    if (asked >= quiet) {
                        state = Player.STATE_READY; play = true; place()
                        stuck?.let { if (kotlin.math.abs(pos - it) < 4000) on.stalled() }
                        stuck = null
                    } else stuck = null
                }
                "PAUSED_PLAYBACK" -> if (took && asked >= quiet) { state = Player.STATE_READY; play = false; place() }
                "TRANSITIONING" -> if (took && asked >= quiet && state == Player.STATE_READY && play) { mark(now()); stuck = pos; state = Player.STATE_BUFFERING; invalidateState() }
                "STOPPED", "NO_MEDIA_PRESENT" -> if (asked >= quiet) {
                    val err = t["CurrentTransportStatus"].let { it != null && it != "OK" }
                    if (took) {
                        // конец ролика и «Назад» на пульте выглядят одинаково; Samsung говорит причину, у прочих — по месту
                        val why = quietly(tv.av, "X_GetStoppedReason")?.get("StoppedReason")
                        val end = if (why.isNullOrEmpty()) len > 0 && now() >= len - 5000 else why.contains("FINISHED")
                        state = Player.STATE_IDLE; play = false; invalidateState()
                        if (end) on.ended() else if (err || why?.contains("ERROR") == true) on.failed("остановился: ${why ?: "ошибка"}") else on.closed()
                        return
                    }
                    if (err || now - opened > 12_000) { state = Player.STATE_IDLE; invalidateState(); on.failed(if (err) "ошибка телевизора" else "не начал"); return }
                }
            }
            delay(if (took && !play) 2500 else 1000)
        }
    }
    private suspend fun place() {
        val p = quietly(tv.av, "GetPositionInfo") ?: return invalidateState()
        Dlna.ms(p["RelTime"])?.let { mark(it) }
        if (len > 0) Dlna.ms(p["TrackDuration"])?.takeIf { it > 0 }?.let { len = it }
        invalidateState()
    }
    private fun mark(ms: Long) { pos = ms; posAt = SystemClock.elapsedRealtime(); invalidateState() }
    private fun now(): Long = if (took && play && state == Player.STATE_READY) (pos + SystemClock.elapsedRealtime() - posAt).let { if (len > 0) it.coerceAtMost(len) else it } else pos

    /** остановить показ: телевизор вернётся к тому, что было до ролика */
    fun close() {
        opening?.cancel(); watch?.cancel()
        item = null; state = Player.STATE_IDLE; play = false; took = false; invalidateState()
        scope.launch { quietly(tv.av, "Stop") }
    }
    /** больше не нужен: последняя команда успевает уйти */
    fun drop(stop: Boolean) {
        opening?.cancel(); watch?.cancel()
        scope.launch { if (stop) quietly(tv.av, "Stop"); scope.cancel() }
    }

    override fun getState(): State {
        val b = State.Builder().setAvailableCommands(COMMANDS)
            .setPlayWhenReady(play, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (item == null) Player.STATE_IDLE else state)
            .setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(volMax).build())
            .setDeviceVolume(vol.coerceIn(0, volMax)).setIsDeviceMuted(muted)
        item?.let { m ->
            b.setPlaylist(listOf(MediaItemData.Builder(m.mediaId).setMediaItem(m).setIsSeekable(len > 0).setIsDynamic(len <= 0)
                .setDurationUs(if (len > 0) len * 1000 else C.TIME_UNSET).build()))
            b.setContentPositionMs { now() }
        }
        return b.build()
    }

    private fun ok(): ListenableFuture<*> = Futures.immediateVoidFuture()
    private fun hush(ms: Long) { quiet = SystemClock.elapsedRealtime() + ms }
    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        pos = now(); posAt = SystemClock.elapsedRealtime(); play = playWhenReady
        if (took) { hush(2000); scope.launch { if (playWhenReady) quietly(tv.av, "Play", "Speed" to "1") else quietly(tv.av, "Pause") } }
        return ok()
    }
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (len <= 0) return ok()
        val to = positionMs.coerceIn(0, (len - 1000).coerceAtLeast(0))
        pos = to; posAt = SystemClock.elapsedRealtime()
        if (took) { hush(4000); scope.launch { quietly(tv.av, "Seek", "Unit" to "REL_TIME", "Target" to Dlna.clock(to)); if (play) quietly(tv.av, "Play", "Speed" to "1") } }
        return ok()
    }
    override fun handleStop(): ListenableFuture<*> { close(); return ok() }
    override fun handleRelease(): ListenableFuture<*> { drop(false); return ok() }
    private fun volume(v: Int): ListenableFuture<*> {
        vol = v.coerceIn(0, volMax)
        val to = vol
        scope.launch { if (to == vol) quietly(tv.rc, "SetVolume", "Channel" to "Master", "DesiredVolume" to "$to") } // держат кнопку — уходит только последнее
        return ok()
    }
    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int) = volume(deviceVolume)
    override fun handleIncreaseDeviceVolume(flags: Int) = volume(vol + 1)
    override fun handleDecreaseDeviceVolume(flags: Int) = volume(vol - 1)
    override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> { this.muted = muted; scope.launch { quietly(tv.rc, "SetMute", "Channel" to "Master", "DesiredMute" to if (muted) "1" else "0") }; return ok() }

    private companion object {
        val COMMANDS: Player.Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP, Player.COMMAND_RELEASE, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
            Player.COMMAND_GET_DEVICE_VOLUME, Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
        ).build()
    }
}
