package com.hubme.player.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hubme.player.Graph
import com.hubme.player.data.tr
import kotlin.math.roundToInt

/**
 * Яркость свайпом во весь экран. С разрешением «Изменение системных настроек» это яркость самого телефона: вышли из
 * плеера — она осталась (2026-12-27). Без разрешения — только у окна плеера и до конца полного экрана.
 */
object Light {
    /** свайп меняет яркость телефона: включено и разрешено */
    var common by mutableStateOf(false); private set
    /** что выставили до того, как дали разрешение: применится по возвращении */
    private var pending: Float? = null
    private var asked = false

    fun refresh(a: Activity) {
        common = Graph.prefs.get(ON, true) && Settings.System.canWrite(a)
        if (!asked) return
        asked = false
        if (!common) return
        pending?.let { write(a, it) }
        pending = null
        Graph.engine.flash(tr("Готово: яркость в плеере теперь общая с телефоном"))
    }

    fun now(a: Activity?): Float {
        val w = a?.window?.attributes?.screenBrightness ?: -1f
        if (w >= 0f) return w
        return try { Settings.System.getInt(a?.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f } catch (_: Exception) { .5f }
    }

    /** пока ведут пальцем — у окна: отвечает сразу, без плавной подстройки системы */
    fun drag(a: Activity?, v: Float) = window(a, v.coerceIn(0.01f, 1f))

    /** палец отпустили */
    fun done(a: Activity?, v: Float) {
        a ?: return
        if (common) {
            write(a, v)
            // окно держит своё, пока система плавно дойдёт до того же, и отпускает: иначе ползунок в шторке не действовал бы
            a.window.decorView.postDelayed({ if (now(a) == v.coerceIn(0.01f, 1f)) window(a, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }, 700)
            return
        }
        pending = v
        if (!Graph.prefs.get(ON, true) || Graph.prefs.get("lightAsked", 0) >= 2) return
        Graph.prefs.put("lightAsked", Graph.prefs.get("lightAsked", 0) + 1)
        Graph.engine.flash(tr("После выхода яркость вернётся к прежней. Сделать её общей с телефоном?"), 9000, tr("Разрешить") to { ask(a) })
    }

    /** полный экран закончился — у окна своей яркости больше нет */
    fun leave(a: Activity) = window(a, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)

    /** переключатель в «Настройках» */
    fun toggle(a: Activity) {
        if (common) { Graph.prefs.put(ON, false); common = false; return }
        Graph.prefs.put(ON, true)
        if (Settings.System.canWrite(a)) common = true else { pending = null; ask(a) }
    }

    /** страница Android с этим разрешением: дать его может только сам человек */
    private fun ask(c: Context) {
        asked = true
        try { c.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${c.packageName}"))) }
        catch (_: Exception) { asked = false; Graph.engine.flash(tr("Откройте «Изменение системных настроек» в настройках телефона и разрешите aDDone")) }
    }

    private fun window(a: Activity?, v: Float) { val w = a?.window ?: return; w.attributes = w.attributes.apply { screenBrightness = v } }
    private fun write(c: Context, v: Float) { try { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v * 255).roundToInt().coerceIn(1, 255)) } catch (_: Exception) { common = false } }
    private const val ON = "lightSystem"
}
