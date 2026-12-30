package com.pofuduk.core.matchday

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

data class Stadium(
    /** As shown and said: Turkish for the grounds in Turkey. */
    val name: String,
    val lat: Double,
    val lon: Double,
    val timezone: String,
    /** Other names a fixture may use for it ("Şükrü Saracoğlu Stadium"). */
    val aliases: List<String> = emptyList(),
)

data class Club(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val stadium: Stadium,
    /** One to three, the main one first; empty when the table has none for it. */
    val colors: List<ClubColor> = emptyList(),
)

/** A club found by [ClubCatalog.lookup]; [approximate] is true when only a prefix of its name matched. */
data class ClubMatch(val club: Club, val approximate: Boolean)

/** The clubs the app knows, with their grounds. Names are compared folded ([ClubName.fold]). */
class ClubCatalog(val clubs: List<Club>) {
    /** Per club (same index as [clubs]): its name and aliases, folded, empty ones and repeats left out. */
    private val keys: List<List<String>> = clubs.map { club ->
        val own = ArrayList<String>()
        for (name in listOf(club.name) + club.aliases) {
            val folded = ClubName.fold(name)
            if (folded.isNotEmpty() && folded !in own) own += folded
        }
        own
    }
    private val byId: Map<String, Club> = HashMap<String, Club>().also { map -> clubs.forEach { map.putIfAbsent(it.id, it) } }
    private val stadiums: Map<String, Stadium> = HashMap<String, Stadium>().also { map ->
        for (club in clubs) {
            for (name in listOf(club.stadium.name) + club.stadium.aliases) {
                ClubName.fold(name).takeIf { it.isNotEmpty() }?.let { map.putIfAbsent(it, club.stadium) }
            }
        }
    }

    /** The club [name] stands for, or null: see [lookup]. */
    fun match(name: String): Club? = lookup(name)?.club

    /**
     * The club a source calls [name]: the one whose name or alias folds to the same text; if none, the one club whose
     * folded name or alias starts with it (at least [MIN_PREFIX] characters). Two different clubs that fit equally well
     * are ambiguous and give null: a wrong stadium is worse than none. The result says whether it was exact.
     */
    fun lookup(name: String): ClubMatch? {
        val wanted = ClubName.fold(name)
        if (wanted.isEmpty()) return null
        val exact = clubs.indices.filter { wanted in keys[it] }
        if (exact.size == 1) return ClubMatch(clubs[exact[0]], approximate = false)
        if (exact.size > 1) return null
        if (wanted.codePointCount(0, wanted.length) < MIN_PREFIX) return null
        val prefixed = clubs.indices.filter { index -> keys[index].any { it.startsWith(wanted) } }
        return if (prefixed.size == 1) ClubMatch(clubs[prefixed[0]], approximate = true) else null
    }

    /**
     * Clubs for a picker: those with a name or alias that starts with [prefix] (folded), then those with a later word that
     * does ("madrid": Real Madrid), each group in catalog order and each club once. An empty prefix lists all.
     */
    fun search(prefix: String): List<Club> {
        val wanted = ClubName.fold(prefix)
        if (wanted.isEmpty()) return clubs.toList()
        val (first, others) = clubs.indices.partition { index -> keys[index].any { it.startsWith(wanted) } }
        val later = others.filter { index -> keys[index].any { " $wanted" in it } }
        return (first + later).map { clubs[it] }
    }

    fun club(byId: String): Club? = this.byId[byId]

    /** The stadium whose name or alias equals [named] when folded (the first one in catalog order), or null for a blank name. */
    fun stadium(named: String): Stadium? = stadiums[ClubName.fold(named)]

    companion object {
        const val MIN_PREFIX = 4

        /**
         * `{"clubs":[{"id","name","aliases","colors"?,"stadium":{"name","aliases"?,"lat","lon","timezone"}}]}`. Text is trimmed. A file that is not
         * JSON of that shape is [MatchDayException.MalformedJson]; one club without an id, name or stadium name, with a
         * latitude outside -90..90, a longitude outside -180..180, no time zone, or `aliases` that is not a list of text
         * refuses the whole file with [MatchDayException.InvalidClub] (its id, or "#" and its position when it has none).
         * Missing `aliases` mean none; so do stadium `aliases` that are not a list of text (they only help to find it) and
         * `colors` that are not one to three of "#RRGGBB" (they are only a scarf).
         */
        fun decode(json: String): ClubCatalog = MatchDayJson.guarded {
            val root = MatchDayJson.parseObject(json)
            val list = root["clubs"] as? JsonArray ?: throw MatchDayException.MalformedJson()
            val raw = list.map { it as? JsonObject ?: throw MatchDayException.MalformedJson() }
            ClubCatalog(raw.mapIndexed { index, club -> decodeClub(index, club) })
        }

        fun decode(data: ByteArray): ClubCatalog = decode(data.toString(Charsets.UTF_8))

        // A field of the wrong type counts as missing, so the error still names the club.
        private fun JsonElement?.text(): String? =
            (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trimSpacesAndNewlines()

        private fun JsonElement?.number(): Double? =
            (this as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.doubleOrNull

        private fun decodeClub(index: Int, o: JsonObject): Club {
            val id = o["id"].text().orEmpty()
            fun invalid(): Nothing = throw MatchDayException.InvalidClub(id.ifEmpty { "#$index" })
            val name = o["name"].text()?.takeIf { it.isNotEmpty() }
            val stadium = o["stadium"] as? JsonObject
            val stadiumName = stadium?.get("name").text()?.takeIf { it.isNotEmpty() }
            val lat = stadium?.get("lat").number()?.takeIf { it.isFinite() && it in -90.0..90.0 }
            val lon = stadium?.get("lon").number()?.takeIf { it.isFinite() && it in -180.0..180.0 }
            val zone = stadium?.get("timezone").text()?.takeIf { it.isNotEmpty() }
            if (id.isEmpty() || name == null || stadiumName == null || lat == null || lon == null || zone == null) invalid()
            val aliases = when (val a = o["aliases"]) {
                null, is JsonNull -> emptyList()
                is JsonArray -> a.map { it.text() ?: invalid() }
                else -> invalid()
            }
            val stadiumAliases = (stadium?.get("aliases") as? JsonArray)?.map { it.text() }
                ?.takeIf { list -> list.all { it != null } }?.filterNotNull().orEmpty()
            val colors = (o["colors"] as? JsonArray)?.map { color -> (color as? JsonPrimitive)?.takeIf { it.isString }?.let { ClubColor.of(it.content) } }
                ?.takeIf { list -> list.size <= 3 && list.all { it != null } }?.filterNotNull().orEmpty()
            return Club(id, name, aliases, Stadium(stadiumName, lat, lon, zone, stadiumAliases), colors)
        }
    }
}
