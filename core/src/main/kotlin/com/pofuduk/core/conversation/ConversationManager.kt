package com.pofuduk.core.conversation

import com.pofuduk.core.model.Place
import com.pofuduk.core.util.foundationWeekday
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.secondsSince
import java.time.Instant
import java.time.ZoneId

/**
 * Merges a parsed intent with conversation context (spec: WeatherIntentResolver).
 * "Yarın hava nasıl?" → "Peki yağmur var mı?" keeps "yarın"; a new date or city replaces context.
 */
class WeatherIntentResolver {
    fun resolve(asked: WeatherIntent, context: ResolvedQuery?): ResolvedQuery {
        val inherit = asked.isFollowUp && context != null
        // "Yarın pikniğe gideceğiz, hava nasıl?" → "3 saat boyunca dışarıdayız, yağar mı?": tomorrow, not the next 3 hours.
        val intent = if (inherit && asked.isLength && context!!.namesOtherTime) asked.copy(date = null, dayPart = null, later = null) else asked
        // "Yağmur var mı?" → "Peki akşam?": the evening is asked about the rain, not about the weather in general.
        var topic = if (inherit && !intent.hasTopic) context!!.topic else intent.topic
        if (!intent.hasTopic && intent.topic == WeatherTopic.RAIN_TIMING) {
            // "Kaçta?" asks about the rain just told; alone it asks about nothing.
            topic = when {
                !inherit -> WeatherTopic.UNKNOWN
                topic == WeatherTopic.RAIN || topic == WeatherTopic.UMBRELLA -> WeatherTopic.RAIN_TIMING
                else -> topic
            }
        }
        // "Yarın hava nasıl?" → "Kar ne zaman yağacak?": asking when is not asking about tomorrow.
        val keepsDay = inherit && !(intent.asksWhen && topic.looksAheadWhenUndated)
        var date = intent.date ?: if (keepsDay) context!!.date else DateReference.Today
        // "Cumaya kadar hava nasıl?" → "Peki akşam?": this evening. Several days are told without their hours.
        if (intent.date == null && intent.dayPart != null && date is DateReference.Days) date = DateReference.Today
        val inheritsTime = keepsDay && intent.date == null && intent.dayPart == null
        var dayPart = if (inheritsTime) context!!.dayPart else intent.dayPart
        var later = if (inheritsTime) context!!.later else intent.later
        // "Yarın akşam yağmur var mı?" → "Peki 9'da?": still the evening.
        val next = intent.later as? LaterTime.Next
        val before = context?.dayPart
        if (keepsDay && intent.date == null && next?.every == 12 && before != null) {
            intent.dayPart?.inTheEveningOf(before)?.let { part ->
                dayPart = part
                later = if (part.span.first < 24) LaterTime.Next(every = 24, minute = next.minute) else null
            }
        }
        // A place named in the question replaces the one of the conversation. A name that is only a guess does not:
        // until the app finds it, the conversation's place stays.
        val namesPlace = intent.province != null || intent.namedPlace != null ||
            (intent.placeMention != null && !intent.placeMentionIsGuess)
        val province = if (namesPlace) intent.province else if (inherit) context!!.province else null
        val namedPlace = if (namesPlace) intent.namedPlace else if (inherit) context!!.namedPlace else null
        val datePhrased = intent.date != null || (keepsDay && context!!.datePhrased)
        var earlier = if (keepsDay && intent.date == null) context!!.earlier else emptyList()
        if (keepsDay && intent.date == null && !inheritsTime) context!!.dayPart?.let { earlier = earlier + EarlierTime(it, context.later) }
        return ResolvedQuery(
            topic, date, dayPart, province, namedPlace = namedPlace, placeMention = intent.placeMention,
            placeMentionIsGuess = intent.placeMentionIsGuess, datePhrased = datePhrased,
            dayPartInherited = inheritsTime && dayPart != null,
            later = later, earlier = earlier,
        )
    }
}

/** A question with its name looked up. [missing]: a sure name nothing was found under. */
data class LookedUpQuery(val query: ResolvedQuery, val missing: String? = null)

/** Holds the short-term conversation context. Context expires after [contextLifetimeSeconds]. */
class ConversationManager(var contextLifetimeSeconds: Double = 10.0 * 60) {
    var context: ResolvedQuery? = null
        private set
    private var contextTime: Instant? = null
    private val resolver = WeatherIntentResolver()

    /** [timeZone]: which day of the week it is, for "yarın akşam ve pazar sabah". */
    fun interpret(text: String, now: Instant, timeZone: ZoneId = ZoneId.systemDefault()): ResolvedQuery {
        val t = contextTime
        if (t != null && now.secondsSince(t) > contextLifetimeSeconds) context = null
        val query = resolver.resolve(WeatherQueryParser(now.foundationWeekday(timeZone), now.hour(timeZone)).parse(text), context)
        // A greeting or an unmatched question must not wipe out what "Peki akşam?" would refer to.
        if (!query.topic.isSmallTalk) {
            context = query
            contextTime = now
        }
        return query
    }

    /**
     * The app looked up the name a question mentioned: the conversation goes on with that place ("Peki yarın?").
     * When none was found, what was in effect stays (nothing for a sure name, the earlier place for a guess).
     */
    fun resolveMention(place: Place?) {
        val current = context ?: return
        if (current.placeMention == null) return
        context = current.copy(
            placeMention = null, placeMentionIsGuess = false,
            namedPlace = place ?: current.namedPlace, province = if (place != null) null else current.province,
        )
    }

    /**
     * "Kadıköy'de hava nasıl?": no offline list knows the name, so [find] looks it up ([PlaceLookup]). When nothing
     * matches a sure name, [LookedUpQuery.missing] carries it, so the answer says so instead of speaking for another
     * place; a word that was only a guess ("piknik için") is dropped and the question answered as it is.
     */
    suspend fun lookUp(query: ResolvedQuery, find: suspend (mention: String, exactly: Boolean) -> Place?): LookedUpQuery {
        val mention = query.placeMention ?: return LookedUpQuery(query)
        val guess = query.placeMentionIsGuess
        val place = find(mention, guess)
        resolveMention(place)
        var asked = query.copy(placeMention = null, placeMentionIsGuess = false)
        if (place != null) asked = asked.copy(namedPlace = place, province = null)
        return LookedUpQuery(asked, missing = if (place == null && !guess) mention else null)
    }

    fun reset() {
        context = null
        contextTime = null
    }
}
