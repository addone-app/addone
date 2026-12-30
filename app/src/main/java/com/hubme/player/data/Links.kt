package com.hubme.player.data

import android.content.Context
import android.content.SharedPreferences
import java.net.URI
import java.net.URLDecoder

/** Ссылки YouTube: watch, youtu.be, shorts, live, embed, music; плейлисты; «t=1m30s». */
object Links {
    private val HOSTS = Regex("^(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtube-nocookie\\.com|youtu\\.be)$", RegexOption.IGNORE_CASE)
    private val ID = Regex("^[\\w-]{11}$")

    private fun parse(u: String): URI? = try {
        val t = u.trim()
        URI(if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(t)) t else "https://$t")
    } catch (_: Exception) { null }

    private fun query(uri: URI): Map<String, String> = (uri.rawQuery ?: "").split('&').mapNotNull {
        val i = it.indexOf('='); if (i <= 0) null else it.substring(0, i) to URLDecoder.decode(it.substring(i + 1), "UTF-8")
    }.toMap()

    fun id(u: String): String? {
        val uri = parse(u) ?: return null
        val host = uri.host ?: return null
        if (!HOSTS.matches(host)) return null
        val ok = { s: String? -> s?.takeIf { ID.matches(it) } }
        if (host.endsWith("youtu.be", true)) return ok(uri.path.trim('/').split('/').firstOrNull())
        ok(query(uri)["v"])?.let { return it }
        val m = Regex("^/(?:shorts|live|embed|v|e)/([\\w-]{11})").find(uri.path ?: "")
        return ok(m?.groupValues?.get(1))
    }

    fun playlist(u: String): String? {
        val uri = parse(u) ?: return null
        if (!HOSTS.matches(uri.host ?: return null)) return null
        return query(uri)["list"]?.takeIf { it.isNotBlank() }
    }

    /** ссылка на канал: «UC…» (номер) или адрес вида /@имя, /c/имя, /user/имя; иначе null */
    fun channel(text: String): String? {
        val u = Regex("(?<![\\w./-])(?:https?://)?(?:www\\.|m\\.)?youtube\\.com/[^\\s<>\"')\\]]+", RegexOption.IGNORE_CASE).find(text)?.value ?: return null
        val uri = parse(u) ?: return null
        if (!HOSTS.matches(uri.host ?: return null) || id(u) != null) return null
        val p = (uri.rawPath ?: "").trim('/').split('/')
        return when {
            p[0].startsWith("@") && p[0].length > 1 -> "https://www.youtube.com/" + p[0]
            p.size < 2 || p[1].isBlank() -> null
            p[0] == "channel" -> p[1].takeIf { Regex("^UC[\\w-]{22}$").matches(it) }
            p[0] == "c" || p[0] == "user" -> "https://www.youtube.com/${p[0]}/${p[1]}"
            else -> null
        }
    }

    fun isYouTube(u: String?) = u != null && (id(u) != null || playlist(u) != null)

    fun start(u: String): Double {
        val q = parse(u)?.let(::query) ?: return 0.0
        val t = q["t"] ?: q["start"] ?: ""
        Regex("^(\\d+)s?$").find(t)?.let { return it.groupValues[1].toDouble() }
        val m = Regex("^(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?$").find(t) ?: return 0.0
        return (m.groupValues[1].toDoubleOrNull() ?: 0.0) * 3600 + (m.groupValues[2].toDoubleOrNull() ?: 0.0) * 60 + (m.groupValues[3].toDoubleOrNull() ?: 0.0)
    }

    fun watch(id: String, at: Double = 0.0) = "https://www.youtube.com/watch?v=$id" + if (at > 0) "&t=${at.toLong()}s" else ""

    /** первая ссылка YouTube в тексте (то, чем поделились) */
    fun find(text: String): String? = Regex("(?:https?://)?(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtu\\.be)/[^\\s<>\"')\\]]+", RegexOption.IGNORE_CASE)
        .findAll(text).map { it.value }.firstOrNull { isYouTube(it) }

    fun thumb(id: String, hq: Boolean = false) = "https://i.ytimg.com/vi/$id/${if (hq) "hqdefault" else "mqdefault"}.jpg"
}

/**
 * Настройки и состояние между запусками: очередь, место в роликах, досмотренное, выбор качества и т. п.
 * Значения лежат в памяти уже разобранными; JSON собирается и пишется в фоне, по порядку. До 1.14 каждое чтение
 * разбирало JSON заново, а запись собирала его в главном потоке: место в ролике (до 300 записей) — каждые 5 с,
 * досмотренное (до 3000) и история (до 300 роликов) — на каждый ролик. Это главный поток, тот же, что рисует
 * интерфейс и кадры видео.
 */
class Prefs(ctx: Context) {
    private val app = ctx.applicationContext ?: ctx
    val main: SharedPreferences = ctx.getSharedPreferences("hubme-player", Context.MODE_PRIVATE)
    /**
     * Большое и частое — каждое в своём файле: Android переписывает файл настроек целиком, и место в ролике каждые
     * несколько секунд тянуло за собой историю, вкус и ленту (аудит 1.18: до сотен МБ записи в час)
     */
    private val own = setOf("pos", "watched", "history", "ytHistory", "recCache", "streams", "extras", "taste", "ntfSeen", "ntfLast", "airSeen")
    private val files = java.util.concurrent.ConcurrentHashMap<String, SharedPreferences>()
    fun sp(key: String): SharedPreferences = if (key !in own) main else files.getOrPut(key) {
        app.getSharedPreferences("hubme-$key", Context.MODE_PRIVATE).also { f ->
            // до 1.18 лежало в общем файле — переносим один раз
            val old = try { main.getString(key, null) } catch (_: Exception) { null }
            if (old != null) { if (!f.contains(key)) f.edit().putString(key, old).commit(); main.edit().remove(key).apply() }
        }
    }
    val mem = java.util.concurrent.ConcurrentHashMap<String, Any>()
    val io: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "prefs").apply { isDaemon = true } }
    /** «значения нет» в памяти (в ConcurrentHashMap null не положить) */
    object None

    inline fun <reified T> get(key: String, def: T): T {
        val c = mem[key]
        if (c === None) return def
        if (c is T) return c
        val v: T? = try { sp(key).getString(key, null)?.let { J.decodeFromString<T>(it) } } catch (_: Exception) { null }
        if (c == null) mem[key] = v ?: None
        return v ?: def
    }

    inline fun <reified T> put(key: String, v: T) {
        // снимок: список или словарь могут менять дальше, пока фоновый поток собирает JSON
        val snap: Any? = when (v) { is Map<*, *> -> LinkedHashMap(v); is Set<*> -> LinkedHashSet(v); is List<*> -> ArrayList(v); else -> v }
        mem[key] = snap ?: None
        io.execute { try { @Suppress("UNCHECKED_CAST") sp(key).edit().putString(key, J.encodeToString(snap as T)).apply() } catch (_: Exception) { } }
    }
}
