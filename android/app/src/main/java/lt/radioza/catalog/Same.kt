package lt.radioza.catalog

import org.json.JSONObject

/**
 * Ta pati radija kataloge skirtingais pavadinimais (serveris `/v1/same`, docs/api.md): „# TOP 100 CLUB CHARTS“,
 * „#CLUB RADIO – DEIN DJ @ HOME“… – visos BreakZ.FM.
 * [groups] – uuid pradžia (13 ženklų) → grupė ir vieta joje (0 – geriausias vardas).
 */
class Same(private val groups: Map<String, Pair<Int, Int>> = emptyMap()) {
    val size get() = groups.size

    /** Iš tos pačios radijos įrašų lieka vienas – geriausiu vardu iš esančių sąraše, pirmojo (populiariausio) vietoje. */
    fun collapse(l: List<Station>): List<Station> {
        if (groups.isEmpty()) return l
        val at = HashMap<Int, Int>()
        val out = ArrayList<Station>(l.size)
        for (s in l) {
            val g = groups[short(s.uuid)]
            val i = g?.let { at[it.first] }
            when {
                g == null -> out += s
                i == null -> { at[g.first] = out.size; out += s }
                g.second < groups.getValue(short(out[i].uuid)).second -> out[i] = s
            }
        }
        return out
    }

    companion object {
        private fun short(uuid: String) = uuid.take(13).lowercase()

        /** `/v1/same` atsakymas. */
        fun parse(json: String): Same {
            val a = JSONObject(json).getJSONArray("groups")
            val m = HashMap<String, Pair<Int, Int>>()
            for (n in 0 until a.length()) {
                val g = a.getJSONArray(n)
                for (i in 0 until g.length()) m[g.getString(i)] = n to i
            }
            return Same(m)
        }
    }
}
