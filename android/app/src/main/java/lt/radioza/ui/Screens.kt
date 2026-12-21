package lt.radioza.ui

import lt.radioza.catalog.Countries
import lt.radioza.catalog.Station

/** Stočių sąrašas ekrane: mėgstamos, šalis, žanras, savas ar viešas grojaraštis. */
internal class StationList(
    val id: String,
    val title: String,
    val cover: String,          // didelis simbolis viršelyje (vėliava, ★, 🔥…)
    val seed: String = id,      // viršelio spalva
    val fetch: () -> List<Station>?,
)

internal sealed class Screen {
    object Home : Screen()
    object Search : Screen()
    class List(val pl: StationList) : Screen()
    /** Klausytojų (vieši) grojaraščiai – visi ir paieška. */
    object Lists : Screen()
    /** Visos šalys – kompaktiškas sąrašas su paieška. */
    object Countries : Screen()
}
