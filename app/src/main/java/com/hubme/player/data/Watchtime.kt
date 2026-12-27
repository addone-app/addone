package com.hubme.player.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.security.SecureRandom
import java.util.Locale

/**
 * Просмотр — в историю аккаунта YouTube с местом, где остановились, как это делает плеер сайта. Раньше в историю уходило
 * только досмотренное (yt-dlp --mark-watched), брошенное на середине YouTube не видел и рекомендовал снова.
 *
 * `player` (клиент WEB, со входом) → playbackTracking → один раз на просмотр «начал смотреть» (videostatsPlaybackUrl:
 * ролик встаёт в историю), дальше только «досюда» (videostatsWatchtimeUrl: st/et/cmt — место и полоска). Один просмотр —
 * один cpn на 3 ч: просмотры ролику не накручиваем. Сигналы — только на https *.youtube.com, с cookies входа.
 */
class Watchtime(private val api: InnerTube, private val account: Account) {
    private var sts: Pair<Long, Int>? = null
    private class View(val since: Long, val wt: String, val cpn: String, val len: Double, var last: Double)
    private val views = HashMap<String, View>()
    private val rnd = SecureRandom()

    /**
     * signatureTimestamp нынешнего плеера YouTube: без него `player` у WEB отвечает «Необходимо перезагрузить страницу», и
     * годится только текущий. Он есть в странице youtube.com («"STS":20774»); держим 6 ч, не подошёл — берём заново.
     */
    suspend fun sts(fresh: Boolean): Int {
        sts?.takeIf { !fresh && System.currentTimeMillis() - it.first < 6 * 3600_000L }?.let { return it.second }
        val html = withContext(Dispatchers.IO) {
            val req = Request.Builder().url("${InnerTube.ORIGIN}/").header("User-Agent", InnerTube.UA).header("Accept-Language", Lang.code).build()
            try { api.http.newCall(req).execute().use { it.body?.string() } } catch (_: java.io.IOException) { null }
        } ?: throw YtError("нет связи с YouTube")
        val v = parseSts(html) ?: throw YtError("не узнал версию плеера YouTube")
        sts = System.currentTimeMillis() to v
        return v
    }

    /** записать место `at` (с): итог — (процент, новый ли это просмотр) */
    suspend fun mark(id: String, at: Double): Pair<Int, Boolean> {
        val now = System.currentTimeMillis()
        views.entries.removeAll { now - it.value.since > 3 * 3600_000L }
        var v = views[id]
        val fresh = v == null
        if (v == null) {
            var r: JsonElement? = null
            for (again in listOf(false, true)) {
                val s = sts(again)
                r = api.post("player", buildJsonObject {
                    put("videoId", id)
                    putJsonObject("playbackContext") { putJsonObject("contentPlaybackContext") { put("signatureTimestamp", s) } }
                    put("contentCheckOk", true); put("racyCheckOk", true)
                }, auth = true)
                if (r.at("playbackTracking", "videostatsWatchtimeUrl", "baseUrl").s != null) break
            }
            val pb = r.at("playbackTracking", "videostatsPlaybackUrl", "baseUrl").s
            val wt = r.at("playbackTracking", "videostatsWatchtimeUrl", "baseUrl").s
            if (pb == null || wt == null) {
                val why = r.at("playabilityStatus", "reason").s ?: r.at("playabilityStatus", "status").s ?: "в ответе нет адресов просмотра"
                throw YtError("YouTube не дал записать просмотр: $why")
            }
            val len = r.at("videoDetails", "lengthSeconds").s?.toDoubleOrNull() ?: 0.0
            val c = cpn()
            ping(withQuery(pb, listOf("ver" to "2", "cpn" to c, "cmt" to "0", "el" to "detailpage")) ?: throw YtError("чужой адрес просмотра"), id)
            v = View(now, wt, c, len, 0.0)
        }
        if (v.len <= 0 && at == Double.MAX_VALUE) { views[id] = v; return 0 to fresh }
        val a = if (v.len > 0) minOf(at, v.len) else at
        val cmt = "%.3f".format(Locale.US, a)
        val st = "%.3f".format(Locale.US, minOf(v.last, a))
        val url = withQuery(v.wt, listOf("ver" to "2", "cpn" to v.cpn, "cmt" to cmt, "el" to "detailpage", "st" to st, "et" to cmt)) ?: throw YtError("чужой адрес просмотра")
        views[id] = v
        try { ping(url, id) } finally { v.last = a }
        return (if (v.len > 0) Math.round(a / v.len * 100).toInt() else 0) to fresh
    }

    /** досмотрен: место — длина ролика (как yt-dlp --mark-watched); длина неизвестна — ошибка (тогда запасной путь) */
    suspend fun markDone(id: String): Int {
        val (pct, _) = mark(id, Double.MAX_VALUE)
        if (pct <= 0) throw YtError("длина ролика неизвестна")
        return pct
    }

    private suspend fun ping(url: String, id: String) = withContext(Dispatchers.IO) {
        val u = url.toHttpUrlOrNull() ?: throw YtError("чужой адрес просмотра")
        val b = Request.Builder().url(u).header("User-Agent", InnerTube.UA).header("Origin", InnerTube.ORIGIN).header("Referer", "${InnerTube.ORIGIN}/watch?v=$id")
        account.cookieHeader(u)?.let { b.header("Cookie", it) } ?: throw YtError("нет входа в YouTube")
        try {
            api.http.newCall(b.build()).execute().use { r -> if (!r.isSuccessful) throw YtError("ответ ${r.code}") }
        } catch (e: java.io.IOException) { throw YtError("нет связи с YouTube") }
    }

    /** номер просмотра — 16 знаков из алфавита плеера сайта */
    private fun cpn(): String {
        val a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        return (0 until 16).map { a[rnd.nextInt(64)] }.joinToString("")
    }

    companion object {
        fun parseSts(html: String): Int? = Regex("\"STS\":(\\d+)").find(html)?.groupValues?.get(1)?.toIntOrNull()

        /** адрес сигнала с нашими параметрами вместо тех, что в нём уже были; не https *.youtube.com — null (cookies туда не шлём) */
        fun withQuery(base: String, set: List<Pair<String, String>>): String? {
            val u = base.toHttpUrlOrNull() ?: return null
            if (!u.isHttps || !(u.host == "youtube.com" || u.host.endsWith(".youtube.com"))) return null
            val b = u.newBuilder()
            set.forEach { (k, v) -> b.setQueryParameter(k, v) }
            return b.build().toString()
        }
    }
}
