package com.hubme.player.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.ZoneId

/** источник канала: адрес автора на YouTube (UC…) или плейлиста (PL…, так лежат старые сериалы); [ru] — только для русских */
@Serializable
data class AirAuthor(val id: String, val name: String, val ru: Boolean = false)

/**
 * Канал телевизора. Список — assets/air.json, общий с aDDone для Mac. [ru] — канал на русском: у тех, кто по-русски не
 * говорит, он спрятан (включается в «Каналах»). [only] и [skip] — что брать и чего не брать по названию. [picks] — отобранное поштучно.
 */
@Serializable
data class AirChannel(
    val key: String, val name: String, val group: String, val mode: AirMode = AirMode.mix, val authors: List<AirAuthor> = emptyList(),
    val logo: String? = null, val icon: String? = null, val own: Boolean = false, val ru: Boolean = false, val festive: Boolean = false,
    val only: String? = null, val skip: String? = null, @kotlinx.serialization.Transient val picks: List<Clip> = emptyList(),
)

object AirList {
    fun parse(json: String): List<AirChannel> {
        val r = J.parseToJsonElement(json) as JsonObject
        fun picks(k: String): List<Clip> = (r[k] as JsonArray).map { e -> val a = e as JsonArray; Clip(a[0].text1(), a[1].text1(), a[2].text1(), a[3].jsonPrimitive.int, top = a.size > 4) }
        val hits = picks("hits"); val ny = picks("newyear") + hits
        return (r["channels"] as JsonArray).map { e ->
            val o = e as JsonObject
            val p = o["picks"]?.text1()
            J.decodeFromJsonElement<AirChannel>(JsonObject(o - "picks")).copy(picks = when (p) { "newyear" -> ny; "hits" -> hits; else -> emptyList() })
        }
    }
    private fun JsonElement.text1() = jsonPrimitive.content

    /** с первого декабря по старый Новый год праздничный канал — первым, сразу после «Моё»; потом — на своём месте в «Ретро» */
    fun order(l: List<AirChannel>, t: Long): List<AirChannel> {
        val d = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
        val feast = d.monthValue == 12 || (d.monthValue == 1 && d.dayOfMonth <= 14)
        return if (feast) l.sortedBy { if (it.key == "mine") 0 else if (it.festive) 1 else 2 } else l
    }

    val GROUPS = listOf("news", "know", "toon", "retro", "show", "music", "sport", "life")
    fun groupName(g: String) = when (g) {
        "news" -> tr("Новости"); "know" -> tr("Познавательное"); "toon" -> tr("Мультфильмы"); "retro" -> tr("Ретро"); "show" -> tr("Кино и юмор")
        "music" -> tr("Музыка"); "sport" -> tr("Спорт"); else -> tr("Увлечения")
    }
    /** имя канала на языке приложения; у телеканалов (National Geographic, MTV…) и русских — своё */
    fun nameOf(c: AirChannel): String = when (c.key) {
        "mine" -> tr("Моё"); "docs" -> tr("Документальное"); "science" -> tr("Наука"); "space" -> tr("Космос"); "build" -> tr("Инженерия")
        "cnretro" -> tr("Cartoon Network Ретро"); "asretro" -> tr("Adult Swim Ретро"); "toon80" -> tr("Мультики 80–90‑х"); "classic" -> tr("Классика анимации"); "clips" -> tr("Клипы 80–90‑х")
        "cinema" -> tr("Кино и трейлеры"); "music" -> tr("Живая музыка"); "calm" -> tr("Спокойное"); "sport" -> tr("Спорт"); "tech" -> tr("Техника"); "cars" -> tr("Авто"); "games" -> tr("Игры"); "food" -> tr("Еда")
        else -> c.name
    }
}
