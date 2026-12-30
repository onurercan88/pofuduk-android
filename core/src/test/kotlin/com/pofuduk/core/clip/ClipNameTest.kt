package com.pofuduk.core.clip

import com.pofuduk.core.TestClock
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.voice.VoiceAlphabet
import com.pofuduk.core.speech.voice.VoiceChunker
import com.pofuduk.core.speech.voice.VoicePlayback
import com.pofuduk.core.util.TurkishLocale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The names in a clip (iOS `ClipNameTests`, with the same lists). */
class ClipNameTest {
    private fun words(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Common in Turkey, and those that come close to a word of the lists. */
    private val first = words(
        """
        Mehmet Mustafa Ahmet Ali Hüseyin Hasan İbrahim İsmail Osman Yusuf Murat Ömer Ramazan Halil Süleyman Abdullah Mahmut Recep Salih Fatih
        Kadir Emre Hakan Adem Kemal Yaşar Bekir Musa Metin Orhan Bayram Serkan Mesut Selim Cemal Onur Burak Gökhan Volkan Uğur Sinan Cengiz
        Tuncay Tolga Barış Deniz Can Cem Eren Kaan Mert Berk Berkay Arda Alperen Yiğit Efe Kerem Emir Ömür Çınar Poyraz Aras Toprak Rüzgar
        Göktuğ Göktürk Oğuz Oğuzhan Umut Ufuk Levent Bülent Ercan Erdem Erkan Erdal Ferhat Fırat Halit Harun İlhan İlker İsmet Kenan Koray
        Malik Mikail Nihat Okan Oktay Ozan Özgür Rıza Sabri Sait Sedat Semih Serdar Soner Şükrü Tahsin Tamer Tarık Tayfun Turgut Ünal Vedat
        Veli Yavuz Zafer Ziya Şeref Şakir Şahin Niyazi Hikmet Hayri Cihan Ammar Amir Emin Toros Oruç Doruk Işık Asım Sıddık Atakan Batuhan
        Fatma Ayşe Emine Hatice Zeynep Elif Meryem Şerife Zehra Sultan Hanife Merve Havva Zeliha Esra Fadime Özlem Hacer Yasemin Hülya
        Melek Rabia Leyla Kübra Sevgi Dilek Büşra Songül Aysel Filiz Sevim Gülsüm Aynur Tuğba Sibel Derya Hayriye Ayten Cemile Emel Aslı
        Pınar Gamze Ebru Seda Ece Ecrin Defne Nehir Azra Asya Eylül Duru Mira Ela Ada Nisa Hiranur Beren Miray Zümra Lina Masal İpek İrem
        İnci İdil Işıl Işın Ilgın Irmak Itır Çağla Çiğdem Canan Damla Didem Dilara Fulya Funda Gonca Gül Gülay Güler Hande Hilal Jale Lale
        Meltem Mine Müge Nazlı Nermin Nesrin Neşe Nilgün Nil Nuray Oya Perihan Pelin Piraye Rana Selin Sema Serap Sıla Sıdıka Simge Suna
        Şebnem Şule Tülay Ümmü Ülkü Vildan Yonca Yeliz Zerrin Hasibe Amine Asude Asiye Sakine Safiye Naciye Hasret Bahar Nazik Naz
        Amin Yara Eşe Ayışın Nazile
        """,
    )
    private val last = words(
        """
        Yılmaz Kaya Demir Çelik Şahin Yıldız Yıldırım Öztürk Aydın Özdemir Arslan Doğan Kılıç Aslan Çetin Kara Koç Kurt Özkan Şimşek Polat
        Özcan Korkmaz Çakır Erdoğan Yavuz Can Acar Şen Aktaş Güler Yalçın Güneş Bozkurt Bulut Keskin Ünal Turan Gül Özer Işık Kaplan Avcı
        Sarı Tekin Taş Köse Yüksel Ateş Aksoy Coşkun Bilgin Uysal Ak As Al Er Öz Kar Karlı Karaca Kartal Koyuncu Koyun Koyunoğlu Topal Top
        Topçu Böcek Çakal Şişman Deli Delice Dal Sak Sakallı Aptullah Pekcan Biçer Bilir Bingöl Pusat Pala Göçmen Gözübüyük Oskay Ocak Okur
        Osmanoğlu Orusbay Tırpan Timur Turgutlu Tiryaki Erim Eren Erdem Akın Akman Amanoğlu İtmez İter Malkoç Malatyalı Sikorski Şık Öcal
        Çıplak Hıdır Hıncal Hırçın Namık Onursal Suzan Fakir Fuat Penbe Seksen Sezer Sönmez Kopuz Köprülü Esenoğlu İbrahimoğlu Gavaz Gümüş
        """,
    )

    private fun name(typed: String) = ClipName.check(typed).name?.text
    private fun refusal(typed: String) = ClipName.check(typed).refusal

    @Test fun realNamesAreFine() {
        assertTrue(first.toSet().size > 240)
        val others = listOf(
            "Alex", "Max", "Dick", "Niger", "Ångström", "François", "Zoë", "Søren", "Łukasz", "Əli", "Weiß", "Nguyễn", "Anne-Marie",
            "O'Neill", "D'Angelo", "McDonald", "Takeshita", "Rakshit", "Jean Pierre", "Ayşe'nin Annesi", "Yılmaz Ailesi", "Ayşe ve Ali",
            "Amina Korkmaz", "Amina Koyuncu", "Toros Bulut", "Toros Pusat", "Ahmet Şık", "Mahsa Amini", "Kofi Annan", "Ayşe Nur", "Mustafa K",
            "Amina Koyun", "Mina Koyuncu", "Kaan Çiğdem", "Kaancığım", "Hakancığım", "İslamcık", "Ayıcık", "Işık Erim", "Işık Timur",
            "Şıkoğlu", "Böke", "Öçal", "Dokuzoğlu", "Taşağıl", "Gül Taş Aksu", "Gül Taş Akın", "Ana Nisa", "Bob", "Margot", "Picasso",
            "Fukuda", "Assad", "Sikorska", "Gottfried", "Torospınar", "Karlı Ailesi", "Abbas Sönmez", "Götürücü", "Piçak",
            "Muhammed Amin Işık", "Ay Işın", "Yara Gün", "Yara Aksu", "Eşe Gün", "Mina Koyama", "Ayşe Dolu", "Katılmış", "Katılan", "Hitit",
            "Hırslı", "Kati Lin", "K Atilla",
        )
        for (name in first + last + others) assertEquals(name, name(name), "${refusal(name)}")
    }

    /** Two innocent words must not make a swear word together. Without `check`, as in the iOS test, where it would take long. */
    @Test fun everyFirstNameGoesWithEverySurname() {
        fun small(names: List<String>) = names.map { it.lowercase(TurkishLocale) to ClipName.fold(it) }
        val last = small(last)
        val refused = small(first).flatMap { one -> last.map { listOf(one, it) } }.filter { ClipName.isUnfit(it.map { word -> word.first }, it.map { word -> word.second }) }
        assertEquals(emptyList(), refused)
        assertTrue(ClipName.isUnfit(listOf("sik", "tir"), listOf("sik", "tir")))
    }

    @Test fun spacesAndCapitals() {
        for ((typed, name) in mapOf(
            "ışıl" to "Işıl", "ibrahim" to "İbrahim", "IŞIL" to "Işıl", "İBRAHİM" to "İbrahim", "Ibrahim" to "İbrahim", "IBRAHIM" to "İbrahim",
            "Ilhami" to "İlhami", "Islam" to "İslam", "Idris" to "İdris", "Inayet" to "İnayet", "Ibo" to "İbo", "Isfendiyar" to "İsfendiyar",
            "  ayşe   nur " to "Ayşe Nur", "ÇAĞRI" to "Çağrı", "şükrü" to "Şükrü", "ömer" to "Ömer", "ümit" to "Ümit", "Ian" to "Ian",
            "anne-marie" to "Anne-Marie", "o’neill" to "O'Neill", "AYŞE'NİN annesi" to "Ayşe'nin Annesi", "McDonald" to "McDonald",
            "Ayşe Ve Ali" to "Ayşe ve Ali", "Ayşe-" to "Ayşe", "'Ayşe'" to "Ayşe", "Ayşe - Nur" to "Ayşe Nur", "Ali--Can" to "Ali-Can",
            "Ays\u0327e" to "Ayşe", "Ay\u200Bşe\u200E" to "Ayşe", "Ayşe\u00A0Nur\n" to "Ayşe Nur", "a" to null, "" to null,
        )) assertEquals(name, name(typed), typed)
    }

    @Test fun nothingTypedIsNoMistake() {
        for (typed in listOf("", " ", "\n", "-", " ' ")) assertEquals(ClipName.Check(name = null, refusal = null), ClipName.check(typed), typed)
    }

    @Test fun onlyAFewLetters() {
        for (typed in listOf(
            "Ayşe1", "Ayşe!", "Ali, seni", "Ayşe ❤️", "ali@site", "http://a.b", "Али", "عمر", "Ａｌｉ", "A\u0336li", "Ali_Can", "“Ali”",
        )) assertEquals(ClipName.Refusal.LETTERS, refusal(typed), typed)
        assertEquals(ClipName.Refusal.TOO_SHORT, refusal("A"))
        assertEquals(ClipName.Refusal.TOO_SHORT, refusal("a-"))
        assertNull(refusal("Su"))
        assertNull(refusal("Abdurrahman Muhammed Can"), "24")
        assertEquals(ClipName.Refusal.TOO_LONG, refusal("Abdurrahman Muhammed Emin"), "25")
        assertEquals(ClipName.Refusal.TOO_LONG, refusal("Yarın bize gel olur"), "four words")
        assertEquals(ClipName.Refusal.TOO_LONG, refusal("Ali ".repeat(50_000)))
    }

    @Test fun noSwearWords() {
        val single = words(
            """
        am amk AMK aq amq amına amcık amcığa amk'ye sik SİK siktir sİkTiR siiiktiiir siqtir sikdir hassiktir sikeyim sikerim sikiş sikik
        göt GÖT götveren götün piç PİÇ piçin pıç oç orospu Orospu OROSPU oruspu orosbu orrospuu piçkurusu yarak yarrak yarrağım taşak daşşak
        ibne ipne İBNE gavat godoş puşt kahpe kaltak sürtük fahişe kaşar pezevenk pezeveng yavşak kancık ananı anan ananısikeyim avradını
        salak aptal gerizekalı gerzek mal manyak dangalak şerefsiz haysiyetsiz namussuz onursuz pislik bok it köpek eşek eşşek
        eşşoğlueşek domuz öküz hayvan ayı kıro sapık tecavüzcü katil terörist Allah şeytan azrail ölüm pkk fetö hitler penis porno sex
        fuck FUCK fuuuck fucker motherfucker shit bitch asshole ass cunt whore slut nigger nigga faggot bastard pussy dickhead wanker
        Amınakoduğum Amınakodum Aminakodum aminakodugum AMINAKOYIM amcıkağızlı Amınoğlu Piçoğlu piçoğlupiç PİÇLER Kahpeoğlu Puştoğlu
        Gavatoğlu Yarrakkafa Yarrakkafalı yarrağımı Götkafa Götlük götten sikkafalı sikiyorum siktiğimin sqerim ananıskm Bokkafa Şıllık
        Yosma taşağım salağım yavşağın Gerizekalılar manyaksın şerefsizoğlu itoğluit eşşekoğlu Aliorospu Orospuali Ayşesalak Alipiç Piçali Aligötü Blowjob
        bitches
        Siğtir Sigtir Sihtir Sictir Sikdiğimin Sıçtığımın Cocks Retards Fags Naziler Teröristler Katiller Hırsızlar Pkklı Hitlerci Hırsız
            """,
        )
        val apart = listOf(
            "s ik", "s i k", "si-k", "s'ik", "am k", "a m k", "or ospu", "oros pu", "sik tir git", "siktir git", "geri zekalı", "Ali salak",
            "salak Ali", "orospu çocuğu", "amına koyayım", "amina koyim", "it oğlu it", "o ç", "piç kurusu", "göt lek", "f u ck",
            "fuck you", "ass hole", "Ayşe'nin götü", "sıçan-bok", "ananı sikeyim", "s\u200Bik", "ş erefsiz",
            "Amina Kodum", "Amina Koydum", "Amina Koyduk", "Amina Koy", "Amina Kodugumun", "AMINA KODUM", "amina-koyim", "Mina Koyim",
            "Onur Amina Kodum", "am ınakodum", "amına sokayım", "amuna goyim", "piç oğlu", "Ali Piçoğlu", "malın teki", "ibnenin evladı",
            "geri zekalısın", "gav atoğlu", "yarrağımı ye", "Siktirgit Ali", "Suck My Dick", "Fuk You", "fak yu", "my dick",
            "Mına Koyum", "Mina Koyum", "Amna Koyum", "Amina Koyum", "Amina Koycam", "Amina Koyucam", "Amina Sokam", "Amina Sokucam",
            "Siğtir Git", "Sigtir Git", "Sihtir Git", "Sictir Git", "Amini Sikeyim", "Ağzına Sıçtığım", "Ağzına Sıçam", "Annenin Ami",
            "Bacinin Ami", "Annenin Amı", "Ermeni Dölü",
        )
        for (typed in single + apart) assertEquals(ClipName.Refusal.UNFIT, refusal(typed), typed)
    }

    // What is said with them

    private val now = TestClock.date(20)

    private fun clip(recipient: ClipRecipient, receiver: String = "", sender: String = ""): WeatherClip {
        val tomorrow = DailyForecast(date = TestClock.date(0, day = 15), minTemperature = 8.0, maxTemperature = 15.0, condition = WeatherCondition.CLOUDY)
        val snapshot = TestClock.snapshot(emptyList(), now = now, daily = listOf(tomorrow))
        return assertNotNull(WeatherClipEngine().clip(snapshot, recipient, now, ClipName.check(receiver).name, ClipName.check(sender).name))
    }

    @Test fun bothNames() {
        val weather = "Yarın İstanbul'da hava bulutlu, en fazla 15 derece."
        val advice = "Güzel bir gün seni bekliyor!"
        val expected = mapOf(
            ClipRecipient.EVERYONE to listOf("Merhaba Ayşe, ben Pofuduk!", "Onur selam gönderdi!", weather, advice),
            ClipRecipient.MOTHER to listOf("Anneciğim, merhaba!", "Onur sana selam gönderdi!", weather, advice, "Onur seni çok seviyor!"),
            ClipRecipient.FATHER to listOf("Babacığım, merhaba!", "Onur sana selam gönderdi!", weather, advice, "Onur seni çok seviyor!"),
            ClipRecipient.LOVED_ONE to listOf("Canım Ayşe, merhaba!", "Onur sana selam gönderdi!", weather, advice, "Onur seni çok seviyor!"),
            ClipRecipient.FRIEND to listOf("Canım arkadaşım Ayşe, merhaba!", "Onur sana selam gönderdi!", weather, advice, "Kendine iyi bak!"),
        )
        assertEquals(ClipRecipient.entries, expected.keys.toList())
        for ((recipient, sentences) in expected) assertEquals(sentences + recipient.invitation, clip(recipient, "ayşe", "onur").sentences)
        assertEquals(listOf(ClipRecipient.EVERYONE, ClipRecipient.LOVED_ONE, ClipRecipient.FRIEND), ClipRecipient.entries.filter { it.takesName })
    }

    @Test fun oneNameOrNone() {
        val named = clip(ClipRecipient.LOVED_ONE, receiver = "Ayşe").sentences
        assertEquals("Canım Ayşe, merhaba!", named.first())
        assertEquals(listOf("Seni çok seviyorum!", ClipRecipient.LOVED_ONE.invitation), named.takeLast(2))
        assertEquals(listOf("Merhaba, ben Pofuduk!", "Onur selam gönderdi!"), clip(ClipRecipient.EVERYONE, sender = "Onur").sentences.take(2))
        val today = listOf("Merhaba, ben Pofuduk!", "Anneciğim, merhaba!", "Babacığım, merhaba!", "Canım, merhaba!", "Canım arkadaşım, merhaba!")
        for ((recipient, greeting) in ClipRecipient.entries.zip(today)) {
            val sentences = clip(recipient).sentences
            assertEquals(greeting, sentences.first())
            assertEquals(if (recipient == ClipRecipient.EVERYONE) 4 else 5, sentences.size)
        }
    }

    // The voice

    private fun spoken(sentence: String): String {
        val text = SpokenWords.spoken(sentence).text
        val pieces = VoiceChunker.pieces(text, VoicePlayback.modelSpeed(1.0))
        assertTrue(pieces.isNotEmpty() && pieces.all { VoiceAlphabet.ids(it.text) != null }, sentence)
        return text
    }

    /** Nothing in between takes them for a unit, an abbreviation or the weather. */
    @Test fun theVoiceSaysTheNamesAsTheyAre() {
        // All five sentences for those near a word of the weather, one of them for every other name.
        val near = listOf("Kar", "Karlı", "Ahmet Karlı", "Karlı Ailesi", "Karlı Hanım", "Karlı ve Ayşe", "Ayşe ve Ali", "Yılmaz Ailesi", "Bulut", "Yağmur")
        (near + ((first + last).toSet() - near.toSet()).sorted()).forEachIndexed { i, typed ->
            val name = assertNotNull(ClipName.check(typed).name)
            val small = typed.lowercase(TurkishLocale)
            listOf(
                ClipRecipient.EVERYONE.greeting(name) to "merhaba $small, ben pofuduk!",
                ClipRecipient.EVERYONE.regards(name) to "$small selam gönderdi!",
                ClipRecipient.LOVED_ONE.greeting(name) to "canım $small, merhaba!",
                ClipRecipient.LOVED_ONE.regards(name) to "$small sana selam gönderdi!",
                assertNotNull(ClipRecipient.LOVED_ONE.farewell(name)) to "$small seni çok seviyor!",
            ).forEachIndexed { j, (sentence, said) -> if (i < near.size || i % 5 == j) assertEquals(said, spoken(sentence)) }
        }
        assertEquals("merhaba anne marie, ben pofuduk!", spoken("Merhaba Anne-Marie, ben Pofuduk!"))
        assertEquals("ayşe'nin annesi selam gönderdi!", spoken("Ayşe'nin Annesi selam gönderdi!"))
    }

    /** Whatever letter a name may have, the voice has a sound for it. */
    @Test fun theVoiceKnowsEveryLetterOfAName() {
        val typed = ('A'..'\u1EFF').mapNotNull { name("${it}ay$it") }
        for (name in typed) assertTrue(spoken("Merhaba $name, ben Pofuduk!").endsWith(", ben pofuduk!"), name)
        assertTrue(typed.size > 600)
        assertEquals(5, SpokenWords.spoken("Merhaba Ayşe Nur, ben Pofuduk!").words.size)
    }
}
