package com.hubme.player.player

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.ArrayDeque
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Ролик до 4K одним файлом — для телевизоров с DLNA (1.24). YouTube отдаёт 4K двумя файлами WebM: видео VP9 и звук Opus,
 * а телевизору нужен один. Склеиваем на ходу, ничего не перекодируя и не сохраняя: на каждый отрезок видео (4–5 с, до
 * опорного кадра) — один Cluster, внутри кадры и звук вперемешку, по времени. Мелко — обязательно: когда звук отрезка
 * стоял одним куском перед видео, Samsung на 5,4 с звука зависал — ждал картинку, а очередь звука уже полна.
 *
 * Длина файла и место каждого куска известны заранее — из указателей (Cues) обоих файлов, поэтому телевизор сам
 * перематывает и своим пультом. Для этого в отрезке есть запас под звук, остаток забит пустым элементом Void: сколько
 * займёт звук, до загрузки неизвестно, а места отрезков должны быть одни и те же при каждом запросе.
 * Проверено на Samsung 2020 года: 4K 60 кадров, перемотка. Нарезанный MP4 (fMP4) он обрывает на первом куске.
 */
class WebMix private constructor(private val head: ByteArray, private val parts: List<Part>, private val audio: Src, val length: Long) {
    /** отрезок: at — место в нашем файле, len — сколько занимает; видео — size байт с места from его файла */
    private class Part(val at: Long, val ms: Long, val end: Long, val len: Long, val from: Long, val size: Long)
    /** заголовок файла YouTube; cues — время куска, мс, и его место в файле; end — конец файла */
    class Src(internal val ebml: ByteArray, internal val info: ByteArray, internal val track: ByteArray, internal val cues: List<Pair<Long, Long>>, val end: Long)
    private class Block(val ms: Long, val b: ByteArray, /** где в b номер дорожки, за ним два байта времени */ val at: Int)

    /** откуда брать: video — подряд с места до места, audio — кусок целиком */
    interface From { fun video(from: Long, to: Long): InputStream; fun audio(from: Long, to: Long): ByteArray }

    private val near = object : LinkedHashMap<Int, List<Block>>(8, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, List<Block>>) = size > 6 }

    /** байты с from по to включительно */
    fun write(from: Long, to: Long, src: From, out: OutputStream) {
        val o = Cut(out, from, to)
        o.write(head)
        if (o.done) return
        var i = parts.binarySearchBy(maxOf(from, head.size.toLong())) { it.at }.let { if (it >= 0) it else -it - 2 }
        // видео — одним чтением через все отрезки: его файл в нашем идёт подряд. С середины отрезка — читаем его с начала
        // и лишнее не отдаём: раскладка внутри зависит от кадров. Перематывает телевизор всегда на начало отрезка
        src.video(parts[i].from, parts.last().let { it.from + it.size }).use { v -> while (i < parts.size && !o.done) part(i++, v, src, o) }
    }

    /** пишет дальше только своё окно [from, to]; at — место в файле */
    private class Cut(private val out: OutputStream, private val from: Long, private val to: Long) : OutputStream() {
        var at = 0L
        val done get() = at > to
        override fun write(b: Int) = write(byteArrayOf(b.toByte()))
        override fun write(b: ByteArray, off: Int, len: Int) {
            val a = maxOf(from - at, 0L); val z = minOf(to - at + 1, len.toLong())
            if (a < z) out.write(b, off + a.toInt(), (z - a).toInt())
            at += len
        }
    }

    private fun part(i: Int, v: InputStream, src: From, out: Cut) {
        val x = parts[i]
        out.at = x.at
        val h = ByteArray(22)
        size8(h, put(h, 0, CLUSTER, 4), x.len - 12); h[12] = 0xE7.toByte(); h[13] = 0x88.toByte(); put(h, 14, x.ms, 8)
        out.write(h)
        val sound = sound(i, src)
        var k = 0
        var left = x.size // сколько видео этого отрезка ещё не прочитано
        fun say(until: Long) {
            while (k < sound.size && sound[k].ms <= until) {
                val b = sound[k++]
                if (out.at - x.at + b.b.size + left + VOID > x.len) continue // не бывает: запас с избытком
                val c = b.b.copyOf(); c[b.at] = 0x82.toByte(); put(c, b.at + 1, (b.ms - x.ms) and 0xffff, 2)
                out.write(c)
            }
        }
        val buf = ByteArray(64 * 1024)
        fun full(b: ByteArray, at: Int, n: Int) { var o = at; while (o < at + n) { val r = v.read(b, o, at + n - o); if (r < 0) throw IOException("видео кончилось раньше"); o += r } }
        var t = 0L
        while (left > 0 && !out.done) {
            full(buf, 0, 1)
            val n = Integer.numberOfLeadingZeros(buf[0].toInt() and 0xff) - 23
            if (n > 4) throw IOException("видео не разобрать")
            full(buf, 1, n)
            val m = Integer.numberOfLeadingZeros(buf[n].toInt() and 0xff) - 23
            if (m > 8) throw IOException("видео не разобрать")
            full(buf, n + 1, m - 1)
            val e = el(buf, 0) ?: throw IOException("видео не разобрать")
            val size = e.end - e.at
            left -= e.at
            if (e.id == CLUSTER) continue // заходим внутрь: у отрезка свой Cluster
            left -= size
            if (left < 0) throw IOException("видео не разобрать")
            when (e.id) {
                0xE7L -> { full(buf, 0, size.toInt()); t = num(buf, 0, size.toInt()) }
                0xA3L -> {
                    full(buf, e.at, 3) // номер дорожки и время
                    val ms = t + s16(buf, e.at + 1)
                    left += size; say(ms + LEAD); left -= size
                    put(buf, e.at + 1, (ms - x.ms) and 0xffff, 2)
                    out.write(buf, 0, e.at + 3)
                    var rest = size - 3
                    while (rest > 0 && !out.done) { val r = v.read(buf, 0, minOf(rest, buf.size.toLong()).toInt()); if (r < 0) throw IOException("видео кончилось раньше"); out.write(buf, 0, r); rest -= r }
                }
                0xA0L -> { // кадр в BlockGroup: время — у блока внутри
                    if (size > 16L * 1024 * 1024) throw IOException("видео не разобрать")
                    val b = ByteArray(e.at + size.toInt()); buf.copyInto(b, 0, 0, e.at); full(b, e.at, size.toInt())
                    val q = child(b, El(e.id, e.at, b.size.toLong()), 0xA1L) ?: throw IOException("видео не разобрать")
                    val ms = t + s16(b, q.at + 1)
                    left += size; say(ms + LEAD); left -= size
                    put(b, q.at + 1, (ms - x.ms) and 0xffff, 2); out.write(b)
                }
                else -> { var rest = size; while (rest > 0) { val r = v.read(buf, 0, minOf(rest, buf.size.toLong()).toInt()); if (r < 0) throw IOException("видео кончилось раньше"); rest -= r } }
            }
        }
        if (out.done) return
        say(Long.MAX_VALUE)
        // остаток — пустой элемент; он не короче девяти байт: место под свой заголовок Cluster и под Void отложено
        val rest = x.len - (out.at - x.at)
        h[0] = 0xEC.toByte(); size8(h, 1, rest - VOID); out.write(h, 0, VOID)
        val zero = ByteArray(16 * 1024)
        var z = rest - VOID
        while (z > 0 && !out.done) { val n = minOf(z, zero.size.toLong()).toInt(); out.write(zero, 0, n); z -= n }
    }

    /** звук отрезка: блоки Opus от его начала до начала следующего */
    private fun sound(i: Int, src: From): List<Block> {
        val x = parts[i]
        val out = ArrayList<Block>()
        var j = audio.cues.indexOfLast { it.first <= x.ms }.coerceAtLeast(0)
        while (j < audio.cues.size && audio.cues[j].first < x.end) blocks(j++, src).filterTo(out) { it.ms < x.end && (it.ms >= x.ms || i == 0) }
        return out
    }

    private fun blocks(j: Int, src: From): List<Block> {
        synchronized(near) { near[j] }?.let { return it }
        val b = src.audio(audio.cues[j].second, audio.cues.getOrNull(j + 1)?.second ?: audio.end)
        val out = ArrayList<Block>()
        var i = 0
        while (i < b.size) { // кусок по указателю — один Cluster или несколько подряд
            val c = el(b, i) ?: break
            if (c.id == CLUSTER) {
                var k = c.at
                var t = 0L
                val end = minOf(c.end, b.size.toLong()).toInt()
                while (k < end) {
                    val e = el(b, k) ?: break
                    if (e.end > end) break
                    when (e.id) {
                        0xE7L -> t = num(b, e.at, e.end.toInt())
                        0xA3L -> out += Block(t + s16(b, e.at + 1), b.copyOfRange(k, e.end.toInt()), e.at - k)
                        0xA0L -> { // последний блок ролика YouTube заворачивает в BlockGroup
                            var g = e.at
                            while (g < e.end) { val q = el(b, g) ?: break; if (q.id == 0xA1L) { out += Block(t + s16(b, q.at + 1), b.copyOfRange(k, e.end.toInt()), q.at - k); break }; g = q.end.toInt() }
                        }
                    }
                    k = e.end.toInt()
                }
            }
            if (c.end > b.size) break
            i = c.end.toInt()
        }
        synchronized(near) { near[j] = out }
        return out
    }

    private class El(val id: Long, val at: Int, val end: Long)

    companion object {
        private const val CLUSTER = 0x1F43B675L
        private const val VOID = 9
        /** звук идёт чуть впереди картинки, мс */
        private const val LEAD = 300
        /** байт на миллисекунду: звук YouTube — до 160 кбит/с, место — под 384 */
        private const val PER_MS = 48L

        /** элемент EBML: номер, начало содержимого, конец; неизвестная длина — не наш файл */
        private fun el(b: ByteArray, i: Int): El? {
            if (i >= b.size) return null
            val n = Integer.numberOfLeadingZeros(b[i].toInt() and 0xff) - 23
            if (n > 4 || i + n >= b.size) return null
            val m = Integer.numberOfLeadingZeros(b[i + n].toInt() and 0xff) - 23
            if (m > 8 || i + n + m > b.size) return null
            val sz = num(b, i + n, i + n + m) and (if (m == 8) (1L shl 56) - 1 else (1L shl (7 * m)) - 1)
            if (sz == (if (m == 8) (1L shl 56) - 1 else (1L shl (7 * m)) - 1)) return null
            return El(num(b, i, i + n), i + n + m, i + n + m + sz)
        }
        private fun num(b: ByteArray, from: Int, to: Int): Long { var v = 0L; for (k in from until minOf(to, b.size)) v = (v shl 8) or (b[k].toLong() and 0xff); return v }
        private fun s16(b: ByteArray, i: Int): Int = if (i + 1 < b.size) ((b[i].toInt() shl 8) or (b[i + 1].toInt() and 0xff)).toShort().toInt() else 0
        private fun put(b: ByteArray, i: Int, v: Long, n: Int): Int { for (k in 0 until n) b[i + k] = (v shr (8 * (n - 1 - k))).toByte(); return i + n }
        /** длина всегда восемью байтами: заголовки одного размера, места считаются заранее */
        private fun size8(b: ByteArray, i: Int, v: Long): Int { put(b, i, v or (1L shl 56), 8); return i + 8 }

        /** сколько байт от начала нужно, чтобы прочитать заголовок целиком; null — это не WebM YouTube */
        fun need(b: ByteArray): Int? {
            var e = el(b, 0)?.takeIf { it.id == 0x1A45DFA3L } ?: return null
            e = el(b, e.end.toInt())?.takeIf { it.id == 0x18538067L } ?: return null
            var i = e.at
            while (true) {
                val x = el(b, i) ?: return if (i + 12 > b.size) i + 12 else null
                if (x.id == CLUSTER) return null
                if (x.end > 8 * 1024 * 1024) return null
                if (x.id == 0x1C53BB6BL) return x.end.toInt()
                i = x.end.toInt()
            }
        }

        fun parse(b: ByteArray): Src? {
            val e = el(b, 0)?.takeIf { it.id == 0x1A45DFA3L } ?: return null
            val s = el(b, e.end.toInt())?.takeIf { it.id == 0x18538067L } ?: return null
            var info: ByteArray? = null
            var track: ByteArray? = null
            var i = s.at
            while (true) {
                val x = el(b, i) ?: return null
                if (x.end > b.size) return null
                val end = x.end.toInt()
                when (x.id) {
                    0x1549A966L -> { info = b.copyOfRange(i, end); if (child(b, x, 0x2AD7B1L)?.let { num(b, it.at, it.end.toInt()) } != 1_000_000L) return null }
                    0x1654AE6BL -> { val t = el(b, x.at)?.takeIf { it.id == 0xAEL && it.end == x.end } ?: return null; if (child(b, t, 0xD7L)?.let { num(b, it.at, it.end.toInt()) } != 1L) return null; track = b.copyOfRange(x.at, end) }
                    0x1C53BB6BL -> {
                        val cues = ArrayList<Pair<Long, Long>>()
                        var k = x.at
                        while (k < end) {
                            val p = el(b, k) ?: return null
                            if (p.id == 0xBBL) {
                                val t = child(b, p, 0xB3L) ?: return null
                                val at = child(b, child(b, p, 0xB7L) ?: return null, 0xF1L) ?: return null
                                cues += num(b, t.at, t.end.toInt()) to s.at + num(b, at.at, at.end.toInt())
                            }
                            k = p.end.toInt()
                        }
                        val ok = cues.isNotEmpty() && cues.zipWithNext().all { (p, q) -> p.first < q.first && p.second < q.second } && cues.last().second < s.end
                        return if (ok && info != null && track != null) Src(b.copyOfRange(0, e.end.toInt()), info, track, cues, s.end) else null
                    }
                    CLUSTER -> return null
                }
                i = end
            }
        }
        private fun child(b: ByteArray, p: El, id: Long): El? { var k = p.at; while (k < p.end) { val x = el(b, k) ?: return null; if (x.id == id) return x; k = x.end.toInt() }; return null }

        fun make(v: Src, a: Src): WebMix? {
            // звук — дорожка 2; одинаковых номеров UID у дорожек быть не должно
            val at = a.track.copyOf()
            val e = el(at, 0) ?: return null
            val n = child(at, e, 0xD7L) ?: return null
            at[n.end.toInt() - 1] = 2
            child(at, e, 0x73C5L)?.let { u -> at[u.end.toInt() - 1] = (at[u.end.toInt() - 1].toInt() xor 0x5a).toByte() }
            val tracks = ByteArray(12 + v.track.size + at.size)
            put(tracks, 0, 0x1654AE6BL, 4); size8(tracks, 4, tracks.size - 12L); v.track.copyInto(tracks, 12); at.copyInto(tracks, 12 + v.track.size)
            val cues = v.cues
            val seekLen = 12 + 3 * SEEK
            val cueLen = 12 + cues.size * CUE
            val segAt = v.ebml.size + 12
            val first = segAt + seekLen + v.info.size + tracks.size + cueLen
            var p = first.toLong()
            val parts = cues.mapIndexed { i, (ms, from) ->
                val next = cues.getOrNull(i + 1)
                val end = next?.first ?: Long.MAX_VALUE
                if (next != null && end - ms > 30_000) return null // время блока внутри куска — не больше 32 с
                // звук этого отрезка точно не больше, чем все куски звука, которые его задевают
                var j = a.cues.indexOfLast { it.first <= ms }.coerceAtLeast(0)
                var sum = 0L
                while (j < a.cues.size && a.cues[j].first < end) { sum += (a.cues.getOrNull(j + 1)?.second ?: a.end) - a.cues[j].second; j++ }
                val slot = (if (next == null) sum else minOf(sum, (end - ms) * PER_MS + 8192)) + 22 + VOID
                if (slot > 16L * 1024 * 1024) return null
                val size = (next?.second ?: v.end) - from
                Part(p, ms, end, slot + size, from, size).also { p += it.len }
            }
            val head = ByteArray(first)
            v.ebml.copyInto(head)
            var o = put(head, v.ebml.size, 0x18538067L, 4); o = size8(head, o, p - segAt)
            // SeekHead: где сведения, дорожки и указатель — места от начала Segment
            o = put(head, o, 0x114D9B74L, 4); o = size8(head, o, 3L * SEEK)
            var rel = seekLen.toLong()
            for ((id, len) in listOf(0x1549A966L to v.info.size, 0x1654AE6BL to tracks.size, 0x1C53BB6BL to cueLen)) {
                o = put(head, o, 0x4DBB92L, 3); o = put(head, o, 0x53AB84L, 3); o = put(head, o, id, 4); o = put(head, o, 0x53AC88L, 3); o = put(head, o, rel, 8)
                rel += len
            }
            v.info.copyInto(head, o); o += v.info.size
            tracks.copyInto(head, o); o += tracks.size
            o = put(head, o, 0x1C53BB6BL, 4); o = size8(head, o, cues.size.toLong() * CUE)
            for (x in parts) {
                o = put(head, o, 0xBB95L, 2); o = put(head, o, 0xB384L, 2); o = put(head, o, x.ms, 4)
                o = put(head, o, 0xB78DL, 2); o = put(head, o, 0xF78101L, 3); o = put(head, o, 0xF188L, 2); o = put(head, o, x.at - segAt, 8)
            }
            return WebMix(head, parts, a, p)
        }
        private const val SEEK = 21
        private const val CUE = 23
    }
}

/**
 * Файл YouTube подряд для телевизора: кусками (один длинный запрос YouTube притормаживает), следующие качаются
 * заранее, оборвался — кусок повторяется с того же места. Первый кусок маленький: телевизор сначала лишь пробует файл.
 */
class Pull(
    private val url: () -> String, private val from: Long, private val end: Long,
    private val get: (String, Long, Long) -> okhttp3.Call,
    /** по этой ссылке отказали; true — ссылку сменили, спрашиваем снова */
    private val renew: (String) -> Boolean = { false },
) : InputStream() {
    private class Piece(val from: Long, val to: Long) { @Volatile var call: okhttp3.Call? = null; lateinit var job: Future<ByteArray> }
    private val line = ArrayDeque<Piece>()
    private var next = from
    private var step = 512 * 1024L
    private var cur: ByteArray? = null
    private var at = 0
    @Volatile private var closed = false

    private fun fill() {
        while (line.size < AHEAD && next < end) {
            val p = Piece(next, minOf(next + step, end))
            next = p.to; step = minOf(step * 2, PIECE)
            p.job = pool.submit<ByteArray> { load(p) }
            line += p
        }
    }
    private fun load(p: Piece): ByteArray {
        val out = ByteArray((p.to - p.from).toInt())
        var n = 0
        var bad: IOException? = null
        var k = 0
        var fresh = 0
        while (k < 4) {
            if (closed) throw IOException("закрыто")
            if (k > 0) Thread.sleep(300L * k)
            val u = url()
            try {
                val c = get(u, p.from + n, p.to - 1).also { p.call = it }
                c.execute().use { r ->
                    if (r.code != 206) { if (r.code in CastLinks.GONE) throw Gone(r.code); throw IOException("код ${r.code}") }
                    val s = r.body!!.byteStream()
                    while (n < out.size) { val x = s.read(out, n, out.size - n); if (x < 0) throw IOException("оборвалось"); n += x }
                }
                return out
            } catch (e: Gone) { if (closed || fresh++ > 5 || !renew(u)) throw e } catch (e: IOException) { bad = e; k++ }
        }
        throw bad ?: IOException()
    }
    /** подвёл YouTube, а не телевизор */
    open class Lost(why: String?) : IOException(why)
    class Gone(code: Int) : Lost("YouTube — $code")

    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (cur == null || at == cur!!.size) {
            fill()
            val p = line.peek() ?: return -1
            cur = try { p.job.get(60, TimeUnit.SECONDS) } catch (e: ExecutionException) { throw (e.cause as? Lost) ?: Lost("${e.cause?.javaClass?.simpleName} ${e.cause?.message}") } catch (_: TimeoutException) { throw Lost("YouTube молчит") }
            line.poll(); at = 0
            fill()
        }
        val n = minOf(len, cur!!.size - at)
        cur!!.copyInto(b, off, at, at + n); at += n
        return n
    }
    override fun close() { closed = true; line.forEach { it.call?.cancel(); it.job.cancel(false) }; line.clear(); cur = null }

    private companion object {
        const val AHEAD = 3
        const val PIECE = 2L * 1024 * 1024
        val pool = Executors.newCachedThreadPool { r -> Thread(r, "cast-pull").apply { isDaemon = true } }
    }
}
