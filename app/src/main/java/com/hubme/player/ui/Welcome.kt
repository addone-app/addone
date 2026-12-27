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
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.LogIn
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.UserRound
import com.hubme.player.Graph
import com.hubme.player.R
import com.hubme.player.data.Fmt
import kotlinx.coroutines.launch
import com.hubme.player.data.tr

/**
 * Знакомство при первом запуске. Обещаем только то, что плеер умеет:
 * каждый экран показывает настоящую функцию в движении. Повторить — «Настройки» → «Знакомство».
 */
private enum class Page { Ads, Background, Touch, Fold, Account }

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
    val fold = remember { ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_HINGE_ANGLE) } || Ui.foldable
    val pages = remember(fold) { Page.entries.filter { it != Page.Fold || fold } }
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
                LangSwitch()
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
                    Btn(tr("Пропустить"), { go(pages.lastIndex) }, Modifier.heightIn(min = 48.dp), kind = BtnKind.Secondary)
                    Row(Modifier.weight(1f).clearAndSetSemantics { }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        pages.indices.forEach { k ->
                            val on = k == pager.currentPage
                            val w by animateDpAsState(if (on) 20.dp else 6.dp, label = "dot")
                            val c by animateColorAsState(if (on) h.accent else h.faint.copy(alpha = .5f), label = "dotC")
                            Box(Modifier.padding(horizontal = 3.dp).size(w, 6.dp).clip(CircleShape).background(c))
                        }
                    }
                    Btn(tr("Дальше"), { go(pager.currentPage + 1) }, Modifier.heightIn(min = 48.dp), kind = BtnKind.Primary)
                } else {
                    val signIn = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) }
                    val out = if (wide) tr("Продолжить без аккаунта") else tr("Без аккаунта")
                    when {
                        acct.loggedIn -> Btn(tr("Готово"), { Ui.endWelcome() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), kind = BtnKind.Primary)
                        else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Btn(out, { Ui.endWelcome() }, Modifier.weight(1f).heightIn(min = 48.dp))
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
private fun Title(t: String) = Text(t, style = T.title.copy(fontSize = 24.sp, lineHeight = 30.sp), color = hx.ink, modifier = Modifier.semantics { heading() })
@Composable
private fun Body(t: String, color: Color = hx.ink2, top: Dp = 8.dp) = Text(t, style = T.body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = color, modifier = Modifier.padding(top = top))

@Composable
private fun About(pg: Page, phase: Float, logged: Boolean, name: String?) {
    val h = hx
    when (pg) {
        Page.Ads -> {
            Title(tr("YouTube без рекламы"))
            Body(tr("Её нет ни перед роликом, ни посреди него. А ту, что автор вставил в сам ролик, можно перескакивать."))
            val on = LocalP.current.skipAds
            Row(Modifier.padding(top = 14.dp).fillMaxWidth().card(h).clickable { Graph.engine.setSkipAds(!on) }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(tr("Пропускать рекламу авторов"), style = T.row, color = h.ink)
                    Text(tr("по отметкам зрителей SponsorBlock: сервис видит IP-адрес, но не ролик"), style = T.meta, color = h.faint)
                }
                Switch(checked = on, onCheckedChange = { Graph.engine.setSkipAds(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = h.accent, checkedThumbColor = h.onAccent, uncheckedTrackColor = h.segOn, uncheckedThumbColor = h.ink2, uncheckedBorderColor = h.line))
            }
        }
        Page.Background -> {
            Title(tr("Звук идёт и в фоне"))
            Body(tr("Погасите экран и слушайте дальше: кнопки — на экране блокировки и в наушниках. Нужна картинка — ролик останется в маленьком окне."))
        }
        Page.Touch -> {
            Title(tr("Всё под пальцем"))
            val now = phase.toInt()
            listOf(tr("Два касания у края — перемотка на 10 секунд"), tr("Держите палец — скорость\u00A02×"), tr("Потяните вниз — ролик свернётся, и можно искать дальше")).forEachIndexed { i, t ->
                val c by animateColorAsState(if (now == i) h.ink else h.faint, label = "line")
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (now == i) h.accent else h.line))
                    Text(t, style = T.body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = c, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        Page.Fold -> {
            Title(tr("Согните — и на стол"))
            Body(tr("Сверху — видео, снизу — кнопки, перемотка и список «Дальше». Держать телефон не нужно."))
        }
        Page.Account -> {
            Title(if (logged) tr("Вы вошли{0}", name?.let { tr(" как {0}", it) } ?: "") else tr("Можно и без аккаунта"))
            Body(if (logged) tr("Всё готово — подписки и рекомендации уже ваши.") else tr("Войти можно и позже, в «Библиотеке». Вход хранится только на этом телефоне. YouTube не одобряет сторонние плееры — лучше входить запасным аккаунтом."))
        }
    }
}

// ── сцены: кадр — «Big Buck Bunny», © Blender Foundation, CC BY 3.0 ──
@Composable
private fun Scene(pg: Page, phase: Float) = when (pg) {
    Page.Ads -> AdsScene()
    Page.Background -> LockScene()
    Page.Touch -> TouchScene(phase)
    Page.Fold -> FoldScene()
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
private fun Frame(modifier: Modifier = Modifier, r: Dp = 16.dp, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.clip(RoundedCornerShape(r)).background(Color.Black)) {
        Image(painterResource(R.drawable.welcome_frame), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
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
                        Text("Blender", style = T.meta, color = Color.White.copy(alpha = .6f), maxLines = 1)
                    }
                }
                Bar(.3f + t * .06f, null, Modifier.padding(vertical = 6.dp))
                Buttons(Color.White, 34.dp)
            }
        }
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

/** три жеста по очереди: целая часть — какой, дробная — насколько прошёл */
@Composable
private fun touchPhase(): Float = loop(8_400, 2.999f)

@Composable
private fun TouchScene(phase: Float) {
    val k = phase.toInt(); val t = phase - k
    BoxWithConstraints(Modifier.fillMaxSize().background(hx.surface2)) {
        val w = maxWidth; val sh = maxHeight; val fh = minOf(w * 9f / 16f, sh * .72f)
        // под роликом — название, как на экране ролика
        // свернулся в угол — под ним лента
        val down = if (k == 2) ramp(t, .2f, .6f) * (1f - ramp(t, .92f, 1f)) else 0f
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
            if (k == 1) {
                val on = ramp(t, .22f, .3f) * (1f - ramp(t, .85f, .93f))
                Text("2×", style = T.title, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp).graphicsLayer { alpha = on }.clip(CircleShape).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 16.dp, vertical = 5.dp))
            }
        }
        // палец
        val press = when (k) { 0 -> maxOf(1f - kotlin.math.abs(t - .22f) / .05f, 1f - kotlin.math.abs(t - .36f) / .05f, 0f); 1 -> ramp(t, .08f, .16f) * (1f - ramp(t, .85f, .93f)); else -> ramp(t, .08f, .18f) * (1f - ramp(t, .62f, .7f)) }
        val seen = ramp(t, .02f, .1f) * (1f - ramp(t, if (k == 2) .68f else .88f, if (k == 2) .78f else .98f))
        val x = when (k) { 0 -> .82f; 1 -> .4f; else -> .55f }
        val y = when (k) { 2 -> .22f + .5f * ramp(t, .2f, .6f); else -> .72f }
        Box(Modifier.offset(x = w * x - 22.dp, y = (if (k == 2) sh else fh) * y - 22.dp).size(44.dp).graphicsLayer { alpha = seen; val s = 1.15f - press * .3f; scaleX = s; scaleY = s }.clip(CircleShape).background(Color.White.copy(alpha = .35f + press * .35f)).border(2.dp, Color.White, CircleShape))
    }
}

/** раскрытый телефон сгибается и встаёт на стол: видео наверху, кнопки внизу */
@Composable
private fun FoldScene() {
    val h = hx
    val t = loop(7_000)
    val bend = ramp(t, .16f, .32f) * (1f - ramp(t, .88f, .98f))
    val d = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize().background(h.surface2), contentAlignment = Alignment.Center) {
        val w = minOf(maxWidth - 48.dp, (maxHeight - 40.dp) / 1.2f, 380.dp); val half = w * .6f
        val edge = Color(0xFF3A4049)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(w).height(half).clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Color.Black).border(2.dp, edge, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)), contentAlignment = Alignment.Center) {
                Frame(Modifier.fillMaxWidth().aspectRatio(16f / 9f).padding(horizontal = 2.dp), 0.dp) {
                    Buttons(Color.White, w * .15f, Modifier.align(Alignment.Center).fillMaxWidth(.8f).graphicsLayer { alpha = bend })
                }
            }
            // нижняя половина ложится на стол
            Column(
                Modifier.width(w).height(half).graphicsLayer { transformOrigin = TransformOrigin(.5f, 0f); rotationX = -52f * bend; cameraDistance = 9f * d }
                    .clip(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)).background(h.surface2).border(2.dp, edge, RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)).padding(horizontal = 22.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                Text("Big Buck Bunny", style = T.h2, color = h.ink, maxLines = 1)
                Bar(.3f + t * .05f, null, back = h.line)
                Buttons(h.ink, w * .17f)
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
        @Composable fun one(m: Modifier, icon: ImageVector, t: String, l: List<String>) = Column(m.card(h).padding(horizontal = if (maxHeight < 290.dp) 12.dp else 16.dp, vertical = 12.dp), verticalArrangement = if (tall) Arrangement.SpaceBetween else Arrangement.Center) {
            if (tall) Box(Modifier.size(48.dp).clip(CircleShape).background(h.segOn), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp), tint = h.link) }
            Column {
                Text(t, style = if (beside && !tall) T.h2 else T.title, color = h.ink)
                l.forEach { s ->
                    Row(Modifier.padding(top = 8.dp)) {
                        Icon(Lucide.Check, null, Modifier.padding(top = 2.dp).size(16.dp), tint = h.link)
                        Text(s, style = if (beside && !tall) T.label else T.body, color = h.ink2, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
        val short = beside && !tall // узкие карточки: в строку помещается одно слово-два
        val free = if (short) listOf(tr("Ролики до 4K"), tr("Своя лента"), tr("Загрузки")) else listOf(tr("Поиск и ролики до 4K"), tr("История и рекомендации"), tr("Загрузки и подборки"))
        val more = if (short) listOf(tr("Подписки"), tr("Лайки"), tr("Комментарии")) else listOf(tr("Ваши подписки"), tr("Лента и история YouTube"), tr("Лайки и комментарии"))
        val plus = if (short) tr("Со входом") else tr("Со входом — ещё и")
        if (beside) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            one(Modifier.weight(1f).fillMaxHeight(), Lucide.Smartphone, tr("Без аккаунта"), free); one(Modifier.weight(1f).fillMaxHeight(), Lucide.UserRound, plus, more)
        } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            one(Modifier.fillMaxWidth().weight(1f), Lucide.Smartphone, tr("Без аккаунта"), free); one(Modifier.fillMaxWidth().weight(1f), Lucide.UserRound, plus, more)
        }
    }
}

/** Язык угадали по телефону; не угадали — второй язык в одно касание */
@Composable
private fun LangSwitch() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val other = com.hubme.player.data.Lang.ALL.first { it.first != com.hubme.player.data.Lang.code }
    Text(other.second, style = T.meta, color = hx.ink2, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { com.hubme.player.data.Lang.pick(ctx, other.first) }.padding(horizontal = 10.dp, vertical = 8.dp))
}
