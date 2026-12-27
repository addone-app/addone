package com.hubme.player.data

import android.content.Context
import android.content.Intent
import android.os.Build
import com.hubme.player.BuildConfig
import com.hubme.player.Graph
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Журнал работы плеера. Последние события — в файле в памяти приложения, переживают перезапуск; «Аккаунт → Журнал
 * работы → Поделиться» отдаёт их текстом. В журнале нет ссылок на потоки, cookies и адресов; в инкогнито в файл
 * ничего не пишется. Запись — пачками, не чаще раза в 2 с и только когда есть что писать (в покое таймеров нет).
 */
object Journal {
    private const val MAX = 256 * 1024L
    private const val SHARE = 60 * 1024
    private var file: File? = null
    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "journal").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val buf = StringBuilder()
    private var scheduled = false
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "journal.txt")
        log("── запуск: aDDone ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
    }

    private val HIDE = listOf(
        Regex("https?://\\S+") to "(ссылка)",
        Regex("[\\w.-]*\\.googlevideo\\.com") to "(сервер YouTube)",
        Regex("(?<![\\w.])(?:\\d{1,3}\\.){3}\\d{1,3}(?![\\w.]*\\w)") to "(адрес)",
        // IPv6: от трёх двоеточий или «::»; время 1:02:03 не трогаем
        Regex("(?i)(?<![\\w:])(?:[0-9a-f]{0,4}(?::[0-9a-f]{0,4}){3,7}|[0-9a-f]{1,4}::[0-9a-f]{0,4})(?:%\\w+)?(?![\\w:])") to "(адрес)",
    )
    /** журналом делятся на людях: ссылок, адресов в сети и серверов в нём не бывает — и в чужих текстах ошибок */
    fun clean(msg: String) = HIDE.fold(msg) { s, (r, to) -> r.replace(s, to) }

    fun log(raw: String) {
        if (try { Graph.account.incognito } catch (_: Exception) { false }) return
        val msg = clean(raw.take(2000))
        android.util.Log.i("HubmePlayer", msg)
        if (file == null) return
        val line = synchronized(fmt) { fmt.format(Date()) } + " " + msg.take(500).replace('\n', ' ') + "\n"
        synchronized(buf) {
            buf.append(line)
            if (!scheduled) { scheduled = true; io.schedule({ flush() }, 2, TimeUnit.SECONDS) }
        }
    }

    private fun flush() {
        val f = file ?: return
        val text = synchronized(buf) { scheduled = false; buf.toString().also { buf.setLength(0) } }
        if (text.isEmpty()) return
        try {
            f.appendText(text)
            if (f.length() > MAX) {
                // оставить вторую половину — с начала строки
                val keep = ByteArray((MAX / 2).toInt())
                RandomAccessFile(f, "r").use { it.seek(f.length() - keep.size); it.readFully(keep) }
                val from = keep.indexOf('\n'.code.toByte()) + 1
                f.writeBytes(keep.copyOfRange(from, keep.size))
            }
        } catch (_: Exception) { }
    }

    /** последние события текстом (для «Поделиться») */
    fun text(): String {
        val f = file ?: return ""
        try { io.submit { flush() }.get(2, TimeUnit.SECONDS) } catch (_: Exception) { }
        return try {
            val len = f.length()
            val n = minOf(len, SHARE.toLong()).toInt()
            val b = ByteArray(n)
            RandomAccessFile(f, "r").use { it.seek(len - n); it.readFully(b) }
            val from = if (len > n) b.indexOf('\n'.code.toByte()) + 1 else 0
            String(b, from, n - from, Charsets.UTF_8)
        } catch (_: Exception) { "" }
    }

    fun share(ctx: Context) {
        val body = "aDDone ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n\n" + text()
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "aDDone — " + tr("Журнал работы")).putExtra(Intent.EXTRA_TEXT, body)
        ctx.startActivity(Intent.createChooser(i, tr("Журнал работы")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
