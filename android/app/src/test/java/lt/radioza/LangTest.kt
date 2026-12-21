package lt.radioza

import lt.radioza.catalog.Countries
import lt.radioza.catalog.Country
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class LangTest {
    @After
    fun reset() = Lang.use("")

    @Test
    fun pluralsAndTexts() {
        Lang.use("lt")
        assertEquals("Groti", Lang.t("Groti", "Play"))
        assertEquals(listOf("1 stotis", "3 stotys", "12 stočių", "21 stotis", "0 stočių"), listOf(1, 3, 12, 21, 0).map { Lang.stations(it) })
        Lang.use("en")
        assertEquals("Play", Lang.t("Groti", "Play"))
        assertEquals(listOf("1 station", "3 stations", "12 stations", "21 stations"), listOf(1, 3, 12, 21).map { Lang.stations(it) })
        assertEquals("en", Lang.code)
    }

    @Test
    fun countryNamesFollowLanguageSearchBoth() {
        val all = listOf(Country("DE", 10), Country("LT", 5))
        Lang.use("lt")
        assertEquals("Vokietija", Countries.name("DE"))
        assertEquals("Šalis nenurodyta", Countries.name(Countries.NO_COUNTRY))
        assertEquals(listOf("DE"), Countries.match(all, "germany").map { it.code })
        Lang.use("en")
        assertEquals("Germany", Countries.name("DE"))
        assertEquals("No country", Countries.name(""))
        // Paieška – abiem kalbomis, nepriklausomai nuo programos kalbos.
        assertEquals(listOf("DE"), Countries.match(all, "vokietija").map { it.code })
        assertEquals(listOf("LT"), Countries.match(all, "lithuania").map { it.code })
    }
}
