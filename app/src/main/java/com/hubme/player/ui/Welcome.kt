package com.hubme.player.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Cast
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.LogIn
import com.composables.icons.lucide.Captions
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Settings2
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ArrowLeft
import androidx.compose.foundation.layout.Spacer
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Plane
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.UserRound
import com.hubme.player.Graph
import com.hubme.player.R
import com.hubme.player.data.Fmt
import kotlinx.coroutines.launch
import com.hubme.player.data.tr

/**
 * Знакомство при первом запуске — про сам плеер и для любого телефона (до 1.26 экран был и про складные). Обещаем только то, что плеер умеет:
 * каждый экран показывает настоящую функцию в движении. Повторить — «Настройки» → «Знакомство».
 */
private enum class Page { Ads, Away, Tv, Feed, Touch, Account }

/** Крупный шрифт Android здесь растёт не больше чем на четверть: иначе на узком экране слова и карточки не помещаются */
@Composable
fun Welcome() {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(1.25f))) { WelcomePages() }
}

@Composable
private fun WelcomePages() {
    val h = hx
    val ctx = LocalContext.current
    val acct by Graph.account.state.collectAsState()
    // на телевизоре — без «в кармане» и трансляции, вместо жестов — кнопки пульта
    val pages = if (Tv.on) listOf(Page.Ads, Page.Touch, Page.Feed, Page.Account) else Page.entries
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val was = remember { acct.loggedIn }
    // вошли — знакомство закончено
    LaunchedEffect(acct.loggedIn) { if (acct.loggedIn && !was) Ui.endWelcome() }
    fun go(i: Int) { scope.launch { pager.animateScrollToPage(i.coerceIn(0, pages.lastIndex)) } }
    BackHandler(pager.currentPage > 0 || Ui.welcomeAgain) { if (pager.currentPage > 0) go(pager.currentPage - 1) else Ui.endWelcome() }

    /**
     * Одна сетка на все экраны: размер
     * картинки и её верх считаются здесь один раз, заголовок — всегда под ней на одном расстоянии, нижний ряд — одной высоты.
     */
    BoxWithConstraints(Modifier.fillMaxSize().background(h.page).statusBarsPadding().navigationBarsPadding()) {
        val font = LocalDensity.current.fontScale
        val table = Ui.posture is Posture.Table
        val wide = maxWidth >= 600.dp
        val side = !table && (Ui.posture is Posture.Book || (wide && maxWidth > maxHeight))
        val head = if (maxHeight < (if (wide) 360.dp else 640.dp)) 0.dp else 48.dp
        val bar = 72.dp
        val area = maxHeight - head - bar
        val words = if (side || table) 0.dp else minOf((if (wide) 200.dp else 256.dp) * font, area * .62f)
        val stageW = minOf((if (side) maxWidth / 2 else maxWidth) - 48.dp, 560.dp)
        val stageH = when {
            table -> maxHeight / 2 - head - 24.dp
            side -> minOf(stageW * .9f, area - 16.dp)
            else -> minOf(stageW * (if (wide) .61f else 1.1f), area - words - 40.dp)
        }
        val top = when { table -> 8.dp; side -> (area - stageH) / 2; else -> ((area - stageH - 24.dp - words) / 2).coerceAtLeast(8.dp) }
        val last = pager.currentPage == pages.lastIndex
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (head > 0.dp) Row((if (side) Modifier.fillMaxWidth().padding(horizontal = 24.dp) else Modifier.width(stageW)).height(head), verticalAlignment = Alignment.CenterVertically) {
                Mark(Modifier.size(24.dp))
                Text("aDDone", style = T.title.copy(fontSize = 18.sp), color = h.ink, modifier = Modifier.padding(start = 8.dp).weight(1f))
                LangPick(T.label)
            }
            HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 0) { i ->
                // соседний экран не оживает, пока до него не дошли
                val live = pager.settledPage == i || pager.targetPage == i
                val pg = pages[i]
                val phase = if (pg == Page.Touch && live) touchPhase() else 0f
                val stage: @Composable () -> Unit = {
                    Box(Modifier.size(stageW, stageH).clip(RoundedCornerShape(20.dp)).then(if (pg == Page.Account) Modifier else Modifier.clearAndSetSemantics { })) {
                        // картинка — в размер места, а не шрифта
                        val d = LocalDensity.current
                        // места мало (маленький телефон, крупный шрифт) — картинка уменьшается целиком, а не обрезается
                        val k = if (pg == Page.Account) 1f else (stageH / 230.dp).coerceIn(.4f, 1f)
                        CompositionLocalProvider(LocalDensity provides Density(d.density * k, d.fontScale.coerceAtMost(1.1f))) { if (live) Scene(pg, phase) else Box(Modifier.fillMaxSize().background(h.surface2)) }
                    }
                }
                val about: @Composable (Modifier) -> Unit = { m -> Column(m.verticalScroll(rememberScrollState())) { About(pg, phase, acct.loggedIn, acct.info?.name) } }
                if (side) Row(Modifier.fillMaxSize().padding(top = top)) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { stage() }
                    about(Modifier.weight(1f).padding(end = 32.dp, start = 8.dp))
                } else Column(Modifier.fillMaxSize().padding(top = top), horizontalAlignment = Alignment.CenterHorizontally) {
                    stage()
                    about(Modifier.padding(top = if (table) 32.dp else 24.dp).width(stageW).weight(1f))
                }
            }
            // точки и «Дальше»; на последнем экране вместо них — выбор. Высота одна и та же
            Box((if (side) Modifier.fillMaxWidth().padding(horizontal = 24.dp) else Modifier.width(stageW)).height(bar), contentAlignment = Alignment.Center) {
                if (!last) Row(verticalAlignment = Alignment.CenterVertically) {
                    Btn(tr("Пропустить"), { Ui.endWelcome() }, Modifier.heightIn(min = 48.dp), kind = BtnKind.Secondary)
                    Row(Modifier.weight(1f).clearAndSetSemantics { }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        pages.indices.forEach { k ->
                            val on = k == pager.currentPage
                            val w by animateDpAsState(if (on) 20.dp else 6.dp, label = "dot")
                            val c by animateColorAsState(if (on) h.accent else h.faint.copy(alpha = .5f), label = "dotC")
                            Box(Modifier.padding(horizontal = 3.dp).size(w, 6.dp).clip(CircleShape).background(c))
                        }
                    }
                    Btn(tr("Далее"), { go(pager.currentPage + 1) }, Modifier.tvFirst(Unit).heightIn(min = 48.dp), kind = BtnKind.Primary)
                } else {
                    val signIn = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) }
                    val out = if (wide) tr("Продолжить без аккаунта") else tr("Без аккаунта")
                    when {
                        acct.loggedIn -> Btn(tr("Готово"), { Ui.endWelcome() }, Modifier.tvFirst(Unit).fillMaxWidth().heightIn(min = 48.dp), kind = BtnKind.Primary)
                        else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Btn(out, { Ui.endWelcome() }, Modifier.tvFirst(Unit).weight(1f).heightIn(min = 48.dp))
                            Btn(if (wide) tr("Войти в YouTube") else tr("Войти"), signIn, Modifier.weight(1f).heightIn(min = 48.dp), kind = BtnKind.Primary, icon = Lucide.LogIn)
                        }
                    }
                }
            }
        }
    }
}

// ── слова ──
@Composable
private fun Title(t: String) = Text(t, style = T.title.copy(fontSize = 24.sp, lineHeight = 30.sp), color = hx.ink, modifier = Modifier.semantics { heading() },
    // на всех страницах и языках — одна строка: иначе слова под заголовком стоят на разной высоте
    maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(17.sp, 24.sp, .5.sp))
@Composable
private fun Body(t: String, color: Color = hx.ink2, top: Dp = 8.dp) = Text(t, style = T.body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = color, modifier = Modifier.padding(top = top))

@Composable
private fun About(pg: Page, phase: Float, logged: Boolean, name: String?) {
    val h = hx
    when (pg) {
        Page.Ads -> {
            Title(tr("YouTube без рекламы"))
            Body(tr("Её нет ни перед роликом, ни посреди него. Всё бесплатно, качество — до 4K."))
            val on = LocalP.current.skipAds
            Row(Modifier.padding(top = 14.dp).fillMaxWidth().card(h).clickable { Graph.engine.setSkipAds(!on) }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(tr("Пропускать рекламу авторов"), style = T.row, color = h.ink)
                    Text(tr("по отметкам зрителей SponsorBlock: сервис видит IP-адрес, но не ролик"), style = T.meta, color = h.faint)
                }
                Switch(checked = on, onCheckedChange = if (Tv.on) null else ({ Graph.engine.setSkipAds(it) }),
                    colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
            }
        }
        Page.Away -> {
            Title(tr("Играет и в фоне"))
            Body(tr("Погасите экран — звук не прервётся, кнопки — на экране блокировки и в наушниках. В дорогу ролик можно скачать и смотреть без интернета."))
        }
        Page.Tv -> {
            Title(tr("Смотрите на телевизоре"))
            Body(tr("Коснитесь значка трансляции — и ролик пойдёт на телевизор в той же сети Wi-Fi. На Samsung и других с DLNA — до 4K, на Chromecast — до 1080p. Телефон станет пультом."))
        }
        Page.Feed -> {
            Title(tr("Лента под ваш вкус"))
            Body(tr("Рекомендации складываются прямо на устройстве из того, что вы смотрите. Аккаунт для этого не нужен, а Shorts в ленте нет."))
        }
        Page.Touch -> {
            Title(if (Tv.on) tr("Управление с пульта") else tr("Всё под пальцем"))
            val now = phase.toInt()
            (if (Tv.on) listOf(tr("ОК — пауза и продолжение"), tr("Влево и вправо — перемотка на 10 секунд"), tr("Вверх и вниз — качество, скорость, субтитры"), tr("Назад — описание и следующие ролики"), tr("Держите ОК на ролике — меню"))
            else listOf(tr("Два касания у края — перемотка на 10 секунд"), tr("Держите палец — скорость\u00A02×, потяните вниз — останется"), tr("Во весь экран ведите вверх-вниз: слева яркость, справа громкость"), tr("Потяните вниз — ролик свернётся, и можно искать дальше"))).forEachIndexed { i, t ->
                val c by animateColorAsState(if (now == i) h.ink else h.faint, label = "line")
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (now == i) h.accent else h.line))
                    Text(t, style = T.body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = c, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        Page.Account -> {
            Title(if (logged) tr("Вы вошли{0}", name?.let { tr(" как {0}", it) } ?: "") else tr("Можно и без аккаунта"))
            Body(if (logged) tr("Всё готово — подписки и рекомендации уже ваши.") else tr("Войти можно и позже, в «Библиотеке». Вход хранится только на этом устройстве. YouTube не одобряет сторонние плееры — лучше входить запасным аккаунтом."))
        }
    }
}

// ── сцены: кадры — «Big Buck Bunny», «Sintel», «Tears of Steel» (CC BY 3.0) и «Spring» (CC BY 4.0), © Blender Foundation ──
@Composable
private fun Scene(pg: Page, phase: Float) = when (pg) {
    Page.Ads -> AdsScene()
    Page.Away -> LockScene()
    Page.Tv -> TvScene()
    Page.Feed -> FeedScene()
    Page.Touch -> if (Tv.on) RemoteScene(phase) else TouchScene(phase)
    Page.Account -> AccountScene()
}

/** 0…to по кругу за ms; «Отключить анимацию» в Android — стоит на месте */
@Composable
private fun loop(ms: Int, to: Float = 1f): Float {
    val t by rememberInfiniteTransition(label = "scene").animateFloat(0f, to, infiniteRepeatable(tween(ms, easing = LinearEasing)), label = "t")
    return t
}
/** плавно 0→1 на отрезке a…b */
private fun ramp(t: Float, a: Float, b: Float): Float { val x = ((t - a) / (b - a)).coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

@Composable
private fun Frame(modifier: Modifier = Modifier, r: Dp = 16.dp, img: Int = R.drawable.welcome_frame, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.clip(RoundedCornerShape(r)).background(Color.Black)) {
        Image(painterResource(img), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        content()
    }
}

@Composable
private fun Bar(p: Float, ad: ClosedFloatingPointRange<Float>?, modifier: Modifier = Modifier, back: Color = Color.White.copy(alpha = .3f)) {
    val h = hx
    BoxWithConstraints(modifier.fillMaxWidth().height(14.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(back))
        Box(Modifier.width(maxWidth * p).height(4.dp).clip(CircleShape).background(h.accent))
        if (ad != null) Box(Modifier.offset(x = maxWidth * ad.start).width(maxWidth * (ad.endInclusive - ad.start)).height(4.dp).background(Color(0xFFF5C451)))
        Box(Modifier.offset(x = maxWidth * p - 7.dp).size(14.dp).clip(CircleShape).background(h.accent))
    }
}

/** ролик идёт; пропуск включён — у жёлтого отрезка бегунок перескакивает, как в плеере */
@Composable
private fun AdsScene() {
    val on = LocalP.current.skipAds
    val t = loop(7_000)
    val a = .44f; val len = .18f
    val raw = .22f + t * .5f
    val p = if (on && raw >= a) raw + len else raw
    Frame(Modifier.fillMaxSize(), 20.dp) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(84.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f)))))
        Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("${Fmt.clock(p * 634.0)} / 10:34", style = T.data, color = Color.White)
            Bar(p, if (on) a..(a + len) else null, Modifier.padding(top = 4.dp))
        }
        val note = if (on) ramp(raw, a, a + .02f) * (1f - ramp(raw, a + .17f, a + .2f)) else 0f
        Text(tr("Реклама пропущена · {0}", Fmt.clock(len * 634.0)), style = T.label, color = hx.ink, modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp).graphicsLayer { alpha = note; translationY = (1f - note) * -12.dp.toPx() }.clip(CircleShape).background(hx.surface).padding(horizontal = 14.dp, vertical = 7.dp))
    }
}

/** экран блокировки: гаснет, а ролик играет дальше */
@Composable
private fun LockScene() {
    val h = hx
    val t = loop(9_000)
    val off = ramp(t, .32f, .4f) * (1f - ramp(t, .84f, .9f))
    val time = remember { java.text.SimpleDateFormat("H:mm", java.util.Locale.getDefault()).format(java.util.Date()) }
    val day = remember { java.text.SimpleDateFormat("EEEE, d MMMM", com.hubme.player.data.Lang.locale).format(java.util.Date()) }
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0B0D)).border(1.dp, Color(0xFF2E333B), RoundedCornerShape(20.dp))) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - off }.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 10.dp)) {
                Text(time, style = T.title.copy(fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight(500)), color = Color.White)
                Text(day, style = T.meta, color = Color.White.copy(alpha = .7f))
            }
            Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF1E2126)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Frame(Modifier.size(64.dp, 36.dp), 6.dp)
                    Column(Modifier.padding(start = 10.dp)) {
                        Text("Big Buck Bunny", style = T.label, color = Color.White, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lucide.Check, null, Modifier.padding(end = 4.dp).size(13.dp), tint = h.link)
                            Text(tr("Скачано"), style = T.meta, color = Color.White.copy(alpha = .7f), maxLines = 1)
                        }
                    }
                }
                Bar(.3f + t * .06f, null, Modifier.padding(vertical = 6.dp))
                Buttons(Color.White, 34.dp)
            }
        }
        Icon(Lucide.Plane, null, Modifier.align(Alignment.TopEnd).padding(14.dp).size(16.dp).graphicsLayer { alpha = 1f - off }, tint = Color.White.copy(alpha = .7f))
        // погасший экран: видно только, что звук идёт
        Row(Modifier.align(Alignment.Center).graphicsLayer { alpha = off }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(7) { i ->
                val v = .25f + .75f * kotlin.math.abs(kotlin.math.sin(t * 46f + i * 1.7f) * kotlin.math.cos(t * 19f + i))
                Box(Modifier.width(5.dp).height(44.dp * v).clip(CircleShape).background(hx.accent))
            }
        }
    }
}

/** ⏮ −10 ❚❚ +10 ⏭ — как в плеере, только картинкой */
@Composable
private fun Buttons(tint: Color, play: Dp, modifier: Modifier = Modifier.fillMaxWidth()) {
    val h = hx
    val i = play * .55f
    Row(modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        @Composable fun ic(v: ImageVector) = Icon(v, null, Modifier.size(i), tint = tint)
        ic(Lucide.SkipBack); ic(Lucide.RotateCcw)
        Box(Modifier.size(play).clip(CircleShape).background(h.accent), contentAlignment = Alignment.Center) { Icon(Lucide.Pause, null, Modifier.size(i), tint = h.onAccent) }
        ic(Lucide.RotateCw); ic(Lucide.SkipForward)
    }
}

/** четыре жеста по очереди: целая часть — какой, дробная — насколько прошёл */
@Composable
private fun touchPhase(): Float = if (Tv.on) loop(14_000, 4.999f) else loop(11_200, 3.999f)

@Composable
private fun TouchScene(phase: Float) {
    val k = phase.toInt(); val t = phase - k
    BoxWithConstraints(Modifier.fillMaxSize().background(hx.surface2)) {
        val w = maxWidth; val sh = maxHeight; val fh = minOf(w * 9f / 16f, sh * .72f)
        // под роликом — название, как на экране ролика
        // свернулся в угол — под ним лента
        val down = if (k == 3) ramp(t, .2f, .6f) * (1f - ramp(t, .92f, 1f)) else 0f
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = down }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) { Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(w * .3f, w * .3f * 9f / 16f).clip(RoundedCornerShape(8.dp)).background(hx.segOn))
                Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(w * .5f, 10.dp).clip(CircleShape).background(hx.segOn)); Box(Modifier.size(w * .32f, 8.dp).clip(CircleShape).background(hx.seg))
                }
            } }
        }
        Column(Modifier.padding(top = fh).padding(16.dp).graphicsLayer { alpha = 1f - down }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(w * .62f, 12.dp).clip(CircleShape).background(hx.segOn)); Box(Modifier.size(w * .36f, 9.dp).clip(CircleShape).background(hx.seg))
        }
        Frame(Modifier.width(w).height(fh).graphicsLayer {
            transformOrigin = TransformOrigin(1f, 1f)
            val s = 1f - down * .56f; scaleX = s; scaleY = s
            translationY = down * (sh - fh - 12.dp).toPx(); translationX = -down * 12.dp.toPx()
        }, 14.dp) {
            if (k == 0) {
                // второй тычок — и перемотка
                val go = ramp(t, .34f, .42f) * (1f - ramp(t, .8f, .95f))
                Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(w * .36f).graphicsLayer { alpha = go }.clip(RoundedCornerShape(topStartPercent = 100, bottomStartPercent = 100)).background(Color.White.copy(alpha = .24f)), contentAlignment = Alignment.Center) {
                    Text(tr("+10 с"), style = T.title, color = Color.White)
                }
            }
            if (k == 2) {
                // палец вверх по левому краю — светлее
                val lit = .3f + .6f * ramp(t, .25f, .7f); val on = ramp(t, .1f, .18f) * (1f - ramp(t, .9f, .98f))
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = on * (1f - lit) * .75f }.background(Color.Black))
                Row(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).graphicsLayer { alpha = on }.clip(CircleShape).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.Sun, null, Modifier.size(18.dp), tint = Color.White)
                    Box(Modifier.padding(start = 10.dp).size(96.dp, 4.dp).clip(CircleShape).background(Color.White.copy(alpha = .3f))) { Box(Modifier.fillMaxHeight().width(96.dp * lit).background(Color.White)) }
                }
            }
            if (k == 1) {
                val on = ramp(t, .22f, .3f) * (1f - ramp(t, .85f, .93f))
                Text("2×", style = T.title, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp).graphicsLayer { alpha = on }.clip(CircleShape).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 16.dp, vertical = 5.dp))
            }
        }
        // палец
        val slide = ramp(t, .25f, .7f)
        val press = when (k) { 0 -> maxOf(1f - kotlin.math.abs(t - .22f) / .05f, 1f - kotlin.math.abs(t - .36f) / .05f, 0f); 1, 2 -> ramp(t, .08f, .16f) * (1f - ramp(t, .85f, .93f)); else -> ramp(t, .08f, .18f) * (1f - ramp(t, .62f, .7f)) }
        val seen = ramp(t, .02f, .1f) * (1f - ramp(t, if (k == 3) .68f else .88f, if (k == 3) .78f else .98f))
        val x = when (k) { 0 -> .82f; 1 -> .4f; 2 -> .18f; else -> .55f }
        val y = when (k) { 3 -> .22f + .5f * ramp(t, .2f, .6f); 2 -> .8f - .5f * slide; else -> .72f }
        Box(Modifier.offset(x = w * x - 22.dp, y = (if (k == 3) sh else fh) * y - 22.dp).size(44.dp).graphicsLayer { alpha = seen; val s = 1.15f - press * .3f; scaleX = s; scaleY = s }.clip(CircleShape).background(Color.White.copy(alpha = .35f + press * .35f)).border(2.dp, Color.White, CircleShape))
    }
}

/** ролик уходит с телефона на телевизор, а на телефоне остаётся пульт */
@Composable
private fun TvScene() {
    val h = hx
    val t = loop(8_500)
    val tap = (1f - kotlin.math.abs(t - .16f) / .07f).coerceAtLeast(0f)
    val fly = ramp(t, .2f, .36f) * (1f - ramp(t, .93f, .99f))
    val edge = Color(0xFF3A4049)
    BoxWithConstraints(Modifier.fillMaxSize().background(h.surface2)) {
        val w = maxWidth; val sh = maxHeight
        // высокое место — телефон под телевизором, широкое — рядом
        val under = sh > w * .8f
        val ph = if (under) sh * .45f else sh * .62f; val pw = ph * .52f
        val tw = if (under) minOf(w - 40.dp, (sh - ph - 62.dp) * 16f / 9f) else minOf(w - pw - 64.dp, sh * .68f * 16f / 9f)
        val th = tw * 9f / 16f
        val tx = if (under) (w - tw) / 2 else (w - tw - pw - 24.dp) / 2
        val ty = if (under) (sh - th - ph - 30.dp) / 2 else (sh - th - 14.dp) / 2
        val px = if (under) (w - pw) / 2 else tx + tw + 24.dp
        val py = if (under) ty + th + 30.dp else ty + th + 14.dp - ph
        // телевизор на подставке
        Box(Modifier.offset(tx + tw * .5f - 5.dp, ty + th).size(10.dp, 11.dp).background(edge))
        Box(Modifier.offset(tx + tw * .36f, ty + th + 11.dp).size(tw * .28f, 3.dp).clip(CircleShape).background(edge))
        Box(Modifier.offset(tx, ty).size(tw, th).clip(RoundedCornerShape(8.dp)).background(Color.Black).border(2.dp, edge, RoundedCornerShape(8.dp)))
        // телефон
        val body = RoundedCornerShape(14.dp)
        Box(Modifier.offset(px, py).size(pw, ph).clip(body).background(h.page).border(2.dp, edge, body)) {
            val fh = (pw - 4.dp) * 9f / 16f
            Box(Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp).fillMaxWidth().height(fh).background(Color.Black), contentAlignment = Alignment.Center) {
                Icon(Lucide.Cast, null, Modifier.size(20.dp).graphicsLayer { alpha = fly }, tint = h.link)
            }
            Column(Modifier.padding(start = 10.dp, end = 10.dp, top = fh + 22.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.fillMaxWidth(.8f).height(6.dp).clip(CircleShape).background(h.segOn)); Box(Modifier.fillMaxWidth(.5f).height(5.dp).clip(CircleShape).background(h.seg))
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = ph * .1f).size(pw * .34f).graphicsLayer { alpha = .25f + .75f * fly }.clip(CircleShape).background(h.accent), contentAlignment = Alignment.Center) { Icon(Lucide.Pause, null, Modifier.size(pw * .17f), tint = h.onAccent) }
        }
        // сам ролик: из телефона — на телевизор
        fun mid(a: Dp, b: Dp) = a + (b - a) * fly
        val pf = pw - 4.dp
        Frame(Modifier.offset(mid(px + 2.dp, tx + 2.dp), mid(py + 12.dp, ty + 2.dp)).size(mid(pf, tw - 4.dp), mid(pf * 9f / 16f, th - 4.dp)), 6.dp * fly) {
            Text("4K", style = T.label, color = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).graphicsLayer { alpha = ramp(fly, .8f, 1f) }.clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 8.dp, vertical = 3.dp))
            Bar(.3f + t * .06f, null, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 6.dp).graphicsLayer { alpha = ramp(fly, .8f, 1f) })
        }
        // касание значка трансляции
        Box(Modifier.offset(px + pw - 27.dp, py + 15.dp).size(22.dp).graphicsLayer { alpha = 1f - ramp(fly, 0f, .3f); val s = 1f + tap * .25f; scaleX = s; scaleY = s }.clip(CircleShape).background(if (tap > 0f) h.accent else Color.Black.copy(alpha = .6f)), contentAlignment = Alignment.Center) {
            Icon(Lucide.Cast, null, Modifier.size(13.dp), tint = if (tap > 0f) h.onAccent else Color.White)
        }
    }
}

/** лента идёт сама, по кругу */
@Composable
private fun FeedScene() {
    val h = hx
    val t = loop(16_000)
    val films = listOf(
        Triple(R.drawable.welcome_sintel, "Sintel", "14:48"), Triple(R.drawable.welcome_spring, "Spring", "7:44"),
        Triple(R.drawable.welcome_steel, "Tears of Steel", "12:14"), Triple(R.drawable.welcome_frame, "Big Buck Bunny", "10:34"),
    )
    BoxWithConstraints(Modifier.fillMaxSize().background(h.surface2)) {
        val tw = minOf(maxWidth * .44f, 220.dp); val th = tw * 9f / 16f; val step = th + 14.dp
        val rows = (maxHeight / step).toInt() + 2
        Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer { translationY = -t * (step * films.size).toPx() }) {
            repeat(films.size + rows) { i ->
                val (img, name, len) = films[i % films.size]
                Row(Modifier.fillMaxWidth().height(step).padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Frame(Modifier.size(tw, th), 10.dp, img) {
                        Text(len, style = T.data, color = Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = .7f)).padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(name, style = T.row, color = h.ink, maxLines = 2)
                        Text("Blender", style = T.meta, color = h.faint, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        // края ленты уходят в тень
        Box(Modifier.fillMaxWidth().height(36.dp).background(Brush.verticalGradient(listOf(h.surface2, h.surface2.copy(alpha = 0f)))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(48.dp).background(Brush.verticalGradient(listOf(h.surface2.copy(alpha = 0f), h.surface2))))
    }
}

/** телевизор: ролик и пульт, нажатая кнопка светится, на ролике видно, что она делает */
@Composable
private fun RemoteScene(phase: Float) {
    val h = hx
    val k = phase.toInt(); val t = phase - k
    val on = ramp(t, .12f, .2f) * (1f - ramp(t, .86f, .95f))
    BoxWithConstraints(Modifier.fillMaxSize().background(h.surface2)) {
        val fw = maxWidth * .68f; val fh = fw * 9f / 16f; val pw = maxWidth * .17f; val ph = minOf(pw * 2.6f, maxHeight * .86f)
        Frame(Modifier.align(Alignment.CenterStart).padding(start = maxWidth * .05f).size(fw, fh), 12.dp) {
            if (k == 3) Column(Modifier.fillMaxSize().graphicsLayer { alpha = on }.background(h.surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(3) { i -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(fw * .26f, fw * .26f * 9f / 16f).clip(RoundedCornerShape(6.dp)).background(h.segOn))
                    Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(fw * (.46f - i * .05f), 8.dp).clip(CircleShape).background(h.segOn)); Box(Modifier.size(fw * .24f, 6.dp).clip(CircleShape).background(h.seg))
                    }
                } }
            }
            if (k == 4) Column(Modifier.align(Alignment.Center).graphicsLayer { alpha = on }.width(fw * .5f).clip(RoundedCornerShape(12.dp)).background(h.surface).padding(8.dp)) {
                listOf(Lucide.ListPlus, Lucide.Clock, Lucide.Download).forEachIndexed { i, ic -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (i == 0) h.segOn else Color.Transparent).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(ic, null, Modifier.size(18.dp), tint = h.ink2); Box(Modifier.padding(start = 10.dp).size(fw * (.26f - i * .04f), 7.dp).clip(CircleShape).background(if (i == 0) h.ink2 else h.line))
                } }
            }
            if (k == 0) Box(Modifier.align(Alignment.Center).graphicsLayer { alpha = on }.size(56.dp).clip(CircleShape).background(h.accent), contentAlignment = Alignment.Center) { Icon(Lucide.Pause, null, Modifier.size(26.dp), tint = h.onAccent) }
            if (k == 1) Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(fw * .36f).graphicsLayer { alpha = on }.clip(RoundedCornerShape(topStartPercent = 100, bottomStartPercent = 100)).background(Color.White.copy(alpha = .22f)), contentAlignment = Alignment.Center) {
                Text(tr("+10 с"), style = T.title, color = Color.White)
            }
            if (k == 2) Row(Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = on }.padding(10.dp).clip(CircleShape).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 14.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                listOf(Lucide.Captions, Lucide.Gauge, Lucide.Settings2).forEach { Icon(it, null, Modifier.size(20.dp), tint = Color.White) }
            }
            if (k < 3) Bar(if (k == 1) .38f + .1f * ramp(t, .2f, .3f) else .38f, null, Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp))
        }
        Column(Modifier.align(Alignment.CenterEnd).padding(end = maxWidth * .05f).size(pw, ph).clip(RoundedCornerShape(pw * .3f)).background(h.segOn).padding(pw * .1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val ring = pw * .8f
            @Composable fun lit(yes: Boolean) = if (yes) androidx.compose.ui.graphics.lerp(h.ink2, h.link, on) else h.ink2
            Box(Modifier.size(ring).clip(CircleShape).background(h.surface)) {
                Icon(Lucide.ChevronUp, null, Modifier.align(Alignment.TopCenter).size(ring * .26f), tint = lit(k == 2)); Icon(Lucide.ChevronDown, null, Modifier.align(Alignment.BottomCenter).size(ring * .26f), tint = lit(k == 2))
                Icon(Lucide.ChevronLeft, null, Modifier.align(Alignment.CenterStart).size(ring * .26f), tint = lit(k == 1)); Icon(Lucide.ChevronRight, null, Modifier.align(Alignment.CenterEnd).size(ring * .26f), tint = lit(k == 1))
                Box(Modifier.align(Alignment.Center).size(ring * .42f).clip(CircleShape).background(androidx.compose.ui.graphics.lerp(h.segOn, h.accent, if (k == 0 || k == 4) on else 0f)))
            }
            Spacer(Modifier.height(pw * .16f))
            Box(Modifier.align(Alignment.Start).size(ring * .4f).clip(CircleShape).background(androidx.compose.ui.graphics.lerp(h.surface, h.accent, if (k == 3) on else 0f)), contentAlignment = Alignment.Center) {
                Icon(Lucide.ArrowLeft, null, Modifier.size(ring * .22f), tint = androidx.compose.ui.graphics.lerp(h.ink2, h.onAccent, if (k == 3) on else 0f))
            }
        }
    }
}

/** последний экран: что есть без аккаунта и что добавит вход — две одинаковые карточки на месте картинки */
@Composable
private fun AccountScene() {
    val h = hx
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val beside = maxWidth >= 480.dp || maxHeight < 290.dp
        val tall = beside && maxHeight >= 290.dp
        val short = beside && !tall // узкие карточки: в строку помещается одно слово-два
        val free = if (short) listOf(tr("Ролики до 4K"), tr("Своя лента"), tr("Загрузки")) else listOf(tr("Поиск и ролики до 4K"), tr("История и рекомендации"), tr("Загрузки и подборки"))
        val more = if (short) listOf(tr("Подписки"), tr("Уведомления"), tr("Комментарии")) else listOf(tr("Подписки и лента YouTube"), tr("Уведомления о новых роликах"), tr("Лайки и комментарии"))
        val none = tr("Без аккаунта")
        val plus = if (short) tr("Со входом") else tr("Со входом — ещё и")
        // «Benachrichtigungen» рвалось посреди слова: шрифт — по самой длинной строке, в обеих карточках один
        val tm = androidx.compose.ui.text.rememberTextMeasurer()
        val room = with(LocalDensity.current) { ((maxWidth - 12.dp) / 2 - 24.dp).toPx() to ((maxWidth - 12.dp) / 2 - 47.dp).toPx() }
        fun fit(st: androidx.compose.ui.text.TextStyle, l: List<String>, w: Float) = if (!short) st else (w / l.maxOf { tm.measure(it, st).size.width }).coerceIn(.7f, 1f).let { st.copy(fontSize = st.fontSize * it) }
        val headStyle = fit(if (short) T.h2 else T.title, listOf(none, plus), room.first)
        val lineStyle = fit(if (short) T.label else T.body, free + more, room.second)
        @Composable fun one(m: Modifier, icon: ImageVector, t: String, l: List<String>) = Column(m.card(h).padding(horizontal = if (maxHeight < 290.dp) 12.dp else 16.dp, vertical = 12.dp), verticalArrangement = if (tall) Arrangement.SpaceBetween else Arrangement.Center) {
            if (tall) Box(Modifier.size(48.dp).clip(CircleShape).background(h.segOn), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp), tint = h.link) }
            Column {
                Text(t, style = headStyle, color = h.ink)
                l.forEach { s ->
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = if (short) Alignment.CenterVertically else Alignment.Top) {
                        Icon(Lucide.Check, null, Modifier.padding(top = if (short) 0.dp else 2.dp).size(16.dp), tint = h.link)
                        Text(s, style = lineStyle, color = h.ink2, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
        if (beside) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            one(Modifier.weight(1f).fillMaxHeight(), Lucide.Smartphone, none, free); one(Modifier.weight(1f).fillMaxHeight(), Lucide.UserRound, plus, more)
        } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            one(Modifier.fillMaxWidth().weight(1f), Lucide.Smartphone, none, free); one(Modifier.fillMaxWidth().weight(1f), Lucide.UserRound, plus, more)
        }
    }
}
