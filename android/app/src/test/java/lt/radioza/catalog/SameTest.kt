package lt.radioza.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class SameTest {
    private fun st(id: String) = Station(id, "Stotis $id", "https://x.lt/$id", "DE")
    private val same = Same.parse("""{"at":1,"groups":[["breakz","top100","club"],["laut","laut2"]]}""")
    private fun ids(vararg l: String) = same.collapse(l.map(::st)).map { it.uuid }

    @Test fun `geriausias vardas populiariausio vietoje`() =
        assertEquals(listOf("a", "breakz", "b"), ids("a", "top100", "b", "club", "breakz"))

    @Test fun `be geriausio vardo lieka esantis`() = assertEquals(listOf("top100", "laut2"), ids("club", "laut2", "top100"))

    @Test fun `be grupiu niekas nesikeicia`() {
        val l = listOf(st("a"), st("breakz"), st("club"))
        assertEquals(l, Same().collapse(l))
    }
}
