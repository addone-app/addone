package com.hubme.player.data

import com.hubme.player.Graph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

enum class FeedKey(private val ru: String) {
    Rec(trn("Рекомендации")), Subs(trn("Подписки")), Later(trn("Смотреть позже")), Liked(trn("Понравившиеся")), History(trn("История"));
    val label get() = tr(ru)
}

/** фильтры поиска YouTube (параметр params) */
enum class SearchFilter(private val ru: String, val params: String?) {
    All(trn("Все"), null), Today(trn("Сегодня"), "EgIIAg=="), Week(trn("За неделю"), "EgIIAw=="), Month(trn("За месяц"), "EgIIBA=="),
    Short(trn("До 4 мин"), "EgIYAQ=="), Long(trn("Больше 20 мин"), "EgIYAg==");
    val label get() = tr(ru)
}
data class ListState<T>(val items: List<T> = emptyList(), val loading: Boolean = false, val err: String? = null, val at: Long = 0)
data class PlaylistState(val id: String, val title: String, val items: List<Track> = emptyList(), val next: String? = null, val loading: Boolean = true, val err: String? = null)

data class FeedState(val items: List<Track> = emptyList(), val next: String? = null, val loading: Boolean = false, val err: String? = null, val at: Long = 0, val local: Boolean = false, val chips: List<Pair<String, String>> = emptyList(), val actions: Map<String, String> = emptyMap())
data class SearchState(val q: String, val items: List<Track> = emptyList(), val channel: ChannelItem? = null, val next: String? = null, val loading: Boolean = true, val err: String? = null, val filter: SearchFilter = SearchFilter.All)
data class ChannelState(val id: String, val page: ChannelPage? = null, val loading: Boolean = true, val more: Boolean = false, val err: String? = null)
data class CommentsState(
    val videoId: String, val items: List<Comment> = emptyList(), val next: String? = null, val loading: Boolean = true,
    val err: String? = null, val sort: Int = 0, val createParams: String? = null,
    /** ответы: id комментария → список, загрузка, продолжение */
    val replies: Map<String, Replies> = emptyMap(),
)
data class Replies(val items: List<Comment> = emptyList(), val next: String? = null, val loading: Boolean = true, val open: Boolean = true)
/** что отмечено у ролика в аккаунте */
data class VState(val like: String? = null, val subscribed: Boolean? = null, val later: Boolean = false)

@Serializable data class Hist(val t: Track, val at: Long)

/**
 * Содержимое: ленты, поиск, канал, страница ролика (описание, похожие, комментарии), история; действия от аккаунта.
 * Сначала — запросы сайта YouTube (быстро), не вышло — то же через yt-dlp (его чинят быстрее, чем меняется YouTube).
 */
class Repo(private val api: InnerTube, private val ytdlp: YtDlp, private val account: Account, private val prefs: Prefs) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // «Рекомендации» с прошлого раза — на экране сразу, пока собирается свежая; устаревшая (at = 0) — свежая грузится тут же, смотренное отсеивается на экране
    private val _feeds = MutableStateFlow<Map<FeedKey, FeedState>>(
        prefs.get<List<Track>>("recCache", emptyList()).takeIf { it.isNotEmpty() }?.let { mapOf(FeedKey.Rec to FeedState(items = it, at = 0)) } ?: emptyMap()
    )
    val feeds: StateFlow<Map<FeedKey, FeedState>> = _feeds.asStateFlow()
    private val _search = MutableStateFlow<SearchState?>(null)
    val search: StateFlow<SearchState?> = _search.asStateFlow()
    private val _channel = MutableStateFlow<ChannelState?>(null)
    val channel: StateFlow<ChannelState?> = _channel.asStateFlow()
    private val _page = MutableStateFlow<VideoPage?>(null)
    val page: StateFlow<VideoPage?> = _page.asStateFlow()
    private val _comments = MutableStateFlow<CommentsState?>(null)
    val comments: StateFlow<CommentsState?> = _comments.asStateFlow()
    private val _vstate = MutableStateFlow<Map<String, VState>>(emptyMap())
    val vstate: StateFlow<Map<String, VState>> = _vstate.asStateFlow()
    private val _acting = MutableStateFlow<String?>(null)
    val acting: StateFlow<String?> = _acting.asStateFlow()
    private val _history = MutableStateFlow(prefs.get<List<Hist>>("history", emptyList()))
    val history: StateFlow<List<Hist>> = _history.asStateFlow()
    private val _recent = MutableStateFlow(prefs.get<List<String>>("searches", emptyList()))
    val recentSearches: StateFlow<List<String>> = _recent.asStateFlow()

    /** вкус: чему учится лента (только на телефоне) */
    val taste = Taste(prefs).also { t -> t.seenCheck = { seen(it) } }
    private val watchtime = Watchtime(api, account)

    // ── история аккаунта ──
    // Полоску «просмотрено» (pct) YouTube в ленте ставит не всем: давно просмотренное приходит без неё. Сверяем с самой
    // историей просмотров аккаунта (FEhistory): в первый раз — вглубь, до 15 страниц (рядом с лентой), дальше раз в
    // 10 минут — первые 2 страницы к уже известному. Только в памяти; в журнал — только сколько.
    private val _hist = MutableStateFlow<Set<String>>(emptySet())
    val histIds: StateFlow<Set<String>> = _hist.asStateFlow()
    private var histAt = 0L
    private var histDeep = false
    private val histLock = Mutex()

    suspend fun accountHistory(): Set<String> {
        if (!account.loggedIn) return emptySet()
        if (System.currentTimeMillis() - histAt < HIST_TTL) return _hist.value
        return histLock.withLock {
            if (System.currentTimeMillis() - histAt < HIST_TTL) return@withLock _hist.value
            val deep = !histDeep
            val t0 = System.currentTimeMillis()
            val got = ArrayList<String>()
            var pages = 0; var end = false; var err: String? = null
            var tok: String? = null
            try {
                while (pages < if (deep) 15 else 2) {
                    // ролик открывается — история подождёт: сеть и разбор сейчас нужнее ему
                    while (Graph.engine.state.value.busy || Graph.engine.state.value.buffering) delay(500)
                    val p = if (tok == null) api.browse("FEhistory") else api.browse("", token = tok)
                    pages++
                    got += p.items.map { it.id }
                    tok = p.next
                    if (tok == null) { end = true; break }
                }
            } catch (e: Exception) { err = e.message ?: tr("ошибка") }
            val before = _hist.value.size
            _hist.value = _hist.value + got
            val secs = "%.1f".format((System.currentTimeMillis() - t0) / 1000f)
            if (err == null) {
                histAt = System.currentTimeMillis(); histDeep = histDeep || deep
                val shown = _feeds.value[FeedKey.Rec]?.items.orEmpty()
                Graph.engine.trace("история аккаунта: в истории ${_hist.value.size} (новых ${_hist.value.size - before}), страниц $pages${if (end) ", вся" else ""}, $secs с; из ленты убрано ${shown.count { it.id in _hist.value }} из ${shown.size}")
            }
            else Graph.engine.trace("история аккаунта: не вышло после $pages стр.: $err, $secs с")
            _hist.value
        }
    }
    /** при запуске — история заранее: «Похожие» и «Дальше само» сверяются с уже известным, без своих запросов */
    fun warmHistory() { if (account.loggedIn) scope.launch { accountHistory() } }

    /**
     * Уже смотрел — в «Рекомендациях», «Дальше само», «Похожих» и подборках такого нет: есть в истории аккаунта, досмотрено
     * здесь, полоска YouTube (начато на любом устройстве) или здесь посмотрено от 30 с. Играющий ролик остаётся, пока
     * не сменится. В «Подписках», «Истории» и поиске всё остаётся, с полоской.
     */
    fun seen(t: Track, watched: Map<String, Long> = Graph.engine.state.value.watched, hist: Set<String> = _hist.value, cur: String? = Graph.engine.state.value.track?.id): Boolean =
        t.id != cur && !taste.rewatchable(t) && (t.id in hist || watched[t.id] != null || (t.pct ?: 0) > 0 || Graph.engine.startedHere(t.id))
    private val _mixes = MutableStateFlow(prefs.get("mixes", DEFAULT_MIXES))
    /** готовые подборки, которые не трогали, — на языке приложения */
    fun mixesLang() { if (prefs.get<List<Mix>?>("mixes", null) == null) { _mixes.value = DEFAULT_MIXES; _mixFeeds.value = emptyMap() } }
    /** сменили язык — просмотры и давность в лентах остались бы на прежнем: ленты перечитать, «Главную» сразу */
    fun langChanged() {
        mixesLang()
        val had = _feeds.value[FeedKey.Rec]?.items?.isNotEmpty() == true
        _feeds.update { m -> m.mapValues { it.value.copy(at = 0L) } }
        pages.clear()
        if (had) loadFeed(FeedKey.Rec)
        _page.value?.id?.let { id -> scope.launch { try { val p = pageFor(id); if (_page.value?.id == id) { _page.value = p; loadComments(force = true) } } catch (_: Exception) { } } }
    }
    val mixes: StateFlow<List<Mix>> = _mixes.asStateFlow()
    private val _mixFeeds = MutableStateFlow<Map<String, FeedState>>(emptyMap())
    val mixFeeds: StateFlow<Map<String, FeedState>> = _mixFeeds.asStateFlow()

    // ── ленты ──
    private fun setFeed(k: FeedKey, f: (FeedState) -> FeedState) = _feeds.update { it + (k to f(it[k] ?: FeedState())) }

    suspend fun feedItems(k: FeedKey): List<Track> {
        val f = _feeds.value[k]
        if (f != null && f.items.isNotEmpty() && System.currentTimeMillis() - f.at < ttl(k)) return f.items
        loadFeedNow(k, false)
        return _feeds.value[k]?.items.orEmpty()
    }

    fun loadFeed(k: FeedKey, force: Boolean = false) { scope.launch { loadFeedNow(k, force) } }

    private suspend fun loadFeedNow(k: FeedKey, force: Boolean) {
        val have = _feeds.value[k]
        if (!force && have != null && (have.loading || (have.items.isNotEmpty() && System.currentTimeMillis() - have.at < ttl(k)))) return
        if (k != FeedKey.Rec && !account.loggedIn) { setFeed(k) { FeedState(err = null) }; return }
        setFeed(k) { it.copy(loading = true, err = null) }
        try {
            val page = when (k) {
                FeedKey.Rec -> if (account.loggedIn) buildRec() else Page(forYou(), null)
                FeedKey.Subs -> api.browse("FEsubscriptions")
                FeedKey.Later -> api.browse("VLWL")
                FeedKey.Liked -> api.browse("VLLL")
                FeedKey.History -> api.history().let { (pg, act) -> histActions = act; pg }
            }
            var items = page.items
            if (items.isEmpty() && account.loggedIn) items = try { ytdlp.flat(FALLBACK[k]!!, 80, cookies = true) } catch (_: Exception) { emptyList() }
            if (k == FeedKey.History && items.isNotEmpty()) { taste.setAccountHistory(items); _hist.value = _hist.value + items.map { it.id } }
            if (k == FeedKey.Rec && items.isNotEmpty()) prefs.put("recCache", items.take(80))
            setFeed(k) { st -> FeedState(items = items, next = page.next, loading = false, at = System.currentTimeMillis(), local = k == FeedKey.Rec && !account.loggedIn, chips = page.chips.ifEmpty { st.chips }, actions = if (k == FeedKey.History) histActions else st.actions) }
        } catch (e: Exception) {
            val alt = if (account.loggedIn) try { ytdlp.flat(FALLBACK[k]!!, 80, cookies = true) } catch (_: Exception) { null } else null
            if (alt != null && alt.isNotEmpty()) setFeed(k) { FeedState(items = alt, loading = false, at = System.currentTimeMillis()) }
            else setFeed(k) { it.copy(loading = false, err = e.message ?: tr("Лента не загрузилась")) }
        }
    }

    fun moreFeed(k: FeedKey) {
        val f = _feeds.value[k] ?: return
        val tok = f.next ?: return
        if (f.loading) return
        setFeed(k) { it.copy(loading = true) }
        scope.launch {
            try {
                // дальше по ленте — тоже без отвергнутого и смотренного и по вкусу (внутри порции); порция вся отсеялась —
                // следующая, до 4 подряд: иначе лента «кончается» на просмотренном
                var t = tok
                var add: List<Track> = emptyList()
                var nx: String? = null
                var tries = 0
                val have = f.items.mapTo(HashSet()) { it.id }
                while (true) {
                    val p = api.browse("", token = t)
                    nx = p.next
                    add = if (k == FeedKey.Rec) taste.rank(p.items.mapIndexed { i, x -> Cand(x, Src.Home, i) }, watched(), subs = subsSet()).filter { it.id !in have } else p.items
                    tries++
                    if (add.isNotEmpty() || nx == null || tries >= 4 || k != FeedKey.Rec) break
                    t = nx
                }
                setFeed(k) { st -> st.copy(items = (st.items + add).distinctBy { it.id }, next = nx, loading = false) }
            } catch (_: Exception) { setFeed(k) { it.copy(loading = false, next = null) } }
        }
    }

    private fun watched() = Graph.engine.state.value.watched
    private fun subsSet(): Set<String> = _channels.value.items.mapTo(HashSet()) { it.id }

    /**
     * «Рекомендации» со входом: лента YouTube (две страницы — есть из чего выбирать) + похожие на то, что вы недавно
     * досмотрели + свежее из подписок; всё вместе — по вкусу (Taste.rank). История аккаунта — чтобы знать ваши каналы
     * со всех устройств. Раньше показывали ленту YouTube как есть.
     */
    private suspend fun buildRec(): Page = coroutineScope {
        if (_channels.value.items.isEmpty()) loadChannels()
        // история аккаунта — в фоне, ленту не держит: смотренное отсеивается на экране, как только она придёт
        scope.launch { accountHistory() }
        val t0 = System.currentTimeMillis()
        // похожие и подписки — если успели за 2,5 с (обычно из памяти), иначе лента без них: она нужна сразу
        val rel = taste.seeds(4).map { id -> async { kotlinx.coroutines.withTimeoutOrNull(2_500) { try { pageFor(id).related } catch (_: Exception) { null } } ?: emptyList() } }
        val subs = async { kotlinx.coroutines.withTimeoutOrNull(2_500) { try { feedItems(FeedKey.Subs) } catch (_: Exception) { null } } ?: emptyList() }
        scope.launch { try { feedItems(FeedKey.History).takeIf { it.isNotEmpty() }?.let { taste.setAccountHistory(it) } } catch (_: Exception) { } }
        // одна страница ленты YouTube; дальше — по прокрутке (moreFeed пропускает порции, где всё уже смотрено)
        val h1 = try { api.browse("FEwhat_to_watch") } catch (_: Exception) { null }
        val cands = buildList {
            h1?.items?.forEachIndexed { i, t -> add(Cand(t, Src.Home, i)) }
            rel.forEach { d -> d.await().take(12).forEachIndexed { i, t -> add(Cand(t, Src.Related, i)) } }
            subs.await().filter { (Taste.ageHours(it.published) ?: 999f) <= 72 }.forEachIndexed { i, t -> add(Cand(t, Src.Subs, i)) }
        }
        if (cands.isEmpty()) throw YtError(tr("YouTube не отдал ленту"))
        val hist = _hist.value
        val uniq = cands.distinctBy { it.t.id }
        Graph.engine.trace("лента: кандидатов ${uniq.size}, в истории аккаунта ${hist.size}, из ленты убрано ${uniq.count { it.t.id in hist }}, начатых убрано ${uniq.count { it.t.id !in hist && seen(it.t, hist = hist) }}, ${"%.1f".format((System.currentTimeMillis() - t0) / 1000f)} с")
        val ranked = taste.rank(cands, watched(), subs = subsSet())
        taste.markShown(ranked.take(6).map { it.id })
        Page(ranked, h1?.next, h1?.chips.orEmpty())
    }

    /** без входа YouTube ничего не советует — «Для вас» собираем сами: похожие на то, что вы смотрели, по вкусу */
    private suspend fun forYou(): List<Track> {
        if (account.incognito) return emptyList() // инкогнито: лента не подбирается по вашему вкусу
        val seeds = taste.seeds(5).ifEmpty { _history.value.map { it.t.id }.distinct().take(5) }
        if (seeds.isEmpty()) return emptyList()
        val lists = seeds.map { id -> scope.async { try { pageFor(id).related } catch (_: Exception) { null } } }.awaitAll()
        // не загрузилось ничего — это ошибка, а не «для вас пусто»
        if (lists.all { it == null }) throw YtError(tr("Лента не загрузилась: проверьте связь"))
        val cands = lists.filterNotNull().flatMap { l -> l.mapIndexed { i, t -> Cand(t, Src.Related, i) } }.filter { it.t.id !in seeds }
        return taste.rank(cands, watched(), limit = 80).also { r -> taste.markShown(r.take(6).map { it.id }) }
    }

    // ── темы YouTube над «Главной»: лента темы по её ключу ──
    private val _topic = MutableStateFlow<Pair<String, FeedState>?>(null)
    val topic: StateFlow<Pair<String, FeedState>?> = _topic.asStateFlow()
    fun openTopic(token: String) {
        if (_topic.value?.first == token && _topic.value?.second?.items?.isNotEmpty() == true) return
        _topic.value = token to FeedState(loading = true)
        scope.launch {
            try {
                val p = api.browse("", token = token)
                _topic.update { if (it?.first != token) it else token to FeedState(items = p.items, next = p.next, at = System.currentTimeMillis()) }
            } catch (e: Exception) { _topic.update { if (it?.first != token) it else token to FeedState(err = e.message ?: tr("Тема не загрузилась")) } }
        }
    }
    fun moreTopic() {
        val (tok0, f) = _topic.value ?: return
        val tok = f.next ?: return
        if (f.loading) return
        _topic.value = tok0 to f.copy(loading = true)
        scope.launch {
            try { val p = api.browse("", token = tok); _topic.update { if (it?.first != tok0) it else tok0 to it.second.copy(items = (it.second.items + p.items).distinctBy { t -> t.id }, next = p.next, loading = false) } }
            catch (_: Exception) { _topic.update { if (it?.first != tok0) it else tok0 to it.second.copy(loading = false, next = null) } }
        }
    }

    // ── «Подписки» одного автора: последние ролики канала по порядку ──
    private val _subsCh = MutableStateFlow<Pair<String, FeedState>?>(null)
    val subsCh: StateFlow<Pair<String, FeedState>?> = _subsCh.asStateFlow()
    fun filterSubs(chId: String?) {
        if (chId == null) { _subsCh.value = null; return }
        if (_subsCh.value?.first == chId) return
        _subsCh.value = chId to FeedState(loading = true)
        scope.launch {
            try {
                val pg = api.channel(chId)
                _subsCh.update { if (it?.first != chId) it else chId to FeedState(items = pg.videos, next = pg.next, at = System.currentTimeMillis()) }
            } catch (e: Exception) { _subsCh.update { if (it?.first != chId) it else chId to FeedState(err = e.message ?: tr("Канал не загрузился")) } }
        }
    }
    fun moreSubsCh() {
        val (ch, f) = _subsCh.value ?: return
        val tok = f.next ?: return
        if (f.loading) return
        _subsCh.value = ch to f.copy(loading = true)
        scope.launch {
            try { val p = api.channelMore(tok); _subsCh.update { if (it?.first != ch) it else ch to it.second.copy(items = (it.second.items + p.items).distinctBy { t -> t.id }, next = p.next, loading = false) } }
            catch (_: Exception) { _subsCh.update { if (it?.first != ch) it else ch to it.second.copy(loading = false, next = null) } }
        }
    }

    // ── записи канала (вкладка «Записи», бывшее «Сообщество») ──
    data class PostsState(val ch: String, val items: List<Post> = emptyList(), val next: String? = null, val loading: Boolean = true, val err: String? = null)
    private val _posts = MutableStateFlow<PostsState?>(null)
    val posts: StateFlow<PostsState?> = _posts.asStateFlow()
    fun loadPosts(ch: String, force: Boolean = false) {
        if (!force && _posts.value?.ch == ch && _posts.value?.err == null) return
        _posts.value = PostsState(ch)
        scope.launch {
            try { val (items, next) = api.posts(ch); _posts.update { if (it?.ch != ch) it else PostsState(ch, items, next, loading = false) } }
            catch (e: Exception) { _posts.update { if (it?.ch != ch) it else PostsState(ch, loading = false, err = e.message ?: tr("Записи не загрузились")) } }
        }
    }
    fun morePosts() {
        val st = _posts.value ?: return
        val tok = st.next ?: return
        if (st.loading) return
        _posts.value = st.copy(loading = true)
        scope.launch {
            try { val (items, next) = api.posts(st.ch, tok); _posts.update { if (it?.ch != st.ch) it else it.copy(items = (it.items + items).distinctBy { p -> p.id }, next = next, loading = false) } }
            catch (_: Exception) { _posts.update { if (it?.ch != st.ch) it else it.copy(loading = false, next = null) } }
        }
    }
    /** голос в опросе (со входом): то же действие, что у кнопки варианта на сайте */
    fun vote(c: PollChoice) {
        val a = c.action ?: run { Graph.engine.flash(tr("Голосовать можно со входом в YouTube")); return }
        scope.launch {
            try { api.commentAction(a); Graph.engine.flash(tr("Голос учтён")); _posts.value?.ch?.let { loadPosts(it, force = true) } }
            catch (e: Exception) { Graph.engine.flash(e.message ?: tr("Голос не учтён")) }
        }
    }

    // ── подборки ──
    private fun setMix(id: String, f: (FeedState) -> FeedState) = _mixFeeds.update { it + (id to f(it[id] ?: FeedState())) }
    private fun saveMixes(l: List<Mix>) { _mixes.value = l; prefs.put("mixes", l) }
    fun updateMix(m: Mix, reload: Boolean = true) { saveMixes(_mixes.value.map { if (it.id == m.id) m else it }); if (reload) _mixFeeds.update { it - m.id } }
    fun addMix(title: String): Mix { val m = Mix("m" + System.currentTimeMillis().toString(36), title.ifBlank { tr("Подборка") }); saveMixes(_mixes.value + m); return m }
    fun deleteMix(id: String) { saveMixes(_mixes.value.filter { it.id != id }); _mixFeeds.update { it - id } }
    /** ⋮ у ролика → «В подборку»: канал ролика — в подборку (или убрать оттуда) */
    fun toggleMixChannel(mixId: String, t: Track) {
        val ch = t.channelId ?: return
        val m = _mixes.value.firstOrNull { it.id == mixId } ?: return
        val has = m.channels.any { it.id == ch }
        updateMix(m.copy(channels = if (has) m.channels.filter { it.id != ch } else m.channels + MixChannel(ch, t.channel, t.avatar)))
        Graph.engine.flash(if (has) tr("«{0}» убран из «{1}»", t.channel ?: tr("Канал"), m.title) else tr("«{0}» — в «{1}»", t.channel ?: tr("Канал"), m.title))
    }

    fun loadMix(id: String, force: Boolean = false) { scope.launch { loadMixNow(id, force) } }
    private suspend fun loadMixNow(id: String, force: Boolean) {
        val m = _mixes.value.firstOrNull { it.id == id } ?: return
        val have = _mixFeeds.value[id]
        val ttl = if (m.fresh) 10 * 60_000L else 30 * 60_000L
        if (!force && have != null && (have.loading || (have.items.isNotEmpty() && System.currentTimeMillis() - have.at < ttl))) return
        setMix(id) { it.copy(loading = true, err = null) }
        try {
            val items = buildMix(m)
            setMix(id) { FeedState(items = items, loading = false, at = System.currentTimeMillis()) }
        } catch (e: Exception) { setMix(id) { it.copy(loading = false, err = e.message ?: tr("Подборка не собралась")) } }
    }

    /**
     * Подборка: поиск по её словам (для «только свежего» — за сегодня, мало — за неделю), последние ролики её каналов
     * и каналов, которые вы сами смотрите в эти часы, похожие на досмотренное в эти часы; для свежих — новое из
     * подписок той же категории. Потом — по вкусу с поправкой на подборку.
     */
    private suspend fun buildMix(m: Mix): List<Track> = coroutineScope {
        val q = m.queries.map { w ->
            async {
                val first = try { api.search(w, params = if (m.fresh) SearchFilter.Today.params else null).items } catch (_: Exception) { emptyList() }
                if (m.fresh && first.size < 6) try { api.search(w, params = SearchFilter.Week.params).items } catch (_: Exception) { first } else first
            }
        }
        val chans = (m.channels.map { it.id } + taste.learnedChannels(m, 4)).distinct().take(8)
        val ch = chans.map { id -> async { try { api.channel(id).videos } catch (_: Exception) { emptyList() } } }
        val rel = taste.seeds(2, m.hours).map { id -> async { try { pageFor(id).related } catch (_: Exception) { emptyList() } } }
        val subs = async { if (account.loggedIn && m.fresh && m.cats.isNotEmpty()) try { feedItems(FeedKey.Subs) } catch (_: Exception) { emptyList() } else emptyList() }
        val cands = buildList {
            q.forEach { d -> d.await().take(20).forEachIndexed { i, t -> add(Cand(t, Src.Query, i)) } }
            ch.forEach { d -> d.await().take(15).forEachIndexed { i, t -> add(Cand(t, Src.Channel, i)) } }
            rel.forEach { d -> d.await().take(10).forEachIndexed { i, t -> add(Cand(t, Src.Related, i + 3)) } }
            subs.await().filter { taste.catOf(it.channelId)?.let { c -> c in m.cats } == true }.forEachIndexed { i, t -> add(Cand(t, Src.Subs, i)) }
        }
        if (cands.isEmpty()) throw YtError(if (m.queries.isEmpty() && m.channels.isEmpty()) tr("В подборке пока нет ни слов, ни каналов") else tr("YouTube ничего не нашёл"))
        taste.rank(cands, watched(), m, subsSet(), 80)
    }

    // ── уведомления (колокольчик YouTube) ──
    /** колокольчик: грузится ли, почему не загрузился, метка следующей порции */
    data class Bell(val loading: Boolean = false, val err: String? = null, val next: String? = null, val login: Boolean = false, val more: Boolean = false)
    private val _notifs = MutableStateFlow<List<Notif>>(Graph.prefs.get("ntfLast", emptyList()))
    val notifs: StateFlow<List<Notif>> = _notifs.asStateFlow()
    private val _bell = MutableStateFlow(Bell())
    val bell: StateFlow<Bell> = _bell.asStateFlow()
    /** что уже видели, открыв колокольчик: число на нём — только то, чего там ещё не видели */
    private val _bellSeen = MutableStateFlow(prefs.get<List<String>>("ntfBell", emptyList()).toSet())
    val bellSeen: StateFlow<Set<String>> = _bellSeen.asStateFlow()
    /** прочитанное здесь: YouTube узнаёт об этом отдельным запросом и не всегда сразу */
    @Volatile private var ntfRead: List<String> = prefs.get("ntfRead", emptyList())
    private var bellAt = 0L

    fun setNotifs(l: List<Notif>) {
        val done = ntfRead.toSet()
        val x = l.map { if (!it.read && it.id in done) it.copy(read = true) else it }
        _notifs.value = x; prefs.put("ntfLast", x.take(60))
    }
    /** [force] = false — не чаще раза в 10 минут (вернулись в приложение) */
    fun loadNotifs(force: Boolean = true) {
        if (!account.loggedIn || _bell.value.loading || _bell.value.more) return
        if (!force && System.currentTimeMillis() - bellAt < 10 * 60_000L) return
        _bell.update { it.copy(loading = true, err = null) }
        scope.launch {
            try {
                val (l, next) = api.notifications()
                if (account.loggedIn) { setNotifs(l); bellAt = System.currentTimeMillis() }
                _bell.value = Bell(next = next)
            } catch (e: Exception) { Graph.engine.trace("уведомления: ${e.message}"); _bell.update { it.copy(loading = false, err = e.message ?: tr("Не загрузилось"), login = e is YtLogin) } }
        }
    }
    fun moreNotifs() {
        val tok = _bell.value.next ?: return
        if (_bell.value.loading || _bell.value.more) return
        _bell.update { it.copy(more = true) }
        scope.launch {
            try {
                val (l, next) = api.notifications(tok)
                val was = _notifs.value
                setNotifs((was + l).distinctBy { it.id })
                // дальше — только если пришло новое, и не глубже пары сотен: старее в колокольчике не ищут
                _bell.value = Bell(next = next.takeIf { _notifs.value.size in (was.size + 1)..200 })
            } catch (e: Exception) { Graph.engine.trace("уведомления, дальше: ${e.message}"); _bell.value = Bell() }
        }
    }
    /** колокольчик открыли: новых больше нет, и телефон об этих уже не напомнит */
    fun seenNotifs(extra: String? = null) {
        val ids = _notifs.value.map { it.id } + listOfNotNull(extra)
        if (ids.all { it in _bellSeen.value }) return
        val x = (_bellSeen.value.toList() + ids).distinct().takeLast(400)
        _bellSeen.value = x.toSet(); prefs.put("ntfBell", x)
        NotifCenter.remember(ids)
    }
    private fun markRead(ids: Collection<String>) {
        ntfRead = (ntfRead + ids).distinct().takeLast(400); prefs.put("ntfRead", ntfRead)
        setNotifs(_notifs.value)
    }
    fun readNotif(n: Notif) {
        NotifCenter.cancel(Graph.app, n.id)
        if (n.read) return
        markRead(listOf(n.id))
        val m = n.click ?: return
        scope.launch { try { api.notifInteraction(m) } catch (e: Exception) { Graph.engine.trace("уведомления, прочитано: ${e.message}") } }
    }
    /** «Прочитать все» — точки гаснут здесь; десятки запросов YouTube разом не шлём */
    fun readAllNotifs() = markRead(_notifs.value.filter { !it.read }.map { it.id })
    fun hideNotif(n: Notif) {
        val m = n.hide ?: return
        val was = _notifs.value
        setNotifs(was.filter { it.id != n.id }); NotifCenter.cancel(Graph.app, n.id)
        scope.launch {
            try { api.notifInteraction(m) }
            catch (e: Exception) { if (_notifs.value.none { it.id == n.id }) setNotifs((_notifs.value + n).sortedByDescending { it.at }); Graph.engine.flash(e.message ?: tr("Не вышло")) }
        }
    }
    fun muteNotif(n: Notif) {
        val m = n.mute ?: return
        scope.launch {
            try { api.notifMute(m); Graph.engine.flash(if (n.channel != null) tr("«{0}» больше не присылает уведомления", n.channel) else tr("Канал больше не присылает уведомления")) }
            catch (e: Exception) { Graph.engine.flash(e.message ?: tr("Не вышло")) }
        }
    }
    /** «Смотреть позже» из шторки: без экрана, ошибка — тому, кто звал */
    suspend fun laterFromShade(ntf: String, id: String) {
        if (!account.loggedIn) throw YtError(tr("Войдите в аккаунт YouTube — в «Библиотеке»"))
        api.watchLater(id, true)
        _vstate.update { it + (id to (it[id] ?: VState()).copy(later = true)) }
        _feeds.update { it - FeedKey.Later }
        markRead(listOf(ntf))
    }

    // ── «Не интересует» ──
    private fun dropEverywhere(pred: (Track) -> Boolean) {
        _feeds.update { m -> m.mapValues { (k, f) -> if (k == FeedKey.Rec || k == FeedKey.Subs) f.copy(items = f.items.filterNot(pred)) else f } }
        _mixFeeds.update { m -> m.mapValues { it.value.copy(items = it.value.items.filterNot(pred)) } }
    }
    /** ролик больше не показывать; со входом — и YouTube узнает (его ключ отзыва из меню ролика) */
    fun notInterested(t: Track) {
        taste.notInterested(t.id)
        dropEverywhere { it.id == t.id }
        t.nope?.let { tok -> scope.launch { try { api.feedback(tok) } catch (_: Exception) { } } }
        Graph.engine.flash(tr("Больше не покажем"))
    }
    fun blockChannel(t: Track) {
        val ch = t.channelId ?: return
        taste.block(ch, t.channel)
        dropEverywhere { it.channelId == ch }
        t.noChannel?.let { tok -> scope.launch { try { api.feedback(tok) } catch (_: Exception) { } } }
        Graph.engine.flash(tr("«{0}» больше не советуем", t.channel ?: tr("Канал")))
    }
    fun unblockChannels() { taste.unblockAll(); _feeds.update { it - FeedKey.Rec }; _mixFeeds.value = emptyMap() }

    // ── поиск ──
    private var searchJob: Job? = null
    fun search(q0: String, filter: SearchFilter = SearchFilter.All) {
        val q = q0.trim()
        if (q.isEmpty()) { clearSearch(); return }
        if (com.hubme.player.data.Links.channel(q) != null || Links.isYouTube(q) || Links.find(q) != null) { clearSearch(); com.hubme.player.ui.Ui.openLink(q); return }
        if (!account.incognito) {
            _recent.update { (listOf(q) + it.filter { s -> !s.equals(q, true) }).take(20) }
            prefs.put("searches", _recent.value)
        }
        searchJob?.cancel()
        _search.value = SearchState(q, filter = filter)
        searchJob = scope.launch {
            try {
                val p = api.search(q, params = filter.params)
                val items = p.items.ifEmpty { if (filter == SearchFilter.All) ytdlp.search(q) else emptyList() }
                _search.value = SearchState(q, items, p.channel, p.next, loading = false, filter = filter)
            } catch (e: Exception) {
                // пусто и здесь — это не «ничего не нашлось», а нет связи
                try { _search.value = SearchState(q, ytdlp.search(q).ifEmpty { throw e }, loading = false, filter = filter) }
                catch (c: kotlinx.coroutines.CancellationException) { throw c }
                catch (e2: Exception) { _search.value = SearchState(q, loading = false, err = e.message ?: tr("Поиск не удался"), filter = filter) }
            }
        }
    }
    fun moreSearch() {
        val st = _search.value ?: return
        val tok = st.next ?: return
        if (st.loading) return
        _search.value = st.copy(loading = true)
        scope.launch {
            try {
                val p = api.search(st.q, tok)
                _search.update { cur -> if (cur?.q != st.q) cur else cur.copy(items = (cur.items + p.items).distinctBy { it.id }, next = p.next, loading = false) }
            } catch (_: Exception) { _search.update { it?.copy(loading = false, next = null) } }
        }
    }
    fun clearSearch() { searchJob?.cancel(); _search.value = null }
    fun forgetSearch(q: String) { _recent.update { it - q }; prefs.put("searches", _recent.value) }
    suspend fun suggest(q: String): List<String> = api.suggest(q)

    // ── плейлисты, каналы подписок ──
    private val _playlists = MutableStateFlow(ListState<PlaylistItem>())
    val playlists: StateFlow<ListState<PlaylistItem>> = _playlists.asStateFlow()
    private val _channels = MutableStateFlow(ListState<ChannelItem>())
    val channels: StateFlow<ListState<ChannelItem>> = _channels.asStateFlow()
    private val _playlist = MutableStateFlow<PlaylistState?>(null)
    val playlist: StateFlow<PlaylistState?> = _playlist.asStateFlow()

    fun loadPlaylists(force: Boolean = false) {
        val st = _playlists.value
        if (!account.loggedIn || st.loading || (!force && st.items.isNotEmpty() && System.currentTimeMillis() - st.at < FEED_TTL)) return
        _playlists.value = st.copy(loading = true, err = null)
        scope.launch {
            _playlists.value = try { ListState(api.myPlaylists(), at = System.currentTimeMillis()) }
            catch (e: Exception) { ListState(st.items, err = e.message ?: tr("Плейлисты не загрузились")) }
        }
    }
    fun loadChannels(force: Boolean = false) {
        val st = _channels.value
        if (!account.loggedIn || st.loading || (!force && st.items.isNotEmpty() && System.currentTimeMillis() - st.at < FEED_TTL)) return
        _channels.value = st.copy(loading = true)
        scope.launch {
            _channels.value = try { ListState(api.myChannels(), at = System.currentTimeMillis()) } catch (e: Exception) { ListState(st.items, err = e.message) }
        }
    }
    fun openPlaylist(id: String, title: String) {
        if (_playlist.value?.id == id && _playlist.value?.items?.isNotEmpty() == true) return
        _playlist.value = PlaylistState(id, title)
        scope.launch {
            _playlist.value = try {
                val p = api.browse("VL$id")
                PlaylistState(id, title, p.items, p.next, loading = false)
            } catch (e: Exception) {
                val alt = try { ytdlp.flat("https://www.youtube.com/playlist?list=$id", 200, cookies = account.loggedIn) } catch (_: Exception) { null }
                if (alt != null) PlaylistState(id, title, alt, null, loading = false) else PlaylistState(id, title, loading = false, err = e.message ?: tr("Плейлист не открылся"))
            }
        }
    }
    fun morePlaylist() {
        val st = _playlist.value ?: return
        val tok = st.next ?: return
        if (st.loading) return
        _playlist.value = st.copy(loading = true)
        scope.launch {
            try {
                val p = api.browse("", token = tok)
                _playlist.update { c -> if (c?.id != st.id) c else c.copy(items = (c.items + p.items).distinctBy { it.id }, next = p.next, loading = false) }
            } catch (_: Exception) { _playlist.update { it?.copy(loading = false, next = null) } }
        }
    }
    /** «Сохранить в плейлист»: плейлисты аккаунта с отметкой, есть ли там ролик */
    suspend fun saveTargets(videoId: String): List<SaveTarget> = api.saveTargets(videoId)
    fun toggleSave(videoId: String, t: SaveTarget, on: Boolean) {
        scope.launch {
            try { api.editPlaylist(t.playlistId, videoId, on); Graph.engine.flash(if (on) tr("Сохранено в «{0}»", t.title) else tr("Убрано из «{0}»", t.title)); _playlists.update { it.copy(at = 0) } }
            catch (e: Exception) { Graph.engine.flash(e.message ?: tr("Не вышло")) }
        }
    }
    fun createPlaylist(title: String, videoId: String, privacy: String = "PRIVATE") {
        scope.launch {
            try { api.createPlaylist(title, videoId, privacy); Graph.engine.flash(tr("Плейлист «{0}» создан", title)); loadPlaylists(force = true) }
            catch (e: Exception) { Graph.engine.flash(e.message ?: tr("Плейлист не создан")) }
        }
    }

    // ── история просмотров в аккаунте YouTube: досмотренное видно на всех устройствах ──
    // synced — что уже записано (между запусками); не записалось (не было сети) — досылается при запуске
    private val synced = LinkedHashSet(prefs.get<List<String>>("ytSynced", emptyList()))
    private val inflight = HashSet<String>()
    /**
     * Смотрели без входа, с «Не записывать» или с выключенной записью — в аккаунт это не уйдёт и потом: помечаем как
     * уже сообщённое. Иначе после «Записывать» или входа (возможно, другого человека) досылка отправила бы всё разом
     */
    private fun settle(ids: Collection<String>, at: Map<String, Long>) {
        synced += ids; while (synced.size > 3000) synced.remove(synced.first())
        told += at; while (told.size > 300) told.remove(told.keys.first())
        if (ids.isNotEmpty()) prefs.put("ytSynced", synced.toList())
        if (at.isNotEmpty()) prefs.put("ytTold", told)
    }
    private fun historyOn() = account.loggedIn && prefs.get("ytHistory", true) && !prefs.get("histPaused", false)

    // Начатое — тоже в историю YouTube, с местом (Watchtime: те же сигналы, что у плеера сайта). С 30 с, дальше раз в
    // 2 мин просмотра и на паузе или смене ролика, если место сдвинулось на 10 с и больше. Сообщённое помним (ytTold),
    // при запуске досылаем остальное. Досмотренное по-прежнему уходит через yt-dlp --mark-watched.
    private val told = prefs.get<Map<String, Long>>("ytTold", emptyMap()).toMutableMap()
    private val tried = HashMap<String, Long>()
    private var telling = false
    fun tellProgress(id: String, at: Long, settled: Boolean) {
        if (at >= 30 && !historyOn() && !account.incognito) { if (settled) settle(emptyList(), mapOf(id to at)); return }
        if (telling || at < 30 || !historyOn() || Graph.engine.state.value.watched[id] != null) return
        val last = tried[id] ?: told[id] ?: 0L
        if (kotlin.math.abs(at - last) < if (settled) 10 else 120) return
        scope.launch { sendProgress(id, at) }
    }
    private suspend fun sendProgress(id: String, at: Long): Boolean {
        telling = true
        tried[id] = at
        val t0 = System.currentTimeMillis()
        return try {
            val (pct, fresh) = watchtime.mark(id, at.toDouble())
            told[id] = at
            while (told.size > 300) told.remove(told.keys.first())
            prefs.put("ytTold", told)
            _hist.value = _hist.value + id
            Graph.engine.trace("история YouTube: $id $pct % ($at с) записано${if (fresh) "" else ", место обновлено"}, ${"%.1f".format((System.currentTimeMillis() - t0) / 1000f)} с")
            true
        } catch (e: Exception) {
            Graph.engine.trace("история YouTube: $id $at с не записано: ${e.message?.take(120)}")
            false
        } finally { telling = false }
    }

    fun markWatchedRemote(id: String) {
        if (!historyOn()) { if (!account.incognito && id !in synced) settle(listOf(id), emptyMap()); return }
        if (id in synced || id in inflight) return
        scope.launch { markNow(id) }
    }
    private suspend fun markNow(id: String): Boolean {
        if (id in synced || !inflight.add(id)) return false
        return try {
            // досмотренное — теми же сигналами плеера сайта, что и начатое (Watchtime, место = длина ролика): два коротких
            // запроса. Раньше — yt-dlp --mark-watched в том же процессе Python, что готовит видео: пока он писал историю
            // (до 30 роликов при запуске), следующий ролик открывался заметно дольше. yt-dlp — запасной путь
            val viaSite = try { watchtime.markDone(id); true } catch (e: Exception) { Graph.engine.trace("история YouTube: $id — сигналами сайта не вышло (${e.message?.take(80)}), через yt-dlp"); false }
            val (ok, why) = if (viaSite) true to "сигналами сайта" else { while (Graph.engine.state.value.busy) delay(1000); ytdlp.markWatched(id) }
            Graph.engine.trace("история YouTube: $id — ${if (ok == true) "досмотрено, записано ($why)" else "не записано ($why)"}")
            if (ok == true) {
                synced.add(id)
                while (synced.size > 3000) synced.remove(synced.first())
                prefs.put("ytSynced", synced.toList())
            }
            ok == true
        } catch (e: Exception) {
            Graph.engine.trace("история YouTube: $id — ошибка ${e.message?.take(120)}")
            false
        } finally { inflight.remove(id) }
    }
    /** досылка: досмотренное без записи в YouTube — по одному, свежие первыми, не больше 30 за запуск */
    private var backfilling = false
    fun backfillHistory() {
        if (!historyOn() || backfilling) return
        backfilling = true
        scope.launch {
            try {
                delay(20_000) // не мешать первому ролику
                val w = Graph.engine.state.value.watched
                val todo = w.entries.sortedByDescending { it.value }.map { it.key }.filter { it !in synced }.take(30)
                if (todo.isNotEmpty()) Graph.engine.trace("история YouTube: досылаю ${todo.size}")
                for (id in todo) { if (!historyOn()) break; while (Graph.engine.state.value.busy) delay(1000); markNow(id) }
                // начатое здесь, о чём YouTube не знает или знает старое место (сдвинулось на 10 с и больше), — тоже, до 30
                val more = Graph.engine.positionsSnapshot().entries.filter { w[it.key] == null && it.value >= 30 && kotlin.math.abs(it.value - (told[it.key] ?: 0L)) >= 10 }
                    .map { it.key to it.value }.reversed().take(30)
                if (more.isNotEmpty()) Graph.engine.trace("история YouTube: досылаю начатое ${more.size}")
                for ((id, at) in more) { if (!historyOn()) break; while (Graph.engine.state.value.busy) delay(1000); sendProgress(id, at) }
            } finally { backfilling = false }
        }
    }

    /** вернулись в приложение: «Рекомендации» старше 5 мин — свежие (досмотренное на других устройствах уходит) */
    fun onForeground() {
        if (account.loggedIn && (account.state.value.info == null || System.currentTimeMillis() - acctAt > 6 * 3600_000L)) refreshAccount()
        Updates.peek()
        loadNotifs(force = false) // число на колокольчике — свежее, а не часовой давности
        val f = _feeds.value[FeedKey.Rec] ?: return
        if (!f.loading && System.currentTimeMillis() - f.at > REC_TTL) loadFeed(FeedKey.Rec, force = true)
    }

    // ── канал ──
    /** ссылка на канал → его номер; null — не нашёлся или нет связи */
    suspend fun channelId(ref: String): String? = if (ref.startsWith("UC")) ref else try { api.channelId(ref) } catch (_: Exception) { null }

    fun openChannel(id: String) {
        if (_channel.value?.id == id && _channel.value?.page?.title?.isNotBlank() == true) return
        _channel.value = ChannelState(id)
        scope.launch {
            // связь моргнула — ждём её (до 12 с) и просим снова: запасной список приходит без имени и картинки автора
            suspend fun again(): ChannelPage {
                val till = System.currentTimeMillis() + 12_000
                while (!Graph.engine.online && System.currentTimeMillis() < till) delay(250)
                delay(700)
                return api.channel(id)
            }
            try { _channel.value = ChannelState(id, try { api.channel(id) } catch (_: YtError) { again() }, loading = false) }
            catch (e: Exception) {
                val alt = try { ytdlp.flat("https://www.youtube.com/channel/$id/videos", 60) } catch (_: Exception) { null }
                _channel.value = if (alt != null) ChannelState(id, ChannelPage(id, alt.firstOrNull()?.channel ?: "", null, null, null, null, null, null, alt, null), loading = false)
                else ChannelState(id, loading = false, err = e.message ?: tr("Канал не открылся"))
            }
        }
    }
    fun moreChannel() {
        val st = _channel.value ?: return
        val p = st.page ?: return
        val tok = p.next ?: return
        if (st.more) return
        _channel.value = st.copy(more = true)
        scope.launch {
            try {
                val more = api.channelMore(tok)
                _channel.update { c -> if (c?.id != st.id) c else c.copy(more = false, page = c.page?.copy(videos = (c.page.videos + more.items).distinctBy { it.id }, next = more.next)) }
            } catch (_: Exception) { _channel.update { it?.copy(more = false, page = it.page?.copy(next = null)) } }
        }
    }

    // ── страница ролика ──
    private val pages = LinkedHashMap<String, Pair<Long, VideoPage>>()
    /** пришли из ответа на комментарий: ролик → метка этого ответа */
    private var linked: Pair<String, String>? = null
    fun linkComment(id: String, mark: String) {
        linked = id to mark; pages.remove(id)
        if (_page.value?.id != id) return // ролик ещё не открыт: страница загрузится уже с меткой
        _comments.value = null
        scope.launch { try { val p = pageFor(id); if (_page.value?.id == id) { _page.value = p; loadComments(force = true) } } catch (_: Exception) { } }
    }
    suspend fun pageFor(id: String): VideoPage {
        pages[id]?.let { if (System.currentTimeMillis() - it.first < FEED_TTL) return it.second }
        val p = api.next(id, mark = linked?.takeIf { it.first == id }?.second)
        pages.remove(id); pages[id] = System.currentTimeMillis() to p
        while (pages.size > 40) pages.remove(pages.keys.first())
        return p
    }

    /** играет новый ролик: описание, канал, «Нравится», подписка, комментарии */
    // ── конечная заставка и подсказки ──
    private val _extras = MutableStateFlow<Extras?>(null)
    val extras: StateFlow<Extras?> = _extras.asStateFlow()
    private fun loadExtras(id: String) {
        if (!prefs.get("extras", true) || _extras.value?.id == id) return
        scope.launch {
            try {
                val x = api.extras(id, watchtime.sts(false))
                if (Graph.engine.state.value.track?.id == id) _extras.value = x
                if (x.end.isNotEmpty() || x.cards.isNotEmpty()) Graph.engine.trace("заставка: ${x.end.size} элементов, подсказок ${x.cards.size}")
            } catch (_: Exception) { }
        }
    }

    fun onVideo(t: Track) {
        linked?.let { if (it.first != t.id) { linked = null; pages.remove(it.first) } }
        loadExtras(t.id)
        if (_page.value?.id == t.id) return
        _page.value = null
        if (_comments.value?.videoId != t.id) _comments.value = null
        scope.launch {
            try {
                val p = pageFor(t.id)
                if (Graph.engine.state.value.track?.id != t.id) return@launch
                _page.value = p
                Graph.engine.updateTitle(t.id, p.title, p.channel)
                _vstate.update { m -> m + (t.id to (m[t.id] ?: VState()).copy(like = p.likeStatus, subscribed = p.subscribed)) }
            } catch (_: Exception) { }
        }
    }

    // ── комментарии ──
    private var commentsJob: Job? = null
    fun loadComments(sort: Int = 0, force: Boolean = false) {
        val p = _page.value ?: return
        val c = _comments.value
        if (!force && c != null && c.videoId == p.id && c.sort == sort && (c.items.isNotEmpty() || c.loading)) return
        // пришли к своему ответу: он первый только по метке самой страницы, у «Популярных» — обычный порядок
        val own = p.commentsToken.takeIf { linked?.first == p.id }
        val token = if (sort > 0) p.sortTokens.getOrNull(sort)?.second else own ?: p.sortTokens.getOrNull(0)?.second ?: p.commentsToken
        commentsJob?.cancel()
        _comments.value = CommentsState(p.id, sort = sort)
        commentsJob = scope.launch {
            try {
                if (token == null) throw YtError(tr("У ролика закрыты комментарии"))
                val r = api.comments(token)
                val hit = r.linkedReplies.mapValues { (cid, x) -> Replies(items = listOf(x), next = r.items.firstOrNull { it.id == cid }?.repliesToken, loading = false, open = true) }
                _comments.value = CommentsState(p.id, r.items, r.next, loading = false, sort = sort, createParams = r.createParams, replies = hit)
            } catch (e: Exception) {
                val alt = if (e is YtError && e.message == tr("У ролика закрыты комментарии")) null else try { ytdlp.comments(p.id) } catch (_: Exception) { null }
                _comments.value = if (alt != null) CommentsState(p.id, alt, null, loading = false, sort = sort)
                else CommentsState(p.id, loading = false, err = e.message ?: tr("Комментарии не загрузились"), sort = sort)
            }
        }
    }
    fun moreComments() {
        val c = _comments.value ?: return
        val tok = c.next ?: return
        if (c.loading) return
        _comments.value = c.copy(loading = true)
        scope.launch {
            try {
                val r = api.comments(tok)
                _comments.update { cur -> if (cur?.videoId != c.videoId) cur else cur.copy(items = (cur.items + r.items).distinctBy { it.id }, next = r.next, loading = false) }
            } catch (_: Exception) { _comments.update { it?.copy(loading = false, next = null) } }
        }
    }
    fun toggleReplies(cm: Comment) {
        val c = _comments.value ?: return
        val r = c.replies[cm.id]
        if (r != null) { _comments.value = c.copy(replies = c.replies + (cm.id to r.copy(open = !r.open))); return }
        val tok = cm.repliesToken ?: return
        _comments.value = c.copy(replies = c.replies + (cm.id to Replies()))
        scope.launch { loadReplies(c.videoId, cm.id, tok, append = false) }
    }
    fun moreReplies(cm: Comment) {
        val r = _comments.value?.replies?.get(cm.id) ?: return
        val tok = r.next ?: return
        _comments.update { it?.copy(replies = it.replies + (cm.id to r.copy(loading = true))) }
        scope.launch { loadReplies(_comments.value?.videoId ?: return@launch, cm.id, tok, append = true) }
    }
    private suspend fun loadReplies(vid: String, cid: String, tok: String, append: Boolean) {
        try {
            val p = api.comments(tok)
            _comments.update { cur ->
                if (cur?.videoId != vid) cur else {
                    val old = cur.replies[cid]
                    cur.copy(replies = cur.replies + (cid to Replies(items = ((if (append) old?.items.orEmpty() else emptyList()) + p.items).distinctBy { it.id }, next = p.next, loading = false)))
                }
            }
        } catch (_: Exception) { _comments.update { cur -> cur?.copy(replies = cur.replies + (cid to (cur.replies[cid] ?: Replies()).copy(loading = false, next = null))) } }
    }

    suspend fun postComment(text: String): Boolean {
        val c = _comments.value ?: return false
        val params = c.createParams ?: run { Graph.engine.flash(tr("YouTube не дал написать комментарий к этому ролику")); return false }
        _acting.value = "comment"
        return try {
            api.createComment(params, text.trim())
            val mine = Comment(id = "mine-${System.currentTimeMillis()}", author = account.state.value.info?.handle ?: tr("Вы"), text = text.trim(), ago = tr("только что"), mine = true, avatar = account.state.value.info?.avatar)
            _comments.update { it?.copy(items = listOf(mine) + it.items) }
            Graph.engine.flash(tr("Комментарий отправлен"))
            true
        } catch (e: Exception) { Graph.engine.flash(e.message ?: tr("Комментарий не отправлен")); false }
        finally { _acting.value = null }
    }
    suspend fun postReply(to: Comment, text: String): Boolean {
        val params = to.replyParams ?: run { Graph.engine.flash(tr("Ответить на этот комментарий нельзя")); return false }
        _acting.value = "reply"
        return try {
            api.reply(params, text.trim())
            val mine = Comment(id = "mine-${System.currentTimeMillis()}", author = account.state.value.info?.handle ?: tr("Вы"), text = text.trim(), ago = tr("только что"), mine = true, avatar = account.state.value.info?.avatar)
            _comments.update { cur -> cur?.copy(replies = cur.replies + (to.id to (cur.replies[to.id] ?: Replies(loading = false)).let { r -> r.copy(items = r.items + mine, open = true, loading = false) })) }
            Graph.engine.flash(tr("Ответ отправлен"))
            true
        } catch (e: Exception) { Graph.engine.flash(e.message ?: tr("Ответ не отправлен")); false }
        finally { _acting.value = null }
    }
    fun likeComment(cm: Comment) {
        val action = (if (cm.liked) cm.unlikeAction else cm.likeAction) ?: run { Graph.engine.flash(tr("Войдите, чтобы отмечать комментарии")); return }
        fun flip(x: Comment) = if (x.id == cm.id) x.copy(liked = !cm.liked) else x
        _comments.update { c -> c?.copy(items = c.items.map(::flip), replies = c.replies.mapValues { (_, r) -> r.copy(items = r.items.map(::flip)) }) }
        scope.launch {
            try { api.commentAction(action) } catch (e: Exception) {
                _comments.update { c -> c?.copy(items = c.items.map { if (it.id == cm.id) cm else it }, replies = c.replies.mapValues { (_, r) -> r.copy(items = r.items.map { if (it.id == cm.id) cm else it }) }) }
                Graph.engine.flash(e.message ?: tr("Не вышло"))
            }
        }
    }

    // ── действия от аккаунта: сразу на экране, YouTube не принял — вернуть как было ──
    private fun act(id: String, what: String, optimistic: (VState) -> VState, run: suspend () -> Unit, ok: String? = null) {
        if (!account.loggedIn) { Graph.engine.flash(tr("Войдите в аккаунт YouTube — в «Библиотеке»")); return }
        val before = _vstate.value[id] ?: VState()
        _vstate.update { it + (id to optimistic(before)) }
        _acting.value = what
        scope.launch {
            try { run(); ok?.let { Graph.engine.flash(it) } }
            catch (e: Exception) { _vstate.update { it + (id to before) }; Graph.engine.flash(e.message ?: tr("Не вышло")) }
            finally { _acting.value = null }
        }
    }
    fun rate(id: String, kind: String) {
        val cur = _vstate.value[id]?.like
        val want = if ((kind == "like" && cur == "LIKE") || (kind == "dislike" && cur == "DISLIKE")) "none" else kind
        act(id, kind, { it.copy(like = when (want) { "like" -> "LIKE"; "dislike" -> "DISLIKE"; else -> "INDIFFERENT" }) }, { api.rate(id, want) })
    }
    fun subscribe(videoId: String, channelId: String?, name: String?) {
        val ch = channelId ?: run { Graph.engine.flash(tr("Не нашёл канал ролика")); return }
        val on = _vstate.value[videoId]?.subscribed != true
        act(videoId, "sub", { it.copy(subscribed = on) }, { api.subscribe(ch, on) }, if (on) tr("Вы подписались на «{0}»", name ?: tr("канал")) else tr("Вы отписались"))
    }
    fun subscribeChannel(channelId: String) {
        val st = _channel.value ?: return
        val on = st.page?.subscribed != true
        if (!account.loggedIn) { Graph.engine.flash(tr("Войдите в аккаунт YouTube — в «Библиотеке»")); return }
        _channel.update { it?.copy(page = it.page?.copy(subscribed = on)) }
        scope.launch {
            try { api.subscribe(channelId, on); Graph.engine.flash(if (on) tr("Вы подписались") else tr("Вы отписались")) }
            catch (e: Exception) { _channel.update { it?.copy(page = it.page?.copy(subscribed = !on)) }; Graph.engine.flash(e.message ?: tr("Не вышло")) }
        }
    }
    fun watchLater(id: String) {
        val on = _vstate.value[id]?.later != true
        act(id, "later", { it.copy(later = on) }, { api.watchLater(id, on); _feeds.update { it - FeedKey.Later } }, if (on) tr("Добавлено в «Смотреть позже»") else tr("Убрано из «Смотреть позже»"))
    }

    // ── история (только здесь: YouTube о просмотрах не узнаёт) ──
    // ── управление историей: поиск, удаление по одному, очистка, пауза ──
    private var histActions: Map<String, String> = emptyMap()
    /** пауза истории: не записывать ни здесь, ни в YouTube (свой выключатель «Записывать в историю YouTube» — тоже) */
    private val _histPaused = MutableStateFlow(prefs.get("histPaused", false))
    val histPaused: StateFlow<Boolean> = _histPaused.asStateFlow()
    fun setHistPaused(on: Boolean) {
        _histPaused.value = on; prefs.put("histPaused", on)
        Graph.engine.flash(if (on) tr("История на паузе: просмотры не записываются") else tr("История снова записывается"))
    }
    private val _histSearch = MutableStateFlow<Pair<String, FeedState>?>(null)
    val histSearch: StateFlow<Pair<String, FeedState>?> = _histSearch.asStateFlow()
    /** поиск по истории: со входом — поиском YouTube по истории аккаунта, без входа или не вышло — по этому телефону */
    fun searchHistory(q0: String) {
        val q = q0.trim()
        if (q.isEmpty()) { _histSearch.value = null; return }
        fun local() = _history.value.map { it.t }.filter { it.title.contains(q, true) || it.channel?.contains(q, true) == true }
        if (!account.loggedIn) { _histSearch.value = q to FeedState(items = local(), local = true); return }
        _histSearch.value = q to FeedState(loading = true)
        scope.launch {
            val r = try { api.history(query = q).first.items } catch (_: Exception) { null }
            _histSearch.update { if (it?.first != q) it else q to FeedState(items = r ?: local(), local = r == null) }
        }
    }
    /** удалить из истории: с телефона и, если ролик из истории аккаунта, — из неё (ключ «Удалить из истории») */
    fun removeFromHistory(t: Track) {
        _history.update { it.filter { h -> h.t.id != t.id } }; prefs.put("history", _history.value)
        _feeds.update { m -> m[FeedKey.History]?.let { f -> m + (FeedKey.History to f.copy(items = f.items.filter { it.id != t.id })) } ?: m }
        _histSearch.update { it?.let { (q, f) -> q to f.copy(items = f.items.filter { x -> x.id != t.id }) } }
        val tok = t.unhist
        if (tok != null) scope.launch {
            try { api.feedback(tok); Graph.engine.flash(tr("Удалено из истории YouTube")) } catch (e: Exception) { Graph.engine.flash(e.message ?: tr("YouTube не удалил")) }
        } else Graph.engine.flash(tr("Удалено из истории"))
    }
    val canClearAccountHistory get() = histActions["clear"] != null
    /** очистить историю аккаунта YouTube целиком (кнопка сайта «Очистить всю историю просмотра») */
    fun clearAccountHistory() {
        val tok = histActions["clear"] ?: run { Graph.engine.flash(tr("YouTube не дал очистить отсюда — очистите на youtube.com")); return }
        scope.launch {
            try { api.feedback(tok); _hist.value = emptySet(); histAt = 0L; loadFeed(FeedKey.History, force = true); Graph.engine.flash(tr("История YouTube очищена")) }
            catch (e: Exception) { Graph.engine.flash(e.message ?: tr("История не очищена")) }
        }
    }

    fun addHistory(t: Track) {
        if (account.incognito || _histPaused.value) return
        val now = System.currentTimeMillis()
        _history.update { (listOf(Hist(t, now)) + it.filter { h -> h.t.id != t.id }).take(300) }
        prefs.put("history", _history.value)
        _feeds.value[FeedKey.Rec]?.let { if (it.local && now - it.at > 5 * 60_000) _feeds.update { m -> m - FeedKey.Rec } }
    }
    fun clearHistory() { _history.value = emptyList(); prefs.put("history", emptyList<Hist>()); Graph.engine.forgetWatched() }

    // ── аккаунт ──
    private var acctJob: Job? = null
    private var acctAt = 0L
    /**
     * Имя и аватарка аккаунта. Раньше — один запрос при открытии: не вышло (телефон только проснулся, сети ещё нет) —
     * до перезапуска процесса аккаунта не видно. Теперь запомненное видно сразу, запрос повторяется
     * через 3, 10 и 30 с и при каждом возвращении в приложение, пока не придёт; нет имени в ответе — список аккаунтов.
     */
    fun refreshAccount() {
        if (!account.loggedIn || acctJob?.isActive == true) return
        acctJob = scope.launch {
            for (wait in longArrayOf(0, 3_000, 10_000, 30_000)) {
                delay(wait)
                if (!account.loggedIn) return@launch
                try {
                    val info = api.accountInfo() ?: api.accountsList()
                    if (info != null) { account.setInfo(info); account.setProblem(null); acctAt = System.currentTimeMillis(); return@launch }
                    Graph.engine.trace("аккаунт: в ответе YouTube нет имени")
                } catch (e: Exception) {
                    Graph.engine.trace("аккаунт: ${e.message}")
                    if (e.message == tr("YouTube не принял вход. Войдите ещё раз")) return@launch // повтор не поможет — нужен новый вход
                }
            }
        }
    }
    /** включить или выключить инкогнито: всё, что собрано для аккаунта, — заново; выходя — ничего не остаётся */
    fun setIncognito(on: Boolean) {
        account.setIncognito(on)
        if (!on) Graph.engine.leaveIncognito()
        onLoginChanged(keepCache = true)
        Graph.engine.flash(if (on) tr("Инкогнито: ничего не запоминается") else tr("Инкогнито выключен"))
    }

    fun onLoginChanged(keepCache: Boolean = false) {
        _hist.value = emptySet(); histAt = 0L; histDeep = false
        if (!keepCache) { prefs.put("recCache", emptyList<Track>()); account.clearInfo() } // другой аккаунт — его ленту и имя не показывать
        if (!keepCache) {
            // просмотренное до входа остаётся на телефоне; колокольчик прежнего аккаунта — забыть
            settle(Graph.engine.state.value.watched.keys, Graph.engine.positionsSnapshot())
            NotifCenter.clearShade(Graph.app); ntfRead = emptyList(); _bellSeen.value = emptySet(); _bell.value = Bell(); bellAt = 0L
            setNotifs(emptyList())
            prefs.put("ntfPending", emptyList<Notif>())
            for (k in listOf("ntfSeen", "ntfBell", "ntfRead")) prefs.put(k, emptyList<String>())
        }
        _feeds.value = emptyMap()
        _vstate.value = emptyMap()
        _playlists.value = ListState()
        _channels.value = ListState()
        pages.clear()
        _page.value = null
        Graph.engine.state.value.track?.let { onVideo(it) }
        refreshAccount()
        warmHistory()
        backfillHistory()
        try { NotifCenter.schedule(Graph.app) } catch (_: Exception) { } // вошли — проверять колокольчик, вышли — нет
    }

    private fun ttl(k: FeedKey) = if (k == FeedKey.Rec) REC_TTL else FEED_TTL

    companion object {
        const val FEED_TTL = 20 * 60_000L
        /** «Рекомендации» и «Для вас» — не дольше 5 мин (как на Mac): досмотренное где угодно быстро уходит */
        const val REC_TTL = 5 * 60_000L
        const val HIST_TTL = 10 * 60_000L
        private val FALLBACK = mapOf(FeedKey.Rec to ":ytrec", FeedKey.Subs to ":ytsubs", FeedKey.Later to ":ytwatchlater", FeedKey.Liked to ":ytfav", FeedKey.History to ":ythistory")
    }
}
