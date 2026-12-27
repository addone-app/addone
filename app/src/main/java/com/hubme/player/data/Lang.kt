package com.hubme.player.data

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * Язык приложения. Ключ перевода — сама русская фраза в коде: `tr("Скачиваю «{0}»", имя)`; словарь — `assets/lang/en.json`.
 * Нет перевода — видна русская фраза (это ловит LangTest). Новый язык — ещё один файл словаря и строка в [ALL].
 * [code] и словарь — состояние Compose: язык сменили — экраны перерисовались сами, ролик не прерывается.
 */
object Lang {
    val ALL = listOf(
        "id" to "Bahasa Indonesia", "de" to "Deutsch", "en" to "English", "es" to "Español", "fr" to "Français", "it" to "Italiano", "uz" to "Oʻzbekcha",
        "pl" to "Polski", "pt" to "Português", "vi" to "Tiếng Việt", "tr" to "Türkçe", "kk" to "Қазақша", "ru" to "Русский", "uk" to "Українська",
        "hi" to "हिन्दी", "ja" to "日本語", "ko" to "한국어",
    )
    /** перевода нет, а русский привычнее английского */
    private val RUSSIAN = setOf("be", "ky", "tg", "tk")

    var code by mutableStateOf("ru"); private set
    /** выбранный руками; пусто — как в телефоне */
    var choice by mutableStateOf(""); private set
    private var dict by mutableStateOf<Map<String, String>>(emptyMap())
    private var prefs: Prefs? = null
    private var ready = false // первый раз язык ставится до ленты и подборок
    val locale: Locale get() = Locale.forLanguageTag(code)
    /** страна телефона: у языка, выбранного для приложения, страны нет */
    var region = ""; private set

    fun of(phone: String): String {
        val l = if (phone == "in") "id" else phone // индонезийский Android называет по-старому
        return if (ALL.any { it.first == l }) l else if (l in RUSSIAN) "ru" else "en"
    }

    fun init(ctx: Context, p: Prefs) { prefs = p; refresh(ctx) }

    /** Android 13+: выбор живёт в настройках телефона («Языки приложений»), раньше — у нас */
    fun refresh(ctx: Context) {
        val lm = if (Build.VERSION.SDK_INT >= 33) ctx.getSystemService(LocaleManager::class.java) else null
        val own = if (lm != null && Build.VERSION.SDK_INT >= 33) lm.applicationLocales.let { if (it.isEmpty) "" else it[0].language } else prefs?.get("lang", "") ?: ""
        val phone = (if (lm != null && Build.VERSION.SDK_INT >= 33) lm.systemLocales else Resources.getSystem().configuration.locales).let { if (it.isEmpty) Locale.getDefault() else it[0] }
        region = phone.country
        choice = (if (own == "in") "id" else own).takeIf { o -> ALL.any { it.first == o } } ?: ""
        set(ctx, choice.ifEmpty { of(phone.language) })
    }

    fun pick(ctx: Context, c: String) {
        if (Build.VERSION.SDK_INT >= 33) ctx.getSystemService(LocaleManager::class.java).applicationLocales = if (c.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(c)
        else prefs?.put("lang", c)
        refresh(ctx)
    }

    private fun set(ctx: Context, c: String) {
        if (c == code && (c == "ru" || dict.isNotEmpty())) { ready = true; return }
        dict = if (c == "ru") emptyMap() else try { parse(ctx.assets.open("lang/$c.json").bufferedReader().use { it.readText() }) } catch (e: Exception) { Journal.log("язык: словарь $c не прочитан — ${e.message}"); emptyMap() }
        code = c
        if (ready) try { com.hubme.player.Graph.repo.langChanged() } catch (_: Exception) { }
        ready = true
    }

    fun parse(json: String): Map<String, String> = Json.decodeFromString(json)

    /** подпись посреди фразы — со строчной; в немецком так нельзя: «neue aus Abos» */
    fun inner(s: String) = if (code == "de") s else s.lowercase(locale)

    internal fun find(key: String): String? = dict[key]
    /** для проверок */
    internal fun use(c: String, d: Map<String, String>) { dict = d; code = c }
}

/** Фраза на языке приложения; {0}, {1}… — подстановки по порядку. */
fun tr(key: String, vararg a: Any?): String {
    val s = Lang.find(key) ?: key
    if (a.isEmpty()) return s
    val out = StringBuilder(s.length + 16)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '{' && i + 2 < s.length && s[i + 2] == '}' && s[i + 1].isDigit()) { out.append(a.getOrNull(s[i + 1] - '0')); i += 3 } else { out.append(c); i++ }
    }
    return out.toString()
}

/** Метка: фразу переведут позже, в момент показа (перечисления создаются один раз). */
fun trn(key: String) = key
