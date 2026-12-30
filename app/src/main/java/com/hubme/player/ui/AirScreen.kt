package com.hubme.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import com.composables.icons.lucide.Car
import com.composables.icons.lucide.CassetteTape
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Clapperboard
import com.composables.icons.lucide.CookingPot
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Film
import com.composables.icons.lucide.FlaskConical
import com.composables.icons.lucide.Gamepad2
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Hammer
import com.composables.icons.lucide.Headphones
import com.composables.icons.lucide.Joystick
import com.composables.icons.lucide.Laugh
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Music
import com.composables.icons.lucide.Newspaper
import com.composables.icons.lucide.Plane
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.Radio
import com.composables.icons.lucide.RadioTower
import com.composables.icons.lucide.Rocket
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.SquarePlay
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.ThumbsUp
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.TreePine
import com.composables.icons.lucide.Trophy
import com.composables.icons.lucide.Tv
import com.composables.icons.lucide.Volume2
import com.hubme.player.Graph
import com.hubme.player.data.AirChannel
import com.hubme.player.data.AirList
import com.hubme.player.data.AirPlan
import com.hubme.player.data.Programme
import com.hubme.player.data.tr
import com.hubme.player.player.AirState
import com.hubme.player.player.OnAir
import kotlinx.coroutines.delay

// Телевизор на экране: вкладка со списком каналов, пульт под видео и номер канала поверх картинки. Логика — player/Air.kt.

/** одно поле состояния телевизора — как sel { … } у плеера */
@Composable
fun <T> airSel(key: Any? = null, pick: (AirState) -> T): T {
    val st = Graph.air.state.collectAsState()
    return remember(st, key) { derivedStateOf { pick(st.value) } }.value
}
/** часы: перерисовать раз в [ms], пока экран виден */
@Composable
private fun rememberNow(ms: Long = 15_000): Long {
    val life = LocalLifecycleOwner.current.lifecycle
    var t by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(life) { life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { while (true) { t = System.currentTimeMillis(); delay(ms) } } }
    return t
}

private fun iconOf(k: String?): ImageVector = when (k) {
    "star" -> Lucide.Star; "newspaper" -> Lucide.Newspaper; "globe" -> Lucide.Globe; "film" -> Lucide.Film; "flask" -> Lucide.FlaskConical; "rocket" -> Lucide.Rocket
    "cpu" -> Lucide.Cpu; "hammer" -> Lucide.Hammer; "car" -> Lucide.Car; "clapper" -> Lucide.Clapperboard; "music" -> Lucide.Music; "laugh" -> Lucide.Laugh
    "trophy" -> Lucide.Trophy; "plane" -> Lucide.Plane; "pot" -> Lucide.CookingPot; "game" -> Lucide.Gamepad2; "mic" -> Lucide.Mic; "moon" -> Lucide.Moon
    "tree" -> Lucide.TreePine; "joystick" -> Lucide.Joystick; "radio" -> Lucide.RadioTower; "cassette" -> Lucide.CassetteTape; else -> Lucide.Tv
}
/** значок канала: у телеканала — его собственный с YouTube, у сборного — рисунок */
@Composable
fun AirLogo(ch: AirChannel, size: Dp, dark: Boolean = false) {
    val h = hx
    var bad by remember(ch.logo) { mutableStateOf(false) }
    val drawn = ch.logo == null || bad
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * .26f)).background(if (dark) Color.White.copy(alpha = .15f) else if (drawn) h.accent.copy(alpha = .14f) else h.hover),
        contentAlignment = Alignment.Center,
    ) {
        if (drawn) Icon(iconOf(ch.icon), null, Modifier.size(size * .5f), tint = if (dark) Color.White else h.link)
        else AsyncImage(ch.logo, null, contentScale = ContentScale.Crop, onError = { bad = true }, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun Line(k: Float, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(hx.seg)) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(k.coerceIn(0f, 1f)).background(hx.accent))
}

/** строка канала: номер, значок, что идёт, сколько прошло и до скольки. Касание — включить, удержание — меню */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(ch: AirChannel, n: Int, on: Boolean, now: Long, onMenu: (AirChannel) -> Unit, onClick: () -> Unit) {
    val h = hx
    LaunchedEffect(ch.key, now / 600_000) { Graph.air.ensure(ch) }
    val pool = airSel(ch.key) { it.pools[ch.key] }
    val bad = airSel { it.bad }
    val err = airSel(ch.key) { it.errs[ch.key] }
    val p = remember(pool, bad, now) { Graph.air.now(ch, now) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).tvSpot("air-" + ch.key).clip(RoundedCornerShape(14.dp)).background(if (on) h.accent.copy(alpha = .13f) else Color.Transparent)
            .semantics { selected = on }
            .combinedClickable(interactionSource = null, indication = tvRing(14.dp), onLongClick = { onMenu(ch) }, onLongClickLabel = tr("Меню канала"), role = Role.Button, onClick = onClick)
            .padding(start = 6.dp, end = 12.dp).height(74.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$n", style = T.data.copy(fontSize = 13.sp), color = h.faint, maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(26.dp))
        Spacer(Modifier.width(10.dp))
        AirLogo(ch, 46.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(AirList.nameOf(ch), style = T.label, color = if (on) h.link else h.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (on) Icon(Lucide.Volume2, null, Modifier.padding(start = 6.dp).size(13.dp), tint = h.link)
                }
                if (p != null) Text(tr("до {0}", AirPlan.hm(p.end)), style = T.data.copy(fontSize = 11.5.sp), color = h.faint, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 10.dp))
            }
            // программа ещё грузится — место под название и полоску уже занято, строка не прыгает
            if (p == null && err == null) Box(Modifier.padding(top = 5.dp, bottom = 3.dp).height(13.dp).fillMaxWidth(.62f).clip(RoundedCornerShape(4.dp)).background(h.seg))
            else Text(p?.title ?: err!!, style = T.row, color = if (p != null) h.ink else h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            Line(if (p == null) 0f else (now - p.at).toFloat() / (p.end - p.at), Modifier.padding(top = 6.dp))
        }
    }
}
@Composable
private fun ChannelMenu(ch: AirChannel, onDismiss: () -> Unit) = SheetMenu(AirList.nameOf(ch), buildList {
    add(MenuItem(tr("Включить"), Lucide.Tv) { Graph.air.tune(ch.key); Ui.openWatch() })
    if (ch.authors.size == 1 && ch.authors[0].id.startsWith("UC")) add(MenuItem(tr("Открыть канал"), Lucide.SquarePlay) { Ui.channel(ch.authors[0].id) })
    if (ch.own) add(MenuItem(tr("Убрать из телевизора"), Lucide.Trash2, danger = true) { Graph.air.removeOwn(ch.key) })
    else add(MenuItem(tr("Спрятать канал"), Lucide.EyeOff) { Graph.air.setVisible(ch, false) })
}, onDismiss)

/** включено ли сейчас телевидение и какой канал */
@Composable
private fun onKey(): String? = sel { it.air?.ch?.key }
/** каналы, как они идут по номерам; меняются только со списком */
@Composable
private fun rememberChannels(): List<AirChannel> {
    val k = airSel { Triple(it.hidden, it.shown, it.own) }
    val lang = com.hubme.player.data.Lang.code
    val acct = Graph.account.state.collectAsState().value
    val some = Graph.repo.history.collectAsState().value.isNotEmpty()
    return remember(k, lang, acct.incognito, acct.loggedIn, some) { Graph.air.channels() }
}

/** вкладка «Телевизор»: каналы и что на них идёт */
@Composable
fun AirScreen() {
    val h = hx
    val l = rememberChannels()
    val now = rememberNow()
    val on = onKey()
    var group by rememberSaveable { mutableStateOf("") }
    var edit by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf<AirChannel?>(null) }
    val st = rememberLazyGridState()
    OnTabRetap { st.toTop() }
    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Телевизор"), extra = { IconBtn(Lucide.SlidersHorizontal, tr("Настроить каналы"), { edit = !edit }, active = edit) })
        if (edit) { androidx.activity.compose.BackHandler { edit = false }; EditChannels { edit = false }; return@Column }
        LazyVerticalGrid(GridCells.Adaptive(340.dp), Modifier.fillMaxSize(), st, contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "groups", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(tr("Все"), group.isEmpty()) { group = "" }
                    AirList.GROUPS.filter { g -> l.any { it.group == g } }.forEach { g -> Chip(AirList.groupName(g), group == g) { group = if (group == g) "" else g } }
                }
            }
            val shown = l.withIndex().filter { group.isEmpty() || it.value.group == group }
            items(shown, key = { it.value.key }, contentType = { "ch" }) { (i, c) ->
                ChannelRow(c, i + 1, c.key == on, now, { menu = it }) { if (c.key != on) Graph.air.tune(c.key); Ui.openWatch() }
            }
        }
    }
    menu?.let { ChannelMenu(it) { menu = null } }
}

/** какие каналы показывать; спрятанные при переключении пропускаются */
@Composable
private fun EditChannels(onDone: () -> Unit) {
    val h = hx
    val st = Graph.air.state.collectAsState().value
    val l = remember(st.own) { Graph.air.every().filter { it.key != "mine" || Graph.air.visible(it, st.copy(hidden = emptySet())) } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Спрятанные каналы пропускаются. Свой канал: откройте автора и нажмите «В телевизор»."), style = T.meta, color = h.ink2, modifier = Modifier.weight(1f).padding(end = 12.dp))
            Btn(tr("Готово"), onDone, kind = BtnKind.Primary, small = true)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            items(l, key = { it.key }) { c ->
                val on = Graph.air.visible(c, st)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Switch) { Graph.air.setVisible(c, !on) }
                        .semantics { selected = on }.padding(start = 8.dp, end = 4.dp).heightIn(min = 56.dp).graphicsLayer { alpha = if (on) 1f else .5f },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AirLogo(c, 36.dp)
                    Text(AirList.nameOf(c), style = T.row, color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                    if (c.own) IconBtn(Lucide.Trash2, tr("Убрать из телевизора"), { Graph.air.removeOwn(c.key) })
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(if (on) Lucide.Eye else Lucide.EyeOff, if (on) tr("Показан") else tr("Спрятан"), Modifier.size(20.dp), tint = if (on) h.link else h.ink2) }
                }
            }
        }
    }
}

/** под видео: канал, передача, кнопки, а ниже — каналы или программа включённого */
@Composable
fun AirPanel() {
    var tab by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        AirHead()
        Segmented(listOf(false to tr("Каналы"), true to tr("Программа")), tab, { tab = it }, Modifier.padding(horizontal = 12.dp).padding(top = 10.dp, bottom = 6.dp).fillMaxWidth(), fill = true)
        Box(Modifier.weight(1f)) { if (tab) AirDay() else AirChannels() }
    }
}
/** широкий экран: слева под видео — передача и программа (каналы — справа) */
@Composable
fun AirSide(modifier: Modifier = Modifier) {
    val now = rememberNow()
    val d = todays()
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 24.dp)) { item(key = "head") { AirHead() }; item(key = "day-h") { SectionTitle(tr("Программа"), Modifier.padding(top = 8.dp)) }; day(now, d) }
}
@Composable
private fun todays(): Pair<OnAir?, List<Programme>> {
    val a = sel { it.air }
    val now = rememberNow(60_000)
    val pool = airSel(a?.ch?.key) { it.pools[a?.ch?.key] }
    val bad = airSel { it.bad }
    return a to remember(a?.ch?.key, pool, bad, now, a?.p?.at) {
        if (a == null) emptyList() else Graph.air.guide(a.ch, now, maxOf(AirPlan.blockAt(com.hubme.player.data.AirMode.mix, now).to, now + 8 * 3600_000L))
    }
}
@Composable
private fun AirDay() { val now = rememberNow(); val d = todays(); LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) { day(now, d) } }

private fun LazyListScope.day(now: Long, d: Pair<OnAir?, List<Programme>>) {
    val a = d.first ?: return
    items(d.second, key = { "p" + it.at }, contentType = { "p" }) { p ->
        val h = hx
        val on = a.p.at == p.at && a.p.id == p.id
        val live = p.at <= now && now < p.end
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).background(if (on) h.accent.copy(alpha = .13f) else Color.Transparent)
                .clickable(role = Role.Button, interactionSource = null, indication = tvRing(12.dp)) { Graph.air.watch(a.ch, p) }.semantics { selected = on }.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(AirPlan.hm(p.at), style = T.data.copy(fontSize = 13.sp), color = if (live) h.link else h.faint, maxLines = 1, softWrap = false, modifier = Modifier.width(52.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, style = T.row, color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(p.by.takeIf { it != a.ch.name && it.isNotEmpty() }, com.hubme.player.data.Fmt.clock(p.dur.toDouble())).joinToString(" · "), style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** каналы под видео или справа от него; включённый — на экране */
@Composable
fun AirChannels() {
    val l = rememberChannels()
    val now = rememberNow()
    val on = onKey()
    var menu by remember { mutableStateOf<AirChannel?>(null) }
    val st = rememberLazyListState()
    val i = l.indexOfFirst { it.key == on }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(i) {
        if (i < 0) return@LaunchedEffect
        if (first) { first = false; st.scrollToItem((i - 1).coerceAtLeast(0)); return@LaunchedEffect }
        // переключали не касанием строки — список едет за каналом; строка и так на виду — стоит на месте
        val v = st.layoutInfo.visibleItemsInfo.filter { it.offset >= 0 && it.offset + it.size <= st.layoutInfo.viewportEndOffset }
        if (v.none { it.index == i }) st.animateScrollToItem((i - 1).coerceAtLeast(0))
    }
    LazyColumn(Modifier.fillMaxSize(), state = st, contentPadding = PaddingValues(bottom = 24.dp)) {
        items(l, key = { it.key }, contentType = { "ch" }) { c -> ChannelRow(c, l.indexOf(c) + 1, c.key == on, now, { menu = it }) { if (c.key != on) Graph.air.tune(c.key) } }
    }
    menu?.let { ChannelMenu(it) { menu = null } }
}

/** какой канал, что идёт и кнопки. Места под название — всегда на две строки: при переключении ничего не прыгает */
@Composable
private fun AirHead() {
    val h = hx
    val a = sel { it.air } ?: return
    val ctx = LocalContext.current
    val e = Graph.engine
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AirLogo(a.ch, 44.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(AirList.nameOf(a.ch), style = T.title, color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("Канал {0}", a.n), style = T.meta, color = h.faint, maxLines = 1)
            }
            IconBtn(Lucide.ChevronUp, tr("Предыдущий канал"), { Graph.air.zap(-1) }, filled = true, iconSize = 24.dp)
            Spacer(Modifier.width(8.dp))
            IconBtn(Lucide.ChevronDown, tr("Следующий канал"), { Graph.air.zap(1) }, filled = true, iconSize = 24.dp)
        }
        Text(a.p.title.ifBlank { tr("Загружаю…") }, style = T.h2, color = h.ink, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        Text(
            if (a.p.dur > 0) listOfNotNull("${AirPlan.hm(a.p.at)} – ${AirPlan.hm(a.p.end)}", a.p.by.takeIf { it.isNotEmpty() && it != a.ch.name }).joinToString(" · ") else "",
            style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
        )
    }
    val sleep = sel { it.sleepAt != null || it.sleepEnd }
    val audio = sel { it.audioOnly }
    val like = Graph.repo.vstate.collectAsState().value[a.p.id]?.like == "LIKE"
    val page = Graph.repo.page.collectAsState().value?.takeIf { it.id == a.p.id }
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(Lucide.ThumbsUp, page?.likes ?: tr("Нравится"), like, bg = true, minW = 96.dp, label = tr("Нравится")) { if (a.p.id.isNotEmpty()) Graph.repo.rate(a.p.id, "like") }
        Pill(Lucide.RotateCcw, tr("Сначала"), false, bg = true) { Graph.air.restart() }
        Pill(Lucide.Moon, tr("Таймер сна"), sleep, bg = true) { menu = true }
        Pill(Lucide.Headphones, tr("Только звук"), audio, bg = true) { e.setAudioOnly(!audio) }
        Pill(Lucide.SquarePlay, tr("Открыть ролик"), false, bg = true) { Graph.air.openVideo() }
        Pill(Lucide.Share2, tr("Поделиться"), false, bg = true) { e.state.value.track?.takeIf { it.id.isNotEmpty() }?.let { share(ctx, it) } }
        Pill(Lucide.Power, tr("Выключить"), false, bg = true) { e.close() }
    }
    if (menu) {
        val end = sel { it.sleepEnd }
        SheetMenu(tr("Таймер сна"), listOf(15, 30, 45, 60, 90).map { m -> MenuItem(tr("{0} мин", m)) { e.setSleep(m) } } +
            MenuItem(tr("Когда закончится передача"), checked = end) { e.setSleep(-1) } + (if (sleep) listOf(MenuItem(tr("Выключить таймер")) { e.setSleep(0) }) else emptyList()), { menu = false })
    }
}

/**
 * Поверх картинки. Телевизор только включается — спокойная заставка канала; переключают — прежняя картинка темнее, пока её
 * не сменит новая: чёрного и серого экрана нет. Номер и название — на время переключения и ещё несколько секунд.
 */
@Composable
fun AirCurtain(a: OnAir, failed: Boolean, logo: Boolean, big: Boolean) {
    val tuning = airSel { it.tuning }
    val picture = airSel { it.picture }
    val dim by animateFloatAsState(if (tuning && picture) .5f else 0f, tween(260), label = "dim")
    if (dim > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim }.background(Color.Black))
    AnimatedVisibility(!picture && !failed, enter = fadeIn(tween(0)), exit = fadeOut(tween(450)), modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1B1D24), Color.Black))), contentAlignment = Alignment.Center) { if (logo) AirLogo(a.ch, if (big) 84.dp else 56.dp, dark = true) }
    }
}
/** номер и название канала */
@Composable
fun BoxScope.AirBadge(a: OnAir, failed: Boolean, big: Boolean, low: Dp) {
    val tuning = airSel { it.tuning }
    val zapAt = airSel { it.zapAt }
    val digits = airSel { it.digits }
    // отсчёт — от переключения, а не от появления на экране: кнопки спрятались — номер второй раз не всплывает
    fun left() = zapAt + 3500 - System.currentTimeMillis()
    var fresh by remember { mutableStateOf(left() > 0) }
    LaunchedEffect(zapAt) { fresh = left() > 0; delay(left().coerceAtLeast(0)); fresh = false }
    AnimatedVisibility((tuning || fresh || digits.isNotEmpty()) && !failed, enter = fadeIn(tween(120)), exit = fadeOut(tween(300)), modifier = Modifier.align(Alignment.BottomStart).padding(start = if (big) 28.dp else 14.dp, bottom = low)) {
        val sh = Shadow(Color.Black.copy(alpha = .85f), blurRadius = 14f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (digits.isNotEmpty()) "$digits–" else "${a.n}", style = T.data.copy(fontSize = if (big) 52.sp else 34.sp, lineHeight = if (big) 58.sp else 40.sp, shadow = sh), color = Color.White)
            if (digits.isEmpty()) Column(Modifier.padding(start = if (big) 18.dp else 12.dp, end = 14.dp)) {
                Text(AirList.nameOf(a.ch), style = T.title.copy(fontSize = if (big) 20.sp else 16.sp, shadow = sh), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (big && a.p.title.isNotEmpty()) Text(a.p.title, style = T.body.copy(shadow = sh), color = Color.White.copy(alpha = .85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** отстали от эфира или ушли вперёд — кнопка возврата; смотрите вместе со всеми — ничего лишнего на экране */
@Composable
fun ToAir(a: OnAir, modifier: Modifier = Modifier, ink: Color = Color.White, bg: Color = Color.White.copy(alpha = .18f)) {
    val (pos, _, _) = rememberPos()
    val now = rememberNow(5000)
    val picture = airSel { it.picture && !it.tuning }
    Box(modifier) {
        if (picture && Graph.air.offAir(a, pos, now)) Row(
            Modifier.height(40.dp).clip(CircleShape).clickable { Graph.air.goLive() }.padding(vertical = 5.dp).clip(CircleShape).background(bg).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { Icon(Lucide.Radio, null, Modifier.size(14.dp), tint = ink); Text(tr("К эфиру"), style = T.label, color = ink, maxLines = 1, modifier = Modifier.padding(start = 7.dp)) }
    }
}
