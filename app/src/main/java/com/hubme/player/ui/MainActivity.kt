package com.hubme.player.ui

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import com.google.common.util.concurrent.ListenableFuture
import com.hubme.player.Graph
import com.hubme.player.player.PlaybackService
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.hubme.player.data.Links
import com.hubme.player.data.tr

/**
 * Одно окно на всё. Не пересоздаётся при складывании/разворачивании Fold, повороте и «картинке в картинке»
 * (configChanges в манифесте), поэтому ролик идёт дальше без перезапуска.
 */
class MainActivity : ComponentActivity() {
    private var controller: ListenableFuture<MediaController>? = null
    private var wasLoggedIn = Graph.account.loggedIn
    private var autoFull = false

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getStringExtra("a")) {
                "back" -> Graph.engine.skip(-10)
                "toggle" -> Graph.engine.toggle()
                "fwd" -> Graph.engine.skip(10)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        Graph.wake()
        LoginActivity.wipeLeft()
        Ui.top // состояние экрана создаём здесь, а не внутри снимка Compose (там его менять нельзя)
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(ACTION_PIP), ContextCompat.RECEIVER_NOT_EXPORTED)
        // назад с главного экрана: играет — уйти в фон (звук дальше), иначе закрыть
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (Graph.engine.player.isPlaying) moveTaskToBack(true) else finish() }
        })
        // ссылку берём один раз: из «Недавних» и после пересоздания окна приходит тот же запрос — вчерашний ролик включался снова
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) handle(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@MainActivity).windowLayoutInfo(this@MainActivity).collect {
                    lastFold = it.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                    if (lastFold != null) Ui.foldable = true
                    Ui.applyPosture(forced ?: posture(it))
                    Graph.engine.trace("сгиб: ${it.displayFeatures.joinToString { f -> (f as? FoldingFeature)?.let { ff -> "${ff.state} ${ff.orientation} ${ff.bounds}" } ?: f.toString() }} → ${Ui.posture}")
                }
            }
        }
        lifecycleScope.launch {
            Graph.engine.state.combine(snapshotFlow { Ui.watchOpen to Ui.fullscreen }) { s, w -> Triple(s.playing, s.audioOnly || s.track == null, s.aspect) to w }
                .distinctUntilChanged().collect { updatePip() }
        }
        lifecycleScope.launch { snapshotFlow { Ui.fullscreen }.collect { applyFullscreen(it) } }
        // Flex: видео занимает верхнюю половину целиком — полоса состояния поверх него не нужна (свайп от края её покажет)
        lifecycleScope.launch {
            snapshotFlow { Ui.watchOpen && Ui.posture is Posture.Table && !Ui.fullscreen }.distinctUntilChanged().collect { on ->
                val c = WindowCompat.getInsetsController(window, window.decorView)
                if (on) { c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c.hide(WindowInsetsCompat.Type.statusBars()) }
                else if (!Ui.fullscreen) c.show(WindowInsetsCompat.Type.statusBars())
            }
        }
        setContent {
            val dark = when (Ui.theme) { "light" -> false; "system" -> isSystemInDarkTheme(); else -> true }
            // над роликом полоса состояния чёрная и в светлой теме — часы и батарея там должны быть белыми
            val cfg = androidx.compose.ui.platform.LocalConfiguration.current
            val split = Ui.posture is Posture.Book || (cfg.screenWidthDp >= 600 && cfg.orientation == Configuration.ORIENTATION_LANDSCAPE && Ui.posture !is Posture.Table)
            val blackTop = Ui.fullscreen || (Ui.watchOpen && !split)
            LaunchedEffect(dark, blackTop) {
                val c = WindowCompat.getInsetsController(window, window.decorView)
                c.isAppearanceLightStatusBars = !dark && !blackTop
                c.isAppearanceLightNavigationBars = !dark
            }
            HubmeTheme(dark) { AppRoot(onPip = ::enterPip) }
        }
    }

    override fun onStart() {
        super.onStart()
        // держим службу воспроизведения: звук в фоне, шторка и экран блокировки
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        Graph.engine.background(false)
        com.hubme.player.player.Cast.foreground(true)
        Graph.repo.onForeground()
        if (Graph.account.loggedIn != wasLoggedIn) { wasLoggedIn = Graph.account.loggedIn; Graph.repo.onLoginChanged() }
    }

    // вернулись из настроек Android: разрешение на яркость могли дать. Не onStart: в «картинке в картинке» его не бывает
    override fun onResume() { super.onResume(); Light.refresh(this) }
    override fun onStop() {
        Graph.repo.taste.flush()
        super.onStop()
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        // не видно — и окошка тоже (экран погас, окошко убрали): через 30 с только звук. Раньше окошко исключалось,
        // и при погасшем экране видео до 4K качалось и декодировалось часами (2026-12-11, батарея в фоне)
        if (!isChangingConfigurations) Graph.engine.background(true)
        // телевизор: вышли — ролик на паузе (или телевизор выключили); «только звук» играет дальше
        if (Tv.on && !isChangingConfigurations && Graph.engine.state.value.let { it.playing && !it.audioOnly }) Graph.engine.pause()
        com.hubme.player.player.Cast.foreground(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) handle(intent)
    }

    override fun onDestroy() {
        unregisterReceiver(pipReceiver)
        super.onDestroy()
    }

    // только в отладочной сборке: эмулятор не сообщает «полураскрыт», подставляем сгиб из системы в нужном положении
    private var forced: Posture? = null
    private var lastFold: FoldingFeature? = null

    /** поделились ссылкой или открыли ссылку YouTube */
    /** место касания — для меню «у пальца» (Kit.TapMenu) */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN || ev.actionMasked == android.view.MotionEvent.ACTION_UP) { Ui.tapX = ev.x.toInt(); Ui.tapY = ev.y.toInt() }
        return super.dispatchTouchEvent(ev)
    }

    private fun handle(i: Intent?) {
        if (com.hubme.player.BuildConfig.DEBUG && i?.hasExtra("cc") == true) {
            val l = i.getStringExtra("cc")
            Graph.engine.setSubs(Graph.engine.state.value.subs.firstOrNull { it.lang == l || it.id == l })
            return
        }
        if (com.hubme.player.BuildConfig.DEBUG && i?.hasExtra("welcome") == true) { Ui.showWelcome(); return }
        // отладка: поставить ролики в очередь (через запятую) — так проверяется пропуск битого
        if (com.hubme.player.BuildConfig.DEBUG && i?.hasExtra("queue") == true) {
            Graph.engine.add(i.getStringExtra("queue")!!.split(',').map { com.hubme.player.data.Track(id = it) }, "queue")
            return
        }
        // отладка: оставить звук без картинки — так проверяется сторож в VideoSurface
        if (com.hubme.player.BuildConfig.DEBUG && i?.hasExtra("blind") == true) { Graph.engine.player.clearVideoSurface(); return }
        if (com.hubme.player.BuildConfig.DEBUG && i?.hasExtra("posture") == true) {
            val wb = androidx.window.layout.WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(this).bounds
            val b = lastFold?.bounds ?: android.graphics.Rect(wb.width() / 2, wb.height() / 2, wb.width() / 2 + 1, wb.height() / 2 + 1)
            forced = when (i.getStringExtra("posture")) {
                "table" -> Posture.Table(b.top, b.bottom)
                "book" -> Posture.Book(b.left, b.right)
                else -> null
            }
            Ui.applyPosture(forced ?: Posture.Flat)
            Graph.engine.trace("сгиб подставлен: ${Ui.posture}")
            return
        }
        if (i?.getStringExtra("open") == "update") { com.hubme.player.data.Updates.unhide(); Ui.go(Screen.Home); return }
        if (com.hubme.player.BuildConfig.DEBUG && i?.hasExtra("updates") == true) {
            Graph.prefs.put("updUrl", i.getStringExtra("updates")!!); lifecycleScope.launch { com.hubme.player.data.Updates.daily(applicationContext) }
            return
        }
        // нажали уведомление: ролик, комментарии или канал — и сразу «прочитано»
        i?.getStringExtra("ntf")?.let { id -> Graph.repo.notifs.value.firstOrNull { it.id == id } }?.let { n ->
            if (n.videoId != null || n.channelId != null) { if (Ui.welcome) { Ui.welcome = false; Ui.welcomeAgain = false }; Ui.openNotif(n); return }
        }
        if (i?.getStringExtra("open") == "notifications") { Ui.go(Screen.Notifications); return }
        val text = when (i?.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> i.dataString
            else -> null
        } ?: return
        // ответ на комментарий, а списка уведомлений уже нет
        val reply = i?.getBooleanExtra("reply", false) == true
        if (reply) i?.getStringExtra("link")?.let { m -> Links.id(text)?.let { v -> Graph.repo.linkComment(v, m) } }
        if (!Ui.openLink(text)) Graph.engine.flash(tr("Это не ссылка на YouTube"))
        // пришли со ссылкой — сразу ролик; знакомство покажем, когда откроют само приложение
        else if (Ui.welcome) { Ui.welcome = false; Ui.welcomeAgain = false }
        if (reply) Ui.showComments()
    }

    // ── «картинка в картинке» ──
    private fun pipParams(): PictureInPictureParams {
        val s = Graph.engine.state.value
        val a = s.aspect.coerceIn(1 / 2.39f, 2.39f)
        val b = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((a * 1000).toInt(), 1000))
            .setActions(listOf(
                action("back", androidx.media3.session.R.drawable.media3_icon_skip_back_10, tr("Назад 10 с"), 1),
                action("toggle", if (s.playing) androidx.media3.session.R.drawable.media3_icon_pause else androidx.media3.session.R.drawable.media3_icon_play, if (s.playing) tr("Пауза") else tr("Играть"), 2),
                action("fwd", androidx.media3.session.R.drawable.media3_icon_skip_forward_10, tr("Вперёд 10 с"), 3),
            ))
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(pipReady()).setSeamlessResizeEnabled(true)
        Ui.videoRect?.let { b.setSourceRectHint(it) }
        return b.build()
    }
    private fun pipReady() = Graph.engine.state.value.let { s -> !Tv.on && s.playing && s.castTo == null && !s.audioOnly && s.track != null && (Ui.watchOpen || Ui.fullscreen) }
    /** Android 8–11 сам в «картинку в картинке» не уходит — помогаем, когда нажали «Домой» */
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (android.os.Build.VERSION.SDK_INT < 31 && pipReady()) enterPip() }
    private fun action(a: String, icon: Int, title: String, code: Int): RemoteAction {
        val pi = PendingIntent.getBroadcast(this, code, Intent(ACTION_PIP).setPackage(packageName).putExtra("a", a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return RemoteAction(Icon.createWithResource(this, icon), title, title, pi)
    }
    private fun updatePip() { try { setPictureInPictureParams(pipParams()) } catch (_: Exception) { } }
    fun enterPip() {
        val s = Graph.engine.state.value
        if (s.audioOnly || s.track == null || s.castTo != null) return
        try { enterPictureInPictureMode(pipParams()) } catch (_: Exception) { }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        Ui.pip = isInPictureInPictureMode
        Graph.engine.pip(isInPictureInPictureMode)
        // закрыли окошко крестиком — как в YouTube, пауза
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) Graph.engine.pause()
    }

    // ── полный экран: системные панели прячутся; на узком внешнем экране — поворот в горизонталь ──
    private fun applyFullscreen(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            fullscreenOrientation(resources.configuration)
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            autoFull = false
            // яркость окна, заданная жестом, и замок — только на время полного экрана
            Light.leave(this)
            Ui.locked = false
        }
    }

    /** во весь экран: на узком внешнем экране — горизонтально; на внутреннем — как держат (поворот не фиксируем).
     *  Пересчитывается при каждой смене экрана: раскрыли телефон во весь экран — фиксация с внешнего экрана снимается */
    private fun fullscreenOrientation(cfg: Configuration) {
        val narrow = cfg.smallestScreenWidthDp < 600
        val landVideo = Graph.engine.state.value.aspect >= 1f
        val want = if (narrow && landVideo && !autoFull) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (requestedOrientation != want) requestedOrientation = want
    }

    /** повернули узкий экран горизонтально во время ролика — во весь экран, как в YouTube; обратно — выйти */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        com.hubme.player.data.Lang.refresh(this) // язык могли сменить в настройках телефона
        // окошко поверх приложений — узкое и горизонтальное, но это не поворот телефона: до 1.14 ролик из-за него сам
        // уходил во весь экран и оставался так, если окошко закрыли и открыли приложение заново
        if (isInPictureInPictureMode) return
        if (Ui.fullscreen) fullscreenOrientation(newConfig)
        else if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val narrow = newConfig.smallestScreenWidthDp < 600
        if (narrow && Ui.watchOpen && newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE && !Ui.fullscreen && Ui.posture == Posture.Flat) { autoFull = true; Ui.fullscreen = true }
        else if (autoFull && newConfig.orientation == Configuration.ORIENTATION_PORTRAIT && Ui.fullscreen && requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) Ui.fullscreen = false
    }

    private fun posture(info: WindowLayoutInfo): Posture {
        val f = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() ?: return Posture.Flat
        if (f.state != FoldingFeature.State.HALF_OPENED) return Posture.Flat
        val b = f.bounds
        return if (f.orientation == FoldingFeature.Orientation.HORIZONTAL) Posture.Table(b.top, b.bottom) else Posture.Book(b.left, b.right)
    }

    companion object { const val ACTION_PIP = "com.hubme.player.PIP" }
}
