package com.hubme.player.ui

import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Sparkles
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.History
import com.composables.icons.lucide.LogIn
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.VenetianMask
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.ThumbsUp
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.composables.icons.lucide.ListVideo
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Shuffle
import com.hubme.player.BuildConfig
import com.hubme.player.Graph
import com.hubme.player.data.FeedKey
import com.hubme.player.data.Track
import com.hubme.player.data.YtDlp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.hubme.player.data.tr

/** шапка: знак приложения, поиск, вход/аккаунт */
@Composable
fun TopBar(title: String? = null, back: Boolean = false, extra: (@Composable () -> Unit)? = null) {
    val h = hx
    val ctx = LocalContext.current
    val acct by Graph.account.state.collectAsState()
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(start = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // знак — один на экране: на широком он уже в боковом меню, на узком — только на главной
        val wide = LocalWide.current
        if (back) IconBtn(Lucide.ArrowLeft, tr("Назад"), { Ui.back() })
        else if (title == null && !wide) Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark(Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text("aDDone", style = T.title.copy(fontSize = 18.sp), color = h.ink)
        }
        val t = title ?: if (wide) tr("Главная") else null
        if (t != null) Text(t, style = T.title.copy(fontSize = 18.sp), color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = if (back) 4.dp else 10.dp))
        else Spacer(Modifier.weight(1f))
        // колокольчик YouTube (со входом): точка — есть непрочитанное
        if (acct.loggedIn) {
            val notifs by Graph.repo.notifs.collectAsState()
            Box {
                IconBtn(com.composables.icons.lucide.Lucide.Bell, tr("Уведомления"), { Ui.go(Screen.Notifications) })
                if (notifs.any { !it.read }) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(8.dp).clip(CircleShape).background(h.accent))
            }
        }
        IconBtn(Lucide.Search, tr("Поиск"), { Graph.repo.clearSearch(); Ui.go(Screen.Search) }) // чистое поле, а не прошлый запрос
        extra?.invoke()
        when {
            acct.incognito -> IconBtn(Lucide.VenetianMask, tr("Инкогнито"), { Ui.go(Screen.Library) }, active = true)
            acct.loggedIn -> Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = tr("Библиотека")) { Ui.go(Screen.Library) }, contentAlignment = Alignment.Center) { Avatar(acct.info?.avatar, acct.info?.name, 30.dp) }
            // не вошли — сразу вход: раньше значок вёл в «Библиотеку», а в самой «Библиотеке» не делал ничего
            else -> IconBtn(Lucide.LogIn, tr("Войти"), { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) })
        }
    }
}

/** сетка карточек: на внешнем экране — одна колонка во всю ширину, на внутреннем — две-три (до 1.18 раскрытый вертикально Fold
 *  показывал одну: ширина за вычетом бокового меню — 589–606 dp, а две колонки требовали 646) */
@Composable
fun VideoGrid(items: List<Track>, loading: Boolean, hasMore: Boolean, onMore: () -> Unit, header: (LazyGridScope.() -> Unit)? = null, bottomPad: Int = 96) {
    val st = rememberLazyGridState()
    val atEnd by remember { derivedStateOf { st.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= st.layoutInfo.totalItemsCount - 4 } == true } }
    LaunchedEffect(atEnd, hasMore, items.size) { if (atEnd && hasMore && !loading) onMore() }
    val scope = rememberCoroutineScope()
    val far by remember { derivedStateOf { st.firstVisibleItemIndex > 4 } }
    OnTabRetap { st.toTop() }
    BoxWithConstraints {
        val narrow = !LocalWide.current
        // поля сетки уже отступили от края — заголовки и карусели внутри неё ровно по карточкам
        androidx.compose.runtime.CompositionLocalProvider(LocalSide provides if (narrow) 16.dp else 0.dp) { LazyVerticalGrid(
            columns = if (narrow) GridCells.Fixed(1) else GridCells.Adaptive(250.dp), state = st,
            contentPadding = PaddingValues(start = if (narrow) 0.dp else 16.dp, end = if (narrow) 0.dp else 16.dp, bottom = bottomPad.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(if (narrow) 16.dp else 22.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            header?.invoke(this)
            items(items, key = { it.id }) { t ->
                VideoCard(t, { Ui.play(t) }, { Ui.menu = MenuReq(t) }, onChannel = t.channelId?.let { { Ui.channel(it) } }, edge = narrow)
            }
            if (loading && items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Spinner() } }
        } }
        ScrollTopButton(far, { scope.launch { st.toTop() } }, Modifier.align(Alignment.TopCenter).padding(top = 10.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(key: FeedKey) {
    val feeds by Graph.repo.feeds.collectAsState()
    val acct by Graph.account.state.collectAsState()
    val f = feeds[key]
    LaunchedEffect(key, acct.loggedIn) { Graph.repo.loadFeed(key) }
    val watched = sel { it.watched }
    // досмотренное из рекомендаций уходит; в подписках — с полной полоской на обложке
    // уже смотренное (история аккаунта, начатое где угодно) из рекомендаций уходит;
    // в подписках — остаётся, с полоской на обложке. Играющий — до смены
    val hist by Graph.repo.histIds.collectAsState()
    val cur = sel { it.track?.id }
    val items = remember(f?.items, watched, key, hist, cur) { if (key == FeedKey.Rec) f?.items.orEmpty().filter { !Graph.repo.seen(it, watched, hist, cur) } else f?.items.orEmpty() }
    // предзагрузка двух верхних (на Wi-Fi), когда лента постояла 3 с
    LaunchedEffect(items.take(2).map { it.id }) { if (items.isNotEmpty()) { delay(3000); Graph.engine.prefetchRecs(items) } }
    val channels by Graph.repo.channels.collectAsState()
    LaunchedEffect(key, acct.loggedIn) { if (key == FeedKey.Subs && acct.loggedIn) Graph.repo.loadChannels() }
    val mixes by Graph.repo.mixes.collectAsState()
    val hour = rememberHour()
    BoxWithConstraints(Modifier.fillMaxSize()) {
    androidx.compose.runtime.CompositionLocalProvider(LocalSide provides 16.dp) {
    Column(Modifier.fillMaxSize()) {
        TopBar(if (key == FeedKey.Rec) null else key.label)
        if (key == FeedKey.Rec) UpdateCard(true, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
        if (key == FeedKey.Rec && acct.incognito) {
            Empty(tr("Инкогнито"), tr("Лента не подбирается и ничего не запоминается. Ищите ролики — или выйдите из инкогнито в «Библиотеке»."), tr("Найти ролик"), { Ui.go(Screen.Search) })
            return@Column
        }
        if (key == FeedKey.Rec) TopicChips(f?.chips.orEmpty())
        val topic = if (key == FeedKey.Rec) Ui.topic else null
        if (topic != null) { Box(Modifier.weight(1f)) { TopicFeed(topic.second) }; return@Column }
        // «Подписки» одного автора: касание по аватару в ряду каналов
        val subsCh = if (key == FeedKey.Subs) Ui.subsCh else null
        if (subsCh != null) { Box(Modifier.weight(1f)) { SubsChannelFeed(subsCh, channels.items) }; return@Column }
        // подборка, чьё время сейчас, — полкой над «Для вас»
        val nowMix = if (key == FeedKey.Rec) com.hubme.player.data.Taste.current(mixes, hour) else null
        PullToRefreshBox(isRefreshing = f?.loading == true && items.isNotEmpty(), onRefresh = { Graph.repo.loadFeed(key, force = true); nowMix?.let { Graph.repo.loadMix(it.id, force = true) } }, modifier = Modifier.weight(1f)) {
            when {
                key != FeedKey.Rec && !acct.loggedIn -> LazyColumn { item { AccountCard(tr("Войдите, чтобы видеть свои подписки")) } }
                f == null || (f.loading && items.isEmpty()) -> Box(Modifier.padding(horizontal = 16.dp)) { CardSkeleton(3) }
                f.err != null && items.isEmpty() -> Empty(f.err, null, tr("Повторить"), { Graph.repo.loadFeed(key, force = true) })
                items.isEmpty() && key == FeedKey.Rec && !acct.loggedIn -> LazyColumn {
                    item { Empty(tr("YouTube без рекламы"), tr("Найдите ролик или пришлите сюда ссылку через «Поделиться» — дальше лента соберётся сама из похожего."), tr("Найти ролик"), { Ui.go(Screen.Search) }) }
                    item { AccountCard(tr("Войдите, чтобы видеть свои подписки")) }
                }
                items.isEmpty() -> Empty(tr("{0}: пока пусто", key.label))
                else -> VideoGrid(items, f.loading, f.next != null, { Graph.repo.moreFeed(key) }, header = when {
                    nowMix != null -> ({ mixShelf(nowMix, f.local) })
                    f.local -> ({ item(span = { GridItemSpan(maxLineSpan) }) { Text(tr("Для вас — похожее на то, что вы смотрели"), style = T.meta, color = hx.faint, modifier = Modifier.padding(horizontal = LocalSide.current)) } })
                    key == FeedKey.Subs && channels.items.isNotEmpty() -> ({ item(span = { GridItemSpan(maxLineSpan) }) { ChannelsRow(channels.items) } })
                    else -> null
                })
            }
        }
    }
}
    }
}

/** «Очередь» и «Подборки» в «Библиотеке»: на широком экране рядом, на узком — друг под другом */
@Composable
private fun LibraryEntries(incognito: Boolean) {
    val p = LocalP.current
    val mixes by Graph.repo.mixes.collectAsState()
    val queue: @Composable (Modifier) -> Unit = { m ->
        EntryCard(Lucide.ListVideo, if (p.upcoming.isEmpty()) tr("Очередь") else tr("Очередь · {0}", p.upcoming.size), p.track?.let { tr("Играет: {0}", it.title.ifBlank { tr("ролик") }) } ?: tr("Ничего не играет"), m) { Ui.go(Screen.Queue) }
    }
    // в инкогнито ничего не подбирается
    if (incognito) { queue(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)); return }
    val mix: @Composable (Modifier) -> Unit = { m ->
        EntryCard(com.composables.icons.lucide.Lucide.Sparkles, tr("Подборки"), mixes.joinToString(", ") { it.title }.ifBlank { tr("Ролики под время суток") }, m) { Ui.go(Screen.Mixes) }
    }
    if (LocalWide.current) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { queue(Modifier.weight(1f)); mix(Modifier.weight(1f)) }
    else Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { queue(Modifier); mix(Modifier) }
}

@Composable
private fun EntryCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    val h = hx
    Row(modifier.fillMaxWidth().card(h).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = h.ink2)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = T.row, color = h.ink, maxLines = 1)
            Text(sub, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(com.composables.icons.lucide.Lucide.ChevronRight, null, Modifier.size(18.dp), tint = h.faint)
    }
}

/** «Сейчас играет», очередь — только то, что вы поставили сами (впереди), потом «Дальше само» */
@Composable
fun QueueScreen() {
    val h = hx
    val p = LocalP.current
    var menu by remember { mutableStateOf(false) }
    val logged = Graph.account.state.collectAsState().value.loggedIn
    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Очередь"), back = true)
        val cur = p.track
        if (cur == null) { Empty(tr("Ничего не играет"), tr("Откройте ролик — он сыграет сразу. «В очередь» и «Играть следующим» — в меню ⋮ у ролика: очередь собираете вы."), tr("Найти ролик"), { Ui.go(Screen.Search) }); return@Column }
        val ql = androidx.compose.foundation.lazy.rememberLazyListState()
        OnTabRetap { ql.toTop() }
        LazyColumn(Modifier.weight(1f), state = ql, contentPadding = PaddingValues(bottom = 96.dp)) {
            item { SectionTitle(tr("Сейчас играет")) }
            item { Box(Modifier.padding(horizontal = 8.dp)) { TrackRow(cur, { Ui.openWatch() }, { Ui.menu = MenuReq(cur, 0) }, current = true) } }
            item {
                SectionTitle(if (p.upcoming.isEmpty()) tr("Очередь") else tr("Очередь · {0}", p.upcoming.size), Modifier.padding(top = 8.dp)) {
                    if (logged || p.upcoming.isNotEmpty() || undo != null) IconBtn(Lucide.EllipsisVertical, tr("Очередь: ещё"), { menu = true })
                }
            }
            if (p.upcoming.isEmpty()) item {
                Text(tr("Пока пусто. «В очередь» или «Играть следующим» — в меню ⋮ у любого ролика."), style = T.meta.copy(fontSize = 13.sp), color = h.ink2, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            itemsIndexed(p.upcoming, key = { i, t -> t.id + i }) { j, t ->
                Box(Modifier.padding(horizontal = 8.dp)) {
                    TrackRow(t, { Graph.engine.playAt(j + 1); Ui.openWatch() }, { Ui.menu = MenuReq(t, j + 1) })
                }
            }
            nextItemsOnly()
        }
    }
    if (menu) {
        val ctxItems = buildList {
            if (logged) add(MenuItem(tr("Добавить «Смотреть позже»"), Lucide.Clock) { Graph.repo.loadFeed(FeedKey.Later, true); addFeedLater(FeedKey.Later) })
            if (logged) add(MenuItem(tr("Добавить «Понравившиеся»"), Lucide.ThumbsUp) { addFeedLater(FeedKey.Liked) })
            if (p.upcoming.isNotEmpty()) add(MenuItem(tr("Очистить очередь"), Lucide.Trash2, danger = true) { val b = Graph.engine.clearQueue(); Graph.engine.flash(tr("Очередь очищена")); undo = b })
            if (undo != null) add(MenuItem(tr("Вернуть очередь"), Lucide.RefreshCw) { undo?.let { Graph.engine.restoreQueue(it) }; undo = null })
        }
        SheetMenu(tr("Очередь"), ctxItems, { menu = false })
    }
}
private var undo: Pair<List<Track>, Int>? = null
private fun addFeedLater(k: FeedKey) {
    kotlinx.coroutines.MainScope().launch {
        val items = Graph.repo.feedItems(k)
        if (items.isNotEmpty()) Graph.engine.add(items, "queue") else Graph.engine.flash(tr("«{0}» пусто", k.label))
    }
}
private fun androidx.compose.foundation.lazy.LazyListScope.nextItemsOnly() {
    item { UpnextHeader() }
    item { UpnextList() }
}

/** библиотека: аккаунт, история, плейлисты, «Смотреть позже», «Понравившиеся», настройки */
@Composable
fun LibraryScreen() {
    val h = hx
    val acct by Graph.account.state.collectAsState()
    var tab by remember { mutableStateOf(0) }
    val hist by Graph.repo.history.collectAsState()
    val feeds by Graph.repo.feeds.collectAsState()
    val pls by Graph.repo.playlists.collectAsState()
    val hs by Graph.repo.histSearch.collectAsState()
    val dls by com.hubme.player.player.Downloads.list.collectAsState()
    LaunchedEffect(tab, acct.loggedIn) {
        when (tab) { 0 -> if (acct.loggedIn) Graph.repo.loadFeed(FeedKey.History); 1 -> Graph.repo.loadPlaylists(); 2 -> Graph.repo.loadFeed(FeedKey.Later); 3 -> Graph.repo.loadFeed(FeedKey.Liked) }
    }
    val ll = androidx.compose.foundation.lazy.rememberLazyListState()
    val lscope = rememberCoroutineScope()
    val lfar by remember { derivedStateOf { ll.firstVisibleItemIndex > 6 } }
    OnTabRetap { ll.toTop() }
    // история, «Смотреть позже» и «Понравившиеся» догружаются до конца (до 1.18 показывалась только первая порция)
    val atEnd by remember { derivedStateOf { ll.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= ll.layoutInfo.totalItemsCount - 5 } == true } }
    val moreKey = when (tab) { 0 -> FeedKey.History.takeIf { acct.loggedIn && hs == null }; 2 -> FeedKey.Later; 3 -> FeedKey.Liked; else -> null }
    LaunchedEffect(atEnd, moreKey, moreKey?.let { feeds[it]?.items?.size }) { if (atEnd && moreKey != null && feeds[moreKey]?.next != null) Graph.repo.moreFeed(moreKey) }
    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Библиотека"), extra = { IconBtn(Lucide.Settings, tr("Настройки"), { Ui.go(Screen.Settings) }) })
        Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), state = ll, contentPadding = PaddingValues(bottom = 96.dp)) {
            item { AccountCard(null) }
            // очередь — здесь (вкладок три), подборки — тоже
            item { LibraryEntries(acct.incognito) }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(tr("История"), tr("Плейлисты"), tr("Смотреть позже"), tr("Понравившиеся"), tr("Загрузки")).forEachIndexed { i, l -> Chip(l, tab == i) { tab = i } }
                }
            }
            // история: со входом — история аккаунта YouTube (и с других устройств), без входа — с этого телефона
            val ytHist = feeds[FeedKey.History]
            val list: List<Track> = when (tab) {
                0 -> hs?.second?.items ?: if (acct.loggedIn && ytHist?.items?.isNotEmpty() == true) ytHist.items else hist.map { it.t }
                2 -> feeds[FeedKey.Later]?.items.orEmpty()
                3 -> feeds[FeedKey.Liked]?.items.orEmpty()
                else -> emptyList()
            }
            val key = when (tab) { 0 -> FeedKey.History.takeIf { acct.loggedIn && hs == null }; 2 -> FeedKey.Later; 3 -> FeedKey.Liked; else -> null }
            if (tab == 0) item { HistoryTools(acct.loggedIn && ytHist?.items?.isNotEmpty() == true) }
            val loading = when (tab) { 0 -> hs?.second?.loading ?: (acct.loggedIn && ytHist?.loading == true); 1 -> pls.loading; 2 -> feeds[FeedKey.Later]?.loading == true; else -> feeds[FeedKey.Liked]?.loading == true }
            when {
                tab == 4 -> downloadsItems(dls)
                tab != 0 && !acct.loggedIn -> item { AccountCard(if (tab == 1) tr("Войдите, чтобы видеть свои плейлисты") else tr("Войдите, чтобы откладывать ролики и видеть отложенное")) }
                tab == 1 -> when {
                    pls.loading && pls.items.isEmpty() -> item { Box(Modifier.padding(16.dp)) { CardSkeleton(4, compact = true) } }
                    pls.err != null && pls.items.isEmpty() -> item { Empty(pls.err!!, null, tr("Повторить"), { Graph.repo.loadPlaylists(force = true) }) }
                    pls.items.isEmpty() -> item { Empty(tr("Плейлистов пока нет"), tr("«Сохранить» под роликом — и выберите «Новый плейлист».")) }
                    else -> items(pls.items, key = { it.id }) { pl -> PlaylistRow(pl) }
                }
                loading && list.isEmpty() -> item { Box(Modifier.padding(16.dp)) { CardSkeleton(4, compact = true) } }
                // не загрузилось — это не «пусто»
                list.isEmpty() && key != null && feeds[key]?.err != null -> item { Empty(feeds[key]?.err!!, null, tr("Повторить"), { Graph.repo.loadFeed(key, force = true) }) }
                list.isEmpty() -> item { Empty(if (tab == 0) (if (hs != null) tr("В истории не нашлось") else tr("Вы ещё ничего не смотрели")) else tr("Пока пусто")) }
                else -> items(list, key = { it.id }) { t -> Box(Modifier.padding(horizontal = 8.dp)) { TrackRow(t, { Ui.play(t) }, { Ui.menu = MenuReq(t, fromHistory = tab == 0) }) } }
            }
            if (loading && list.isNotEmpty() && tab != 1 && tab != 4) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Spinner() } }
        }
        ScrollTopButton(lfar, { lscope.launch { ll.toTop() } }, Modifier.align(Alignment.TopCenter).padding(top = 10.dp))
        }
    }
}

/** «Загрузки»: умные загрузки (по Wi-Fi и на зарядке, в пределах квоты) и список скачанного */
private fun androidx.compose.foundation.lazy.LazyListScope.downloadsItems(list: List<com.hubme.player.player.DlInfo>) {
    item { SmartCard(list.sumOf { it.bytes }) }
    if (list.isEmpty()) item { Empty(tr("Пока ничего не скачано"), tr("⋮ у ролика → «Скачать…» или «Скачать» под роликом. Скачанное играет и без сети.")) }
    items(list, key = { "dl-" + it.id }) { d -> DlRow(d) }
}

@Composable
private fun SmartCard(used: Long) {
    val h = hx
    val ctx = LocalContext.current
    val D = com.hubme.player.player.Downloads
    var on by remember { mutableStateOf(D.smartOn) }
    var quota by remember { mutableStateOf(D.quotaGb) }
    var hq by remember { mutableStateOf(D.smartHeight) }
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().card(h).padding(14.dp)) {
        Row(Modifier.fillMaxWidth().clickable { on = !on; D.setSmart(ctx, on) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Умные загрузки"), style = T.body, color = h.ink)
                Text(tr("по Wi-Fi и на зарядке — свежее из подписок и рекомендации; посмотренное удаляется"), style = T.meta, color = h.faint)
            }
            androidx.compose.material3.Switch(checked = on, onCheckedChange = { on = it; D.setSmart(ctx, it) },
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
        }
        Text(tr("Занято {0} ГБ", "%.1f".format(used / 1e9)) + if (on) tr(" из {0} ГБ", quota) else "", style = T.meta, color = h.ink2, modifier = Modifier.padding(top = 8.dp))
        if (on) {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 5, 10).forEach { g -> Chip(tr("{0} ГБ", g), quota == g) { quota = g; D.setQuota(g) } }
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(480, 720, 1080).forEach { v -> Chip("${v}p", hq == v) { hq = v; D.setSmartHeight(v) } }
            }
            Btn(tr("Собрать сейчас"), { scope.launch { D.smartRun(ctx) } }, Modifier.padding(top = 10.dp), small = true)
        }
    }
}

@Composable
private fun DlRow(d: com.hubme.player.player.DlInfo) {
    val h = hx
    val ctx = LocalContext.current
    val t = d.meta.t
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = d.done) { Ui.play(t) }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(132.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(h.hover)) {
            coil3.compose.AsyncImage(d.meta.thumb ?: com.hubme.player.data.Links.thumb(t.id), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (!d.done) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = .3f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((d.pct / 100f).coerceIn(0f, 1f)).background(h.accent))
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(t.title.ifBlank { tr("Ролик") }, style = T.row.copy(fontSize = 13.5.sp), color = h.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val mb = d.bytes / 1_000_000
            val state = when { d.done -> tr("скачано"); d.failed -> tr("не скачалось"); else -> "${d.pct.toInt().coerceAtLeast(0)} %" }
            Text(listOfNotNull(state, "${d.meta.height}p", if (mb > 0) tr("{0} МБ", mb) else null, if (d.meta.smart) tr("умная") else null).joinToString(" · "), style = T.meta, color = if (d.failed) h.dangerInk else h.faint, modifier = Modifier.padding(top = 3.dp))
        }
        IconBtn(Lucide.Trash2, tr("Удалить загрузку"), { com.hubme.player.player.Downloads.remove(ctx, t.id) }, size = 40.dp, iconSize = 18.dp)
    }
}

/** над историей: поиск по ней, откуда она, «Пауза» и «Очистить» */
@Composable
private fun HistoryTools(account: Boolean) {
    val h = hx
    var q by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val paused by Graph.repo.histPaused.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).background(h.field).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Search, null, Modifier.size(16.dp), tint = h.faint)
            Box(Modifier.weight(1f).padding(start = 8.dp)) {
                if (q.isEmpty()) Text(tr("Поиск по истории"), style = T.body, color = h.placeholder)
                BasicTextField(
                    q, { q = it; if (it.isEmpty()) Graph.repo.searchHistory("") }, singleLine = true, textStyle = T.body.copy(color = h.ink), cursorBrush = SolidColor(h.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { Graph.repo.searchHistory(q); keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (q.isNotEmpty()) IconBtn(Lucide.X, tr("Очистить поиск"), { q = ""; Graph.repo.searchHistory("") }, size = 32.dp, iconSize = 15.dp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (paused) tr("Просмотры сейчас не записываются") else if (account) tr("История аккаунта YouTube — со всех устройств") else tr("История на этом телефоне"), style = T.meta, color = if (paused) h.link else h.faint, modifier = Modifier.weight(1f), maxLines = 2)
            Text(if (paused) tr("Записывать") else tr("Не записывать"), style = T.label, color = h.link, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Graph.repo.setHistPaused(!paused) }.padding(8.dp))
            Text(tr("Очистить"), style = T.label, color = h.link, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { sure = false; menu = true }.padding(8.dp))
        }
    }
    if (menu) SheetMenu(tr("Очистить историю"), buildList {
        add(MenuItem(tr("На этом телефоне"), Lucide.Trash2) { Graph.repo.clearHistory(); Graph.engine.flash(tr("История на телефоне очищена")) })
        if (account && Graph.repo.canClearAccountHistory) add(MenuItem(tr("Всю историю аккаунта YouTube — на всех устройствах"), Lucide.Trash2, danger = true) { Graph.repo.clearAccountHistory() })
    }, { menu = false })
}

@Composable
private fun PlaylistRow(pl: com.hubme.player.data.PlaylistItem) {
    val h = hx
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp)).clickable { Ui.go(Screen.Playlist(pl.id, pl.title)) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(132.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(h.hover)) {
            if (pl.thumb != null) coil3.compose.AsyncImage(pl.thumb, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Icon(Lucide.ListVideo, null, Modifier.align(Alignment.BottomEnd).padding(5.dp).size(16.dp), tint = androidx.compose.ui.graphics.Color.White)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(pl.title, style = T.row, color = h.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            pl.count?.let { Text(it, style = T.meta, color = h.faint) }
        }
    }
}

/** каналы подписок — ряд аватаров над лентой, касание — канал */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun ChannelsRow(list: List<com.hubme.player.data.ChannelItem>) {
    val h = hx
    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list, key = { it.id }) { c ->
            val on = Ui.subsCh == c.id
            // касание — только этот автор, долгое — канал
            Column(
                Modifier.width(76.dp).clip(RoundedCornerShape(10.dp)).background(if (on) h.accent.copy(alpha = .14f) else Color.Transparent)
                    .combinedClickable(onClick = { if (on) { Ui.subsCh = null; Graph.repo.filterSubs(null) } else { Ui.subsCh = c.id; Graph.repo.filterSubs(c.id) } }, onLongClick = { Ui.channel(c.id) })
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Avatar(c.avatar, c.title, 52.dp)
                Text(c.title, style = T.small, color = if (on) h.ink else h.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp))
            }
        }
    }
}

/** «Подписки» одного автора: его последние ролики по порядку, сверху — ряд каналов и «Все» */
@Composable
private fun SubsChannelFeed(ch: String, channels: List<com.hubme.player.data.ChannelItem>) {
    val h = hx
    val st by Graph.repo.subsCh.collectAsState()
    LaunchedEffect(ch) { Graph.repo.filterSubs(ch) }
    val f = st?.takeIf { it.first == ch }?.second
    val name = channels.firstOrNull { it.id == ch }?.title
    val header: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit = {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                ChannelsRow(channels)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Только «{0}»", name ?: tr("канал")), style = T.label, color = h.ink2, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("Канал"), style = T.label, color = h.link, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Ui.channel(ch) }.padding(8.dp))
                    Text(tr("Все каналы"), style = T.label, color = h.link, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Ui.subsCh = null; Graph.repo.filterSubs(null) }.padding(8.dp))
                }
            }
        }
    }
    when {
        f == null || (f.loading && f.items.isEmpty()) -> Column { ChannelsRow(channels); Box(Modifier.padding(horizontal = 16.dp)) { CardSkeleton(3) } }
        f.err != null && f.items.isEmpty() -> Column { ChannelsRow(channels); Empty(f.err, null, tr("Повторить"), { Ui.subsCh = null; Graph.repo.filterSubs(null); Ui.subsCh = ch; Graph.repo.filterSubs(ch) }) }
        else -> VideoGrid(f.items, f.loading, f.next != null, { Graph.repo.moreSubsCh() }, header = header)
    }
}

/** плейлист: «Воспроизвести все», «Перемешать», ролики */
@Composable
fun PlaylistScreen(id: String, title: String) {
    val st by Graph.repo.playlist.collectAsState()
    LaunchedEffect(id) { Graph.repo.openPlaylist(id, title) }
    val pl = st?.takeIf { it.id == id }
    Column(Modifier.fillMaxSize()) {
        TopBar(title, back = true)
        when {
            pl == null || (pl.loading && pl.items.isEmpty()) -> Box(Modifier.padding(16.dp)) { CardSkeleton(4, compact = true) }
            pl.err != null && pl.items.isEmpty() -> Empty(pl.err, null, tr("Повторить"), { Graph.repo.openPlaylist(id, title) })
            pl.items.isEmpty() -> Empty(tr("Плейлист пустой"))
            else -> {
                val list = androidx.compose.foundation.lazy.rememberLazyListState()
                val atEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 3 } == true } }
                LaunchedEffect(atEnd, pl.next) { if (atEnd && pl.next != null && !pl.loading) Graph.repo.morePlaylist() }
                LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(bottom = 96.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Btn(tr("Воспроизвести все"), { Graph.engine.add(pl.items, "play"); Ui.openWatch() }, Modifier.weight(1f), kind = BtnKind.Primary, icon = Lucide.Play)
                            Btn(tr("Перемешать"), { Graph.engine.add(pl.items.shuffled(), "play"); Ui.openWatch() }, Modifier.weight(1f), icon = Lucide.Shuffle)
                        }
                    }
                    itemsIndexed(pl.items, key = { i, t -> t.id + i }) { i, t ->
                        Box(Modifier.padding(horizontal = 8.dp)) { TrackRow(t, { Graph.engine.add(pl.items.drop(i), "play"); Ui.openWatch() }, { Ui.menu = MenuReq(t) }) }
                    }
                    if (pl.loading) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Spinner() } }
                }
            }
        }
    }
}

/** вход в YouTube: окно youtube.com в приложении или файл cookies.txt; вход хранится зашифрованным, «Выйти» — здесь */
@Composable
fun AccountCard(what: String?) {
    val h = hx
    val ctx = LocalContext.current
    val acct by Graph.account.state.collectAsState()
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = try { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } } catch (_: Exception) { null }
        if (text != null && Graph.account.importNetscape(text)) { Graph.repo.onLoginChanged(); Graph.engine.flash(tr("Вход выполнен")) }
        else Graph.engine.flash(tr("В файле нет входа в YouTube"))
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().card(h).padding(16.dp)) {
        if (acct.incognito) {
            // инкогнито: ничего не запоминается, для YouTube — без входа
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.VenetianMask, null, Modifier.size(30.dp), tint = h.link)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(tr("Вы в режиме инкогнито"), style = T.h2, color = h.ink)
                    Text(tr("История, поиски и места в роликах не запоминаются, лента не подбирается. Для YouTube вы — без входа."), style = T.meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = h.ink2)
                }
            }
            Btn(tr("Выйти из инкогнито"), { Graph.repo.setIncognito(false) }, Modifier.padding(top = 12.dp).fillMaxWidth(), kind = BtnKind.Primary)
        } else if (acct.loggedIn) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(acct.info?.avatar, acct.info?.name, 44.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(acct.info?.name ?: tr("Аккаунт YouTube"), style = T.h2, color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(acct.info?.handle ?: tr("Вход выполнен"), style = T.meta, color = h.faint, maxLines = 1)
                }
                Btn(tr("Выйти"), { Graph.account.logout(); Graph.repo.onLoginChanged() }, kind = BtnKind.Ghost, icon = Lucide.LogOut, small = true)
            }
            Btn(tr("Инкогнито"), { Graph.repo.setIncognito(true) }, Modifier.padding(top = 10.dp), kind = BtnKind.Secondary, icon = Lucide.VenetianMask, small = true)
            acct.problem?.let {
                Text(it, style = T.meta, color = h.dangerInk, modifier = Modifier.padding(top = 10.dp))
                Btn(tr("Войти ещё раз"), { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) }, Modifier.padding(top = 8.dp), kind = BtnKind.Primary, small = true)
            }
        } else {
            Text(what ?: tr("Войдите в YouTube"), style = T.h2, color = h.ink)
            Text(
                tr("Смотреть можно и без входа. Со входом — подписки, ваши рекомендации, «Нравится», «Смотреть позже» и комментарии. Вход хранится зашифрованным только на этом телефоне. YouTube не одобряет сторонние плееры — спокойнее входить запасным аккаунтом."),
                style = T.meta.copy(fontSize = 13.sp, lineHeight = 19.sp), color = h.ink2, modifier = Modifier.padding(top = 6.dp),
            )
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(tr("Войти в YouTube"), { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) }, kind = BtnKind.Primary, icon = Lucide.LogIn)
                // для знающих — только в «Библиотеке»: слово непонятное, а сам файл — ключ к аккаунту
                if (what == null) Btn(tr("Файл cookies.txt"), { pickFile.launch(arrayOf("text/*", "application/octet-stream")) }, kind = BtnKind.Ghost, icon = Lucide.FileText)
            }
            if (what == null) Btn(tr("Инкогнито"), { Graph.repo.setIncognito(true) }, Modifier.padding(top = 8.dp), kind = BtnKind.Secondary, icon = Lucide.VenetianMask, small = true)
        }
    }
}

/** настройки — отдельным экраном из шестерёнки «Библиотеки»: раньше блок стоял под всей историей, и до него надо было долистать */
@Composable
fun SettingsScreen() {
    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Настройки"), back = true)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) { item { SettingsBlock() } }
    }
}

@Composable
private fun SettingsBlock() {
    val h = hx
    val yt by Graph.ytdlp.state.collectAsState()
    val scope = rememberCoroutineScope()
    var updating by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().card(h).padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Язык"), style = T.body, color = h.ink, modifier = Modifier.weight(1f))
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Segmented(listOf("" to tr("Системный")) + com.hubme.player.data.Lang.ALL, com.hubme.player.data.Lang.choice, { com.hubme.player.data.Lang.pick(ctx, it) })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Тема"), style = T.body, color = h.ink, modifier = Modifier.weight(1f))
            Segmented(listOf("dark" to tr("Тёмная"), "light" to tr("Светлая"), "system" to tr("Системная")), Ui.theme, { Ui.chooseTheme(it) })
        }
        // реклама, которую автор вставил в сам ролик: выключено, пока не включите
        val skipAds = LocalP.current.skipAds
        Row(Modifier.fillMaxWidth().clickable { Graph.engine.setSkipAds(!skipAds) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Пропускать рекламу внутри роликов"), style = T.body, color = h.ink)
                Text(tr("вставки авторов, по отметкам зрителей SponsorBlock. Сервис видит ваш IP-адрес, но не то, какой это ролик"), style = T.meta, color = h.faint)
            }
            androidx.compose.material3.Switch(checked = skipAds, onCheckedChange = { Graph.engine.setSkipAds(it) },
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
        }
        var ytHist by remember { mutableStateOf(Graph.prefs.get("ytHistory", true)) }
        Row(Modifier.fillMaxWidth().clickable { ytHist = !ytHist; Graph.prefs.put("ytHistory", ytHist) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Записывать просмотры в историю YouTube"), style = T.body, color = h.ink)
                Text(tr("досмотренное видно на всех устройствах и уходит из рекомендаций"), style = T.meta, color = h.faint)
            }
            androidx.compose.material3.Switch(checked = ytHist, onCheckedChange = { ytHist = it; Graph.prefs.put("ytHistory", it) },
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
        }
        var hidden by remember { mutableStateOf(Graph.repo.taste.blockedChannels) }
        if (hidden.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Не рекомендовать: {0} {1}", hidden.size, com.hubme.player.data.Fmt.plural(hidden.size.toLong(), "канал", "канала", "каналов")), style = T.body, color = h.ink)
                Text(hidden.values.filter { it.isNotBlank() }.take(4).joinToString(", "), style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Btn(tr("Вернуть"), { Graph.repo.unblockChannels(); hidden = emptyMap() }, small = true)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Модуль YouTube (yt-dlp)"), style = T.body, color = h.ink)
                Text(
                    when (val s = yt) { is YtDlp.St.Ready -> tr("версия {0} · обновляется сам раз в сутки", s.version ?: "—"); is YtDlp.St.Failed -> s.message; else -> tr("готовлю…") },
                    style = T.meta, color = if (yt is YtDlp.St.Failed) h.dangerInk else h.faint,
                )
            }
            Btn(if (yt is YtDlp.St.Failed) tr("Повторить") else tr("Обновить"), {
                if (yt is YtDlp.St.Failed) Graph.ytdlp.retry() else scope.launch {
                    updating = true
                    val r = Graph.ytdlp.update(force = true, byHand = true)
                    updating = false
                    Graph.engine.flash(when (r) { YtDlp.Upd.Done -> tr("Модуль YouTube обновлён"); YtDlp.Upd.Latest -> tr("Уже последняя версия"); YtDlp.Upd.Failed -> tr("Не проверилось: нет связи с GitHub") })
                }
            }, kind = BtnKind.Secondary, busy = updating, small = true)
        }
        UpdateRow()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Знакомство"), style = T.body, color = h.ink)
                Text(tr("что умеет плеер и как им управлять"), style = T.meta, color = h.faint)
            }
            Btn(tr("Показать"), { Ui.showWelcome() }, kind = BtnKind.Secondary, small = true)
        }
        val links = androidx.compose.ui.platform.LocalUriHandler.current
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Исходный код"), style = T.body, color = h.ink)
                Text(tr("открыт на GitHub, лицензия GPL-3.0"), style = T.meta, color = h.faint)
            }
            Btn(tr("Открыть"), { runCatching { links.openUri(com.hubme.player.BuildConfig.HOME_URL) } }, kind = BtnKind.Secondary, small = true)
        }
        // журнал работы: что играло, что не открылось и почему — отправить, если плеер шалит (без ссылок на потоки и cookies)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(tr("Журнал работы"), style = T.body, color = h.ink)
                Text(tr("Что не открылось и почему — отправьте, если плеер шалит. В нём видны номера роликов, которые вы смотрели"), style = T.meta, color = h.faint)
            }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Btn(tr("Поделиться"), { com.hubme.player.data.Journal.share(ctx) }, kind = BtnKind.Secondary, small = true)
        }
        Text(tr("aDDone {0} · без рекламы · шрифты Inter и Fira Code (OFL) · отметки рекламы SponsorBlock, sponsor.ajay.app (CC BY-NC-SA 4.0) · кадр в знакомстве — Big Buck Bunny, © Blender Foundation (CC BY 3.0)", BuildConfig.VERSION_NAME), style = T.small, color = h.faint, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
    }
}

/** поиск: подсказки по мере ввода, недавние запросы; ссылка YouTube вместо запроса — сразу играть */
@Composable
fun SearchScreen() {
    val h = hx
    val st by Graph.repo.search.collectAsState()
    val recent by Graph.repo.recentSearches.collectAsState()
    var q by remember { mutableStateOf(st?.q ?: "") }
    var typing by remember { mutableStateOf(st == null) }
    var sugg by remember { mutableStateOf<List<String>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val ctx = LocalContext.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(Unit) { if (st == null) { delay(80); focus.requestFocus() } }
    LaunchedEffect(q, typing) { if (typing && q.isNotBlank()) { delay(160); sugg = Graph.repo.suggest(q) } else sugg = emptyList() }
    fun go(s: String) { q = s; typing = false; keyboard?.hide(); focusManager.clearFocus(); Graph.repo.search(s) }
    // голосовой поиск — распознавание речи Android; сказанное сразу ищется
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!said.isNullOrEmpty()) go(said)
    }
    fun listen() {
        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, tr("Скажите, что найти"))
        try { voice.launch(i) } catch (_: android.content.ActivityNotFoundException) { Graph.engine.flash(tr("На телефоне нет распознавания речи")) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, tr("Назад"), { Graph.repo.clearSearch(); Ui.back() })
            Row(Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(h.field).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Search, null, Modifier.size(16.dp), tint = h.faint)
                Box(Modifier.weight(1f).padding(start = 8.dp)) {
                    if (q.isEmpty()) Text(tr("Поиск на YouTube"), style = T.body, color = h.placeholder)
                    BasicTextField(
                        q, { q = it; typing = true }, singleLine = true, textStyle = T.body.copy(color = h.ink), cursorBrush = SolidColor(h.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(q) }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (q.isNotEmpty()) IconBtn(Lucide.X, tr("Очистить"), { q = ""; typing = true; focus.requestFocus() }, size = 34.dp, iconSize = 16.dp)
                else IconBtn(com.composables.icons.lucide.Lucide.Mic, tr("Голосовой поиск"), { listen() }, size = 34.dp, iconSize = 17.dp)
            }
            IconBtn(Lucide.ClipboardPaste, tr("Вставить ссылку"), {
                val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                if (!Ui.openLink(text)) Graph.engine.flash(tr("В буфере нет ссылки на YouTube"))
            })
        }
        val s = st
        when {
            typing || s == null -> LazyColumn(Modifier.weight(1f)) {
                val list = if (q.isBlank()) recent.map { it to true } else sugg.map { it to false }
                if (q.isBlank() && recent.isEmpty()) item { Text(tr("Название ролика, канал или ссылка YouTube — ссылка откроется сразу"), style = T.body, color = h.faint, modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) }
                items(list, key = { it.first }) { (text, isRecent) ->
                    Row(Modifier.fillMaxWidth().clickable { go(text) }.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (isRecent) Lucide.History else Lucide.Search, null, Modifier.size(18.dp), tint = h.faint)
                        Text(text, style = T.body.copy(fontSize = 15.sp), color = h.ink, modifier = Modifier.weight(1f).padding(start = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (isRecent) IconBtn(Lucide.X, tr("Убрать из недавних"), { Graph.repo.forgetSearch(text) }, size = 34.dp, iconSize = 15.dp)
                    }
                }
            }
            else -> Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.hubme.player.data.SearchFilter.entries.forEach { f -> Chip(f.label, s.filter == f) { if (s.filter != f) Graph.repo.search(s.q, f) } }
                }
                when {
                    s.loading && s.items.isEmpty() -> Box(Modifier.padding(horizontal = 16.dp)) { CardSkeleton(3) }
                    s.err != null && s.items.isEmpty() -> Empty(s.err, null, tr("Повторить"), { Graph.repo.search(s.q, s.filter) })
                    s.items.isEmpty() -> Empty(tr("Ничего не нашлось"), tr("Попробуйте сказать иначе, короче или уберите фильтр."))
                    else -> VideoGrid(s.items, s.loading, s.next != null, { Graph.repo.moreSearch() }, header = s.channel?.let { c -> {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "ch-" + c.id) {
                            Row(Modifier.padding(horizontal = LocalSide.current, vertical = 4.dp).fillMaxWidth().card(h).clickable { Ui.channel(c.id) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(c.avatar, c.title, 48.dp)
                                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                    Text(c.title, style = T.h2, color = h.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(tr("Канал"), c.subs).joinToString(" · "), style = T.meta, color = h.faint, maxLines = 1)
                                }
                                Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = h.faint)
                            }
                        }
                    } })
                }
            }
        }
    }
}

/** канал: аватар, подписчики, «Подписаться», ролики */
@Composable
fun ChannelScreen(id: String) {
    val h = hx
    val st by Graph.repo.channel.collectAsState()
    LaunchedEffect(id) { Graph.repo.openChannel(id) }
    val c = st?.takeIf { it.id == id }
    // «Видео» | «Записи» (бывшее «Сообщество»)
    var tab by androidx.compose.runtime.saveable.rememberSaveable(id) { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TopBar(c?.page?.title, back = true)
        val pg = c?.page
        when {
            c == null || (c.loading && pg == null) -> Box(Modifier.padding(16.dp)) { CardSkeleton(2) }
            pg == null -> Empty(c.err ?: tr("Канал не открылся"), null, tr("Повторить"), { Graph.repo.openChannel(id) })
            tab == 1 -> PostsList(id) { ChannelHead(pg, id, tab) { tab = it } }
            else -> VideoGrid(pg.videos, c.more, pg.next != null, { Graph.repo.moreChannel() }, header = {
                item(span = { GridItemSpan(maxLineSpan) }) { ChannelHead(pg, id, tab) { tab = it } }
            })
        }
    }
}

@Composable
private fun ChannelHead(pg: com.hubme.player.data.ChannelPage, id: String, tab: Int, onTab: (Int) -> Unit) {
    val h = hx
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(pg.avatar, pg.title, 64.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(pg.title, style = T.title, color = h.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(pg.handle, pg.subscribers, pg.videosCount).joinToString(" · "), style = T.meta, color = h.faint, maxLines = 2)
            }
        }
        pg.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = T.meta.copy(fontSize = 13.sp), color = h.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
        val sub = pg.subscribed == true
        Btn(if (sub) tr("Вы подписаны") else tr("Подписаться"), { Graph.repo.subscribeChannel(id) }, Modifier.padding(top = 12.dp).fillMaxWidth(),
            kind = if (sub) BtnKind.Secondary else BtnKind.Primary, icon = if (sub) Lucide.Check else null)
        Segmented(listOf(0 to tr("Видео"), 1 to tr("Записи")), tab, onTab, Modifier.padding(top = 14.dp).fillMaxWidth())
    }
}

/** записи канала: текст, картинки, опрос (голос — со входом), ролик; дальше — по прокрутке */
@Composable
private fun PostsList(ch: String, head: @Composable () -> Unit) {
    val st by Graph.repo.posts.collectAsState()
    LaunchedEffect(ch) { Graph.repo.loadPosts(ch) }
    val ps = st?.takeIf { it.ch == ch }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val atEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 3 } == true } }
    LaunchedEffect(atEnd, ps?.next) { if (atEnd && ps?.next != null && !ps.loading) Graph.repo.morePosts() }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 96.dp)) {
        item { head() }
        when {
            ps == null || (ps.loading && ps.items.isEmpty()) -> item { Box(Modifier.padding(16.dp)) { CardSkeleton(2, compact = true) } }
            ps.err != null && ps.items.isEmpty() -> item { Empty(ps.err, null, tr("Повторить"), { Graph.repo.loadPosts(ch, force = true) }) }
            ps.items.isEmpty() -> item { Empty(tr("Записей нет")) }
            else -> {
                items(ps.items, key = { it.id }) { PostCard(it) }
                if (ps.loading) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Spinner() } }
            }
        }
    }
}

@Composable
private fun PostCard(p: com.hubme.player.data.Post) {
    val h = hx
    val ctx = LocalContext.current
    var more by remember(p.id) { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().card(h).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.avatar, p.author, 32.dp)
            Column(Modifier.padding(start = 10.dp)) {
                Text(p.author ?: "", style = T.row.copy(fontSize = 13.5.sp), color = h.ink, maxLines = 1)
                p.published?.let { Text(it, style = T.meta, color = h.faint) }
            }
        }
        if (p.text.isNotBlank()) Text(
            linkify(p.text, h.link, null, ctx), style = T.body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = h.ink,
            maxLines = if (more) Int.MAX_VALUE else 8, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp).clickable { more = !more },
        )
        if (p.images.size == 1) coil3.compose.AsyncImage(
            p.images[0], null, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(max = 460.dp).clip(RoundedCornerShape(10.dp)),
        ) else if (p.images.size > 1) androidx.compose.foundation.lazy.LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(p.images) { u -> coil3.compose.AsyncImage(u, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(220.dp).clip(RoundedCornerShape(10.dp))) }
        }
        if (p.poll.isNotEmpty()) Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            p.poll.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (c.selected) h.accent.copy(alpha = .16f) else h.seg)
                        .clickable { Graph.repo.vote(c) }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(c.text, style = T.body.copy(fontSize = 14.sp), color = h.ink, modifier = Modifier.weight(1f))
                    c.pct?.let { Text(it, style = T.label, color = h.ink2) }
                }
            }
            p.pollVotes?.let { Text(it, style = T.meta, color = h.faint) }
        }
        p.video?.let { v -> Box(Modifier.padding(top = 8.dp)) { TrackRow(v, { Ui.play(v) }, { Ui.menu = MenuReq(v) }) } }
        p.likes?.let {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.ThumbsUp, null, Modifier.size(14.dp), tint = h.faint)
                Text(it, style = T.meta, color = h.faint, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}


/**
 * Уведомления: колокольчик YouTube (новые ролики подписок, ответы, упоминания) и что из него показывать на телефоне —
 * все, только ответы, ничего; тихие часы и дайджест раз в день.
 */
@Composable
fun NotificationsScreen() {
    val h = hx
    val ctx = LocalContext.current
    val list by Graph.repo.notifs.collectAsState()
    LaunchedEffect(Unit) { Graph.repo.loadNotifs() }
    var mode by remember { mutableStateOf(com.hubme.player.data.NotifCenter.mode) }
    var quiet by remember { mutableStateOf(com.hubme.player.data.NotifCenter.quiet) }
    var digest by remember { mutableStateOf(com.hubme.player.data.NotifCenter.digest) }
    // Android 13+: разрешение на уведомления — когда их включают
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) Graph.engine.flash(tr("Без разрешения Android уведомления не покажет")) }
    fun needPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(Unit) { if (mode != "off") needPermission() }
    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Уведомления"), back = true)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().card(h).padding(14.dp)) {
                    Text(tr("На телефоне"), style = T.label, color = h.ink2)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("all" to tr("Все"), "replies" to tr("Только ответы"), "off" to tr("Никаких")).forEach { (v, l) ->
                            Chip(l, mode == v) { mode = v; com.hubme.player.data.NotifCenter.setMode(v); if (v != "off") needPermission() }
                        }
                    }
                    Text(tr("Какие ролики попадают в колокольчик, решают настройки подписки на YouTube (колокольчик у канала)."), style = T.meta, color = h.faint, modifier = Modifier.padding(top = 8.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp).clickable { quiet = !quiet; com.hubme.player.data.NotifCenter.setQuiet(quiet) }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(tr("Тихие часы"), style = T.body, color = h.ink); Text(tr("с 23:00 до 8:00 — без звука"), style = T.meta, color = h.faint) }
                        androidx.compose.material3.Switch(checked = quiet, onCheckedChange = { quiet = it; com.hubme.player.data.NotifCenter.setQuiet(it) },
                            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp).clickable { digest = !digest; com.hubme.player.data.NotifCenter.setDigest(digest) }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(tr("Дайджест раз в день"), style = T.body, color = h.ink); Text(tr("одно уведомление в {0}:00 вместо отдельных", com.hubme.player.data.NotifCenter.DIGEST_HOUR), style = T.meta, color = h.faint) }
                        androidx.compose.material3.Switch(checked = digest, onCheckedChange = { digest = it; com.hubme.player.data.NotifCenter.setDigest(it) },
                            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
                    }
                }
            }
            if (list.isEmpty()) item { Empty(tr("Уведомлений нет"), tr("Здесь — что YouTube кладёт в колокольчик: новые ролики подписок, ответы на комментарии.")) }
            items(list, key = { it.id }) { n ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = n.videoId != null) { n.videoId?.let { Ui.play(com.hubme.player.data.Track(id = it, title = "")) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (n.read) Color.Transparent else h.accent))
                    Box(Modifier.padding(start = 8.dp)) { Avatar(n.avatar, null, 40.dp) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(n.text, style = T.body.copy(fontSize = 14.sp, lineHeight = 19.sp), color = h.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        n.time?.let { Text(it, style = T.meta, color = h.faint, modifier = Modifier.padding(top = 2.dp)) }
                    }
                    n.thumb?.let { coil3.compose.AsyncImage(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) }
                }
            }
        }
    }
}
