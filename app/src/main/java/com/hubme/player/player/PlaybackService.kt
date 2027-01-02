package com.hubme.player.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.collect.ImmutableList
import com.hubme.player.Graph
import com.hubme.player.R
import com.hubme.player.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.hubme.player.data.tr

/** Плеер для шторки, экрана блокировки, часов и наушников: «вперёд/назад» листают нашу очередь и «Дальше само». */
@OptIn(UnstableApi::class)
class SessionPlayer(player: Player, private val engine: Engine) : ForwardingPlayer(player) {
    private val extra = listOf(
        Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
    )
    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon().addAll(*extra.toIntArray()).build()
    override fun isCommandAvailable(command: Int) = command in extra || super.isCommandAvailable(command)
    override fun hasNextMediaItem() = true
    override fun hasPreviousMediaItem() = true
    override fun seekToNext() = engine.next()
    override fun seekToNextMediaItem() = engine.next()
    override fun seekToPrevious() = engine.prev()
    override fun seekToPreviousMediaItem() = engine.prev()
    // «играть» с наушников и из шторки после конца Media3 начинает с перемотки на начало; на канале дальше — следующая передача
    override fun seekToDefaultPosition() { if (!engine.airDone) super.seekToDefaultPosition() }
    override fun play() = engine.play()
    // «пауза» из шторки и с наушников — тоже через engine: ролик, который ещё готовится, откроется на паузе
    override fun pause() = engine.pause()
    override fun prepare() { if (mediaItemCount > 0) super.prepare() } // ролик ещё не загружен — его откроет play()
    override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) engine.play() else engine.pause()
}

/**
 * Звук в фоне и при выключенном экране, управление в шторке и на экране блокировки (замена полоски Hubme для Mac):
 * ⟲10 · ⏮ · ▶ · ⏭ · ⟳10.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        val engine = Graph.engine
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val back = CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
            .setSessionCommand(BACK).setDisplayName(tr("Назад")).setSlots(CommandButton.SLOT_OVERFLOW).build()
        val fwd = CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_10)
            .setSessionCommand(FWD).setDisplayName(tr("Вперёд")).setSlots(CommandButton.SLOT_OVERFLOW).build()
        session = MediaSession.Builder(this, engine.sessionPlayer)
            .setSessionActivity(open)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(BACK).add(FWD).build())
                        // что играть, решает приложение: чужой ролик или адрес сюда не поставить
                        .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                            .removeAll(androidx.media3.common.Player.COMMAND_SET_MEDIA_ITEM, androidx.media3.common.Player.COMMAND_CHANGE_MEDIA_ITEMS).build())
                        .build()
                // «играть» на наушниках после того, как система выгрузила приложение (MediaButtonReceiver): ролики собирает
                // engine, готового списка у нас нет — отказ здесь Media3 понимает как «просто play()», а это engine.play()
                override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
                    Futures.immediateFailedFuture(IllegalStateException("ролик откроет engine.play()"))
                override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                    when (customCommand.customAction) { BACK.customAction -> engine.stepSkip(-1); FWD.customAction -> engine.stepSkip(1) }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .setMediaButtonPreferences(ImmutableList.of(back, fwd))
            .build()
        // началась или закончилась трансляция — шторка управляет тем, что играет. Без этого во время трансляции играющим
        // считался стоящий на паузе плеер телефона, и система могла усыпить приложение, а с ним и раздачу ролика
        scope.launch { engine.state.map { it.castTo }.distinctUntilChanged().collect { session?.player = engine.sessionPlayer } }
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).setChannelName(R.string.channel_playback).build()
                .apply { setSmallIcon(R.drawable.ic_stat_hubme) }
        )
    }

    /**
     * Служба открыта (так требует Android для наушников и экрана блокировки), но подключиться к ней напрямую может только
     * система, само приложение и те, кому пользователь дал доступ к уведомлениям. Иначе любое приложение видело бы, что
     * играет — и в инкогнито, — и подсовывало бы свои адреса. uid < 0 — внутренний вызов Media3 (кнопки наушников).
     */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        if (controllerInfo.uid < 0 || controllerInfo.uid == android.os.Process.myUid() || controllerInfo.isTrusted) session else null

    /** старый способ (MediaBrowser) минует проверку выше: Media3 спрашивает сессию, не зная, кто пришёл. Нам он не нужен */
    override fun onBind(intent: Intent?): android.os.IBinder? = if (intent?.action == "android.media.browse.MediaBrowserService") null else super.onBind(intent)

    companion object {
        private val BACK = SessionCommand("hubme.back10", Bundle.EMPTY)
        private val FWD = SessionCommand("hubme.fwd10", Bundle.EMPTY)
    }

    /**
     * Нажали «играть» на наушниках, а приложения в памяти нет: система ждёт уведомление службы не дольше 5 с, ролик же на
     * холодную открывается 5–9 с. Показываем своё «Открываю…» под тем же номером, дальше его сменит обычное. Ролик за
     * 40 с не открылся (нет сети, пустая очередь) — служба закрывается.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON && Graph.engine.player.mediaItemCount == 0 && Graph.engine.state.value.castTo == null) try {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            nm.createNotificationChannel(android.app.NotificationChannel(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID, tr("Воспроизведение"), android.app.NotificationManager.IMPORTANCE_LOW))
            val t = Graph.engine.state.value.track
            val n = androidx.core.app.NotificationCompat.Builder(this, DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_hubme).setContentTitle(t?.title?.ifBlank { null } ?: "aDDone").setContentText(if (t == null) tr("Очередь пуста") else tr("Открываю…")).setSilent(true).build()
            androidx.core.app.ServiceCompat.startForeground(this, DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            Graph.engine.trace("«играть» с наушников: приложение было выгружено, открываю последний ролик")
            scope.launch {
                kotlinx.coroutines.delay(if (t == null) 1_000 else 40_000)
                if (Graph.engine.player.mediaItemCount == 0) { androidx.core.app.ServiceCompat.stopForeground(this@PlaybackService, androidx.core.app.ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        } catch (e: Exception) { Graph.engine.trace("«играть» с наушников: служба не поднялась (${e.javaClass.simpleName})") }
        return super.onStartCommand(intent, flags, startId)
    }

    /** смахнули приложение из недавних: играет — играет дальше, на паузе — закрываемся */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            Graph.engine.savePos()
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run { release() }
        session = null
        super.onDestroy()
    }
}
