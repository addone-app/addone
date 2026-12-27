package com.hubme.player.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Уведомление из колокольчика YouTube: новый ролик канала, эфир, запись, ответ на комментарий, упоминание.
 * [title] и [channel] — название и канал отдельно; null — строку YouTube разобрать не удалось, показываем её целиком ([text]).
 * [click], [hide], [mute] — метки самого YouTube для «прочитано», «скрыть» и «не присылать от канала».
 */
@kotlinx.serialization.Serializable
data class Notif(
    val id: String, val text: String, val time: String? = null, val thumb: String? = null, val avatar: String? = null, val videoId: String? = null,
    val read: Boolean = false, val reply: Boolean = false,
    val title: String? = null, val channel: String? = null, val live: Boolean = false, val channelId: String? = null,
    /** когда пришло: YouTube пишет только «3 часа назад», считаем от времени загрузки */
    val at: Long = 0,
    val click: String? = null, val hide: String? = null, val mute: String? = null,
    /** метка комментария: с ней YouTube ставит его первым под роликом */
    val link: String? = null,
) {
    val head: String get() = title ?: text
    val post: Boolean get() = videoId == null && channelId != null
    fun track(): Track? = videoId?.let { Track(id = it, title = title ?: "", channel = channel) }
}

/** метка комментария по его номеру из ссылки (&lc=…) — такую же строит сам сайт YouTube (сверено 2026-12-27) */
internal fun commentMark(lc: String): String = java.net.URLEncoder.encode(java.util.Base64.getEncoder().encodeToString(byteArrayOf(0x7a, lc.length.toByte()) + lc.toByteArray()), "UTF-8")
private val LC = Regex("[?&]lc=([\\w.-]{10,100})")

/** ответ видно по ссылке на комментарий на любом языке; слова — про запас, и только эти: в названии ролика похожие не редкость */
private val REPLY = listOf("ответил", "упомянул", "replied", "mentioned")
internal fun saysLive(s: String) = LIVE.containsMatchIn(s)
private val LIVE = Regex("\\blive|эфир|трансляц|наживо|тікелей|jonli|en directo|en vivo|en direct|in diretta|na żywo|ao vivo|canlı|langsung|trực tiếp|लाइव|ライブ|실시간|라이브", RegexOption.IGNORE_CASE)

/**
 * «Blender uploaded: What's New», «Канал «Наука» опубликовал видео: Луна» → канал, название, эфир ли. [names] — слова из меню
 * уведомления («Отключить все от …»): имя канала то из них, что есть в самой строке. Не разобрать — null.
 */
internal fun splitNotif(text: String, names: List<String>): Triple<String, String, Boolean>? {
    val ch = names.map { it.trim().trim('«', '»', '"') }.filter { it.length > 1 && it in text }.maxByOrNull { it.length } ?: return null
    val from = text.indexOf(ch) + ch.length
    val cut = text.indexOf(": ", from).takeIf { it >= 0 } ?: return null
    val title = text.substring(cut + 2).trim().removeSurrounding("\"").removeSurrounding("«", "»").trim()
    if (title.isEmpty()) return null
    return Triple(ch, title, LIVE.containsMatchIn(text.substring(0, text.indexOf(ch)) + " " + text.substring(from, cut)))
}

/** колокольчик YouTube (notification/get_notification_menu): notificationRenderer — текст, когда, обложка, ролик, прочитано ли */
fun parseNotifs(root: JsonElement, now: Long = System.currentTimeMillis()): List<Notif> = root.collect(setOf("notificationRenderer"), setOf("frameworkUpdates")).mapNotNull { (_, n) ->
    val id = n["notificationId"].s ?: return@mapNotNull null
    val text = n["shortMessage"].text()?.replace("\u00ad", "")?.trim()?.ifEmpty { null } ?: return@mapNotNull null // мягкие переносы YouTube
    val nav = n["navigationEndpoint"]
    val video = nav?.findFirst("videoId").s
    val reply = nav?.findFirst("commentId") != null || nav?.toString()?.contains("lc=") == true ||
        REPLY.any { text.contains(it, ignoreCase = true) }
    val menu = n.at("contextualMenu", "menuRenderer", "items").arr.mapNotNull { it.o("menuServiceItemRenderer") }
    val off = menu.firstOrNull { it.findFirst("modifyChannelNotificationPreferenceEndpoint") != null }
    val names = off?.at("text", "runs").arr.mapNotNull { it.o("text").s }
    val parts = if (reply) null else splitNotif(text, names)
    val time = n["sentTimeText"].text()
    Notif(
        id = id, text = text, time = time,
        thumb = bestImage(n.at("videoThumbnail", "thumbnails").arr), avatar = bestImage(n.at("thumbnail", "thumbnails").arr, 68),
        videoId = video, read = (n["read"] as? JsonPrimitive)?.content == "true", reply = reply,
        title = parts?.second, channel = parts?.first ?: names.firstOrNull { it.trim().length > 1 && it.trim() in text }?.trim(), live = parts?.third == true && video != null,
        channelId = if (video == null) nav?.findFirst("browseEndpoint")?.o("browseId").s?.takeIf { it.startsWith("UC") } else null,
        at = now - ((Taste.ageHours(time) ?: 0f) * 3_600_000f).toLong(),
        click = n["recordClickEndpoint"]?.findFirst("serializedInteractionsRequest").s,
        hide = menu.firstNotNullOfOrNull { it.findFirst("recordNotificationInteractionsEndpoint")?.o("serializedInteractionsRequest").s },
        mute = off?.findFirst("modifyChannelNotificationPreferenceEndpoint")?.o("params").s,
        link = if (reply) nav?.toString()?.let { LC.find(it)?.groupValues?.get(1) }?.let(::commentMark) ?: nav?.o("watchEndpoint")?.o("params").s else null,
    )
}.distinctBy { it.id }

/** метка следующей порции колокольчика; null — это всё */
fun parseNotifsNext(root: JsonElement): String? = root.findFirst("getNotificationMenuEndpoint")?.o("ctoken").s

/**
 * Уведомления на телефоне: то, что YouTube кладёт в колокольчик аккаунта (новые ролики каналов — по
 * его же настройкам «Все / Персонализированные / Никаких» у подписок, ответы на комментарии, упоминания). Раз в
 * 15 минут, в фоне (см. [due]). Режим: все, только ответы, выключено. Тихие часы (23–8) — без звука. Дайджест — одно уведомление в день, в 20:00.
 * Несколько новых собираются в одну группу и звучат один раз; увиденное в самом приложении из шторки уходит.
 */
object NotifCenter {
    private const val CH_NEW = "yt-new"
    private const val CH_REPLY = "yt-replies"
    private const val CH_QUIET = "yt-quiet"
    private const val GROUP = "hubme-yt"
    private const val TAG = "yt"
    private const val SUM = 4243
    private const val DIGEST = 4242
    private const val MAX = 6
    const val DIGEST_HOUR = 20

    val mode get() = Graph.prefs.get("ntfMode", "all")
    val quiet get() = Graph.prefs.get("ntfQuiet", true)
    val digest get() = Graph.prefs.get("ntfDigest", false)
    fun setMode(m: String) { Graph.prefs.put("ntfMode", m); try { schedule(Graph.app) } catch (_: Exception) { } }
    fun setQuiet(on: Boolean) { Graph.prefs.put("ntfQuiet", on) }
    fun setDigest(on: Boolean) { Graph.prefs.put("ntfDigest", on) }
    fun allowed(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    /** проверка в фоне — только когда есть что и кому показывать: без входа, с выключенными уведомлениями или без
     *  разрешения Android телефон зря не будим (колокольчик в приложении обновляется, когда его открывают) */
    fun schedule(ctx: Context) {
        if (mode == "off" || !allowed(ctx) || !Graph.account.state.value.let { it.loggedIn || it.incognito }) { WorkManager.getInstance(ctx).cancelUniqueWork("hubme-notifs"); return }
        val req = PeriodicWorkRequestBuilder<NotifWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("hubme-notifs", if (Graph.prefs.get("ntfEvery", 60) == 15) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.UPDATE, req)
        Graph.prefs.put("ntfEvery", 15) // до 1.26 проверяли раз в час: у кого уже стоит, срок меняем один раз
    }

    /**
     * Пора ли спрашивать YouTube. Чаще раза в час — только когда это кому-то нужно: ночью в тихие часы, в энергосбережении и
     * с дайджестом хватает часа. Лежащий без дела телефон Android и сам будит реже: задания ждут его окон.
     */
    internal fun due(sinceMin: Long, night: Boolean, saver: Boolean, digest: Boolean) = sinceMin < 0 || sinceMin >= if (night || saver || digest) 50 else 5

    /** из фонового задания */
    internal suspend fun tick(ctx: Context) {
        val now = System.currentTimeMillis(); val last = Graph.prefs.get("ntfAt", 0L)
        val saver = ctx.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        if (!due((now - last) / 60_000, quiet && quietNow(), saver, digest)) return
        Graph.prefs.put("ntfAt", now)
        check(ctx)
    }

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_NEW, tr("Новые ролики"), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_REPLY, tr("Ответы и упоминания"), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_QUIET, tr("Тихие часы"), NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
    }

    private fun quietNow(): Boolean { val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); return h >= 23 || h < 8 }

    /** эти уже показаны (в шторке или в самом колокольчике) — второй раз не присылать */
    @Synchronized fun remember(ids: Collection<String>) {
        val seen = LinkedHashSet(Graph.prefs.get<List<String>>("ntfSeen", emptyList()))
        if (!seen.addAll(ids)) return
        while (seen.size > 500) seen.remove(seen.first())
        Graph.prefs.put("ntfSeen", seen.toList())
    }

    /** проверить колокольчик: новое — уведомлениями (или в дайджест), уже показанное — не повторять */
    suspend fun check(ctx: Context) {
        if (mode == "off" || !Graph.account.loggedIn) return
        try { Graph.repo.setNotifs(Graph.api.notifications().first) } catch (e: Exception) { Graph.engine.trace("уведомления: не загрузились (${e.message})"); return }
        arrived(ctx, Graph.repo.notifs.value)
    }

    /** список из колокольчика пришёл: что из него показать на телефоне */
    internal suspend fun arrived(ctx: Context, list: List<Notif>) {
        val seen = Graph.prefs.get<List<String>>("ntfSeen", emptyList()).toSet()
        val first = seen.isEmpty()
        val fresh = list.filter { it.id !in seen && !it.read && (mode == "all" || it.reply) }
        remember(list.map { it.id })
        Graph.engine.trace("уведомления: в колокольчике ${list.size}, новых ${fresh.size}${if (first) " (первый раз — не показываем)" else ""}")
        if (first || !allowed(ctx)) return
        channels(ctx)
        if (digest) {
            val pend = Graph.prefs.get<List<Notif>>("ntfPending", emptyList()) + fresh
            val today = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
            if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= DIGEST_HOUR && Graph.prefs.get("ntfDigestDay", -1) != today && pend.isNotEmpty()) {
                postDigest(ctx, pend); Graph.prefs.put("ntfPending", emptyList<Notif>()); Graph.prefs.put("ntfDigestDay", today)
            } else Graph.prefs.put("ntfPending", pend.takeLast(50))
            return
        }
        if (fresh.isNotEmpty()) postAll(ctx, fresh, quiet && quietNow())
    }

    private fun open(ctx: Context, n: Notif?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // по номеру приложение откроет ролик, комментарии или канал и отметит прочитанным; ссылка — если списка уже нет
        if (n?.videoId != null) i.setAction(Intent.ACTION_VIEW).setData(Uri.parse(Links.watch(n.videoId))).putExtra("ntf", n.id).putExtra("reply", n.reply).putExtra("link", n.link)
        else { i.putExtra("open", "notifications"); if (n != null) i.putExtra("ntf", n.id) }
        return PendingIntent.getActivity(ctx, n?.id?.hashCode() ?: 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private suspend fun picture(ctx: Context, url: String?, w: Int, h: Int): Bitmap? {
        url ?: return null
        return try {
            val r = coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(url).size(w, h).allowHardware(false).build())
            (r as? coil3.request.SuccessResult)?.image?.toBitmap()
        } catch (_: Exception) { null }
    }
    /** обложка 16:9: у запасной картинки YouTube сверху и снизу чёрные полосы */
    private fun wide(b: Bitmap): Bitmap {
        val h = b.width * 9 / 16
        return if (h >= b.height) b else Bitmap.createBitmap(b, 0, (b.height - h) / 2, b.width, h)
    }
    private fun round(b: Bitmap): Bitmap {
        val d = minOf(b.width, b.height)
        val out = Bitmap.createBitmap(d, d, Bitmap.Config.ARGB_8888)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        }
        android.graphics.Canvas(out).drawCircle(d / 2f, d / 2f, d / 2f, p)
        return out
    }

    private fun base(ctx: Context, channel: String, silent: Boolean) = NotificationCompat.Builder(ctx, channel)
        .setSmallIcon(R.drawable.ic_stat_hubme).setColor(0xFF5B4FE0.toInt()).setAutoCancel(true).setSilent(silent)
        .setCategory(NotificationCompat.CATEGORY_SOCIAL)

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun postAll(ctx: Context, fresh: List<Notif>, silent: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val new = fresh.take(MAX)
        val old = nm.activeNotifications.filter { it.notification.group == GROUP && it.id != SUM && new.none { n -> n.id.hashCode() == it.id } }
        val many = old.size + new.size > 1
        new.asReversed().forEach { post(ctx, it, silent, many) } // новейшее — последним: оно сверху
        if (!many) return
        val lines = new.map { n -> if (n.channel != null && n.title != null) "${n.channel} · ${n.title}" else n.head } +
            old.mapNotNull { o -> o.notification.extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString() }
        val all = old.size + fresh.size
        val style = NotificationCompat.InboxStyle()
        lines.take(6).forEach { style.addLine(it) }
        if (all > 6) style.setSummaryText(tr("и ещё {0}", all - 6))
        NotificationManagerCompat.from(ctx).notify(TAG, SUM, base(ctx, if (silent) CH_QUIET else if (new.all { it.reply }) CH_REPLY else CH_NEW, silent)
            .setContentTitle(tr("Новое на YouTube: {0}", all)).setContentText(lines.first()).setStyle(style).setNumber(all)
            .setGroup(GROUP).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setContentIntent(open(ctx, null)).build())
    }

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun post(ctx: Context, n: Notif, silent: Boolean, many: Boolean) {
        val what = when { n.reply -> null; n.live -> tr("эфир"); n.post -> tr("запись"); else -> null }
        // «Анна ответила на ваш комментарий: «…»» — кто и что ответил отдельно
        val said = n.text.indexOf(": ").takeIf { n.reply && it > 0 }?.let { n.text.substring(0, it) to n.text.substring(it + 2) }
        val b = base(ctx, if (silent) CH_QUIET else if (n.reply) CH_REPLY else CH_NEW, silent)
            .setContentTitle(if (n.reply) said?.first ?: tr("Ответ в YouTube") else n.head)
            .setContentText(if (n.reply) said?.second ?: n.text else listOfNotNull(n.channel, what).joinToString(" · ").ifEmpty { tr("Новое на YouTube") })
            .setContentIntent(open(ctx, n)).setGroup(GROUP).setOnlyAlertOnce(true)
        if (n.at > 0) b.setWhen(n.at).setShowWhen(true)
        // звучит группа, а не каждое по очереди
        if (many) b.setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
        val pic = if (n.reply || n.videoId == null) null else (picture(ctx, "https://i.ytimg.com/vi/${n.videoId}/hq720.jpg", 1024, 576) ?: picture(ctx, n.thumb, 1024, 576))?.let { wide(it) }
        if (pic != null) {
            b.setLargeIcon(Bitmap.createScaledBitmap(pic, 256, 144, true))
            b.setStyle(NotificationCompat.BigPictureStyle().bigPicture(pic).bigLargeIcon(null as Bitmap?))
        } else {
            picture(ctx, n.avatar ?: n.thumb, 176, 176)?.let { b.setLargeIcon(if (n.avatar != null) round(it) else wide(it)) }
            b.setStyle(NotificationCompat.BigTextStyle().bigText(if (n.reply) said?.second ?: n.text else listOfNotNull(n.head.takeIf { n.post }, n.channel).joinToString("\n").ifEmpty { n.text }))
        }
        if (n.videoId != null && !n.reply) b.addAction(0, tr("Смотреть позже"), PendingIntent.getBroadcast(ctx, n.id.hashCode(),
            Intent(ctx, NotifReceiver::class.java).setAction(LATER).putExtra("ntf", n.id).putExtra("v", n.videoId), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        NotificationManagerCompat.from(ctx).notify(TAG, n.id.hashCode(), b.build())
    }

    internal const val LATER = "com.hubme.player.NTF_LATER"
    /** ответ на «Смотреть позже» — на месте самого уведомления: вышло — через несколько секунд уйдёт само */
    @android.annotation.SuppressLint("MissingPermission")
    internal fun later(ctx: Context, id: String, err: String?) {
        if (!allowed(ctx)) return
        channels(ctx)
        val n = Graph.repo.notifs.value.firstOrNull { it.id == id }
        val b = base(ctx, CH_QUIET, true).setGroup(GROUP).setContentTitle(if (err == null) tr("Добавлено в «Смотреть позже»") else tr("Не добавилось в «Смотреть позже»"))
            .setContentText(err ?: n?.head).setContentIntent(open(ctx, n))
        if (err == null) b.setTimeoutAfter(4_000)
        NotificationManagerCompat.from(ctx).notify(TAG, id.hashCode(), b.build())
    }

    /** открыли в приложении — в шторке больше не нужно; последнее из группы забирает и её заголовок */
    fun cancel(ctx: Context, id: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(TAG, id.hashCode())
        if (nm.activeNotifications.none { it.notification.group == GROUP && it.id != SUM && it.id != id.hashCode() }) nm.cancel(TAG, SUM)
    }
    /** колокольчик открыт: всё, что в шторке, человек видит здесь */
    fun clearShade(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.activeNotifications.filter { it.notification.group == GROUP || it.id == DIGEST }.forEach { nm.cancel(it.tag, it.id) }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun postDigest(ctx: Context, all: List<Notif>) {
        val lines = all.sortedByDescending { it.at }.map { if (it.channel != null && it.title != null) "${it.channel} · ${it.title}" else it.head }
        val style = NotificationCompat.InboxStyle()
        lines.take(7).forEach { style.addLine(it) }
        if (all.size > 7) style.setSummaryText(tr("и ещё {0}", all.size - 7))
        NotificationManagerCompat.from(ctx).notify(DIGEST, base(ctx, CH_NEW, false)
            .setContentTitle(tr("YouTube за день: {0}", all.size)).setContentText(lines.first())
            .setStyle(style).setNumber(all.size).setContentIntent(open(ctx, null)).build())
    }
}

class NotifWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result { NotifCenter.tick(applicationContext); return Result.success() }
}

/** «Смотреть позже» прямо из шторки: приложение не открывается */
class NotifReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != NotifCenter.LATER) return
        val id = i.getStringExtra("ntf") ?: return
        val v = i.getStringExtra("v") ?: return
        val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val err = try { withTimeout(8_000) { Graph.repo.laterFromShade(id, v) }; null } catch (e: YtError) { e.message } catch (_: Exception) { tr("Нет связи с YouTube") }
                NotifCenter.later(ctx.applicationContext, id, err)
            } finally { done.finish() }
        }
    }
}
