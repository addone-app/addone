package com.hubme.player.player

import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Ссылки ролика, который идёт на телевизор. YouTube порой выдаёт урезанные: первую минуту файл отдаёт, дальше отвечает 403
 * (замер 2026-12-27: у одного ролика — 2 раза из 3, у других — ни разу), а через 6 часов ссылка устаревает совсем.
 * Файл при этом тот же самый: берём свежую ссылку и продолжаем с того же байта — телевизор ничего не замечает.
 */
class CastLinks(
    private val http: Call.Factory,
    private val headers: Map<String, String>,
    private val log: (String) -> Unit = {},
    /** все ссылки на файлы ролика из свежего разбора; null — разобрать не вышло */
    private val ask: () -> List<String>?,
) {
    private val now = ConcurrentHashMap<String, String>()
    private val mine = ConcurrentHashMap.newKeySet<String>()
    private var tries = 0
    private var last = 0L

    /** какие файлы заняты показом: менять ссылки надо всем сразу, из одного разбора */
    fun add(url: String) { mine += url }
    /** действующая ссылка вместо той, с которой начали */
    fun url(first: String) = now[first] ?: first

    /** по ссылке bad отказали: взять свежую. true — можно спрашивать снова */
    @Synchronized fun renew(first: String, bad: String): Boolean {
        if (url(first) != bad) return true // сменили, пока ждали очереди
        if (System.nanoTime() - last > 600_000_000_000L) tries = 0
        while (tries < MAX) {
            tries++; last = System.nanoTime()
            val got = ask()?.mapNotNull { u -> id(u)?.let { it to u } }?.toMap() ?: continue
            val next = mine.associateWith { got[id(it)] ?: run { log("ссылки: файл у YouTube сменился"); return false } }
            if (!next.values.all(::whole)) continue
            now.putAll(next)
            log("ссылки: свежие, с попытки $tries")
            return true
        }
        log("ссылки: YouTube даёт только начало ролика")
        return false
    }
    /** проверить заранее, пока телевизор показывает начало; true — ролик доступен целиком */
    fun check(): Boolean { val bad = mine.firstOrNull { !whole(url(it)) } ?: return true; return renew(bad, url(bad)) }

    /** отдаёт ли YouTube файл дальше начала: сто байт ближе к концу. Нет ответа — не повод менять ссылку */
    private fun whole(url: String): Boolean {
        val n = url.toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull() ?: return true
        val at = n * 9 / 10
        return try { http.newCall(Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.header("Range", "bytes=$at-${minOf(at + 99, n - 1)}").build()).execute().use { it.code !in GONE } } catch (_: IOException) { true }
    }

    companion object {
        private const val MAX = 5
        val GONE = setOf(403, 404, 410)
        /** тот же файл: формат, длина и время записи совпадают */
        internal fun id(url: String): String? = url.toHttpUrlOrNull()?.let { u -> listOf("itag", "clen", "lmt").map { u.queryParameter(it) ?: return null }.joinToString("/") }
    }
}
