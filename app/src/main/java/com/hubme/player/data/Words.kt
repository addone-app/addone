package com.hubme.player.data

/**
 * Слова самого YouTube: просмотры, зрители, подписчики и давность он пишет на языке приложения, готовых чисел не даёт.
 * Собрано с настоящих ответов на каждом языке (2026-12-27), вместе с сокращениями: «9 л. назад», «il y a 2 j», «7 bln lalu».
 * У каждого языка своё: «1 год тому» по-украински — час, «1 h lalu» по-индонезийски — день, «hace 3 m» по-испански — месяц.
 */
internal class Words(views: String, watching: String, subs: String, videos: String, ago: String, units: String) {
    private val views = rx(views); private val watching = rx(watching); private val subs = rx(subs); private val videos = rx(videos); private val ago = rx(ago)
    private val units = units.split(';').map(::rx).zip(HOURS)
    private fun rx(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    companion object {
        private val HOURS = listOf(24f * 365, 24f * 30, 24f * 7, 24f, 1f, 1f / 60, 1f / 3600)
        private val NUM = Regex("(\\d+)[\\s\u00a0\u202f]*([\\p{L}\\p{M}\u0970]+)")
        private val ALL = mapOf(
            "en" to Words("\\bviews?\\b", "\\bwatching\\b", "\\bsubscribers?\\b", "\\bvideos?\\b", "\\bago\\b|streamed|premiere", "y|years?;mo|months?;w|weeks?;d|days?;h|hours?;m|min|minutes?;s|sec|seconds?"),
            "ru" to Words("просмотр", "зрител", "подписч", "видео", "назад|трансляция|премьера", "г|л|год|года|лет;мес.*;нед.*;дн.*|день|дня;ч|час.*;мин.*;с|сек.*"),
            "uk" to Words("перегляд", "дивляться|глядач", "підписник", "відео", "тому|трансляц|прем.єр", "р|рік|рок.*;міс.*;тиж.*;дн.*|день;год.*;хв.*;с|сек.*"),
            "kk" to Words("рет көріл", "көруде|қарауда", "жазылушы", "бейне", "бұрын|көрсетілген|премьера", "ж|жыл;ай;ап.*;күн;сағ.*;мин.*;с|сек.*"),
            "uz" to Words("\\bmarta\\b", "tomoshabin", "obunachi", "video", "oldin|translatsiya|premyera", "yil;oy;hafta;kun;soat;daqiqa;soniya|sekund"),
            "de" to Words("aufruf", "zuschauer", "abonnent", "video", "^vor\\b|gestreamt|premiere", "jahr.*;mon.*;wo.*;tag.*;std|stunde.*;min.*;sek.*"),
            "es" to Words("visualizaci", "usuarios|espectador", "suscriptor", "v[ií]deo", "\\bhace\\b|emitido|estren", "a|años?;m|mes|meses;sem.*;d|días?;h|horas?;min.*;s|seg.*"),
            "fr" to Words("\\bvues?\\b", "spectateur|regardent", "abonné", "vidéo", "il y a|diffusé|première", "a|ans?;m|mois;sem.*;j|jours?;h|heures?;min.*;s|sec.*"),
            "it" to Words("visualizzazion", "spettator", "iscritt", "video", "\\bfa$|trasmesso|première|anteprima", "ann[oi];mes[ei];sett.*;g|gg|giorn[oi];h|or[ae];min.*;s|sec.*"),
            "pl" to Words("wyświetle", "ogląda", "subskryb", "film", "temu|transmisja|premiera", "r|l|rok|lata?;mies.*;tyg.*;dzień|dni;godz.*;min.*;s|sek.*"),
            "pt" to Words("visualizaç", "assistindo", "inscrito", "v[ií]deo", "(?<!\\p{L})há(?!\\p{L})|transmitido|estrei?a|estreou", "anos?;mês|meses;sem.*;dias?;h|horas?;min.*;s|seg.*"),
            "tr" to Words("görüntüleme", "izliyor", "abone", "video", "önce|yayınlandı|prömiyer", "yıl;ay;hf|hafta;gün;sa|saat;dk|dakika;sn|saniye"),
            "id" to Words("x ditonton", "menonton", "subscriber", "video", "lalu|streaming|tayang", "thn|tahun;bln|bulan;mgg|minggu;h|hari;jam;mnt|menit;dtk|detik"),
            "vi" to Words("lượt xem", "đang xem", "đăng ký", "video", "trước|phát trực tiếp|công chiếu", "năm;tháng;tuần;ngày;giờ;phút;giây"),
            "hi" to Words("व्यू", "दर्शक|देख रहे", "सदस्य", "वीडियो", "पहले|स्ट्रीम|प्रीमियर", "वर्ष.*|साल.*;माह|महीन.*;सप्ताह|हफ़्त.*;दिन.*;घं.*;मि.*;से.*"),
            "ja" to Words("回視聴", "視聴中", "登録者", "動画", "前|配信|プレミア", "年.*;[かカヶケ]月.*;週.*;日.*;時間.*;分.*;秒.*"),
            "ko" to Words("조회수", "시청 중", "구독자", "동영상", "전$|스트리밍|최초 공개", "년.*;개월.*;주.*;일.*;시간.*;분.*;초.*"),
        )
        /** язык приложения, а следом английский: на нём YouTube отвечает, когда перевода у него нет */
        private val now: List<Words> get() = listOfNotNull(ALL[Lang.code], ALL["en"]).distinct()

        fun views(t: String) = now.any { it.views.containsMatchIn(t) }
        fun watching(t: String) = now.any { it.watching.containsMatchIn(t) }
        fun subs(t: String) = now.any { it.subs.containsMatchIn(t) }
        fun videos(t: String) = now.any { it.videos.containsMatchIn(t) }
        fun ago(t: String) = t.any { it.isDigit() } && now.any { it.ago.containsMatchIn(t) }
        /** «3 часа назад» → 3.0; давности нет — null */
        fun hours(t: String): Float? {
            val all = NUM.findAll(t).toList()
            for (w in now) for (m in all) { val u = m.groupValues[2]; w.units.firstOrNull { it.first.matches(u) }?.let { return (m.groupValues[1].toFloatOrNull() ?: return null) * it.second } }
            return null
        }
    }
}
