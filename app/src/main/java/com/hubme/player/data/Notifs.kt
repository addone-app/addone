package com.hubme.player.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hubme.player.Graph
import com.hubme.player.R
import com.hubme.player.ui.MainActivity
import coil3.toBitmap
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** уведомление из колокольчика YouTube: новый ролик канала, ответ на комментарий, упоминание */
@kotlinx.serialization.Serializable
data class Notif(val id: String, val text: String, val time: String? = null, val thumb: String? = null, val avatar: String? = null, val videoId: String? = null, val read: Boolean = false, val reply: Boolean = false)

/** колокольчик YouTube (notification/get_notification_menu): notificationRenderer — текст, когда, обложка, ролик, прочитано ли */
fun parseNotifs(root: JsonElement): List<Notif> = root.collect(setOf("notificationRenderer"), setOf("frameworkUpdates")).mapNotNull { (_, n) ->
    val id = n["notificationId"].s ?: return@mapNotNull null
    val text = n["shortMessage"].text() ?: return@mapNotNull null
    val nav = n["navigationEndpoint"]
    val reply = nav?.findFirst("commentId") != null || nav?.toString()?.contains("lc=") == true ||
        listOf("ответил", "упомянул", "replied", "mentioned").any { text.contains(it, ignoreCase = true) }
    Notif(
        id = id, text = text, time = n["sentTimeText"].text(),
        thumb = bestImage(n.at("videoThumbnail", "thumbnails").arr), avatar = bestImage(n.at("thumbnail", "thumbnails").arr, 68),
        videoId = nav?.findFirst("videoId").s, read = (n["read"] as? JsonPrimitive)?.content == "true", reply = reply,
    )
}.distinctBy { it.id }

/**
 * Уведомления на телефоне: то, что YouTube кладёт в колокольчик аккаунта (новые ролики каналов — по
 * его же настройкам «Все / Персонализированные / Никаких» у подписок, ответы на комментарии, упоминания). Раз в час,
 * в фоне. Режим: все, только ответы, выключено. Тихие часы (23–8) — без звука. Дайджест — одно уведомление в день, в 20:00.
 */
object NotifCenter {
    private const val CH_NEW = "yt-new"
    private const val CH_QUIET = "yt-quiet"
    const val DIGEST_HOUR = 20

    val mode get() = Graph.prefs.get("ntfMode", "all")
    val quiet get() = Graph.prefs.get("ntfQuiet", true)
    val digest get() = Graph.prefs.get("ntfDigest", false)
    fun setMode(m: String) { Graph.prefs.put("ntfMode", m); try { schedule(Graph.app) } catch (_: Exception) { } }
    fun setQuiet(on: Boolean) { Graph.prefs.put("ntfQuiet", on) }
    fun setDigest(on: Boolean) { Graph.prefs.put("ntfDigest", on) }

    /** часовая проверка — только когда есть что проверять: без входа или с выключенными уведомлениями телефон зря не будим */
    fun schedule(ctx: Context) {
        if (mode == "off" || !Graph.account.state.value.let { it.loggedIn || it.incognito }) { WorkManager.getInstance(ctx).cancelUniqueWork("hubme-notifs"); return }
        val req = PeriodicWorkRequestBuilder<NotifWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("hubme-notifs", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_NEW, tr("Новые ролики и ответы"), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_QUIET, tr("Тихие часы"), NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
    }

    private fun quietNow(): Boolean { val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); return h >= 23 || h < 8 }

    /** проверить колокольчик: новое — уведомлениями (или в дайджест), уже показанное — не повторять */
    suspend fun check(ctx: Context) {
        if (mode == "off" || !Graph.account.loggedIn) return
        val list = try { Graph.api.notifications() } catch (e: Exception) { Graph.engine.trace("уведомления: не загрузились (${e.message})"); return }
        Graph.repo.setNotifs(list)
        val seen = LinkedHashSet(Graph.prefs.get<List<String>>("ntfSeen", emptyList()))
        val first = seen.isEmpty()
        val fresh = list.filter { it.id !in seen && !it.read && (mode == "all" || it.reply) }
        seen += list.map { it.id }
        while (seen.size > 500) seen.remove(seen.first())
        Graph.prefs.put("ntfSeen", seen.toList())
        Graph.engine.trace("уведомления: в колокольчике ${list.size}, новых ${fresh.size}${if (first) " (первый раз — не показываем)" else ""}")
        if (first || !NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        channels(ctx)
        if (digest) {
            val pend = Graph.prefs.get<List<Notif>>("ntfPending", emptyList()) + fresh
            val today = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
            if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= DIGEST_HOUR && Graph.prefs.get("ntfDigestDay", -1) != today && pend.isNotEmpty()) {
                postDigest(ctx, pend); Graph.prefs.put("ntfPending", emptyList<Notif>()); Graph.prefs.put("ntfDigestDay", today)
            } else Graph.prefs.put("ntfPending", pend.takeLast(50))
            return
        }
        fresh.take(5).forEach { post(ctx, it, quiet && quietNow()) }
    }

    private fun open(ctx: Context, n: Notif?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (n?.videoId != null) i.setAction(Intent.ACTION_VIEW).setData(Uri.parse(Links.watch(n.videoId))) else i.putExtra("open", "notifications")
        return PendingIntent.getActivity(ctx, n?.id?.hashCode() ?: 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private suspend fun picture(ctx: Context, url: String?): android.graphics.Bitmap? {
        url ?: return null
        return try {
            val r = coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(url).build())
            (r as? coil3.request.SuccessResult)?.image?.toBitmap()
        } catch (_: Exception) { null }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun post(ctx: Context, n: Notif, silent: Boolean) {
        val b = NotificationCompat.Builder(ctx, if (silent) CH_QUIET else CH_NEW)
            .setSmallIcon(R.drawable.ic_stat_hubme)
            .setContentTitle(if (n.reply) tr("Ответ в YouTube") else tr("Новое на YouTube"))
            .setContentText(n.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
            .setContentIntent(open(ctx, n)).setAutoCancel(true).setSilent(silent)
            .setGroup("hubme-yt")
        picture(ctx, n.thumb ?: n.avatar)?.let { b.setLargeIcon(it) }
        NotificationManagerCompat.from(ctx).notify(n.id.hashCode(), b.build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun postDigest(ctx: Context, all: List<Notif>) {
        val style = NotificationCompat.InboxStyle()
        all.take(7).forEach { style.addLine(it.text) }
        if (all.size > 7) style.setSummaryText(tr("и ещё {0}", all.size - 7))
        val b = NotificationCompat.Builder(ctx, CH_NEW)
            .setSmallIcon(R.drawable.ic_stat_hubme)
            .setContentTitle(tr("YouTube за день: {0}", all.size))
            .setContentText(all.first().text)
            .setStyle(style).setContentIntent(open(ctx, null)).setAutoCancel(true)
        NotificationManagerCompat.from(ctx).notify(4242, b.build())
    }
}

class NotifWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result { NotifCenter.check(applicationContext); return Result.success() }
}
