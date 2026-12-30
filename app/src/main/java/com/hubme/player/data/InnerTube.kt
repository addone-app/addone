package com.hubme.player.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

open class YtError(msg: String) : Exception(msg)
/** вход больше не действует — помогает только войти заново */
class YtLogin(msg: String) : YtError(msg)

/**
 * Запросы к YouTube — те же, что делает сайт youtube.com (InnerTube, клиент WEB): поиск, лента, подписки, страница ролика,
 * похожие, комментарии, канал; со входом — «Нравится», подписка, «Смотреть позже», комментарии от имени аккаунта.
 * Один запрос — доли секунды (yt-dlp здесь нужен только для потока). Запросы идут только на https://www.youtube.com.
 */
class InnerTube(private val account: Account) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request()
            val res = chain.proceed(req)
            if (req.header("Cookie") != null) account.merge(req.url, Cookie.parseAll(req.url, res.headers))
            res
        }
        // переадресация уводит на другой сайт (accounts.google.com) — cookies и подпись входа туда не идут
        .addNetworkInterceptor { chain ->
            val r = chain.request()
            chain.proceed(if (Account.youtube(r.url)) r else r.newBuilder().removeHeader("Cookie").removeHeader("Authorization").build())
        }
        .build()

    private val gl get() = Lang.region.takeIf { it.length == 2 } ?: "US"

    /** разбор ответа (обход дерева на сотни КБ) — не на главном потоке: на старте таких страниц два десятка */
    private suspend inline fun <T> off(crossinline f: suspend () -> T): T = withContext(Dispatchers.Default) { f() }

    suspend fun post(ep: String, body: JsonObject, auth: Boolean = account.loggedIn, hl: String = Lang.code): JsonElement = withContext(Dispatchers.IO) {
        val ctx = buildJsonObject {
            putJsonObject("client") { put("clientName", "WEB"); put("clientVersion", WEB_VERSION); put("hl", hl); put("gl", gl) }
        }
        val full = JsonObject(body + ("context" to ctx))
        val url = "$ORIGIN/youtubei/v1/$ep?prettyPrint=false".toHttpUrl()
        val b = Request.Builder().url(url)
            .post(full.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", UA)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("X-Youtube-Client-Name", "1")
            .header("X-Youtube-Client-Version", WEB_VERSION)
        if (auth) {
            account.cookieHeader(url)?.let { c ->
                b.header("Cookie", c).header("X-Goog-AuthUser", "0").header("X-Origin", ORIGIN)
                account.authHeader()?.let { b.header("Authorization", it) }
            }
        }
        try {
            http.newCall(b.build()).execute().use { r ->
                if ((r.code == 401 || r.code == 403) && auth) {
                    account.setProblem(tr("YouTube не принял вход. Войдите ещё раз"))
                    throw YtError(tr("YouTube не принял вход. Войдите ещё раз"))
                }
                if (!r.isSuccessful) throw YtError(tr("YouTube не ответил (код {0})", r.code))
                J.parseToJsonElement(r.body?.string() ?: throw YtError(tr("Пустой ответ YouTube")))
            }
        } catch (e: YtError) { throw e } catch (e: java.io.IOException) { throw YtError(tr("Нет связи с YouTube")) }
    }

    // ── списки ──
    /** params — фильтр поиска YouTube (Сегодня, За неделю, До 4 мин…) */
    suspend fun search(q: String, token: String? = null, params: String? = null): Page =
        off { var ch: ChannelItem? = null; parsePage(post("search", if (token != null) buildJsonObject { put("continuation", token) } else buildJsonObject { put("query", q); params?.let { put("params", it) } }, auth = false).also { if (token == null) ch = searchChannel(it) }).copy(channel = ch) }

    // ── плейлисты и каналы аккаунта ──
    suspend fun myPlaylists(): List<PlaylistItem> {
        val a = parsePlaylists(post("browse", buildJsonObject { put("browseId", "FEplaylist_aggregation") }, auth = true))
        return a.ifEmpty { parsePlaylists(post("browse", buildJsonObject { put("browseId", "FElibrary") }, auth = true)) }
            .filter { it.id != "WL" && it.id != "LL" }
    }
    suspend fun myChannels(): List<ChannelItem> = off { parseChannels(post("browse", buildJsonObject { put("browseId", "FEchannels") }, auth = true)) }
    suspend fun saveTargets(videoId: String): List<SaveTarget> =
        off { parseSaveTargets(post("playlist/get_add_to_playlist", buildJsonObject { putJsonArray("videoIds") { add(videoId) } }, auth = true)) }
    suspend fun editPlaylist(playlistId: String, videoId: String, add: Boolean) {
        val action = if (add) buildJsonObject { put("action", "ACTION_ADD_VIDEO"); put("addedVideoId", videoId) }
        else buildJsonObject { put("action", "ACTION_REMOVE_VIDEO_BY_VIDEO_ID"); put("removedVideoId", videoId) }
        val r = post("browse/edit_playlist", buildJsonObject { put("playlistId", playlistId); put("actions", buildJsonArray { add(action) }) }, auth = true)
        if (r.o("status").s == "STATUS_FAILED") throw YtError(tr("YouTube не изменил плейлист"))
    }
    /** privacy: PRIVATE (закрытый), UNLISTED (по ссылке), PUBLIC (открытый) */
    suspend fun createPlaylist(title: String, videoId: String, privacy: String = "PRIVATE") {
        post("playlist/create", buildJsonObject { put("title", title); put("privacyStatus", privacy); putJsonArray("videoIds") { add(videoId) } }, auth = true)
    }

    /** история аккаунта: страница, её действия («Очистить», «Приостановить»); query — поиск по истории, как на сайте */
    suspend fun history(query: String? = null, token: String? = null): Pair<Page, Map<String, String>> = off {
        val r = post("browse", if (token != null) buildJsonObject { put("continuation", token) } else buildJsonObject { put("browseId", "FEhistory"); query?.let { put("query", it) } }, auth = true)
        // кнопки истории узнаём по словам, а слова знаем русские и английские: на других языках спрашиваем их отдельно по-английски
        parsePage(r) to if (token != null || Lang.code == "ru" || Lang.code == "en") parseHistoryActions(r)
        else try { parseHistoryActions(post("browse", buildJsonObject { put("browseId", "FEhistory") }, auth = true, hl = "en")) } catch (e: YtError) { emptyMap() }
    }

    /** конечная заставка и подсказки ролика — из ответа плеера сайта (поток отсюда не берём: его даёт yt-dlp) */
    suspend fun extras(id: String, sts: Int): Extras = off {
        parseExtras(id, post("player", buildJsonObject {
            put("videoId", id)
            putJsonObject("playbackContext") { putJsonObject("contentPlaybackContext") { put("signatureTimestamp", sts) } }
            put("contentCheckOk", true); put("racyCheckOk", true)
        }))
    }

    /** колокольчик YouTube: новые ролики подписок, ответы, упоминания — и метка следующей порции ([token] — она же) */
    suspend fun notifications(token: String? = null): Pair<List<Notif>, String?> = off {
        val r = post("notification/get_notification_menu", buildJsonObject {
            if (token != null) put("ctoken", token) else put("notificationsMenuRequestType", "NOTIFICATIONS_MENU_REQUEST_TYPE_INBOX")
        }, auth = true)
        // вход устарел: YouTube отвечает «200» и пустым колокольчиком с пометкой loggedOut
        if (r.at("responseContext", "mainAppWebResponseContext", "loggedOut").b == true) throw YtLogin(tr("YouTube не принял вход. Войдите ещё раз"))
        // не колокольчик (вход не принят, страница согласия) — это ошибка, а не «уведомлений нет»: прежний список не стираем
        if (r.o("actions") == null && r.o("continuationContents") == null) throw YtError(tr("YouTube не отдал уведомления"))
        parseNotifs(r) to parseNotifsNext(r)
    }
    /** «прочитано» и «скрыть» — запрос сайта с меткой самого уведомления */
    suspend fun notifInteraction(mark: String) { post("notification/record_interactions", buildJsonObject { put("serializedRecordNotificationInteractionsRequest", mark) }, auth = true) }
    /** «не присылать уведомления от канала» */
    suspend fun notifMute(params: String) { post("notification/modify_channel_preference", buildJsonObject { put("params", params) }, auth = true) }

    /** записи канала (вкладка «Записи»); token — следующие */
    suspend fun posts(channelId: String, token: String? = null): Pair<List<Post>, String?> = off {
        parsePosts(post("browse", if (token != null) buildJsonObject { put("continuation", token) } else buildJsonObject { put("browseId", channelId); put("params", CHANNEL_POSTS) }))
    }

    suspend fun browse(id: String, params: String? = null, token: String? = null, auth: Boolean = account.loggedIn): Page =
        off { parsePage(post("browse", if (token != null) buildJsonObject { put("continuation", token) } else buildJsonObject { put("browseId", id); params?.let { put("params", it) } }, auth)) }

    /** [mark] — метка комментария (Notif.link): он придёт первым и с пометкой */
    suspend fun next(id: String, auth: Boolean = account.loggedIn, mark: String? = null): VideoPage = off { parseVideoPage(id, post("next", buildJsonObject { put("videoId", id); mark?.let { put("params", it) } }, auth)) }

    /** плейлист или микс: next с playlistId отдаёт его целиком (до ~200) */
    suspend fun playlist(listId: String, videoId: String? = null): List<Track> {
        val r = post("next", buildJsonObject { put("playlistId", listId); videoId?.let { put("videoId", it) } })
        // плейлиста в ответе нет (закрыт) — пусто: раньше разбиралась вся страница, и в очередь сыпались «Похожие»
        val items = off { r.findFirst("playlist")?.findFirst("contents")?.let { parseItems(it) } ?: emptyList() }
        return items.ifEmpty { browse("VL$listId").items }
    }

    /** готовый список YouTube для телевизора: UULF… — новые ролики автора, UULP… — популярные, PL… — плейлист; без входа */
    suspend fun airList(id: String, hl: String): List<Track> = off { parseItems(post("browse", buildJsonObject { put("browseId", "VL$id") }, auth = false, hl = hl)) }

    /** номер канала по его адресу (/@имя, /c/имя) — тот же запрос, которым адреса открывает сайт */
    suspend fun channelId(url: String): String? =
        post("navigation/resolve_url", buildJsonObject { put("url", url) }, auth = false).o("endpoint").o("browseEndpoint").o("browseId").s?.takeIf { it.startsWith("UC") }

    suspend fun channel(id: String): ChannelPage = off { parseChannel(id, post("browse", buildJsonObject { put("browseId", id); put("params", CHANNEL_VIDEOS) })) }
    suspend fun channelMore(token: String): Page = off { parsePage(post("browse", buildJsonObject { put("continuation", token) })) }

    /** отзыв о ролике в меню: «Не интересует», «Не рекомендовать канал» — YouTube учтёт в рекомендациях аккаунта */
    suspend fun feedback(token: String) {
        post("feedback", buildJsonObject { putJsonArray("feedbackTokens") { add(token) }; put("isFeedbackTokenUnencrypted", false); put("shouldMerge", false) })
    }

    // ── комментарии ──
    suspend fun comments(token: String): CommentPage = off { parseComments(post("next", buildJsonObject { put("continuation", token) })) }

    // ── действия от имени аккаунта ──
    suspend fun rate(id: String, kind: String) {
        val ep = when (kind) { "like" -> "like/like"; "dislike" -> "like/dislike"; else -> "like/removelike" }
        post(ep, buildJsonObject { putJsonObject("target") { put("videoId", id) } }, auth = true)
    }
    suspend fun subscribe(channelId: String, on: Boolean) {
        post(if (on) "subscription/subscribe" else "subscription/unsubscribe", buildJsonObject { putJsonArray("channelIds") { add(channelId) } }, auth = true)
    }
    suspend fun watchLater(id: String, on: Boolean) {
        val action = if (on) buildJsonObject { put("action", "ACTION_ADD_VIDEO"); put("addedVideoId", id) }
        else buildJsonObject { put("action", "ACTION_REMOVE_VIDEO_BY_VIDEO_ID"); put("removedVideoId", id) }
        val r = post("browse/edit_playlist", buildJsonObject { put("playlistId", "WL"); put("actions", buildJsonArray { add(action) }) }, auth = true)
        if (r.o("status").s == "STATUS_FAILED") throw YtError(tr("YouTube не изменил «Смотреть позже»"))
    }
    suspend fun createComment(params: String, text: String) {
        val r = post("comment/create_comment", buildJsonObject { put("createCommentParams", params); put("commentText", text) }, auth = true)
        if (r.at("actionResult", "status").s == "STATUS_FAILED") throw YtError(tr("YouTube не принял комментарий"))
    }
    suspend fun reply(params: String, text: String) {
        val r = post("comment/create_comment_reply", buildJsonObject { put("createReplyParams", params); put("commentText", text) }, auth = true)
        if (r.at("actionResult", "status").s == "STATUS_FAILED") throw YtError(tr("YouTube не принял ответ"))
    }
    suspend fun commentAction(action: String) {
        post("comment/perform_comment_action", buildJsonObject { putJsonArray("actions") { add(JsonPrimitive(action)) } }, auth = true)
    }
    suspend fun accountInfo(): AccountInfo? = parseAccount(post("account/account_menu", buildJsonObject { }, auth = true))
    /** запасной путь: тот же аккаунт из списка переключателя каналов */
    suspend fun accountsList(): AccountInfo? =
        parseAccount(post("account/accounts_list", buildJsonObject { put("requestType", "ACCOUNTS_LIST_REQUEST_TYPE_CHANNEL_SWITCHER") }, auth = true))

    /** подсказки поиска, как в строке поиска YouTube */
    suspend fun suggest(q: String): List<String> = withContext(Dispatchers.IO) {
        if (q.isBlank()) return@withContext emptyList()
        val url = "https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&ds=yt&hl=${Lang.code}&gl=$gl&q=" + URLEncoder.encode(q, "UTF-8")
        try {
            http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
                if (!r.isSuccessful) emptyList() else parseSuggestions(r.body?.string() ?: "")
            }
        } catch (_: Exception) { emptyList() }
    }

    companion object {
        const val ORIGIN = "https://www.youtube.com"
        // версия клиента WEB — как в yt-dlp 2026.10.26 (yt_dlp/extractor/youtube/_base.py)
        const val WEB_VERSION = "2.20260708.00.00"
        const val UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"
        /** вкладка «Видео» канала */
        const val CHANNEL_VIDEOS = "EgZ2aWRlb3PyBgQKAjoA"
        /** вкладка «Записи» канала (из tabRenderer, 2026-12-07) */
        const val CHANNEL_POSTS = "EgVwb3N0c_IGBAoCSgA="
    }
}
