package com.hubme.player.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hubme.player.Graph
import kotlinx.coroutines.launch

/**
 * Телевизор и приставка: вместо пальца — пульт. Стрелки ходят по кнопкам, выбранное — в рамке, «ОК» нажимает.
 * Ролик открывается сразу во весь экран, «Назад» — к описанию и списку «Дальше», ещё раз — к ленте.
 */
object Tv {
    val on: Boolean by lazy {
        val c = Graph.app
        c.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            (c.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }
    /** с дивана всё мельче, чем в руке */
    const val ZOOM = 1.12f

    /** что было выбрано на каждом экране: вернулись — выбор там же, а не в начале */
    private val last = HashMap<Any, String>()
    private val spots = HashMap<String, FocusRequester>()
    /** боковое меню и экран справа от него */
    val rail = FocusRequester()
    val area = FocusRequester()
    private val here: Any get() = if (Ui.watchOpen) "watch" else Ui.top // список под роликом — свой, экран за ним помнит прежнее
    fun chose(key: String) { last[here] = key }
    /** открыли экран или закрыли ролик: выбор там, где был; экран новый — вкладка в меню или первая кнопка */
    suspend fun arrive() {
        if (Ui.watchOpen) return
        if (last[here] != null) repeat(6) { kotlinx.coroutines.delay(80); if (back()) return } else kotlinx.coroutines.delay(350)
        if (Ui.top == Screen.Search) return // поле и первый найденный ролик выбираются сами
        // экран ещё грузится, выбирать на нём нечего — ждём первую кнопку
        repeat(30) { try { if ((if (Ui.stack.size == 1) rail else area).requestFocus()) return } catch (_: IllegalStateException) { }; kotlinx.coroutines.delay(150) }
    }
    fun put(key: String, f: FocusRequester) { spots[key] = f }
    fun drop(key: String, f: FocusRequester) { if (spots[key] === f) spots.remove(key) }
    /** выбрать карточку, как только она появится на экране: нашлось — сразу на первом ролике */
    suspend fun choose(key: String) { repeat(15) { val f = spots[key]; if (f != null) try { if (f.requestFocus()) return } catch (_: IllegalStateException) { }; kotlinx.coroutines.delay(80) } }
    private fun back(): Boolean = last[here]?.let { spots[it] }?.let { try { it.requestFocus() } catch (_: IllegalStateException) { false } } == true
}

/** место в списке, которое помнит выбор пульта */
fun Modifier.tvSpot(key: String): Modifier = if (!Tv.on) this else composed {
    val f = remember(key) { FocusRequester() }
    DisposableEffect(key) { Tv.put(key, f); onDispose { Tv.drop(key, f) } }
    focusRequester(f).onFocusChanged { if (it.hasFocus) Tv.chose(key) }
}

/** сюда пульт попадает, когда экран открылся */
fun Modifier.tvFirst(vararg keys: Any?): Modifier = if (!Tv.on) this else composed {
    val f = remember { FocusRequester() }
    LaunchedEffect(*keys) { try { f.requestFocus() } catch (_: IllegalStateException) { } }
    focusRequester(f)
}

/** выбранное пультом — светлая рамка по форме кнопки и лёгкая подсветка: видно с дивана на любой картинке */
class FocusRing(private val ink: Color, private val radius: Dp? = null) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Ring(interactionSource, ink, radius)
    override fun equals(other: Any?) = other is FocusRing && other.ink == ink && other.radius == radius
    override fun hashCode() = ink.hashCode()

    private class Ring(private val src: InteractionSource, private val ink: Color, private val radius: Dp?) : Modifier.Node(), DrawModifierNode {
        private var focused = false
        private var pressed = false
        override fun onAttach() {
            coroutineScope.launch {
                var f = 0; var p = 0
                src.interactions.collect {
                    when (it) {
                        is FocusInteraction.Focus -> f++
                        is FocusInteraction.Unfocus -> f--
                        is PressInteraction.Press -> p++
                        is PressInteraction.Release, is PressInteraction.Cancel -> p--
                    }
                    focused = f > 0; pressed = p > 0
                    invalidateDraw()
                }
            }
        }
        override fun ContentDrawScope.draw() {
            drawContent()
            if (!focused) return
            val s = 2.5.dp.toPx()
            // форму кнопки отсюда не узнать: круглые и «таблетки» — низкие, карточки и строки — выше
            val r = radius?.toPx() ?: if (size.height <= 48.dp.toPx() || (size.width == size.height && size.height <= 80.dp.toPx())) minOf(size.height / 2, if (size.width > size.height * 6) 10.dp.toPx() else size.height / 2) else 12.dp.toPx()
            drawRoundRect(ink.copy(alpha = if (pressed) .22f else .09f), cornerRadius = CornerRadius(r))
            drawRoundRect(ink, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), CornerRadius(maxOf(0f, r - s / 2)), Stroke(s))
        }
    }
}

/** рамка со своим скруглением — для кнопок, которые не «таблетка» */
@androidx.compose.runtime.Composable
fun tvRing(r: Dp): androidx.compose.foundation.Indication = if (Tv.on) FocusRing(if (hx.dark) Color.White else hx.accent, r) else androidx.compose.foundation.LocalIndication.current

/**
 * Боковое меню и экран — две области: влево и вправо пульт переходит между ними, вверх и вниз — остаётся внутри.
 * Иначе с верхней карточки «вверх» уводило в меню, а не к кнопкам экрана.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.tvArea(enter: FocusRequester? = null): Modifier = if (!Tv.on) this else focusProperties {
    // из меню вниз — к мини-плееру, он под экраном
    onExit = { if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down && enter == null) cancelFocusChange() }
    if (enter != null) onEnter = { if (requestedFocusDirection == FocusDirection.Left) enter.requestFocus() }
}.focusGroup()

/** список или меню сменило содержимое — выбор на первой строке, а не нигде */
fun Modifier.tvInside(key: Any?): Modifier = if (!Tv.on) this else composed {
    val f = remember { FocusRequester() }
    val has = remember { BooleanArray(1) }
    // отмеченная строка выбирает себя сама (tvFirst) — тогда первую не трогаем
    LaunchedEffect(key) { kotlinx.coroutines.delay(60); if (!has[0]) try { f.requestFocus() } catch (_: IllegalStateException) { } }
    onFocusChanged { has[0] = it.hasFocus }.focusRequester(f).focusGroup()
}

/** шкала: стрелки влево и вправо перематывают, держите — быстрее */
fun Modifier.tvSeek(on: Boolean, seen: () -> Unit): Modifier = if (!Tv.on || !on) this else composed {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    onKeyEvent { ev ->
        val dir = when (ev.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
        if (dir == 0) false else { if (ev.type == KeyEventType.KeyDown) { seen(); repeat(if (ev.nativeKeyEvent.repeatCount > 12) 3 else 1) { Graph.engine.stepSkip(dir) } }; true }
    }.focusable(interactionSource = src).indication(src, tvRing(10.dp))
}

/** кнопки шапки: к ним пульт идёт вверх, а не вправо от крайней карточки */
fun Modifier.tvTop(): Modifier = if (!Tv.on) this else focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange() } }.focusGroup()

/** экран ролика лежит поверх ленты: пульт не должен уйти на карточки под ним */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.tvCover(): Modifier = if (!Tv.on) this else focusProperties { onExit = { if (Ui.watchOpen) cancelFocusChange() } }.focusGroup()

/**
 * Поле ввода под пультом: стрелки проходят мимо, как мимо кнопки, а клавиатуру открывает «ОК».
 * [box] — на рамку поля, [text] — на сам ввод. На телефоне не делает ничего.
 */
class TvField(private val f: FocusRequester) {
    private var edit by mutableStateOf(false)
    fun open() { if (Tv.on) edit = true else f.requestFocus() }

    fun box(): Modifier = if (!Tv.on) Modifier else Modifier.composed {
        LaunchedEffect(edit) { if (edit) { withFrameNanos { }; try { f.requestFocus() } catch (_: IllegalStateException) { edit = false } } }
        clickable { edit = true }
    }

    fun text(): Modifier = if (!Tv.on) Modifier.focusRequester(f) else Modifier.composed {
        val keys = LocalSoftwareKeyboardController.current
        val fm = LocalFocusManager.current
        val had = remember { BooleanArray(1) }
        focusProperties { canFocus = edit }.focusRequester(f)
            .onFocusChanged { if (had[0] && !it.isFocused) edit = false; had[0] = it.isFocused }
            .onPreviewKeyEvent { ev ->
                val to = when (ev.key) { Key.DirectionUp -> FocusDirection.Up; Key.DirectionDown -> FocusDirection.Down; else -> null }
                when {
                    to != null -> { if (ev.type == KeyEventType.KeyDown) fm.moveFocus(to); true }
                    ev.key == Key.DirectionCenter -> { if (ev.type == KeyEventType.KeyUp) keys?.show(); true } // клавиатуру закрыли «Назад»
                    else -> false
                }
            }
    }
}

@Composable
fun rememberTvField(): TvField = remember { TvField(FocusRequester()) }

/** «потяните, чтобы обновить» — жест пальца: под пультом его кружок высовывался, когда список доезжал до верха */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PullBox(isRefreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    if (Tv.on) Box(modifier, content = content) else PullToRefreshBox(isRefreshing, onRefresh, modifier, content = content)
