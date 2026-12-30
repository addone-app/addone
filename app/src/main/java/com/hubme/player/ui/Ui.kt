package com.hubme.player.ui

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hubme.player.Graph
import com.hubme.player.data.Links
import com.hubme.player.data.Track
import com.hubme.player.player.PState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.hubme.player.data.tr

sealed interface Screen {
    data object Home : Screen
    data object Subs : Screen
    data object Queue : Screen
    data object Library : Screen
    /** телевизор: каналы, на которых всё время что-то идёт */
    data object Air : Screen
    data object Search : Screen
    data class Channel(val id: String) : Screen
    data class Playlist(val id: String, val title: String) : Screen
    data object Notifications : Screen
    data object Settings : Screen
    data object Mixes : Screen
    data class Mix(val id: String) : Screen
}

/** как сложен телефон: ровно, «книжкой» (сгиб вертикальный) или «столиком» — режим Flex (сгиб горизонтальный) */
sealed interface Posture {
    data object Flat : Posture
    data class Book(val hingeLeftPx: Int, val hingeRightPx: Int) : Posture
    data class Table(val hingeTopPx: Int, val hingeBottomPx: Int) : Posture
}

data class MenuReq(val t: Track, val queueIndex: Int? = null, val fromHistory: Boolean = false)

/** Состояние интерфейса (одно окно на всё): что открыто, полный экран, «картинка в картинке», сгиб. */
object Ui {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    var watchOpen by mutableStateOf(false)
    var comments by mutableStateOf(false)
    /** пришли из ответа на комментарий: на широком экране комментарии под описанием — прокрутить к ним */
    var toComments by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    /** экран заблокирован (во весь экран): касания не доходят до видео */
    var locked by mutableStateOf(false)
    /** показать замок снова: касание заблокированного экрана или «назад» */
    var lockPoke by mutableLongStateOf(0L)
    /** где в окне было последнее касание (пиксели): рядом с ним открываются меню (TapMenu) */
    @Volatile var tapX = 0
    @Volatile var tapY = 0
    var pip by mutableStateOf(false)
    /** знакомство (Welcome): само — только у нового человека, у обновившихся сразу обычный экран; again — повторили из «Настроек» */
    var welcome by mutableStateOf(!Graph.prefs.get("welcomed", false) && freshInstall())
    var welcomeAgain = false
    /** телефон складной: окно хоть раз сообщило о сгибе (на внешнем экране сгиба нет — тогда по датчику угла) */
    var foldable by mutableStateOf(false)
    private fun freshInstall() = try { Graph.app.packageManager.getPackageInfo(Graph.app.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime } } catch (_: Exception) { false }
    fun showWelcome() { welcomeAgain = true; welcome = true }
    fun endWelcome() { welcome = false; welcomeAgain = false; Graph.prefs.put("welcomed", true) }
    var posture by mutableStateOf<Posture>(Posture.Flat)
    /** был полный экран до того, как телефон сложили «столиком» (Flex) — вернуть его, когда раскроют */
    private var fsBeforeFlex = false

    /** новое положение сгиба: во Flex полный экран уступает виду «видео сверху, управление снизу», как в YouTube */
    fun applyPosture(p: Posture) {
        if (p is Posture.Table && posture !is Posture.Table) {
            if (fullscreen) { fsBeforeFlex = true; fullscreen = false; scope.launch { shrink.snapTo(0f) }; watchOpen = true }
        } else if (p !is Posture.Table && posture is Posture.Table && fsBeforeFlex) {
            fsBeforeFlex = false; fullscreen = true
        }
        posture = p
        if (p !is Posture.Flat) foldable = true
    }
    var menu by mutableStateOf<MenuReq?>(null)
    var settings by mutableStateOf(false)
    var theme by mutableStateOf(Graph.prefs.get("theme", "dark"))
    /** где видео на экране — для плавного входа в «картинку в картинке» */
    var videoRect: Rect? = null
    var replyTo by mutableStateOf<com.hubme.player.data.Comment?>(null)
    /** «Сохранить в плейлист» для этого ролика */
    var saveFor by mutableStateOf<Track?>(null)
    /** список глав ролика */
    var chapters by mutableStateOf(false)
    /** тема YouTube над «Главной»: (название, ключ) */
    var topic by mutableStateOf<Pair<String, String>?>(null)
    /** «Подписки» одного автора (id канала) */
    var subsCh by mutableStateOf<String?>(null)
    /** какую подборку настраивают; для какого ролика открыто «В подборку» */
    var editMix by mutableStateOf<String?>(null)
    var mixFor by mutableStateOf<Track?>(null)
    /** «Скачать…» — выбор качества для этого ролика */
    var dlFor by mutableStateOf<Track?>(null)
    /** выбор устройства для трансляции (Chromecast) */
    var castSheet by mutableStateOf(false)
    /** Flex: тянут шкалу на нижней половине — кадр и время показывает видео на верхней; fine — точная перемотка */
    var flexScrub by mutableStateOf<Long?>(null)
    var flexFine by mutableStateOf(false)
    /** открыто меню у пальца (TapMenu) — кнопки плеера под ним не прячутся */
    var menus by androidx.compose.runtime.mutableIntStateOf(0)

    val top get() = stack.last()
    /** повторное нажатие той же вкладки — к самому верху;
     *  счётчик: списки прокручиваются, когда он меняется */
    var toTop by mutableStateOf(0)

    fun go(s: Screen) {
        val root = s is Screen.Home || s is Screen.Subs || s is Screen.Air || s is Screen.Library
        if (root && !watchOpen && stack.size == 1 && stack[0] == s) { toTop++; return }
        watchOpen = false
        fullscreen = false // уведомление или ссылка на канал при полном экране: иначе экран открывался под видео
        scope.launch { shrink.snapTo(1f) }
        if (root) { stack.clear(); stack.add(s) }
        else if (stack.last() != s) stack.add(s)
    }
    fun back(): Boolean {
        when {
            menu != null -> menu = null
            mixFor != null -> mixFor = null
            dlFor != null -> dlFor = null
            castSheet -> castSheet = false
            editMix != null -> editMix = null
            saveFor != null -> saveFor = null
            chapters -> chapters = false
            settings -> settings = false
            // заблокирован — «Назад» тоже не срабатывает случайно: снять замок можно только им самим
            locked && fullscreen -> { lockPoke = System.currentTimeMillis(); Graph.engine.flash(tr("Экран заблокирован — нажмите на замок")) }
            fullscreen -> fullscreen = false
            comments && watchOpen -> comments = false
            watchOpen -> collapseWatch()
            stack.size > 1 -> stack.removeAt(stack.lastIndex)
            topic != null && top == Screen.Home -> topic = null
            subsCh != null && top == Screen.Subs -> { subsCh = null; Graph.repo.filterSubs(null) }
            Tv.on && top != Screen.Home -> go(Screen.Home) // с пульта: сначала на главную, с главной — выход
            else -> return false
        }
        return true
    }
    /**
     * Насколько ролик свёрнут: 0 — открыт, 1 — сжался в окошко мини-плеера внизу. Видео идёт за пальцем, отпустили —
     * пружиной доезжает до мини-плеера или обратно.
     */
    // порог покоя крошечный: пружина доходит до самого конца, а не обрывается за 1 % — иначе видео в конце прыгало на 10–15 пикселей
    // закрытый ролик — 1 (видео в окошке мини-плеера)
    val shrink = Animatable(1f, visibilityThreshold = 0.0005f)
    /** когда ролик последний раз свернулся — мини-плеер тогда встаёт на место видео, а не выезжает снизу */
    var collapsedAt = 0L
    // сразу на главном потоке (палец не отстаёт) и с часами кадров Android — без них пружина не идёт
    // и с масштабом анимаций из настроек Android: «Отключить анимацию» — свернётся сразу
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + AndroidUiDispatcher.Main[MonotonicFrameClock]!! + object : androidx.compose.ui.MotionDurationScale {
        override val scaleFactor: Float get() = android.provider.Settings.Global.getFloat(Graph.app.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    })
    private val settle = spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = 0.0005f)

    fun openWatch() {
        comments = false
        if (Tv.on) { fullscreen = true; watchOpen = true; scope.launch { shrink.snapTo(0f) }; return }
        scope.launch {
            if (!watchOpen) {
                shrink.snapTo(1f); watchOpen = true
                // два кадра на сборку экрана ролика (описание, комментарии, «Дальше») — и только потом движение:
                // иначе первый, тяжёлый кадр приходится на начало анимации, и она дёргается
                androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }
            }
            shrink.animateTo(0f, settle)
        }
    }
    /** свернуть в мини-плеер — плавно; velocity — с какой скоростью уже тянули (доля в секунду) */
    fun collapseWatch(velocity: Float = 0f) {
        if (!watchOpen) return
        scope.launch {
            // мини-плеер начинает проявляться, когда видео почти на месте (не ждать, пока пружина совсем успокоится);
            // в конце ничего не переключается — видео так и стоит в окошке мини-плеера
            fun done() { if (watchOpen) { collapsedAt = SystemClock.uptimeMillis(); watchOpen = false } }
            shrink.animateTo(1f, settle, initialVelocity = velocity.coerceAtLeast(0f)) { if (value > .97f) done() }
            done()
        }
    }
    /** палец тянет мини-плеер вверх: ролик открывается из окошка мини-плеера и дальше идёт за пальцем */
    fun beginOpenDrag() { comments = false; scope.launch { shrink.snapTo(1f) }; watchOpen = true }
    fun dragTo(k: Float) { scope.launch { shrink.snapTo(k.coerceIn(0f, 1f)) } }
    /** палец отпустили: смахнули — туда, куда смахнули; иначе — свернуть, если протянули заметно, или вернуть */
    fun release(velocity: Float, opening: Boolean) {
        val k = shrink.value
        val close = when {
            velocity > 1.2f -> true
            velocity < -1.2f -> false
            opening -> k > 0.75f
            else -> k > 0.35f
        }
        if (close) collapseWatch(velocity) else scope.launch { shrink.animateTo(0f, settle, initialVelocity = velocity.coerceAtMost(0f)) }
    }
    fun play(t: Track) { Graph.engine.add(listOf(t), "play"); openWatch() }
    fun channel(id: String?) { if (id != null) go(Screen.Channel(id)) }
    fun showComments() { comments = true; toComments = true }
    /** уведомление: ролик, ответ на комментарий — ролик сразу с комментариями, запись канала — канал */
    fun openNotif(n: com.hubme.player.data.Notif) {
        Graph.repo.readNotif(n)
        val t = n.track()
        if (n.reply && t != null && n.link != null) Graph.repo.linkComment(t.id, n.link)
        if (t != null) { play(t); if (n.reply) showComments() } else channel(n.channelId)
    }
    /** ссылка YouTube: ролик или плейлист — играть, канал — открыть его страницу; false — это не ссылка YouTube */
    fun openLink(text: String, mode: String = "play"): Boolean {
        val ch = Links.channel(text)
        if (ch != null) {
            scope.launch { Graph.repo.channelId(ch)?.let { channel(it) } ?: Graph.engine.flash(tr("Канал не открылся: проверьте ссылку и связь")) }
            return true
        }
        if (!Graph.engine.openLink(text, mode)) return false
        // плейлист: экран ролика откроет сам движок, когда придёт список, — до этого показывать нечего
        if (Links.id(Links.find(text) ?: text) != null) openWatch()
        return true
    }
    fun chooseTheme(t: String) { theme = t; Graph.prefs.put("theme", t) }
}

val LocalP = compositionLocalOf { PState() }
/**
 * Состояние плеера как наблюдаемое значение: sel { … } берёт из него одно поле, и то, что им пользуется, собирается
 * заново только когда меняется это поле. Через LocalP каждая карточка ленты и строка списка пересобиралась на любое
 * событие плеера — при открытии ролика их 8–11 подряд, при перемотке — 4 (1.14: «подлагивания»).
 */
val LocalPS = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<PState>> { mutableStateOf(PState()) }
@androidx.compose.runtime.Composable
fun <T> sel(key: Any? = null, pick: (PState) -> T): T {
    val st = LocalPS.current
    return androidx.compose.runtime.remember(st, key) { androidx.compose.runtime.derivedStateOf { pick(st.value) } }.value
}
val LocalWide = compositionLocalOf { false }

fun share(ctx: Context, t: Track, at: Double = 0.0) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Links.watch(t.id, at)).putExtra(Intent.EXTRA_SUBJECT, t.title)
    ctx.startActivity(Intent.createChooser(i, tr("Поделиться")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** метки времени («1:23», «1:02:03») и ссылки в тексте — нажимаются: время — перемотка, ссылка YouTube — в плеере, прочее — в браузере */
fun linkify(text: String, link: androidx.compose.ui.graphics.Color, onTime: ((Double) -> Unit)?, ctx: Context): androidx.compose.ui.text.AnnotatedString {
    val re = Regex("(https?://[^\\s]+)|(?<![\\d:])((\\d{1,2}:)?\\d{1,2}:\\d{2})(?![\\d:])")
    return androidx.compose.ui.text.buildAnnotatedString {
        var at = 0
        for (m in re.findAll(text)) {
            append(text.substring(at, m.range.first))
            val v = m.value
            val style = androidx.compose.ui.text.TextLinkStyles(androidx.compose.ui.text.SpanStyle(color = link))
            if (m.groups[1] != null) {
                val ann = androidx.compose.ui.text.LinkAnnotation.Clickable(v, style) {
                    if (!Ui.openLink(v)) try { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(v)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
                }
                pushLink(ann); append(v); pop()
            } else if (onTime != null) {
                val sec = com.hubme.player.data.clockSecs(v)
                if (sec != null) { pushLink(androidx.compose.ui.text.LinkAnnotation.Clickable(v, style) { onTime(sec) }); append(v); pop() } else append(v)
            } else append(v)
            at = m.range.last + 1
        }
        append(text.substring(at))
    }
}
