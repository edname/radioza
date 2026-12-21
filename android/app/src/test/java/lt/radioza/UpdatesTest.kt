package lt.radioza

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdatesTest {
    @Test
    fun parsesRelease() {
        val r = Updates.parse("""{"versionCode":18,"versionName":"0.18","url":"https://radioza.lt/android/radioza-0.18.apk","notes":"Naujiena"}""")!!
        assertEquals(18, r.versionCode)
        assertEquals("0.18", r.versionName)
        assertEquals("https://radioza.lt/android/radioza-0.18.apk", r.url)
        assertEquals("Naujiena", r.notes)
    }

    @Test
    fun rejectsBadInput() {
        assertNull(Updates.parse("""{"versionCode":18,"versionName":"0.18","url":"http://x/a.apk"}""")) // tik https
        assertNull(Updates.parse("""{"versionName":"0.18"}"""))
        assertNull(Updates.parse("ne json"))
    }
}
