package com.hubme.player.player

import com.hubme.player.data.DirectFile
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Что телевизор получает вместо ссылок YouTube (без сети и Android — проверяется тестами).
 *
 * Обычный ролик — DASH из прямых файлов YouTube: H.264 до 1080p и AAC, их понимает любой Chromecast, и они есть даже у
 * свежих роликов, где списки HLS ещё битые. Прямой эфир — HLS: только H.264, одна дорожка звука, хвост окна.
 */
object CastFeed {
    /** где в mp4 лежит заголовок (0…init) и указатель кусков sidx (index) */
    data class Index(val init: LongRange, val index: LongRange)

    private fun u32(b: ByteArray, i: Int): Long =
        ((b[i].toLong() and 0xff) shl 24) or ((b[i + 1].toLong() and 0xff) shl 16) or ((b[i + 2].toLong() and 0xff) shl 8) or (b[i + 3].toLong() and 0xff)

    /** по началу файла: ftyp, moov, sidx; самого sidx целиком может не быть — хватает его заголовка */
    fun index(head: ByteArray): Index? {
        var i = 0
        while (i + 8 <= head.size) {
            val n = u32(head, i)
            if (n < 8) return null
            if (String(head, i + 4, 4, Charsets.ISO_8859_1) == "sidx") return if (i == 0) null else Index(0L..(i - 1L), i.toLong()..(i + n - 1))
            if (i + n > head.size) return null
            i += n.toInt()
        }
        return null
    }

    /** настоящая длина по sidx, с: у YouTube длительность округлена до секунды, и телевизор ждал бы лишний хвост */
    fun seconds(sidx: ByteArray): Double? {
        if (sidx.size < 32 || u32(sidx, 0) > sidx.size) return null
        val scale = u32(sidx, 16).takeIf { it > 0 } ?: return null
        var i = if (sidx[8].toInt() == 0) 28 else 36
        if (i + 4 > sidx.size) return null
        val n = (u32(sidx, i) and 0xffff).toInt()
        i += 4
        if (n == 0 || i + n * 12 > sidx.size) return null
        var t = 0L
        repeat(n) { t += u32(sidx, i + 4); i += 12 }
        return t.toDouble() / scale
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")

    /** видео — не выше maxH и не выше 1080p; если ниже ничего нет — самое маленькое */
    fun videos(all: List<DirectFile>, maxH: Int): List<DirectFile> {
        val v = all.filter { it.height > 0 }.sortedBy { it.height }
        val cap = minOf(maxH, 1080)
        return v.filter { Engine.qh(it.width, it.height) <= cap }.ifEmpty { v.take(1) }
    }

    /** один файл не выше maxH: самый чёткий, из равных — HDR, потом больше кадров в секунду; ниже ничего нет — самый маленький */
    fun best(all: List<DirectFile>, maxH: Int): DirectFile? {
        val v = all.filter { it.height > 0 }
        return v.filter { Engine.qh(it.width, it.height) <= maxH }.maxWithOrNull(compareBy({ Engine.qh(it.width, it.height) }, { it.hdr }, { it.fps }, { it.bitrate })) ?: v.minByOrNull { it.height }
    }

    /** звук: выбранный язык, иначе исходный */
    fun audio(all: List<DirectFile>, lang: String?): DirectFile? {
        val a = all.filter { it.height == 0 }
        val best = { l: List<DirectFile> -> l.maxByOrNull { it.bitrate } }
        return (if (lang != null) best(a.filter { it.lang == lang }) ?: best(a.filter { it.lang?.substringBefore('-') == lang.substringBefore('-') }) else null)
            ?: best(a.filter { it.original }) ?: best(a)
    }

    fun mpd(seconds: Double, video: List<Triple<DirectFile, Index, String>>, audio: Triple<DirectFile, Index, String>): String = buildString {
        fun rep(id: String, f: DirectFile, x: Index, url: String, extra: String) {
            append("<Representation id=\"$id\" bandwidth=\"${f.bitrate.coerceAtLeast(1)}\" codecs=\"${esc(f.codecs)}\"$extra><BaseURL>${esc(url)}</BaseURL>")
            append("<SegmentBase indexRange=\"${x.index.first}-${x.index.last}\"><Initialization range=\"${x.init.first}-${x.init.last}\"/></SegmentBase></Representation>")
        }
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" type=\"static\" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\" ")
        append("minBufferTime=\"PT2S\" mediaPresentationDuration=\"PT${"%.3f".format(java.util.Locale.US, seconds)}S\"><Period>")
        append("<AdaptationSet id=\"1\" contentType=\"video\" mimeType=\"video/mp4\" subsegmentAlignment=\"true\" subsegmentStartsWithSAP=\"1\">")
        video.forEachIndexed { i, (f, x, u) -> rep("v$i", f, x, u, " width=\"${f.width}\" height=\"${f.height}\"" + if (f.fps > 0) " frameRate=\"${f.fps}\"" else "") }
        append("</AdaptationSet><AdaptationSet id=\"2\" contentType=\"audio\" mimeType=\"audio/mp4\" subsegmentAlignment=\"true\" subsegmentStartsWithSAP=\"1\"")
        audio.first.lang?.let { append(" lang=\"${esc(it)}\"") }
        append(">")
        rep("a", audio.first, audio.second, audio.third, "")
        append("</AdaptationSet></Period></MPD>")
    }

    // ── HLS: прямой эфир и запасной путь ──
    class Master(val text: String, /** звук отдельными кусками AAC (не внутри видео) */ val splitAudio: Boolean)

    private val URI_ = Regex("URI=\"([^\"]+)\"")
    private fun attr(l: String, k: String) = Regex("(?:^|[:,])$k=(?:\"([^\"]*)\"|([^,]*))").find(l)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    /** общий список: H.264 до maxH, одна группа и один язык звука; path — наш адрес вместо адреса YouTube */
    fun master(text: String, lang: String?, maxH: Int, path: (String, Boolean) -> String): Master? {
        val lines = text.lines().map { it.trim() }
        class V(val inf: String, val url: String, val h: Int, val group: String?)
        val all = lines.indices.mapNotNull { i ->
            val l = lines[i]
            if (!l.startsWith("#EXT-X-STREAM-INF") || !l.contains("avc1")) return@mapNotNull null
            val u = lines.getOrNull(i + 1)?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            val (w, h) = attr(l, "RESOLUTION")?.split('x')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 } ?: return@mapNotNull null
            V(l, u, Engine.qh(w, h), attr(l, "AUDIO"))
        }
        if (all.isEmpty()) return null
        // группа звука — та, с которой идёт самое высокое качество (у YouTube 234 — обычный AAC, 233 — сжатый)
        val group = all.maxBy { it.h }.group
        val mine = all.filter { it.group == group }
        val vs = mine.filter { it.h <= minOf(maxH, 1080) }.ifEmpty { listOf(mine.minBy { it.h }) }.distinctBy { it.h }
        val out = ArrayList<String>()
        out += "#EXTM3U"
        out += "#EXT-X-INDEPENDENT-SEGMENTS"
        var split = false
        if (group != null) {
            val media = lines.filter { it.startsWith("#EXT-X-MEDIA") && it.contains("TYPE=AUDIO") && attr(it, "GROUP-ID") == group && URI_.containsMatchIn(it) }
            val m = lang?.let { x -> media.firstOrNull { attr(it, "LANGUAGE") == x } }
                ?: media.firstOrNull { attr(it, "DEFAULT") == "YES" }
                ?: media.firstOrNull { (attr(it, "NAME") ?: "").lowercase().let { n -> n.contains("original") || n.contains("оригинал") } }
                ?: media.firstOrNull()
            if (m != null) {
                split = true
                out += "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Звук\",DEFAULT=YES,AUTOSELECT=YES" + (attr(m, "LANGUAGE")?.let { ",LANGUAGE=\"$it\"" } ?: "") + ",URI=\"${path(URI_.find(m)!!.groupValues[1], true)}\""
            }
        }
        vs.sortedBy { it.h }.forEach { v ->
            out += "#EXT-X-STREAM-INF:" + listOfNotNull(
                "BANDWIDTH=${attr(v.inf, "BANDWIDTH") ?: "1000000"}", attr(v.inf, "CODECS")?.let { "CODECS=\"$it\"" },
                "RESOLUTION=${attr(v.inf, "RESOLUTION")}", attr(v.inf, "FRAME-RATE")?.let { "FRAME-RATE=$it" }, if (split) "AUDIO=\"a\"" else null,
            ).joinToString(",")
            out += path(v.url, false)
        }
        return Master(out.joinToString("\n", postfix = "\n"), split)
    }

    /**
     * Список кусков: адреса — наши. Эфир: YouTube держит окно в час (720 кусков, больше мегабайта) и обновлять его надо
     * каждые 5 с — оставляем последние keep, номер и время первого пересчитываем.
     */
    fun list(text: String, live: Boolean, keep: Int = 24, path: (String) -> String): String {
        val head = ArrayList<String>()
        val segs = ArrayList<MutableList<String>>()
        var cur = ArrayList<String>()
        var end = false
        for (raw in text.lines()) {
            val l = raw.trim()
            when {
                l.isEmpty() || l.startsWith("#EXT-X-DATERANGE") || l.startsWith("#EXT-X-CUEPOINT") -> Unit
                l == "#EXT-X-ENDLIST" -> end = true
                !l.startsWith("#") -> { cur += path(l); segs += cur; cur = ArrayList() }
                l == "#EXTM3U" || HEAD.any { l.startsWith(it) } -> head += l
                else -> cur += URI_.replace(l) { "URI=\"${path(it.groupValues[1])}\"" }
            }
        }
        val drop = if (live && !end) (segs.size - keep).coerceAtLeast(0) else 0
        val out = ArrayList<String>()
        if (drop == 0) { out += head; segs.forEach { out += it } } else {
            val gone = segs.take(drop)
            val breaks = gone.count { g -> g.any { it == "#EXT-X-DISCONTINUITY" } }
            var seq = false
            var dis = false
            head.forEach { l ->
                out += when {
                    l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> { seq = true; "#EXT-X-MEDIA-SEQUENCE:${(l.substringAfter(':').trim().toLongOrNull() ?: 0) + drop}" }
                    l.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") -> { dis = true; "#EXT-X-DISCONTINUITY-SEQUENCE:${(l.substringAfter(':').trim().toLongOrNull() ?: 0) + breaks}" }
                    else -> l
                }
            }
            if (!seq) out += "#EXT-X-MEDIA-SEQUENCE:$drop"
            if (!dis && breaks > 0) out += "#EXT-X-DISCONTINUITY-SEQUENCE:$breaks"
            val kept = segs.drop(drop)
            // заголовок кусков и ключ действуют до следующих таких же — переносим последние из отрезанных
            for (tag in listOf("#EXT-X-KEY", "#EXT-X-MAP")) if (kept.first().none { it.startsWith(tag) }) gone.flatten().lastOrNull { it.startsWith(tag) }?.let { out += it }
            if (kept.first().none { it.startsWith(PDT) }) clock(gone)?.let { out += PDT + it }
            kept.forEach { out += it }
        }
        if (end) out += "#EXT-X-ENDLIST"
        return out.joinToString("\n", postfix = "\n")
    }

    private const val PDT = "#EXT-X-PROGRAM-DATE-TIME:"
    private val HEAD = listOf("#EXT-X-VERSION", "#EXT-X-TARGETDURATION", "#EXT-X-MEDIA-SEQUENCE", "#EXT-X-DISCONTINUITY-SEQUENCE", "#EXT-X-PLAYLIST-TYPE", "#EXT-X-INDEPENDENT-SEGMENTS", "#EXT-X-START")

    /** время начала куска, следующего за отрезанными: по нему телевизор сводит звук и видео */
    private fun clock(gone: List<List<String>>): String? {
        var t: OffsetDateTime? = null
        for (g in gone) {
            g.firstOrNull { it.startsWith(PDT) }?.let { l -> t = try { OffsetDateTime.parse(l.removePrefix(PDT)) } catch (_: Exception) { null } }
            val d = g.firstOrNull { it.startsWith("#EXTINF:") }?.removePrefix("#EXTINF:")?.substringBefore(',')?.toDoubleOrNull() ?: 0.0
            t = t?.plus((d * 1000).toLong(), ChronoUnit.MILLIS)
        }
        return t?.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSxxx"))
    }
}
