package lt.radioza.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioBrowserTest {
    private val sample = """[
      {"stationuuid":"a1","name":"Radiocentras","url":"http://x/pls","url_resolved":"https://stream2.rc.lt/rc128.mp3","countrycode":"lt","codec":"MP3","bitrate":128,"tags":"pop,hits,lietuva,top","clickcount":50,"lastcheckok":1},
      {"stationuuid":"a2","name":" Radiocentras ","url_resolved":"https://stream2.rockfm.lt/crf128.mp3","countrycode":"LT","codec":"MP3","bitrate":128,"clickcount":10,"lastcheckok":1},
      {"stationuuid":"a3","name":"ZIP FM","url_resolved":"https://stream2.zipfm.lt/zipfm128.mp3/","countrycode":"LT","codec":"MP3","bitrate":128,"clickcount":40,"lastcheckok":1},
      {"stationuuid":"a4","name":"ZIP kopija","url_resolved":"https://STREAM2.zipfm.lt/zipfm128.mp3","countrycode":"LT","clickcount":1,"lastcheckok":1},
      {"stationuuid":"a5","name":"Mirusi","url_resolved":"https://dead/x","countrycode":"LT","clickcount":99,"lastcheckok":0},
      {"stationuuid":"a6","name":"Be adreso","url_resolved":"","url":"","countrycode":"LT","lastcheckok":1},
      {"stationuuid":"a7","name":"FTP","url_resolved":"ftp://x/y","countrycode":"LT","lastcheckok":1},
      {"stationuuid":"a8","name":"Power Gold","url_resolved":"https://n12-eu.rcs.revma.com/asdpz3qfbhuvv","countrycode":"LT","codec":"UNKNOWN","bitrate":0,"clickcount":30}
    ]"""

    @Test
    fun parsesRadioBrowserStationsAndDropsBrokenAndDuplicates() {
        val l = RadioBrowser.parseStations(sample)
        assertEquals(listOf("a1", "a3", "a8"), l.map { it.uuid }) // populiarumo tvarka, be dublikatų ir neveikiančių
        val rc = l[0]
        assertEquals("https://stream2.rc.lt/rc128.mp3", rc.url)
        assertEquals("LT", rc.country)
        assertEquals("", l[2].codec) // UNKNOWN nerodomas
        assertTrue(rc.info().contains("MP3 128 kbps"))
        assertTrue(rc.info().contains("pop, hits, lietuva"))
        assertFalse(rc.info().contains("top"))
    }

    @Test
    fun sameStationStreamsBecomeVariantsButNamesakesDoNot() {
        val l = RadioBrowser.parseStations("""[
          {"stationuuid":"m1","name":"M-1","url_resolved":"https://stream.m-1.fm/m1/mp3","countrycode":"LT","codec":"MP3","bitrate":128,"clickcount":90,"favicon":"https://m-1.fm/logo.png"},
          {"stationuuid":"m2","name":"M-1","url_resolved":"https://stream.m-1.fm/m1/aacp64","countrycode":"LT","codec":"AAC+","bitrate":64,"clickcount":20},
          {"stationuuid":"m3","name":"M-1 ","url_resolved":"https://cdn.other.net/m1hq","countrycode":"LT","codec":"MP3","bitrate":320,"clickcount":5,"favicon":"https://m-1.fm/logo.png"},
          {"stationuuid":"m4","name":"M-1","url_resolved":"https://www.radijas.lt/m1","countrycode":"LT","codec":"MP3","bitrate":96,"clickcount":4},
          {"stationuuid":"r1","name":"Radiocentras","url_resolved":"https://stream2.rc.lt/rc128.mp3","countrycode":"LT","clickcount":50,"favicon":"https://rc.lt/a.png"},
          {"stationuuid":"r2","name":"Radiocentras","url_resolved":"https://stream2.rockfm.lt/crf128.mp3","countrycode":"LT","clickcount":10}
        ]""")
        assertEquals(listOf("m1", "r1"), l.map { it.uuid })
        // Tas pats domenas (m2) ir tas pats logotipas (m3) – variantai; kitas domenas be logotipo (m4) – ne.
        assertEquals(listOf("MP3 128", "AAC+ 64", "MP3 320"), l[0].streams().map { it.label() })
        assertTrue(l[1].variants.isEmpty()) // rockfm.lt – kita stotis tuo pačiu vardu
        assertEquals(listOf("MP3 128"), l[1].copy(codec = "MP3", bitrate = 128).streams().map { it.label() })
        // Katalogo TSV ir mūsų JSON išsaugo variantus.
        assertEquals(l[0], Catalog.fromTsv(Catalog.toTsv(l[0])))
        assertEquals(l, Station.listFromJson(Station.listToJson(l)))
        val hi = l[0].withStream(l[0].variants[2])
        assertEquals("https://cdn.other.net/m1hq", hi.url)
        assertEquals("m1", hi.uuid) // ta pati stotis – mėgstama lieka
        // Pasirinktas srautas pirmas; neveikiant grotuvas bando kitus variantus (ne iškart kitą stotį).
        assertEquals(listOf("https://cdn.other.net/m1hq", "https://stream.m-1.fm/m1/mp3", "https://stream.m-1.fm/m1/aacp64"), hi.urls())
        assertEquals("zipfm.lt", RadioBrowser.domain("https://STREAM2.zipfm.lt:8000/x"))
    }

    @Test
    fun ownJsonRoundTripKeepsOrder() {
        val l = RadioBrowser.parseStations(sample).reversed()
        assertEquals(l, Station.listFromJson(Station.listToJson(l)))
    }

    @Test
    fun countriesMergedAndLithuaniaFirst() {
        val c = Countries.sort(RadioBrowser.parseCountries("""[
            {"name":"Germany","iso_3166_1":"DE","stationcount":6665},
            {"name":"Lithuania","iso_3166_1":"LT","stationcount":117},
            {"name":"The United States Of America","iso_3166_1":"US","stationcount":13000},
            {"name":"USA","iso_3166_1":"us","stationcount":10},
            {"name":"Nowhere","iso_3166_1":"","stationcount":5},
            {"name":"Empty","iso_3166_1":"XX","stationcount":0}]"""))
        assertEquals(listOf("LT", "US", "DE"), c.map { it.code })
        assertEquals(13010, c[1].count)
    }

    @Test
    fun flagsAndPlaylists() {
        assertEquals("🇱🇹", Countries.flag("LT"))
        assertEquals("🌐", Countries.flag(""))
        assertTrue(RadioBrowser.isPlaylistUrl("http://x/listen.pls?sid=1"))
        assertTrue(RadioBrowser.isPlaylistUrl("http://x/a.M3U"))
        assertFalse(RadioBrowser.isPlaylistUrl("http://x/live.m3u8"))
        assertEquals("http://s1:8000/live", RadioBrowser.firstPlaylistUrl("[playlist]\nNumberOfEntries=1\nFile1=http://s1:8000/live\nTitle1=X"))
        assertEquals("https://a/b.mp3", RadioBrowser.firstPlaylistUrl("#EXTM3U\n#EXTINF:-1,X\nhttps://a/b.mp3\n"))
        assertNull(RadioBrowser.firstPlaylistUrl("<html>klaida</html>"))
    }
}

/** Tikri Radio Browser atsakymai (neprivaloma): AZ_WORLD_SAMPLES=<aplankas su fr.json ir countries.json>. */
class RadioBrowserRealSampleTest {
    @Test
    fun parsesRealResponses() {
        val dir = System.getenv("AZ_WORLD_SAMPLES") ?: return
        val st = RadioBrowser.parseStations(java.io.File(dir, "fr.json").readText())
        val c = Countries.sort(RadioBrowser.parseCountries(java.io.File(dir, "countries.json").readText()))
        println("FR: ${st.size} iš 200, pirmos: " + st.take(5).joinToString { "${it.name} [${it.codec} ${it.bitrate}]" })
        println("Šalys: ${c.size}, pirmos: " + c.take(5).joinToString { "${it.code} ${it.count}" })
        assertTrue(st.size > 100)
        assertEquals("LT", c[0].code)
        assertTrue(c.size > 150)
    }
}

class CatalogTest {
    @Test
    fun csvReaderHandlesQuotesCommasAndNewlines() {
        val csv = Catalog.Csv(java.io.BufferedReader(java.io.StringReader(
            "a,b,c\r\n1,\"x, y\",\"he said \"\"hi\"\"\"\n2,\"multi\nline\",\n3,,last")))
        assertEquals(listOf("a", "b", "c"), csv.next())
        assertEquals(listOf("1", "x, y", "he said \"hi\""), csv.next())
        assertEquals(listOf("2", "multi\nline", ""), csv.next())
        assertEquals(listOf("3", "", "last"), csv.next())
        assertNull(csv.next())
    }

    @Test
    fun csvPageFiltersAndTsvRoundTrip() {
        val page = "changeuuid,stationuuid,name,url,url_resolved,tags,countrycode,codec,bitrate,lastcheckok,clickcount,favicon\n" +
            "c1,u1,\t Blasmusik  Radio,https://a/pls,https://a/live,\"folk,polka\",de,MP3,128,1,88,https://a/logo.png\n" +
            "c2,u2,Dead,http://d,http://d,,DE,MP3,64,0,5,\n" +
            "c3,u3,NoUrl,,,,,,0,1,0,\n" +
            "c4,u4,\"Tab\tName\",http://x:8000/,,rock,,UNKNOWN,0,1,3,data:image/png\n"
        val got = ArrayList<Station>()
        assertEquals(4, Catalog.readCsvPage(page.byteInputStream()) { got += it })
        assertEquals(listOf("u1", "u4"), got.map { it.uuid })
        assertEquals("Blasmusik Radio", got[0].name)
        assertEquals("https://a/live", got[0].url)
        assertEquals("DE", got[0].country)
        assertEquals("http://x:8000/", got[1].url) // be url_resolved – url
        assertEquals("", got[1].codec)
        assertEquals("https://a/logo.png", got[0].favicon) // telefono grotuvo viršelis
        assertEquals("", got[1].favicon) // ne http(s) – atmetama
        // Senas 8 laukų TSV (katalogo formatas 1) vis dar skaitomas – be logotipo.
        assertEquals("", Catalog.fromTsv("u\tN\thttp://x\tLT\tMP3\t128\trock\t5")!!.favicon)
        for (s in got) {
            val back = Catalog.fromTsv(Catalog.toTsv(s))!!
            assertEquals(s.copy(name = s.name.replace('\t', ' ')), back)
        }
        assertEquals("zinios", Catalog.fold("ŽINIOS"))
    }
}

/** Tikras viso katalogo atsisiuntimas (~40 MB, neprivaloma): AZ_WORLD_LIVE=<laikinas aplankas>. */
class CatalogLiveTest {
    @Test
    fun downloadsWholeCatalog() {
        val dir = System.getenv("AZ_WORLD_LIVE") ?: return
        Catalog.init(java.io.File(dir))
        val t0 = System.currentTimeMillis()
        assertTrue(Catalog.update { })
        println("katalogas: ${Catalog.total} stočių, ${Catalog.countries.size} šalių, ${(System.currentTimeMillis() - t0) / 1000} s")
        println("šalys: " + Catalog.countries.take(6).joinToString { "${it.code} ${it.count}" })
        val lt = Catalog.country("LT")
        println("LT ${lt.size}: " + lt.take(6).joinToString { it.name })
        println("paieška 'jazz': ${Catalog.search("jazz").size}, 'ziniu': " + Catalog.search("ziniu").take(3).joinToString { it.name })
        println("atsitiktinės: " + Catalog.random(null, 5).joinToString { "${it.name} (${it.country})" })
        println("top: " + Catalog.top().take(5).joinToString { it.name })
        assertTrue(Catalog.total > 40_000)
        assertEquals("LT", Catalog.countries[0].code)
        assertTrue(lt.size > 50)
    }

    @Test
    fun countryAndTagSearch() {
        val all = listOf(Country("LT", 300), Country("LV", 200), Country("US", 9000), Country("GB", 3000),
            Country("DE", 5000), Country("ZZ", 10))
        assertEquals("LT", Countries.match(all, "lietu")[0].code)
        assertEquals("LT", Countries.match(all, "Lithuania")[0].code)
        assertEquals("LT", Countries.match(all, "lt")[0].code)
        assertEquals("US", Countries.match(all, "usa")[0].code)
        assertEquals("GB", Countries.match(all, "uk")[0].code)
        assertEquals("DE", Countries.match(all, "vokietij")[0].code)
        assertTrue(Countries.match(all, "x").isEmpty())
        assertEquals(listOf("rock", "pop", "80s"), Tags.list("Rock, pop ,,80s,rock"))
        listOf("drum & bass", "drum 'n' bass", "Drum&Bass", "drum and bass", "drum'n'bass", "drum n bass")
            .forEach { assertEquals(it, "drumbass", Tags.key(it)) }
        assertEquals("hiphop", Tags.key("Hip-Hop")); assertEquals("hiphop", Tags.key("hip hop"))
        assertEquals("musica", Tags.key("Música"))
        assertEquals(listOf("bass", "drum & bass", "techno"), Tags.distinct("bass,drum & bass,drum 'n' bass,drum&bass,techno"))
        val tags = listOf("pop" to 900, "rock" to 800, "classic rock" to 200, "rock'n'roll" to 50, "jazz" to 300)
        assertEquals(listOf("rock", "rock'n'roll", "classic rock"), Catalog.matchTags(tags, "rock").map { it.first })
        assertEquals(listOf("jazz"), Catalog.matchTags(tags, "JAZ").map { it.first })
    }

}
