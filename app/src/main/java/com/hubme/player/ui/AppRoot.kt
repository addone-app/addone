package com.hubme.player.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.composables.icons.lucide.ArrowUpToLine
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.BookmarkPlus
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Headphones
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Library
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.ListVideo
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Rss
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.composables.icons.lucide.UserRound
import com.composables.icons.lucide.Tv
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.UserX
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.hubme.player.Graph
import kotlinx.coroutines.delay
import com.hubme.player.data.FeedKey
import com.hubme.player.data.Links
import com.hubme.player.data.tr

@Composable
fun AppRoot(onPip: () -> Unit) {
    val ps = Graph.engine.state.collectAsState()
    val p by ps
    // экран не гаснет, пока видео играет или грузится; в «только звук» — гаснет
    val view = LocalView.current
    // догрузка на паузе — не повод: раньше экран не гас до утра, если пауза (таймер сна) пришлась на буферизацию (2026-12-11)
    val keepOn = p.track != null && !p.audioOnly && (p.playing || ((p.buffering || p.busy) && Graph.engine.player.playWhenReady))
    DisposableEffect(view, keepOn) { view.keepScreenOn = keepOn; onDispose { view.keepScreenOn = false } }
    // свёрнут в мини-плеер — качество до 1080p (Engine.mini)
    val inMini = p.track != null && !Ui.watchOpen && !Ui.pip && !Ui.fullscreen
    LaunchedEffect(inMini) { Graph.engine.mini(inMini) }
    CompositionLocalProvider(LocalP provides p, LocalPS provides ps) {
        // одно видео на весь экран: переезжает между видами (сложен, развёрнут, Flex, полный экран) без перезагрузки
        val player = remember { movableContentOf { m: Modifier, mode: PMode -> PlayerBox(m, mode, onCollapse = { Ui.collapseWatch() }, onPip = onPip) } }
        BackHandler(enabled = Ui.menu != null || Ui.settings || Ui.fullscreen || Ui.watchOpen || Ui.stack.size > 1 || (Ui.topic != null && Ui.top == Screen.Home) || (Ui.subsCh != null && Ui.top == Screen.Subs) || (Tv.on && Ui.top != Screen.Home)) { Ui.back() }
        Box(Modifier.fillMaxSize().background(if (Ui.pip || Ui.fullscreen) Color.Black else hx.page)) {
            when {
                Ui.pip -> player(Modifier.fillMaxSize(), PMode.Bare)
                Ui.welcome -> Welcome()
                Ui.fullscreen && p.track != null -> player(Modifier.fillMaxSize(), PMode.Full)
                else -> Main(player)
            }
            if (Ui.settings && !Ui.pip) SettingsSheet { Ui.settings = false }
            Ui.menu?.let { if (!Ui.pip) TrackMenu(it) }
            Ui.saveFor?.let { if (!Ui.pip) SaveSheet(it) }
            if (Ui.chapters && !Ui.pip) ChaptersSheet()
            Ui.editMix?.let { if (!Ui.pip) MixEditor(it) }
            Ui.mixFor?.let { if (!Ui.pip) MixPicker(it) }
            Ui.dlFor?.let { if (!Ui.pip) DownloadPicker(it) }
            if (Ui.castSheet && !Ui.pip) CastSheet()
        }
    }
}

/** мини-плеер внизу — его размеры; по ним же ролик сворачивается точно в окошко с видео */
object MiniGeom {
    /** полоса — по самой длинной надписи языка («Библиотека», «Subscriptions», «Suscripciones»), чтобы та не касалась краёв кнопки */
    val rail: androidx.compose.ui.unit.Dp get() = rails.getOrPut(com.hubme.player.data.Lang.code) {
        val p = android.graphics.Paint().apply { textSize = 110f; typeface = android.graphics.Typeface.DEFAULT_BOLD }
        // телевизор: в меню ещё поиск и настройки, и запас от края — у части телевизоров он срезан
        maxOf(84f, (if (Tv.on) TV_TABS else TABS).maxOf { p.measureText(it.second) } / 10f + 26f).dp + if (Tv.on) 14.dp else 0.dp
    }
    private val rails = HashMap<String, androidx.compose.ui.unit.Dp>()
    val rowH = 64.dp
    fun thumbW(wide: Boolean) = if (wide) 96.dp else 80.dp
    fun side(wide: Boolean) = if (wide) 16.dp else 8.dp
    /** от низа (над системной полоской): над нижним меню на узком экране, у края — на широком */
    fun bottom(wide: Boolean) = if (wide) 12.dp else 64.dp
    /** весь мини-плеер в координатах области под ним (без бокового меню) */
    fun box(d: Density, wide: Boolean, areaW: Float, areaH: Float, navBottom: Float): Rect = with(d) {
        val b = areaH - navBottom - bottom(wide).toPx()
        Rect(side(wide).toPx(), b - rowH.toPx() - 2.dp.toPx(), areaW - side(wide).toPx(), b)
    }
    /** окошко с видео в мини-плеере, в координатах окна */
    fun thumb(d: Density, wide: Boolean, windowH: Float, navBottom: Float): Rect = with(d) {
        val w = thumbW(wide).toPx(); val h = w * 9f / 16f
        val left = (if (wide) rail else 0.dp).toPx() + side(wide).toPx() + 8.dp.toPx()
        val rowTop = windowH - navBottom - bottom(wide).toPx() - rowH.toPx()
        val top = rowTop + (rowH.toPx() - h) / 2f
        Rect(left, top, left + w, top + h)
    }
}

@Composable
private fun Main(player: PlayerSlot) {
    val hasTrack = sel { it.track != null }
    val d = LocalDensity.current
    // размеры — из окна, а не BoxWithConstraints: видео переезжает между мини-плеером и экраном ролика, и при переезде
    // между двумя «подкомпозициями» (их делает BoxWithConstraints) Compose 1.9 падает (ArrayIndexOutOfBounds в SlotTable)
    val win = LocalWindowInfo.current.containerSize
    val wide = with(d) { win.width.toDp() } >= 600.dp
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navPx = with(d) { navBottom.toPx() }
    val statusTop = WindowInsets.statusBars.getTop(d).toFloat()
    val winH = win.height.toFloat()
    val rail = if (wide) with(d) { MiniGeom.rail.toPx() } else 0f
    // мини-плеер и окошко с видео — в координатах окна; жест ловит общий предок мини-плеера и свёрнутого видео
    // (видео рисует экран ролика поверх мини-плеера и забирает касание себе)
    val mini = MiniGeom.box(d, wide, win.width - rail, winH, navPx).translate(rail, 0f)
    val thumb = MiniGeom.thumb(d, wide, winH, navPx)
    val travel = thumb.top - statusTop
    Box(Modifier.fillMaxSize().miniDrag(mini, thumb, travel) { Graph.engine.state.value.track != null && !Ui.watchOpen }) {
        CompositionLocalProvider(LocalWide provides wide) {
            // меню на месте и под открытым роликом — когда ролик сворачивается, под ним уже готовый экран, ничего не прыгает
            Row(Modifier.fillMaxSize()) {
                if (wide) NavRail()
                Box(Modifier.weight(1f).fillMaxHeight().tvArea()) {
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            // пульт: открыли экран или закрыли ролик — выбор там, где был
                            if (Tv.on) LaunchedEffect(Ui.top, Ui.watchOpen) { Tv.arrive() }
                            // телевизор: список заканчивается над мини-плеером — выбранная карточка видна целиком
                            Box(Modifier.weight(1f).then(if (Tv.on) Modifier.padding(bottom = if (hasTrack) 88.dp else 0.dp).focusRequester(Tv.area).focusGroup() else Modifier)) { ScreenHost() }
                            if (!wide) BottomNav()
                        }
                        val fresh = SystemClock.uptimeMillis() - Ui.collapsedAt < 700
                        androidx.compose.animation.AnimatedVisibility(
                            hasTrack && !Ui.watchOpen,
                            enter = if (fresh) EnterTransition.None else fadeIn(tween(220)),
                            exit = if (Ui.watchOpen) fadeOut(tween(140)) else slideOutVertically(tween(220)) { it } + fadeOut(tween(180)),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = MiniGeom.bottom(wide) + navBottom).padding(horizontal = MiniGeom.side(wide)),
                        ) { MiniPlayer(fresh) }
                        if (!Ui.watchOpen || !hasTrack) NoteView(sel { it.note }, Modifier.align(Alignment.BottomCenter).padding(bottom = navBottom + if (hasTrack) 140.dp else 76.dp), sel { it.noteAct })
                    }
                }
            }
            // экран ролика есть, пока есть ролик: свёрнутый — это видео в окошке мини-плеера (одно и то же, без переездов)
            if (hasTrack) WatchScreen(player)
        }
    }
}

/**
 * Палец тянет мини-плеер вверх — ролик открывается из его окошка и идёт за пальцем; отпустили — доезжает или прячется.
 * Касание по видео в мини-плеере — открыть ролик (по названию — открывает сам мини-плеер).
 */
// enabled читается в момент касания, а не ключом: иначе, как только ролик начал открываться, жест перезапускается и палец теряется
private fun Modifier.miniDrag(area: Rect, thumb: Rect, travel: Float, enabled: () -> Boolean) = pointerInput(area, thumb, travel) {
    if (travel <= 0f) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!enabled() || !area.contains(down.position) || Ui.watchOpen) return@awaitEachGesture
        val vt = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        var dy = 0f
        val slop = awaitVerticalTouchSlopOrCancellation(down.id) { ch, over -> if (over < 0f) { ch.consume(); dy = over } }
        if (slop == null) {
            // не тянули: отпустили на видео — открыть ролик
            val up = currentEvent.changes.firstOrNull { it.id == down.id }
            if (up != null && !up.pressed && !up.isConsumed && thumb.contains(down.position) && thumb.contains(up.position)) { up.consume(); Ui.openWatch() }
            return@awaitEachGesture
        }
        if (dy >= 0f) return@awaitEachGesture
        vt.addPosition(slop.uptimeMillis, slop.position)
        Ui.beginOpenDrag()
        Ui.dragTo(1f + dy / travel)
        var v = 0f
        try {
            verticalDrag(slop.id) { ch ->
                dy += ch.positionChange().y
                ch.consume()
                vt.addPosition(ch.uptimeMillis, ch.position)
                Ui.dragTo(1f + dy / travel)
            }
            v = vt.calculateVelocity().y / travel
        } finally {
            // и когда жест оборвался — ролик не остаётся на полпути
            Ui.release(v, opening = true)
        }
    }
}

/**
 * Экраны сменяются плавно: вглубь (канал, плейлист, поиск) — въезжает справа поверх, назад — уезжает вправо, открывая
 * прежний, вкладки — новая проявляется поверх старой. Старый экран не гаснет одновременно с новым: иначе посередине
 * провал яркости — «стробит».
 */
@Composable
private fun ScreenHost() {
    val ease = androidx.compose.animation.core.FastOutSlowInEasing
    AnimatedContent(
        targetState = Ui.top to Ui.stack.size,
        transitionSpec = {
            val deeper = targetState.second > initialState.second
            val back = targetState.second < initialState.second
            when {
                deeper -> (slideInHorizontally(tween(300, easing = ease)) { it / 5 } + fadeIn(tween(220, easing = ease))) togetherWith ExitTransition.KeepUntilTransitionsFinished
                back -> (EnterTransition.None togetherWith (slideOutHorizontally(tween(260, easing = ease)) { it / 5 } + fadeOut(tween(240, easing = ease)))).apply { targetContentZIndex = -1f }
                else -> fadeIn(tween(200, easing = ease)) togetherWith ExitTransition.KeepUntilTransitionsFinished
            }
        },
        label = "screen",
        modifier = Modifier.fillMaxSize(),
    ) { (s, _) ->
        Box(Modifier.fillMaxSize().background(hx.page)) {
            when (s) {
                Screen.Home -> FeedScreen(FeedKey.Rec)
                Screen.Subs -> FeedScreen(FeedKey.Subs)
                Screen.Queue -> QueueScreen()
                Screen.Library -> LibraryScreen()
                Screen.Air -> AirScreen()
                Screen.Search -> SearchScreen()
                is Screen.Channel -> ChannelScreen(s.id)
                is Screen.Playlist -> PlaylistScreen(s.id, s.title)
                Screen.Notifications -> NotificationsScreen()
                Screen.Settings -> SettingsScreen()
                Screen.Mixes -> MixesScreen()
                is Screen.Mix -> MixScreen(s.id)
            }
        }
    }
}

/** вкладки: «Главная», «Подписки», «Телевизор», «Библиотека»; очередь — в «Библиотеке» и под роликом */
private val TABS: List<Triple<Screen, String, ImageVector>> get() = listOf(
    Triple(Screen.Home, tr("Главная"), Lucide.House),
    Triple(Screen.Subs, tr("Подписки"), Lucide.Rss),
    Triple(Screen.Air, tr("Телевизор"), com.composables.icons.lucide.Lucide.Tv),
    Triple(Screen.Library, tr("Библиотека"), Lucide.Library),
)

/** на телевизоре до кнопок вверху справа пультом далеко — поиск и настройки в самом меню */
private val TV_TABS: List<Triple<Screen, String, ImageVector>> get() = listOf(Triple(Screen.Search, tr("Поиск"), Lucide.Search)) + TABS + Triple(Screen.Settings, tr("Настройки"), Lucide.Settings)

@Composable
private fun BottomNav() {
    val h = hx
    val root = Ui.stack.first()
    Column(Modifier.fillMaxWidth().background(h.surface2)) {
        Divider()
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
            TABS.forEach { (s, label, icon) ->
                val on = root == s && Ui.stack.size == 1
                val tint by animateColorAsState(if (on) h.link else h.ink2, label = "tab")
                val ink by animateColorAsState(if (on) h.ink else h.faint, label = "tabText")
                val sc by animateFloatAsState(if (on) 1.08f else 1f, spring(dampingRatio = .5f, stiffness = 600f), label = "tabScale")
                Column(Modifier.weight(1f).fillMaxHeight().semantics { selected = on }.clickable(role = Role.Tab) { Ui.go(s) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    Icon(icon, null, Modifier.size(21.dp).graphicsLayer { scaleX = sc; scaleY = sc }, tint = tint)
                    Text(label, style = T.small.copy(fontSize = 11.sp), color = ink, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

@Composable
private fun NavRail() {
    val h = hx
    val top = Ui.top
    val root = if (Tv.on && (top == Screen.Search || top == Screen.Settings)) top else Ui.stack.first()
    Column(Modifier.width(MiniGeom.rail).fillMaxHeight().background(h.surface2).statusBarsPadding().navigationBarsPadding().tvArea(Tv.rail).padding(start = if (Tv.on) 14.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Mark(Modifier.padding(top = 18.dp, bottom = if (Tv.on) 14.dp else 22.dp).size(28.dp))
        (if (Tv.on) TV_TABS else TABS).forEach { (s, label, icon) ->
            val on = root == s
            val bg by animateColorAsState(if (on) h.accent.copy(alpha = .12f) else h.accent.copy(alpha = 0f), label = "rail")
            val tint by animateColorAsState(if (on) h.link else h.ink2, label = "railIcon")
            val ink by animateColorAsState(if (on) h.ink else h.faint, label = "railText")
            Column(Modifier.padding(vertical = if (Tv.on) 2.dp else 4.dp).width(MiniGeom.rail - if (Tv.on) 26.dp else 12.dp).then(if (Tv.on && on) Modifier.focusRequester(Tv.rail) else Modifier).clip(RoundedCornerShape(14.dp)).background(bg).semantics { selected = on }
                .clickable(role = Role.Tab, interactionSource = null, indication = tvRing(14.dp)) {
                    if (s == Screen.Search && Ui.top != s) Graph.repo.clearSearch()
                    // пульту тянуть нечем: вкладка нажата ещё раз — лента обновляется
                    if (Tv.on && Ui.top == s && !Ui.watchOpen) when (s) { Screen.Home -> Graph.repo.loadFeed(com.hubme.player.data.FeedKey.Rec, force = true); Screen.Subs -> Graph.repo.loadFeed(com.hubme.player.data.FeedKey.Subs, force = true); else -> {} }
                    Ui.go(s)
                }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, Modifier.size(22.dp), tint = tint)
                // «Библиотека» в 72 dp: при крупном шрифте растёт не больше чем на 10 %, иначе обрезается. Через dp: sp на
                // Android 14+ растут неравномерно, и деление на fontScale давало больше задуманного
                Text(label, style = T.small.copy(fontSize = with(LocalDensity.current) { (11f * minOf(fontScale, 1.1f)).dp.toSp() }), color = ink, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
            }
        }
    }
}

/**
 * Мини-плеер над меню: видео, название, «Играть», «Следующий», «Закрыть»; касание — открыть ролик, свайп вверх —
 * ролик выезжает за пальцем. Сразу после сворачивания окошко с видео уже на месте, остальное проявляется.
 */
@Composable
private fun MiniPlayer(fresh: Boolean) {
    val h = hx
    val track = sel { it.track }
    val stream = sel { it.stream }
    val playing = sel { it.playing }
    val waiting = sel { (it.busy || it.buffering) && !it.hold }
    val hasNext = sel { it.hasNext }
    val air = sel { it.air }
    val failed = sel { it.err != null && !it.busy }
    // пока мини-плеер уезжает после «Закрыть», ролика уже нет — показываем последний
    val keep = remember { arrayOfNulls<com.hubme.player.data.Track>(1) }
    track?.let { keep[0] = it }
    val t = keep[0] ?: return
    val chrome = remember { Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(Unit) { chrome.animateTo(1f, tween(220)) }
    val narrow = !LocalWide.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .drawBehind {
                // рамка — чтобы мини-плеер не сливался с карточкой под ним (того же цвета)
                drawRect(h.surface.copy(alpha = h.surface.alpha * chrome.value))
                val s = 2.dp.toPx()
                drawRoundRect(h.line.copy(alpha = chrome.value), cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(s))
            }
            .clickable { Ui.openWatch() }
    ) {
        MiniProgress(Modifier.fillMaxWidth().height(2.dp).graphicsLayer { alpha = chrome.value }.background(h.hover), h.accent)
        Row(Modifier.fillMaxWidth().height(MiniGeom.rowH).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(MiniGeom.thumbW(!narrow)).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
                // само видео рисует экран ролика (свёрнутый) ровно поверх этого места; после «Закрыть» — обложка, пока мини-плеер уезжает
                if (track == null) AsyncImage(stream?.thumb ?: Links.thumb(t.id), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Row(Modifier.weight(1f).graphicsLayer { alpha = chrome.value }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(horizontal = if (narrow) 10.dp else 12.dp)) {
                    Text(t.title.ifBlank { null } ?: stream?.title ?: tr("Загружаю…"), style = T.row.copy(fontSize = 13.5.sp), color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (air != null) Text(com.hubme.player.data.AirList.nameOf(air.ch) + " · " + if (failed) tr("Сбой · повторить — ▶") else if (playing) tr("Канал {0}", air.n) else if (waiting) tr("Загружаю…") else tr("На паузе"), style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else Text(if (failed) tr("Сбой · повторить — ▶") else (if (playing) tr("Играет") else if (waiting) tr("Загружаю…") else tr("На паузе")) + ((stream?.channel ?: t.channel)?.let { " · $it" } ?: ""), style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PlayCircle(playing, waiting, { Graph.engine.toggle() }, size = 40.dp)
                IconBtn(Lucide.SkipForward, if (air != null) tr("Следующий канал") else tr("Следующий"), { Graph.engine.next() }, enabled = hasNext, size = 44.dp)
                // «Закрыть» — чуть в стороне: промах мимо «Следующий» не закрывает ролик
                Spacer(Modifier.width(6.dp))
                IconBtn(com.composables.icons.lucide.Lucide.X, tr("Закрыть"), { Graph.engine.close() }, size = 44.dp)
            }
        }
    }
}

/** полоска «сколько посмотрено» в мини-плеере: место в ролике читает только она (4 раза в секунду), а не весь мини-плеер */
@Composable
private fun MiniProgress(modifier: Modifier, color: Color) {
    val pos = rememberPos()
    Box(modifier.drawBehind {
        val (at, dur, _) = pos
        if (dur > 0) drawRect(color, size = androidx.compose.ui.geometry.Size(size.width * (at.toFloat() / dur).coerceIn(0f, 1f), size.height))
    })
}

/** ⋮ у ролика: играть, только звук, следующим, в очередь, «Смотреть позже», канал, поделиться, ссылка, убрать */
@Composable
private fun TrackMenu(r: MenuReq) {
    val p = LocalP.current
    val ctx = LocalContext.current
    val t = r.t
    val e = Graph.engine
    val logged = Graph.account.state.collectAsState().value.loggedIn
    val isCur = r.queueIndex != null && r.queueIndex == p.cur || (r.queueIndex == null && t.id == p.track?.id)
    val inQueue = p.queue.any { it.id == t.id }
    // место в очереди — на момент нажатия: пока меню открыто, ролик мог кончиться, и очередь сдвинулась
    fun at(): Int {
        val q = e.state.value.queue; val n = r.queueIndex ?: return -1
        return if (q.getOrNull(n)?.id == t.id) n else q.indices.filter { q[it].id == t.id }.minByOrNull { kotlin.math.abs(it - n) } ?: -1
    }
    val items = buildList {
        if (!isCur) add(MenuItem(tr("Играть"), Lucide.Play) { val i = at(); if (i > 0) e.playAt(i) else e.add(listOf(t)); Ui.openWatch() })
        add(MenuItem(tr("Только звук"), Lucide.Headphones) { e.setAudioOnly(true); if (!isCur) { val i = at(); if (i > 0) e.playAt(i) else e.add(listOf(t)) } })
        if (!isCur) add(MenuItem(tr("Играть следующим"), Lucide.ArrowUpToLine) { e.playNext(t) })
        if (!inQueue) add(MenuItem(tr("В очередь"), Lucide.ListPlus) { e.add(listOf(t), "queue") })
        if (logged) add(MenuItem(if (Graph.repo.vstate.value[t.id]?.later == true) tr("Убрать из «Смотреть позже»") else tr("Смотреть позже"), Lucide.Clock) { Graph.repo.watchLater(t.id) })
        if (logged) add(MenuItem(tr("Сохранить в плейлист"), com.composables.icons.lucide.Lucide.BookmarkPlus) { Ui.saveFor = t })
        if (t.channelId != null) add(MenuItem(t.channel?.let { tr("Канал «{0}»", it) } ?: tr("Канал"), Lucide.UserRound) { Ui.channel(t.channelId) })
        // подборки и «не то»: лента учится
        if (t.channelId != null) add(MenuItem(tr("В подборку…"), Lucide.Sparkles) { Ui.mixFor = t })
        // загрузки
        val dl = com.hubme.player.player.Downloads.list.value.firstOrNull { it.id == t.id }
        if (dl == null) add(MenuItem(tr("Скачать…"), com.composables.icons.lucide.Lucide.Download) { Ui.dlFor = t })
        else add(MenuItem(if (dl.done) tr("Удалить загрузку") else tr("Отменить загрузку"), Lucide.Trash2) { com.hubme.player.player.Downloads.remove(ctx, t.id) })
        if (r.fromHistory || t.unhist != null) add(MenuItem(tr("Удалить из истории"), Lucide.Trash2) { Graph.repo.removeFromHistory(t) })
        if (!isCur) add(MenuItem(tr("Не интересует"), Lucide.EyeOff) { Graph.repo.notInterested(t) })
        if (t.channelId != null && !isCur) add(MenuItem(tr("Не рекомендовать канал"), Lucide.UserX) { Graph.repo.blockChannel(t) })
        add(MenuItem(tr("Поделиться"), Lucide.Share2) { share(ctx, t) })
        add(MenuItem(tr("Скопировать ссылку"), Lucide.Copy) {
            ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("YouTube", Links.watch(t.id)))
            e.flash(tr("Ссылка скопирована"))
        })
        add(MenuItem(tr("Открыть в YouTube"), Lucide.ExternalLink) {
            if (p.track?.id == t.id && p.playing) e.pause()
            val uri = android.net.Uri.parse(Links.watch(t.id, if (p.track?.id == t.id) e.positionMs() / 1000.0 else 0.0))
            val app = android.content.Intent(android.content.Intent.ACTION_VIEW, uri).setPackage("com.google.android.youtube").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            try { ctx.startActivity(app) } catch (_: android.content.ActivityNotFoundException) {
                // нет приложения YouTube — выбрать, где открыть (браузер)
                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri).addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                    .let { android.content.Intent.createChooser(it, tr("Открыть на YouTube")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) })
            }
        })
        if (r.queueIndex != null && r.queueIndex > 0) add(MenuItem(tr("Убрать из очереди"), Lucide.Trash2, danger = true) { val i = at(); if (i > 0) e.removeAt(i) })
    }
    SheetMenu(t.title.ifBlank { null }, items, { Ui.menu = null }) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.height(0.dp))
        }
    }
}

/** «Сохранить в плейлист»: плейлисты аккаунта с галочкой, «Новый плейлист» */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SaveSheet(t: com.hubme.player.data.Track) {
    val h = hx
    var list by androidx.compose.runtime.remember(t.id) { androidx.compose.runtime.mutableStateOf<List<com.hubme.player.data.SaveTarget>?>(null) }
    var err by androidx.compose.runtime.remember(t.id) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var newName by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // доступ нового плейлиста: закрытый, по ссылке, открытый
    var privacy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("PRIVATE") }
    androidx.compose.runtime.LaunchedEffect(t.id) {
        try { list = Graph.repo.saveTargets(t.id) } catch (e: Exception) { err = e.message ?: tr("Плейлисты не загрузились") }
    }
    TapMenu({ Ui.saveFor = null }, width = 340.dp) {
        Column {
            Text(tr("Сохранить в…"), style = T.h2, color = h.ink, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            val l = list
            when {
                err != null -> Text(err!!, style = T.meta, color = h.dangerInk, modifier = Modifier.padding(20.dp))
                l == null -> Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { Spinner() }
                else -> l.forEach { target ->
                    var on by androidx.compose.runtime.remember(target.playlistId) { androidx.compose.runtime.mutableStateOf(target.contains) }
                    Row(Modifier.fillMaxWidth().clickable { on = !on; Graph.repo.toggleSave(t.id, target, on) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(checked = on, onCheckedChange = { on = it; Graph.repo.toggleSave(t.id, target, it) },
                            colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = h.accent, checkmarkColor = h.onAccent, uncheckedColor = h.faint))
                        Text(target.title, style = T.body.copy(fontSize = 15.sp), color = h.ink, modifier = Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(if (target.privacy == "PUBLIC") Lucide.Globe else Lucide.Lock, null, Modifier.size(16.dp), tint = h.faint)
                    }
                }
            }
            val nn = newName
            if (nn == null) Row(Modifier.fillMaxWidth().clickable { newName = "" }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Plus, null, Modifier.size(20.dp), tint = h.link)
                Text(tr("Новый плейлист"), style = T.body.copy(fontSize = 15.sp), color = h.link, modifier = Modifier.padding(start = 16.dp))
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val tv = rememberTvField()
                if (Tv.on) LaunchedEffect(Unit) { tv.open() }
                Box(Modifier.weight(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(h.field).then(tv.box()).padding(12.dp)) {
                    if (nn.isEmpty()) Text(tr("Название плейлиста"), style = T.body, color = h.placeholder)
                    androidx.compose.foundation.text.BasicTextField(nn, { newName = it }, singleLine = true, textStyle = T.body.copy(color = h.ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(h.accent), modifier = Modifier.fillMaxWidth().then(tv.text()))
                }
                Btn(tr("Создать"), { Graph.repo.createPlaylist(nn.trim(), t.id, privacy); Ui.saveFor = null }, Modifier.padding(start = 8.dp), kind = BtnKind.Primary, enabled = nn.isNotBlank(), small = true)
            }
            if (nn != null) Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                listOf("PRIVATE" to tr("Закрытый"), "UNLISTED" to tr("По ссылке"), "PUBLIC" to tr("Открытый")).forEach { (v, l) -> Chip(l, privacy == v) { privacy = v } }
            }
        }
    }
}

/** главы ролика: касание — с начала главы */
@Composable
private fun ChaptersSheet() {
    val p = LocalP.current
    val chapters = p.stream?.chapters.orEmpty()
    SheetMenu(tr("Главы"), chapters.map { c -> MenuItem("${com.hubme.player.data.Fmt.clock(c.start)}   ${c.title}") { Graph.engine.seekTo((c.start * 1000).toLong()) } }, { Ui.chapters = false })
}


/** «Скачать…»: качество — от него размер; видео и звук оригинала, без сети потом играет из памяти телефона */
@Composable
private fun DownloadPicker(t: com.hubme.player.data.Track) {
    val ctx = LocalContext.current
    val mins = (t.duration ?: 0.0) / 60.0
    fun size(mbPerMin: Int) = if (mins > 0) tr(" · ~{0} МБ", Math.round(mins * mbPerMin)) else ""
    SheetMenu(tr("Скачать «{0}»", t.title.ifBlank { tr("ролик") }), listOf(
        MenuItem("360p${size(4)}") { com.hubme.player.player.Downloads.start(ctx, t, 360) },
        MenuItem("480p${size(6)}") { com.hubme.player.player.Downloads.start(ctx, t, 480) },
        MenuItem("720p${size(11)}") { com.hubme.player.player.Downloads.start(ctx, t, 720) },
        MenuItem("1080p${size(20)}") { com.hubme.player.player.Downloads.start(ctx, t, 1080) },
    ), { Ui.dlFor = null })
}


/** «Транслировать на…»: устройства Google Cast в этой сети; идёт трансляция — «Отключиться» */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CastSheet() {
    val h = hx
    val p = LocalP.current
    val devs by com.hubme.player.player.Cast.devices.collectAsState()
    androidx.compose.runtime.DisposableEffect(Unit) { com.hubme.player.player.Cast.startScan(); onDispose { com.hubme.player.player.Cast.stopScan() } }
    TapMenu({ Ui.castSheet = false }, width = 340.dp) {
        Column {
            Text(if (p.castTo != null) tr("Трансляция на «{0}»", p.castTo) else tr("Транслировать на…"), style = T.h2, color = h.ink, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (p.castTo != null) Row(Modifier.fillMaxWidth().clickable { com.hubme.player.player.Cast.disconnect(); Ui.castSheet = false }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.X, null, Modifier.size(20.dp), tint = h.dangerInk)
                Text(tr("Отключиться — продолжить на телефоне"), style = T.body.copy(fontSize = 15.sp), color = h.dangerInk, modifier = Modifier.padding(start = 16.dp))
            }
            if (devs.isEmpty() && p.castTo == null) {
                // телевизоры отвечают за 1–3 с; дольше — подсказываем, что проверить, а искать не перестаём
                var long by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { kotlinx.coroutines.delay(9_000); long = true }
                Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spinner(size = 18.dp)
                    Text(tr("Ищу Chromecast и телевизоры в этой сети Wi-Fi…"), style = T.meta.copy(fontSize = 13.sp), color = h.ink2, modifier = Modifier.padding(start = 12.dp))
                }
                if (long) Text(if (com.hubme.player.player.Cast.vpn) tr("Пока не нашёл. Включён VPN — он может закрывать телевизор: выключите его на время.") else tr("Пока не нашёл. Включите телевизор и проверьте, что он в этой же сети Wi‑Fi, а не в гостевой."),
                    style = T.meta.copy(fontSize = 13.sp), color = h.ink, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
            }
            devs.forEach { r ->
                Row(Modifier.fillMaxWidth().clickable { if (!r.on) { r.go(); Graph.engine.flash(tr("Подключаюсь к «{0}»…", r.name)) }; Ui.castSheet = false }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(com.composables.icons.lucide.Lucide.Tv, null, Modifier.size(20.dp), tint = if (r.on) h.link else h.ink2)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(r.name, style = T.body.copy(fontSize = 15.sp), color = if (r.on) h.link else h.ink)
                        if (r.about.isNotBlank()) Text(r.about, style = T.meta, color = h.faint)
                    }
                }
            }
            Text(tr("Телефон и телевизор — в одной сети Wi‑Fi. Ролик идёт через телефон: экран можно выключить, из сети не выходить. Качество — до 4K, на Chromecast — до 1080p. Телевизор может спросить разрешение — согласитесь."), style = T.meta, color = h.faint, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
    }
}
