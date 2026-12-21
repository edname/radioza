package lt.radioza

import lt.radioza.ui.Palette
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    @After
    fun reset() { Theme.use(""); Palette.dark = true }

    @Test
    fun choiceVsSystem() {
        assertTrue(Theme.dark("", systemDark = true))
        assertFalse(Theme.dark("", systemDark = false))
        assertTrue(Theme.dark("dark", systemDark = false))
        assertFalse(Theme.dark("light", systemDark = true))
        Theme.use("bogus")
        assertEquals("", Theme.choice())
        Theme.use("light")
        assertEquals("light", Theme.choice())
    }

    @Test
    fun darkPaletteUnchanged() {
        Palette.dark = true
        assertEquals(0xFF121212.toInt(), Palette.background)
        assertEquals(0xFFFFFFFF.toInt(), Palette.text)
        assertEquals(0xFFA7A7A7.toInt(), Palette.textDim)
        assertEquals(0xFFFF7A45.toInt(), Palette.accentText)
        assertEquals(0xFF282828.toInt(), Palette.sheet)
        assertEquals(0x22FFFFFF, Palette.ripple)
        assertEquals(0x1234, Palette.mood(0x1234)) // tamsioje – viršelio spalva kaip yra
    }

    @Test
    fun lightPalette() {
        Palette.dark = false
        assertEquals(0xFFFFFFFF.toInt(), Palette.background)
        assertEquals(0xFF121212.toInt(), Palette.text)
        assertEquals(0xFF2E2E2E.toInt(), Palette.inverse)
        // pastelinė: juoda → šviesiai pilka, balta lieka balta
        assertEquals(0xFF949494.toInt(), Palette.mood(0xFF000000.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), Palette.mood(0xFFFFFFFF.toInt()))
    }
}
