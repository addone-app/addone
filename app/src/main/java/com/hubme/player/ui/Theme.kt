package com.hubme.player.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.hubme.player.R

/** Цвета: палитра «Индиго». Тёмная тема — основная. */
@Immutable
data class Hx(
    val page: Color, val surface: Color, val surface2: Color, val field: Color,
    val line: Color, val lineSoft: Color, val ink: Color, val ink2: Color, val faint: Color, val placeholder: Color,
    val accent: Color, val accentHover: Color, val onAccent: Color, val link: Color,
    val danger: Color, val dangerInk: Color, val success: Color, val hover: Color, val press: Color, val seg: Color, val segOn: Color,
    val dark: Boolean,
)

val HxDark = Hx(
    page = Color(0xFF121417), surface = Color(0xFF1E2126), surface2 = Color(0xFF171A1E), field = Color(0xFF191C21),
    line = Color(0xFF2E333B), lineSoft = Color(0xFF2A2F37), ink = Color(0xFFF3F4F6), ink2 = Color(0xFFC9CFD6),
    faint = Color(0xFF8C94A0), placeholder = Color(0xFF6B7380),
    accent = Color(0xFFA99CFF), accentHover = Color(0xFFC2B8FF), onAccent = Color(0xFF13111F), link = Color(0xFFB4A9FF),
    danger = Color(0xFFD92D20), dangerInk = Color(0xFFFF6B6B), success = Color(0xFF1A7F53),
    hover = Color(0x0FFFFFFF), press = Color(0x1AFFFFFF), seg = Color(0x0FFFFFFF), segOn = Color(0xFF30363F), dark = true,
)
val HxLight = Hx(
    page = Color(0xFFFFFFFF), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFF8F9FA), field = Color(0xFFFAFAFB),
    line = Color(0xFFDADDE2), lineSoft = Color(0xFFE4E6EA), ink = Color(0xFF1E2126), ink2 = Color(0xFF45484E),
    faint = Color(0xFF6E7580), placeholder = Color(0xFF8C94A0),
    accent = Color(0xFF5B4FE0), accentHover = Color(0xFF4A3FC9), onAccent = Color(0xFFFFFFFF), link = Color(0xFF5B4FE0),
    danger = Color(0xFFD92D20), dangerInk = Color(0xFFD92D20), success = Color(0xFF1A7F53),
    hover = Color(0x0B000000), press = Color(0x17000000), seg = Color(0x0D000000), segOn = Color(0xFFFFFFFF), dark = false,
)

val LocalHx = staticCompositionLocalOf { HxDark }

// Inter — интерфейс, Fira Code — время и числа
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun inter(w: Int) = Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun fira(w: Int) = Font(R.font.fira_code, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Inter = FontFamily(inter(400), inter(500), inter(600), inter(700))
val Fira = FontFamily(fira(400), fira(500), fira(600))

object T {
    val title = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 17.sp, lineHeight = 23.sp)
    val h2 = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 15.sp, lineHeight = 20.sp)
    val body = TextStyle(fontFamily = Inter, fontWeight = FontWeight(400), fontSize = 14.sp, lineHeight = 20.sp)
    val row = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 14.sp, lineHeight = 19.sp)
    val meta = TextStyle(fontFamily = Inter, fontWeight = FontWeight(400), fontSize = 12.5.sp, lineHeight = 17.sp)
    val small = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 11.5.sp, lineHeight = 15.sp)
    val label = TextStyle(fontFamily = Inter, fontWeight = FontWeight(500), fontSize = 13.sp, lineHeight = 17.sp)
    val data = TextStyle(fontFamily = Fira, fontWeight = FontWeight(500), fontSize = 12.sp, lineHeight = 16.sp)
}

private fun scheme(h: Hx): ColorScheme = if (h.dark) darkColorScheme(
    primary = h.accent, onPrimary = h.onAccent, secondary = h.accent, background = h.page, onBackground = h.ink,
    surface = h.surface, onSurface = h.ink, surfaceVariant = h.surface2, onSurfaceVariant = h.ink2, outline = h.line,
    outlineVariant = h.lineSoft, error = h.dangerInk, surfaceContainer = h.surface, surfaceContainerHigh = h.surface,
    surfaceContainerHighest = h.segOn, surfaceContainerLow = h.surface2,
) else lightColorScheme(
    primary = h.accent, onPrimary = h.onAccent, secondary = h.accent, background = h.page, onBackground = h.ink,
    surface = h.surface, onSurface = h.ink, surfaceVariant = h.surface2, onSurfaceVariant = h.ink2, outline = h.line,
    outlineVariant = h.lineSoft, error = h.dangerInk, surfaceContainer = h.surface, surfaceContainerHigh = h.surface,
    surfaceContainerHighest = h.segOn, surfaceContainerLow = h.surface2,
)

@Composable
fun HubmeTheme(dark: Boolean, content: @Composable () -> Unit) {
    val h = if (dark) HxDark else HxLight
    // волна нажатия берёт LocalContentColor, по умолчанию он чёрный — на тёмном фоне нажатие было не видно (1.18)
    CompositionLocalProvider(LocalHx provides h, androidx.compose.material3.LocalContentColor provides h.ink) {
        MaterialTheme(colorScheme = scheme(h), typography = MaterialTheme.typography.copy(bodyLarge = T.body, bodyMedium = T.body, labelLarge = T.label)) {
            // пульт: выбранное — в рамке (внутри MaterialTheme: он ставит свою волну)
            if (Tv.on) {
                val d = androidx.compose.ui.platform.LocalDensity.current
                CompositionLocalProvider(androidx.compose.foundation.LocalIndication provides FocusRing(Color.White.takeIf { h.dark } ?: h.accent),
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * Tv.ZOOM, d.fontScale), content = content)
            } else content()
        }
    }
}
