package lt.radioza.library

import lt.radioza.catalog.Station
import lt.radioza.catalog.Stream
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistsTest {
    @Test
    fun userPlaylists() {
        val a = Station("a", "Bassdrive", "https://a/x", "US", "MP3", 128, "drum and bass", favicon = "https://a/i.png",
            variants = listOf(Stream("https://a/x", "MP3", 128), Stream("https://a/y", "AAC", 64)))
        val b = Station("b", "DnB Radio", "https://b/x", "GB")
        val p = Playlists.create("  Drum   and bass ", now = 1000)
        assertEquals("Drum and bass", p.name)
        Playlists.add(p.id, a); Playlists.add(p.id, b); Playlists.add(p.id, a)
        assertEquals(listOf("a", "b"), Playlists.get(p.id)!!.stations.map { it.uuid })
        val back = Playlists.fromJson(Playlists.toJson(Playlists.all))
        assertEquals(Playlists.all, back)
        assertEquals(2, back.first { it.id == p.id }.stations[0].variants.size)
        Playlists.remove(p.id, "a")
        lt.radioza.Lang.use("en")
        Playlists.rename(p.id, "")
        assertEquals("My playlist", Playlists.get(p.id)!!.name)
        lt.radioza.Lang.use("lt")
        Playlists.rename(p.id, "")
        assertEquals("Mano grojaraštis", Playlists.get(p.id)!!.name)
        lt.radioza.Lang.use("")
        assertEquals(listOf("b"), Playlists.get(p.id)!!.stations.map { it.uuid })
        Playlists.delete(p.id)
        assertEquals(null, Playlists.get(p.id))
    }
}
