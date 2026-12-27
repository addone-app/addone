package com.hubme.player.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import com.composables.icons.lucide.ArrowUpToLine
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.BellOff
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CheckCheck
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Settings2
import com.composables.icons.lucide.X
import com.hubme.player.Graph
import com.hubme.player.data.Notif
import com.hubme.player.data.NotifCenter
import com.hubme.player.data.Taste
import com.hubme.player.data.Updates
import com.hubme.player.data.tr
import java.util.Calendar

/** новое обновление самой aDDone — тоже новость в колокольчике */
@Composable
private fun updateMark(): String? = when (val s = Updates.state.collectAsState().value) { is Updates.St.Found -> "upd${s.r.code}"; is Updates.St.Failed -> "upd${s.r.code}"; else -> null }

/** колокольчик в шапке: число — сколько пришло с тех пор, как его открывали; пришло новое — качнётся один раз */
@Composable
fun BellButton() {
    val h = hx
    val list by Graph.repo.notifs.collectAsState()
    val seen by Graph.repo.bellSeen.collectAsState()
    val upd = updateMark()
    val n = list.count { !it.read && it.id !in seen } + if (upd != null && upd !in seen) 1 else 0
    val swing = remember { Animatable(0f) }
    var was by remember { mutableIntStateOf(n) }
    LaunchedEffect(n) {
        if (n > was) listOf(16f, -13f, 9f, -5f).forEach { swing.animateTo(it, tween(95)) }
        was = n
        swing.animateTo(0f, tween(95))
    }
    Box {
        IconBtn(Lucide.Bell, if (n > 0) tr("Уведомления, новых: {0}", n) else tr("Уведомления"), { Ui.go(Screen.Notifications) },
            Modifier.graphicsLayer { rotationZ = swing.value; transformOrigin = TransformOrigin(.5f, .3f) })
        if (n > 0) Box(
            // кайма цветом страницы отделяет число от самого значка
            Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 2.dp).clip(CircleShape).background(h.page).padding(2.dp)
                .clip(CircleShape).background(h.accent).widthIn(min = 16.dp).heightIn(min = 16.dp).padding(horizontal = 4.dp).clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) { Text(if (n > 9) "9+" else "$n", style = T.small.copy(fontWeight = FontWeight(600)), fontSize = with(LocalDensity.current) { 10.dp.toSp() }, lineHeight = with(LocalDensity.current) { 12.dp.toSp() }, color = h.onAccent, maxLines = 1) }
    }
}

private fun appSettings(ctx: Context) = try {
    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
} catch (_: Exception) { }

/** разрешены ли уведомления (перечитывается при возврате из настроек Android) и как разрешить: вопрос системы, а если
 *  Android его больше не показывает — сразу нужная страница настроек */
@Composable
private fun rememberAllowed(): Pair<Boolean, () -> Unit> {
    val ctx = LocalContext.current
    var ok by remember { mutableStateOf(NotifCenter.allowed(ctx)) }
    var at by remember { mutableStateOf(0L) }
    fun reread() { val now = NotifCenter.allowed(ctx); if (now != ok) { ok = now; try { NotifCenter.schedule(ctx) } catch (_: Exception) { } } }
    LifecycleResumeEffect(Unit) { reread(); onPauseOrDispose { } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        reread()
        if (!yes && android.os.SystemClock.uptimeMillis() - at < 400) appSettings(ctx) // ответ пришёл раньше, чем можно прочесть вопрос: его и не было
    }
    return ok to {
        at = android.os.SystemClock.uptimeMillis()
        if (android.os.Build.VERSION.SDK_INT >= 33) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) else appSettings(ctx)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen() {
    val h = hx
    val ctx = LocalContext.current
    val list by Graph.repo.notifs.collectAsState()
    val bell by Graph.repo.bell.collectAsState()
    val acct by Graph.account.state.collectAsState()
    val upd = updateMark()
    val (allowed, allow) = rememberAllowed()
    var setup by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Notif?>(null) }
    var kind by rememberSaveable { mutableStateOf("all") }
    val signIn = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) }
    var askHidden by remember { mutableStateOf(Graph.prefs.get("ntfAskHidden", false)) }
    LaunchedEffect(acct.loggedIn) { Graph.repo.loadNotifs() }
    // открыли — нового больше нет: число на колокольчике и уведомления в шторке гаснут
    LaunchedEffect(list, upd, Ui.watchOpen) { if (!Ui.watchOpen) { Graph.repo.seenNotifs(upd); NotifCenter.clearShade(ctx) } }

    Column(Modifier.fillMaxSize()) {
        TopBar(tr("Уведомления"), back = true, plain = true) {
            if (list.any { !it.read }) IconBtn(Lucide.CheckCheck, tr("Прочитать все"), { Graph.repo.readAllNotifs() })
            if (acct.loggedIn) IconBtn(Lucide.Settings2, tr("Настройка уведомлений"), { setup = true }, active = setup)
        }
        val both = list.any { it.reply } && list.any { !it.reply }
        val shown = if (!both || kind == "all") list else list.filter { it.reply == (kind == "reply") }
        val groups = remember(shown) { byAge(shown) }
        val st = rememberLazyListState()
        val atEnd by remember { derivedStateOf { st.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= st.layoutInfo.totalItemsCount - 4 } == true } }
        LaunchedEffect(atEnd, bell.next, list.size) { if (atEnd && bell.next != null) Graph.repo.moreNotifs() }
        PullToRefreshBox(isRefreshing = bell.loading && list.isNotEmpty(), onRefresh = { Graph.repo.loadNotifs() }, modifier = Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = st, contentPadding = PaddingValues(bottom = 96.dp)) {
                // одним блоком: список держится за первую видимую строку, и всё, что появилось бы над ней отдельно, ушло бы за край
                item(key = "top") {
                    Column {
                        UpdateCard(false, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        if (acct.loggedIn && !allowed && NotifCenter.mode != "off" && !askHidden) AskCard(allow) { askHidden = true; Graph.prefs.put("ntfAskHidden", true) }
                        // не обновилось, но прежний список на месте — сказать, а не молчать
                        if (acct.loggedIn && list.isNotEmpty() && bell.err != null) Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(bell.err!!, style = T.meta, color = h.dangerInk, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            if (bell.login) Btn(tr("Войти"), signIn, small = true) else Btn(tr("Повторить"), { Graph.repo.loadNotifs() }, small = true)
                        }
                        if (both) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("all" to tr("Все"), "video" to tr("Каналы"), "reply" to tr("Ответы")).forEach { (k, l) -> Chip(l, kind == k) { kind = k } }
                        }
                    }
                }
                when {
                    !acct.loggedIn -> item { Empty(tr("Войдите, чтобы видеть уведомления"), tr("Новые ролики подписок и ответы на комментарии приходят из вашего аккаунта YouTube."), tr("Войти"), signIn) }
                    list.isEmpty() && bell.loading -> item { Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) { CardSkeleton(6, compact = true) } }
                    list.isEmpty() && bell.err != null -> item { if (bell.login) Empty(bell.err!!, null, tr("Войти"), signIn) else Empty(bell.err!!, null, tr("Повторить"), { Graph.repo.loadNotifs() }) }
                    list.isEmpty() -> item { Empty(tr("Уведомлений нет"), tr("Сюда приходят новые ролики каналов с включённым колокольчиком и ответы на ваши комментарии.")) }
                }
                if (acct.loggedIn) groups.forEach { (g, xs) ->
                    item(key = "g$g") { SectionTitle(when (g) { 0 -> tr("Сегодня"); 1 -> tr("На этой неделе"); else -> tr("Раньше") }, Modifier.padding(top = 4.dp)) }
                    items(xs, key = { it.id }) { n -> NotifRow(n, Modifier.animateItem(), { Ui.openNotif(n) }, { menu = n }) }
                }
                if (bell.more) item(key = "more") { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Spinner() } }
            }
        }
    }
    menu?.let { n -> NotifMenu(n) { menu = null } }
    if (setup) NotifSetup { setup = false }
}

/** сегодня, на этой неделе, раньше; ночью «3 часа назад» — ещё сегодня, хотя календарный день уже другой */
internal fun byAge(list: List<Notif>, now: Long = System.currentTimeMillis()): List<Pair<Int, List<Notif>>> {
    val midnight = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val today = minOf(midnight, now - 12 * 3_600_000L)
    return list.groupBy { n ->
        val at = if (n.at > 0) n.at else now - ((Taste.ageHours(n.time) ?: 0f) * 3_600_000f).toLong()
        if (at >= today) 0 else if (at >= midnight - 6 * 86_400_000L) 1 else 2
    }.toSortedMap().toList()
}

/** «показывать на телефоне?» — карточкой, а не системным окном с порога */
@Composable
private fun AskCard(allow: () -> Unit, hide: () -> Unit) {
    val h = hx
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().card(h).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Bell, null, Modifier.size(20.dp), tint = h.link)
            Text(tr("Показывать новое на телефоне?"), style = T.h2, color = h.ink, modifier = Modifier.weight(1f).padding(start = 10.dp))
            IconBtn(Lucide.X, tr("Не сейчас"), hide)
        }
        Text(tr("Новый ролик или ответ придёт в шторку. Ночью — без звука."), style = T.meta, color = h.ink2, modifier = Modifier.padding(end = 10.dp))
        Btn(tr("Включить"), allow, Modifier.padding(top = 10.dp).heightIn(min = 44.dp), kind = BtnKind.Primary)
    }
}

/** строка: обложка, название, канал и время; непрочитанное — точкой на поле и ярким названием */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotifRow(n: Notif, modifier: Modifier, onOpen: () -> Unit, onMenu: () -> Unit) {
    val h = hx
    val state = if (n.read) tr("прочитано") else tr("новое")
    Row(
        modifier.fillMaxWidth().semantics { stateDescription = state }.combinedClickable(onClick = onOpen, onLongClick = onMenu).padding(top = 7.dp, bottom = 7.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(16.dp), contentAlignment = Alignment.Center) { if (!n.read) Box(Modifier.size(7.dp).clip(CircleShape).background(h.accent)) }
        val t = n.track()
        Box(Modifier.width(if (LocalWide.current) 128.dp else 118.dp).alpha(if (n.read) .72f else 1f)) {
            if (t != null) Thumb(t.copy(thumb = n.thumb), radius = 8.dp)
            else Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(h.surface), contentAlignment = Alignment.Center) {
                if (n.thumb != null) AsyncImage(n.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) else Avatar(n.avatar, n.channel, 40.dp)
            }
            // ответ на комментарий: кто ответил — поверх обложки того ролика
            if (n.reply) Box(Modifier.align(Alignment.BottomStart).padding(5.dp).size(26.dp).clip(CircleShape).background(h.accent), contentAlignment = Alignment.Center) {
                Icon(Lucide.MessageCircle, null, Modifier.size(14.dp), tint = h.onAccent)
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(n.head, style = T.row.copy(fontSize = 13.5.sp, fontWeight = FontWeight(if (n.read) 400 else 600)), color = if (n.read) h.ink2 else h.ink, maxLines = if (n.title == null) 3 else 2, overflow = TextOverflow.Ellipsis)
            val what = when { n.live -> tr("эфир"); n.post -> tr("запись"); else -> null }
            val tail = listOfNotNull(what, n.time).joinToString(" · ")
            val who = n.channel.takeIf { n.title != null }
            // на внешнем экране в одну строку влезала бы одна буква канала — там время ниже, своей строкой
            val two = !LocalWide.current && who != null
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (n.avatar != null && t != null) Box(Modifier.padding(end = 6.dp)) { Avatar(n.avatar, n.channel, 18.dp) }
                // время — всегда целиком: сжимается имя канала
                if (who != null) Text(who, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (tail.isNotEmpty() && !two) Text((if (who != null) " · " else "") + tail, style = T.meta, color = h.faint, maxLines = 1)
            }
            if (two && tail.isNotEmpty()) Text(tail, style = T.meta, color = h.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
        }
        IconBtn(Lucide.EllipsisVertical, tr("Ещё"), onMenu, size = 40.dp, iconSize = 18.dp)
    }
}

/** ⋮ у уведомления */
@Composable
private fun NotifMenu(n: Notif, onDismiss: () -> Unit) {
    val t = n.track()
    val r = Graph.repo
    val items = buildList {
        if (t != null) {
            val named = if (t.title.isBlank()) t.copy(title = tr("Ролик")) else t
            add(MenuItem(tr("Играть следующим"), Lucide.ArrowUpToLine) { Graph.engine.playNext(named); r.readNotif(n) })
            add(MenuItem(tr("В очередь"), Lucide.ListPlus) { Graph.engine.add(listOf(named), "queue"); r.readNotif(n) })
            add(MenuItem(if (r.vstate.value[t.id]?.later == true) tr("Убрать из «Смотреть позже»") else tr("Смотреть позже"), Lucide.Clock) { r.watchLater(t.id); r.readNotif(n) })
        }
        if (!n.read) add(MenuItem(tr("Отметить прочитанным"), Lucide.Check) { r.readNotif(n) })
        if (n.hide != null) add(MenuItem(tr("Скрыть уведомление"), Lucide.EyeOff) { r.hideNotif(n) })
        if (n.mute != null) add(MenuItem(if (n.channel != null) tr("Не присылать от «{0}»", n.channel) else tr("Не присылать от этого канала"), Lucide.BellOff,
            hint = tr("вернуть — колокольчиком у канала на YouTube")) { r.muteNotif(n) })
    }
    SheetMenu(null, items, onDismiss)
}

/** настройка уведомлений — у пальца, из колокольчика и из «Настроек» */
@Composable
fun NotifSetup(onDismiss: () -> Unit) {
    val h = hx
    val ctx = LocalContext.current
    val (allowed, allow) = rememberAllowed()
    var mode by remember { mutableStateOf(NotifCenter.mode) }
    var quiet by remember { mutableStateOf(NotifCenter.quiet) }
    var digest by remember { mutableStateOf(NotifCenter.digest) }
    TapMenu(onDismiss, width = 340.dp) {
        Text(tr("Уведомления на телефоне"), style = T.h2, color = h.ink, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        if (!allowed) Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 8.dp)) {
            Text(tr("Android сейчас их не показывает"), style = T.meta, color = h.dangerInk)
            Btn(tr("Разрешить"), allow, Modifier.padding(top = 8.dp).heightIn(min = 44.dp), kind = BtnKind.Primary)
        }
        listOf(
            Triple("all", tr("Все новые"), tr("ролики каналов и ответы")),
            Triple("replies", tr("Только ответы и упоминания"), null),
            Triple("off", tr("Не присылать"), tr("в колокольчике они останутся")),
        ).forEach { (v, l, hint) ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { mode = v; NotifCenter.setMode(v); if (v != "off" && !allowed) allow() }.padding(horizontal = 18.dp, vertical = 11.dp).heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l, style = T.body.copy(fontSize = 15.sp), color = h.ink)
                    if (hint != null) Text(hint, style = T.meta, color = h.faint, modifier = Modifier.padding(top = 2.dp))
                }
                if (mode == v) Icon(Lucide.Check, null, Modifier.padding(start = 8.dp).size(18.dp), tint = h.link)
            }
        }
        val on = mode != "off"
        Divider(Modifier.padding(vertical = 6.dp))
        SwitchLine(tr("Тихие часы"), tr("с 23:00 до 8:00 — без звука"), quiet, on) { quiet = it; NotifCenter.setQuiet(it) }
        SwitchLine(tr("Одним разом в {0}:00", NotifCenter.DIGEST_HOUR), tr("одно уведомление за день вместо отдельных"), digest, on) { digest = it; NotifCenter.setDigest(it) }
        Divider(Modifier.padding(vertical = 6.dp))
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onDismiss(); appSettings(ctx) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Звук и вид в настройках Android"), style = T.body.copy(fontSize = 15.sp), color = h.ink, modifier = Modifier.weight(1f))
            Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = h.faint)
        }
        Text(tr("Какие каналы присылают новое, решает колокольчик у канала на YouTube. Проверяем раз в 15 минут, ночью — раз в час."), style = T.meta, color = h.faint, modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 8.dp))
    }
}

@Composable
private fun SwitchLine(title: String, hint: String, on: Boolean, enabled: Boolean, set: (Boolean) -> Unit) {
    val h = hx
    Row(Modifier.fillMaxWidth().alpha(if (enabled) 1f else .45f).clickable(enabled = enabled, role = Role.Switch) { set(!on) }.padding(start = 18.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = T.body.copy(fontSize = 15.sp), color = h.ink)
            Text(hint, style = T.meta, color = h.faint, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(checked = on, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
    }
}

/** строка «Настроек»: что сейчас присылается */
@Composable
fun NotifSettingsRow() {
    val h = hx
    var open by remember { mutableStateOf(false) }
    val (allowed, _) = rememberAllowed()
    val now = if (!allowed) tr("Android сейчас их не показывает") else when (NotifCenter.mode) {
        "off" -> tr("не присылаются"); "replies" -> tr("только ответы и упоминания")
        else -> if (NotifCenter.digest) tr("раз в день, в {0}:00", NotifCenter.DIGEST_HOUR) else tr("все новые")
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(tr("Уведомления"), style = T.body, color = h.ink)
            Text(now, style = T.meta, color = if (allowed) h.faint else h.dangerInk)
        }
        Btn(tr("Настроить"), { open = true }, small = true)
    }
    if (open) NotifSetup { open = false }
}
