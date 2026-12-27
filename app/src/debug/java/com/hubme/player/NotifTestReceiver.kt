package com.hubme.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.hubme.player.data.Account
import com.hubme.player.data.AccountInfo
import com.hubme.player.data.NotifCenter
import com.hubme.player.data.parseNotifs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Колокольчик без входа: «вошли» понарошку (только состояние экрана, cookies нет) и список из файла files/n.json — тот же
 * ответ YouTube, что разбирает приложение. adb shell am broadcast -a com.hubme.player.NOTIF_TEST -p com.hubme.player.debug --es do show
 */
class NotifTestReceiver : BroadcastReceiver() {
    @Suppress("UNCHECKED_CAST")
    override fun onReceive(c: Context, i: Intent) {
        val st = Graph.account.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(Graph.account) as MutableStateFlow<Account.State>
        st.value = if (i.getStringExtra("do") == "out") Account.State() else Account.State(loggedIn = true, info = AccountInfo(name = "Test", handle = "@test", avatar = null))
        if (i.hasExtra("fresh")) Graph.repo.onLoginChanged() // забыть прочитанное и показанное
        val l = parseNotifs(Json.parseToJsonElement(File(c.filesDir, "n.json").readText()))
        Graph.repo.setNotifs(l)
        if (i.getStringExtra("do") == "saved") NotifCenter.later(c, i.getStringExtra("ids")!!, null)
        i.getStringExtra("digest")?.let { NotifCenter.setDigest(it == "1") }
        if (i.getStringExtra("do") == "digest") NotifCenter.javaClass.getDeclaredMethod("postDigest", Context::class.java, List::class.java).apply { isAccessible = true }.invoke(NotifCenter, c, l)
        // показать в шторке, будто пришли сейчас
        if (i.getStringExtra("do") == "push") {
            val ids = i.getStringExtra("ids")?.split(',')
            Graph.prefs.put("ntfSeen", listOf("x"))
            val done = goAsync()
            CoroutineScope(Dispatchers.Default).launch { try { NotifCenter.arrived(c, Graph.repo.notifs.value.filter { ids == null || it.id in ids }) } finally { done.finish() } }
        }
        Log.i("NotifTest", "разобрано ${l.size}: ${l.joinToString(" | ") { it.toString() }}".take(3500))
    }
}
