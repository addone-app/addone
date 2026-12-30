package com.hubme.player

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.hubme.player.data.Account
import com.hubme.player.data.NotifCenter
import com.hubme.player.data.InnerTube
import com.hubme.player.data.Prefs
import com.hubme.player.data.Repo
import com.hubme.player.data.YtDlp
import com.hubme.player.player.Engine

class App : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }

    // превью без cookies: картинки идут с i.ytimg.com / yt3.ggpht.com своим клиентом
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { Graph.pics })) }.crossfade(true).build()
}

/** Всё приложение — одно на процесс: плеер, вход, запросы, yt-dlp. */
object Graph {
    lateinit var app: Application; private set
    lateinit var prefs: Prefs; private set
    lateinit var account: Account; private set
    lateinit var api: InnerTube; private set
    lateinit var ytdlp: YtDlp; private set
    lateinit var repo: Repo; private set
    lateinit var engine: Engine; private set
    /** телевизор: каналы и что на них идёт; список каналов читается, только когда его открыли */
    val air: com.hubme.player.player.Air by lazy { com.hubme.player.player.Air(app) }

    /** картинки: свой клиент — чтобы оборванные соединения рвать вместе с запросами к YouTube */
    val pics: okhttp3.OkHttpClient by lazy { okhttp3.OkHttpClient.Builder().connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS).readTimeout(15, java.util.concurrent.TimeUnit.SECONDS).build() }

    /** сеть пропала: запрос в оборванном соединении висел бы до 25 с, и страница ждала вместе с ним — рвём сразу */
    fun dropNet() = listOf(api.http, pics).forEach { c -> c.dispatcher.cancelAll(); try { c.connectionPool.evictAll() } catch (_: Exception) {} }

    fun init(a: Application) {
        app = a
        prefs = Prefs(a)
        com.hubme.player.data.Lang.init(a, prefs) // до всего, что говорит словами
        account = Account(a)
        com.hubme.player.data.Journal.init(a)
        api = InnerTube(account)
        ytdlp = YtDlp(a, account)
        // до 1.20 язык был один: у кого приложение уже стояло, подборки остаются прежними и на английском телефоне
        if (!prefs.get("langMixes", false)) {
            val upgraded = try { a.packageManager.getPackageInfo(a.packageName, 0).let { it.firstInstallTime != it.lastUpdateTime } } catch (_: Exception) { false }
            if (upgraded && prefs.get<List<com.hubme.player.data.Mix>?>("mixes", null) == null) prefs.put("mixes", com.hubme.player.data.RU_MIXES)
            prefs.put("langMixes", true)
        }
        repo = Repo(api, ytdlp, account, prefs)
        com.hubme.player.player.Downloads.init(a) // до плеера: он читает скачанное из того же кеша
        engine = Engine(a)
        com.hubme.player.data.Account.cleanTemp(a) // cookies.txt, оставшиеся от прерванных запросов
        try { NotifCenter.schedule(a); com.hubme.player.player.Downloads.scheduleSmart(a) } catch (_: Exception) { }
    }

    /**
     * Тяжёлое — только когда приложение правда открыли: Python с yt-dlp, история аккаунта, досылка просмотренного,
     * трансляция. Процесс поднимает и система — ради фоновой проверки уведомлений; тогда всё это не нужно
     * (2026-12-11: «в ноль высаживает батарею в фоне»). yt-dlp и без этого запустится сам при первом запросе.
     */
    private var awake = false
    fun wake() {
        if (awake) return
        awake = true
        if (!com.hubme.player.ui.Tv.on) { com.hubme.player.player.Cast.init(app); engine.watchCast() } // телевизору показывать на телевизоре незачем
        ytdlp.start()
        engine.prepareUpnext()
        com.hubme.player.player.Downloads.resume(app)
        repo.refreshAccount()
        com.hubme.player.data.Updates.start(app)
        repo.warmHistory()
        repo.backfillHistory()
    }
}
