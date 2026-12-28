package com.hubme.player.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleArrowUp
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.hubme.player.BuildConfig
import com.hubme.player.Graph
import com.hubme.player.data.Release
import com.hubme.player.data.Updates
import kotlinx.coroutines.launch
import com.hubme.player.data.tr

/** «Обновить»: первый раз Android просит разрешить установку из aDDone — открываем нужную строку настроек и продолжаем */
@Composable
private fun rememberUpdate(): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (ctx.packageManager.canRequestPackageInstalls()) Updates.install(ctx) else Graph.engine.flash(tr("Без разрешения Android не даст обновиться"))
    }
    return {
        if (ctx.packageManager.canRequestPackageInstalls()) Updates.install(ctx)
        else ask.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
    }
}

/** «aDDone обновлён»: первое, что видно после обновления; висит, пока не закроют */
@Composable
fun UpdatedCard(modifier: Modifier = Modifier) {
    val r = Updates.fresh.collectAsState().value ?: return
    if (Updates.state.collectAsState().value != Updates.St.None) return // уже вышла следующая — о ней важнее
    val h = hx
    Column(modifier.fillMaxWidth().card(h).padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.CircleCheck, null, Modifier.size(22.dp), tint = h.link)
            Text(tr("aDDone обновлён до {0}", BuildConfig.VERSION_NAME), style = T.h2, color = h.ink, modifier = Modifier.weight(1f).padding(start = 10.dp))
            if (!Tv.on) IconBtn(Lucide.X, tr("Закрыть"), { Updates.seen() })
        }
        Column(Modifier.padding(end = 10.dp)) { r.news.take(5).forEach { Text("· $it", style = T.meta, color = h.ink2, modifier = Modifier.padding(top = 3.dp)) } }
        // с пульта до крестика в углу далеко — на телевизоре кнопка под текстом, сразу справа от меню
        if (Tv.on) Btn(tr("Закрыть"), { try { Tv.rail.requestFocus() } catch (_: Exception) { }; Updates.seen() }, Modifier.padding(top = 10.dp).heightIn(min = 44.dp))
    }
}

/** карточка новой версии: на «Главной» (можно отложить) и в «Настройках» */
@Composable
fun UpdateCard(home: Boolean, modifier: Modifier = Modifier) {
    val s by Updates.state.collectAsState()
    val h = hx
    val ctx = LocalContext.current
    val r: Release = when (val x = s) { is Updates.St.Found -> x.r; is Updates.St.Loading -> x.r; is Updates.St.Installing -> x.r; is Updates.St.Failed -> x.r; Updates.St.None -> return }
    var hidden by remember(r.code) { mutableStateOf(home && Updates.hidden(r)) }
    if (hidden && s is Updates.St.Found) return
    val go = rememberUpdate()
    Column(modifier.fillMaxWidth().card(h).padding(start = 14.dp, end = if (home) 4.dp else 14.dp, top = 10.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.CircleArrowUp, null, Modifier.size(22.dp), tint = h.link)
            Text(tr("Вышла aDDone {0}", r.name), style = T.h2, color = h.ink, modifier = Modifier.weight(1f).padding(start = 10.dp))
            if (home && s !is Updates.St.Loading && s !is Updates.St.Installing) IconBtn(Lucide.X, tr("Позже"), { Updates.later(r); hidden = true })
        }
        Column(Modifier.padding(end = if (home) 10.dp else 0.dp)) {
            when (val x = s) {
                is Updates.St.Loading -> {
                    Text(tr("Загружаю · {0} %", (x.part * 100).toInt()), style = T.meta, color = h.ink2, modifier = Modifier.padding(top = 4.dp))
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(h.line)) { Box(Modifier.fillMaxWidth(x.part).height(4.dp).background(h.accent)) }
                }
                is Updates.St.Installing -> Text(tr("Устанавливаю. Google может предложить проверку. Потом приложение закроется — откройте его снова"), style = T.meta, color = h.ink2, modifier = Modifier.padding(top = 4.dp))
                else -> {
                    if (x is Updates.St.Failed) Text(x.why, style = T.meta, color = h.dangerInk, modifier = Modifier.padding(top = 4.dp))
                    else r.news.take(if (home) 2 else 8).forEach { Text("· $it", style = T.meta, color = h.ink2, modifier = Modifier.padding(top = 3.dp)) }
                    if (!ctx.packageManager.canRequestPackageInstalls()) Text(tr("Android один раз спросит, можно ли aDDone ставить обновления"), style = T.meta, color = h.faint, modifier = Modifier.padding(top = 6.dp))
                }
            }
            // кнопка стоит и во время загрузки: карточка не прыгает, а на телевизоре выбор остаётся на ней
            Btn(if (s is Updates.St.Failed) tr("Повторить") else tr("Обновить"), go, Modifier.padding(top = 10.dp).heightIn(min = 44.dp), kind = BtnKind.Primary, busy = s is Updates.St.Loading || s is Updates.St.Installing)
        }
    }
}

/** строка «Настроек»: какая версия стоит и проверить новую */
@Composable
fun UpdateRow() {
    val h = hx
    val s by Updates.state.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    if (s != Updates.St.None) { UpdateCard(false, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)); return }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("aDDone ${BuildConfig.VERSION_NAME}", style = T.body, color = h.ink)
            Text(tr("новую версию проверяет сам"), style = T.meta, color = h.faint)
        }
        Btn(tr("Проверить"), {
            scope.launch {
                busy = true
                val g = Updates.check()
                busy = false
                when (g) { Updates.Got.Latest -> Graph.engine.flash(tr("У вас последняя версия")); Updates.Got.Failed -> Graph.engine.flash(tr("Не проверилось: нет связи")); Updates.Got.New -> Unit }
            }
        }, kind = BtnKind.Secondary, busy = busy, small = true)
    }
}
