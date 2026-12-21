package lt.radioza.player

import lt.radioza.BuildConfig
import lt.radioza.catalog.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayTest {
    private val st = Station("c4077677-dc2f-11e9-a8ba-52543be04c81", "Heart 80s", "https://media-ssl.musicradio.com/Heart80sMP3?a=1&b=2", "GB")

    @Test
    fun relayUrlRoundTrip() {
        val u = Relay.streamUrl(st, st.url)!!
        assertTrue(u.startsWith("${BuildConfig.RELAY_BASE}/v1/stream/${st.uuid}?u="))
        assertTrue(Relay.isRelay(u))
        assertEquals(st.url, Relay.original(u))
        assertEquals("$u&epoch=ab12&pos=4170", Relay.resumeUrl(u, "ab12", 4170))
        assertEquals(u, Relay.resumeUrl(u, null, 0))
    }

    @Test
    fun serverAddress() {
        for ((v, want) in listOf(
            "radijas.example.com" to "https://radijas.example.com", " https://X.example.com:8443/ " to "https://x.example.com:8443",
            "192.168.1.5:8090" to "http://192.168.1.5:8090", "http://10.0.2.2:8091" to "http://10.0.2.2:8091", "nas.local" to "http://nas.local",
            "https://192.168.1.5" to "https://192.168.1.5",
            // slaptažodis atviru tekstu internete, ne adresas, kelias, prisijungimas adrese
            "http://radijas.example.com" to null, "http://8.8.8.8" to null, "" to null, "labas" to null, "a b.lt" to null,
            "https://x.lt/kelias" to null, "https://a:b@x.lt" to null, "ftp://x.lt" to null, "javascript:alert(1)" to null,
            "192.168.1.5.evil.com" to "https://192.168.1.5.evil.com",
        )) assertEquals(v, want, Relay.normalize(v))
    }

    @Test
    fun noServerAndBack() {
        val old = Relay.streamUrl(st, st.url)!!
        try {
            Relay.use("")
            assertTrue(!Relay.enabled)
            assertNull(Relay.streamUrl(st, st.url))
            assertEquals(Relay.DEFAULT, Relay.web)
            Relay.use("http://192.168.1.5:8090")
            assertTrue(Relay.streamUrl(st, st.url)!!.startsWith("http://192.168.1.5:8090/v1/stream/"))
            assertEquals(st.url, Relay.original(old)) // sena nuoroda po pakeitimo
        } finally { Relay.use(Relay.DEFAULT) }
    }

    @Test
    fun sessionCookie() {
        assertEquals("abcDEF-_123.x9", Relay.cookie(listOf("a=b", "rz=abcDEF-_123.x9; Path=/v1; HttpOnly")))
        assertNull(Relay.cookie(listOf("rz=bad value\r\n; Path=/")))
        assertNull(Relay.cookie(emptyList()))
    }

    @Test
    fun directAndHlsNotRelayed() {
        assertNull(Relay.streamUrl(st, "https://x.example/live/index.m3u8"))
        assertNull(Relay.streamUrl(st, "rtsp://x.example/live"))
        assertEquals(st.url, Relay.original(st.url))
        assertNull(Relay.original(null))
    }
}
