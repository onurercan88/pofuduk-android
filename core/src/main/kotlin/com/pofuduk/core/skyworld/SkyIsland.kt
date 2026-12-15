package com.pofuduk.core.skyworld

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.sqrt

/**
 * A point or direction in the Sky World's 3D space (metres; +x right, +y up, +z towards the camera).
 * Plain values so the rules stay testable without a renderer.
 */
data class SkyVec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(other: SkyVec3) = SkyVec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: SkyVec3) = SkyVec3(x - other.x, y - other.y, z - other.z)
    operator fun times(s: Float) = SkyVec3(x * s, y * s, z * s)

    val length: Float get() = sqrt(x * x + y * y + z * z)

    val normalized: SkyVec3
        get() {
            val l = length
            return if (l > 1e-6f) this * (1 / l) else SkyVec3(0f, 1f, 0f)
        }

    fun distanceTo(other: SkyVec3): Float = (this - other).length

    fun dot(other: SkyVec3): Float = x * other.x + y * other.y + z * other.z

    fun cross(o: SkyVec3): SkyVec3 = SkyVec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)

    companion object {
        val ZERO = SkyVec3(0f, 0f, 0f)

        fun lerp(a: SkyVec3, b: SkyVec3, t: Float): SkyVec3 = a + (b - a) * t
    }
}

/** The five mini games. Each one is its own module (rules in `skyworld/<Game>`); the island only names it. */
@Serializable
enum class SkyGame(val raw: String) {
    @SerialName("starCatcher") STAR_CATCHER("starCatcher"),
    @SerialName("waterCycle") WATER_CYCLE("waterCycle"),
    @SerialName("snowflakeWorkshop") SNOWFLAKE_WORKSHOP("snowflakeWorkshop"),
    @SerialName("stormEscape") STORM_ESCAPE("stormEscape"),
    @SerialName("rainbowRescue") RAINBOW_RESCUE("rainbowRescue");

    val island: SkyIsland
        get() = when (this) {
            STAR_CATCHER -> SkyIsland.SUN
            WATER_CYCLE -> SkyIsland.RAINFOREST
            SNOWFLAKE_WORKSHOP -> SkyIsland.SNOW
            STORM_ESCAPE -> SkyIsland.STORM
            RAINBOW_RESCUE -> SkyIsland.RAINBOW
        }

    val title: String
        get() = when (this) {
            STAR_CATCHER -> "Yıldız Avcısı"
            WATER_CYCLE -> "Su Döngüsü Macerası"
            SNOWFLAKE_WORKSHOP -> "Kar Tanesi Atölyesi"
            STORM_ESCAPE -> "Fırtınadan Kaçış"
            RAINBOW_RESCUE -> "Gökkuşağını Kurtar"
        }

    /** What the player does, in one or two sentences (the island card shows it). */
    val summary: String
        get() = when (this) {
            STAR_CATCHER -> "Pofuduk'la gökyüzünde süzül, yıldızları topla; fırtına bulutlarından ve balonlardan kaç."
            WATER_CYCLE -> "Minik bir su damlasına yardım et: buharlaş, yüksel, bulut ol, yağmur olup yeryüzüne dön."
            SNOWFLAKE_WORKSHOP -> "Kar tanesi parçalarını döndür, eşleştir, eksik parçayı bul; kristali tamamla."
            STORM_ESCAPE -> "Fırtına Vadisi'nde yıldırımlardan, dolu tanelerinden ve rüzgârdan kaç; yıldız topla."
            RAINBOW_RESCUE -> "Fırtınanın dağıttığı renkleri doğru sıraya diz ve gökkuşağını onar."
        }

    /** The game's one short line of what it teaches. */
    val topic: String
        get() = when (this) {
            STAR_CATCHER -> "Güneş ışığı ve güneş enerjisi"
            WATER_CYCLE -> "Su döngüsü"
            SNOWFLAKE_WORKSHOP -> "Kar kristalleri ve buz"
            STORM_ESCAPE -> "Yıldırım, dolu, rüzgâr ve fırtına"
            RAINBOW_RESCUE -> "Işığın kırılması ve gökkuşağı"
        }
}

/** The five islands around the Sky Square. All are open from the first minute (no lock, no payment). */
@Serializable
enum class SkyIsland(val raw: String) {
    @SerialName("sun") SUN("sun"),
    @SerialName("rainforest") RAINFOREST("rainforest"),
    @SerialName("snow") SNOW("snow"),
    @SerialName("storm") STORM("storm"),
    @SerialName("rainbow") RAINBOW("rainbow");

    val id: String get() = raw

    val displayName: String
        get() = when (this) {
            SUN -> "Güneş Adası"
            RAINFOREST -> "Yağmur Ormanı"
            SNOW -> "Karlı Dağlar"
            STORM -> "Fırtına Vadisi"
            RAINBOW -> "Gökkuşağı Adası"
        }

    val game: SkyGame
        get() = when (this) {
            SUN -> SkyGame.STAR_CATCHER
            RAINFOREST -> SkyGame.WATER_CYCLE
            SNOW -> SkyGame.SNOWFLAKE_WORKSHOP
            STORM -> SkyGame.STORM_ESCAPE
            RAINBOW -> SkyGame.RAINBOW_RESCUE
        }

    /** The atmosphere in a few words (also read out by TalkBack). */
    val atmosphere: String
        get() = when (this) {
            SUN -> "Sıcak, neşeli ve güneşli; sarı ve turuncu tonlar, parlayan yıldızlar."
            RAINFOREST -> "Şelaleler, yeşil bitkiler, minik su birikintileri ve yağmur."
            SNOW -> "Kar kaplı dağlar, buz mağaraları ve çam ağaçları."
            STORM -> "Mor ve koyu mavi bulutlar, parlak ama sevimli yıldırımlar."
            RAINBOW -> "Büyük bir gökkuşağı, renkli kristaller ve parlak bulutlar."
        }

    /** What Pofuduk wears while he is on this island (free, only for the visit). */
    val themedAccessories: List<SkyAccessory>
        get() = when (this) {
            SUN -> listOf(SkyAccessory.SUNGLASSES)
            RAINFOREST -> listOf(SkyAccessory.RAIN_COAT)
            SNOW -> listOf(SkyAccessory.SCARF, SkyAccessory.BEANIE)
            STORM -> listOf(SkyAccessory.UMBRELLA, SkyAccessory.STORM_SHIELD)
            RAINBOW -> listOf(SkyAccessory.RAINBOW_HAT)
        }

    /** The badge for finishing this island's game. */
    val badge: SkyBadge
        get() = when (this) {
            SUN -> SkyBadge.SUN
            RAINFOREST -> SkyBadge.CLOUD_STAR
            SNOW -> SkyBadge.SNOW_CRYSTAL
            STORM -> SkyBadge.STORM_MASTER
            RAINBOW -> SkyBadge.RAINBOW
        }
}

/**
 * How hard the games are. The player chooses it (never asked from age or birth date) and can change it at any time;
 * every game reads its numbers from here.
 */
@Serializable
enum class SkyDifficulty(val raw: String) {
    @SerialName("easy") EASY("easy"),
    @SerialName("adventure") ADVENTURE("adventure"),
    @SerialName("master") MASTER("master");

    val id: String get() = raw

    val title: String
        get() = when (this) {
            EASY -> "Rahat Keşif"
            ADVENTURE -> "Macera"
            MASTER -> "Usta"
        }

    val summary: String
        get() = when (this) {
            EASY -> "Süre baskısı yok, ipuçları var, kolay kontrol, yavaş tempo. Can kaybı yok."
            ADVENTURE -> "Standart süre ve hız, dengeli zorluk, üç can."
            MASTER -> "Hızlı engeller, az ipucu, zamana karşı bulmacalar, yüksek puan hedefleri."
        }

    val hasTimePressure: Boolean get() = this != EASY
    val canLoseLives: Boolean get() = this != EASY
    val offersHints: Boolean get() = this != MASTER

    /** A wrong answer is explained (not just marked) in Rahat Keşif. */
    val explainsMistakes: Boolean get() = this == EASY

    /** Games speed (falling things, moving obstacles). */
    val speedFactor: Double
        get() = when (this) {
            EASY -> 0.75
            ADVENTURE -> 1.0
            MASTER -> 1.3
        }

    /** Lives in the games that have them (null: none to lose). */
    val lives: Int? get() = if (canLoseLives) 3 else null

    companion object {
        val DEFAULT = ADVENTURE
    }
}

@Serializable
enum class SkyGraphicsQuality(val raw: String) {
    @SerialName("automatic") AUTOMATIC("automatic"),
    @SerialName("high") HIGH("high"),
    @SerialName("low") LOW("low");

    val id: String get() = raw

    val title: String
        get() = when (this) {
            AUTOMATIC -> "Otomatik"
            HIGH -> "Yüksek"
            LOW -> "Düşük (pil dostu)"
        }

    /** Share of the decorative particles and small clouds drawn (the game objects never change). */
    fun effectDensity(isLowPowerMode: Boolean): Double = when (this) {
        HIGH -> 1.0
        LOW -> 0.35
        AUTOMATIC -> if (isLowPowerMode) 0.35 else 0.8
    }
}
