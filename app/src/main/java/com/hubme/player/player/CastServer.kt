package com.hubme.player.player

import okhttp3.Call
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Раздача ролика телевизору с телефона, пока идёт трансляция (2026-12-22). Приёмник Chromecast — веб-страница: поток с
 * чужого адреса она читает, только если сервер это разрешил (CORS), а YouTube не разрешает, и ссылки его выданы на адрес
 * телефона. Поэтому телевизор просит куски у телефона, телефон — у YouTube.
 *
 * Чужим не раздаём: слушаем только адрес в домашней сети, путь начинается со случайного ключа, наружу ходим только на
 * серверы YouTube.
 */
class CastServer(private val http: Call.Factory, private val allowed: (String) -> Boolean = ::video, private val log: (String) -> Unit = {}) {
    internal class Item(val type: String, val body: ByteArray? = null, val url: String? = null)
    /** один ролик на телевизоре */
    inner class Feed internal constructor(private val n: Int, internal val headers: Map<String, String>, internal val live: Boolean) {
        internal val items = ConcurrentHashMap<String, Item>()
        val root get() = "/$key/$n/"
        fun url(name: String) = "http://${host}:$port$root$name"
        fun text(name: String, type: String, body: String) { items[name] = Item(type, body = body.toByteArray()) }
        fun file(name: String, type: String, url: String) { items[name] = Item(type, url = url) }
        /** адрес куска или списка HLS: сам адрес YouTube — внутри пути, запоминать тысячи ссылок не нужно */
        fun hls(url: String, audio: Boolean, list: Boolean) = root + (if (list) "l" else "s") + (if (audio) "a" else "v") + "/" + Base64.getUrlEncoder().withoutPadding().encodeToString(url.toByteArray())
    }

    private val key = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val feeds = ConcurrentHashMap<Int, Feed>()
    private var count = 0
    private var sock: ServerSocket? = null
    @Volatile private var only: InetAddress? = null
    private var pool: ThreadPoolExecutor? = null
    private val open: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
    @Volatile private var strangers = false
    @Volatile var host = ""; private set
    @Volatile var port = 0; private set
    /** сколько раз телевизор что-то попросил: ноль — до телефона он не достучался */
    @Volatile var hits = 0; private set

    /** peer — телевизор: остальных в сети не слушаем (адрес раздачи телевизор показывает любому, кто спросит) */
    @Synchronized fun start(addr: InetAddress, peer: InetAddress? = null) {
        only = peer
        val name = addr.hostAddress ?: return
        if (sock?.isClosed == false && host == name) return
        stop()
        val s = ServerSocket(0, 32, addr)
        sock = s; host = name; port = s.localPort
        val p = ThreadPoolExecutor(0, 32, 30, TimeUnit.SECONDS, SynchronousQueue()) { r -> Thread(r, "cast-out").apply { isDaemon = true } }
        pool = p
        Thread({
            while (true) {
                val c = try { s.accept() } catch (_: IOException) { return@Thread }
                val tv = only
                if (tv != null && c.inetAddress != tv) { if (!strangers) { strangers = true; log("раздача: чужой адрес — отказ") }; try { c.close() } catch (_: IOException) { }; continue }
                try { p.execute { serve(c) } } catch (_: Exception) { try { c.close() } catch (_: IOException) { } }
            }
        }, "cast-in").apply { isDaemon = true }.start()
    }

    @Synchronized fun stop() {
        try { sock?.close() } catch (_: IOException) { }
        sock = null
        open.forEach { try { it.close() } catch (_: IOException) { } }
        open.clear()
        pool?.shutdown(); pool = null
        feeds.clear()
    }

    /** новый ролик; прежний ещё доступен — телевизор мог не успеть его отпустить */
    @Synchronized fun feed(headers: Map<String, String>, live: Boolean): Feed {
        val n = ++count
        feeds.keys.filter { it < n - 1 }.forEach { feeds.remove(it) }
        hits = 0
        return Feed(n, headers, live).also { feeds[n] = it }
    }

    private fun serve(c: Socket) {
        open += c
        try {
            c.soTimeout = 60_000
            c.tcpNoDelay = true
            val inp = BufferedInputStream(c.getInputStream())
            val out = c.getOutputStream()
            while (true) {
                val head = readHead(inp) ?: return
                if (!answer(head, out)) return
            }
        } catch (_: IOException) { // телевизор закрыл соединение: перемотка, другой ролик
        } catch (e: Throwable) { log("раздача: ${e.javaClass.simpleName} ${e.message?.take(80)}")
        } finally { open -= c; try { c.close() } catch (_: IOException) { } }
    }

    /** первая строка и заголовки; null — соединение закрыто или мусор */
    private fun readHead(inp: InputStream): List<String>? {
        val b = StringBuilder()
        var from = 0L
        while (true) {
            val x = inp.read()
            // запрос тянут по букве — не держим для него поток
            if (from == 0L) from = System.nanoTime() else if (System.nanoTime() - from > 10_000_000_000L) return null
            if (x < 0 || b.length > 16_384) return null
            b.append(x.toChar())
            if (b.endsWith("\r\n\r\n") || b.endsWith("\n\n")) return b.trim().lines().map { it.trim() }
        }
    }

    /** true — соединение можно оставить для следующего запроса */
    private fun answer(head: List<String>, out: OutputStream): Boolean {
        val (method, path) = head[0].split(' ').takeIf { it.size >= 2 } ?: return false
        val h = head.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() }
        val keep = !h["connection"].equals("close", true)
        if (method == "OPTIONS") { send(out, 204, null, 0, keep); return keep }
        if (method != "GET" && method != "HEAD") { send(out, 405, null, 0, keep); return keep }
        val seg = path.substringBefore('?').trimStart('/').split('/', limit = 3)
        val feed = if (seg.size == 3 && seg[0] == key) seg[1].toIntOrNull()?.let { feeds[it] } else null
        if (feed == null) { send(out, 404, null, 0, keep); return keep }
        hits++
        val name = seg[2]
        val item = feed.items[name] ?: hlsItem(name)
        if (item == null) { send(out, 404, null, 0, keep); return keep }
        val only = method == "HEAD"
        if (item.body != null) return whole(out, item.type, item.body, only, keep)
        if (name.startsWith("l")) return playlist(feed, item.url!!, name.startsWith("la"), out, only, keep)
        return relay(feed, item, h["range"], out, only, keep)
    }

    private fun hlsItem(name: String): Item? {
        val kind = name.substringBefore('/')
        if (kind !in KINDS) return null
        val url = try { String(Base64.getUrlDecoder().decode(name.substringAfter('/'))) } catch (_: IllegalArgumentException) { return null }
        return if (allowed(url)) Item(KINDS.getValue(kind), url = url) else null
    }

    private fun request(feed: Feed, url: String) = Request.Builder().url(url).apply { feed.headers.forEach { (k, v) -> header(k, v) } }

    private fun playlist(feed: Feed, url: String, audio: Boolean, out: OutputStream, only: Boolean, keep: Boolean): Boolean {
        val (code, text) = try { http.newCall(request(feed, url).build()).execute().use { it.code to (if (it.isSuccessful && allowed(it.request.url.toString())) small(it.body) else null) } } catch (e: IOException) { 504 to null }
        if (text == null) { log("раздача: список — $code"); send(out, if (code < 300) 502 else code, null, 0, keep); return keep }
        return whole(out, M3U8, CastFeed.list(text, feed.live) { feed.hls(it, audio, list = false) }.toByteArray(), only, keep)
    }

    /** список кусков — текст; больше потолка (это уже не список) не читаем, чтобы не кончилась память */
    private fun small(b: ResponseBody?): String? {
        val s = b?.source() ?: return null
        return if (s.request(LIST_MAX + 1)) null else s.buffer.readUtf8()
    }

    private fun whole(out: OutputStream, type: String, body: ByteArray, only: Boolean, keep: Boolean): Boolean {
        send(out, 200, type, body.size.toLong(), keep)
        if (!only) { out.write(body); out.flush() }
        return keep
    }

    private fun relay(feed: Feed, item: Item, range: String?, out: OutputStream, only: Boolean, keep: Boolean): Boolean {
        val rq = request(feed, item.url!!).header("Accept-Encoding", "identity").apply { if (range != null) header("Range", range); if (only) head() }.build()
        val r = try { http.newCall(rq).execute() } catch (e: IOException) { log("раздача: YouTube не ответил"); send(out, 504, null, 0, keep); return keep }
        r.use {
            val body = it.body
            if (!it.isSuccessful || body == null || !allowed(it.request.url.toString())) { log("раздача: YouTube — ${it.code}"); send(out, if (it.isSuccessful) 502 else it.code, null, 0, keep); return keep }
            val len = it.header("Content-Length")?.toLongOrNull() ?: -1
            // без длины конец тела — это конец соединения
            val stay = keep && len >= 0
            send(out, it.code, item.type, len, stay, it.header("Content-Range"))
            if (!only) {
                val src = body.byteStream()
                val buf = ByteArray(64 * 1024)
                var sent = 0L
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n); sent += n
                }
                out.flush()
                if (len >= 0 && sent != len) return false
            }
            return stay
        }
    }

    private fun send(out: OutputStream, code: Int, type: String?, len: Long, keep: Boolean, range: String? = null) {
        val b = StringBuilder("HTTP/1.1 $code ${if (code < 300) "OK" else "Error"}\r\n")
        b.append("Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\nAccess-Control-Allow-Headers: Range, Content-Type, Accept-Encoding\r\n")
        b.append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\nAccess-Control-Allow-Private-Network: true\r\nCache-Control: no-store\r\n")
        if (type != null) b.append("Content-Type: $type\r\nAccept-Ranges: bytes\r\n")
        if (range != null) b.append("Content-Range: $range\r\n")
        if (len >= 0 && code != 204) b.append("Content-Length: $len\r\n")
        b.append(if (keep) "Connection: keep-alive\r\n\r\n" else "Connection: close\r\n\r\n")
        out.write(b.toString().toByteArray()); out.flush()
    }

    companion object {
        const val M3U8 = "application/x-mpegURL"
        private val KINDS = mapOf("lv" to M3U8, "la" to M3U8, "sv" to "video/mp2t", "sa" to "audio/aac")
        private const val LIST_MAX = 8L * 1024 * 1024
        /** раздаём только видео YouTube: https и *.googlevideo.com */
        fun video(url: String): Boolean {
            val u = try { URI(url) } catch (_: Exception) { return false }
            val h = u.host ?: return false
            return u.scheme == "https" && h.endsWith(".googlevideo.com")
        }
    }
}
