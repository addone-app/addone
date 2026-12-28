package com.hubme.player.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hubme.player.BuildConfig
import com.hubme.player.Graph
import com.hubme.player.R
import com.hubme.player.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** новая версия приложения: из update.json рядом с APK */
data class Release(val code: Int, val name: String, val url: String, val sha256: String, val size: Long, val notes: List<String>, val notesEn: List<String> = emptyList()) {
    /** «что нового» на языке приложения; английского нет — лучше ничего, чем непонятное */
    val news get() = if (Lang.code == "ru") notes else notesEn
}

/**
 * Обновление самого приложения без Google Play. Раз в сутки спрашиваем маленький файл update.json; вышла версия новее — уведомление и карточка на «Главной».
 * Ставит человек одной кнопкой: качаем APK, сверяем сумму, имя пакета и подпись, отдаём установщику Android.
 * Чужой APK не встанет: и мы проверяем подпись, и сам Android не обновит приложение с другим ключом.
 * О человеке ничего не отправляется — обычный запрос файла.
 */
object Updates {
    sealed interface St {
        data object None : St
        data class Found(val r: Release) : St
        data class Loading(val r: Release, val part: Float) : St
        data class Installing(val r: Release) : St
        data class Failed(val r: Release, val why: String) : St
    }
    enum class Got { New, Latest, Failed }

    private const val CH = "app-update"
    private const val NOTE = 7_001
    const val INSTALLED = "com.hubme.player.UPDATE_STATUS"

    private val _state = MutableStateFlow<St>(St.None)
    val state = _state.asStateFlow()
    /** приложение обновилось: плашка на «Главной» с тем, что нового, пока её не закроют */
    private val _fresh = MutableStateFlow<Release?>(null)
    val fresh = _fresh.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).followSslRedirects(BuildConfig.DEBUG).build()
    private var job: Job? = null

    /** в отладочной сборке адрес можно подменить: так проверяется всё обновление целиком */
    private val url get() = if (BuildConfig.DEBUG) Graph.prefs.get("updUrl", BuildConfig.UPDATE_URL) else BuildConfig.UPDATE_URL
    private fun okUrl(u: String) = u.startsWith("https://") || BuildConfig.DEBUG

    /** null — файл не про обновление, эта версия Android его не потянет или для этого процессора сборки нет */
    fun parse(body: String, sdk: Int = Build.VERSION.SDK_INT, only32: Boolean = Build.SUPPORTED_64_BIT_ABIS?.isEmpty() == true): Release? {
        val j = try { J.parseToJsonElement(body) } catch (_: Exception) { return null }
        fun num(k: String) = (j.at(k) as? JsonPrimitive)?.content?.toLongOrNull()
        // 32-битному телевизору — свой файл: обычный на него не встанет
        val f = if (only32) j.at("apk32") ?: return null else j
        val r = Release(
            code = num("code")?.toInt() ?: return null, name = j.at("name").s ?: return null, url = f.at("url").s ?: return null,
            sha256 = f.at("sha256").s?.lowercase()?.takeIf { SHA.matches(it) } ?: return null, size = (f.at("size") as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { it in 1..MAX_APK } ?: return null, notes = j.at("notes").arr.mapNotNull { it.s }, notesEn = j.at("notesEn").arr.mapNotNull { it.s },
        )
        return if ((num("minSdk") ?: 0) > sdk) null else r
    }
    private val SHA = Regex("[0-9a-f]{64}")
    private const val MAX_APK = 300L * 1024 * 1024
    fun newer(r: Release?, mine: Int = BuildConfig.VERSION_CODE) = r != null && r.code > mine

    /** при запуске: что уже нашли раньше — показать сразу, спросить заново — раз в 12 часов */
    fun start(ctx: Context) {
        renewed(ctx)
        if (url.isEmpty()) return
        val told = Graph.prefs.get("updTo", 0)
        if (told != 0) {
            Graph.prefs.put("updTo", 0)
            NotificationManagerCompat.from(ctx).cancel(NOTE)
            clean(ctx)
        }
        parse(Graph.prefs.get("updBody", ""))?.takeIf { newer(it) && okUrl(it.url) }?.let { _state.value = St.Found(it) }
        try {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("app-update", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                    .setInitialDelay(24, TimeUnit.HOURS).build())
        } catch (_: Exception) { }
        peek()
    }

    /** первый запуск новой версии, поставленной поверх прежней, — неважно, самим приложением или файлом */
    private fun renewed(ctx: Context) {
        val p = Graph.prefs; val mine = BuildConfig.VERSION_CODE; val was = p.get("verSeen", 0)
        if (was != mine) {
            val over = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).let { it.lastUpdateTime != it.firstInstallTime } } catch (_: Exception) { false }
            if (upgraded(was, mine, over && p.get("updAt", 0L) != 0L)) {
                val body = p.get("updBody", "").takeIf { parse(it)?.code == mine }.orEmpty()
                p.put("updDone", mine); p.put("updDoneBody", body)
                if (body.isEmpty()) p.put("updAt", 0L) // ставили файлом: что нового, спросим у GitHub
            }
            p.put("verSeen", mine)
        }
        if (p.get("updDone", 0) == mine) _fresh.value = parse(p.get("updDoneBody", "")) ?: Release(mine, BuildConfig.VERSION_NAME, "", "", 0, emptyList())
    }
    /** was = 0 — прежняя версия себя ещё не записывала (до 1.28) */
    fun upgraded(was: Int, mine: Int, over: Boolean) = if (was == 0) over else was < mine
    fun seen() { Graph.prefs.put("updDone", 0); Graph.prefs.put("updDoneBody", ""); _fresh.value = null }

    /** открыли приложение — спросить, если с прошлого раза прошло шесть часов: иначе новая версия ждала бы до суток */
    fun peek() {
        if (url.isEmpty() || _state.value !is St.None) return
        if (System.currentTimeMillis() - Graph.prefs.get("updAt", 0L) > 6 * 3_600_000L) scope.launch { check() }
    }

    suspend fun check(): Got {
        if (url.isEmpty()) return Got.Latest
        val body = withContext(Dispatchers.IO) {
            try {
                http.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { a ->
                    // выпусков ещё нет — это не ошибка связи
                    if (a.code == 404) "" else if (a.isSuccessful) a.body!!.source().let { s -> s.request(20_000); s.buffer.readUtf8(minOf(s.buffer.size, 20_000L)) } else null
                }
            } catch (_: Exception) { null }
        } ?: return Got.Failed
        Graph.prefs.put("updAt", System.currentTimeMillis())
        val r = parse(body)?.takeIf { okUrl(it.url) }
        Graph.engine.trace("обновление: на сервере ${r?.name ?: "ничего"}, здесь ${BuildConfig.VERSION_NAME}")
        if (r != null && _fresh.value?.let { it.code == r.code && it.notes.isEmpty() } == true) { Graph.prefs.put("updDoneBody", body); _fresh.value = r }
        if (r == null || !newer(r)) { if (_state.value is St.Found || _state.value is St.Failed) _state.value = St.None; Graph.prefs.put("updBody", ""); return Got.Latest }
        Graph.prefs.put("updBody", body)
        if (_state.value !is St.Loading && _state.value !is St.Installing) _state.value = St.Found(r)
        return Got.New
    }

    // «Позже» — карточка на «Главной» молчит три дня; в «Настройках» обновление видно всегда
    fun later(r: Release) { Graph.prefs.put("updLater", r.code); Graph.prefs.put("updLaterAt", System.currentTimeMillis()) }
    fun hidden(r: Release) = Graph.prefs.get("updLater", 0) == r.code && System.currentTimeMillis() - Graph.prefs.get("updLaterAt", 0L) < 3 * 86_400_000L
    fun unhide() = Graph.prefs.put("updLater", 0)

    private fun dir(ctx: Context) = File(ctx.cacheDir, "update")
    private fun clean(ctx: Context) { scope.launch(Dispatchers.IO) { dir(ctx).deleteRecursively() } }

    fun install(ctx0: Context) {
        val ctx = ctx0.applicationContext
        val r = when (val s = _state.value) { is St.Found -> s.r; is St.Failed -> s.r; else -> return }
        if (job?.isActive == true) return
        _state.value = St.Loading(r, 0f)
        job = scope.launch {
            try {
                val f = withContext(Dispatchers.IO) { download(ctx, r) }
                withContext(Dispatchers.IO) { verify(ctx, f, r) }?.let { throw Bad(it) }
                _state.value = St.Installing(r)
                Graph.engine.player.pause() // место в ролике запомнится; установка закроет приложение
                Graph.prefs.put("updTo", r.code)
                withContext(Dispatchers.IO) { commit(ctx, f) }
            } catch (e: CancellationException) { throw e }
            catch (e: Bad) { fail(r, e.message!!) }
            catch (e: Exception) { Graph.engine.trace("обновление: ${e.javaClass.simpleName} ${e.message}"); fail(r, if (dir(ctx).usableSpace < r.size * 3) tr("Не хватает места в памяти") else tr("Не загрузилось: проверьте связь")) }
        }
    }
    private class Bad(m: String) : Exception(m)
    private fun fail(r: Release, why: String) { Graph.prefs.put("updTo", 0); _state.value = St.Failed(r, why) }

    /** обрыв — продолжаем с того же места; уже скачанный целиком файл второй раз не качаем */
    private suspend fun download(ctx: Context, r: Release): File {
        val d = dir(ctx).apply { mkdirs() }
        val f = File(d, "${r.sha256.take(16)}.apk") // по сумме: заменённый выпуск не приклеится к началу прежнего
        d.listFiles()?.forEach { if (it != f) it.delete() }
        if (f.exists() && sha(f) == r.sha256) return f
        var last: Exception? = null
        repeat(4) { n ->
            try {
                val have = if (f.exists() && f.length() < r.size) f.length() else { f.delete(); 0L }
                val q = Request.Builder().url(r.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                http.newCall(q).execute().use { a ->
                    if (!a.isSuccessful) throw java.io.IOException("ответ ${a.code}")
                    val go = a.code == 206
                    var done = if (go) have else 0L
                    val all = r.size
                    var shown = 0L
                    java.io.FileOutputStream(f, go).use { out ->
                        val buf = ByteArray(64 * 1024); val inp = a.body!!.byteStream()
                        while (true) {
                            kotlin.coroutines.coroutineContext.ensureActive()
                            val k = inp.read(buf); if (k < 0) break
                            out.write(buf, 0, k); done += k
                            if (done > r.size) break // больше обещанного — не наш файл: сумма не сойдётся
                            if (done - shown > 256 * 1024) { shown = done; _state.value = St.Loading(r, if (all > 0) (done.toFloat() / all).coerceIn(0f, 1f) else 0f) }
                        }
                    }
                }
                if (sha(f) == r.sha256) return f
                if (f.length() >= r.size) { f.delete(); if (have == 0L) throw Bad(tr("Файл обновления повреждён — ничего не установлено")) }
                throw java.io.IOException("файл не целиком")
            } catch (e: Bad) { throw e } catch (e: java.io.IOException) { last = e; if (n < 3) kotlinx.coroutines.delay(2_000L * (n + 1)) }
        }
        throw last ?: java.io.IOException("не докачалось")
    }

    private fun sha(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val b = ByteArray(128 * 1024); while (true) { val k = s.read(b); if (k < 0) break; md.update(b, 0, k) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** то же приложение, новее и подписано нашим ключом; иначе — почему нет */
    private fun verify(ctx: Context, f: File, r: Release): String? {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION") val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        @Suppress("DEPRECATION") fun keys(p: PackageInfo?) = (if (Build.VERSION.SDK_INT >= 28) p?.signingInfo?.apkContentsSigners else p?.signatures)?.map { it.toCharsString() }?.toSet().orEmpty()
        fun code(p: PackageInfo) = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(p)
        val got = pm.getPackageArchiveInfo(f.path, flag) ?: return tr("Файл обновления повреждён — ничего не установлено")
        val me = pm.getPackageInfo(ctx.packageName, flag)
        return when {
            got.packageName != ctx.packageName || keys(got).isEmpty() || keys(got) != keys(me) -> { f.delete(); tr("Это не наше обновление — ничего не установлено") }
            code(got) <= code(me) || code(got) != r.code.toLong() -> { f.delete(); tr("В файле не та версия — ничего не установлено") }
            else -> null
        }
    }

    private fun commit(ctx: Context, f: File) {
        val pi = ctx.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName); setSize(f.length())
            // приложение обновляет само себя — Android 12+ разрешает без лишнего вопроса; не разрешит — спросит
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(p)
        pi.openSession(id).use { s ->
            s.openWrite("aDDone", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out, 128 * 1024) }; s.fsync(out) }
            val back = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java).setAction(INSTALLED), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            s.commit(back.intentSender)
        }
    }

    /** что ответил установщик Android */
    internal fun answer(ctx: Context, i: Intent) {
        val r = (_state.value as? St.Installing)?.r
        when (val c = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> androidx.core.content.IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)
                ?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS -> Unit // сюда почти не доходит: старая версия уже закрыта
            PackageInstaller.STATUS_FAILURE_ABORTED -> if (r != null) { Graph.prefs.put("updTo", 0); _state.value = St.Found(r) }
            else -> {
                Graph.engine.trace("обновление: установщик ответил $c ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                if (r != null) fail(r, when (c) {
                    PackageInstaller.STATUS_FAILURE_STORAGE -> tr("Не хватает места в памяти")
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> tr("Установку запретил телефон: проверьте «Автоблокировку» в настройках безопасности")
                    else -> tr("Android не установил обновление")
                })
            }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    internal fun note(ctx: Context, title: String, text: String?, open: String?) {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        ctx.getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(CH, tr("Обновления aDDone"), NotificationManager.IMPORTANCE_LOW))
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).apply { if (open != null) putExtra("open", open) }
        NotificationManagerCompat.from(ctx).notify(NOTE, NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_hubme).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, NOTE, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
    }

    /** раз в сутки в фоне: вышла новая версия — одно уведомление на версию */
    internal suspend fun daily(ctx: Context) {
        if (check() != Got.New) return
        val r = (_state.value as? St.Found)?.r ?: return
        if (Graph.prefs.get("updTold", 0) == r.code) return
        Graph.prefs.put("updTold", r.code)
        note(ctx, tr("Вышла aDDone {0}", r.name), r.news.joinToString(" · ").ifBlank { tr("Нажмите, чтобы обновить") }, "update")
    }
}

class UpdateWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result { Updates.daily(applicationContext); return Result.success() }
}

/** ответ установщика и «приложение только что обновилось» */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.action) {
            Updates.INSTALLED -> Updates.answer(ctx.applicationContext, i)
            // открыть себя сам Android не даёт — зовём уведомлением
            Intent.ACTION_MY_PACKAGE_REPLACED -> if (Graph.prefs.get("updTo", 0) == BuildConfig.VERSION_CODE) Updates.note(ctx, tr("aDDone обновлён до {0}", BuildConfig.VERSION_NAME), tr("Нажмите, чтобы открыть"), null)
        }
    }
}
