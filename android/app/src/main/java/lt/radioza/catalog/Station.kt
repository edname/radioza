package lt.radioza.catalog

import org.json.JSONArray
import org.json.JSONObject

/** Radijo stotis iš Radio Browser katalogo. [uuid] – pastovus raktas (mėgstamos, grojaraščiai, eilė). */
data class Station(
    val uuid: String,
    val name: String,
    val url: String,
    val country: String,
    val codec: String = "",
    val bitrate: Int = 0,
    val tags: String = "",
    val clicks: Int = 0,
    /** Stoties logotipas (Radio Browser „favicon“) – grotuvo viršelis; dažnai tuščias ar neveikiantis. */
    val favicon: String = "",
    /**
     * Tos pačios stoties srautai (kokybės variantai: MP3 128, AAC 64…), įskaitant numatytąjį – populiariausią
     * (pirmas). Tuščia – tik vienas srautas. Grotuve rodomi kaip pasirenkami „pills“.
     */
    val variants: List<Stream> = emptyList(),
) {
    /** Visi srautai rinkimui (bent vienas – dabartinis). */
    fun streams(): List<Stream> = variants.ifEmpty { listOf(Stream(url, codec, bitrate)) }

    /** Adresai jungimuisi: dabartinis (pasirinktas) pirmas, toliau kiti variantai – jei jis neveikia, bandomas kitas. */
    fun urls(): List<String> = (listOf(url) + variants.map { it.url }).distinct()

    /** Ta pati stotis kitu srautu (uuid, mėgstama – tie patys). */
    fun withStream(v: Stream) = copy(url = v.url, codec = v.codec, bitrate = v.bitrate)

    /** „🇱🇹 Lietuva · MP3 128 kbps · pop, rock“. */
    fun info(): String = listOfNotNull(
        Countries.flag(country).takeIf { country.isNotEmpty() }?.let { "$it ${Countries.name(country)}" },
        quality().ifEmpty { null },
        tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString(", ").ifEmpty { null },
    ).joinToString(" · ")

    /** „MP3 128 kbps“ (be nežinomų dalių). */
    fun quality(): String = listOf(codec, if (bitrate > 0) "$bitrate kbps" else "").filter { it.isNotEmpty() }.joinToString(" ")

    fun toJson(): JSONObject = JSONObject().put("stationuuid", uuid).put("name", name).put("url_resolved", url)
        .put("countrycode", country).put("codec", codec).put("bitrate", bitrate).put("tags", tags).put("clickcount", clicks)
        .put("favicon", favicon)
        .apply { if (variants.isNotEmpty()) put("variants", JSONArray().apply { variants.forEach { put(it.toJson()) } }) }

    companion object {
        fun listToJson(l: List<Station>): String = JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()

        /** Mūsų pačių įrašytas sąrašas (mėgstamos, eilė, grojaraščiai) – be filtrų, tvarka išlaikoma. */
        fun listFromJson(json: String): List<Station> {
            val a = JSONArray(json)
            return (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val uuid = o.optString("stationuuid")
                val url = o.optString("url_resolved")
                if (uuid.isEmpty() || url.isEmpty()) null else Station(uuid, o.optString("name"), url,
                    o.optString("countrycode"), o.optString("codec"), o.optInt("bitrate"), o.optString("tags"), o.optInt("clickcount"),
                    o.optString("favicon"), o.optJSONArray("variants")?.let { v -> (0 until v.length()).mapNotNull { Stream.fromJson(v.optJSONObject(it)) } } ?: emptyList())
            }
        }
    }
}

/** Vienas stoties srautas (kokybės variantas). */
data class Stream(val url: String, val codec: String = "", val bitrate: Int = 0) {
    /** „MP3 128“, „AAC+ 64“, „HLS“… (bitrate 0 – nežinomas). */
    fun label(): String = listOf(codec.ifEmpty { if (url.contains(".m3u8", true)) "HLS" else "?" }, if (bitrate > 0) "$bitrate" else "")
        .filter { it.isNotEmpty() }.joinToString(" ")

    fun toJson(): JSONObject = JSONObject().put("url", url).put("codec", codec).put("bitrate", bitrate)

    companion object {
        fun fromJson(o: JSONObject?): Stream? = o?.optString("url")?.takeIf { it.isNotEmpty() }
            ?.let { Stream(it, o.optString("codec"), o.optInt("bitrate")) }
    }
}

/** Šalis ir jos stočių skaičius kataloge. */
data class Country(val code: String, val count: Int)
