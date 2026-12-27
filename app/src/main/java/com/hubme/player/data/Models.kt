package com.hubme.player.data

import kotlinx.serialization.Serializable

/** Ролик в списке: лента, поиск, очередь, «Дальше само». */
@Serializable
data class Track(
    val id: String,
    val title: String = "",
    val channel: String? = null,
    val channelId: String? = null,
    val duration: Double? = null,
    val views: String? = null,
    val published: String? = null,
    val live: Boolean = false,
    val thumb: String? = null,
    val avatar: String? = null,
    /** откуда начать (ссылка с &t=…) */
    val start: Double? = null,
    /** сколько процентов уже посмотрено — по данным YouTube (в том числе с других устройств) */
    val pct: Int? = null,
    /** «Не интересует» и «Не рекомендовать канал» — ключи отзыва YouTube из меню ролика (только со входом) */
    val nope: String? = null,
    val noChannel: String? = null,
    /** «Удалить из истории просмотра» — ключ отзыва у ролика в истории аккаунта */
    val unhist: String? = null,
)

/** Отдельный файл видео (H.264) или звука (height = 0, AAC) у YouTube */
@Serializable
data class DirectFile(
    val url: String, val codecs: String, val bitrate: Int, val width: Int = 0, val height: Int = 0, val fps: Int = 0,
    val lang: String? = null, val original: Boolean = false, val hdr: Boolean = false,
)

/** Что нужно плееру: HLS-список (видео до 4K и все языки звука), запасные ссылки, сведения о ролике. */
@Serializable
data class Stream(
    val id: String,
    val title: String,
    val channel: String?,
    val channelId: String?,
    val duration: Double?,
    val thumb: String?,
    val live: Boolean,
    /** общий HLS-список YouTube (hls_variant): все качества и языки звука */
    val hls: String?,
    /** «только звук», если HLS нет: m4a */
    val audio: String?,
    /** совсем запасной вариант: 360p со звуком одним файлом */
    val progressive: String?,
    val heights: List<Int>,
    val headers: Map<String, String>,
    val chapters: List<Chapter>,
    /** списки видео и звука из того же HLS (адреса — как в общем списке): качаются заранее, сразу все */
    val lists: List<HlsList> = emptyList(),
    /** автоматические субтитры YouTube (распознанные и автоперевод); загруженные автором идут в самом HLS */
    val autoCaptions: List<Caption> = emptyList(),
    /** категория YouTube (Comedy, News & Politics…) — подборки учатся по ней */
    val category: String? = null,
    /** раскадровка — кадры для перемотки (листы rows×cols кадров w×h, каждый лист — dur с) */
    val storyboard: Storyboard? = null,
    /** «самые пересматриваемые моменты»: 0…1 по равным отрезкам ролика (обычно 100) */
    val heatmap: List<Float> = emptyList(),
    /** прямые файлы H.264 и AAC — для телевизора (трансляция) */
    val direct: List<DirectFile> = emptyList(),
    /** прямые файлы WebM: VP9 до 4K и Opus — для телевизоров с DLNA */
    val webm: List<DirectFile> = emptyList(),
    val at: Long = System.currentTimeMillis(),
)

@Serializable
data class Storyboard(val w: Int, val h: Int, val rows: Int, val cols: Int, val sheets: List<Pair<String, Double>>) {
    /** лист и место кадра для момента t (с): (адрес, ряд, колонка) */
    fun at(t: Double): Triple<String, Int, Int>? {
        if (sheets.isEmpty()) return null
        var start = 0.0
        for ((url, dur) in sheets) {
            if (t < start + dur || url == sheets.last().first) {
                val per = dur / (rows * cols)
                val k = ((t - start) / per).toInt().coerceIn(0, rows * cols - 1)
                return Triple(url, k / cols, k % cols)
            }
            start += dur
        }
        return null
    }
}

@Serializable
data class Caption(val lang: String, val name: String, val url: String, val translated: Boolean)

data class PlaylistItem(val id: String, val title: String, val thumb: String?, val count: String?)
data class ChannelItem(val id: String, val title: String, val avatar: String?, val subs: String?)
data class SaveTarget(val playlistId: String, val title: String, val contains: Boolean, val privacy: String?)

@Serializable
data class HlsList(val url: String, val height: Int, val audioGroup: String?, val lang: String?, val original: Boolean)

@Serializable
data class Chapter(val start: Double, val title: String)

/** Комментарий: автор, текст, «Нравится», ответы. */
data class Comment(
    val id: String,
    val author: String,
    val authorId: String? = null,
    val text: String,
    val likes: String? = null,
    val ago: String? = null,
    val avatar: String? = null,
    val pinned: Boolean = false,
    val byCreator: Boolean = false,
    val hearted: Boolean = false,
    val replyCount: Int = 0,
    val repliesToken: String? = null,
    val likeAction: String? = null,
    val unlikeAction: String? = null,
    val liked: Boolean = false,
    val replyParams: String? = null,
    val mine: Boolean = false,
    /** тот самый, на который вела ссылка или уведомление */
    val linked: Boolean = false,
)

data class CommentPage(
    val items: List<Comment>,
    val next: String?,
    val createParams: String? = null,
    /** ветка → ответ внутри неё, на который вела ссылка */
    val linkedReplies: Map<String, Comment> = emptyMap(),
)

/** Страница ролика (InnerTube next): то, что под видео. */
data class VideoPage(
    val id: String,
    val title: String,
    val views: String?,
    val date: String?,
    val description: String?,
    val channel: String?,
    val channelId: String?,
    val channelAvatar: String?,
    val subscribers: String?,
    val likes: String?,
    val likeStatus: String?,
    val subscribed: Boolean?,
    val related: List<Track>,
    val autoplay: String?,
    val commentsToken: String?,
    val commentsCount: String?,
    val sortTokens: List<Pair<String, String>>,
    val live: Boolean,
)

data class ChannelPage(
    val id: String,
    val title: String,
    val avatar: String?,
    val handle: String?,
    val subscribers: String?,
    val videosCount: String?,
    val description: String?,
    val subscribed: Boolean?,
    val videos: List<Track>,
    val next: String?,
)

/** chips — темы YouTube над лентой «Главной» (название, ключ продолжения) */
data class Page(val items: List<Track>, val next: String?, val chips: List<Pair<String, String>> = emptyList(), val channel: ChannelItem? = null)

/** запись канала (вкладка «Записи», бывшее «Сообщество»): текст, картинки, опрос, ролик */
data class Post(
    val id: String, val author: String?, val avatar: String?, val text: String, val images: List<String>,
    val poll: List<PollChoice>, val pollVotes: String?, val video: Track?, val published: String?, val likes: String?,
)
/** вариант опроса; action — голос (только со входом), selected — уже выбран */
data class PollChoice(val text: String, val action: String?, val selected: Boolean, val pct: String?)

@Serializable
data class AccountInfo(val name: String?, val handle: String?, val avatar: String?)

/** элемент конечной заставки: место в кадре (доли), когда показывать (мс), что открывает */
data class EndItem(
    val style: String, val left: Float, val top: Float, val width: Float, val aspect: Float, val startMs: Long, val endMs: Long,
    val title: String?, val meta: String?, val image: String?, val videoId: String?, val playlistId: String?, val channelId: String?,
)
/** подсказка (карточка): надпись-тизер в своё время, по касанию — ролик, плейлист или канал */
data class CardItem(val teaser: String, val startMs: Long, val endMs: Long, val teaserMs: Long, val title: String?, val image: String?, val videoId: String?, val playlistId: String?, val channelId: String?)
/** заставка и подсказки ролика (из ответа плеера сайта; yt-dlp их не даёт) */
data class Extras(val id: String, val end: List<EndItem>, val cards: List<CardItem>)
