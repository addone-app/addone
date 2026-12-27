package com.hubme.player.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * Сеть не тянет качество — бросить тяжёлый кусок и взять полегче. ExoPlayer меняет качество только между кусками: выбрал после перемотки 4K по старой
 * оценке сети — и ролик стоит 12–16 с, пока кусок в 12 МБ не докачается. Здесь — настоящая скорость прямо сейчас (по
 * байтам, которые пришли из сети) и решение: ждать этот кусок или взять такой, который успеет.
 */
@UnstableApi
class SlowNet : TransferListener {
    private val step = 100L
    private val at = LongArray(64)
    private val sum = LongArray(64)

    @Synchronized fun add(bytes: Int, now: Long) {
        val k = now / step; val i = (k % at.size).toInt()
        if (at[i] != k) { at[i] = k; sum[i] = 0 }
        sum[i] += bytes.toLong()
    }

    /** бит/с за последние 3 с, но не раньше from: что было до этого куска, о нём не говорит */
    @Synchronized fun bps(from: Long, now: Long): Long {
        val a = maxOf(from, now - 3_000); if (now - a < 300) return 0
        var s = 0L
        for (i in at.indices) if (at[i] * step in a..now) s += sum[i]
        return s * 8_000 / (now - a)
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (isNetwork) add(bytesTransferred, android.os.SystemClock.elapsedRealtime())
    }
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    companion object {
        /** раньше не судим: после первого байта соединение ещё разгоняется */
        const val MIN_MS = 1_000L
        /** ни одного байта куска — это сервер молчит, а не сеть медленная: через 2,5 с откроется запасное подключение (Hedge) */
        const val SILENT_MS = 5_500L
        private const val MODEST = 1_300_000

        /** сервер так и не ответил, а запас кончается — новый запрос и качество поскромнее (обычно 480p), не самое низкое */
        fun silent(rates: List<Int>, cur: Int, aheadMs: Long, waitedMs: Long): Int? {
            if (waitedMs < SILENT_MS || aheadMs >= 3_000) return null
            val less = rates.filter { it in 1 until cur }.sortedDescending()
            return less.firstOrNull { it <= MODEST } ?: less.lastOrNull()
        }

        /**
         * Какой поток брать вместо грузящегося: его битрейт — или null, если кусок стоит дождаться.
         * rates — битрейты доступных потоков; cur — грузящегося; aheadMs — сколько ролика скачано до этого куска;
         * elapsedMs и bps — с первого байта этого куска.
         */
        fun lower(rates: List<Int>, cur: Int, durMs: Long, aheadMs: Long, loadedBytes: Long, elapsedMs: Long, bps: Long): Int? {
            val less = rates.filter { it in 1 until cur }.sortedDescending()
            if (less.isEmpty() || cur <= 0 || durMs <= 0 || elapsedMs < MIN_MS || bps <= 0) return null
            val ahead = maxOf(0L, aheadMs)
            fun ms(bits: Long) = bits * 1000 / bps
            // кусок играет по мере загрузки: сеть быстрее битрейта — остановок не будет, лишь бы скоро дошло до места
            // просмотра (перемотка в середину куска: сперва качается всё до неё) и набралась секунда для старта
            val until = ms(maxOf(0L, cur.toLong() * (maxOf(0L, -aheadMs) + 900) / 1000 - loadedBytes * 8))
            if (bps >= cur * 11L / 10 && (aheadMs > 0 || until <= 1_500)) return null
            val left = ms(maxOf(0L, cur.toLong() * durMs / 1000 - loadedBytes * 8))
            // успевает до конца запаса (или почти) — не трогаем: брошенный кусок — это выброшенный трафик
            if (left <= ahead + 1_500) return null
            val fit = maxOf(1_500L, ahead * 8 / 10)
            val pick = less.firstOrNull { ms(it.toLong() * durMs / 1000) <= fit } ?: less.last()
            // выигрыш должен быть заметным, иначе проще докачать начатое
            return pick.takeIf { ms(it.toLong() * durMs / 1000) < left * 6 / 10 }
        }
    }
}
