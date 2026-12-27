package com.hubme.player.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private val JsonElement?.num: Double? get() = (this as? JsonPrimitive)?.content?.toDoubleOrNull()

/** реклама внутри ролика: от и до, мс */
data class Ad(val from: Long, val to: Long)

/**
 * Реклама, которую автор вставил в сам ролик, — по разметке зрителей SponsorBlock (sponsor.ajay.app, данные CC BY-NC-SA 4.0).
 * Работает, только если включено в настройках.
 *
 * Номер ролика сервису не отправляется: уходят первые 4 знака его SHA-256, в ответ приходит разметка всех роликов с таким
 * началом, нужный выбираем здесь. Сервис видит адрес телефона, как любой сайт; ни cookies, ни аккаунта в запросе нет.
 */
object Sponsor {
    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()

    fun url(id: String): String {
        val sha = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
        return "https://sponsor.ajay.app/api/skipSegments/${sha.take(4)}?categories=" + URLEncoder.encode("[\"sponsor\"]", "UTF-8") + "&actionTypes=" + URLEncoder.encode("[\"skip\"]", "UTF-8")
    }

    /** из ответа — отрезки этого ролика: без отклонённых зрителями, без разметки старой версии ролика, пересечения склеены */
    fun parse(body: String, id: String, duration: Double?): List<Ad> {
        val list = (J.parseToJsonElement(body) as? JsonArray).orEmpty().filter { it.at("videoID").s == id }.flatMap { it.at("segments").arr }
        val ads = list.mapNotNull { x ->
            val a = x.at("segment", 0).num ?: return@mapNotNull null
            val b = x.at("segment", 1).num ?: return@mapNotNull null
            if (x.at("category").s != "sponsor" || x.at("actionType").s != "skip") return@mapNotNull null
            if ((x.at("votes").num ?: 0.0) < 0 && x.at("locked").num != 1.0) return@mapNotNull null
            // ролик с тех пор перемонтировали — отрезки сдвинулись
            val made = x.at("videoDuration").num ?: 0.0
            if (made > 0 && duration != null && duration > 0 && kotlin.math.abs(made - duration) > 5) return@mapNotNull null
            if (a < 0 || b - a < 2) null else Ad((a * 1000).toLong(), (b * 1000).toLong())
        }.sortedBy { it.from }
        val out = ArrayList<Ad>()
        for (x in ads) {
            val last = out.lastOrNull()
            if (last != null && x.from <= last.to + 1000) out[out.lastIndex] = last.copy(to = maxOf(last.to, x.to)) else out.add(x)
        }
        return out
    }

    /** null — не ответил; пустой список — разметки нет */
    suspend fun load(id: String, duration: Double?): List<Ad>? {
        repeat(2) { n ->
            val r = withContext(Dispatchers.IO) {
                try {
                    http.newCall(Request.Builder().url(url(id)).build()).execute().use { a ->
                        if (a.code == 404) emptyList() else if (!a.isSuccessful) null else parse(a.body!!.string(), id, duration)
                    }
                } catch (_: Exception) { null }
            }
            if (r != null) return r
            if (n == 0) delay(5_000)
        }
        return null
    }
}
