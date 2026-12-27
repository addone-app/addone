package com.hubme.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.hubme.player.player.Cast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.InetAddress

/**
 * Проверка трансляции без телевизора: собирает то же, что получил бы приёмник, и пишет адрес в журнал. Открыть его можно
 * в браузере Mac через `adb forward`. adb shell am broadcast -a com.hubme.player.CAST_TEST -p com.hubme.player.debug --es id … --es way dash|hls
 */
class CastTestReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        // подключились/отключились понарошку: приёмника нет, но весь путь внутри приложения — настоящий
        when (i.getStringExtra("fake")) { "on" -> { Graph.engine.toCast("Проверка"); return }; "off" -> { Graph.engine.fromCast(Cast.lastPos); return } }
        // телевизор с DLNA по адресу описания: из эмулятора домашняя сеть не видна, поиск там ничего не находит
        i.getStringExtra("tv")?.let { u -> CoroutineScope(Dispatchers.Main).launch { Cast.found(InetAddress.getByName(java.net.URI(u).host), u); if (i.getBooleanExtra("go", false)) Cast.devices.value.firstOrNull { !it.on }?.go?.invoke() }; return }
        val id = i.getStringExtra("id") ?: return
        val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val t0 = System.currentTimeMillis()
                val st = Graph.ytdlp.resolve(id)
                val t1 = System.currentTimeMillis()
                val lo = InetAddress.getByName("127.0.0.1")
                val h = i.getStringExtra("h")?.toIntOrNull() ?: 1080
                val url = if (i.getStringExtra("way") == "hls") Cast.hls(st, i.getStringExtra("lang"), h, lo)?.first else Cast.dash(st, i.getStringExtra("lang"), h, lo)
                Log.i("CastTest", "$id direct=${st.direct.size} live=${st.live} resolve=${t1 - t0} build=${System.currentTimeMillis() - t1} url=$url")
            } catch (e: Exception) { Log.i("CastTest", "$id ошибка $e") } finally { done.finish() }
        }
    }
}
