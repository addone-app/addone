package com.hubme.player.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import okhttp3.Cookie
import okhttp3.HttpUrl
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Вход в YouTube.
 * - cookies youtube.com лежат только в файле приложения, зашифрованы ключом Android Keystore (AES-256-GCM): без этого
 *   телефона их не прочитать; в резервные копии и на другие устройства файл не попадает (allowBackup=false);
 * - уходят только на youtube.com (cookieHeader проверяет адрес) и никогда не пишутся в журналы;
 * - для yt-dlp — временный файл на время одного запуска, потом удаляется.
 */
class Account(private val ctx: Context) {
    @Serializable
    private data class Jar(val c: List<List<String>>)

    /** loggedIn — вход действует (в инкогнито — нет, хотя вход сохранён); incognito — режим инкогнито */
    data class State(val loggedIn: Boolean = false, val info: AccountInfo? = null, val problem: String? = null, val incognito: Boolean = false)

    private val file = File(ctx.noBackupFilesDir, "yt-login.bin")
    /** имя, @-имя и ссылка на аватарку — чтобы аккаунт был виден сразу, ещё до ответа YouTube (и без сети) */
    private val infoFile = File(ctx.noBackupFilesDir, "yt-account.json")
    private var jar: LinkedHashMap<String, String> = LinkedHashMap()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    val loggedIn get() = _state.value.loggedIn

    /**
     * Инкогнито: для YouTube — как без входа (cookies никуда не уходят), ничего не запоминается —
     * история, поиски, места в роликах, вкус ленты. Только в памяти: перезапуск приложения — инкогнито выключен.
     */
    @Volatile var incognito = false; private set
    fun setIncognito(on: Boolean) { incognito = on; _state.update { it.copy(incognito = on, loggedIn = hasLogin() && !on) } }

    init { load() }

    private fun load() {
        jar = try {
            if (!file.exists()) LinkedHashMap() else {
                val raw = decrypt(file.readBytes())
                val j = J.decodeFromString(Jar.serializer(), raw.decodeToString())
                LinkedHashMap(j.c.filter { it.size == 2 }.associate { it[0] to it[1] })
            }
        } catch (_: Exception) { LinkedHashMap() }
        val info = if (!hasLogin()) null else try { J.decodeFromString(AccountInfo.serializer(), infoFile.readText()) } catch (_: Exception) { null }
        _state.update { it.copy(loggedIn = hasLogin(), info = info) }
    }

    private fun hasLogin() = jar.containsKey("SAPISID") || jar.containsKey("__Secure-3PAPISID")

    @Synchronized private fun persist() {
        try {
            val raw = J.encodeToString(Jar.serializer(), Jar(jar.map { listOf(it.key, it.value) })).encodeToByteArray()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeBytes(encrypt(raw))
            tmp.renameTo(file)
        } catch (_: Exception) { /* не записалось — вход останется до перезапуска */ }
    }

    /** вход из окна youtube.com: «name=value; name2=value2» (CookieManager) */
    @Synchronized fun saveFromHeader(cookieHeader: String): Boolean {
        val m = LinkedHashMap<String, String>()
        cookieHeader.split(';').forEach { p ->
            val i = p.indexOf('=')
            if (i > 0) m[p.substring(0, i).trim()] = p.substring(i + 1).trim()
        }
        if (!(m.containsKey("SAPISID") || m.containsKey("__Secure-3PAPISID"))) return false
        jar = m
        persist()
        incognito = false; _state.value = State(loggedIn = true)
        return true
    }

    /** вход из файла cookies.txt (формат Netscape): берём только youtube.com */
    @Synchronized fun importNetscape(text: String): Boolean {
        val m = LinkedHashMap<String, String>()
        text.lineSequence().forEach { raw ->
            var l = raw.trim()
            if (l.startsWith("#HttpOnly_")) l = l.removePrefix("#HttpOnly_")
            if (l.isEmpty() || l.startsWith("#")) return@forEach
            val f = l.split('\t')
            if (f.size < 7) return@forEach
            val domain = f[0].trimStart('.').lowercase()
            if (domain != "youtube.com" && !domain.endsWith(".youtube.com")) return@forEach
            m[f[5]] = f[6]
        }
        if (!(m.containsKey("SAPISID") || m.containsKey("__Secure-3PAPISID"))) return false
        jar = m
        persist()
        incognito = false; _state.value = State(loggedIn = true)
        return true
    }

    @Synchronized fun logout() {
        jar = LinkedHashMap()
        file.delete()
        infoFile.delete()
        cleanTemp(ctx)
        incognito = false; _state.value = State()
    }

    /** пришло от YouTube: чего нет в ответе — остаётся запомненное */
    fun setInfo(info: AccountInfo) {
        val old = _state.value.info
        val m = AccountInfo(info.name ?: old?.name, info.handle ?: old?.handle, info.avatar ?: old?.avatar)
        _state.update { it.copy(info = m) }
        try { infoFile.writeText(J.encodeToString(AccountInfo.serializer(), m)) } catch (_: Exception) { }
    }
    /** вошли в другой аккаунт — прежнее имя не показывать */
    fun clearInfo() { infoFile.delete(); _state.update { it.copy(info = null) } }
    fun setProblem(p: String?) = _state.update { it.copy(problem = p) }

    private fun allowed(url: HttpUrl) = youtube(url)

    /** Cookie для запроса — только на youtube.com */
    @Synchronized fun cookieHeader(url: HttpUrl): String? {
        if (incognito || !allowed(url) || jar.isEmpty()) return null
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** YouTube обновляет часть cookies в ответах (Set-Cookie) — держим вход свежим */
    @Synchronized fun merge(url: HttpUrl, cookies: List<Cookie>) {
        if (!allowed(url) || jar.isEmpty() || cookies.isEmpty()) return
        var changed = false
        for (c in cookies) {
            if (c.expiresAt < System.currentTimeMillis()) { if (jar.remove(c.name) != null) changed = true }
            else if (jar[c.name] != c.value) { jar[c.name] = c.value; changed = true }
        }
        if (changed) persist()
    }

    /** подпись запроса, как у сайта: SAPISIDHASH время_sha1(«время SAPISID origin») и варианты 1P/3P */
    @Synchronized fun authHeader(origin: String = "https://www.youtube.com"): String? {
        if (incognito) return null
        val ts = System.currentTimeMillis() / 1000
        val parts = mutableListOf<String>()
        (jar["SAPISID"] ?: jar["__Secure-3PAPISID"])?.let { parts += "SAPISIDHASH ${ts}_${sha1("$ts $it $origin")}" }
        jar["__Secure-1PAPISID"]?.let { parts += "SAPISID1PHASH ${ts}_${sha1("$ts $it $origin")}" }
        jar["__Secure-3PAPISID"]?.let { parts += "SAPISID3PHASH ${ts}_${sha1("$ts $it $origin")}" }
        return parts.joinToString(" ").ifEmpty { null }
    }

    /** временный cookies.txt для yt-dlp (одного запуска): удаляет тот, кто взял */
    @Synchronized fun tempNetscapeFile(): File? {
        if (incognito || jar.isEmpty()) return null
        val dir = File(ctx.noBackupFilesDir, "tmp").apply { mkdirs() }
        val f = File.createTempFile("c", ".txt", dir)
        val exp = System.currentTimeMillis() / 1000 + 365L * 86400
        f.writeText("# Netscape HTTP Cookie File\n" + jar.entries.joinToString("\n") { ".youtube.com\tTRUE\t/\tTRUE\t$exp\t${it.key}\t${it.value}" } + "\n")
        return f
    }

    private fun sha1(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    // ── шифрование ключом Android Keystore ──
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }
    private fun encrypt(raw: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(raw)
    }
    private fun decrypt(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return c.doFinal(data, 12, data.size - 12)
    }

    companion object {
        /** единственный адрес, куда уходит вход */
        fun youtube(url: HttpUrl) = url.isHttps && (url.host == "youtube.com" || url.host.endsWith(".youtube.com"))
        private const val ALIAS = "hubme-youtube-login"
        /** временные cookies.txt удаляет тот, кто взял; оборвалось приложение — остались бы лежать открытым текстом */
        fun cleanTemp(ctx: Context) { try { File(ctx.noBackupFilesDir, "tmp").listFiles()?.forEach { it.delete() } } catch (_: Exception) { } }
    }
}
