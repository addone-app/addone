package com.hubme.player.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Слова YouTube на всех языках приложения — на настоящих строках из его ответов (2026-12-27). */
class WordsTest {
    private class Real(val ages: List<String>, val views: List<String>, val counts: List<String>, val channel: List<String>)
    private val real = mapOf(
        "en" to Real(listOf("26 minutes ago", "Streamed 1 hour ago", "Streamed 59 minutes ago", "1 hour ago", "Streamed 1 day ago", "21 hours ago", "1 day ago", "Streamed 22 hours ago", "5 days ago", "2 weeks ago", "1 month ago", "4 months ago", "14 years ago", "1 year ago", "1h ago", "1d ago", "9mo ago", "3w ago", "Streamed 4mo ago", "57\u00a0min ago", "Streamed 3h ago", "Streamed 48\u00a0min ago", "2y ago"),
            listOf("102,518,755 views", "119 watching", "1 view", "6,185,205,762 views", "169 views", "946K views", "3.4K watching", "102M views", "1 view", "119 watching", "6.1B views"),
            listOf("31K", "2.2M"), listOf("1.26M subscribers", "1.5K videos")),
        "ru" to Real(listOf("12 минут назад", "Трансляция закончилась 1 час назад", "42 минуты назад", "Трансляция закончилась 59 минут назад", "Трансляция закончилась 1 день назад", "Трансляция закончилась 16 часов назад", "21 час назад", "20 часов назад", "1 день назад", "2 дня назад", "5 дней назад", "3 недели назад", "8 месяцев назад", "1 месяц назад", "3 месяца назад", "13 лет назад", "Трансляция закончилась 1 месяц назад", "2 года назад", "1 год назад", "6 дн. назад", "1 ч назад", "Трансляция закончилась 22 мин. назад", "Трансляция закончилась 1 ч назад", "57 мин. назад", "2 мес. назад", "2 нед. назад", "Трансляция закончилась 1 мес. назад", "1 г. назад"),
            listOf("176\u00a0985 просмотров", "52\u00a0574 просмотра", "767\u00a0зрителей", "433\u00a0741 просмотр", "3\u00a0603\u00a0зрителя", "6\u00a0185\u00a0205\u00a0762 просмотра", "16 просмотров", "52\u00a0тыс. просмотров", "Зрителей: 4", "153 просмотра", "12\u00a0млн просмотров", "131 просмотр", "Зрителей: 3,6\u00a0тыс.", "1,7\u00a0млрд просмотров"),
            listOf("2\u00a0млн", "85\u00a0тыс."), listOf("1,26\u00a0млн подписчиков", "1,5\u00a0тыс. видео")),
        "uk" to Real(listOf("15 хвилин тому", "Трансляція відбулася 1 годину тому", "Трансляція відбулася 59 хвилин тому", "23 хвилини тому", "Трансляція відбулася 1 день тому", "20 годин тому", "21 годину тому", "22 години тому", "1 день тому", "2 дні тому", "5 днів тому", "3 тижні тому", "11 місяців тому", "1 місяць тому", "3 місяці тому", "14 років тому", "1 рік тому", "2 роки тому", "1 год тому", "1 дн. тому", "2 міс. тому", "Трансляція відбулася 22 хв тому", "Трансляція відбулася 3 год тому", "58 хв тому", "2 тиж. тому", "1 р. тому", "Трансляція відбулася 4 дн. тому"),
            listOf("1\u00a0612\u00a0959 переглядів", "369\u00a0793 перегляди", "433\u00a0741 перегляд", "3\u00a0603 глядачі", "40 глядачів", "6\u00a0185\u00a0205\u00a0762 перегляди", "58 переглядів", "369\u00a0тис. переглядів", "52 перегляди", "831 перегляд", "10\u00a0млн переглядів", "Дивляться: 3,6\u00a0тис.", "Дивляться: 40", "1,7\u00a0млрд переглядів"),
            listOf("31\u00a0тис.", "1,6\u00a0млн"), listOf("1,26\u00a0млн підписників", "1,5\u00a0тис. відео")),
        "kk" to Real(listOf("15 минут бұрын", "Көрсетілген уақыты: 1 сағат бұрын", "Көрсетілген уақыты: 59 минут бұрын", "5 сағат бұрын", "5 күн бұрын", "Көрсетілген уақыты: 1 күн бұрын", "3 апта бұрын", "2 ай бұрын", "2 жыл бұрын", "9 сағ. бұрын", "1 күн бұрын", "5 ж. бұрын", "1 ай бұрын", "Көрсетілген уақыты: 22 мин. бұрын", "2 ап. бұрын", "Көрсетілген уақыты: 1 сағ. бұрын", "Көрсетілген уақыты: 1 күн бұрын", "43 мин. бұрын", "Көрсетілген уақыты: 4 ап. бұрын"),
            listOf("1\u00a0161\u00a0780 рет көрілді", "4 қарауда", "6\u00a0185\u00a0205\u00a0762 рет көрілді", "52 рет көрілді", "85\u00a0мың рет көрілді", "4 көруде", "433\u00a0м. рет көрілді", "1,1\u00a0млн рет көрілді", "1,5\u00a0мың көруде", "1,7\u00a0млрд рет көрілді"),
            listOf("234\u00a0м.", "2,8\u00a0мың", "2\u00a0млн"), listOf("1,26\u00a0млн жазылушы", "1,5\u00a0мың бейне")),
        "uz" to Real(listOf("15 daqiqa oldin", "Translatsiya 1 soat oldin tugagan", "Translatsiya 59 daqiqa oldin tugagan", "1 soat oldin", "2 kun oldin", "Translatsiya 1 kun oldin tugagan", "3 hafta oldin", "2 oy oldin", "3 yil oldin", "6 soat oldin", "5 kun oldin", "Translatsiya 22 daqiqa oldin tugagan", "Translatsiya 1 soat oldin tugagan", "1 yil oldin", "43 daqiqa oldin", "Translatsiya 1 kun oldin tugagan", "2 oy oldin", "2 hafta oldin"),
            listOf("52\u00a0574 marta", "3\u00a0603 tomoshabin", "6\u00a0185\u00a0205\u00a0762 marta", "52 marta", "52\u00a0ming marta", "287\u00a0mln marta", "3,6\u00a0ming tomoshabin", "4 tomoshabin", "6,1\u00a0mlrd marta"),
            listOf("53\u00a0ming", "28\u00a0mln"), listOf("1,26\u00a0mln obunachi", "1,5\u00a0ming ta video")),
        "de" to Real(listOf("vor 15 Minuten", "vor 1 Stunde gestreamt", "vor 59 Minuten gestreamt", "vor 1 Stunde", "vor 1 Tag gestreamt", "vor 15 Stunden", "vor 1 Tag", "vor 2 Tagen", "vor 3 Wochen", "vor 2 Monaten", "vor 1 Monat", "vor 10 Jahren", "vor 1 Jahr", "vor 9 Std.", "vor 1 Monat", "vor 5\u00a0Monaten", "vor 1 Tag", "vor 5 Tagen", "vor 5 Jahren", "vor 1 Jahr", "vor 23 Min. gestreamt", "vor 1 Std. gestreamt", "vor 48 Min.", "vor 4 Wochen", "vor 4 Tagen gestreamt"),
            listOf("16.302.097 Aufrufe", "464\u00a0Zuschauer", "6.185.205.762 Aufrufe", "614.568 Aufrufe", "464\u00a0aktive Zuschauer", "16\u00a0Mio. Aufrufe", "6,1\u00a0Mrd. Aufrufe"),
            listOf("6,3\u00a0Mio."), listOf("1,26\u00a0Mio. Abonnenten", "1599 Videos")),
        "es" to Real(listOf("Emitido hace 1 hora", "hace 49 minutos", "Emitido hace 59 minutos", "Emitido hace 2 horas", "hace 1 hora", "hace 1 día", "hace 23 horas", "Emitido hace 1 día", "hace 2 días", "hace 3 semanas", "hace 2 meses", "hace 1 mes", "hace 14 años", "hace 1 año", "hace 1 h", "hace 1 d", "hace 3 m", "hace 2 sem.", "Emitido hace 3 h", "Emitido hace 49 min", "hace 58 min", "hace 1 a", "Emitido hace 1 m"),
            listOf("52.574 visualizaciones", "10.449 usuarios", "1 visualización", "6.185.205.762 visualizaciones", "52\u00a0K visualizaciones", "6 visualizaciones", "119 usuarios", "102\u00a0M de visualizaciones", "1 visualización", "10\u00a0K usuarios"),
            listOf("31\u00a0K", "1,3\u00a0M"), listOf("1,26\u00a0M de suscriptores", "1,5\u00a0K vídeos")),
        "fr" to Real(listOf("Diffusé il y a 1 heure", "il y a 53 minutes", "Diffusé il y a 59 minutes", "il y a 1 heure", "il y a 14 heures", "Diffusé il y a 1 jour", "Diffusé il y a 17 heures", "il y a 2 jours", "il y a 1 jour", "il y a 2 semaines", "il y a 4 mois", "il y a 14 ans", "il y a 1 an", "il y a 9\u00a0h", "il y a 4\u00a0j", "Diffusé il y a 1\u00a0j", "Diffusé il y a 49\u00a0min", "Diffusé il y a 2\u00a0h", "il y a 58\u00a0min", "il y a 1 m.", "il y a 2 sem.", "il y a 1 a", "Diffusé il y a 1 m."),
            listOf("2\u202f862\u202f043\u00a0vues", "1\u202f563\u00a0utilisateurs regardent la vidéo", "6\u202f185\u202f205\u202f762\u00a0vues", "176\u00a0k\u00a0vues", "52\u00a0vues", "119\u00a0spectateurs", "2,8\u00a0M de vues", "1,5\u00a0k\u00a0spectateurs", "6,1\u00a0Md de vues"),
            listOf("234\u00a0k", "1,7\u00a0M"), listOf("1,26\u00a0M d’abonnés", "1,5\u00a0k\u00a0vidéos")),
        "it" to Real(listOf("15 minuti fa", "Trasmesso in streaming 1 ora fa", "Trasmesso in streaming 59 minuti fa", "Trasmesso in streaming 2 ore fa", "1 ora fa", "10 ore fa", "Trasmesso in streaming 1 giorno fa", "1 giorno fa", "2 giorni fa", "3 settimane fa", "1 mese fa", "3 mesi fa", "9 anni fa", "1 anno fa", "9 h fa", "3 gg fa", "1 g fa", "Trasmesso in streaming 22 min fa", "Trasmesso in streaming 3 h fa", "2 mesi fa", "43 min fa", "1 mese fa", "2 sett. fa", "3 anni fa", "1 anno fa", "Trasmesso in streaming 4 gg fa", "Trasmesso in streaming 4 sett. fa"),
            listOf("32.830.908 visualizzazioni", "114 spettatori", "6.185.205.762 visualizzazioni", "52 visualizzazioni", "673K visualizzazioni", "32\u00a0Mln di visualizzazioni", "1,5K spettatori", "114 spettatori", "6,1\u00a0Mld visualizzazioni"),
            listOf("234K", "2\u00a0Mln", "1\u00a0Mld"), listOf("1,26\u00a0Mln di iscritti", "1,5K video")),
        "pl" to Real(listOf("Transmisja odbyła się 1 godzinę temu", "26 minut temu", "Transmisja odbyła się 59 minut temu", "24 minuty temu", "Transmisja odbyła się 1 dzień temu", "1 dzień temu", "12 godzin temu", "4 godziny temu", "5 dni temu", "3 tygodnie temu", "11 miesięcy temu", "1 miesiąc temu", "2 miesiące temu", "13 lat temu", "2 lata temu", "1 dzień temu", "1 godz. temu", "3 dni temu", "3 mies. temu", "3 tyg. temu", "Transmisja odbyła się 1 godz. temu", "Transmisja odbyła się 49 min temu", "43 min temu", "4 lata temu", "1 rok temu", "Transmisja odbyła się 4 dni temu"),
            listOf("433\u00a0741 wyświetleń", "41\u00a0389\u00a0743 wyświetlenia", "40 osób ogląda", "1 wyświetlenie", "Brak wyświetleń", "3603 osoby oglądają", "6\u00a0185\u00a0205\u00a0762 wyświetlenia", "433\u00a0tys. wyświetleń", "208 wyświetleń", "153 wyświetlenia", "40 oglądających", "41\u00a0mln wyświetleń", "1 wyświetlenie", "Brak wyświetleń", "3,6\u00a0tys. oglądających", "6,1\u00a0mld wyświetleń"),
            listOf("85\u00a0tys.", "1,3\u00a0mln"), listOf("1,26\u00a0mln\u00a0subskrybentów", "1,5\u00a0tys. filmów")),
        "pt" to Real(listOf("Transmitido há 1 hora", "há 15 minutos", "Transmitido há 30 minutos", "há 1 hora", "há 12 horas", "há 1 dia", "Transmitido há 1 dia", "há 3 dias", "há 2 semanas", "há 3 meses", "há 1 mês", "há 14 anos", "há 1 ano", "há 1 dia", "há 6 dias", "há 8 h", "Transmitido há 22 min.", "Transmitido há 1 h", "há 58 min.", "há 5 meses", "há 1 mês", "há 2 anos", "há 4 sem.", "Transmitido há 4 sem.", "Transmitido há 4 dias", "Transmitido há 1 dia"),
            listOf("176.985 visualizações", "767 assistindo", "6.185.205.762 visualizações", "176\u00a0mil visualizações", "32 visualizações", "54\u00a0mi de visualizações", "3,6\u00a0mil assistindo", "767 assistindo", "6,1\u00a0bi de visualizações"),
            listOf("85\u00a0mil", "2\u00a0mi"), listOf("1,26\u00a0mi de inscritos", "1,5\u00a0mil vídeos")),
        "tr" to Real(listOf("26 dakika önce", "14 saat önce yayınlandı", "59 dakika önce yayınlandı", "10 saat önce", "1 gün önce yayınlandı", "5 gün önce", "3 hafta önce", "8 ay önce", "14 yıl önce", "1 ay önce yayınlandı", "3 gün önce", "5 sa. önce", "5 sa. önce yayınlandı", "48 dk. önce", "2 dk. önce yayınlandı", "4 ay önce", "7 yıl önce", "3 hf. önce", "5 gün önce yayınlandı"),
            listOf("102.518.755 görüntüleme", "3.603 kişi izliyor", "6.185.205.762 görüntüleme", "93 görüntüleme", "433\u00a0B görüntüleme", "102\u00a0Mn görüntüleme", "3,6\u00a0B kullanıcı izliyor", "767 kullanıcı izliyor", "1,7\u00a0Mr görüntüleme"),
            listOf("3,6\u00a0Mn", "215\u00a0B"), listOf("1,26\u00a0Mn abone", "1,5\u00a0B video")),
        "id" to Real(listOf("Streaming 1 jam yang lalu", "15 menit yang lalu", "Streaming 59 menit yang lalu", "12 jam yang lalu", "Streaming 1 hari yang lalu", "1 hari yang lalu", "2 minggu yang lalu", "3 bulan yang lalu", "14 tahun yang lalu", "Streaming 1 bulan yang lalu", "8 jam lalu", "1 h lalu", "Streaming 22 mnt lalu", "Streaming 3 jam lalu", "48 mnt lalu", "2 bln lalu", "3 mgg lalu", "Streaming 4 h lalu", "3 thn lalu"),
            listOf("673.583 x ditonton", "4 menonton", "6.185.205.762 x ditonton", "673\u00a0rb x ditonton", "713 x ditonton", "1,1\u00a0jt x ditonton", "1,1\u00a0rb sedang menonton", "4 sedang menonton", "6,1\u00a0M x ditonton"),
            listOf("436\u00a0rb", "2\u00a0jt"), listOf("1,26\u00a0jt subscriber", "1,5\u00a0rb video")),
        "vi" to Real(listOf("15 phút trước", "Phát trực tiếp 1 giờ trước", "Phát trực tiếp 59 phút trước", "1 giờ trước", "Phát trực tiếp 1 ngày trước", "1 ngày trước", "2 tuần trước", "3 tháng trước", "4 năm trước", "1 ngày trước", "9 giờ trước", "Phát trực tiếp 22 phút trước", "Phát trực tiếp 3 giờ trước", "48 phút trước", "3 tuần trước", "3 năm trước", "1 tháng trước"),
            listOf("16.812.869 lượt xem", "3.603 người đang xem", "6.185.205.762 lượt xem", "208 lượt xem", "673\u00a0N lượt xem", "16\u00a0Tr lượt xem", "3,6\u00a0N người đang xem", "4 người đang xem", "1,7\u00a0T lượt xem"),
            listOf("85\u00a0N", "3,6\u00a0Tr", "1\u00a0T"), listOf("1,26\u00a0Tr người đăng ký", "1,5\u00a0N video")),
        "hi" to Real(listOf("12 घंटे पहले स्ट्रीम किया गया", "15 मिनट पहले", "59 मिनट पहले स्ट्रीम किया गया", "1 घंटे पहले", "5 दिन पहले", "1 दिन पहले स्ट्रीम किया गया", "3 सप्ताह पहले", "4 माह पहले", "14 वर्ष पहले", "23 घं॰ पहले स्ट्रीम किया गया", "1 दिन पहले", "20 घं॰ पहले", "22 मि॰ पहले स्ट्रीम किया गया", "3 सप्ताह पहले", "1 माह पहले", "2 वर्ष पहले", "43 मि॰ पहले"),
            listOf("85,71,14,306 व्यू", "75 देख रहे हैं", "6,18,52,05,762 व्यू", "85\u00a0हज़ार व्यू", "52 व्यू", "6.1\u00a0लाख व्यू", "85\u00a0क॰ व्यू", "दर्शकों की संख्या: 1.1\u00a0हज़ार", "दर्शकों की संख्या: 75", "6.1\u00a0अ॰ व्यू"),
            listOf("9.7\u00a0हज़ार", "23\u00a0लाख", "2.8\u00a0क॰", "1\u00a0अ॰"), listOf("1.5\u00a0हज़ार वीडियो", "12.6\u00a0लाख सदस्य")),
        "ja" to Real(listOf("15 分前", "1 時間前 に配信済み", "59 分前 に配信済み", "15 時間前", "1 日前 に配信済み", "1 日前", "2 週間前", "2 か月前", "14 年前", "1 日前", "9 時間前", "22 分前 に配信済み", "3 時間前 に配信済み", "58 分前", "6 か月前", "3 年前", "2 週間前", "4 週間前 に配信済み", "1 か月前 に配信済み"),
            listOf("105,809,470回視聴", "4 人が視聴中", "6,185,205,762回視聴", "428回視聴", "17万回視聴", "4 人が視聴中", "1.2万 人が視聴中", "1億回視聴"),
            listOf("8.5万", "3.7億"), listOf("1599 本の動画", "チャンネル登録者数 126万人")),
        "ko" to Real(listOf("스트리밍 시간: 59분 전", "스트리밍 시간: 2시간 전", "15분 전", "4시간 전", "스트리밍 시간: 1일 전", "2일 전", "3주 전", "8개월 전", "1년 전", "1일 전", "스트리밍 시간: 22분 전", "1시간 전", "17분 전", "스트리밍 시간: 7시간 전", "스트리밍 시간: 1일 전", "1년 전", "5개월 전", "3주 전", "스트리밍 시간: 1개월 전"),
            listOf("조회수 1,785,720회", "3,603명 시청 중", "조회수 6,185,205,762회", "조회수 178만회", "조회수 1회", "조회수 1.4천회", "3.6천명 시청 중", "4명 시청 중", "1.2만명 시청 중", "조회수 1억회"),
            listOf("8.5만", "2.5천", "3.1억"), listOf("구독자 126만명", "동영상 1.5천개")),
    )
    @After fun back() = Lang.use("ru", emptyMap())

    @Test fun everyLanguageIsKnown() = assertEquals(Lang.ALL.map { it.first }.toSet(), real.keys)
    @Test fun ages() = real.forEach { (l, r) ->
        Lang.use(l, emptyMap())
        r.ages.forEach { s -> assertTrue("$l: не давность «$s»", Words.ago(s)); assertTrue("$l: сколько часов «$s»", Words.hours(s) != null); assertTrue("$l: это не просмотры «$s»", !Words.views(s) && !Words.watching(s)) }
    }
    @Test fun views() = real.forEach { (l, r) ->
        Lang.use(l, emptyMap())
        r.views.filter { it.any(Char::isDigit) }.forEach { s -> assertTrue("$l: не просмотры «$s»", Words.views(s) || Words.watching(s)); assertTrue("$l: это не давность «$s»", !Words.ago(s)) }
        r.counts.forEach { s -> assertTrue("$l: «$s» — просто число", !Words.ago(s) && !Words.views(s)) }
        assertEquals("$l: ${r.channel}", 1, r.channel.count { Words.subs(it) }); assertEquals("$l: ${r.channel}", 1, r.channel.count { Words.videos(it) && !Words.subs(it) })
    }
    /** имя канала похоже на просмотры или давность — всё равно канал */
    @Test fun channelIsNotViews() {
        fun lockup(vararg rows: List<String>) = kotlinx.serialization.json.Json.parseToJsonElement("""{"contentType":"LOCKUP_CONTENT_TYPE_VIDEO","contentId":"aaaaaaaaaaa","metadata":{"lockupMetadataViewModel":{"title":{"content":"T"},"metadata":{"contentMetadataViewModel":{"metadataRows":[${
            rows.joinToString(",") { r -> "{\"metadataParts\":[" + r.joinToString(",") { "{\"text\":{\"content\":\"$it\"},\"leadingIcon\":{\"name\":\"${if (it.endsWith("mln")) "PLAY_ARROW" else ""}\"}}" } + "]}" }}]}}}}}""") as kotlinx.serialization.json.JsonObject
        Lang.use("uz", emptyMap())
        for (ch in listOf("AnimalsReview", "3 kun oldin", "Views 24", "100 views")) fromLockup(lockup(listOf(ch), listOf("37\u00a0mln", "11 yil oldin")))!!.let { assertEquals(ch, it.channel); assertEquals("11 yil oldin", it.published); assertTrue(it.views!!, it.views!!.contains("37")) }
        fromLockup(lockup(listOf("37\u00a0mln", "11 yil oldin")))!!.let { assertEquals(null, it.channel); assertEquals("11 yil oldin", it.published) }
    }
    /** одинаковые сокращения значат разное */
    @Test fun traps() {
        fun h(l: String, s: String) = Lang.use(l, emptyMap()).let { Words.hours(s) }
        assertEquals(1f, h("uk", "1 год тому")); assertEquals(24f * 365, h("uk", "1 р. тому")); assertEquals(24f * 365, h("ru", "1 г. назад")); assertEquals(24f * 365 * 9, h("ru", "9 л. назад"))
        assertEquals(24f, h("id", "1 h lalu")); assertEquals(8f, h("id", "8 jam lalu")); assertEquals(24f * 90, h("es", "hace 3 m")); assertEquals(49f / 60, h("es", "Emitido hace 49 min")!!, .001f)
        assertEquals(24f * 30, h("fr", "il y a 1 m.")); assertEquals(24f * 30, h("kk", "1 ай бұрын")); assertEquals(24f * 180, h("ja", "6 か月前")); assertEquals(22f / 60, h("ja", "22 分前 に配信済み")!!, .001f)
        assertEquals(24f * 150, h("ko", "5개월 전")); assertEquals(24f, h("ko", "스트리밍 시간: 1일 전")); assertEquals(5f, h("de", "5 hours ago")); assertEquals(null, h("en", "5 Minute Crafts".substring(2)))
    }
    @Test fun numbers() {
        fun n(l: String, x: Long) = Lang.use(l, emptyMap()).let { Fmt.short(x) }
        assertEquals("1,2\u00a0млн", n("ru", 1_200_000)); assertEquals("1.2M", n("en", 1_200_000)); assertEquals("615\u00a0Tsd.", n("de", 614_568)); assertEquals("120万", n("ja", 1_200_000))
        assertEquals("1.4천", n("ko", 1_400)); assertEquals("179만", n("ko", 1_785_720)); assertEquals("6.1\u00a0लाख", n("hi", 614_568)); assertEquals("999", n("tr", 999)); assertEquals("1,2\u00a0B", n("tr", 1_200))
    }
    @Test fun pluralForms() {
        fun p(l: String, forms: String, n: Long) = Lang.use(l, mapOf("ролик|ролика|роликов" to forms)).let { Fmt.plural(n, "ролик", "ролика", "роликов") }
        assertEquals("film", p("pl", "film|filmy|filmów", 1)); assertEquals("filmów", p("pl", "film|filmy|filmów", 21)); assertEquals("filmy", p("pl", "film|filmy|filmów", 22)); assertEquals("filmów", p("pl", "film|filmy|filmów", 12))
        assertEquals("відео", p("uk", "відео|ролики|роликів", 21)); assertEquals("動画", p("ja", "動画", 5)); assertEquals("vidéo", p("fr", "vidéo|vidéos", 0)); assertEquals("videos", p("en", "video|videos", 0))
    }
}
