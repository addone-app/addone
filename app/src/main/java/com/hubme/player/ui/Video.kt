package com.hubme.player.ui

import com.composables.icons.lucide.Moon
import android.graphics.Rect
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.composables.icons.lucide.ArrowDown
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import coil3.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.input.key.nativeKeyCode
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ThumbsUp
import com.composables.icons.lucide.ThumbsDown
import com.composables.icons.lucide.Captions
import com.composables.icons.lucide.CaptionsOff
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.Repeat1
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronsLeft
import com.composables.icons.lucide.ChevronsRight
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Headphones
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MegaphoneOff
import com.composables.icons.lucide.WifiOff
import com.composables.icons.lucide.FastForward
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Signal
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Cast
import com.composables.icons.lucide.X
import com.composables.icons.lucide.LockOpen
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.VolumeX
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Minimize2
import com.composables.icons.lucide.PictureInPicture2
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.Settings2
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.Tv
import com.hubme.player.Graph
import com.hubme.player.data.Fmt
import com.hubme.player.data.Links
import com.hubme.player.player.AutoSource
import com.hubme.player.player.qualityBadge
import com.hubme.player.player.qualityLabel
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import com.hubme.player.data.tr

/**
 * Поверхность видео. Плеер один на всё приложение — при смене места ролик не перезагружается.
 * TextureView, а не SurfaceView: рисуется вместе с остальным экраном, поэтому при складывании, Flex и смене вида видео
 * всегда там, где его место (SurfaceView — отдельный слой поверх окна, на Fold он отставал от раскладки).
 */
@Composable
fun VideoSurface(modifier: Modifier = Modifier, texture: Boolean = true) {
    val player = Graph.engine.player
    var tv by remember { mutableStateOf<TextureView?>(null) }
    AndroidView(
        factory = { ctx ->
            if (texture) TextureView(ctx).also { player.setVideoTextureView(it); tv = it }
            else SurfaceView(ctx).also { player.setVideoSurfaceView(it) }
        },
        modifier = modifier,
        onRelease = { v -> if (v is SurfaceView) player.clearVideoSurfaceView(v) else player.clearVideoTextureView(v as TextureView) },
    )
    // Сторож: звук идёт, а кадры на экран не приходят (аудит 1.18: один раз после сгиба картинка осталась чёрной до
    // следующего куска). 2 с без нового кадра — подключаем экран заново, не помогло — ещё и сбрасываем декодер.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(tv) {
        val v = tv ?: return@LaunchedEffect
        life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            var frame = -1L; var pos = -1L; var still = 0; var tries = 0
            while (true) {
                delay(700)
                val f = v.surfaceTexture?.timestamp ?: 0L
                val p = player.currentPosition
                if (!player.isPlaying || p <= pos || player.videoFormat == null) still = 0
                else if (f != frame) { still = 0; tries = 0 }
                else if (++still >= 3 && tries < 3) {
                    still = 0; tries++
                    Graph.engine.pictureLost(v, tries)
                }
                frame = f; pos = p
            }
        }
    }
}

/** время ролика для экрана — опрос плеера 4 раза в секунду (в общее состояние не пишется); экран не виден — молчит */
@Composable
fun rememberPos(): Triple<Long, Long, Long> {
    val e = Graph.engine
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val v by produceState(Triple(0L, 0L, 0L), life) {
        life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) { value = Triple(e.shownPosMs(), e.durationMs(), e.bufferedMs()); delay(250) }
        }
    }
    return v
}

/**
 * Шкала ролика: касание и перетаскивание — перемотка. Пока тянут — кадр из раскадровки и время над пальцем, над шкалой —
 * «самые пересматриваемые моменты»; увели палец вверх от шкалы — точная перемотка: в 6 раз медленнее, лента соседних
 * кадров.
 */
@Composable
fun SeekBar(modifier: Modifier = Modifier, thumb: Boolean = true, flex: Boolean = false, onScrub: ((Long?) -> Unit)? = null) {
    val h = hx
    // flex — под сгибом, на фоне страницы: зона касания выше, дорожка видна и в светлой теме, кадр — на самом видео (FlexScrub)
    val track = if (flex) h.ink.copy(alpha = .18f) else Color.White.copy(alpha = .22f)
    val loaded = if (flex) h.ink.copy(alpha = .28f) else Color.White.copy(alpha = .30f)
    val (pos, dur, buf) = rememberPos()
    var drag by remember { mutableStateOf<Float?>(null) }
    var fine by remember { mutableStateOf(false) }
    var w by remember { mutableFloatStateOf(1f) }
    val frac = drag ?: if (dur > 0) pos.toFloat() / dur else 0f
    val st = sel { it.stream }
    val live = st?.live == true
    val d = LocalDensity.current
    val lift = with(d) { 36.dp.toPx() }
    Box(
        modifier.fillMaxWidth().height(if (flex) 48.dp else 28.dp)
            .semantics {
                contentDescription = tr("Перемотка")
                if (!live && dur > 0) {
                    stateDescription = tr("{0} из {1}", Fmt.clockMs(pos), Fmt.clockMs(dur))
                    progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo((pos.toFloat() / dur).coerceIn(0f, 1f), 0f..1f)
                    setProgress { v -> Graph.engine.seekTo((v.coerceIn(0f, 1f) * dur).toLong()); true }
                }
            }
            .onGloballyPositioned { w = it.size.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(dur, live) {
                if (live || dur <= 0) return@pointerInput
                detectTapGestures { o -> Graph.engine.seekTo((o.x / w * dur).toLong()) }
            }
            .pointerInput(dur, live) {
                if (live || dur <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { ch, _ -> ch.consume() } ?: return@awaitEachGesture
                    var x = (slop.position.x / w).coerceIn(0f, 1f)
                    drag = x; fine = false; onScrub?.invoke((x * dur).toLong())
                    val ok = drag(slop.id) { ch ->
                        val dp = ch.positionChange()
                        ch.consume()
                        fine = ch.position.y < -lift
                        x = (x + dp.x / w * (if (fine) 1f / 6f else 1f)).coerceIn(0f, 1f)
                        drag = x; onScrub?.invoke((x * dur).toLong())
                    }
                    if (ok) Graph.engine.seekTo((x * dur).toLong())
                    drag = null; fine = false; onScrub?.invoke(null)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // «самые пересматриваемые моменты» — над шкалой, пока тянут
        val hm = st?.heatmap.orEmpty()
        if (drag != null && hm.size > 1 && !live && !flex) androidx.compose.foundation.Canvas(Modifier.align(Alignment.BottomStart).offset(y = (-12).dp).fillMaxWidth().height(24.dp)) {
            val path = androidx.compose.ui.graphics.Path()
            path.moveTo(0f, size.height)
            hm.forEachIndexed { i, v -> path.lineTo(i * size.width / (hm.size - 1), size.height * (1f - v.coerceIn(0f, 1f) * .95f)) }
            path.lineTo(size.width, size.height); path.close()
            drawPath(path, Color.White.copy(alpha = .26f))
        }
        Box(Modifier.fillMaxWidth().height(if (drag != null) 5.dp else 3.dp).clip(CircleShape).background(track)) {
            if (dur > 0) Box(Modifier.fillMaxHeight().fillMaxWidth((buf.toFloat() / dur).coerceIn(0f, 1f)).background(loaded))
            Box(Modifier.fillMaxHeight().fillMaxWidth(if (live) 1f else frac.coerceIn(0f, 1f)).background(if (live) h.dangerInk else h.accent))
        }
        // реклама внутри ролика — жёлтым, как у YouTube (только если пропуск включён)
        val ads = sel { it.ads }
        if (!live && dur > 0) ads.forEach { a ->
            val x0 = (a.from.toFloat() / dur).coerceIn(0f, 1f) * w; val x1 = (a.to.toFloat() / dur).coerceIn(0f, 1f) * w
            Box(Modifier.offset { IntOffset(x0.roundToInt(), 0) }.width(with(d) { (x1 - x0).toDp() }.coerceAtLeast(3.dp)).height(if (drag != null) 5.dp else 3.dp).background(Color(0xFFF5C451)))
        }
        val chapters = st?.chapters.orEmpty()
        if (!live && dur > 0 && chapters.size > 1) {
            chapters.drop(1).forEach { c ->
                val x = (c.start * 1000 / dur).toFloat().coerceIn(0f, 1f) * w
                Box(Modifier.offset { IntOffset((x - with(d) { 1.dp.toPx() }).roundToInt(), 0) }.width(2.dp).height(if (drag != null) 5.dp else 3.dp).background(if (flex) h.surface2 else Color.Black.copy(alpha = .7f)))
            }
        }
        if (thumb && !live && dur > 0) {
            val sz = if (drag != null) 16.dp else 12.dp
            Box(Modifier.offset { IntOffset((frac.coerceIn(0f, 1f) * w - with(d) { sz.toPx() } / 2).roundToInt(), 0) }.size(sz).clip(CircleShape).background(h.accent))
        }
        val sb = st?.storyboard
        val dg = drag
        if (flex) LaunchedEffect(fine) { Ui.flexFine = fine }
        else if (dg != null && !live && dur > 0) ScrubPreview(sb, dg * dur / 1000.0, fine, dg * w, w)
    }
}

/** кадр над пальцем (или лента из 5 соседних кадров в точной перемотке) и время */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ScrubPreview(sb: com.hubme.player.data.Storyboard?, t: Double, fine: Boolean, x: Float, barW: Float) {
    val d = LocalDensity.current
    val fw = if (fine) 92.dp else 152.dp
    val fh = if (sb != null) fw * sb.h / sb.w.coerceAtLeast(1) else 0.dp
    val per = sb?.let { it.sheets.firstOrNull()?.second?.div(it.rows * it.cols) } ?: 2.0
    // на узком экране — 3 кадра, на широком — 5
    val n = if (!fine || sb == null) 1 else if (with(d) { barW.toDp() } >= fw * 5 + 24.dp) 5 else 3
    val totalW = with(d) { (fw * n + 6.dp * (n - 1)).toPx() }
    val left = if (fine) (barW - totalW) / 2 else (x - totalW / 2).coerceIn(0f, (barW - totalW).coerceAtLeast(0f))
    val gap = with(d) { 10.dp.toPx() }
    // над шкалой, своего размера: шкала — 28 dp, её ограничения кадру не годятся
    Column(
        Modifier.align(Alignment.BottomStart).layout { m, _ ->
            val pl = m.measure(androidx.compose.ui.unit.Constraints())
            layout(0, 0) { pl.place(left.roundToInt(), -(pl.height + gap).roundToInt()) }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (sb != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in -(n / 2)..(n / 2)) {
                val tt = (t + i * per).coerceAtLeast(0.0)
                SbFrame(sb, tt, fw, fh, i == 0 && n > 1)
            }
        }
        Text(
            (if (fine) tr("Точная перемотка · ") else "") + Fmt.clock(t), style = T.data, color = Color.White,
            modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/** Flex: тянут шкалу внизу — кадр и время на самом видео, над сгибом: палец не закрывает (до 1.18 их срезало краем шкалы) */
@Composable
private fun FlexScrub(sb: com.hubme.player.data.Storyboard?, t: Double, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (sb != null) SbFrame(sb, t, 232.dp, 232.dp * sb.h / sb.w.coerceAtLeast(1), false)
        Text(
            (if (Ui.flexFine) tr("Точная перемотка · ") else "") + Fmt.clock(t), style = T.data.copy(fontSize = 15.sp, lineHeight = 20.sp), color = Color.White,
            modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** один кадр раскадровки: кусок листа rows×cols */
@Composable
private fun SbFrame(sb: com.hubme.player.data.Storyboard, t: Double, fw: androidx.compose.ui.unit.Dp, fh: androidx.compose.ui.unit.Dp, mark: Boolean) {
    val at = sb.at(t) ?: return
    val bmp = rememberSheet(at.first)
    androidx.compose.foundation.Canvas(
        Modifier.requiredSize(fw, fh).clip(RoundedCornerShape(6.dp)).background(Color.Black)
            .then(if (mark) Modifier.border(2.dp, hx.accent, RoundedCornerShape(6.dp)) else Modifier)
    ) {
        val b = bmp ?: return@Canvas
        val tw = b.width / sb.cols; val th = b.height / sb.rows
        drawImage(b, IntOffset(at.third * tw, at.second * th), androidx.compose.ui.unit.IntSize(tw, th), dstSize = androidx.compose.ui.unit.IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}

/** лист раскадровки (картинка с кадрами) — через Coil, листы кешируются в памяти */
private val sheets = HashMap<String, androidx.compose.ui.graphics.ImageBitmap>()
@Composable
private fun rememberSheet(url: String): androidx.compose.ui.graphics.ImageBitmap? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var bmp by remember(url) { mutableStateOf(sheets[url]) }
    LaunchedEffect(url) {
        if (bmp != null) return@LaunchedEffect
        val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val res = coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(url).build())
                (res as? coil3.request.SuccessResult)?.image?.toBitmap()?.let { if (it.config == android.graphics.Bitmap.Config.HARDWARE) it.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else it }?.asImageBitmap()
            } catch (_: Exception) { null }
        }
        if (r != null) { if (sheets.size > 40) sheets.clear(); sheets[url] = r; bmp = r }
    }
    return bmp
}

/** заведён таймер сна — луна и сколько осталось: раньше после всплывшей надписи его нигде не было видно */
@Composable
fun SleepLeft(color: Color = Color.White.copy(alpha = .85f)) {
    val at = sel { it.sleepAt }
    val end = sel { it.sleepEnd }
    if (at == null && !end) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(at) { while (at != null) { now = System.currentTimeMillis(); delay(10_000) } }
    Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lucide.Moon, tr("Таймер сна"), Modifier.size(13.dp), tint = color)
        Text(if (at != null) tr("{0} мин", ((at - now) / 60_000L).coerceAtLeast(0) + 1) else tr("до конца"), style = T.data, color = color, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
fun Times(color: Color = Color.White.copy(alpha = .85f), scrub: Long? = null) {
    val (pos, dur, _) = rememberPos()
    val live = sel { it.stream?.live == true }
    Text(if (live) tr("в эфире") else "${Fmt.clockMs(scrub ?: pos)} / ${Fmt.clockMs(dur)}", style = T.data, color = color)
}

/**
 * Видео с управлением, как в приложении YouTube: касание — показать/спрятать управление, двойное касание у левого
 * или правого края — на 10 с назад или вперёд (каждое следующее касание подряд — ещё 10 с), двойное по середине — во
 * весь экран. Свайп вниз во весь экран — выйти, в окне ролика — свернуть.
 */
/** где стоит видео: экран ролика (с управлением), Flex (верхняя половина: кнопки на видео, шкала и остальное — на нижней), «голое» («картинка в картинке»), окошко мини-плеера */
enum class PMode { Full, Flex, Bare, Mini }

/**
 * Видео одно на всё приложение и переезжает целиком (movableContentOf) — в том числе в окошко мини-плеера: одна и та же
 * поверхность, поэтому при сворачивании и разворачивании картинка не мигает.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlayerBox(modifier: Modifier = Modifier, mode: PMode = PMode.Full, onCollapse: (() -> Unit)? = null, onPip: (() -> Unit)? = null) {
    // во Flex касание по видео тоже показывает кнопки
    val flex = mode == PMode.Flex
    // телевизор: ролик не во весь экран — просто картинка, «ОК» разворачивает; кнопки — во весь экран
    val tvPage = Tv.on && mode == PMode.Full && !Ui.fullscreen
    val tvFull = Tv.on && Ui.fullscreen && !Ui.pip
    val controls = (mode == PMode.Full || flex) && !tvPage
    val pad = remember { FocusRequester() }
    val play = remember { FocusRequester() }
    var onPad by remember { mutableStateOf(false) }
    val mini = mode == PMode.Mini
    val p = LocalP.current
    val e = Graph.engine
    var shown by remember { mutableStateOf(true) }
    var poke by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Long?>(null) }
    var lastSkip by remember { mutableLongStateOf(0L) }
    var lastZone by remember { mutableStateOf(0) }
    // открыто меню (настройки, скорость, трансляция…) — кнопки остаются, отсчёт начнётся, когда его закроют
    val menu = Ui.menus > 0
    // Flex: на паузе кнопки тоже уходят — такие же есть внизу, а кадр должен быть чистым; разложили «столиком» — показать
    LaunchedEffect(shown, poke, p.playing, scrub, menu, flex) { if (shown && (p.playing || flex) && scrub == null && !menu) { delay(if (Tv.on) 5000 else 3200); shown = false } }
    // жесты не видны — о каждом говорим один раз: первый ролик и первый раз во весь экран
    LaunchedEffect(p.playing, Ui.fullscreen, mode) {
        if (mode != PMode.Full || !p.playing || p.castTo != null || p.audioOnly || Tv.on) return@LaunchedEffect
        delay(4000)
        if (p.air != null) hintOnce("hintAir", tr("Проведите по видео в сторону — следующий канал"))
        else if (Ui.fullscreen) hintOnce("hintFull", tr("Ведите пальцем вверх-вниз: слева яркость, справа громкость"))
        else hintOnce("hintKeep", tr("Держите палец на видео — скорость 2×, потяните вниз — останется"))
    }
    LaunchedEffect(flex) { if (flex) { shown = true; poke = System.currentTimeMillis() } }
    // телевизор: пока сменяется передача или канал, плеер на миг стоит — это не пауза, кнопкам всплывать незачем
    val still = !p.playing && !(p.air != null && (p.busy || p.buffering))
    val paused by produceState(!p.playing, still, p.air != null) { if (still && p.air != null) delay(700); value = still }
    val vis = shown || (!flex && ((if (p.air != null) paused && still else !p.playing) || scrub != null))
    // пульт: кнопки спрятаны — стрелки перематывают, «ОК» ставит на паузу; видны — стрелки ходят по ним
    LaunchedEffect(tvFull, tvPage, vis, menu) { if (tvPage || tvFull && !vis && !menu) try { pad.requestFocus() } catch (_: IllegalStateException) { } }
    // кнопки мигнули (подгрузка) — выбор остался на самом видео, и стрелки молчали: вернуть его на «Играть»
    if (tvFull) LaunchedEffect(vis, menu, onPad) { if (vis && !menu && onPad) repeat(10) { try { if (play.requestFocus()) return@LaunchedEffect } catch (_: IllegalStateException) { }; delay(60) } }
    androidx.activity.compose.BackHandler(tvFull && vis && p.playing && !menu) { shown = false }
    val stream = p.stream
    val track = p.track
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    // верхняя полоса, где система ловит шторку (полоса состояния, даже скрытая, и запас)
    val density = LocalDensity.current
    val topGuard = WindowInsets.statusBarsIgnoringVisibility.getTop(density) + with(density) { 28.dp.toPx() }
    // во весь экран: слева по вертикали — яркость, справа — громкость; что меняем сейчас — плашкой
    var level by remember { mutableStateOf<Pair<Int, Float>?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val act = remember(ctx) { ctx.findActivity() }
    val audio = remember(ctx) { ctx.getSystemService(android.media.AudioManager::class.java) }
    BoxWithConstraints(
        modifier.background(Color.Black)
            .then(if (tvFull) Modifier.onPreviewKeyEvent { ev ->
                poke = System.currentTimeMillis()
                val down = ev.type == KeyEventType.KeyDown
                if (p.air != null) {
                    // телевизор: кнопки каналов и цифры — в любой момент, вверх-вниз — пока кнопки плеера спрятаны
                    val n = ev.key.nativeKeyCode - android.view.KeyEvent.KEYCODE_0
                    val z = when (ev.key) { Key.ChannelUp -> 1; Key.ChannelDown -> -1; Key.DirectionUp -> if (vis) 0 else 1; Key.DirectionDown -> if (vis) 0 else -1; else -> 0 }
                    if (n in 0..9 || z != 0) { if (down && ev.nativeKeyEvent.repeatCount == 0) if (z != 0) Graph.air.zap(z) else Graph.air.digit('0' + n); return@onPreviewKeyEvent true }
                }
                if (vis) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionLeft, Key.DirectionRight -> { if (down && p.stream?.live != true) e.stepSkip(if (ev.key == Key.DirectionLeft) -1 else 1); true }
                    Key.DirectionUp, Key.DirectionDown -> { if (down) shown = true; true }
                    // по отпусканию: иначе то же нажатие досталось бы кнопке, которая сейчас появится
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> { if (!down) { e.toggle(); shown = true }; true }
                    else -> false
                }
            }.focusRequester(pad).onFocusChanged { onPad = it.isFocused }.focusable() else Modifier)
            .onGloballyPositioned { c -> val b = c.boundsInWindow(); Ui.videoRect = Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()) }
    ) {
        val boxW = constraints.maxWidth.toFloat()
        val ratio = if (maxHeight.value > 0) maxWidth.value / maxHeight.value else 16f / 9f
        val boxWdp = maxWidth
        val boxHdp = maxHeight
        // трансляция: картинка — на телевизоре, здесь — обложка и надпись
        // телевизор: экран остаётся на месте — на нём прежняя передача, пока не пошла новая
        val air = p.air
        val showVideo = !p.audioOnly && p.castTo == null && (air != null || stream != null && stream.id == track?.id)
        if (showVideo) {
            VideoSurface(Modifier.align(Alignment.Center).aspectRatio(p.aspect.coerceIn(0.3f, 4f), matchHeightConstraintsFirst = p.aspect < ratio))
        }
        if (!showVideo || p.busy && air == null) {
            val id = (stream?.id ?: track?.id)?.ifEmpty { null }
            if (id != null) AsyncImage(model = stream?.thumb ?: Links.thumb(id, true), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            // кнопки на экране — имя телевизора в строке времени (VideoControls), иначе надпись легла бы под «Паузу»
            if (p.castTo != null && !mini && !(controls && vis && !Ui.locked)) Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 16.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(com.composables.icons.lucide.Lucide.Cast, null, Modifier.size(26.dp), tint = Color.White)
                Text(tr("Транслируется на «{0}»", p.castTo), style = T.label, color = Color.White, modifier = Modifier.padding(top = 6.dp))
            }
            if (p.audioOnly && !p.busy && !mini) Row(
                Modifier.align(Alignment.BottomStart).padding(12.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Icon(Lucide.Headphones, null, Modifier.size(13.dp), tint = Color.White); Spacer(Modifier.width(5.dp)); Text(tr("только звук"), style = T.small, color = Color.White) }
        }
        if (air != null) AirCurtain(air, p.err != null && !p.busy, logo = !mini, big = Ui.fullscreen && !Ui.pip)
        // всё поверх картинки тает, пока ролик сворачивают пальцем; в мини-плеере — только картинка, касание — открыть ролик
        if (!mini) Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - (Ui.shrink.value * 4f).coerceIn(0f, 1f) }) {
        // касания
        if (tvPage) Box(Modifier.fillMaxSize().focusRequester(pad).clickable(onClickLabel = tr("Во весь экран")) { Ui.fullscreen = true })
        else Box(
            Modifier.fillMaxSize()
                .semantics { if (controls) onClick(tr("Показать или спрятать кнопки")) { shown = !shown; poke = System.currentTimeMillis(); true } }
                .pointerInput(Unit) {
                    // держат 2× и ведут палец вниз — 2× остаются без пальца. Пока 2× держат, палец больше ничего не двигает: ни яркость,
                    // ни громкость, ни ролик в мини-плеер, — поэтому движение забираем раньше остальных
                    val reach = 44.dp.toPx()
                    awaitEachGesture {
                        val id = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).id
                        var top = Float.NaN
                        while (true) {
                            val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == id } ?: break
                            if (!ch.pressed) break
                            if (!e.state.value.boost) continue
                            top = if (top.isNaN()) ch.previousPosition.y else minOf(top, ch.position.y)
                            ch.consume()
                            if (ch.position.y - top > reach && e.keepBoost()) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    }
                }
                .pointerInput(boxW, mode) {
                    detectTapGestures(
                        // держат палец — 2×, отпустили — как было
                        // finally: телефон сложили или повернули с пальцем на экране — касание обрывается, 2× не должно остаться
                        onPress = { try { tryAwaitRelease() } finally { e.boost(false) } },
                        onLongPress = { if (Graph.engine.state.value.stream?.live != true) { e.boost(true); if (!flex) shown = false } },
                        onTap = { o ->
                            val z = zone(o, boxW)
                            if (System.currentTimeMillis() - lastSkip < 900 && z != 0 && z == lastZone) { e.stepSkip(z); lastSkip = System.currentTimeMillis() }
                            else { shown = !shown; poke = System.currentTimeMillis() }
                        },
                        onDoubleTap = { o ->
                            val z = zone(o, boxW)
                            if (z != 0) { e.stepSkip(z); lastSkip = System.currentTimeMillis(); lastZone = z }
                            else if (mode == PMode.Full) Ui.fullscreen = !Ui.fullscreen
                        },
                    )
                }
                .pointerInput(air != null) {
                    // телевизор: провели в сторону — соседний канал
                    if (air == null) return@pointerInput
                    val far = 56.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var dx = 0f
                        val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { ch, over -> ch.consume(); dx = over } ?: return@awaitEachGesture
                        val ok = horizontalDrag(slop.id) { ch -> dx += ch.positionChange().x; ch.consume() }
                        if (ok && kotlin.math.abs(dx) > far) Graph.air.zap(if (dx < 0) 1 else -1)
                    }
                }
                .pointerInput(Ui.fullscreen, topGuard) {
                    // на экране ролика свайп ловит сам экран (видео идёт за пальцем в мини-плеер); здесь — только выход из полного экрана.
                    // Свайп от верхнего края — это системная шторка, не выход
                    if (!Ui.fullscreen) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.position.y < topGuard) return@awaitEachGesture
                        // слева — яркость, справа — громкость, посередине вниз — выйти из полного экрана
                        val fx = down.position.x / size.width
                        val kind = if (fx < 0.4f) 1 else if (fx > 0.6f) 2 else 0
                        var dy = 0f
                        val slop = awaitVerticalTouchSlopOrCancellation(down.id) { ch, over -> ch.consume(); dy = over } ?: return@awaitEachGesture
                        val from = if (kind == 1) Light.now(act) else if (kind == 2) volumeOf(audio) else 0f
                        val span = size.height * 0.75f
                        val ok = verticalDrag(slop.id) { ch ->
                            dy += ch.positionChange().y; ch.consume()
                            if (kind != 0) {
                                val v = (from - dy / span).coerceIn(0f, 1f)
                                if (kind == 1) Light.drag(act, v) else setVolume(audio, v)
                                level = kind to v
                            }
                        }
                        level?.let { (k, v) -> if (k == 1) Light.done(act, v) }
                        level = null
                        if (kind == 0 && ok && dy > 120) Ui.fullscreen = false
                    }
                }
        )
        SeekBumpView(p.bump?.d, p.bump?.at)
        val cue by e.cues.collectAsState()
        // субтитры: размер и фон — как выбрано в настройках
        val k = if (Ui.pip) 1f else p.subSize
        if (cue != null && !p.audioOnly && showVideo) Text(
            cue!!, style = T.body.copy(
                fontSize = when { Ui.pip -> 9.sp; Ui.fullscreen -> 19.sp; flex -> 17.sp; else -> 13.5.sp } * k, lineHeight = when { Ui.pip -> 12.sp; Ui.fullscreen -> 25.sp; flex -> 23.sp; else -> 18.sp } * k,
                shadow = if (p.subBg == 2) androidx.compose.ui.graphics.Shadow(Color.Black, Offset(0f, 2f), 6f) else null,
            ),
            color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = if (Ui.pip) 6.dp else 24.dp, end = if (Ui.pip) 6.dp else 24.dp, bottom = if (flex) 24.dp else if (controls && vis) 84.dp else if (Ui.pip) 4.dp else 14.dp)
                .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = when (p.subBg) { 1 -> .4f; 2 -> 0f; else -> .72f })).padding(horizontal = 8.dp, vertical = 3.dp),
        )
        // конечная заставка и подсказки — поверх видео, под управлением
        if (mode == PMode.Full && showVideo && !Ui.pip && track != null && air == null) ExtrasLayer(track.id, boxWdp, boxHdp, p.aspect.coerceIn(0.3f, 4f))
        // в окне ролика при кнопках на экране номера нет: он сразу под видео, а под кнопками стало бы тесно
        val keys = controls && vis && !Ui.locked
        if (air != null && !Ui.pip && (Ui.fullscreen || !keys)) AirBadge(air, p.err != null && !p.busy, big = Ui.fullscreen, low = if (Ui.fullscreen && keys) 92.dp else 14.dp)
        // телевизор: передачи сменяются без колёсика; оно — только если ждать приходится дольше обычного
        val waits = (p.buffering || p.busy) && showVideo && !(p.offline && !p.busy)
        val long by produceState(false, waits, air?.ch?.key) { value = false; if (waits && air != null) { delay(1500); value = true } }
        if (waits && (air == null || long)) CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = Color.White, strokeWidth = 3.dp)
        if (p.err != null && !p.busy) ErrorOverlay(p.err, air)
        else if (p.offline && !p.busy && !mini) OfflineOverlay()
        // пока ролик сворачивают пальцем, управление на видео тает — в мини-плеер уезжает чистая картинка
        if (controls) AnimatedVisibility(vis && !Ui.locked && Ui.flexScrub == null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Controls(play, flex = flex, big = flex && boxWdp >= 600.dp, onCollapse = onCollapse, onPip = onPip, scrub = scrub, onScrub = { scrub = it; poke = System.currentTimeMillis() }, poke = { poke = System.currentTimeMillis() })
        }
        if (flex) Ui.flexScrub?.let { FlexScrub(stream?.storyboard, it / 1000.0, Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)) }
        // 2×, пока держат палец, и как их оставить; закрепили — говорим об этом ещё полторы секунды после пальца
        var kept by remember { mutableStateOf(false) }
        var pill by remember { mutableStateOf(false) }
        LaunchedEffect(p.boost, p.keep) { if (p.boost) { kept = p.keep; pill = true } else { if (kept) delay(1500); pill = false } }
        AnimatedVisibility(pill, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp)) {
            Row(Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (kept) { Icon(Lucide.Check, null, Modifier.size(15.dp), tint = Color.White); Text(tr("2× до конца ролика"), style = T.label, color = Color.White, modifier = Modifier.padding(start = 6.dp)) }
                else {
                    Text("2×", style = T.label, color = Color.White)
                    Icon(Lucide.FastForward, null, Modifier.padding(start = 6.dp).size(14.dp), tint = Color.White)
                    Icon(Lucide.ArrowDown, null, Modifier.padding(start = 12.dp).size(14.dp), tint = Color.White.copy(alpha = .8f))
                    Text(tr("оставить"), style = T.label, color = Color.White.copy(alpha = .8f), modifier = Modifier.padding(start = 3.dp))
                }
            }
        }
        // яркость или громкость, пока ведут пальцем
        level?.let { (kind, v) -> LevelPill(kind, v, Modifier.align(Alignment.TopCenter).padding(top = 40.dp)) }
        NoteView(p.note, Modifier.align(Alignment.TopCenter).padding(top = if (p.noteAct != null && vis && boxHdp > 260.dp) 58.dp else 10.dp), p.noteAct) // с кнопкой — ниже значков
        // экран заблокирован: касания не доходят до видео, касание — показать замок, замок — разблокировать
        if (Ui.locked && Ui.fullscreen) LockLayer()
        }
    }
}

/**
 * Конечная заставка (в последние секунды: плитки роликов, плейлиста, канала на их местах в кадре) и подсказки (надпись
 * сверху справа в своё время). Касание — открыть; заставку можно скрыть крестиком.
 */
@Composable
private fun ExtrasLayer(id: String, boxW: androidx.compose.ui.unit.Dp, boxH: androidx.compose.ui.unit.Dp, aspect: Float) {
    val ex by Graph.repo.extras.collectAsState()
    val x = ex?.takeIf { it.id == id } ?: return
    if (x.end.isEmpty() && x.cards.isEmpty()) return
    val (pos, _, _) = rememberPos()
    var hidden by remember(id) { mutableStateOf(false) }
    var cardsOff by remember(id) { mutableStateOf(emptySet<Long>()) }
    // где в коробке само видео (по бокам или сверху-снизу — чёрные поля)
    val wide = boxW.value / boxH.value.coerceAtLeast(1f) > aspect
    val vw = if (wide) boxH * aspect else boxW
    val vh = vw / aspect
    val x0 = (boxW - vw) / 2
    val y0 = (boxH - vh) / 2
    fun open(videoId: String?, playlistId: String?, channelId: String?, title: String?) {
        when {
            playlistId != null -> { Ui.fullscreen = false; Ui.go(Screen.Playlist(playlistId, title ?: tr("Плейлист"))) }
            videoId != null -> Ui.play(com.hubme.player.data.Track(id = videoId, title = title ?: ""))
            channelId != null -> { Ui.fullscreen = false; Ui.channel(channelId) }
        }
    }
    val ends = if (hidden) emptyList() else x.end.filter { pos in it.startMs..it.endMs }
    Box(Modifier.fillMaxSize()) {
        if (ends.isNotEmpty()) {
            Box(Modifier.offset(x0, y0).size(vw, vh).background(Color.Black.copy(alpha = .35f)))
            ends.forEach { e ->
                val w = vw * e.width
                val h = if (e.style == "CHANNEL" || e.style == "SUBSCRIBE") w else w / e.aspect
                val shape = if (e.style == "CHANNEL" || e.style == "SUBSCRIBE") CircleShape else RoundedCornerShape(6.dp)
                Box(
                    Modifier.offset(x0 + vw * e.left, y0 + vh * e.top).size(w, h).clip(shape).background(Color.Black)
                        .border(1.dp, Color.White.copy(alpha = .5f), shape).clickable { open(e.videoId, e.playlistId, e.channelId, e.title) }
                ) {
                    e.image?.let { AsyncImage(it, e.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    if (e.style == "VIDEO" || e.style == "PLAYLIST") e.title?.let { t ->
                        Text(
                            t, style = T.small.copy(fontSize = 10.sp, lineHeight = 12.sp), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .8f)))).padding(4.dp),
                        )
                    }
                }
            }
            // ниже верхнего ряда кнопок (там «картинка в картинке»)
            Box(Modifier.offset(x0 + vw - 38.dp, y0 + 52.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).clickable { hidden = true }, contentAlignment = Alignment.Center) {
                Icon(Lucide.X, tr("Скрыть заставку"), Modifier.size(15.dp), tint = Color.White)
            }
        }
        val card = x.cards.firstOrNull { pos in it.startMs..(it.startMs + it.teaserMs) && it.startMs !in cardsOff }
        AnimatedVisibility(card != null && ends.isEmpty(), enter = fadeIn(), exit = fadeOut(), modifier = Modifier.offset(x0, y0 + 46.dp).width(vw)) {
            val c = card ?: return@AnimatedVisibility
            Box(Modifier.fillMaxWidth().padding(end = 8.dp), contentAlignment = Alignment.TopEnd) {
                Row(
                    Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = .7f))
                        .clickable { cardsOff = cardsOff + c.startMs; open(c.videoId, c.playlistId, c.channelId, c.title) }.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    c.image?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.width(56.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(4.dp))) }
                    Column(Modifier.padding(start = 8.dp).weight(1f, fill = false)) {
                        Text(c.teaser, style = T.small, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        c.title?.takeIf { it != c.teaser }?.let { Text(it, style = T.small.copy(fontSize = 11.sp), color = Color.White.copy(alpha = .8f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

/** блокировка экрана во весь экран: слой ловит все касания; касание — показать замок на 3 с */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.LockLayer() {
    var hint by remember { mutableStateOf(true) }
    LaunchedEffect(Ui.lockPoke) { hint = true; delay(3000); hint = false }
    Box(
        Modifier.matchParentSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val ev = awaitPointerEvent()
                    // сначала смотрим, отпущен ли палец, потом гасим касание: у погашенного changedToUp() всегда false,
                    // и до 1.14 замок после первых трёх секунд больше не появлялся — снять блокировку было нечем
                    val up = ev.changes.any { it.changedToUpIgnoreConsumed() }
                    ev.changes.forEach { it.consume() }
                    if (up) Ui.lockPoke = System.currentTimeMillis()
                }
            }
        }
    )
    // замок — внизу, не в центре: в центр чаще всего попадают случайно
    AnimatedVisibility(hint, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)).clickable { Ui.locked = false; Graph.engine.flash(tr("Экран разблокирован")) }, contentAlignment = Alignment.Center) {
                Icon(Lucide.LockOpen, tr("Разблокировать"), Modifier.size(26.dp), tint = Color.White)
            }
            Text(tr("Нажмите, чтобы разблокировать"), style = T.label, color = Color.White, modifier = Modifier.padding(top = 8.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)).padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}

/** плашка яркости или громкости */
@Composable
private fun LevelPill(kind: Int, v: Float, modifier: Modifier) {
    Row(modifier.clip(CircleShape).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (kind == 1) Lucide.Sun else if (v <= 0f) Lucide.VolumeX else Lucide.Volume2, null, Modifier.size(16.dp), tint = Color.White)
        Box(Modifier.padding(start = 10.dp).width(120.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = .25f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(v).background(Color.White))
        }
        Text("${Math.round(v * 100)}%", style = T.data, color = Color.White, modifier = Modifier.padding(start = 10.dp).width(40.dp))
    }
}

fun android.content.Context.findActivity(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) { if (c is android.app.Activity) return c; c = c.baseContext }
    return null
}
private fun volumeOf(am: android.media.AudioManager?): Float {
    am ?: return 0f
    val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    return am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max
}
private fun setVolume(am: android.media.AudioManager?, v: Float) {
    am ?: return
    val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(v * max), 0)
}

private fun hintOnce(key: String, text: String) {
    if (Graph.prefs.get(key, false)) return
    if (Graph.engine.state.value.noteAct != null) return // на экране вопрос с кнопкой — подсказка подождёт до следующего раза
    Graph.prefs.put(key, true)
    Graph.engine.flash(text, 5000)
}

private fun zone(o: Offset, w: Float): Int { val f = o.x / w; return if (f < 0.35f) -1 else if (f > 0.65f) 1 else 0 }

@Composable
private fun Controls(play: FocusRequester, flex: Boolean, big: Boolean, onCollapse: (() -> Unit)?, onPip: (() -> Unit)?, scrub: Long?, onScrub: (Long?) -> Unit, poke: () -> Unit) {
    val p = LocalP.current
    val e = Graph.engine
    val fg = Color.White
    val live = p.stream?.live == true
    // круг под значком: на светлом кадре белый значок без него теряется (контраст 1,4 вместо нужных 3)
    val back = Color.Black.copy(alpha = if (flex) .55f else .45f)
    // Flex: картинка не затемняется, только полоса под верхними значками
    val shade = if (flex) Brush.verticalGradient(0f to Color.Black.copy(alpha = .55f), .28f to Color.Transparent)
    else Brush.verticalGradient(0f to Color.Black.copy(alpha = .7f), .3f to Color.Black.copy(alpha = .15f), .65f to Color.Black.copy(alpha = .2f), 1f to Color.Black.copy(alpha = .82f))
    Box(Modifier.fillMaxSize().background(shade)) {
        // сверху: свернуть слева; «только звук», настройки, «картинка в картинке» справа
        Row(Modifier.fillMaxWidth().align(Alignment.TopStart).padding(horizontal = if (Tv.on) 24.dp else 4.dp, vertical = if (Tv.on) 14.dp else 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onCollapse != null && !Tv.on) IconBtn(Lucide.ChevronDown, if (Ui.fullscreen) tr("Выйти из полного экрана") else tr("Свернуть"), { if (Ui.fullscreen) Ui.fullscreen = false else onCollapse() }, tint = fg)
            // во весь экран — название ролика, как в YouTube
            if (Ui.fullscreen) Text(p.air?.let { a -> listOf(com.hubme.player.data.AirList.nameOf(a.ch), a.p.title).filter { it.isNotEmpty() }.joinToString(" · ") } ?: p.track?.title?.ifBlank { null } ?: p.stream?.title ?: "", style = T.h2, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            else Spacer(Modifier.weight(1f))
            if (com.hubme.player.player.Cast.available) IconBtn(com.composables.icons.lucide.Lucide.Cast, if (p.castTo != null) tr("Трансляция: {0}", p.castTo) else tr("Транслировать на телевизор"), { Ui.castSheet = true }, tint = if (p.castTo != null) hx.onAccent else fg, back = if (p.castTo != null) hx.accent else null)
            if (Ui.fullscreen && !Tv.on) IconBtn(Lucide.Lock, tr("Заблокировать экран"), { Ui.locked = true; e.flash(tr("Экран заблокирован — нажмите на замок, чтобы снять")) }, tint = fg)
            IconBtn(if (p.subLang != null) Lucide.Captions else Lucide.CaptionsOff, if (p.subLang != null) tr("Выключить субтитры") else tr("Субтитры"), { e.toggleCC(); poke() }, tint = if (p.subLang != null) hx.onAccent else fg, back = if (p.subLang != null) hx.accent else null, enabled = p.subs.isNotEmpty() || p.subLang != null)
            // во Flex «только звук» и настройки — на нижней половине, второй раз на видео их нет
            if (!flex) {
                IconBtn(Lucide.Headphones, if (p.audioOnly) tr("Показать видео") else tr("Только звук"), { e.setAudioOnly(!p.audioOnly); poke() }, tint = if (p.audioOnly) hx.onAccent else fg, back = if (p.audioOnly) hx.accent else null)
                QualityIcon { Ui.settings = true }
            }
            if (onPip != null && !p.audioOnly && !Tv.on) IconBtn(Lucide.PictureInPicture2, tr("Картинка в картинке"), onPip, tint = fg)
        }
        // по центру: ⏮ ⟲10 ▶ ⟳10 ⏭ — места не меняются; пока сети нет или ролик не открылся, здесь надпись (OfflineOverlay, ErrorOverlay), кнопки её не закрывают
        if (!((p.offline || p.err != null) && !p.busy)) Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (big) 30.dp else 10.dp)) {
            val sz = if (big) 56 else 44
            IconBtn(Lucide.SkipBack, if (p.air != null) tr("Предыдущий канал") else tr("Предыдущий"), { e.prev(); poke() }, tint = fg, size = sz.dp, iconSize = (sz / 2).dp, back = back)
            SkipIcon(-p.step, enabled = !live, tint = fg, size = sz, back = back) { e.stepSkip(-1); poke() }
            PlayCircle(p.playing, (p.busy || p.buffering) && !p.hold, { e.toggle(); poke() }, size = if (big) 72.dp else 60.dp, modifier = if (Tv.on) Modifier.focusRequester(play) else Modifier)
            SkipIcon(p.step, enabled = !live, tint = fg, size = sz, back = back) { e.stepSkip(1); poke() }
            IconBtn(Lucide.SkipForward, if (p.air != null) tr("Следующий канал") else tr("Следующий"), { e.next(); poke() }, tint = fg, size = sz.dp, iconSize = (sz / 2).dp, enabled = p.hasNext, back = back)
        }
        // снизу: время и «во весь экран», под ними шкала; во Flex всё это — на нижней половине, у самого сгиба касаний нет
        if (!flex) Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = if (Tv.on) 32.dp else 12.dp).padding(bottom = if (Tv.on) 14.dp else 0.dp)) {
            if (Tv.on) SeekBar(Modifier.tvSeek(!live, poke), onScrub = onScrub) // с пульта: от «Играть» вниз — сразу на шкалу
            Row(verticalAlignment = Alignment.CenterVertically) {
                Times(scrub = scrub)
                SleepLeft()
                if (p.rateBack != null) KeptRate(Modifier.padding(start = 8.dp))
                if (p.castTo != null) CastName(p.castTo, Modifier.weight(1f).padding(start = 12.dp)) else if (p.air != null) ToAir(p.air, Modifier.weight(1f).padding(start = 10.dp)) else ChapterLabel(Modifier.weight(1f).padding(start = 8.dp), scrub)
                if (Ui.fullscreen) FsLikes()
                if (!Tv.on) IconBtn(if (Ui.fullscreen) Lucide.Minimize2 else Lucide.Maximize2, if (Ui.fullscreen) tr("Выйти из полного экрана") else tr("Во весь экран"), { Ui.fullscreen = !Ui.fullscreen }, tint = fg, size = 40.dp, iconSize = 18.dp)
            }
            if (!Tv.on) SeekBar(onScrub = onScrub)
        }
    }
}

/** 2× закреплены жестом: касание — прежняя скорость */
@Composable
fun KeptRate(modifier: Modifier = Modifier, ink: Color = Color.White, bg: Color = Color.White.copy(alpha = .18f)) = Row(
    modifier.height(40.dp).clip(CircleShape).clickable(onClickLabel = tr("Вернуть обычную скорость")) { Graph.engine.releaseRate() }.padding(vertical = 5.dp).clip(CircleShape).background(bg).padding(horizontal = 11.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("2×", style = T.label, color = ink)
    Icon(Lucide.X, null, Modifier.padding(start = 6.dp).size(14.dp), tint = ink)
}

/** куда идёт трансляция — подпись на видео */
@Composable
fun CastName(name: String, modifier: Modifier = Modifier, color: Color = Color.White.copy(alpha = .85f)) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Icon(com.composables.icons.lucide.Lucide.Cast, null, Modifier.size(14.dp), tint = color)
    Text(tr("на «{0}»", name), style = T.small, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
}

/** «Нравится» и «Не нравится» во весь экран и во Flex */
@Composable
private fun FsLikes() = LikePill(light = true)

@Composable
fun LikePill(light: Boolean) {
    val p = LocalP.current
    val t = p.track ?: return
    val page by Graph.repo.page.collectAsState()
    val vs by Graph.repo.vstate.collectAsState()
    val pg = page?.takeIf { it.id == t.id }
    val st = vs[t.id]
    val on = hx.accent
    val fg = if (light) Color.White else hx.ink
    val bg = if (light) Color.White.copy(alpha = .14f) else hx.seg
    val upPop = rememberBounce()
    val downPop = rememberBounce()
    val upTint by animateColorAsState(if (st?.like == "LIKE") on else fg, label = "up")
    val downTint by animateColorAsState(if (st?.like == "DISLIKE") on else fg, label = "down")
    Row(Modifier.padding(end = 4.dp).clip(CircleShape).background(bg), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clickable { upPop.fire(); Graph.repo.rate(t.id, "like") }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(com.composables.icons.lucide.Lucide.ThumbsUp, tr("Нравится"), Modifier.size(17.dp).bounce(upPop), tint = upTint)
            pg?.likes?.let { Text(it, style = T.label, color = fg, modifier = Modifier.padding(start = 6.dp)) }
        }
        Box(Modifier.width(1.dp).height(20.dp).background(fg.copy(alpha = .3f)))
        Box(Modifier.clickable { downPop.fire(); Graph.repo.rate(t.id, "dislike") }.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Icon(com.composables.icons.lucide.Lucide.ThumbsDown, tr("Не нравится"), Modifier.size(17.dp).bounce(downPop), tint = downTint)
        }
    }
}

/** название текущей главы; касание — список глав */
@Composable
fun ChapterLabel(modifier: Modifier = Modifier, scrub: Long? = null, color: Color = Color.White) {
    val chapters = sel { it.stream?.chapters }.orEmpty()
    if (chapters.isEmpty()) { Spacer(modifier); return }
    val (pos, _, _) = rememberPos()
    val t = (scrub ?: pos) / 1000.0
    val c = chapters.lastOrNull { it.start <= t } ?: chapters.first()
    Text(
        "· ${c.title}", style = T.label, color = color.copy(alpha = .9f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).clickable { Ui.chapters = true }.padding(horizontal = 4.dp, vertical = 6.dp),
    )
}

/** ⟲10 / ⟳10 — круглая стрелка с цифрой, как в YouTube */
@Composable
fun SkipIcon(d: Int, enabled: Boolean = true, tint: Color = hx.ink2, size: Int = 44, back: Color = Color.Transparent, onClick: () -> Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(back).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(if (d < 0) Lucide.RotateCcw else Lucide.RotateCw, if (d < 0) tr("Назад {0} с", -d) else tr("Вперёд {0} с", d), Modifier.size((size * 0.55f).dp), tint = tint.copy(alpha = if (enabled) 1f else .35f))
        Text("${kotlin.math.abs(d)}", style = T.data.copy(fontSize = with(LocalDensity.current) { (size * 0.21f).dp.toSp() }), color = tint.copy(alpha = if (enabled) 1f else .35f), modifier = Modifier.padding(top = 1.dp))
    }
}

/** шестерёнка со значком 4K / 2K / HD, как в YouTube */
@Composable
fun QualityIcon(tint: Color = Color.White, onClick: () -> Unit) {
    val p = LocalP.current
    val badge = if (p.audioOnly) p.curLang?.take(2)?.uppercase()?.takeIf { p.audios.size > 1 } else qualityBadge(p.nowHeight)
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(Lucide.Settings2, tr("Настройки ролика"), Modifier.size(20.dp), tint = tint)
        if (badge != null) Text(
            badge, style = T.data.copy(fontSize = 8.sp, lineHeight = 10.sp), color = hx.onAccent,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 4.dp).clip(RoundedCornerShape(3.dp)).background(hx.accent).padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun SeekBumpView(dd: Int?, at: Long?) {
    // появляется и гаснет плавно; пока гаснет — показывает последнее значение
    val last = remember { intArrayOf(0) }
    if (dd != null) last[0] = dd
    AnimatedVisibility(dd != null && at != null, enter = fadeIn(tween(90)), exit = fadeOut(tween(280)), modifier = Modifier.fillMaxSize()) {
    val d = dd ?: last[0]
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val back = d < 0
        Box(
            Modifier.align(if (back) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight().width(maxWidth * 0.36f)
                .clip(if (back) RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50) else RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50))
                .background(Color.White.copy(alpha = .10f)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (back) Lucide.ChevronsLeft else Lucide.ChevronsRight, null, Modifier.size(28.dp), tint = Color.White)
                Text(tr("{0} с", kotlin.math.abs(d)), style = T.label, color = Color.White)
            }
        }
    }
    }
}

/** сети нет: ролик ждёт её и продолжится сам — это не ошибка, кнопка только для нетерпеливых */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.OfflineOverlay() {
    Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .6f)).fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(com.composables.icons.lucide.Lucide.WifiOff, null, Modifier.size(28.dp), tint = Color.White)
        Text(tr("Нет сети. Продолжу сам, когда появится"), style = T.body, color = Color.White, modifier = Modifier.padding(top = 10.dp).widthIn(max = 320.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ErrorOverlay(err: String, air: com.hubme.player.player.OnAir?) {
    Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .75f)).fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(err, style = T.body, color = Color.White, modifier = Modifier.widthIn(max = 320.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        val ctx = androidx.compose.ui.platform.LocalContext.current
        Row(Modifier.padding(top = 14.dp).tvInside(err), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(tr("Попробовать снова"), { if (air != null) Graph.air.tune(air.ch.key) else Graph.engine.load(true) }, kind = BtnKind.Primary, small = true)
            if (air != null) { Btn(tr("Следующий канал"), { Graph.air.zap(1) }, small = true); return@Row }
            // что именно не вышло — в журнале; отсюда его проще всего отправить
            Btn(tr("Журнал"), { com.hubme.player.data.Journal.share(ctx) }, small = true)
        }
    }
}

@Composable
fun NoteView(note: String?, modifier: Modifier = Modifier, act: Pair<String, () -> Unit>? = null) {
    val last = remember { arrayOfNulls<String>(1) }
    val lastAct = remember { arrayOfNulls<Pair<String, () -> Unit>>(1) }
    if (note != null) { last[0] = note; lastAct[0] = act }
    AnimatedVisibility(note != null, enter = fadeIn() + androidx.compose.animation.slideInVertically { it / 2 }, exit = fadeOut() + androidx.compose.animation.slideOutVertically { it / 2 }, modifier = modifier) {
        val a = lastAct[0]
        Row(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(hx.surface), verticalAlignment = Alignment.CenterVertically) {
            Text(
                note ?: last[0] ?: "", style = T.label, color = hx.ink, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(start = 14.dp, end = if (a == null) 14.dp else 4.dp, top = 7.dp, bottom = 7.dp),
            )
            // «Вернуть» — высота касания 44 dp
            if (a != null) Box(Modifier.heightIn(min = 44.dp).clickable(role = androidx.compose.ui.semantics.Role.Button) { a.second() }.padding(start = 10.dp, end = 16.dp), contentAlignment = Alignment.Center) { Text(a.first, style = T.label, color = hx.link, maxLines = 1) }
        }
    }
}

/** настройки ролика: качество, язык звука, скорость, «только звук», «Дальше играть» */
@Composable
fun SettingsSheet(onDismiss: () -> Unit) {
    val h = hx
    val p = LocalP.current
    val e = Graph.engine
    var page by remember { mutableStateOf("main") }
    // у пальца, под шестерёнкой (TapMenu), а не снизу экрана; страницы («Скорость», «Качество») открываются там же
    // с пульта «Назад» из «Скорости» — к списку настроек, а не сразу к ролику
    TapMenu({ if (Tv.on && page != "main") page = "main" else onDismiss() }, width = 340.dp, page = page) {
        Column(Modifier.tvInside(page)) {
            @Composable fun row(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, value: String?, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
                Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) { Icon(icon, null, Modifier.size(20.dp), tint = h.ink2); Spacer(Modifier.width(14.dp)) }
                    Text(label, style = T.body.copy(fontSize = 15.sp), color = h.ink, modifier = Modifier.weight(1f))
                    if (value != null) Text(value, style = T.meta.copy(fontSize = 13.sp), color = h.faint, modifier = Modifier.padding(start = 8.dp))
                    // переключатель — в рамке высотой со строку текста: иначе строки с ним в полтора раза выше остальных
                    if (trailing != null) Box(Modifier.height(30.dp).graphicsLayer { scaleX = .85f; scaleY = .85f }, contentAlignment = Alignment.Center) { trailing() }
                    else if (value != null) Icon(Lucide.ChevronRight, null, Modifier.padding(start = 6.dp).size(16.dp), tint = h.faint)
                }
            }
            @Composable fun pick(label: String, on: Boolean, hint: String? = null, onClick: () -> Unit) {
                Row((if (on) Modifier.tvFirst(Unit) else Modifier).fillMaxWidth().clickable { onClick(); onDismiss() }.padding(horizontal = 20.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(32.dp)) { if (on) Icon(Lucide.Check, null, Modifier.size(18.dp), tint = h.link) }
                    // короткая пометка («оригинал», «4K») — справа, длинное пояснение — второй строкой
                    val long = hint != null && hint.length > 12
                    Column(Modifier.weight(1f)) {
                        Text(label, style = T.body.copy(fontSize = 15.sp), color = if (on) h.link else h.ink)
                        if (long) Text(hint!!, style = T.meta, color = h.faint, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (hint != null && !long) Text(hint, style = T.meta, color = h.faint, modifier = Modifier.padding(start = 8.dp))
                }
            }
            @Composable fun head(t: String) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (Tv.on) Spacer(Modifier.size(12.dp, 40.dp)) else IconBtn(Lucide.ChevronLeft, tr("Назад"), { page = "main" }) // на пульте «Назад» своя
                    Text(t, style = T.h2, color = h.ink)
                }
            }
            when (page) {
                "main" -> {
                    if (!p.audioOnly) row(Lucide.Settings2, tr("Качество"), if (p.nowHeight > 0) "${qualityLabel(p.quality)} · ${p.nowHeight}p" else qualityLabel(p.quality), { page = "quality" })
                    row(Lucide.Gauge, tr("Скорость"), if (p.rate == 1f) tr("обычная") else "${com.hubme.player.player.rateLabel(p.rate)}×", { page = "speed" })
                    row(Lucide.Captions, tr("Субтитры"), p.subs.firstOrNull { it.id == p.curSub }?.name ?: if (p.subLang != null) tr("нет на этом языке") else if (p.subs.isEmpty()) tr("нет") else tr("выкл"), { page = "subs" })
                    if (p.audios.size > 1) row(Lucide.Languages, tr("Язык звука"), p.audios.firstOrNull { it.lang == p.curLang }?.name ?: tr("исходный"), { page = "lang" })
                    row(Lucide.Headphones, tr("Только звук"), null, { e.setAudioOnly(!p.audioOnly) }) {
                        Switch(checked = p.audioOnly, onCheckedChange = if (Tv.on) null else ({ e.setAudioOnly(it) }), colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
                    }
                    val left = p.sleepAt?.let { ((it - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0) + 1 }
                    row(Lucide.Timer, tr("Таймер сна"), when { left != null -> tr("через {0} мин", left); p.sleepEnd -> tr("в конце ролика"); else -> tr("выкл") }, { page = "sleep" })
                    row(Lucide.Repeat, tr("Дальше само"), com.hubme.player.data.Lang.inner(p.auto.label), { page = "auto" })
                    row(Lucide.Repeat1, tr("Повтор ролика"), null, { e.setRepeat(!p.repeat) }) {
                        Switch(checked = p.repeat, onCheckedChange = if (Tv.on) null else ({ e.setRepeat(it) }), colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
                    }
                    if (e.hasStable) row(Lucide.AudioLines, tr("Ровная громкость"), null, { e.setStable(!p.stable) }) {
                        Switch(checked = p.stable, onCheckedChange = if (Tv.on) null else ({ e.setStable(it) }), colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
                    }
                    row(Lucide.FastForward, if (Tv.on) tr("Перемотка") else tr("Перемотка двойным касанием"), tr("{0} с", p.step), { page = "step" })
                    var extrasOn by remember { mutableStateOf(Graph.prefs.get("extras", true)) }
                    row(Lucide.Tv, tr("Заставки и подсказки"), null, { extrasOn = !extrasOn; Graph.prefs.put("extras", extrasOn) }) {
                        Switch(checked = extrasOn, onCheckedChange = if (Tv.on) null else ({ extrasOn = it; Graph.prefs.put("extras", it) }), colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
                    }
                    row(Lucide.MegaphoneOff, tr("Пропускать рекламу в ролике"), null, { e.setSkipAds(!p.skipAds) }) {
                        Switch(checked = p.skipAds, onCheckedChange = if (Tv.on) null else ({ e.setSkipAds(it) }), colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
                    }
                    if (!Tv.on) row(Lucide.Signal, tr("Качество в мобильной сети"), if (p.mobileCap == 0) tr("как на Wi-Fi") else tr("до {0}p", p.mobileCap), { page = "cell" })
                }
                "subs" -> {
                    head(tr("Субтитры"))
                    pick(tr("Выключены"), p.subLang == null) { e.setSubs(null) }
                    p.subs.forEach { o -> pick(o.name, o.id == p.curSub) { e.setSubs(o) } }
                    if (p.subs.isEmpty()) Text(tr("У этого ролика субтитров нет"), style = T.meta, color = h.faint, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                    // вид субтитров
                    Text(tr("Размер"), style = T.label, color = h.ink2, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.8f to tr("Мелкий"), 1f to tr("Обычный"), 1.25f to tr("Крупный"), 1.5f to tr("Очень крупный")).forEach { (v, l) -> Chip(l, p.subSize == v) { e.setSubStyle(size = v) } }
                    }
                    Text(tr("Фон"), style = T.label, color = h.ink2, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to tr("Тёмный"), 1 to tr("Полупрозрачный"), 2 to tr("Без фона")).forEach { (v, l) -> Chip(l, p.subBg == v) { e.setSubStyle(bg = v) } }
                    }
                }
                "sleep" -> {
                    head(tr("Таймер сна"))
                    pick(tr("Выключен"), p.sleepAt == null && !p.sleepEnd) { e.setSleep(0) }
                    listOf(15, 30, 45, 60, 90).forEach { m -> pick(tr("{0} мин", m), false) { e.setSleep(m) } }
                    pick(tr("Когда ролик закончится"), p.sleepEnd) { e.setSleep(-1) }
                }
                "quality" -> {
                    head(tr("Качество"))
                    val best = p.heights.maxOrNull()
                    pick(tr("Лучшее{0}", best?.let { tr(" · до {0}p", it) } ?: ""), p.quality == "best") { e.setQuality("best") }
                    p.heights.drop(1).filter { it >= 144 }.forEach { hh ->
                        pick("${hh}p", p.quality == hh.toString(), qualityBadge(hh)?.takeIf { hh >= 1440 }) { e.setQuality(hh.toString()) }
                    }
                    pick(tr("Авто — под экран и сеть"), p.quality == "auto") { e.setQuality("auto") }
                }
                "lang" -> {
                    head(tr("Язык звука"))
                    p.audios.forEach { a -> pick(a.name, a.lang == p.curLang, if (a.original) tr("оригинал") else null) { e.setLang(if (a.original) null else a.lang) } }
                }
                "speed" -> {
                    // 0,25–2× с шагом 0,05: ползунок и частые значения
                    head(tr("Скорость"))
                    // с пульта — строками: ползунок стрелками не поймать
                    if (Tv.on) listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { r -> pick(if (r == 1f) tr("Обычная") else "${com.hubme.player.player.rateLabel(r)}×", p.rate == r) { e.setRate(r) } }
                    else {
                    Text(if (p.rate == 1f) tr("Обычная") else "${com.hubme.player.player.rateLabel(p.rate)}×", style = T.title, color = h.ink, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    androidx.compose.material3.Slider(
                        value = p.rate, onValueChange = { e.setRate(it, quiet = true) }, valueRange = 0.25f..2f, steps = 34,
                        colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = h.accent, activeTrackColor = h.accent, inactiveTrackColor = h.segOn, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(0.5f, 1f, 1.25f, 1.5f, 2f).forEach { r -> Chip(if (r == 1f) "1×" else "${com.hubme.player.player.rateLabel(r)}×", p.rate == r) { e.setRate(r) } }
                    }
                    }
                }
                "step" -> {
                    head(if (Tv.on) tr("Перемотка") else tr("Перемотка двойным касанием"))
                    listOf(10, 15, 20, 30, 45, 60).forEach { v -> pick(tr("{0} с", v), p.step == v) { e.setStep(v) } }
                }
                "cell" -> {
                    head(tr("Качество в мобильной сети"))
                    Text(tr("На Wi-Fi — как выбрано в «Качестве». В мобильной сети — не выше этого, чтобы беречь трафик."), style = T.meta.copy(fontSize = 13.sp), color = h.ink2, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                    listOf(0 to tr("Как на Wi-Fi"), 720 to tr("До 720p"), 480 to tr("До 480p — экономия"), 360 to tr("До 360p")).forEach { (v, l) -> pick(l, p.mobileCap == v, if (v != 0 && p.onCell && p.mobileCap == v) tr("сейчас") else null) { e.setMobileCap(v) } }
                }
                "auto" -> {
                    head(tr("Дальше само"))
                    AutoSource.entries.forEach { a -> pick(a.label, p.auto == a, a.hint.takeIf { it.isNotEmpty() && !Graph.account.loggedIn }) { e.setAuto(a) } }
                }
            }
        }
    }
}

