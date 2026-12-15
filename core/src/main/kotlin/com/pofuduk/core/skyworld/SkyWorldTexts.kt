package com.pofuduk.core.skyworld

import java.util.Locale
import kotlin.math.max

/** One short card of what a game teaches. Plain, careful sentences: nothing is promised that is not known. */
data class SkyInfoCard(val id: String, val title: String, val text: String)

/**
 * Everything Pofuduk says in the Sky World. Spoken lists are exactly what is shown as the caption. Nothing here shames
 * a player; a miss is met with encouragement or an explanation.
 */
object SkyWorldTexts {
    private val TURKISH: Locale = Locale.forLanguageTag("tr-TR")

    const val WORLD_TITLE = "Pofuduk'un Gökyüzü Dünyası"
    const val SQUARE_TITLE = "Gökyüzü Meydanı"

    // Invitation (home screen)

    val invitation = listOf(
        "Hey!", "Sana göstermek istediğim çok güzel bir yer var.",
        "Benimle Gökyüzü Dünyası'nı keşfetmek ister misin?",
    )
    const val ACCEPT_BUTTON = "Hadi keşfedelim!"
    const val DECLINE_BUTTON = "Şimdi değil"
    val declined = listOf("Tamam! Ne zaman istersen buradayım.", "Gökyüzü Dünyası seni bekleyecek.")
    val accepted = listOf("Yaşasın! Hadi gidelim!")

    /** On the loading picture while the world is made (shown, not spoken). */
    const val LOADING = "Gökyüzü Dünyası hazırlanıyor…"

    /** The older, smaller game stays one tap away in the same bubble. */
    const val QUICK_GAME_BUTTON = "Hızlı oyun: Hava Macerası"

    // Square

    val welcome = listOf(
        "Gökyüzü Meydanı'na hoş geldin!",
        "Etrafımızda beş yüzen ada var. Birine dokun, oraya birlikte gidelim.",
    )
    val welcomeBack = listOf("Tekrar hoş geldin!", "Bugün hangi adaya gidelim?")
    val backToSquare = listOf("Meydana döndük. Başka bir ada seçebilirsin.")

    /** Back on the island's card after a round there. */
    val afterGame = listOf("Bir daha oynayalım mı?", "İstersen meydana dönüp başka bir ada seçebiliriz.")
    const val EXIT_BUTTON = "Ana ekrana dön"
    const val PLAY_BUTTON = "Oyna"
    const val LIST_TITLE = "Adalar"
    const val BEST_SCORE_LABEL = "En yüksek puan"
    const val NO_SCORE_YET = "Henüz yok"

    fun islandIntro(island: SkyIsland): List<String> = when (island) {
        SkyIsland.SUN -> listOf("Burası Güneş Adası!", "Sıcacık bir yer. Parlayan yıldızları toplayacağız.")
        SkyIsland.RAINFOREST -> listOf("Burası Yağmur Ormanı!", "Minik bir su damlasının yolculuğuna yardım edeceğiz.")
        SkyIsland.SNOW -> listOf("Burası Karlı Dağlar!", "Kar tanesi parçalarını birleştireceğiz. Üşüme, atkım bende!")
        SkyIsland.STORM -> listOf("Burası Fırtına Vadisi!", "Biraz gürültülü ama çok eğlenceli. Hazırsan yıldırımlardan kaçalım!")
        SkyIsland.RAINBOW -> listOf("Burası Gökkuşağı Adası!", "Fırtına renkleri dağıtmış. Onları yerine koymamıza yardım eder misin?")
    }

    // In games (every game)

    /** An island whose game is not ready yet says so honestly. */
    fun comingSoon(game: SkyGame): List<String> =
        listOf("${game.title} çok yakında hazır olacak!", "Şimdilik öteki adalar seni bekliyor.")

    const val HINT_OFFER = "İpucu ister misin?"
    const val PAUSED = "Biraz dinlenelim mi?"
    const val RESUME = "Devam et"
    const val QUIT = "Meydana dön"
    const val PLAY_AGAIN = "Tekrar oyna"

    val praise = listOf("Harika gidiyorsun!", "Çok güzel!", "Süpersin!", "Tam isabet!")
    val encouragement = listOf(
        "Olsun, bir daha deneyelim!", "Çok yaklaştın, tekrar deneyelim mi?",
        "Her denemede biraz daha iyi oluyoruz!",
    )

    fun result(completed: Boolean, tier: SkyTier): List<String> {
        if (!completed) return listOf("Bu kez olmadı ama güzel denedin.", "İstersen birlikte bir daha deneyelim.")
        return when (tier) {
            SkyTier.GOLD -> listOf("Muhteşem! Hiç takılmadan başardın.", "Seninle oynamak çok güzel!")
            SkyTier.SILVER -> listOf("Çok güzel! Başardık.", "Bir dahaki sefere daha da iyi olabilir.")
            else -> listOf("Başardık! Birlikte çok güzel iş çıkardık.")
        }
    }

    fun newBadge(badge: SkyBadge): List<String> = listOf("Yeni bir rozet kazandın: ${badge.displayName}!")

    /** Said with a new accessory and written on the result card. */
    const val WEAR_HINT = "İstersen karakter ekranından takabilirsin."

    fun newAccessory(item: SkyAccessory): List<String> = listOf("Yeni bir aksesuar açtın: ${item.displayName}!", WEAR_HINT)

    fun levelUp(level: Int): List<String> = listOf("Seviye atladın! Şimdi $level. seviyedesin.")

    /** What Pofuduk adds after a round's words when something new was earned (nothing new: nothing to add). */
    fun rewardNews(outcome: SkyRewardOutcome, result: SkyGameResult): List<String> {
        val lines = mutableListOf<String>()
        if (SkyScoreGoal.isReached(result)) lines += GOAL_REACHED_LINE
        lines += outcome.newBadges.flatMap { newBadge(it) }
        lines += outcome.newAccessories.map { newAccessory(it)[0] }
        outcome.newAccessories.firstOrNull()?.let { lines += newAccessory(it).drop(1) }
        if (outcome.leveledUp) lines += levelUp(outcome.levelAfter)
        return lines
    }

    /** Said with TalkBack on in the flying games. */
    const val GUIDE_RULE = "TalkBack açıkken yolu söylerim: söylediğim yöne bir kez dokun, boşluğa gideriz."

    // Usta's score goal

    fun goalRule(points: Int): String = "Usta hedefi: $points puan."
    const val GOAL_REACHED_LINE = "Usta hedefine ulaştın!"

    /**
     * How long words said during a round stay on screen: at least four seconds, longer for longer lines (about thirteen
     * characters a second, an easy reading pace).
     */
    fun captionSeconds(lines: List<String>): Double = max(4.0, lines.joinToString(" ").length / 13.0)

    // Storm Valley

    val stormRules = listOf(
        "Parmağını sağa sola sürükle ya da oklara dokun.",
        "Yıldırımın düşeceği yer önce parlar: oradan uzaklaş.",
        "Dolu tanelerinden ve gezgin bulutlardan kaç.",
        "Yıldız, güneş, şemsiye kalkanı ve koruyucu enerji topla.",
    )
    val stormStart = listOf("Fırtına Vadisi'nde hazır mıyız?", "Yıldırımlar çok gürültülü ama merak etme, ben yanındayım!")
    const val STORM_WARNING = "Dikkat!"
    val stormShieldGained = listOf("Şemsiye kalkanı! Bir kez korur.")
    val stormShieldUsed = listOf("Kalkanım seni korudu!")
    val stormHit = listOf("Hop! Sorun değil.")
    val stormEnergyGained = listOf("Koruyucu enerji! Kısa süre korunuyorsun.")

    /** Said after a bump in a mode with lives, so a lost one is heard and read, not only seen. */
    fun livesLeft(count: Int): String = "$count can kaldı."
    const val STORM_DISCLAIMER = "Oyundaki yıldırımlar kurgusaldır; gerçek bir hava uyarısı değildir."

    val stormInfoCards = listOf(
        SkyInfoCard(
            "storm.lightning", "Yıldırım nedir?",
            "Yıldırım, fırtına bulutlarında biriken elektriğin boşalmasıdır. Önce çakar, sonra gök gürültüsünü duyarız.",
        ),
        SkyInfoCard(
            "storm.hail", "Dolu nasıl oluşur?",
            "Güçlü fırtına bulutlarında buz tanecikleri yükselip alçalarak büyüyebilir. Yeterince ağırlaşınca dolu olarak yere düşer.",
        ),
        SkyInfoCard(
            "storm.wind", "Rüzgâr neden eser?",
            "Rüzgâr, havanın yüksek basınçlı yerden alçak basınçlı yere doğru hareketidir.",
        ),
        SkyInfoCard(
            "storm.storm", "Fırtına nedir?",
            "Fırtına; kuvvetli rüzgâr, yağmur ya da dolu ve bazen yıldırımla birlikte gelen şiddetli hava olayıdır.",
        ),
        SkyInfoCard(
            "storm.safety", "Gerçek fırtınada ne yapmalı?",
            "Gerçek bir fırtınada kapalı ve sağlam bir yerde kal; ağaç altında ve açık alanda bekleme. Resmî uyarılar için Meteoroloji'nin duyurularına bak.",
        ),
    )

    /** A short spoken line for each info card, shown while a round loads or after it. */
    fun stormFact(index: Int): SkyInfoCard = stormInfoCards[wrap(index, stormInfoCards.size)]

    // Sun Island

    val starRules = listOf(
        "Parmağını istediğin yöne sürükle ya da oklara dokun.",
        "Yıldızları ve güneş parçacıklarını topla; yıldız dizisi açık yolu gösterir.",
        "Fırtına bulutlarından, balonlardan ve uçurtmalardan uzak dur.",
        "Gökkuşağını yakalarsan puanlar bir süre ikiye katlanır.",
    )
    val starStart = listOf("Güneş Adası'nda yıldız avı!", "Parlayan yıldızları birlikte toplayalım.")
    val starRainbow = listOf("Gökkuşağı zamanı! Puanlar iki kat.")
    val starHit = listOf("Ups! Devam edelim.")

    /** What Pofuduk says when the flight is over. */
    fun starResult(completed: Boolean, tier: SkyTier): List<String> {
        if (!completed) return listOf("Biraz yorulduk ama güzel uçtuk.", "İstersen birlikte bir daha deneyelim.")
        return when (tier) {
            SkyTier.GOLD -> listOf("Muhteşem! Yıldızların çoğunu topladın.", "Gökyüzü pırıl pırıl!")
            SkyTier.SILVER -> listOf("Çok güzel! Bir sürü yıldız topladık.")
            else -> listOf("Başardık! Uçuşu birlikte tamamladık.")
        }
    }

    val starInfoCards = listOf(
        SkyInfoCard(
            "sun.star", "Güneş nedir?",
            "Güneş bir yıldızdır; bize en yakın yıldız. Dünya'yı ısıtır ve aydınlatır.",
        ),
        SkyInfoCard(
            "sun.plants", "Bitkiler ve güneş",
            "Bitkiler güneş ışığıyla kendi besinini üretir ve bu sırada havaya oksijen verir. Buna fotosentez denir.",
        ),
        SkyInfoCard(
            "sun.weather", "Güneş ve hava",
            "Güneş yeryüzünü her yerde aynı ısıtmaz. Bu sıcaklık farkı rüzgârların oluşmasında büyük rol oynar.",
        ),
        SkyInfoCard(
            "sun.energy", "Güneş enerjisi",
            "Güneş panelleri güneş ışığını elektriğe çevirir. Güneş enerjisi yenilenebilir bir enerjidir.",
        ),
        SkyInfoCard(
            "sun.safety", "Güneşte güvende kal",
            "Güneşe asla doğrudan bakma. Güneşli günlerde şapka tak, su iç ve ara sıra gölgede dinlen.",
        ),
    )

    fun starFact(index: Int): SkyInfoCard = starInfoCards[wrap(index, starInfoCards.size)]

    // Rain Forest

    val waterRules = listOf(
        "Pofuduk'un sorusunu oku ya da dinle, doğru cevaba dokun.",
        "Sonra parçaları sürükle ya da üstlerine dokun.",
        "Altı adımda damlamızın yolculuğunu tamamla, sonunda döngüyü sırala.",
    )
    const val WATER_CORRECT = "Doğru!"
    const val WATER_THINK_AGAIN = "Bir daha düşün."
    const val WATER_TIME_UP = "Süre doldu. Sorun değil, bir daha düşün."
    const val WATER_ORDER_PROMPT = "Şimdi yolculuğun adımlarını sırala. Güneş suyu ısıtınca ilk ne oldu, sonra ne oldu?"
    const val WATER_ORDER_HINT = "Damlamız önce ısındı, yükselip soğudu, sonra yağmur olup yere düştü."

    /** What Pofuduk says when the journey is over. */
    fun waterResult(completed: Boolean, tier: SkyTier): List<String> {
        if (!completed) return listOf("Güzel denedin! Damlamız seni bekliyor.", "İstersen birlikte bir daha deneyelim.")
        return when (tier) {
            SkyTier.GOLD -> listOf("Harika! Su döngüsünü baştan sona tamamladın.", "Damlamız çok mutlu!")
            SkyTier.SILVER -> listOf("Çok güzel! Damlamız yolculuğunu tamamladı.")
            else -> listOf("Başardık! Damlamız yuvasına döndü.")
        }
    }

    val waterInfoCards = listOf(
        SkyInfoCard(
            "water.cycle", "Su döngüsü nedir?",
            "Su buharlaşır, bulut olur, yağar ve yeniden toplanır. Bu yolculuk hiç durmadan sürer.",
        ),
        SkyInfoCard(
            "water.vapour", "Su buharı görünür mü?",
            "Hayır, su buharı görünmez bir gazdır. Gördüğümüz bulut ve sis, minik su damlacıkları ya da buz kristalleridir.",
        ),
        SkyInfoCard(
            "water.kinds", "Yağış çeşitleri",
            "Yağmur, kar ve dolu birer yağış çeşididir. Hangisinin yağacağı havanın sıcaklığına ve buluta bağlıdır.",
        ),
        SkyInfoCard(
            "water.plants", "Bitkiler de katılır",
            "Bitkiler kökleriyle su alır ve yapraklarından havaya su buharı verir. Buna terleme denir.",
        ),
        SkyInfoCard(
            "water.save", "Suyu koruyalım",
            "Dünya'daki suyun çok azı tatlı sudur. Dişlerini fırçalarken musluğu kapatarak sen de su tasarrufu yapabilirsin.",
        ),
    )

    fun waterFact(index: Int): SkyInfoCard = waterInfoCards[wrap(index, waterInfoCards.size)]

    // Snowy Mountains

    val snowRules = listOf(
        "Dört bulmacanın her birinde bir kar kristali tamamlayacağız.",
        "Dokunarak seç ve çevir; istersen parçaları sürükle.",
        "Biten kristali parmağınla çevirip farklı açılardan inceleyebilirsin.",
    )
    const val SNOW_CORRECT = "Harika, kristal tamam!"
    const val SNOW_THINK_AGAIN = "Bir daha düşün."
    const val SNOW_TIME_UP = "Süre doldu. Sorun değil, bir daha dene."
    const val SNOW_ARM_HINT = "Diğer kollara bir daha bak: nerede dal var, uzun mu kısa mı?"
    const val SNOW_MEMORY_HINT = "Kristale bir kez daha bakalım."
    const val SNOW_LOOK_PROMPT = "Bu kristale iyi bak. Sonra onu saklayacağız."
    const val SNOW_LINKED_RINGS = "Dikkat: bir halkayı çevirince dışındaki halka da döner."

    /** `place` is one of [SnowArm.placeNames]. */
    fun snowSymmetryHint(place: String): String = when (place) {
        "içte" -> "İçteki yere bir daha bak."
        "ortada" -> "Ortadaki yere bir daha bak."
        else -> "Dıştaki yere bir daha bak."
    }

    fun snowPrompt(puzzle: SnowPuzzle): String = when (puzzle) {
        SnowPuzzle.MISSING_ARM -> "Bu kristalin bir kolu eksik. Diğerlerine bak: hangisi oraya uyar?"
        SnowPuzzle.RINGS -> "Halkalar kaymış. Onları çevirip kolları yeniden hizala."
        SnowPuzzle.SYMMETRY ->
            "Kristalin bazı dalları kırılmış. Altı kol birbirinin aynısıydı: kalan izlere bak, düğmelere dokunup dalları değiştir ve kolu tamamla."
        SnowPuzzle.MEMORY -> "Gördüğün kristalin kolu hangisiydi?"
    }

    /** What a finished crystal teaches. */
    fun snowFactLine(puzzle: SnowPuzzle): String = when (puzzle) {
        SnowPuzzle.MISSING_ARM ->
            "Buzdaki su molekülleri altıgen düzende dizilir. Bu yüzden düzgün büyüyen kar kristalleri altı köşeli ya da altı kollu olur."
        SnowPuzzle.RINGS ->
            "Kar, donmuş yağmur damlası değildir. Bulutta su buharı minik bir taneciğin üstünde buza dönüşür ve kristal dışa doğru büyür."
        SnowPuzzle.SYMMETRY ->
            "Kristalin şekli havanın sıcaklığına ve nemine bağlıdır. Gerçek kristaller çoğu zaman biraz düzensizdir."
        SnowPuzzle.MEMORY ->
            "Su soğuyunca 0 derecede donabilir. Buz, sudan daha az yoğundur; bu yüzden suyun üstünde yüzer."
    }

    /** What Pofuduk says when the workshop closes. */
    fun snowResult(completed: Boolean, tier: SkyTier): List<String> {
        if (!completed) return listOf("Güzel denedin! Kristallerimiz seni bekliyor.", "İstersen birlikte bir daha deneyelim.")
        return when (tier) {
            SkyTier.GOLD -> listOf("Muhteşem! Dört kristali de tamamladın.", "Atölyemiz ışıl ışıl!")
            SkyTier.SILVER -> listOf("Çok güzel! Dört kristal de hazır.")
            else -> listOf("Başardık! Kristallerimiz tamam.")
        }
    }

    val snowInfoCards = listOf(
        SkyInfoCard(
            "snow.white", "Kar neden beyaz?",
            "Buzun kendisi saydamdır. Kar beyaz görünür, çünkü ışık pek çok buz yüzeyinden her yöne saçılır.",
        ),
        SkyInfoCard(
            "snow.blanket", "Kar bir battaniye gibi",
            "Kar tanelerinin arasında çok hava kalır. Bu yüzden kar örtüsü, altındaki toprağı ve bitkileri soğuktan korur.",
        ),
        SkyInfoCard(
            "snow.flake", "Kar tanesi nedir?",
            "Bir kar tanesi tek bir kristal ya da birbirine tutunmuş pek çok kristal olabilir.",
        ),
        SkyInfoCard(
            "snow.shapes", "Her kristal yıldız değil",
            "Kar kristalleri ince plaka, iğne ya da sütun biçiminde de olabilir.",
        ),
        SkyInfoCard(
            "snow.cold", "Sıfırın altında sıvı",
            "Bulutlardaki minik su damlaları bazen sıfırın altında bile sıvı kalabilir.",
        ),
    )

    fun snowFact(index: Int): SkyInfoCard = snowInfoCards[wrap(index, snowInfoCards.size)]

    // Rainbow Island

    val rainbowRules = listOf(
        "Dört bulmaca var; her biri gökkuşağının bir parçasını onarır.",
        "Her rengin bir şekli ve adı var.",
        "Kristallere dokunarak yerleştir.",
    )

    /** Said over the whole rainbow before the storm, so the order is seen and heard before it is asked. */
    const val RAINBOW_STORY =
        "Bak, gökkuşağının renkleri dıştan içe şöyle sıralanır: kırmızı, turuncu, sarı, yeşil, mavi, lacivert, mor."
    const val RAINBOW_STORM = "Eyvah, fırtına renkleri dağıttı!"
    const val RAINBOW_CORRECT = "Harika, bir parça onarıldı!"
    const val RAINBOW_THINK_AGAIN = "Bir daha düşün."
    const val RAINBOW_TIME_UP = "Süre doldu. Sorun değil, bir daha dene."
    const val RAINBOW_MEMORY_HINT = "Sıraya bir kez daha bakalım."
    const val RAINBOW_CLUE_HINT = "İşaretli ipucu tutmuyor."
    const val RAINBOW_LOOK_PROMPT = "Bu sıraya iyi bak. Sonra onu saklayacağız."
    const val RAINBOW_BESIDE_NOTE = "Bir renk ötekinin solunda bir yerdeyse, hemen yanında da olabilir."
    const val RAINBOW_SECOND_BOW = "Dikkat: bu, ikinci gökkuşağından bir parça. Onda renkler ters sıradadır."

    fun rainbowNameHint(color: RainbowColor): String = "Sıradaki renk: ${color.displayName}, ${color.shapeName} şekli."

    /** Only what it comes after, on the main rainbow. */
    fun rainbowNeighbourHint(color: RainbowColor): String {
        val before = RainbowColor.entries.getOrNull(color.ordinal - 1) ?: return "En dışta kırmızı vardır."
        val after = before.ablative
        return "${after.take(1).uppercase(TURKISH)}${after.drop(1)} sonra ${color.displayName} gelir."
    }

    fun rainbowPrompt(stage: RainbowStage): String = when (stage) {
        RainbowStage.ORDER -> "Kristalleri dıştan içe doğru sıraya diz."
        RainbowStage.MISSING -> "Gökkuşağından bir parça: soru işaretli yere hangi renk gelecek?"
        RainbowStage.MEMORY -> "Gördüğün kristallere aynı sırayla dokun."
        RainbowStage.CLUES -> "İpuçlarını oku ve kristalleri platformlara soldan sağa diz."
    }

    /** What a repaired quarter teaches. */
    fun rainbowFactLine(stage: RainbowStage): String = when (stage) {
        RainbowStage.ORDER ->
            "Güneş ışığı beyaz görünür ama içinde birçok renk vardır. Yağmur damlaları bu renkleri birbirinden ayırır."
        RainbowStage.MISSING ->
            "Gökkuşağında kırmızı en dışta, mor en içtedir. Renkler aslında yavaş yavaş birbirine karışır; yedi renk diye saymak bir alışkanlıktır."
        RainbowStage.MEMORY ->
            "Güneş ışığı damlaya girerken kırılır, damlanın arka yüzünden yansır ve çıkarken yeniden kırılır."
        RainbowStage.CLUES -> "Gökkuşağı görmek için Güneş arkanda, yağmur damlaları önünde olmalı."
    }

    /** What Pofuduk says when the rescue is over. */
    fun rainbowResult(completed: Boolean, tier: SkyTier): List<String> {
        if (!completed) return listOf("Güzel denedin! Renkler seni bekliyor.", "İstersen birlikte bir daha deneyelim.")
        return when (tier) {
            SkyTier.GOLD -> listOf("Muhteşem! Gökkuşağı tamamlandı.", "Gökyüzü yine rengârenk!")
            SkyTier.SILVER -> listOf("Çok güzel! Gökkuşağı yine gökyüzünde.")
            else -> listOf("Başardık! Gökkuşağını kurtardık.")
        }
    }

    val rainbowInfoCards = listOf(
        SkyInfoCard(
            "rainbow.circle", "Gökkuşağı aslında çemberdir",
            "Yerden bakınca genellikle yalnızca bir yay görürüz; uçaktan bakınca bazen tam bir çember görülebilir.",
        ),
        SkyInfoCard(
            "rainbow.second", "İkinci gökkuşağı",
            "Bazen dış tarafta, daha soluk ikinci bir gökkuşağı da görülür. Onda renklerin sırası terstir.",
        ),
        SkyInfoCard(
            "rainbow.own", "Herkesin gökkuşağı",
            "Her bakan, ışığı farklı damlalardan görür; yani herkes biraz farklı bir gökkuşağı görür.",
        ),
        SkyInfoCard(
            "rainbow.end", "Ucuna varılmaz",
            "Gökkuşağı bir yerde duran bir nesne değildir; sen yürüdükçe o da yer değiştirir.",
        ),
        SkyInfoCard(
            "rainbow.low", "Ne zaman görünür?",
            "Güneş alçakken, sabah ya da akşamüstü, gökkuşağı daha yüksek ve büyük görünür.",
        ),
    )

    fun rainbowFact(index: Int): SkyInfoCard = rainbowInfoCards[wrap(index, rainbowInfoCards.size)]

    // Why an answer was wrong (Rahat Keşif)

    fun snowWhy(puzzle: SnowPuzzle): String = when (puzzle) {
        SnowPuzzle.MISSING_ARM -> "Çünkü altı kol birlikte, aynı havada büyür; bu yüzden birbirine benzer."
        SnowPuzzle.RINGS -> "Çünkü buz altı köşeli dizilir; parçalar altı yönde de aynı yere oturur."
        SnowPuzzle.SYMMETRY -> "Çünkü simetride her kol ötekilerin aynısıdır: dallar aynı yerde ve aynı boydadır."
        SnowPuzzle.MEMORY -> "Çünkü altı kol birbirinin aynısıdır; tek bir kolu aklında tutman yeter."
    }

    fun rainbowWhy(stage: RainbowStage): String = when (stage) {
        RainbowStage.ORDER, RainbowStage.MISSING ->
            "Çünkü gökkuşağında renkler hep aynı sırayla dizilir: kırmızı en dışta, mor en içte."
        RainbowStage.MEMORY -> "Bu sıra her turda değişir; renkleri içinden art arda söylemek aklında tutmana yardım eder."
        RainbowStage.CLUES -> "Çünkü doğru sırada bütün ipuçları aynı anda tutar."
    }

    // Character screen

    const val CHARACTER_TITLE = "Pofuduk'u Hazırla"
    const val CHARACTER_EMPTY = "Henüz açılmış aksesuar yok. Oyunları oynadıkça burada birikecek."
    const val COLLECTION_TITLE = "Koleksiyon"
    const val BADGES_TITLE = "Rozetler"

    // Settings

    const val SETTINGS_TITLE = "Oyun Ayarları"
    const val DIFFICULTY_TITLE = "Zorluk"
    const val SOUND_TITLE = "Oyun sesleri ve konuşma"
    const val REDUCE_CAMERA_TITLE = "Kamera hareketini azalt"
    const val EASY_CONTROLS_TITLE = "Kolay kontrol"
    const val FLAT_VIEW_TITLE = "Düz görünüm (3D yerine)"
    const val QUALITY_TITLE = "Görsel kalite"

    // Daily

    const val DAILY_TITLE = "Bugünün mini görevleri"
    const val DAILY_NOTE = "İstersen yap; yapmazsan hiçbir şey kaybolmaz."

    private val allTiers = listOf(SkyTier.NONE, SkyTier.BRONZE, SkyTier.SILVER, SkyTier.GOLD)

    /** Every sentence above that Pofuduk can say (used by the tests that check the tone of the text). */
    val allSpoken: List<String>
        get() {
            val lines = mutableListOf<String>()
            lines += invitation + declined + accepted + welcome + welcomeBack + backToSquare + afterGame
            lines += SkyIsland.entries.flatMap { islandIntro(it) }
            lines += praise + encouragement
            lines += SkyGame.entries.flatMap { comingSoon(it) }
            lines += allTiers.flatMap { result(it != SkyTier.NONE, it) }
            lines += result(completed = false, tier = SkyTier.NONE)
            lines += SkyBadge.entries.flatMap { newBadge(it) }
            lines += SkyAccessory.entries.flatMap { newAccessory(it) }
            lines += levelUp(2) + listOf(GOAL_REACHED_LINE, GUIDE_RULE)
            lines += SnowPuzzle.entries.map { snowWhy(it) } + RainbowStage.entries.map { rainbowWhy(it) }
            lines += stormStart + stormShieldGained + stormShieldUsed + stormHit + stormEnergyGained + stormRules
            lines += listOf(livesLeft(1), livesLeft(2))
            lines += stormInfoCards.map { it.text }
            lines += starStart + starRainbow + starHit + starRules
            lines += allTiers.flatMap { starResult(it != SkyTier.NONE, it) }
            lines += starInfoCards.flatMap { listOf(it.title, it.text) }
            lines += waterRules + listOf(WATER_CORRECT, WATER_THINK_AGAIN, WATER_TIME_UP, WATER_ORDER_PROMPT, WATER_ORDER_HINT)
            lines += WaterStage.entries.flatMap { stage ->
                listOf(
                    stage.title, stage.question.prompt, stage.question.hint, stage.instruction, stage.explanation,
                    stage.question.answer.text,
                ) + stage.question.distractors.map { it.text }
            }
            lines += allTiers.flatMap { waterResult(it != SkyTier.NONE, it) }
            lines += waterInfoCards.flatMap { listOf(it.title, it.text) }
            lines += snowRules + listOf(
                SNOW_CORRECT, SNOW_THINK_AGAIN, SNOW_TIME_UP, SNOW_ARM_HINT, SNOW_MEMORY_HINT, SNOW_LOOK_PROMPT, SNOW_LINKED_RINGS,
            )
            lines += SnowArm.placeNames(3).map { snowSymmetryHint(it) }
            lines += SnowPuzzle.entries.flatMap { listOf(it.title, snowPrompt(it), snowFactLine(it)) }
            lines += allTiers.flatMap { snowResult(it != SkyTier.NONE, it) }
            lines += snowInfoCards.flatMap { listOf(it.title, it.text) }
            lines += rainbowRules + listOf(
                RAINBOW_STORY, RAINBOW_STORM, RAINBOW_CORRECT, RAINBOW_THINK_AGAIN, RAINBOW_TIME_UP,
                RAINBOW_MEMORY_HINT, RAINBOW_CLUE_HINT, RAINBOW_LOOK_PROMPT, RAINBOW_BESIDE_NOTE, RAINBOW_SECOND_BOW,
            )
            lines += RainbowColor.entries.flatMap { listOf(rainbowNameHint(it), rainbowNeighbourHint(it)) }
            lines += RainbowStage.entries.flatMap { listOf(it.title, rainbowPrompt(it), rainbowFactLine(it)) }
            lines += allTiers.flatMap { rainbowResult(it != SkyTier.NONE, it) }
            lines += rainbowInfoCards.flatMap { listOf(it.title, it.text) }
            lines += SkyGame.entries.map { it.summary }
            lines += SkyIsland.entries.map { it.atmosphere }
            return lines
        }

    private fun wrap(index: Int, size: Int): Int = ((index % size) + size) % size
}
