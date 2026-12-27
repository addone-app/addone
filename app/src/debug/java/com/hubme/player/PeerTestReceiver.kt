package com.hubme.player

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

/**
 * Проверка: чужое приложение (отладочная сборка) не может подключиться к плееру обычной сборки.
 * adb shell am broadcast -a com.hubme.player.PEER_TEST -p com.hubme.player.debug
 */
class PeerTestReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext
        val to = ComponentName("com.hubme.player", "com.hubme.player.player.PlaybackService")
        val f = MediaController.Builder(app, SessionToken(app, to)).buildAsync()
        f.addListener({
            try {
                val m = f.get()
                Log.i("PeerTest", "ПУСТИЛИ: играет ${m.mediaMetadata.title}, ставить ролики ${m.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM)}")
                if (i.hasExtra("url")) { m.setMediaItem(MediaItem.fromUri(i.getStringExtra("url")!!)); m.prepare() }
            } catch (e: Exception) { Log.i("PeerTest", "отказ: ${e.cause?.javaClass?.simpleName ?: e.javaClass.simpleName}") }
        }, androidx.core.content.ContextCompat.getMainExecutor(app))
        val old = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName?, b: IBinder?) { Log.i("PeerTest", "старый способ: ПУСТИЛИ") }
            override fun onServiceDisconnected(n: ComponentName?) {}
            override fun onNullBinding(n: ComponentName?) { Log.i("PeerTest", "старый способ: отказ"); app.unbindService(this) }
        }
        app.bindService(Intent("android.media.browse.MediaBrowserService").setComponent(to), old, Context.BIND_AUTO_CREATE)
    }
}
