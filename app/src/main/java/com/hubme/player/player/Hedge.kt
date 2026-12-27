package com.hubme.player.player

import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Запрос к серверам видео с запасным подключением. Серверы YouTube изредка принимают соединение и молчат 10–20 с, а
 * соседний запрос отвечает за 0,05 с (замер 2026-12-22, curl) — из-за одного такого соединения первый кадр ждали 20 с.
 * Если ответа нет afterMs, открываем второе, своё подключение и берём того, кто ответит первым; лишний запрос
 * отменяется, тело качается одно.
 *
 * С 1.17 запасной запрос идёт на второй сервер, названный в самой ссылке (alt): у свежих роликов основной зависает или
 * отказывает (403) на каждом пятом куске, второй в это же время отвечает за 0,1–1 с. Отказ основного — сразу ко
 * второму; кто промолчал, следующие две минуты стоит вторым. Второго сервера нет — как раньше: то же место, другое
 * соединение, а быстрый отказ — отказ: повторами занимается плеер (errorPolicy).
 */
class Hedged(
    private val main: OkHttpClient,
    private val afterMs: Long = 2_500,
    private val altMs: Long = 1_500,
    private val alt: (HttpUrl) -> HttpUrl? = ::secondServer,
    private val onWin: (Request) -> Unit = {},
) : Call.Factory {
    // свой набор соединений: иначе второй запрос ушёл бы в то же зависшее
    private val spare = main.newBuilder().connectionPool(ConnectionPool(2, 1, TimeUnit.MINUTES)).build()
    /** кто недавно промолчал: адрес сервера → до какого времени ставить его вторым */
    private val lazy = ConcurrentHashMap<String, Long>()
    private fun isLazy(u: HttpUrl) = (lazy[key(u)] ?: 0L) > System.nanoTime()
    private fun key(u: HttpUrl) = "${u.host}:${u.port}"

    override fun newCall(request: Request): Call {
        val other = alt(request.url)?.let { request.newBuilder().url(it).build() }
        return if (other != null && isLazy(request.url) && !isLazy(other.url)) Pair(other, request, main.newCall(other)) else Pair(request, other, main.newCall(request))
    }

    private inner class Pair(private val rq: Request, private val rq2: Request?, private val first: Call) : Call by first {
        private val lock = Any()
        private var second: Call? = null
        private var timer: ScheduledFuture<*>? = null
        private var pending = 0
        private var done = false
        private var stopped = false
        /** отказ одного сервера, пока ждём другого */
        private var bad: Response? = null
        private var late = false

        /** под замком: завести второй запрос; null — уже есть, готово или отменено */
        private fun second(): Call? {
            if (done || stopped || second != null) return null
            timer?.cancel(false)
            pending++
            return spare.newCall(rq2 ?: rq).also { second = it }
        }

        override fun enqueue(responseCallback: Callback) {
            val own = object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    val b = synchronized(lock) {
                        pending--
                        if (done || pending > 0) return
                        done = true; timer?.cancel(false)
                        bad.also { bad = null }
                    }
                    if (b != null && !stopped) responseCallback.onResponse(this@Pair, b) else { b?.close(); responseCallback.onFailure(this@Pair, e) }
                }

                override fun onResponse(call: Call, response: Response) {
                    var next: Call? = null
                    var wait = false
                    var drop: Response? = null
                    val win = synchronized(lock) {
                        pending--
                        if (done) null else {
                            if (rq2 != null && refused(response.code) && bad == null) {
                                next = second()
                                if (pending > 0) { bad = response; wait = true }
                            }
                            if (wait) null else {
                                done = true; timer?.cancel(false)
                                // отказали оба — отдаём первый отказ
                                val b = bad; bad = null
                                if (b != null && refused(response.code)) { drop = response; b } else { drop = b; response }
                            }
                        }
                    }
                    next?.enqueue(this)
                    if (wait) return
                    if (win == null) { response.close(); return }
                    drop?.close()
                    (if (call === first) second else first)?.cancel()
                    if (call !== first && win === response) {
                        if (late && rq2 != null) lazy[key(rq.url)] = System.nanoTime() + LAZY_NS
                        onWin(rq)
                    }
                    responseCallback.onResponse(this@Pair, win)
                }
            }
            synchronized(lock) {
                pending = 1
                timer = clock.schedule({ synchronized(lock) { second()?.also { late = true } }?.enqueue(own) }, if (rq2 != null) altMs else afterMs, TimeUnit.MILLISECONDS)
            }
            first.enqueue(own)
        }

        override fun execute(): Response {
            val f = CompletableFuture<Response>()
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { f.completeExceptionally(e) }
                override fun onResponse(call: Call, response: Response) { if (!f.complete(response)) response.close() }
            })
            try { return f.get() } catch (e: ExecutionException) { throw (e.cause as? IOException ?: IOException(e.cause)) } catch (e: InterruptedException) {
                cancel(); f.completeExceptionally(e)
                throw InterruptedIOException("прервано")
            }
        }

        override fun cancel() {
            val s = synchronized(lock) { stopped = true; timer?.cancel(false); second }
            first.cancel(); s?.cancel()
        }

        override fun clone(): Call = newCall(rq)
    }

    companion object {
        private val clock = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hedge").apply { isDaemon = true } }
        private const val LAZY_NS = 120_000_000_000L
        private fun refused(code: Int) = code == 403 || code >= 500
        private val HOST = Regex("rr?\\d+---(sn-[^.]+)\\.googlevideo\\.com")

        /**
         * Второй сервер из ссылки YouTube: «mn» — оба сервера с этим роликом, «fvip» — номер машины на втором. Так же
         * поступают и плееры самого YouTube. В прямых ссылках это параметры, в кусках HLS — части пути.
         */
        fun secondServer(u: HttpUrl): HttpUrl? {
            val mine = HOST.matchEntire(u.host)?.groupValues?.get(1) ?: return null
            val part = { k: String -> u.queryParameter(k) ?: u.pathSegments.indexOf(k).takeIf { it >= 0 }?.let { u.pathSegments.getOrNull(it + 1) } }
            val other = part("mn")?.split(',')?.firstOrNull { it.startsWith("sn-") && it != mine } ?: return null
            val n = part("fvip")?.toIntOrNull() ?: return null
            return u.newBuilder().host("rr$n---$other.googlevideo.com").build()
        }
    }
}
