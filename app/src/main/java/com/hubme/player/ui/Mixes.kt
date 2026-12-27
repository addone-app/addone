package com.hubme.player.ui

import com.composables.icons.lucide.Play
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.hubme.player.Graph
import com.hubme.player.data.Mix
import com.hubme.player.data.Taste
import com.hubme.player.data.Track
import kotlinx.coroutines.delay
import java.util.Calendar
import com.hubme.player.data.tr

/** отступ слева и справа на «Главной»: на узком экране карточки во всю ширину, текст у них с 12 dp — всё по этой линии */
val LocalSide = androidx.compose.runtime.compositionLocalOf { 16.dp }

/** час сейчас — меняется раз в минуту, чтобы «сейчас самое время» само переключалось */
@Composable
fun rememberHour(): Int {
    var h by remember { mutableStateOf(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) } }
    return h
}

/** «12–15, 18–21», «22–3» — часы подборки коротко */
fun hoursLabel(hours: List<Int>): String {
    if (hours.isEmpty()) return tr("в любое время")
    if (hours.size == 24) return tr("весь день")
    val set = hours.toSet()
    val starts = (0..23).filter { it in set && (it + 23) % 24 !in set }
    return starts.joinToString(", ") { s -> var e = s; while ((e + 1) % 24 in set && (e + 1) % 24 != s) e = (e + 1) % 24; "$s–${(e + 1) % 24}" }
}

/**
 * Темы YouTube над «Главной» (со входом): «Музыка», «Игры», «Новости»… Подборки стояли в этом же ряду до 1.18 —
 * теперь они в «Библиотеке».
 */
@Composable
fun TopicChips(topics: List<Pair<String, String>>) {
    if (topics.isEmpty() && Ui.topic == null) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = LocalSide.current, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Chip(tr("Для вас"), Ui.topic == null) { Ui.topic = null }
        topics.forEach { (title, tok) -> Chip(title, Ui.topic?.second == tok) { Ui.topic = title to tok; Graph.repo.openTopic(tok) } }
    }
}

/** все подборки («Библиотека» → «Подборки»): касание — ролики, справа — настройка, внизу — новая */
@Composable
fun MixesScreen() {
    val h = hx
    val mixes by Graph.repo.mixes.collectAsState()
    val hour = rememberHour()
    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Подборки"), back = true)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Text(tr("Ролики под время суток: новости утром, шоу к еде, спокойное на ночь."), style = T.meta.copy(fontSize = 13.sp), color = h.ink2, modifier = Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp))
            }
            items(mixes, key = { it.id }) { m ->
                val now = hour in m.hours
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().card(h).clickable { Ui.go(Screen.Mix(m.id)) }.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(m.title, style = T.row, color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (now) { Box(Modifier.size(6.dp).clip(CircleShape).background(h.accent)); Spacer(Modifier.width(6.dp)) }
                            Text(mixParts(m, now).joinToString(" · "), style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconBtn(Lucide.SlidersHorizontal, tr("Настроить «{0}»", m.title), { Ui.editMix = m.id })
                }
            }
            item {
                Btn(tr("Новая подборка"), { Ui.editMix = Graph.repo.addMix(tr("Новая подборка")).id }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), icon = Lucide.Plus, small = true)
            }
        }
    }
}

/** одна подборка: ролики, «Играть подряд», «Настроить» */
@Composable
fun MixScreen(id: String) {
    val mixes by Graph.repo.mixes.collectAsState()
    val m = mixes.firstOrNull { it.id == id }
    // удалили из настройки — экран закрывается сам
    LaunchedEffect(m == null) { if (m == null) Ui.stack.remove(Screen.Mix(id)) }
    Column(Modifier.fillMaxSize()) {
        TopBar(m?.title.orEmpty(), back = true)
        CompositionLocalProvider(LocalSide provides 16.dp) { if (m != null) Box(Modifier.weight(1f)) { MixFeed(m) } }
    }
}

/** из чего собрана подборка: часы, слова, каналы */
private fun mixParts(m: Mix, now: Boolean = false): List<String> = buildList {
    add(if (now) tr("сейчас самое время") else hoursLabel(m.hours))
    if (m.queries.isNotEmpty()) add(m.queries.joinToString(", "))
    if (m.channels.isNotEmpty()) add(m.channels.joinToString(", ") { it.name ?: tr("канал") })
    if (m.fresh) add(tr("только свежее"))
}

/** лента темы YouTube */
@Composable
fun TopicFeed(token: String) {
    val st by Graph.repo.topic.collectAsState()
    val f = st?.takeIf { it.first == token }?.second
    LaunchedEffect(token) { Graph.repo.openTopic(token) }
    val watched = sel { it.watched }
    val hist by Graph.repo.histIds.collectAsState()
    val cur = sel { it.track?.id }
    val items = remember(f?.items, watched, hist, cur) { f?.items.orEmpty().filter { !Graph.repo.seen(it, watched, hist, cur) } }
    when {
        f == null || (f.loading && items.isEmpty()) -> Box(Modifier.padding(horizontal = 16.dp)) { CardSkeleton(3) }
        f.err != null && items.isEmpty() -> Empty(f.err, null, tr("Повторить"), { Graph.repo.openTopic(token) })
        items.isEmpty() -> Empty(tr("Здесь всё уже посмотрено"))
        else -> VideoGrid(items, f.loading, f.next != null, { Graph.repo.moreTopic() })
    }
}

/** полка «сейчас самое время» над «Для вас» (только если у подборки включено «Предлагать»), под ней — заголовок «Для вас» */
fun LazyGridScope.mixShelf(m: Mix, local: Boolean) {
    item(span = { GridItemSpan(maxLineSpan) }, key = "shelf-${m.id}") { MixShelf(m) }
    item(span = { GridItemSpan(maxLineSpan) }, key = "shelf-after") { SectionHead(tr("Для вас"), if (local) tr("похожее на то, что вы смотрели") else null, null) }
}

@Composable
private fun SectionHead(title: String, sub: String?, onAll: (() -> Unit)?) {
    val h = hx
    Row(Modifier.fillMaxWidth().height(48.dp).padding(start = LocalSide.current, end = (LocalSide.current - 8.dp).coerceAtLeast(0.dp)), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.h2, color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onAll != null) Text(tr("Все"), style = T.label, color = h.link, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAll).padding(horizontal = 8.dp, vertical = 10.dp))
    }
}

@Composable
private fun MixShelf(m: Mix) {
    val h = hx
    val side = LocalSide.current
    val feeds by Graph.repo.mixFeeds.collectAsState()
    val f = feeds[m.id]
    LaunchedEffect(m.id) { Graph.repo.loadMix(m.id) }
    val watched = sel { it.watched }
    val hist by Graph.repo.histIds.collectAsState()
    val cur = sel { it.track?.id }
    val items = remember(f?.items, watched, hist, cur) { f?.items.orEmpty().filter { !Graph.repo.seen(it, watched, hist, cur) }.take(10) }
    Column(Modifier.fillMaxWidth()) {
        SectionHead(m.title, tr("сейчас самое время · {0}", hoursLabel(m.hours))) { Ui.go(Screen.Mix(m.id)) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val w = if (maxWidth < 600.dp) maxWidth * 0.8f else 300.dp
            // высота полки постоянная — лента под ней не прыгает, пока полка грузится
            val rowH = w * 9f / 16f + 68.dp
            if (items.isEmpty()) Row(Modifier.height(rowH).padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { Box(Modifier.width(w).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(h.hover)) }
            } else LazyRow(Modifier.height(rowH), contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(items, key = { it.id }) { t -> VideoCard(t, { Ui.play(t) }, { Ui.menu = MenuReq(t) }, Modifier.width(w), onChannel = t.channelId?.let { { Ui.channel(it) } }) }
            }
        }
    }
}

/** подборка во всю ленту: сверху — из чего собрана и «Настроить» */
@Composable
fun MixFeed(m: Mix) {
    val feeds by Graph.repo.mixFeeds.collectAsState()
    val f = feeds[m.id]
    // после правки подборки — пересобрать, но не на каждую букву
    LaunchedEffect(m) { delay(if (f == null) 0 else 700); Graph.repo.loadMix(m.id) }
    val watched = sel { it.watched }
    val hist by Graph.repo.histIds.collectAsState()
    val cur = sel { it.track?.id }
    val items = remember(f?.items, watched, hist, cur) { f?.items.orEmpty().filter { !Graph.repo.seen(it, watched, hist, cur) } }
    PullBox(isRefreshing = f?.loading == true && items.isNotEmpty(), onRefresh = { Graph.repo.loadMix(m.id, force = true) }, modifier = Modifier.fillMaxSize()) {
        when {
            f == null || (f.loading && items.isEmpty()) -> Column { MixAbout(m); Box(Modifier.padding(horizontal = 16.dp)) { CardSkeleton(3) } }
            f.err != null && items.isEmpty() -> Column { MixAbout(m); Empty(f.err, tr("Добавьте слова для поиска или каналы: ⋮ у ролика → «В подборку»."), tr("Настроить"), { Ui.editMix = m.id }) }
            items.isEmpty() -> Column { MixAbout(m); Empty(tr("Здесь всё уже посмотрено"), null, tr("Собрать заново"), { Graph.repo.loadMix(m.id, force = true) }) }
            else -> VideoGrid(items, f.loading, false, {}, header = { item(span = { GridItemSpan(maxLineSpan) }, key = "about") { MixAbout(m, items.filter { !it.live }.take(15)) } })
        }
    }
}

@Composable
private fun MixAbout(m: Mix, play: List<com.hubme.player.data.Track> = emptyList()) {
    val h = hx
    Row(Modifier.fillMaxWidth().padding(start = LocalSide.current, end = (LocalSide.current - 6.dp).coerceAtLeast(0.dp), top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(mixParts(m).joinToString(" · "), style = T.meta.copy(fontSize = 13.sp), color = h.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(tr("и что вы сами смотрите в эти часы"), style = T.meta, color = h.faint, maxLines = 2)
        }
        // вся подборка подряд — для новостей и под еду; до 1.18 каждый ролик ставили в очередь по одному
        if (play.isNotEmpty()) Btn(tr("Играть подряд"), { Graph.engine.add(play, "play"); Ui.openWatch() }, Modifier.padding(start = 8.dp), icon = Lucide.Play, small = true)
        Btn(tr("Настроить"), { Ui.editMix = m.id }, Modifier.padding(start = 8.dp), icon = Lucide.SlidersHorizontal, small = true)
    }
}

/** настройка подборки: название, часы, слова для поиска, каналы, «только свежее»; сохраняется сразу */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MixEditor(id: String) {
    val h = hx
    val repo = Graph.repo
    val mixes by repo.mixes.collectAsState()
    val m = mixes.firstOrNull { it.id == id }
    if (m == null) { LaunchedEffect(Unit) { Ui.editMix = null }; return }
    var title by remember(id) { mutableStateOf(m.title) }
    var word by remember(id) { mutableStateOf("") }
    var confirm by remember(id) { mutableStateOf(false) }
    fun close() { if (title.isNotBlank() && title != m.title) repo.updateMix(m.copy(title = title.trim()), reload = false)
        // «+ Подборка» и сразу «Назад» — пустую не оставляем
        else if (m.title == tr("Новая подборка") && m.queries.isEmpty() && m.channels.isEmpty()) repo.deleteMix(m.id)
        Ui.editMix = null }
    ModalBottomSheet(onDismissRequest = { close() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = h.surface, dragHandle = {
        Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(h.line))
    }) {
        Column(Modifier.navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Field(title, { title = it }, tr("Название подборки"), big = true)
            Head(tr("Часы подборки — по ним она учится, что вы смотрите в это время"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(tr("Утро") to (6..10).toList(), tr("Обед") to (12..14).toList(), tr("Вечер") to (18..21).toList(), tr("Ночь") to listOf(22, 23, 0, 1, 2), tr("Любое время") to emptyList()).forEach { (label, hs) ->
                    Chip(label, m.hours.sorted() == hs.sorted()) { repo.updateMix(m.copy(hours = hs)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (0..23).forEach { hr ->
                    val on = hr in m.hours
                    Box(
                        Modifier.size(38.dp, 32.dp).clip(RoundedCornerShape(7.dp)).background(if (on) h.accent else h.seg)
                            .clickable { repo.updateMix(m.copy(hours = if (on) m.hours - hr else (m.hours + hr).sorted())) },
                        contentAlignment = Alignment.Center,
                    ) { Text("$hr", style = T.data.copy(fontSize = 12.sp), color = if (on) h.onAccent else h.ink2) }
                }
            }
            Text(hoursLabel(m.hours), style = T.meta, color = h.faint, modifier = Modifier.padding(top = 6.dp))
            if (m.hours.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 10.dp).clickable { repo.updateMix(m.copy(suggest = !m.suggest), reload = false) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Предлагать в эти часы"), style = T.body, color = h.ink)
                    Text(tr("полкой над «Для вас» на «Главной»"), style = T.meta, color = h.faint)
                }
                Switch(checked = m.suggest, onCheckedChange = if (Tv.on) null else ({ repo.updateMix(m.copy(suggest = it), reload = false) }), colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
            }

            Head(tr("Что искать — шоу, темы"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                m.queries.forEach { q ->
                    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(h.seg).clickable { repo.updateMix(m.copy(queries = m.queries - q)) }.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(q, style = T.label, color = h.ink)
                        Spacer(Modifier.width(6.dp))
                        Icon(Lucide.X, tr("Убрать"), Modifier.size(13.dp), tint = h.faint)
                    }
                }
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Field(word, { word = it }, tr("Слово или название шоу"), onDone = { if (word.isNotBlank()) { repo.updateMix(m.copy(queries = (m.queries + word.trim()).distinct())); word = "" } }) }
                Btn(tr("Добавить"), { repo.updateMix(m.copy(queries = (m.queries + word.trim()).distinct())); word = "" }, Modifier.padding(start = 8.dp), enabled = word.isNotBlank(), small = true)
            }

            Head(tr("Каналы"))
            if (m.channels.isEmpty()) Text(tr("Добавить канал: ⋮ у любого его ролика → «В подборку»."), style = T.meta.copy(fontSize = 13.sp), color = h.ink2)
            m.channels.forEach { c ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.avatar, c.name, 30.dp)
                    Text(c.name ?: tr("Канал"), style = T.body, color = h.ink, modifier = Modifier.weight(1f).padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconBtn(Lucide.X, tr("Убрать канал"), { repo.updateMix(m.copy(channels = m.channels.filter { it.id != c.id })) }, size = 36.dp, iconSize = 16.dp)
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 14.dp).clickable { repo.updateMix(m.copy(fresh = !m.fresh)) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Только свежее"), style = T.body, color = h.ink)
                    Text(tr("за сутки-двое — для новостей"), style = T.meta, color = h.faint)
                }
                Switch(checked = m.fresh, onCheckedChange = if (Tv.on) null else ({ repo.updateMix(m.copy(fresh = it)) }), colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
            }
            Text(tr("Подборка учится сама: каналы, которые вы досматриваете в эти часы, попадают в неё без настройки."), style = T.meta, color = h.faint, modifier = Modifier.padding(top = 12.dp))
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(if (confirm) tr("Точно удалить") else tr("Удалить подборку"), {
                    if (!confirm) confirm = true else { repo.deleteMix(m.id); Ui.editMix = null }
                }, kind = if (confirm) BtnKind.Danger else BtnKind.Ghost, icon = Lucide.Trash2, small = true)
                Spacer(Modifier.weight(1f))
                Btn(tr("Готово"), { close() }, kind = BtnKind.Primary, small = true)
            }
        }
    }
}

@Composable
private fun Head(t: String) = Text(t, style = T.label, color = hx.ink2, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String, big: Boolean = false, onDone: (() -> Unit)? = null) {
    val h = hx
    val tv = rememberTvField()
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(h.field).then(tv.box()).padding(horizontal = 12.dp, vertical = if (big) 12.dp else 10.dp)) {
        val style = if (big) T.title.copy(fontSize = 17.sp) else T.body
        if (value.isEmpty()) Text(hint, style = style, color = h.placeholder)
        BasicTextField(
            value, onChange, singleLine = true, textStyle = style.copy(color = h.ink), cursorBrush = SolidColor(h.accent), modifier = Modifier.fillMaxWidth().then(tv.text()),
            keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        )
    }
}

/** ⋮ у ролика → «В подборку»: подборки с галочкой там, где канал уже есть, и «Новая подборка» */
@Composable
fun MixPicker(t: Track) {
    val mixes by Graph.repo.mixes.collectAsState()
    val ch = t.channelId
    val items = mixes.map { m -> MenuItem(m.title, checked = m.channels.any { it.id == ch }, hint = hoursLabel(m.hours)) { Graph.repo.toggleMixChannel(m.id, t) } } +
        MenuItem(tr("Новая подборка"), Lucide.Plus) { val m = Graph.repo.addMix(t.channel ?: tr("Подборка")); Graph.repo.toggleMixChannel(m.id, t); Ui.editMix = m.id }
    SheetMenu(tr("«{0}» — в подборку", t.channel ?: tr("Канал")), items, { Ui.mixFor = null })
}
