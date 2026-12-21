package lt.radioza.library

import lt.radioza.catalog.Station
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sujungimas turi sutapti su serverio accounts.Merge ir web merge() (docs/accounts.md). */
class SyncDocTest {
    private fun st(id: String) = Station(id, "Stotis $id", "https://example.test/$id", "LT")

    @Test fun migrationKeepsOrderAndMergesWithAccount() {
        val phone = SyncDoc.from(listOf(st("a"), st("b")), listOf(st("r1"), st("r2")),
            listOf(UserPlaylist("u1", "DnB", listOf(st("a")), 5)), now = 1000)
        assertEquals(listOf("a", "b"), phone.favoriteStations().map { it.uuid })
        assertEquals(listOf("r1", "r2"), phone.recentStations().map { it.uuid })

        val account = SyncDoc()
        account.favorites["w"] = JSONObject().put("t", 500).put("station", st("w").toJson())
        account.favorites["b"] = JSONObject().put("t", 2000).put("del", true) // ištrinta web vėliau
        val m = SyncDoc.merge(account, phone)
        assertEquals(listOf("w", "a"), m.favoriteStations().map { it.uuid })
        assertEquals(listOf("DnB"), m.userPlaylists().map { it.name })
    }

    @Test fun tiesGoToSecondAndJsonRoundTrip() {
        val a = SyncDoc(); val b = SyncDoc()
        a.playlists["p"] = JSONObject().put("t", 7).put("name", "A")
        b.playlists["p"] = JSONObject().put("t", 7).put("name", "B")
        val m = SyncDoc.parse(SyncDoc.merge(a, b).toJson().toString())
        assertEquals("B", m.playlists["p"]!!.optString("name"))
        b.playlists["p"] = JSONObject().put("t", 8).put("del", true)
        assertTrue(SyncDoc.merge(a, b).userPlaylists().isEmpty())
    }

    @Test fun recentCappedAt50() {
        val d = SyncDoc()
        repeat(60) { d.recent["s$it"] = JSONObject().put("t", it.toLong()).put("station", st("s$it").toJson()) }
        val m = SyncDoc.merge(d, SyncDoc())
        assertEquals(50, m.recent.size)
        assertEquals("s59", m.recentStations().first().uuid)
    }

    @Test fun phoneEditKeepsPublicFlag() {
        val d = SyncDoc.parse("""{"playlists":{"u1":{"t":1,"name":"Sena","created":1,"public":true,"stations":[]}}}""")
        d.putPlaylist(d.userPlaylists().single().copy(name = "Nauja"), 5) // telefonas žymą žino (Playlists.adoptPublic)
        val p = d.playlists.getValue("u1")
        assertEquals("Nauja", p.getString("name"))
        assertEquals(5L, p.getLong("t"))
        assertTrue(p.getBoolean("public"))
    }

    @Test fun phoneCanUnpublishAndFollowsMerge() {
        val d = SyncDoc.parse("""{"playlists":{"u1":{"t":1,"name":"Sena","created":1,"public":true,"stations":[]}}}""")
        assertTrue(d.userPlaylists().single().public)
        d.putPlaylist(UserPlaylist("u1", "Sena", emptyList(), 1, public = false), 5)
        assertEquals(false, d.playlists.getValue("u1").getBoolean("public"))

        val web = SyncDoc.parse("""{"follows":{"abc-u1":{"t":10},"abc-u2":{"t":20},"abc-u3":{"t":5}}}""")
        val phone = SyncDoc()
        phone.follows["abc-u2"] = JSONObject().put("t", 30).put("del", true) // nebesekama telefone vėliau
        val m = SyncDoc.parse(SyncDoc.merge(web, phone).toJson().toString())
        assertEquals(listOf("abc-u1", "abc-u3"), m.followIds())
    }

    @Test fun publicListParse() {
        val l = PubList.parseList("""{"playlists":[{"id":"0a1b2c3d4e-u1","name":"DnB","author":"Ed","count":7,"followers":2,
            "stations":[{"stationuuid":"s1","name":"S1","url_resolved":"https://example.test/s1"}]},{"name":"be id"}]}""")
        assertEquals(1, l.size)
        val p = l[0]
        assertEquals("Ed", p.author); assertEquals(7, p.count); assertEquals(listOf("s1"), p.stations.map { it.uuid })
        val back = PubList.parse(p.copy(gone = true).toJson())!!
        assertTrue(back.gone); assertEquals("DnB", back.name)
    }
}
