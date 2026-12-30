package com.hubme.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.composables.icons.lucide.CircleUser
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import com.composables.icons.lucide.ArrowUp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.hubme.player.Graph
import com.hubme.player.R
import com.hubme.player.data.Fmt
import com.hubme.player.data.Links
import com.hubme.player.data.Track
import com.hubme.player.data.tr

val hx @Composable get() = LocalHx.current

/** тихая кнопка-значок, 44 dp на касание; active — выбранное (акцент) */
@Composable
fun IconBtn(
    icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp, iconSize: Dp = 20.dp,
    active: Boolean = false, enabled: Boolean = true, tint: Color? = null, filled: Boolean = false, back: Color? = null,
) {
    val h = hx
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(back ?: if (filled) h.hover else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = if (Tv.on) androidx.compose.foundation.LocalIndication.current else ripple(bounded = true, color = tint ?: h.ink), onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(iconSize).alpha(if (enabled) 1f else 0.35f), tint = tint ?: if (active) h.link else h.ink2)
    }
}

/** круглая «Играть/Пауза» — главное действие (акцент) */
@Composable
fun PlayCircle(playing: Boolean, busy: Boolean, onClick: () -> Unit, size: Dp = 56.dp, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val h = hx
    Box(
        modifier.size(size).clip(CircleShape).background(h.accent.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (playing) tr("Пауза") else tr("Играть") },
        contentAlignment = Alignment.Center,
    ) {
        when {
            busy && !playing -> CircularProgressIndicator(Modifier.size(size * 0.4f), color = h.onAccent, strokeWidth = 2.dp)
            playing -> Icon(Lucide.Pause, null, Modifier.size(size * 0.42f), tint = h.onAccent)
            else -> Icon(Lucide.Play, null, Modifier.size(size * 0.42f).padding(start = 2.dp), tint = h.onAccent)
        }
    }
}

/** карточка: на светлой теме фон карточки тот же, что у страницы, — там её держит рамка */
fun Modifier.card(h: Hx, r: Dp = 14.dp): Modifier = clip(RoundedCornerShape(r)).background(h.surface)
    .then(if (h.dark) Modifier else Modifier.border(1.dp, h.line, RoundedCornerShape(r)))

enum class BtnKind { Primary, Secondary, Ghost, Danger }

@Composable
fun Btn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: BtnKind = BtnKind.Secondary, icon: ImageVector? = null, busy: Boolean = false, enabled: Boolean = true, small: Boolean = false) {
    val h = hx
    val (bg, fg) = when (kind) {
        BtnKind.Primary -> h.accent to h.onAccent
        BtnKind.Secondary -> h.segOn to h.ink
        BtnKind.Ghost -> Color.Transparent to h.ink2
        BtnKind.Danger -> h.danger to Color.White
    }.let { (b, f) -> animateColorAsState(b, label = "btn").value to animateColorAsState(f, label = "btnFg").value }
    Row(
        modifier
            .heightIn(min = if (small) 34.dp else 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg.copy(alpha = if (enabled) bg.alpha else bg.alpha * 0.5f))
            .then(if (kind == BtnKind.Secondary && !h.dark) Modifier.border(1.dp, h.line, RoundedCornerShape(10.dp)) else Modifier)
            // занятая кнопка нажатие пропускает, но выбор пульта держит: иначе он убегал бы на другую
            .clickable(enabled = enabled, role = Role.Button, interactionSource = null, indication = tvRing(10.dp)) { if (!busy) onClick() }
            .padding(horizontal = if (small) 12.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (busy) { CircularProgressIndicator(Modifier.size(14.dp), color = fg, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
        else if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = fg); Spacer(Modifier.width(7.dp)) }
        // в языке подлиннее места может не хватить: надпись чуть мельче, но целиком
        Text(text, style = T.label, color = fg.copy(alpha = if (enabled) 1f else 0.5f), maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(10.sp, T.label.fontSize, .5.sp))
    }
}

/** переключатель «Рекомендации · Подписки · …» */
@Composable
fun <K> Segmented(options: List<Pair<K, String>>, value: K, onChange: (K) -> Unit, modifier: Modifier = Modifier, fill: Boolean = false) {
    val h = hx
    Row(modifier.clip(RoundedCornerShape(10.dp)).background(h.seg).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { (k, label) ->
            val on = k == value
            val bg by animateColorAsState(if (on) h.segOn else h.segOn.copy(alpha = 0f), label = "seg")
            val fg by animateColorAsState(if (on) h.ink else h.ink2, label = "segFg")
            Box(
                Modifier.weight(1f, fill = fill).clip(RoundedCornerShape(8.dp)).background(bg).semantics { selected = on }
                    .clickable(role = Role.Tab) { onChange(k) }.padding(horizontal = 12.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = T.label, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** название слева, выбор справа; не помещаются в ряд (узкий экран, длинный язык) — выбор под названием */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChoiceRow(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = T.body, color = hx.ink, maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 12.dp))
        content()
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val h = hx
    val bg by animateColorAsState(if (on) h.ink else h.seg, label = "chip")
    val fg by animateColorAsState(if (on) h.page else h.ink, label = "chipFg")
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).background(bg).semantics { selected = on }.clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp)
    ) { Text(text, style = T.label, color = fg) }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 22.dp) {
    CircularProgressIndicator(modifier.size(size), color = hx.accent, strokeWidth = 2.dp)
}

/** обложка ролика: длительность или «в эфире», полоска «сколько посмотрено», затемнение у играющего */
@Composable
fun Thumb(t: Track, modifier: Modifier = Modifier, radius: Dp = 10.dp, hq: Boolean = false, playingNow: Boolean = false, isPlaying: Boolean = false) {
    val h = hx
    val w = sel(t.id) { it.watched[t.id] }
    val seen = remember(t.id, w, t.pct) { Graph.engine.progressOf(t) }
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(radius)).background(h.hover)) {
        // обложка не загрузилась — знак вместо пустого серого прямоугольника
        Mark(Modifier.align(Alignment.Center).size(22.dp), tint = h.faint.copy(alpha = .5f))
        AsyncImage(model = t.thumb ?: Links.thumb(t.id, hq), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (seen > 0.02f && !playingNow) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = .35f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(seen).background(h.accent))
            }
        }
        val badge = if (t.live) tr("в эфире") else t.duration?.let { Fmt.clock(it) }
        if (badge != null) {
            Text(
                badge, style = if (t.live) T.small else T.data.copy(fontSize = 11.sp), color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (t.live) Color(0xFFD92D20) else Color.Black.copy(alpha = .78f)).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        if (playingNow) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .38f)), contentAlignment = Alignment.Center) {
            Icon(if (isPlaying) Lucide.Volume2 else Lucide.Play, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
fun Avatar(url: String?, name: String?, size: Dp = 36.dp) {
    val h = hx
    Box(Modifier.size(size).clip(CircleShape).background(h.segOn), contentAlignment = Alignment.Center) {
        val letter = name?.trimStart('@')?.firstOrNull()
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else if (letter != null) Text(letter.uppercase(), style = T.label.copy(fontWeight = FontWeight(600)), color = h.ink2)
        else Icon(com.composables.icons.lucide.Lucide.CircleUser, null, Modifier.size(size * 0.62f), tint = h.ink2)
    }
}

fun metaLine(t: Track, withChannel: Boolean = true) = listOfNotNull(if (withChannel) t.channel else null, t.views, t.published).filter { it.isNotBlank() }.joinToString(" · ")

/** большая карточка ленты (как в приложении YouTube): обложка во всю ширину, ниже — название и канал; ⋮ — меню */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoCard(t: Track, onPlay: () -> Unit, onMenu: () -> Unit, modifier: Modifier = Modifier, onChannel: (() -> Unit)? = null, edge: Boolean = false) {
    val h = hx
    val cur = sel(t.id) { it.track?.id == t.id }
    val playing = sel(t.id) { it.playing && it.track?.id == t.id }
    Column(modifier.tvSpot(t.id).combinedClickable(onClick = onPlay, onLongClick = onMenu)) {
        Thumb(t, Modifier.fillMaxWidth(), radius = if (edge) 0.dp else 12.dp, hq = true, playingNow = cur, isPlaying = playing)
        // телевизор: рамка выбора вокруг карточки — слова от неё чуть отступают
        Row(Modifier.padding(start = if (edge) 16.dp else if (Tv.on) 8.dp else 0.dp, top = 10.dp, bottom = if (Tv.on) 10.dp else 4.dp), verticalAlignment = Alignment.Top) {
            if (t.avatar != null || onChannel != null) {
                Box(Modifier.padding(end = 10.dp, top = 2.dp).clip(CircleShape).clickable(enabled = onChannel != null && !Tv.on) { onChannel?.invoke() }) { Avatar(t.avatar, t.channel, 34.dp) } // пульту — в меню ⋮
            }
            Column(Modifier.weight(1f)) {
                Text(t.title.ifBlank { tr("Ролик") }, style = T.row, color = if (cur) h.link else h.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val m = metaLine(t)
                if (m.isNotEmpty()) Text(m, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
            // с пульта меню — «ОК» с удержанием: вправо от карточки — следующая карточка
            IconBtn(Lucide.EllipsisVertical, tr("Ещё"), onMenu, if (Tv.on) Modifier.focusProperties { canFocus = false } else Modifier, size = 40.dp, iconSize = 18.dp)
        }
    }
}

/** строка ролика (очередь, «Дальше само», похожие): маленькая обложка слева, ⋮ — меню; narrow — в узкой колонке справа от ролика */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(t: Track, onPlay: () -> Unit, onMenu: () -> Unit, modifier: Modifier = Modifier, current: Boolean = false, played: Boolean = false, narrow: Boolean = false, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val h = hx
    val playing = sel(current) { current && it.playing }
    val dots = remember { FocusRequester() }; val row = remember { FocusRequester() } // пульт: вправо — «⋮», влево — обратно на ролик
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (current) h.accent.copy(alpha = .09f) else Color.Transparent)
            .tvSpot(t.id).then(if (Tv.on && trailing == null) Modifier.focusRequester(row).focusProperties { right = dots } else Modifier).combinedClickable(onClick = onPlay, onLongClick = onMenu)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(t, Modifier.width(if (narrow) 112.dp else 132.dp).alpha(if (played) .6f else 1f), radius = 8.dp, playingNow = current, isPlaying = playing)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(t.title.ifBlank { tr("Ролик") }, style = T.row.copy(fontSize = 13.5.sp), color = if (current) h.link else if (played) h.ink2 else h.ink, maxLines = if (narrow) 3 else 2, overflow = TextOverflow.Ellipsis)
            // в узкой колонке канал и «просмотры · дата» — двумя строками: в одну влезал только канал
            if (narrow && !t.channel.isNullOrBlank()) Text(t.channel, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            val m = metaLine(t, withChannel = !narrow)
            if (m.isNotEmpty()) Text(m, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
        if (trailing != null) trailing() else IconBtn(Lucide.EllipsisVertical, tr("Ещё"), onMenu, if (Tv.on) Modifier.focusRequester(dots).focusProperties { left = row } else Modifier, size = 40.dp, iconSize = 18.dp)
    }
}

@Composable
fun CardSkeleton(rows: Int = 3, compact: Boolean = false) {
    val h = hx
    val a = rememberInfiniteTransition(label = "sk").animateFloat(0.5f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    // прозрачность читается при рисовании, а не при сборке: заглушка не пересобирается каждый кадр
    Column(Modifier.graphicsLayer { alpha = a.value }, verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 18.dp)) {
        repeat(rows) {
            if (compact) Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(132.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(h.hover))
                Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth(.9f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(h.hover))
                    Box(Modifier.fillMaxWidth(.5f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(h.hover))
                }
            } else Column {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(h.hover))
                Box(Modifier.padding(top = 10.dp).fillMaxWidth(.8f).height(13.dp).clip(RoundedCornerShape(4.dp)).background(h.hover))
                Box(Modifier.padding(top = 6.dp).fillMaxWidth(.45f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(h.hover))
            }
        }
    }
}

/** пусто или ошибка: одна строка, пояснение, одно действие */
@Composable
fun Empty(title: String, text: String? = null, action: String? = null, onAction: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val h = hx
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = T.h2, color = h.ink)
        if (text != null) Text(text, style = T.meta.copy(fontSize = 13.sp, lineHeight = 19.sp), color = h.ink2, modifier = Modifier.padding(top = 6.dp).widthIn(max = 320.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && onAction != null) Btn(action, onAction, Modifier.padding(top = 16.dp), kind = BtnKind.Primary)
    }
}

/** знак aDDone: на жёлтой плитке, как значок приложения; с tint — один контур этим цветом */
@Composable
fun Mark(modifier: Modifier = Modifier, tint: Color? = null) {
    if (tint == null) androidx.compose.foundation.Image(painterResource(R.drawable.mark_tile), null, modifier)
    else Icon(painterResource(R.drawable.hubme_mark), null, modifier, tint = tint)
}

// ── меню у пальца ──
data class MenuItem(val label: String, val icon: ImageVector? = null, val danger: Boolean = false, val checked: Boolean? = null, val hint: String? = null, val onClick: () -> Unit)

/**
 * Меню у пальца.
 * Открывается рядом с местом последнего касания: под ним, если хватает места, иначе над ним; по горизонтали — в ту
 * сторону, где больше экрана. До 1.15 все меню выезжали снизу — на раскрытом Fold это через весь экран от кнопки.
 * Высоту держит в пределах экрана (и над клавиатурой), длинное прокручивается. Закрывается касанием мимо и «Назад».
 */
@Composable
fun TapMenu(onDismiss: () -> Unit, width: androidx.compose.ui.unit.Dp = 320.dp, page: Any? = null, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val h = hx
    // пока меню открыто, кнопки плеера под ним остаются (Video.kt)
    androidx.compose.runtime.DisposableEffect(Unit) { Ui.menus++; onDispose { Ui.menus-- } }
    val d = androidx.compose.ui.platform.LocalDensity.current
    val root = androidx.compose.ui.platform.LocalView.current.rootView
    // с пультом касания нет — меню справа, ближе к середине
    val at = remember { if (Tv.on) androidx.compose.ui.unit.IntOffset(root.width * 9 / 10, root.height / 5) else androidx.compose.ui.unit.IntOffset(Ui.tapX, Ui.tapY) }
    val scroll = androidx.compose.foundation.rememberScrollState()
    LaunchedEffect(page) { scroll.scrollTo(0) } // другая страница меню — с начала
    val gap = with(d) { 10.dp.roundToPx() }
    val edge = with(d) { 8.dp.roundToPx() }
    val top = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(d) + edge
    val bottom = maxOf(androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(d), androidx.compose.foundation.layout.WindowInsets.ime.getBottom(d)) + edge
    var origin by remember { mutableStateOf(androidx.compose.ui.graphics.TransformOrigin(1f, 0f)) }
    // сгиб: во Flex меню целиком на той половине, где палец, «книжкой» — на своей стороне (1.18)
    val fold = Ui.posture
    val loY = if (fold is Posture.Table && at.y >= fold.hingeTopPx) fold.hingeBottomPx + edge else top
    val cutY = if (fold is Posture.Table && at.y < fold.hingeTopPx) fold.hingeTopPx - edge else null
    val loX = if (fold is Posture.Book && at.x >= fold.hingeLeftPx) fold.hingeRightPx + edge else edge
    val cutX = if (fold is Posture.Book && at.x < fold.hingeLeftPx) fold.hingeLeftPx - edge else null
    val provider = remember(top, bottom, fold) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
                val w = popupContentSize.width
                val hh = popupContentSize.height
                // размеры — всего окна (оно от края до края): windowSize здесь уже без системных полос, а место
                // касания и ответ — в координатах всего окна
                val ww = root.width.takeIf { it > 0 } ?: windowSize.width
                val wh = root.height.takeIf { it > 0 } ?: windowSize.height
                val hiX = cutX ?: (ww - edge)
                val right = at.x > (loX + hiX) / 2
                val x = (if (right) at.x + gap - w else at.x - gap).coerceIn(loX, maxOf(loX, hiX - w))
                val lo = loY
                val hi = cutY ?: (wh - bottom)
                val below = at.y + gap
                val above = at.y - gap - hh
                val under = below + hh <= hi || above < lo
                val y = (if (under) below else above).coerceIn(lo, maxOf(lo, hi - hh))
                val o = androidx.compose.ui.graphics.TransformOrigin(if (right) 1f else 0f, if (under) 0f else 1f)
                if (o != origin) origin = o
                return androidx.compose.ui.unit.IntOffset(x, y)
            }
        }
    }
    val maxH = with(d) { ((cutY ?: (root.height - bottom)) - loY).coerceAtLeast(200).toDp() }
    val wide = with(d) { ((cutX ?: (root.width - edge)) - loX).coerceAtLeast(200).toDp() }
    androidx.compose.ui.window.Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val a by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, androidx.compose.animation.core.tween(130), label = "menu")
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier
                .graphicsLayer { alpha = a; scaleX = 0.92f + 0.08f * a; scaleY = 0.92f + 0.08f * a; transformOrigin = origin }
                .width(if (width < wide) width else wide).heightIn(max = maxH)
                .clip(shape).background(h.surface).border(1.dp, h.line, shape)
                .verticalScroll(scroll)
                .padding(vertical = 6.dp),
            content = content,
        )
    }
}

/** простое меню-список (⋮ у ролика, «Главы», «Скачать…») — у пальца, см. TapMenu */
@Composable
fun SheetMenu(title: String?, items: List<MenuItem>, onDismiss: () -> Unit, width: androidx.compose.ui.unit.Dp = 320.dp, header: (@Composable () -> Unit)? = null) {
    val h = hx
    TapMenu(onDismiss, width) {
        header?.invoke()
        if (title != null) Text(title, style = T.h2, color = h.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        items.forEach { it ->
            Row(
                Modifier.fillMaxWidth().clickable { onDismiss(); it.onClick() }.padding(horizontal = 18.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (it.icon != null) { Icon(it.icon, null, Modifier.size(20.dp), tint = if (it.danger) h.dangerInk else h.ink2); Spacer(Modifier.width(14.dp)) }
                // пояснение — второй строкой под названием: в узком меню рядом оно сжимало название в столбик по букве
                Column(Modifier.weight(1f)) {
                    Text(it.label, style = T.body.copy(fontSize = 15.sp), color = if (it.danger) h.dangerInk else h.ink)
                    if (it.hint != null) Text(it.hint, style = T.meta, color = h.faint, modifier = Modifier.padding(top = 2.dp))
                }
                if (it.checked == true) Icon(Lucide.Check, null, Modifier.padding(start = 8.dp).size(18.dp), tint = h.link)
            }
        }
    }
}

/** язык приложения: сейчас выбранный и список у пальца */
@Composable
fun LangPick(style: androidx.compose.ui.text.TextStyle = T.body) {
    val h = hx; val lang = com.hubme.player.data.Lang; val ctx = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }
    val now = lang.ALL.first { it.first == lang.code }.second
    // стрелка — ровно по краю того, что рядом; поле вокруг только для пальца
    Row(Modifier.offset(x = 10.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = tr("Язык")) { open = true }.heightIn(min = 40.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(now, style = style, color = h.ink2, maxLines = 1)
        Icon(Lucide.ChevronDown, null, Modifier.padding(start = 4.dp).size(16.dp), tint = h.ink2)
    }
    if (open) SheetMenu(tr("Язык"), listOf(MenuItem(tr("Как в системе"), checked = lang.choice.isEmpty()) { lang.pick(ctx, "") }) +
        lang.ALL.map { (c, n) -> MenuItem(n, checked = lang.choice == c) { lang.pick(ctx, c) } }, { open = false }, width = 220.dp)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = T.h2, color = hx.ink, modifier = Modifier.weight(1f))
        trailing?.invoke(this)
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(hx.lineSoft))

fun Modifier.pad(p: PaddingValues) = this.padding(p)
@Composable fun BoxScope.Center(content: @Composable () -> Unit) = Box(Modifier.align(Alignment.Center)) { content() }

/** «Наверх» — когда список пролистан далеко */
@Composable
fun ScrollTopButton(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (Tv.on) return // пультом наверх — «Назад» и вкладка; кнопка поверх карточек только ловит выбор
    val h = hx
    androidx.compose.animation.AnimatedVisibility(
        visible,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { -it },
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { -it },
        modifier = modifier,
    ) {
        Row(
            Modifier.shadow(8.dp, CircleShape).clip(CircleShape).background(h.segOn).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.ArrowUp, null, Modifier.size(16.dp), tint = h.ink)
            Spacer(Modifier.width(6.dp))
            Text(tr("Наверх"), style = T.label, color = h.ink)
        }
    }
}

/** к самому верху: издалека — сначала прыжок, потом плавно */
suspend fun androidx.compose.foundation.lazy.grid.LazyGridState.toTop() { if (firstVisibleItemIndex > 12) scrollToItem(6); animateScrollToItem(0) }
suspend fun androidx.compose.foundation.lazy.LazyListState.toTop() { if (firstVisibleItemIndex > 12) scrollToItem(6); animateScrollToItem(0) }

/** повторное нажатие вкладки — выполнить (прокрутить к верху) */
@Composable
fun OnTabRetap(action: suspend () -> Unit) {
    val start = remember { Ui.toTop }
    androidx.compose.runtime.LaunchedEffect(Ui.toTop) { if (Ui.toTop != start) action() }
}

/** «прыжок» значка по нажатию — «Нравится», «Смотреть позже», лайк комментария */
class Bounce(private val scope: CoroutineScope) {
    val scale = Animatable(1f)
    fun fire() {
        scope.launch { scale.animateTo(1.3f, androidx.compose.animation.core.tween(90)); scale.animateTo(1f, spring(dampingRatio = .42f, stiffness = 520f)) }
    }
}

@Composable
fun rememberBounce(): Bounce { val sc = rememberCoroutineScope(); return remember { Bounce(sc) } }

fun Modifier.bounce(b: Bounce) = graphicsLayer { scaleX = b.scale.value; scaleY = b.scale.value }
