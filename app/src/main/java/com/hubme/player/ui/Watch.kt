package com.hubme.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.zIndex
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.BookmarkPlus
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Headphones
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.ThumbsDown
import com.composables.icons.lucide.ThumbsUp
import com.hubme.player.Graph
import com.hubme.player.data.Track
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.hubme.player.player.AutoSource
import com.hubme.player.data.tr

typealias PlayerSlot = @Composable (Modifier, PMode) -> Unit

/**
 * Экран ролика. Вид зависит от того, как держат Galaxy Z Fold:
 * - сложен (внешний узкий экран) и развёрнут вертикально — видео сверху, под ним описание, «Дальше», комментарии;
 * - развёрнут горизонтально или раскрыт «книжкой» — слева видео, под ним описание и комментарии, справа «Дальше»;
 * - режим Flex («столиком»): видео на верхней половине, управление и список — на нижней.
 * Видео — одно и то же (movableContentOf), при смене вида ролик не перезагружается.
 * Тянут видео вниз — оно идёт за пальцем и сжимается в окошко мини-плеера, остальное тает (Ui.shrink).
 */
@Composable
fun WatchScreen(player: PlayerSlot) {
    val posture = Ui.posture
    val d = LocalDensity.current
    val page = hx.page
    val wide = LocalWide.current
    // телевизор: вместо описания, комментариев и «Дальше» — каналы и программа
    val air = sel { it.air != null }
    val statusTop = WindowInsets.statusBars.getTop(d).toFloat()
    val navBottom = WindowInsets.navigationBars.getBottom(d).toFloat()
    // размеры окна, а не BoxWithConstraints: видео переезжает сюда из мини-плеера, и переезд в новую «подкомпозицию»
    // роняет Compose 1.9 (см. Main)
    val win = LocalWindowInfo.current.containerSize
    Box(Modifier.fillMaxSize().tvCover()) {
        val w = win.width.toFloat()
        val hh = win.height.toFloat()
        val maxWidth = with(d) { win.width.toDp() }
        val landscape = win.width > win.height
        val split = posture !is Posture.Table && (posture is Posture.Book || (landscape && maxWidth >= 600.dp))
        val splitPx = if (posture is Posture.Book) posture.hingeLeftPx.toFloat() else w * 0.62f
        // где видео, пока ролик открыт, и окошко мини-плеера, куда оно сжимается
        val from = when {
            posture is Posture.Table -> Rect(0f, 0f, w, posture.hingeTopPx.toFloat())
            split -> Rect(0f, statusTop, splitPx, statusTop + splitPx * 9f / 16f)
            else -> Rect(0f, statusTop, w, statusTop + w * 9f / 16f)
        }
        val to = MiniGeom.thumb(d, wide, hh, navBottom)
        val travel = to.top - from.top
        val k = { Ui.shrink.value.coerceIn(0f, 1f) }
        // свёрнут — от экрана ролика остаётся только видео в окошке мини-плеера (мини-плеер рисует вокруг него рамку
        // с названием и кнопками); остальное не собирается, касания уходят мини-плееру
        val open = Ui.watchOpen
        val mode = if (!open) PMode.Mini else if (posture is Posture.Table) PMode.Flex else PMode.Full
        Box(
            Modifier.fillMaxSize()
                .drawBehind { drawRect(page.copy(alpha = page.alpha * (1f - k()))) }
                .then(if (open) Modifier.collapseGesture(from, travel, fullscreenOnUp = posture !is Posture.Table) else Modifier)
        ) {
            when {
                posture is Posture.Table -> {
                    val top = with(d) { posture.hingeTopPx.toDp() }
                    val gap = with(d) { (posture.hingeBottomPx - posture.hingeTopPx).toDp() }
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().height(top).zIndex(1f).morph(k, from, to).background(Color.Black).statusBarsPadding()) { player(Modifier.fillMaxSize(), mode) }
                        Spacer(Modifier.height(gap))
                        // широкая половина (Fold): слева управление, справа список — друг под другом списку оставалось
                        // меньше одной строки; узкая (раскладушка) — друг под другом
                        if (open && maxWidth >= 600.dp) Row(Modifier.weight(1f).away(k, travel).navigationBarsPadding()) {
                            Box(Modifier.weight(.56f).fillMaxHeight().background(hx.surface2), contentAlignment = Alignment.Center) { FlexControls(big = true) }
                            Box(Modifier.weight(.44f).fillMaxHeight()) { if (air) AirChannels() else SideTabs(narrow = true) }
                        } else if (open) Column(Modifier.weight(1f).away(k, travel)) {
                            FlexControls(big = false)
                            Box(Modifier.weight(1f).navigationBarsPadding()) { if (air) AirChannels() else SideTabs() }
                        }
                    }
                }
                split -> {
                    // справа только «Дальше»: комментарии — слева, под описанием
                    LaunchedEffect(open) { Ui.comments = false }
                    val splitDp = with(d) { splitPx.toDp() }
                    val gap = if (posture is Posture.Book) with(d) { (posture.hingeRightPx - posture.hingeLeftPx).toDp() } else 0.dp
                    Row(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                        Column(Modifier.width(splitDp).fillMaxHeight().zIndex(1f)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).zIndex(1f).morph(k, from, to).background(Color.Black)) { player(Modifier.fillMaxSize(), mode) }
                            if (open && air) AirSide(Modifier.weight(1f).fillMaxWidth().away(k, travel))
                            else if (open) {
                                val list = rememberLazyListState()
                                val cv = rememberComments(list)
                                // крутим, когда комментарии уже пришли: пока там заглушка, доехать до них нельзя
                                val ready = cv?.cs?.let { !it.loading } == true
                                LaunchedEffect(ready, Ui.toComments) {
                                    if (!ready || !Ui.toComments) return@LaunchedEffect
                                    val own = cv?.cs?.let { c -> c.items.any { it.linked } || c.replies.values.any { r -> r.items.any { it.linked } } } == true
                                    withFrameNanos { }
                                    // свой ответ — сразу под видео, иначе заголовок; признак снимаем в конце: он же ключ, и прокрутка отменила бы сама себя
                                    try { list.animateScrollToItem(if (own) (if (cv?.logged == true) 3 else 2) else 1) } finally { Ui.toComments = false }
                                }
                                LazyColumn(Modifier.weight(1f).fillMaxWidth().imePadding().away(k, travel), state = list) {
                                    item(key = "info") { VideoInfo() }
                                    if (cv != null) commentsInline(cv)
                                }
                            }
                        }
                        if (open) {
                            Spacer(Modifier.width(gap).fillMaxHeight().away(k, travel).background(hx.lineSoft))
                            Box(Modifier.weight(1f).fillMaxHeight().away(k, travel)) {
                                if (air) { AirChannels(); return@Box }
                                val nv = rememberNext()
                                LazyColumn(Modifier.fillMaxSize()) { item { Spacer(Modifier.height(4.dp)) }; nextItems(nv, narrow = true) }
                            }
                        }
                    }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).away(k, 0f).background(Color.Black))
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).zIndex(1f).morph(k, from, to).background(Color.Black)) { player(Modifier.fillMaxSize(), mode) }
                    if (open) Box(Modifier.weight(1f).navigationBarsPadding().away(k, travel)) {
                        if (air) { AirPanel(); return@Box }
                        // комментарии выезжают снизу на место списка и уезжают обратно
                        AnimatedContent(
                            Ui.comments,
                            transitionSpec = {
                                // панель — поверх списка (список под ней не гаснет): без провала яркости
                                if (targetState) (slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(220))) togetherWith ExitTransition.KeepUntilTransitionsFinished
                                else (EnterTransition.None togetherWith (slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it / 3 } + fadeOut(tween(220)))).apply { targetContentZIndex = -1f }
                            },
                            label = "comments",
                        ) { open ->
                            Box(Modifier.fillMaxSize().background(hx.page)) {
                                if (open) CommentsPanel(onClose = { Ui.comments = false })
                                else {
                                    val nv = rememberNext()
                                    LazyColumn(Modifier.fillMaxSize()) {
                                        item(key = "info", contentType = "info") { VideoInfo() }
                                        item(key = "teaser", contentType = "teaser") { CommentsTeaser() }
                                        nextItems(nv, narrow = !wide) // внешний экран: канал и «просмотры · дата» двумя строками
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** видео сжимается из своего места в окошко мини-плеера: k — доля пути (0 — на месте, 1 — в мини-плеере) */
private fun Modifier.morph(k: () -> Float, from: Rect, to: Rect) = graphicsLayer {
    val f = k()
    if (f <= 0f || from.width <= 0f) return@graphicsLayer
    val s = 1f + (to.width / from.width - 1f) * f
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = s; scaleY = s
    translationX = (to.left - from.left) * f
    translationY = (to.top - from.top) * f
    shape = RoundedCornerShape(CornerSize(8.dp.toPx() * f / s))
    clip = true
}

/** всё, кроме видео, уходит вниз вместе с ним и тает */
private fun Modifier.away(k: () -> Float, travel: Float) = graphicsLayer {
    val f = k()
    if (f <= 0f) return@graphicsLayer
    alpha = (1f - f * 1.6f).coerceIn(0f, 1f)
    translationY = travel * f
}

/**
 * Палец на видео: вниз — ролик идёт за пальцем к мини-плееру, отпустили — доезжает или возвращается (по месту и
 * скорости); вверх — во весь экран. Ловится на всём экране ролика, поэтому палец не «теряется», когда видео уезжает.
 */
private fun Modifier.collapseGesture(video: Rect, travel: Float, fullscreenOnUp: Boolean) = pointerInput(video, travel, fullscreenOnUp) {
    if (travel <= 0f) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!video.contains(down.position) || Ui.fullscreen) return@awaitEachGesture
        val start = Ui.shrink.value
        val vt = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        var dy = 0f
        val slop = awaitVerticalTouchSlopOrCancellation(down.id) { ch, over -> ch.consume(); dy = over } ?: return@awaitEachGesture
        vt.addPosition(slop.uptimeMillis, slop.position)
        if (dy > 0f || start > 0f) Ui.dragTo(start + dy / travel)
        var v = 0f
        var fs = false
        try {
            verticalDrag(slop.id) { ch ->
                dy += ch.positionChange().y
                ch.consume()
                vt.addPosition(ch.uptimeMillis, ch.position)
                if (dy > 0f || start > 0f) Ui.dragTo(start + dy / travel)
            }
            v = vt.calculateVelocity().y / travel
            fs = fullscreenOnUp && start == 0f && dy < -120f && Ui.shrink.value == 0f
        } finally {
            // жест оборвался (сложили телефон, повернули) — ролик не остаётся на полпути
            if (fs) Ui.fullscreen = true else Ui.release(v, opening = false)
        }
    }
}

/** правая колонка (или нижняя половина в Flex): «Дальше» | «Комментарии» */
@Composable
private fun SideTabs(narrow: Boolean = false) {
    Column(Modifier.fillMaxSize()) {
        Segmented(listOf(false to tr("Дальше"), true to tr("Комментарии")), Ui.comments, { Ui.comments = it }, Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(), fill = true)
        AnimatedContent(Ui.comments, transitionSpec = { fadeIn(tween(200)) togetherWith ExitTransition.KeepUntilTransitionsFinished }, label = "tabs") { open ->
            Box(Modifier.fillMaxSize().background(hx.page)) {
                if (open) CommentsPanel(onClose = null)
                else { val nv = rememberNext(); LazyColumn(Modifier.fillMaxSize()) { nextItems(nv, narrow) } }
            }
        }
    }
}

/** управление на нижней половине в режиме Flex — места кнопок не меняются */
@Composable
private fun FlexControls(big: Boolean) {
    val p = LocalP.current
    val e = Graph.engine
    val h = hx
    val live = p.stream?.live == true
    Column(Modifier.fillMaxWidth().background(h.surface2).padding(horizontal = if (big) 20.dp else 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.air?.let { a -> listOf(com.hubme.player.data.AirList.nameOf(a.ch), a.p.title).filter { it.isNotEmpty() }.joinToString(" · ") } ?: p.track?.title?.ifBlank { null } ?: p.stream?.title ?: "", style = if (big) T.title else T.row, color = h.ink, maxLines = if (big) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconBtn(Lucide.ChevronDown, tr("Свернуть"), { Ui.collapseWatch() })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Times(color = h.ink2, scrub = Ui.flexScrub)
            SleepLeft(h.ink2)
            if (p.rateBack != null) KeptRate(Modifier.padding(start = 8.dp), h.ink, h.seg)
            // глава или имя телевизора — рядом со временем
            if (p.castTo != null) CastName(p.castTo, Modifier.weight(1f).padding(horizontal = 10.dp), h.ink2)
            else if (p.air != null) ToAir(p.air, Modifier.weight(1f).padding(start = 8.dp), h.ink, h.seg)
            else ChapterLabel(Modifier.weight(1f).padding(start = 6.dp), Ui.flexScrub, h.ink2)
            LikePill(light = false)
            IconBtn(Lucide.Headphones, tr("Только звук"), { e.setAudioOnly(!p.audioOnly) }, active = p.audioOnly)
            QualityIcon(tint = h.ink2) { Ui.settings = true }
        }
        SeekBar(flex = true, onScrub = { Ui.flexScrub = it })
        // шкала ушла с экрана, пока её тянули (раскрыли телефон) — кадр на видео не остаётся
        DisposableEffect(Unit) { onDispose { Ui.flexScrub = null; Ui.flexFine = false } }
        Row(Modifier.fillMaxWidth().padding(vertical = if (big) 4.dp else 0.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            val sz = if (big) 56 else 44
            IconBtn(Lucide.SkipBack, if (p.air != null) tr("Предыдущий канал") else tr("Предыдущий"), { e.prev() }, size = sz.dp, iconSize = (sz / 2).dp)
            SkipIcon(-p.step, enabled = !live, size = sz) { e.stepSkip(-1) }
            PlayCircle(p.playing, (p.busy || p.buffering) && !p.hold, { e.toggle() }, size = if (big) 68.dp else 56.dp)
            SkipIcon(p.step, enabled = !live, size = sz) { e.stepSkip(1) }
            IconBtn(Lucide.SkipForward, if (p.air != null) tr("Следующий канал") else tr("Следующий"), { e.next() }, enabled = p.hasNext, size = sz.dp, iconSize = (sz / 2).dp)
        }
    }
}

/** название, просмотры, канал с подпиской, «Нравится», «Смотреть позже», «только звук», «Поделиться», описание */
@Composable
fun VideoInfo() {
    val h = hx
    val p = LocalP.current
    val repo = Graph.repo
    val page by repo.page.collectAsState()
    val vstate by repo.vstate.collectAsState()
    val acting by repo.acting.collectAsState()
    val ctx = LocalContext.current
    val t = p.track ?: return
    val pg = page?.takeIf { it.id == t.id }
    val st = vstate[t.id]
    var open by remember(t.id) { mutableStateOf(false) }
    val title = pg?.title?.ifBlank { null } ?: p.stream?.title ?: t.title
    Column(Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)).padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 6.dp)) {
        // название сразу под видео; под название и просмотры всегда место на две строки + строку — ряд ниже не прыгает
        Column(Modifier.fillMaxWidth().heightIn(min = if (LocalWide.current) 0.dp else 68.dp).clickable { open = !open }.then(if (Tv.on) Modifier.padding(horizontal = 8.dp, vertical = 6.dp) else Modifier)) {
            Text(title.ifBlank { if (p.err != null && !p.busy) tr("Ролик не открылся") else tr("Загружаю…") }, style = T.title, color = h.ink, maxLines = if (open) 8 else 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(pg?.views ?: t.views, pg?.date ?: t.published).joinToString(" · ")
            Row(Modifier.padding(top = 4.dp)) {
                Text(meta, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(if (open) tr("  свернуть") else tr("  ещё"), style = T.meta, color = h.link)
            }
        }
        // канал: аватар, название и подписчики слева; «Подписаться» справа, ширина постоянная
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            val chId = pg?.channelId ?: p.stream?.channelId ?: t.channelId
            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(enabled = chId != null) { Ui.channel(chId) }.then(if (Tv.on) Modifier.padding(horizontal = 8.dp, vertical = 4.dp) else Modifier), verticalAlignment = Alignment.CenterVertically) {
                Avatar(pg?.channelAvatar ?: t.avatar, pg?.channel ?: t.channel, 38.dp)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(pg?.channel ?: p.stream?.channel ?: t.channel ?: "", style = T.row, color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    pg?.subscribers?.let { Text(it, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            val sub = st?.subscribed == true
            Btn(
                if (sub) tr("Вы подписаны") else tr("Подписаться"),
                { repo.subscribe(t.id, chId, pg?.channel ?: t.channel) },
                Modifier.padding(start = 8.dp).widthIn(min = 120.dp),
                kind = if (sub) BtnKind.Secondary else BtnKind.Primary, icon = if (sub) Lucide.Check else null, busy = acting == "sub", small = true,
            )
        }
        // действия — ряд «таблеток», как в YouTube
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.clip(CircleShape).background(h.seg), verticalAlignment = Alignment.CenterVertically) {
                Pill(Lucide.ThumbsUp, pg?.likes ?: tr("Нравится"), st?.like == "LIKE", minW = 96.dp, label = tr("Нравится")) { repo.rate(t.id, "like") }
                Box(Modifier.width(1.dp).height(22.dp).background(h.line))
                Pill(Lucide.ThumbsDown, null, st?.like == "DISLIKE", label = tr("Не нравится")) { repo.rate(t.id, "dislike") }
            }
            Pill(Lucide.Clock, tr("Смотреть позже"), st?.later == true, bg = true) { repo.watchLater(t.id) }
            Pill(com.composables.icons.lucide.Lucide.BookmarkPlus, tr("Сохранить"), false, bg = true) { if (Graph.account.loggedIn) Ui.saveFor = t else Graph.engine.flash(tr("Войдите в аккаунт YouTube — в «Библиотеке»")) }
            // загрузка: «Скачать» → качество; качается — проценты; скачан — «Скачано»
            val dls by com.hubme.player.player.Downloads.list.collectAsState()
            val dl = dls.firstOrNull { it.id == t.id }
            Pill(com.composables.icons.lucide.Lucide.Download, when { dl == null -> tr("Скачать"); dl.done -> tr("Скачано"); dl.failed -> tr("Не скачалось"); else -> "${dl.pct.toInt().coerceAtLeast(0)} %" }, dl?.done == true, bg = true) {
                if (dl == null || dl.failed) Ui.dlFor = t else Graph.engine.flash(if (dl.done) tr("Скачано — играет и без сети") else tr("Качается…"))
            }
            Pill(Lucide.Headphones, tr("Только звук"), p.audioOnly, bg = true) { Graph.engine.setAudioOnly(!p.audioOnly) }
            Pill(Lucide.Share2, tr("Поделиться"), false, bg = true) { share(ctx, t, Graph.engine.positionMs() / 1000.0) }
        }
        if (open && pg?.description != null) {
            Text(
                linkify(pg.description, h.link, { sec -> Graph.engine.seekTo((sec * 1000).toLong()) }, ctx), style = T.body.copy(fontSize = 13.5.sp), color = h.ink2,
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(h.surface).padding(12.dp),
            )
        }
    }
}

@Composable
internal fun Pill(icon: ImageVector, text: String?, on: Boolean, bg: Boolean = false, minW: Dp = 0.dp, label: String? = null, onClick: () -> Unit) {
    val h = hx
    val pop = rememberBounce()
    val fg by animateColorAsState(if (on) h.link else h.ink, label = "pill")
    Row(
        Modifier.height(38.dp).widthIn(min = minW).clip(CircleShape).background(if (bg) h.seg else Color.Transparent)
            .then(if (label != null) Modifier.semantics { contentDescription = label; selected = on } else Modifier).clickable { pop.fire(); onClick() }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(17.dp).bounce(pop), tint = fg)
        if (text != null) { Spacer(Modifier.width(7.dp)); Text(text, style = T.label, color = fg, maxLines = 1) }
    }
}

/** «Комментарии · 5,2 тыс.» — касание открывает их под видео */
@Composable
private fun CommentsTeaser() {
    val h = hx
    val page by Graph.repo.page.collectAsState()
    val c by Graph.repo.comments.collectAsState()
    val t = sel { it.track } ?: return
    val pg = page?.takeIf { it.id == t.id }
    androidx.compose.runtime.LaunchedEffect(pg?.id) { if (pg != null) Graph.repo.loadComments() }
    val first = c?.takeIf { it.videoId == t.id }?.items?.firstOrNull()
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().card(h, 12.dp)
            .clickable { Ui.comments = true }.padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.MessageSquare, null, Modifier.size(16.dp), tint = h.ink2)
            Text(tr("Комментарии"), style = T.label, color = h.ink, modifier = Modifier.padding(start = 8.dp))
            pg?.commentsCount?.let { Text("  $it", style = T.meta, color = h.faint) }
        }
        if (first != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(first.avatar, first.author, 24.dp)
            Text(first.text, style = T.meta.copy(fontSize = 13.sp), color = h.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** что показать в «Дальше само»: выключено, подбирается или готовый список */
data class NextView(val off: Boolean, val loading: Boolean, val list: List<com.hubme.player.data.Track>)

@Composable
fun rememberNext(): NextView {
    val hist by Graph.repo.histIds.collectAsState()
    return sel(hist) { p -> NextView(p.auto == AutoSource.Off, p.upnext?.loading == true, p.upnextList().distinctBy { it.id }.take(20)) }
}

/**
 * Очередь, «Дальше само» и похожие — под видео или в правой колонке. Строки «Дальше» — отдельные элементы списка
 * (собираются по мере прокрутки): до 1.14 все 20 строк с обложками собирались одним куском в тот же кадр, когда
 * ролик открывается, — открытие дёргалось.
 */
fun LazyListScope.nextItems(v: NextView, narrow: Boolean = false) {
    item(key = "next-q-h", contentType = "head") { QueueHeader() }
    item(key = "next-q", contentType = "queue") { QueueList() }
    item(key = "next-h", contentType = "head") { UpnextHeader() }
    when {
        v.off -> {}
        v.loading && v.list.isEmpty() -> item(key = "next-wait", contentType = "wait") { Box(Modifier.padding(horizontal = 8.dp)) { CardSkeleton(3, compact = true) } }
        v.list.isEmpty() -> item(key = "next-none", contentType = "none") { UpnextEmpty() }
        else -> items(v.list, key = { "next-" + it.id }, contentType = { "row" }) { t -> TrackRow(t, { Ui.play(t) }, { Ui.menu = MenuReq(t) }, Modifier.padding(horizontal = 8.dp), narrow = narrow) }
    }
    item(key = "next-end", contentType = "end") { Spacer(Modifier.height(24.dp)) }
}

@Composable
private fun UpnextEmpty() {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (LocalP.current.upnext?.err == true) tr("Не загрузилось — проверьте связь.") else if (LocalP.current.upnext?.items.isNullOrEmpty()) tr("Пока ничего не подобралось.") else tr("Здесь всё уже посмотрено."), style = T.meta.copy(fontSize = 13.sp), color = hx.ink2, modifier = Modifier.weight(1f))
        Btn(tr("Подобрать ещё"), { Graph.engine.refreshUpnext() }, small = true)
    }
}

@Composable
private fun QueueHeader() {
    val p = LocalP.current
    if (p.upcoming.isEmpty()) return
    SectionTitle(tr("Очередь · {0}", p.upcoming.size), Modifier.padding(top = 8.dp)) {
        Text(tr("Вся очередь"), style = T.label, color = hx.link, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Ui.go(Screen.Queue) }.padding(8.dp))
    }
}

/** очередь — только то, что вы поставили сами, и только впереди */
@Composable
private fun QueueList() {
    val p = LocalP.current
    if (p.upcoming.isEmpty()) return
    Column(Modifier.padding(horizontal = 8.dp)) {
        p.upcoming.take(6).forEachIndexed { j, t ->
            TrackRow(t, { Graph.engine.playAt(j + 1) }, { Ui.menu = MenuReq(t, j + 1) })
        }
    }
}

@Composable
fun UpnextHeader() {
    val h = hx
    val p = LocalP.current
    var menu by remember { mutableStateOf(false) }
    val logged = Graph.account.state.collectAsState().value.loggedIn
    val last = p.queue.lastOrNull()
    val hint = when {
        p.auto == AutoSource.Off -> tr("Очередь кончится — плеер остановится")
        (p.auto == AutoSource.Rec || p.auto == AutoSource.Subs) && !logged -> tr("Нужен вход в аккаунт YouTube")
        p.auto == AutoSource.Similar -> last?.title?.trim()?.removePrefix("«")?.ifBlank { null }?.let { tr("Похожие на «{0}»", it) } ?: tr("Похожие на этот ролик")
        p.auto == AutoSource.Rec -> tr("Из ваших рекомендаций, без просмотренного")
        else -> tr("Новое на ваших каналах, без просмотренного")
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Дальше само"), style = T.h2, color = h.ink)
            Text(hint, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { menu = true }.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(p.auto.label, style = T.label, color = h.ink2)
            Icon(Lucide.ChevronDown, null, Modifier.padding(start = 4.dp).size(15.dp), tint = h.ink2)
        }
    }
    if (menu) SheetMenu(tr("Дальше само"), AutoSource.entries.map { a -> MenuItem(a.label, checked = p.auto == a, hint = a.hint.takeIf { it.isNotEmpty() && !logged }) { Graph.engine.setAuto(a) } }, { menu = false })
}

@Composable
fun UpnextList() {
    val v = rememberNext()
    Column(Modifier.padding(horizontal = 8.dp)) {
        when {
            v.off -> {}
            v.loading && v.list.isEmpty() -> CardSkeleton(3, compact = true)
            v.list.isEmpty() -> UpnextEmpty()
            else -> v.list.forEach { t -> TrackRow(t, { Ui.play(t) }, { Ui.menu = MenuReq(t) }) }
        }
    }
}

@Suppress("unused")
private fun Track.short() = title.take(40)
