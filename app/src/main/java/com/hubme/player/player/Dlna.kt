package com.hubme.player.player

import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Телевизоры без Chromecast: Samsung, LG, Sony и другие с DLNA (1.24). Samsung не понимает Google Cast вообще, и список
 * «Транслировать на…» у его владельцев был пустым. Поиск — SSDP, управление — SOAP по домашней сети.
 *
 * Без Android и без общего разрешения на http: соединения открывает тот, кто вызывает (привязывает их к Wi‑Fi), а
 * говорим только с тем адресом, с которого пришёл ответ, и только в домашней сети.
 */
object Dlna {
    class Srv(val type: String, val port: Int, val path: String)
    /** uhd — экран 4K (Samsung пишет сам); webm — берёт WebM и MKV: тогда ролик идёт до 4K */
    class Tv(val id: String, val name: String, val model: String, val host: InetAddress, val av: Srv, val rc: Srv?, val uhd: Boolean, val webm: Boolean)
    class Refused(val code: Int, what: String) : IOException("телевизор отказал: $what $code")
    /** открыть соединение с телевизором */
    fun interface Dial { fun open(host: InetAddress, port: Int): Socket }

    private const val ST = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private val GROUP = InetAddress.getByAddress(byteArrayOf(239.toByte(), 255.toByte(), 255.toByte(), 250.toByte()))

    /** спросить сеть и слушать ответы ms; каждый новый адрес описания — в found. UDP теряется — спрашиваем трижды */
    fun search(s: DatagramSocket, ms: Int, stop: () -> Boolean = { false }, found: (InetAddress, String) -> Unit) {
        val ask = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: $ST\r\n\r\n".toByteArray()
        val seen = HashSet<String>()
        val t0 = System.nanoTime()
        val past = { (System.nanoTime() - t0) / 1_000_000 }
        var sent = 0
        s.soTimeout = 250
        val p = DatagramPacket(ByteArray(4096), 4096)
        while (past() < ms && !stop()) {
            if (sent < 3 && past() >= sent * 600L) { sent++; s.send(DatagramPacket(ask, ask.size, GROUP, 1900)) }
            try { p.length = 4096; s.receive(p) } catch (_: SocketTimeoutException) { continue }
            val u = location(String(p.data, 0, p.length, Charsets.ISO_8859_1)) ?: continue
            if (seen.add("${p.address.hostAddress} $u")) found(p.address, u)
        }
    }
    /**
     * Второй способ найти телевизор — по адресам своей сети: общий запрос (SSDP) Wi-Fi теряет, а часть роутеров не пропускает
     * совсем (2026-12-27: с телефона не нашёлся, на прямое обращение отвечает всегда). Стучимся туда, где
     * проигрыватели живут у производителей; описание потом читает и проверяет read.
     */
    fun scan(my: Inet4Address, bind: (Socket) -> Unit, ports: List<Pair<Int, String>> = PORTS, stop: () -> Boolean = { false }, found: (InetAddress, String) -> Unit) {
        val a = my.address
        (1..254).filter { it != (a[3].toInt() and 0xff) }.chunked(64).forEach { part ->
            if (stop()) return
            java.nio.channels.Selector.open().use { sel ->
                val all = ArrayList<java.nio.channels.SocketChannel>()
                try {
                    for (n in part) for ((port, path) in ports) try {
                        val host = InetAddress.getByAddress(byteArrayOf(a[0], a[1], a[2], n.toByte()))
                        val c = java.nio.channels.SocketChannel.open().also { all += it }
                        c.configureBlocking(false)
                        bind(c.socket())
                        if (c.connect(InetSocketAddress(host, port))) found(host, "http://${host.hostAddress}:$port$path")
                        else c.register(sel, java.nio.channels.SelectionKey.OP_CONNECT, host to "http://${host.hostAddress}:$port$path")
                    } catch (_: IOException) { }
                    val t0 = System.nanoTime()
                    while (sel.keys().any { it.isValid } && !stop()) {
                        val left = 600 - (System.nanoTime() - t0) / 1_000_000
                        if (left <= 0) break
                        sel.select(left)
                        for (k in sel.selectedKeys()) {
                            val ok = try { (k.channel() as java.nio.channels.SocketChannel).finishConnect() } catch (_: IOException) { false }
                            @Suppress("UNCHECKED_CAST") val x = k.attachment() as Pair<InetAddress, String>
                            k.cancel()
                            if (ok) found(x.first, x.second)
                        }
                        sel.selectedKeys().clear()
                        sel.selectNow()
                    }
                } finally { all.forEach { try { it.close() } catch (_: IOException) { } } }
            }
        }
    }
    /** Samsung, Sony, Panasonic; у LG порт каждый раз другой — его находит только общий запрос */
    private val PORTS = listOf(9197 to "/dmr", 52323 to "/dmr.xml", 55000 to "/dmr/ddd.xml")

    internal fun location(reply: String): String? = if (!reply.startsWith("HTTP/1.1 200")) null else reply.lines().firstOrNull { it.startsWith("location:", true) }?.substringAfter(':')?.trim()

    /** описание → телевизор; null — не телевизор (колонка, роутер) или адрес чужой */
    fun read(host: InetAddress, location: String, dial: Dial): Tv? {
        val (port, path) = local(location, host) ?: return null
        val x = http(dial, host, port, "GET", path).text()
        val tag = { b: String, t: String -> Regex("<$t[^>]*>([^<]*)</$t>", RegexOption.IGNORE_CASE).find(b)?.groupValues?.get(1)?.let(::plain)?.trim() }
        val srv = Regex("<service>(.*?)</service>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(x).mapNotNull { m ->
            val b = m.groupValues[1]
            val type = tag(b, "serviceType") ?: return@mapNotNull null
            val c = tag(b, "controlURL") ?: return@mapNotNull null
            val (cp, cu) = if (c.startsWith("http", true)) local(c, host) ?: return@mapNotNull null else port to (if (c.startsWith("/")) c else path.substringBeforeLast('/') + "/" + c)
            type.split(':').let { it.getOrNull(it.size - 2) ?: "" } to Srv(type, cp, cu)
        }.toMap()
        val av = srv["AVTransport"] ?: return null
        val sink = srv["ConnectionManager"]?.let { try { call(host, it, "GetProtocolInfo", dial, inst = false)["Sink"] } catch (_: IOException) { null } } ?: ""
        val kinds = sink.split(',').mapNotNull { it.split(':').getOrNull(2)?.lowercase() }.toSet()
        if (kinds.isNotEmpty() && kinds.none { it.startsWith("video/") }) return null // колонка
        val maker = tag(x, "manufacturer") ?: ""
        val model = tag(x, "modelName") ?: ""
        return Tv(
            id = tag(x, "UDN") ?: "$host", name = title(tag(x, "friendlyName") ?: "", maker, model),
            model = listOf(maker.substringBefore(' ').takeIf { !model.startsWith(it, true) } ?: "", model).filter { it.isNotBlank() }.joinToString(" "),
            host = host, av = av, rc = srv["RenderingControl"],
            uhd = x.contains("UHD_SCREEN") || Regex("4K|UHD|8K").containsMatchIn(model), webm = kinds.any { it == "video/webm" || it.contains("mkv") || it.contains("matroska") },
        )
    }
    /** «[TV] TV» — заводское имя Samsung: показываем марку, иначе в списке просто «TV» */
    internal fun title(friendly: String, maker: String, model: String): String {
        val n = friendly.removePrefix("[TV]").trim()
        return if (n.isEmpty() || n.equals("TV", true)) (maker.substringBefore(' ') + " TV").trim() else n
    }

    /** адрес описания или управления: только этот же телевизор и только http; порт и путь */
    internal fun local(url: String, host: InetAddress): Pair<Int, String>? {
        val u = try { java.net.URI(url.trim()) } catch (_: Exception) { return null }
        if (!u.scheme.equals("http", true) || u.host != host.hostAddress) return null
        if (host !is Inet4Address || !(host.isSiteLocalAddress || host.isLinkLocalAddress || host.isLoopbackAddress)) return null
        return (if (u.port > 0) u.port else 80) to ((u.rawPath?.ifEmpty { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: ""))
    }

    /** команда телевизору; ответ — его поля */
    fun call(host: InetAddress, s: Srv, action: String, dial: Dial, args: List<Pair<String, String>> = emptyList(), inst: Boolean = true): Map<String, String> {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:$action xmlns:u=\"${s.type}\">" +
            (if (inst) "<InstanceID>0</InstanceID>" else "") + args.joinToString("") { (k, v) -> "<$k>${esc(v)}</$k>" } + "</u:$action></s:Body></s:Envelope>"
        val r = http(dial, host, s.port, "POST", s.path, listOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"${s.type}#$action\""), body.toByteArray())
        val t = r.text()
        val f = Regex("<(\\w+)(?: [^>]*)?>([^<]*)</\\1>").findAll(t).associate { it.groupValues[1] to plain(it.groupValues[2]) }
        if (r.code !in 200..299) throw Refused(f["errorCode"]?.toIntOrNull() ?: r.code, action)
        return f
    }

    /** описание ролика для телевизора (DIDL-Lite) */
    fun about(title: String, url: String, mime: String, ms: Long, thumb: String?): String =
        "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><item id=\"1\" parentID=\"0\" restricted=\"1\">" +
            "<dc:title>${esc(title)}</dc:title><upnp:class>object.item.videoItem.movie</upnp:class>" + (thumb?.let { "<upnp:albumArtURI>${esc(it)}</upnp:albumArtURI>" } ?: "") +
            "<res protocolInfo=\"http-get:*:$mime:$FEATURES\"" + (if (ms > 0) " duration=\"${clock(ms)}\"" else "") + ">${esc(url)}</res></item></DIDL-Lite>"
    /** «перемотка по байтам есть» — без этого часть телевизоров не даёт мотать */
    const val FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

    fun clock(ms: Long): String = "%d:%02d:%02d".format(java.util.Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60)
    /** «0:01:02.345» → мс; «NOT_IMPLEMENTED» и пустое — null */
    fun ms(s: String?): Long? {
        val p = s?.trim()?.split(':')?.takeIf { it.size == 3 } ?: return null
        return ((p[0].toLongOrNull() ?: return null) * 3600 + (p[1].toLongOrNull() ?: return null) * 60) * 1000 + ((p[2].toDoubleOrNull() ?: return null) * 1000).toLong()
    }
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun plain(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    private class Reply(val code: Int, val body: ByteArray) { fun text() = String(body, Charsets.UTF_8) }
    private const val MAX = 1024 * 1024
    private fun http(dial: Dial, host: InetAddress, port: Int, method: String, path: String, head: List<Pair<String, String>> = emptyList(), body: ByteArray? = null): Reply = dial.open(host, port).use { s ->
        s.soTimeout = 8_000
        val o = s.getOutputStream()
        o.write(buildString {
            append("$method $path HTTP/1.1\r\nHost: ${host.hostAddress}:$port\r\nConnection: close\r\nUser-Agent: Android UPnP/1.0 DLNADOC/1.50\r\n")
            head.forEach { (k, v) -> append("$k: $v\r\n") }
            if (body != null) append("Content-Length: ${body.size}\r\n")
            append("\r\n")
        }.toByteArray())
        body?.let { o.write(it) }
        o.flush()
        val i = s.getInputStream().buffered()
        val code = line(i).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("не HTTP")
        val h = generateSequence { line(i).ifEmpty { null } }.take(100).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() }
        val out = java.io.ByteArrayOutputStream()
        fun take(n: Long) { var left = n; val b = ByteArray(8192); while (left > 0) { val x = i.read(b, 0, minOf(left, 8192L).toInt()); if (x < 0) break; out.write(b, 0, x); left -= x; if (out.size() > MAX) throw IOException("слишком длинный ответ") } }
        if (h["transfer-encoding"].equals("chunked", true)) while (true) { val n = line(i).substringBefore(';').trim().toLongOrNull(16) ?: break; if (n <= 0) break; take(n); line(i) }
        else take(h["content-length"]?.toLongOrNull() ?: Long.MAX_VALUE)
        Reply(code, out.toByteArray())
    }
    private fun line(i: InputStream): String { val b = StringBuilder(); while (true) { val c = i.read(); if (c < 0 || c == '\n'.code) return b.toString().trimEnd('\r'); b.append(c.toChar()); if (b.length > 8192) throw IOException("слишком длинная строка") } }
}
