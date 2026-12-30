package com.hubme.player.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

// Разбор ответов YouTube (InnerTube). Устройство ответа меняется, поэтому ищем по ключам, а не по длинным путям.
// Реклама и Shorts в списки не попадают.

val J = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false; encodeDefaults = true }

fun JsonElement?.o(k: String): JsonElement? = (this as? JsonObject)?.get(k)
fun JsonElement?.at(vararg path: Any): JsonElement? {
    var c: JsonElement? = this
    for (p in path) {
        c = when (p) {
            is String -> (c as? JsonObject)?.get(p)
            is Int -> (c as? JsonArray)?.getOrNull(p)
            else -> null
        } ?: return null
    }
    return c
}
val JsonElement?.s: String? get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.tidy()
/**
 * Названия-«каша»: на буквы навешано по десятку значков, и строка вылезает на соседние («Adult Swim: Special Broadcast 2022»).
 * Трёх подряд в обычном письме не бывает — снимаем все. Й из двух знаков, вьетнамские буквы и цифры в рамке остаются.
 */
internal fun String.tidy(): String = if (none { it.isMark() } || !MESS.containsMatchIn(this)) this else filterNot { it.isMark() }
private fun Char.isMark() = this in '\u0300'..'\u036F' || this in '\u0483'..'\u0489' || this in '\u1AB0'..'\u1AFF' || this in '\u1DC0'..'\u1DFF' || (this in '\u20D0'..'\u20F0' && this != '\u20E3') || this in '\uFE20'..'\uFE2F'
private val MESS = Regex("[\u0300-\u036F\u0483-\u0489\u1AB0-\u1AFF\u1DC0-\u1DFF\u20D0-\u20E2\u20E4-\u20F0\uFE20-\uFE2F]{3}")
val JsonElement?.b: Boolean? get() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
val JsonElement?.arr: List<JsonElement> get() = (this as? JsonArray) ?: emptyList()

/** текст из simpleText / runs / content */
fun JsonElement?.text(): String? {
    if (this == null) return null
    s?.let { return it }
    o("simpleText").s?.let { return it }
    o("content").s?.let { return it }
    val runs = o("runs")
    if (runs is JsonArray) return runs.joinToString("") { it.o("text").s ?: "" }.ifBlank { null }
    return null
}

fun JsonElement.findFirst(key: String, skip: Set<String> = emptySet()): JsonElement? {
    when (this) {
        is JsonObject -> {
            this[key]?.let { return it }
            for ((k, v) in this) { if (k in skip) continue; v.findFirst(key, skip)?.let { return it } }
        }
        is JsonArray -> for (v in this) v.findFirst(key, skip)?.let { return it }
        else -> {}
    }
    return null
}

fun JsonElement.findObj(pred: (JsonObject) -> Boolean): JsonObject? {
    when (this) {
        is JsonObject -> { if (pred(this)) return this; for (v in values) v.findObj(pred)?.let { return it } }
        is JsonArray -> for (v in this) v.findObj(pred)?.let { return it }
        else -> {}
    }
    return null
}

/** все значения под ключами `keys` по порядку документа; внутрь найденного и в `skip` не заходим */
fun JsonElement.collect(keys: Set<String>, skip: Set<String>, out: MutableList<Pair<String, JsonObject>> = mutableListOf()): MutableList<Pair<String, JsonObject>> {
    when (this) {
        is JsonObject -> for ((k, v) in this) {
            if (k in skip) continue
            if (k in keys && v is JsonObject) out += k to v else v.collect(keys, skip, out)
        }
        is JsonArray -> for (v in this) v.collect(keys, skip, out)
        else -> {}
    }
    return out
}

/** реклама, Shorts и заставки в конце ролика — мимо */
val SKIP = setOf(
    "adSlotRenderer", "promotedSparklesWebRenderer", "promotedVideoRenderer", "searchPyvRenderer", "displayAdRenderer",
    "inFeedAdLayoutRenderer", "adSlotMetadata", "playerAds", "adPlacements", "reelShelfRenderer", "reelItemRenderer",
    "shortsLockupViewModel", "playerOverlays", "frameworkUpdates", "engagementPanels", "topbar", "header",
)
private val ITEM_KEYS = setOf(
    "videoRenderer", "compactVideoRenderer", "gridVideoRenderer", "playlistVideoRenderer",
    "playlistPanelVideoRenderer", "videoWithContextRenderer", "lockupViewModel",
)

private val LONG = Regex("\\d[\\d.,\u00a0\u202f ]*")
/** «199 454 464 просмотра» → «199 млн просмотров»; короткие и «зрителей» — как есть */
fun shortViews(t: String?): String? {
    if (t == null) return null
    // «조회수 1,785,720회» начинается со слова; «16 Mio.» и «1,2 млн» короткие и так — там до четырёх знаков
    val n = LONG.find(t)?.value?.filter { it.isDigit() }?.toLongOrNull() ?: return t
    if (n < 10_000 || !Words.views(t) || Words.watching(t)) return t
    return Fmt.views(n)
}

/** «24:09», «1:15:30» → секунды */
fun clockSecs(s: String?): Double? {
    val parts = s?.trim()?.split(':') ?: return null
    if (parts.size !in 2..3) return null
    var acc = 0.0
    for (p in parts) acc = acc * 60 + (p.trim().toDoubleOrNull() ?: return null)
    return acc
}

internal fun bestImage(list: List<JsonElement>, want: Int = 480): String? {
    val xs = list.mapNotNull { e -> e.o("url").s?.let { it to (e.o("width")?.let { w -> (w as? JsonPrimitive)?.content?.toIntOrNull() } ?: 0) } }
    if (xs.isEmpty()) return null
    val pick = xs.filter { it.second >= want }.minByOrNull { it.second } ?: xs.maxByOrNull { it.second }!!
    return pick.first.let { if (it.startsWith("//")) "https:$it" else it }
}

private fun isLiveBadge(v: JsonElement): Boolean {
    val styles = mutableListOf<String>()
    v.collect(setOf("metadataBadgeRenderer", "thumbnailOverlayTimeStatusRenderer", "thumbnailBadgeViewModel"), emptySet()).forEach { (_, o) ->
        o["style"].s?.let { styles += it }; o["badgeStyle"].s?.let { styles += it }
    }
    return styles.any { it.contains("LIVE") }
}

private fun looksViews(t: String, a11y: String? = null): Boolean {
    val l = t + " " + (a11y ?: "")
    return Words.views(l) || Words.watching(l)
}
private fun looksTime(t: String) = Words.ago(t)

fun fromRenderer(v: JsonObject): Track? {
    val id = v["videoId"].s ?: return null
    if (id.length != 11) return null
    val owner = v["ownerText"] ?: v["longBylineText"] ?: v["shortBylineText"]
    val lenText = v["lengthText"].text()
        ?: v.collect(setOf("thumbnailOverlayTimeStatusRenderer"), emptySet()).firstOrNull()?.second?.get("text").text()
    val avatar = v.findFirst("channelThumbnailWithLinkRenderer")?.at("thumbnail", "thumbnails").arr.let { bestImage(it, 68) }
        ?: v["channelThumbnail"].o("thumbnails").arr.let { bestImage(it, 68) }
    return Track(
        id = id,
        title = v["title"].text() ?: v["headline"].text() ?: "",
        channel = owner.text(),
        channelId = owner?.findFirst("browseId").s,
        duration = v["lengthSeconds"].s?.toDoubleOrNull() ?: clockSecs(lenText),
        views = (v["shortViewCountText"] ?: v["viewCountText"]).text(),
        published = v["publishedTimeText"].text(),
        live = isLiveBadge(v),
        thumb = bestImage(v["thumbnail"].o("thumbnails").arr),
        avatar = avatar,
        pct = v.findFirst("thumbnailOverlayResumePlaybackRenderer")?.o("percentDurationWatched")?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() },
    ).let { t -> val f = feedbackTokens(v); if (f.nope != null || f.ch != null || f.unhist != null) t.copy(nope = f.nope, noChannel = f.ch, unhist = f.unhist) else t }
}

/**
 * «Не интересует» и «Не рекомендовать видео с этого канала» из меню ролика: ключи отзыва (feedbackToken), которые
 * сайт отправляет на /feedback. Меню бывает старое (menuServiceItemRenderer) и новое (listItemViewModel).
 */
data class Feedback(val nope: String? = null, val ch: String? = null, val unhist: String? = null)

private val MENU = setOf("menuServiceItemRenderer", "listItemViewModel")
private val HISTORY = listOf("истори", "history", "історі", "тарих", "tarix", "verlauf", "histori", "cronologia", "geçmiş", "riwayat", "lịch sử", "nhật ký", "इतिहास", "履歴", "기록")
private val CHANNEL = listOf("канал", "channel", "kanal", "kanał", "canal", "chaîne", "арна", "saluran", "kênh", "चैनल", "チャンネル", "채널")

fun feedbackTokens(v: JsonObject): Feedback {
    var nope: String? = null
    var ch: String? = null
    var unhist: String? = null
    v.collect(setOf("menuServiceItemRenderer", "listItemViewModel", "buttonRenderer", "buttonViewModel"), emptySet()).forEach { (k, o) ->
        val label = (o["text"].text() ?: o.at("title", "content").s ?: o["title"].s ?: o["accessibilityText"].s ?: o.at("accessibility", "label").s ?: return@forEach).lowercase()
        val tok = o.findFirst("feedbackEndpoint")?.findFirst("feedbackToken").s ?: return@forEach
        when {
            HISTORY.any { it in label } -> if (unhist == null) unhist = tok
            CHANNEL.any { it in label } -> if (ch == null) ch = tok
            // в меню ролика отзывов два: про канал и «Не интересует»; у кнопок бывают и другие («Отменить»)
            label.contains("не интерес") || label.contains("not interested") || Lang.code != "ru" && Lang.code != "en" && k in MENU -> if (nope == null) nope = tok
        }
    }
    return Feedback(nope, ch, unhist)
}

/**
 * Действия страницы истории аккаунта (кнопки справа на youtube.com/feed/history): «Очистить всю историю»,
 * «Приостановить» / «Включить» запись — ключи отзыва (feedbackToken), как у кнопок сайта. Нет таких — пусто.
 */
fun parseHistoryActions(root: JsonElement): Map<String, String> {
    val out = HashMap<String, String>()
    root.collect(setOf("buttonRenderer", "buttonViewModel"), setOf("frameworkUpdates")).forEach { (_, b) ->
        val label = (b["text"].text() ?: b["title"].s ?: b["accessibilityText"].s ?: return@forEach).lowercase()
        val tok = b.findFirst("feedbackToken").s ?: return@forEach
        when {
            label.contains("очистить") || label.contains("clear all") -> out.putIfAbsent("clear", tok)
            label.contains("приостановить") || label.contains("pause") -> out.putIfAbsent("pause", tok)
            label.contains("включить") || label.contains("turn on") -> out.putIfAbsent("resume", tok)
        }
    }
    return out
}

fun fromLockup(v: JsonObject): Track? {
    if (v["contentType"].s != "LOCKUP_CONTENT_TYPE_VIDEO") return null
    val id = v["contentId"].s ?: return null
    if (id.length != 11) return null
    val meta = v.at("metadata", "lockupMetadataViewModel")
    var channel: String? = null
    var views: String? = null
    var published: String? = null
    val rows = meta.at("metadata", "contentMetadataViewModel", "metadataRows").arr.map { it.o("metadataParts").arr }
    // в списках первая строка — канал, один; на странице канала её нет. По словам его не узнать: «AnimalsReview», «100 дней назад»
    if (rows.size > 1 && rows[0].size == 1 && rows[1].isNotEmpty()) channel = rows[0][0].at("text", "content").s
    rows.drop(if (channel != null) 1 else 0).forEach { row ->
        row.forEach { p ->
            val t = p.at("text", "content").s ?: return@forEach
            val a11y = p.o("accessibilityLabel").s
            val icon = p.at("leadingIcon", "name").s
            when {
                views == null && (looksViews(t, a11y) || icon?.contains("PLAY") == true) ->
                    views = if (Words.views(t) || Words.watching(t)) t else tr("{0} просмотров", t) // значок ▶ и «24 млн» без слова
                published == null && looksTime(t) -> published = t
                channel == null -> channel = t
            }
        }
    }
    val badges = v.collect(setOf("thumbnailBadgeViewModel"), emptySet()).map { it.second }
    val badge = badges.firstNotNullOfOrNull { it["text"].s }
    val live = badges.any { it["badgeStyle"].s?.contains("LIVE") == true } || badge?.let(::saysLive) == true
    return Track(
        id = id,
        title = meta.at("title", "content").s ?: "",
        channel = channel,
        channelId = meta.o("image")?.findFirst("browseId").s,
        duration = clockSecs(badge),
        views = views,
        published = published,
        live = live,
        thumb = bestImage(v.at("contentImage", "thumbnailViewModel", "image", "sources").arr),
        avatar = meta.at("image", "decoratedAvatarViewModel", "avatar", "avatarViewModel", "image", "sources").arr.let { bestImage(it, 68) },
        pct = v.o("contentImage")?.findFirst("thumbnailOverlayProgressBarViewModel")?.o("startPercent")?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() },
    ).let { t -> val f = feedbackTokens(v); if (f.nope != null || f.ch != null || f.unhist != null) t.copy(nope = f.nope, noChannel = f.ch, unhist = f.unhist) else t }
}

/** ролики из любого ответа: поиск, лента, канал, плейлист, похожие */
fun parseItems(root: JsonElement?, skip: Set<String> = SKIP): List<Track> {
    if (root == null) return emptyList()
    val seen = HashSet<String>()
    return root.collect(ITEM_KEYS, skip).mapNotNull { (k, v) -> if (k == "lockupViewModel") fromLockup(v) else fromRenderer(v) }
        .filter { seen.add(it.id) }
}

/** ключ продолжения списка (следующая страница): последний continuationItemRenderer */
fun continuation(root: JsonElement?): String? {
    if (root == null) return null
    val all = root.collect(setOf("continuationItemRenderer"), setOf("frameworkUpdates", "engagementPanels"))
    return all.lastOrNull()?.second?.findFirst("token").s
}

/** элементы продолжения: onResponseReceivedActions / onResponseReceivedCommands / onResponseReceivedEndpoints */
fun continuationItems(root: JsonElement): List<JsonElement> {
    val out = mutableListOf<JsonElement>()
    for (k in listOf("onResponseReceivedActions", "onResponseReceivedCommands", "onResponseReceivedEndpoints")) {
        root.o(k).arr.forEach { a -> (a as? JsonObject)?.values?.forEach { v -> v.o("continuationItems").arr.let(out::addAll) } }
    }
    return out
}

fun parsePage(root: JsonElement): Page {
    val cont = continuationItems(root)
    return if (cont.isNotEmpty()) Page(parseItems(JsonArray(cont)), continuation(JsonArray(cont)))
    else Page(parseItems(root.o("contents") ?: root), continuation(root.o("contents") ?: root), parseChips(root))
}

/**
 * Темы над лентой «Главной» (только со входом: «Музыка», «Игры», «Новости»…): старые chipCloudChipRenderer и новые
 * chipViewModel; у каждой — ключ продолжения, по нему YouTube отдаёт ленту этой темы. «Все» и темы без ключа — мимо.
 */
fun parseChips(root: JsonElement): List<Pair<String, String>> {
    val out = LinkedHashMap<String, String>()
    root.collect(setOf("chipCloudChipRenderer", "chipViewModel"), setOf("frameworkUpdates")).forEach { (_, o) ->
        val title = o["text"].text() ?: o.at("text", "content").s ?: return@forEach
        val tok = o.findFirst("continuationCommand")?.o("token").s ?: return@forEach
        if (title.isBlank() || title.equals("Все", true) || title.equals("All", true) || listOf("isSelected", "selected").any { (o[it] as? JsonPrimitive)?.content == "true" }) return@forEach // «Все» — та, что выбрана
        out.putIfAbsent(title, tok)
    }
    return out.toList()
}

/** записи канала: текст, картинки (одна или несколько), опрос с голосами, ролик; ключ — следующие записи */
fun parsePosts(root: JsonElement): Pair<List<Post>, String?> {
    val posts = root.collect(setOf("backstagePostRenderer"), setOf("frameworkUpdates")).mapNotNull { (_, p) ->
        val id = p["postId"].s ?: return@mapNotNull null
        val att = p["backstageAttachment"]
        val images = buildList {
            att?.findFirst("postMultiImageRenderer")?.o("images").arr.forEach { im -> bestImage(im.findFirst("thumbnails").arr)?.let { add(it) } }
            if (isEmpty()) att?.findFirst("backstageImageRenderer")?.let { im -> bestImage(im.findFirst("thumbnails").arr)?.let { add(it) } }
        }
        val poll = att?.findFirst("pollRenderer")
        val choices = poll?.o("choices").arr.map { c ->
            PollChoice(
                text = c.o("text").text() ?: "",
                action = c.o("selectServiceEndpoint")?.findFirst("action").s,
                selected = (c.o("selected") as? kotlinx.serialization.json.JsonPrimitive)?.content == "true",
                pct = c.o("votePercentage").text(),
            )
        }.orEmpty()
        val video = att?.findFirst("videoRenderer")?.let { (it as? JsonObject)?.let(::fromRenderer) }
        Post(
            id = id, author = p["authorText"].text(), avatar = bestImage(p.at("authorThumbnail", "thumbnails").arr, 68),
            text = p["contentText"].text() ?: "", images = images, poll = choices, pollVotes = poll.o("totalVotes").text(),
            video = video, published = p["publishedTimeText"].text(), likes = p["voteCount"].text(),
        )
    }.distinctBy { it.id }
    return posts to continuation(root)
}

fun parseVideoPage(id: String, root: JsonElement): VideoPage {
    val primary = root.findFirst("videoPrimaryInfoRenderer", setOf("frameworkUpdates"))
    val secondary = root.findFirst("videoSecondaryInfoRenderer", setOf("frameworkUpdates"))
    val owner = secondary.at("owner", "videoOwnerRenderer")
    val vc = primary.at("viewCount", "videoViewCountRenderer")
    val likeVm = root.findFirst("segmentedLikeDislikeButtonViewModel")
    val likes = likeVm?.findFirst("likeButtonViewModel")?.findFirst("buttonViewModel")?.o("title").s
    val likeStatus = root.findFirst("likeStatusEntity")?.o("likeStatus").s ?: root.findFirst("likeStatus").s
    val subscribed = root.findFirst("subscriptionStateEntity")?.o("subscribed").b
        ?: secondary?.findFirst("subscribeButtonRenderer")?.o("subscribed").b
    val secondaryResults = root.at("contents", "twoColumnWatchNextResults", "secondaryResults")
    val related = parseItems(secondaryResults ?: root).filter { it.id != id }
    val panel = root.o("engagementPanels")?.findObj { it["panelIdentifier"].s == "engagement-panel-comments-section" }
    val sorts = panel?.findFirst("sortFilterSubMenuRenderer")?.o("subMenuItems").arr.orEmpty().mapNotNull { it ->
        val t = it.o("title").s ?: return@mapNotNull null
        val tok = it.findFirst("token").s ?: return@mapNotNull null
        t to tok
    }
    return VideoPage(
        id = id,
        title = primary.o("title").text() ?: "",
        views = shortViews(vc.o("shortViewCount").text() ?: vc.o("viewCount").text() ?: primary.o("viewCount").text()),
        date = primary.o("relativeDateText").text() ?: primary.o("dateText").text(),
        description = secondary.o("attributedDescription").text() ?: secondary.o("description").text(),
        channel = owner.o("title").text(),
        channelId = owner.at("navigationEndpoint", "browseEndpoint", "browseId").s ?: owner?.findFirst("browseId").s,
        channelAvatar = owner.at("thumbnail", "thumbnails").arr.let { bestImage(it, 88) },
        subscribers = owner.o("subscriberCountText").text(),
        likes = likes?.takeIf { it.any(Char::isDigit) },
        likeStatus = likeStatus,
        subscribed = subscribed,
        related = related,
        autoplay = root.findFirst("autoplayVideo")?.findFirst("videoId").s,
        commentsToken = root.findObj { it["sectionIdentifier"].s == "comment-item-section" }?.findFirst("token").s,
        commentsCount = panel.at("header", "engagementPanelTitleHeaderRenderer", "contextualInfo").text(),
        sortTokens = sorts,
        live = vc.o("isLive").b == true,
    )
}

/** комментарии: новые ответы (commentViewModel + frameworkUpdates) и старые (commentRenderer) */
fun parseComments(root: JsonElement): CommentPage {
    val items = continuationItems(root)
    val ents = HashMap<String, JsonObject>()
    root.at("frameworkUpdates", "entityBatchUpdate", "mutations").arr.forEach { m ->
        val key = m.o("entityKey").s ?: return@forEach
        val p = (m.o("payload") as? JsonObject)?.values?.firstOrNull() as? JsonObject ?: return@forEach
        ents[key] = p
    }
    val out = mutableListOf<Comment>()
    var next: String? = null
    var create: String? = null
    val hit = HashMap<String, Comment>()
    fun fromVm(cvm: JsonElement?, thread: JsonElement?): Comment? {
        val key = cvm.o("commentKey").s ?: return null
        val e = ents[key] ?: return null
        val props = e["properties"]
        val author = e["author"]
        val toolbar = e["toolbar"]
        val surf = cvm.o("toolbarSurfaceKey").s?.let { ents[it] }
        val state = cvm.o("toolbarStateKey").s?.let { ents[it] }
        val likeAction = surf?.o("likeCommand")?.findFirst("performCommentActionEndpoint")?.o("action").s
        val unlikeAction = surf?.o("unlikeCommand")?.findFirst("performCommentActionEndpoint")?.o("action").s
        val replyParams = surf?.o("replyCommand")?.findFirst("createReplyParams").s
        val rc = toolbar.o("replyCount").s?.filter(Char::isDigit)?.toIntOrNull() ?: 0
        val liked = state.o("likeState").s == "TOOLBAR_LIKE_STATE_LIKED"
        return Comment(
            id = props.o("commentId").s ?: key,
            author = author.o("displayName").s?.ifBlank { null } ?: props.o("authorButtonA11y").s?.ifBlank { null } ?: tr("Без имени"),
            authorId = author.o("channelId").s,
            text = props.at("content", "content").s ?: "",
            likes = (if (liked) toolbar.o("likeCountLiked").s else toolbar.o("likeCountNotliked").s)?.trim()?.takeIf { it.isNotEmpty() && it != "0" },
            ago = props.o("publishedTime").s,
            avatar = author.o("avatarThumbnailUrl").s ?: e.at("avatar", "image", "sources", 0, "url").s,
            pinned = cvm.o("pinnedText") != null || thread?.findFirst("pinnedCommentBadge") != null,
            byCreator = author.o("isCreator").b == true,
            hearted = state.o("heartState").s?.contains("HEARTED") == true && state.o("heartState").s?.contains("UNHEARTED") != true,
            replyCount = rc,
            repliesToken = thread?.at("replies", "commentRepliesRenderer")?.findFirst("continuationItemRenderer")?.findFirst("token").s,
            likeAction = likeAction,
            unlikeAction = unlikeAction,
            liked = liked,
            replyParams = replyParams,
            mine = author.o("isCurrentUser").b == true,
            linked = cvm.o("linkedCommentText").text() != null,
        )
    }
    fun fromOld(c: JsonElement?, thread: JsonElement?): Comment? {
        val id = c.o("commentId").s ?: return null
        return Comment(
            id = id,
            author = c.o("authorText").text() ?: "",
            authorId = c.at("authorEndpoint", "browseEndpoint", "browseId").s,
            text = c.o("contentText").text() ?: "",
            likes = c.o("voteCount").text(),
            ago = c.o("publishedTimeText").text(),
            avatar = c.at("authorThumbnail", "thumbnails").arr.lastOrNull()?.o("url").s,
            pinned = c.o("pinnedCommentBadge") != null,
            byCreator = c.o("authorIsChannelOwner").b == true,
            replyCount = c.o("replyCount")?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() } ?: 0,
            repliesToken = thread?.at("replies", "commentRepliesRenderer")?.findFirst("continuationItemRenderer")?.findFirst("token").s,
        )
    }
    for (it in items) {
        val o = it as? JsonObject ?: continue
        when {
            o["commentThreadRenderer"] != null -> {
                val t = o["commentThreadRenderer"]
                val c = fromVm(t.at("commentViewModel", "commentViewModel"), t) ?: fromOld(t.at("comment", "commentRenderer"), t)
                if (c != null) out += c
                // ссылка вела на ответ внутри ветки — YouTube кладёт его сразу, остальные ответы — по кнопке
                if (c != null) t.at("replies", "commentRepliesRenderer", "teaserContents").arr.firstNotNullOfOrNull { x -> fromVm(x.o("commentViewModel"), null)?.takeIf { it.linked } }?.let { hit[c.id] = it }
            }
            o["commentViewModel"] != null -> fromVm(o["commentViewModel"], null)?.let(out::add)
            o["commentRenderer"] != null -> fromOld(o["commentRenderer"], null)?.let(out::add)
            o["continuationItemRenderer"] != null -> next = o["continuationItemRenderer"]!!.findFirst("token").s
            o["commentsHeaderRenderer"] != null -> create = o["commentsHeaderRenderer"]!!.findFirst("createCommentParams").s
        }
    }
    if (create == null) create = root.findFirst("createCommentParams").s
    return CommentPage(out, next, create, hit)
}

fun parseChannel(id: String, root: JsonElement): ChannelPage {
    val hdr = root.o("header")
    val vm = hdr?.findFirst("pageHeaderViewModel")
    val c4 = hdr?.findFirst("c4TabbedHeaderRenderer")
    val meta = root.at("metadata", "channelMetadataRenderer")
    var handle: String? = null
    var subs: String? = null
    var count: String? = null
    vm?.findFirst("contentMetadataViewModel")?.o("metadataRows").arr.orEmpty().forEach { row ->
        row.o("metadataParts").arr.forEach { p ->
            val t = p.at("text", "content").s ?: return@forEach
            when {
                t.startsWith("@") -> handle = t
                Words.subs(t) -> subs = t
                Words.videos(t) -> count = t
            }
        }
    }
    val contents = root.o("contents")
    val page = if (contents != null) Page(parseItems(contents), continuation(contents)) else parsePage(root)
    return ChannelPage(
        id = id,
        title = vm.at("title", "dynamicTextViewModel", "text", "content").s ?: c4.o("title").text() ?: meta.o("title").s ?: "",
        avatar = vm?.findFirst("avatarViewModel")?.at("image", "sources").arr?.let { bestImage(it, 160) }
            ?: c4.at("avatar", "thumbnails").arr.let { bestImage(it, 160) } ?: meta.at("avatar", "thumbnails").arr.let { bestImage(it, 160) },
        handle = handle,
        subscribers = subs ?: c4.o("subscriberCountText").text(),
        videosCount = count,
        description = vm?.findFirst("descriptionPreviewViewModel")?.at("description", "content").s ?: meta.o("description").s,
        subscribed = root.findFirst("subscriptionStateEntity")?.o("subscribed").b ?: hdr?.findFirst("subscribeButtonRenderer")?.o("subscribed").b,
        videos = page.items,
        next = page.next,
    )
}

/** подсказки поиска: window.google.ac.h([...]) */
fun parseSuggestions(body: String): List<String> {
    val a = body.indexOf('(')
    val z = body.lastIndexOf(')')
    if (a < 0 || z <= a) return emptyList()
    return try {
        J.parseToJsonElement(body.substring(a + 1, z)).at(1).arr.mapNotNull { it.at(0).s }
    } catch (_: Exception) { emptyList() }
}

fun parseAccount(root: JsonElement): AccountInfo? {
    fun of(h: JsonElement) = AccountInfo(
        name = h.o("accountName").text(),
        handle = h.o("channelHandle").text(),
        avatar = h.at("accountPhoto", "thumbnails").arr.lastOrNull()?.o("url").s?.let { if (it.startsWith("//")) "https:$it" else it },
    ).takeIf { it.name != null || it.avatar != null }
    root.findFirst("activeAccountHeaderRenderer")?.let { h -> of(h)?.let { return it } }
    // список аккаунтов (account/accounts_list, переключатель каналов): выбранный, иначе первый
    val items = root.collect(setOf("accountItem"), emptySet()).map { it.second }
    val pick = items.firstOrNull { it["isSelected"].b == true } ?: items.firstOrNull() ?: return null
    return of(pick)
}


/** плейлисты (свои — в «Библиотеке», чужие — в поиске и на канале) */
fun parsePlaylists(root: JsonElement?): List<PlaylistItem> {
    if (root == null) return emptyList()
    val seen = HashSet<String>()
    return root.collect(setOf("lockupViewModel", "gridPlaylistRenderer", "playlistRenderer"), SKIP).mapNotNull { (k, v) ->
        if (k == "lockupViewModel") {
            if (v["contentType"].s != "LOCKUP_CONTENT_TYPE_PLAYLIST") return@mapNotNull null
            val id = v["contentId"].s ?: return@mapNotNull null
            val img = v.o("contentImage")
            PlaylistItem(
                id = id,
                title = v.at("metadata", "lockupMetadataViewModel", "title", "content").s ?: "",
                thumb = img?.findFirst("thumbnailViewModel")?.at("image", "sources").arr?.let { bestImage(it) },
                count = img?.collect(setOf("thumbnailBadgeViewModel"), emptySet())?.firstNotNullOfOrNull { it.second["text"].s },
            )
        } else {
            val id = v["playlistId"].s ?: return@mapNotNull null
            PlaylistItem(id, v["title"].text() ?: "", v.findFirst("thumbnails")?.arr?.let { bestImage(it) }, (v["videoCountShortText"] ?: v["videoCountText"] ?: v["videoCount"]).text())
        }
    }.filter { seen.add(it.id) }
}

/** канал, который YouTube ставит первым в поиске по имени: в выдаче — его карточка, а не только ролики */
fun searchChannel(root: JsonElement): ChannelItem? {
    val v = (root.o("contents") ?: root).collect(setOf("channelRenderer"), SKIP).firstOrNull()?.second ?: return null
    val c = parseChannels(JsonObject(mapOf("channelRenderer" to JsonObject(v)))).firstOrNull() ?: return null
    // в поиске у YouTube в «подписчиках» — имя @канала, а подписчики — в поле «число роликов»
    return c.copy(subs = listOfNotNull(v["videoCountText"].text(), v["subscriberCountText"].text()).firstOrNull { !it.startsWith("@") && it.isNotBlank() })
}

/** каналы подписок */
fun parseChannels(root: JsonElement?): List<ChannelItem> {
    if (root == null) return emptyList()
    val seen = HashSet<String>()
    return root.collect(setOf("channelRenderer", "gridChannelRenderer", "guideEntryRenderer"), SKIP).mapNotNull { (k, v) ->
        val id = v["channelId"].s ?: v.at("navigationEndpoint", "browseEndpoint", "browseId").s ?: return@mapNotNull null
        if (!id.startsWith("UC")) return@mapNotNull null
        ChannelItem(id, (v["title"] ?: v["formattedTitle"]).text() ?: "", v.at("thumbnail", "thumbnails").arr.let { bestImage(it, 88) }, v["subscriberCountText"].text())
    }.filter { seen.add(it.id) }
}

/** «Сохранить в плейлист»: плейлисты аккаунта и есть ли в них ролик */
fun parseSaveTargets(root: JsonElement): List<SaveTarget> =
    root.collect(setOf("playlistAddToOptionRenderer"), emptySet()).mapNotNull { (_, v) ->
        val id = v["playlistId"].s ?: return@mapNotNull null
        SaveTarget(id, v["title"].text() ?: id, v["containsSelectedVideos"].s == "ALL", v["privacy"].s)
    }


/**
 * Конечная заставка и подсказки из ответа `player` (WEB): endscreenElementRenderer — VIDEO / PLAYLIST / CHANNEL /
 * SUBSCRIBE / WEBSITE с местом в кадре; cardRenderer — тизер и содержимое (videoInfoCardContentRenderer и др.).
 * Подсказки без содержимого («Посмотреть исправления») — мимо: открыть нечего. Ссылки на сайты — мимо.
 */
fun parseExtras(id: String, root: JsonElement): Extras {
    fun f(e: JsonElement?, k: String) = (e.o(k) as? JsonPrimitive)?.content?.toFloatOrNull() ?: 0f
    fun l(e: JsonElement?, k: String) = (e.o(k) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
    val end = root.at("endscreen", "endscreenRenderer", "elements").arr.mapNotNull { el ->
        val r = el.o("endscreenElementRenderer") ?: return@mapNotNull null
        val style = r.o("style").s ?: return@mapNotNull null
        if (style == "WEBSITE") return@mapNotNull null
        val ep = r.o("endpoint")
        val vid = ep?.findFirst("watchEndpoint")?.o("videoId").s
        val pl = ep?.findFirst("watchEndpoint")?.o("playlistId").s
        val ch = ep?.findFirst("browseEndpoint")?.o("browseId").s
        if (vid == null && ch == null) return@mapNotNull null
        EndItem(style, f(r, "left"), f(r, "top"), f(r, "width"), f(r, "aspectRatio").takeIf { it > 0 } ?: 1.78f, l(r, "startMs"), l(r, "endMs"),
            r.o("title").text(), r.o("metadata").text(), bestImage(r.at("image", "thumbnails").arr), vid, pl, ch)
    }
    val cards = root.at("cards", "cardCollectionRenderer", "cards").arr.mapNotNull { c ->
        val r = c.o("cardRenderer") ?: return@mapNotNull null
        val content = r.o("content") as? JsonObject ?: return@mapNotNull null
        val body = content.values.firstOrNull() ?: return@mapNotNull null
        val cue = r.o("cueRanges").arr.firstOrNull()
        val vid = body.o("videoId").s ?: body.findFirst("watchEndpoint")?.o("videoId").s
        val pl = body.findFirst("watchEndpoint")?.o("playlistId").s ?: body.o("playlistId").s
        val ch = body.findFirst("browseEndpoint")?.o("browseId").s
        if (vid == null && ch == null) return@mapNotNull null
        CardItem(
            teaser = r.at("teaser", "simpleCardTeaserRenderer", "message").text() ?: body.o("videoTitle").text() ?: return@mapNotNull null,
            startMs = l(cue, "startCardActiveMs"), endMs = l(cue, "endCardActiveMs"), teaserMs = l(cue, "teaserDurationMs").takeIf { it > 0 } ?: 6000L,
            title = body.o("videoTitle").text() ?: body.o("playlistTitle").text() ?: body.o("channelName").text() ?: body.o("title").text(),
            image = bestImage((body.o("videoThumbnail") ?: body.o("playlistThumbnail") ?: body.o("channelAvatar") ?: body.o("image")).o("thumbnails").arr),
            videoId = vid, playlistId = pl, channelId = ch,
        )
    }
    return Extras(id, end, cards)
}