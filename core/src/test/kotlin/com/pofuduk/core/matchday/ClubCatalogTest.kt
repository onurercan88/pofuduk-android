package com.pofuduk.core.matchday

import com.pofuduk.core.matchday.MatchDayTestData.club
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClubNameTest {
    private fun fold(name: String) = ClubName.fold(name)

    @Test
    fun `folds Turkish letters and case`() {
        assertEquals("fenerbahce", fold("Fenerbahçe"))
        assertEquals("fenerbahce", fold("FENERBAHÇE"))
        assertEquals("kasimpasa", fold("Kasımpaşa"))
        assertEquals("kasimpasa", fold("KASIMPAŞA"))
        assertEquals("genclerbirligi", fold("Gençlerbirliği"))
        assertEquals("genclerbirligi", fold("GENÇLERBİRLİĞİ"))
        assertEquals("genclerbirligi", fold("Genclerbirligi"))
        assertEquals("istanbul basaksehir", fold("İstanbul Başakşehir"))
        assertEquals("isparta", fold("ISPARTA"))
        assertEquals("eyupspor", fold("Eyüpspor"))
        assertEquals("goztepe", fold("Göztepe"))
        assertEquals("caykur rizespor", fold("Çaykur Rizespor"))
    }

    @Test
    fun `turkish capitals are lowercased the Turkish way before folding`() {
        assertEquals("istanbul basaksehir", fold("İSTANBUL BAŞAKŞEHİR FK"))
        assertEquals("isparta", fold("ISPARTA")) // I -> ı -> i
        assertEquals("igdir", fold("IĞDIR"))
        assertEquals("besiktas", fold("BEŞİKTAŞ"))
        assertEquals("istanbul", fold("I\u0307stanbul")) // a dotted capital I written as two characters
    }

    @Test
    fun `turkish letters fold to their plain Latin form`() {
        assertEquals("fenerbahce", fold("Fenerbahçe"))
        assertEquals("goztepe", fold("Göztepe"))
        assertEquals("eyupspor", fold("Eyüpspor"))
        assertEquals("caykur rizespor", fold("Çaykur Rizespor"))
        assertEquals("sanliurfaspor", fold("Şanlıurfaspor"))
        assertEquals("kasimpasa", fold("Kasımpaşa"))
        assertEquals("genclerbirligi", fold("Gençlerbirliği"))
    }

    @Test
    fun `removes other accents`() {
        assertEquals("atletico madrid", fold("Atlético Madrid"))
        assertEquals("sao paulo", fold("São Paulo"))
        assertEquals("bayern munchen", fold("Bayern München"))
        assertEquals("olympique lyonnais", fold("Olympique Lyonnais"))
        // the same letters written as a base letter plus a combining mark
        assertEquals("kasimpasa", fold("Kasımpas\u0327a"))
        assertEquals("cafe", fold("Cafe\u0301"))
    }

    @Test
    fun `other diacritics are removed`() {
        assertEquals("atletico madrid", fold("Atlético Madrid"))
        assertEquals("sao paulo", fold("São Paulo FC"))
        assertEquals("besancon", fold("Besançon"))
    }

    @Test
    fun `punctuation becomes spaces and spaces collapse`() {
        assertEquals("genc lerbirligi", fold("  Genç-lerbirliği  "))
        assertEquals("bodrum 1461", fold("Bodrum.FK / 1461"))
        assertEquals("1461 trabzon", fold("1461 Trabzon"))
        assertEquals("real madrid", fold("Real   Madrid"))
        assertEquals("", fold(""))
        assertEquals("", fold("  - . "))
    }

    @Test
    fun `punctuation becomes a space and spaces collapse`() {
        assertEquals("dinamo zagreb", fold("Dinamo-Zagreb"))
        assertEquals("bodrum", fold("  Bodrum   FK!! "))
        assertEquals("1 koln", fold("1. FC Köln"))
    }

    @Test
    fun `drops fk sk fc as and A S only as whole words`() {
        assertEquals("fenerbahce", fold("Fenerbahçe SK"))
        assertEquals("istanbul basaksehir", fold("İstanbul Başakşehir FK"))
        assertEquals("barcelona", fold("FC Barcelona"))
        assertEquals("roma", fold("AS Roma"))
        assertEquals("galatasaray", fold("Galatasaray A.Ş."))
        assertEquals("trabzonspor", fold("TRABZONSPOR A.Ş"))
        assertEquals("fatih karagumruk", fold("Fatih Karagümrük SK"))
        // inside a word they stay
        assertEquals("ascoli", fold("Ascoli"))
        assertEquals("fkala", fold("Fkala"))
        assertEquals("kasimpasa", fold("Kasımpaşa"))
        assertEquals("besiktas jk", fold("Besiktas JK"))
        assertEquals("skenderbeu", fold("Skënderbeu"))
        // a name made only of such words keeps them
        assertEquals("fc", fold("FC"))
    }

    @Test
    fun `fk sk fc as and A S are dropped as whole words only`() {
        assertEquals("fenerbahce", fold("Fenerbahçe SK"))
        assertEquals("galatasaray", fold("Galatasaray A.Ş."))
        assertEquals("galatasaray", fold("Galatasaray A.S."))
        assertEquals("galatasaray", fold("Galatasaray AŞ"))
        assertEquals("roma", fold("AS Roma"))
        assertEquals("gaziantep", fold("Gaziantep FK"))
        assertEquals("slavia praha", fold("SK Slavia Praha"))
        // inside a longer word nothing is dropped
        assertEquals("fcsb", fold("FCSB"))
        assertEquals("askerspor", fold("Askerspor"))
        assertEquals("fksport", fold("Fksport"))
        assertEquals("ska khabarovsk", fold("SKA Khabarovsk"))
        assertEquals("a b", fold("A B"))
    }

    @Test
    fun `the dotted forms S K and F K and F C are dropped as word pairs`() {
        assertEquals("fenerbahce", fold("Fenerbahçe S.K."))
        assertEquals("gaziantep", fold("Gaziantep F.K."))
        assertEquals("koln", fold("F.C. Köln"))
        assertEquals("real madrid", fold("Real Madrid F.C."))
        assertEquals("slavia praha", fold("S.K. Slavia Praha"))
        assertEquals("kars", fold("Kars F K"))
        assertEquals("fenerbahce", fold("Fenerbahçe SK."))
        // only these pairs, only as whole words
        assertEquals("besiktas j k", fold("Beşiktaş J.K."))
        assertEquals("s k1", fold("S.K1"))
        assertEquals("fkc", fold("FKC"))
    }

    @Test
    fun `a name made only of dropped words keeps its words`() {
        assertEquals("fk", fold("FK"))
        assertEquals("fc", fold("FC"))
        assertEquals("a s", fold("A.Ş."))
        assertEquals("s k", fold("S.K."))
        assertEquals("f k", fold("F.K."))
        assertEquals("f c", fold("F.C."))
        assertEquals("fc fk", fold("FC FK"))
        assertEquals("", fold("   "))
        assertEquals("", fold(""))
    }

    @Test
    fun `lower-casing looks at one character at a time`() {
        // a Greek capital sigma at the end of a word stays σ (no final-sigma rule), as on iOS
        assertEquals("οδοσ", fold("ΟΔΟΣ"))
        assertEquals("σ", fold("Σ"))
        assertEquals("ισσ", fold("ΙΣΣ"))
    }

    @Test
    fun `only non-spacing marks are removed, spacing and enclosing marks separate words`() {
        assertEquals("cafe", fold("Cafe\u0301")) // Mn: gone
        assertEquals("ab cd", fold("ab\u093Ecd")) // Mc: a space
        assertEquals("a b", fold("a\u20DDb")) // Me: a space
    }
}

class ClubCatalogTest {
    private val catalog = MatchDayTestData.catalog

    private val json = """
    {"clubs":[
      {"id":"Q1","name":"Fenerbahçe","aliases":["Fenerbahce"],"stadium":{"name":"Şükrü Saracoğlu","lat":40.9877,"lon":29.0369,"timezone":"Europe/Istanbul"}},
      {"id":"Q2","name":"Arsenal","stadium":{"name":"Emirates Stadium","lat":51.5549,"lon":-0.1084,"timezone":"Europe/London"}}
    ]}
    """

    private fun decoded(text: String) = ClubCatalog.decode(text)

    private fun stadiumJson(name: String = "S", lat: String = "41", lon: String = "29", timezone: String = "Europe/Istanbul") =
        """{"name":"$name","lat":$lat,"lon":$lon,"timezone":"$timezone"}"""

    // ---- catalog file ------------------------------------------------------------------------------------------

    @Test
    fun `decodes the catalog shape`() {
        val c = decoded(json)
        assertEquals(2, c.clubs.size)
        assertEquals(
            Club("Q1", "Fenerbahçe", listOf("Fenerbahce"), Stadium("Şükrü Saracoğlu", 40.9877, 29.0369, "Europe/Istanbul")),
            c.clubs[0],
        )
        assertEquals(emptyList<String>(), c.clubs[1].aliases)
        assertEquals("Arsenal", c.club("Q2")?.name)
        assertNull(c.club("Q3"))
        assertEquals("Q1", c.match("FENERBAHÇE SK")?.id)
    }

    @Test
    fun `decodes bytes like text`() {
        assertEquals(decoded(json).clubs, ClubCatalog.decode(json.toByteArray()).clubs)
    }

    @Test
    fun `club by id finds a club or nothing`() {
        assertEquals("Arsenal", catalog.club("arsenal")?.name)
        assertEquals("Fenerbahçe", catalog.club("fenerbahce")?.name)
        assertNull(catalog.club("nope"))
        assertNull(catalog.club("FENERBAHCE")) // ids are exact
    }

    @Test
    fun `the shared test catalog is the one of the iOS tests`() {
        assertEquals(listOf("fenerbahce", "galatasaray", "besiktas", "trabzonspor", "kasimpasa", "arsenal"), catalog.clubs.map { it.id })
        val fb = assertNotNull(catalog.club("fenerbahce"))
        assertEquals(listOf("Fenerbahce", "Fenerbahçe SK"), fb.aliases)
        assertEquals(Stadium("Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi", 40.9877, 29.0369, "Europe/Istanbul"), fb.stadium)
    }

    @Test
    fun `a rejected catalog names the club`() {
        fun clubJson(id: String, stadium: String) = """{"id":"$id","name":"X $id","aliases":[],"stadium":$stadium}"""
        val good = clubJson("Q1", """{"name":"S","lat":40,"lon":29,"timezone":"Europe/Istanbul"}""")
        val bad = listOf(
            clubJson("Q7", """{"name":"S","lat":91,"lon":29,"timezone":"Europe/Istanbul"}"""),
            clubJson("Q7", """{"name":"S","lat":-90.5,"lon":29,"timezone":"Europe/Istanbul"}"""),
            clubJson("Q7", """{"name":"S","lat":40,"lon":181,"timezone":"Europe/Istanbul"}"""),
            clubJson("Q7", """{"name":"S","lat":40,"lon":-180.1,"timezone":"Europe/Istanbul"}"""),
            clubJson("Q7", """{"name":"S","lat":40,"lon":29,"timezone":""}"""),
            clubJson("Q7", """{"name":"S","lat":40,"lon":29,"timezone":"  "}"""),
            clubJson("Q7", """{"name":"S","lat":40,"lon":29}"""),
            clubJson("Q7", """{"name":"S","lon":29,"timezone":"Europe/Istanbul"}"""),
            clubJson("Q7", """{"name":"S","lat":"40","lon":29,"timezone":"Europe/Istanbul"}"""),
            clubJson("Q7", """{"name":"","lat":40,"lon":29,"timezone":"Europe/Istanbul"}"""),
            clubJson("Q7", "null"),
            clubJson("Q7", "{}"),
        )
        for (stadium in bad) {
            val text = """{"clubs":[$good,$stadium]}"""
            assertEquals("Q7", assertFailsWith<MatchDayException.InvalidClub>(stadium) { decoded(text) }.clubId, stadium)
        }
        // boundary values are fine
        decoded("""{"clubs":[{"id":"Q1","name":"A","stadium":{"name":"S","lat":90,"lon":-180,"timezone":"UTC"}}]}""")
        // a club without a name or an id
        val noName = assertFailsWith<MatchDayException.InvalidClub> {
            decoded("""{"clubs":[{"id":"Q9","stadium":{"name":"S","lat":1,"lon":1,"timezone":"UTC"}}]}""")
        }
        assertEquals("Q9", noName.clubId)
        val noId = assertFailsWith<MatchDayException.InvalidClub> {
            decoded("""{"clubs":[{"name":"A","stadium":{"name":"S","lat":1,"lon":1,"timezone":"UTC"}}]}""")
        }
        assertEquals("#0", noId.clubId)
    }

    @Test
    fun `one bad club refuses the whole catalog and names the club`() {
        fun clubJson(id: String, stadium: String) = """{"id":"$id","name":"Club $id","aliases":[],"stadium":$stadium}"""
        fun catalogOf(bad: String) = """{"clubs":[${clubJson("good1", stadiumJson())},$bad,${clubJson("good2", stadiumJson())}]}"""
        fun refused(stadium: String): MatchDayException.InvalidClub =
            assertFailsWith<MatchDayException.InvalidClub>(stadium) { decoded(catalogOf(clubJson("bad", stadium))) }

        for (stadium in listOf(
            """{"name":"S","lat":90.5,"lon":29,"timezone":"Europe/Istanbul"}""",
            """{"name":"S","lat":-91,"lon":29,"timezone":"Europe/Istanbul"}""",
            """{"name":"S","lat":41,"lon":180.1,"timezone":"Europe/Istanbul"}""",
            """{"name":"S","lat":41,"lon":-181,"timezone":"Europe/Istanbul"}""",
            """{"name":"S","lon":29,"timezone":"Europe/Istanbul"}""",
            """{"name":"S","lat":41,"timezone":"Europe/Istanbul"}""",
            """{"name":"S","lat":null,"lon":29,"timezone":"Europe/Istanbul"}""",
            """{"name":"S","lat":"41.0","lon":29,"timezone":"Europe/Istanbul"}""",
            """{"name":"S","lat":41,"lon":29,"timezone":""}""",
            """{"name":"S","lat":41,"lon":29,"timezone":"  "}""",
            """{"name":"S","lat":41,"lon":29}""",
            """{"lat":41,"lon":29,"timezone":"Europe/Istanbul"}""",
            """null""",
        )) {
            assertEquals("bad", refused(stadium).clubId, stadium)
        }
    }

    @Test
    fun `the coordinate limits themselves are valid`() {
        val c = decoded(
            """{"clubs":[{"id":"edge","name":"Edge","stadium":{"name":"S","lat":-90,"lon":180,"timezone":"Pacific/Auckland"},"aliases":null}]}""",
        )
        assertEquals(-90.0, c.club("edge")?.stadium?.lat)
        assertEquals(180.0, c.club("edge")?.stadium?.lon)
        assertEquals(emptyList<String>(), c.club("edge")?.aliases)
    }

    @Test
    fun `a club without a name or with bad aliases is refused by id`() {
        val noName = assertFailsWith<MatchDayException.InvalidClub> {
            decoded("""{"clubs":[{"id":"c1","stadium":{"name":"S","lat":1,"lon":1,"timezone":"UTC"}}]}""")
        }
        assertEquals("c1", noName.clubId)
        val badAlias = assertFailsWith<MatchDayException.InvalidClub> {
            decoded("""{"clubs":[{"id":"c2","name":"N","aliases":[1],"stadium":{"name":"S","lat":1,"lon":1,"timezone":"UTC"}}]}""")
        }
        assertEquals("c2", badAlias.clubId)
    }

    @Test
    fun `aliases that are not a list of text refuse the catalog`() {
        val stadium = stadiumJson()
        for (aliases in listOf(""""Fener"""", "5", "true", "{}", """{"a":"b"}""", "[1]", "[null]", """["ok",2]""", "[[]]", """[{"a":1}]""")) {
            val text = """{"clubs":[{"id":"Q7","name":"N","aliases":$aliases,"stadium":$stadium}]}"""
            assertEquals("Q7", assertFailsWith<MatchDayException.InvalidClub>(aliases) { decoded(text) }.clubId, aliases)
        }
        // absent, null and empty are fine
        for (aliases in listOf("", ""","aliases":null""", ""","aliases":[]""")) {
            val text = """{"clubs":[{"id":"Q7","name":"N"$aliases,"stadium":$stadium}]}"""
            assertEquals(emptyList<String>(), decoded(text).clubs.single().aliases, aliases)
        }
    }

    @Test
    fun `catalog texts are trimmed`() {
        val c = decoded(
            """{"clubs":[{"id":"  Q1 ","name":"  Fenerbahçe\t","aliases":[" Fenerbahce ","Fener "],
                "stadium":{"name":"  Şükrü Saracoğlu\n","lat":40.9877,"lon":29.0369,"timezone":" Europe/Istanbul "}}]}""",
        )
        assertEquals(
            Club("Q1", "Fenerbahçe", listOf("Fenerbahce", "Fener"), Stadium("Şükrü Saracoğlu", 40.9877, 29.0369, "Europe/Istanbul")),
            c.clubs.single(),
        )
        assertEquals("Q1", c.club("Q1")?.id)
    }

    @Test
    fun `a club without a usable id is named by its position`() {
        val stadium = stadiumJson()
        val good = """{"id":"Q1","name":"A","stadium":$stadium}"""
        for (idPart in listOf("", """"id":"",""", """"id":"   ",""", """"id":5,""", """"id":null,""")) {
            val text = """{"clubs":[$good,{$idPart"name":"B","stadium":$stadium}]}"""
            assertEquals("#1", assertFailsWith<MatchDayException.InvalidClub>(idPart) { decoded(text) }.clubId, idPart)
        }
    }

    @Test
    fun `a field of the wrong type counts as missing and still names the club`() {
        val stadium = stadiumJson()
        for (broken in listOf(
            """{"id":"Q7","name":5,"stadium":$stadium}""",
            """{"id":"Q7","name":["A"],"stadium":$stadium}""",
            """{"id":"Q7","name":"A","stadium":"Kadıköy"}""",
            """{"id":"Q7","name":"A","stadium":[]}""",
            """{"id":"Q7","name":"A","stadium":{"name":7,"lat":41,"lon":29,"timezone":"UTC"}}""",
            """{"id":"Q7","name":"A","stadium":{"name":"S","lat":41,"lon":29,"timezone":3}}""",
            """{"id":"Q7","name":"A","stadium":{"name":"S","lat":true,"lon":29,"timezone":"UTC"}}""",
        )) {
            assertEquals("Q7", assertFailsWith<MatchDayException.InvalidClub>(broken) { decoded("""{"clubs":[$broken]}""") }.clubId, broken)
        }
    }

    @Test
    fun `malformed catalog JSON is a typed error`() {
        for (text in listOf("", "nope", "[]", "{}", """{"clubs":5}""", """{"clubs":{}}""", """{"clubs":null}""", """{"clubs":[1]}""",
            """{"clubs":[null]}""", """{"clubs":["x"]}""", """{"clubs":[[]]}""", "{", "null", "42")) {
            assertFailsWith<MatchDayException.MalformedJson>("<$text>") { decoded(text) }
        }
        // a club that is not an object spoils the file before any club is judged
        assertFailsWith<MatchDayException.MalformedJson> { decoded("""{"clubs":[{"id":"Q1"},5]}""") }
        assertTrue(decoded("""{"clubs":[]}""").clubs.isEmpty())
    }

    // ---- colours and scarf -------------------------------------------------------------------------------------

    private fun hex(color: ClubColor) = "#%06X".format(color.rgb)

    @Test
    fun `decodes the colours of a club`() {
        fun colors(field: String): List<String> =
            decoded("""{"clubs":[{"id":"Q1","name":"A",$field"stadium":{"name":"S","lat":1,"lon":1,"timezone":"UTC"}}]}""").clubs.single().colors.map(::hex)
        assertEquals(listOf("#FFED00", "#00205B"), colors(""""colors":["#FFED00","#00205b"],"""))
        assertEquals(listOf("#010203", "#FFFFFF", "#000000"), colors(""""colors":["#010203","#FFFFFF","#000000"],"""))
        // Older tables have none, and colours that cannot be read never cost the club.
        for (none in listOf(
            "", """"colors":null,""", """"colors":[],""", """"colors":"#FFED00",""", """"colors":[1],""", """"colors":["FFED00"],""",
            """"colors":["#FFED0"],""", """"colors":["#FFED0G"],""", """"colors":["#FFED00","sarı"],""",
            """"colors":["#010101","#020202","#030303","#040404"],""",
        )) {
            assertEquals(emptyList<String>(), colors(none), none)
        }
    }

    @Test
    fun `the scarf takes the club's colours in order`() {
        fun scarf(vararg hexes: String): List<String>? =
            ClubScarf.of(hexes.mapNotNull(ClubColor::of))?.let { listOf(it.body, it.stripe, it.fringe).map(::hex) }
        assertNull(scarf())
        assertNull(club("x", "Renksiz").scarf)
        assertEquals(listOf("#FFED00", "#00205B", "#00205B"), scarf("#FFED00", "#00205B"))
        assertEquals(listOf("#E30A17", "#000000", "#FFFFFF"), scarf("#E30A17", "#000000", "#FFFFFF"))
        // One colour: white or dark stripes, whichever shows better.
        assertEquals(listOf("#E30613", "#FFFFFF", "#FFFFFF"), scarf("#E30613"))
        assertEquals(listOf("#0B1560", "#FFFFFF", "#FFFFFF"), scarf("#0B1560"))
        assertEquals(listOf("#FFFFFF", "#1F2233", "#1F2233"), scarf("#FFFFFF"))
        assertEquals(listOf("#FFED00", "#1F2233", "#1F2233"), scarf("#FFED00"))
    }

    @Test
    fun `colour parts and contrast`() {
        val color = assertNotNull(ClubColor.of("#FF8000"))
        assertEquals(1.0, color.red)
        assertEquals(128.0 / 255, color.green, 1e-9)
        assertEquals(0.0, color.blue)
        val black = ClubColor(0x000000)
        val white = ClubColor(0xFFFFFF)
        assertEquals(21.0, black.contrast(white), 1e-9)
        assertEquals(21.0, white.contrast(black), 1e-9)
        assertEquals(1.0, color.contrast(color))
        // The line around the scarf shows on the cloud, on the light page and on the dark one.
        for (page in listOf("#FFFFFF", "#DBE0FF", "#DCE1F4", "#24263D")) {
            assertTrue(ClubScarf.OUTLINE.contrast(assertNotNull(ClubColor.of(page))) > 2, page)
        }
    }

    @Test
    fun `the scarf is said without a case ending on the club`() {
        assertEquals("Pofuduk, Fenerbahçe renklerinde bir atkı takmış", MatchDayTexts.scarfLabel("Fenerbahçe"))
    }

    // ---- match -------------------------------------------------------------------------------------------------

    @Test
    fun `match finds the whole name or an alias ignoring case, accents and legal words`() {
        for (spelling in listOf("Fenerbahçe", "FENERBAHÇE", "Fenerbahce", "fenerbahce sk", "FENERBAHÇE SK", "Fenerbahçe.", "Fenerbahçe S.K.")) {
            assertEquals("fenerbahce", catalog.match(spelling)?.id, spelling)
        }
        assertEquals("galatasaray", catalog.match("Galatasaray A.Ş.")?.id)
        assertEquals("besiktas", catalog.match("BEŞİKTAŞ JK")?.id)
        assertEquals("kasimpasa", catalog.match("Kasimpasa")?.id)
        assertEquals("arsenal", catalog.match("Arsenal FC")?.id)
        assertEquals(false, catalog.lookup("Kasimpasa")?.approximate)
    }

    @Test
    fun `match finds a club by its folded name or alias`() {
        assertEquals("fenerbahce", catalog.match("Fenerbahçe")?.id)
        assertEquals("fenerbahce", catalog.match("FENERBAHCE")?.id)
        assertEquals("fenerbahce", catalog.match("fenerbahçe sk")?.id)
        assertEquals("galatasaray", catalog.match("Galatasaray A.Ş.")?.id)
        assertEquals("besiktas", catalog.match("BESIKTAS JK")?.id)
        assertEquals("kasimpasa", catalog.match("Kasimpasa")?.id)
        val own = ClubCatalog(listOf(club("ibfk", "İstanbul Başakşehir FK", listOf("Istanbul Basaksehir", "Başakşehir"))))
        assertEquals("ibfk", own.match("İstanbul Başakşehir")?.id)
        assertEquals("ibfk", own.match("ISTANBUL BASAKSEHIR FK")?.id)
        assertEquals("ibfk", own.match("Başakşehir")?.id)
    }

    @Test
    fun `a unique prefix of at least four characters matches approximately`() {
        val found = catalog.lookup("Kasimp")
        assertEquals("kasimpasa", found?.club?.id)
        assertEquals(true, found?.approximate)
        assertEquals("trabzonspor", catalog.match("Trabzon")?.id)
        assertEquals("galatasaray", catalog.match("Gala")?.id) // exactly 4 characters
    }

    @Test
    fun `match falls back to a unique prefix of at least 4 characters`() {
        assertEquals("trabzonspor", catalog.match("Trabzon")?.id)
        assertEquals("besiktas", catalog.match("Besik")?.id)
        assertEquals("galatasaray", catalog.match("Gala")?.id)
        // a name and its aliases that point to one club are not an ambiguity
        assertEquals("fenerbahce", catalog.match("Fener")?.id)
        val own = ClubCatalog(listOf(club("a", "MKE Ankaragücü", listOf("Ankaragucu")), club("c", "Konyaspor")))
        assertEquals("a", own.match("Ankarag")?.id)
    }

    @Test
    fun `a short prefix does not match`() {
        assertNull(catalog.match("Gal"))
        assertNull(catalog.match("Fen"))
        assertNull(catalog.match("Ars"))
    }

    @Test
    fun `match refuses short and ambiguous prefixes`() {
        assertNull(catalog.match("Gal")) // 3 characters
        assertNull(catalog.match("Fen"))
        val own = ClubCatalog(listOf(club("a", "MKE Ankaragücü", listOf("Ankaragucu")), club("b", "Ankara Keçiörengücü")))
        assertNull(own.match("Ankara")) // the alias of one club and the name of the other
        assertNull(own.match("Ank"))
    }

    @Test
    fun `an ambiguous prefix does not match`() {
        val own = ClubCatalog(
            listOf(club("a", "MKE Ankaragücü", listOf("Ankaragucu")), club("b", "Ankara Keçiörengücü"), club("c", "Konyaspor")),
        )
        assertNull(own.match("Ankara"))
        assertNull(own.lookup("Ankara"))
        assertEquals("a", own.match("Ankaragu")?.id)
        assertEquals("b", own.match("Ankara Kec")?.id)
        assertEquals("a", own.match("Ankaragücü")?.id)
    }

    @Test
    fun `a club whose name and aliases all start with the query counts once`() {
        val own = ClubCatalog(listOf(club("z", "Samsunspor", listOf("Samsun Belediye", "Samsun FK Spor")), club("y", "Sivasspor")))
        assertEquals("z", own.match("Samsun")?.id)
        assertEquals(true, own.lookup("Samsun")?.approximate)
    }

    @Test
    fun `an exact match beats a longer name that starts the same`() {
        val own = ClubCatalog(listOf(club("a", "Konyaspor"), club("b", "Konya")))
        assertEquals("b", own.match("Konya")?.id)
        assertEquals(false, own.lookup("Konya")?.approximate)
        assertEquals("a", own.match("Konyas")?.id)
    }

    @Test
    fun `two clubs with the same folded name are ambiguous too`() {
        val own = ClubCatalog(listOf(club("a", "Gençlerbirliği"), club("b", "Genclerbirligi SK")))
        assertNull(own.match("Genclerbirligi"))
        assertNull(own.lookup("Genclerbirligi"))
        assertNull(own.match("GENÇLERBİRLİĞİ"))
    }

    @Test
    fun `a name of one club and an alias of another are ambiguous too`() {
        val own = ClubCatalog(listOf(club("a", "Gaziantep"), club("b", "Gaziantep Belediye", listOf("Gaziantep FK"))))
        assertNull(own.match("Gaziantep"))
        assertNull(own.lookup("gaziantep fk"))
        // the longer name still has its own exact match
        assertEquals("b", own.match("Gaziantep Belediye")?.id)
        // two clubs with the same alias
        val twins = ClubCatalog(listOf(club("a", "Alpha", listOf("Shared Name")), club("b", "Beta", listOf("SHARED NAME"))))
        assertNull(twins.match("Shared Name"))
        assertEquals("a", twins.match("Alpha")?.id)
    }

    @Test
    fun `match finds nothing for unknown or empty names`() {
        assertNull(catalog.match("Real Madrid"))
        assertNull(catalog.match(""))
        assertNull(catalog.match("   "))
        assertNull(catalog.match("FC"))
        assertNull(catalog.match("FK"))
        assertNull(catalog.match("A.Ş."))
        assertNull(catalog.match("Fenerbahçe Yeniköy"))
    }

    @Test
    fun `lookup says whether the match was exact`() {
        assertFalse(assertNotNull(catalog.lookup("Fenerbahçe SK")).approximate)
        assertFalse(assertNotNull(catalog.lookup("beşiktaş")).approximate)
        val prefix = assertNotNull(catalog.lookup("Trabzon"))
        assertEquals("trabzonspor", prefix.club.id)
        assertTrue(prefix.approximate)
    }

    @Test
    fun `a club named only by legal words can still be found`() {
        val own = ClubCatalog(listOf(club("fc", "FC", stadium = "FC"), club("x", "Arsenal")))
        assertEquals("fc", own.match("FC")?.id)
        assertEquals(listOf("fc", "x"), own.search("").map { it.id })
        assertEquals(listOf("fc"), own.search("fc").map { it.id })
        assertEquals("FC", own.stadium("fc")?.name)
    }

    // ---- search ------------------------------------------------------------------------------------------------

    @Test
    fun `search finds clubs by the start of their name or alias`() {
        assertEquals(listOf("fenerbahce"), catalog.search("fen").map { it.id })
        assertEquals(listOf("besiktas"), catalog.search("BE").map { it.id })
        assertEquals(listOf("besiktas"), catalog.search("Beş").map { it.id })
        assertEquals(listOf("besiktas"), catalog.search("Besiktas JK").map { it.id })
        assertEquals(listOf("arsenal"), catalog.search("ars").map { it.id })
        assertEquals(emptyList<String>(), catalog.search("xyz").map { it.id })
    }

    @Test
    fun `search lists clubs whose name or alias starts with the folded prefix`() {
        assertEquals(listOf("galatasaray"), catalog.search("ga").map { it.id })
        assertEquals(listOf("galatasaray"), catalog.search("GALATASARAY SK").map { it.id })
        assertEquals(listOf("besiktas"), catalog.search("Beşik").map { it.id })
        assertEquals(emptyList<String>(), catalog.search("xyz").map { it.id })
    }

    @Test
    fun `search keeps catalog order and lists each club once`() {
        assertEquals(listOf("galatasaray"), catalog.search("gala").map { it.id })
        assertEquals(catalog.clubs.map { it.id }, catalog.search("").map { it.id })
        val own = ClubCatalog(
            listOf(
                club("z", "Samsunspor"),
                club("y", "Sarıyer", listOf("Sariyer SK", "Sarıyer Spor")),
                club("x", "Sakaryaspor"),
            ),
        )
        assertEquals(listOf("z", "y", "x"), own.search("sa").map { it.id })
        assertEquals(listOf("y"), own.search("sar").map { it.id })
    }

    @Test
    fun `search lists a club once however many of its names start with the prefix`() {
        val own = ClubCatalog(listOf(club("a", "MKE Ankaragücü", listOf("Ankaragucu")), club("b", "Ankara Keçiörengücü")))
        assertEquals(listOf("a", "b"), own.search("ank").map { it.id })
        // name and two aliases of Fenerbahçe all start with "fener"
        assertEquals(listOf("fenerbahce"), catalog.search("fener").map { it.id })
        // "Kasımpaşa", "Kasimpasa SK" fold to the same key
        assertEquals(listOf("kasimpasa"), catalog.search("kasim").map { it.id })
    }

    @Test
    fun `search with an empty prefix lists everything in catalog order`() {
        assertEquals(catalog.clubs.map { it.id }, catalog.search("").map { it.id })
        assertEquals(catalog.clubs.map { it.id }, catalog.search("  ").map { it.id })
    }

    @Test
    fun `search with an empty prefix also lists a club whose name folds to nothing`() {
        val own = ClubCatalog(listOf(club("x", "!!!"), club("y", "Beta")))
        assertEquals(listOf("x", "y"), own.search("").map { it.id })
        assertEquals(listOf("x", "y"), own.search(" . ").map { it.id })
        assertEquals(listOf("y"), own.search("be").map { it.id })
    }

    @Test
    fun `decode accepts a BOM before the JSON and survives absurdly deep nesting`() {
        val stadium = """{"name":"S","lat":1,"lon":1,"timezone":"UTC"}"""
        val json = """{"clubs":[{"id":"a","name":"A","stadium":$stadium}]}"""
        assertEquals(listOf("a"), ClubCatalog.decode("\uFEFF$json").clubs.map { it.id })
        assertEquals(listOf("a"), ClubCatalog.decode(("\uFEFF$json").toByteArray(Charsets.UTF_8)).clubs.map { it.id })
        val deep = "[".repeat(100_000)
        assertFailsWith<MatchDayException.MalformedJson> { ClubCatalog.decode(deep) }
        assertFailsWith<MatchDayException.MalformedJson> { MatchFixture.decode(deep) }
        assertFailsWith<MatchDayException.MalformedJson> { NextMatchResponse.decode(deep) }
    }

    // ---- stadiums ----------------------------------------------------------------------------------------------

    @Test
    fun `finds a stadium by its alias and ignores aliases that are not a list`() {
        fun catalog(aliases: String) = ClubCatalog.decode(
            """{"clubs":[{"id":"a","name":"A","stadium":{"name":"Beşiktaş Stadyumu",$aliases"lat":41,"lon":29,"timezone":"Europe/Istanbul"}}]}""",
        )
        val named = catalog(""""aliases":[" Beşiktaş Stadium "],""")
        assertEquals("Beşiktaş Stadyumu", named.stadium("besiktas stadium")?.name)
        assertEquals(listOf("Beşiktaş Stadium"), named.stadium("Beşiktaş Stadyumu")?.aliases)
        for (broken in listOf("", """"aliases":null,""", """"aliases":"x",""", """"aliases":[1],""")) {
            assertEquals(emptyList(), catalog(broken).clubs[0].stadium.aliases, broken)
        }
    }

    @Test
    fun `finds a stadium by its folded name`() {
        assertEquals(41.1033, catalog.stadium("RAMS PARK")?.lat)
        assertEquals(MatchDayTestData.istanbul, catalog.stadium("Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi")?.timezone)
        assertEquals(
            "Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi",
            catalog.stadium("ULKER STADYUMU SUKRU SARACOGLU SPOR KOMPLEKSI")?.name,
        )
        assertNull(catalog.stadium("Rams"))
        assertNull(catalog.stadium(""))
        assertNull(catalog.stadium("FC"))
    }

    @Test
    fun `stadium by name compares folded`() {
        assertEquals("Europe/Istanbul", catalog.stadium("RAMS PARK")?.timezone)
        assertEquals("Emirates Stadium", catalog.stadium("emirates stadium")?.name)
        assertNull(catalog.stadium("Camp Nou"))
        assertNull(catalog.stadium(""))
    }
}
