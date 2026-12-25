package com.pofuduk.core.conversation

import com.pofuduk.core.model.Place
import com.pofuduk.core.util.secondsSince
import java.time.Instant

/**
 * Merges a parsed intent with conversation context (spec: WeatherIntentResolver).
 * "Yarın hava nasıl?" → "Peki yağmur var mı?" keeps "yarın"; a new date or city replaces context.
 */
class WeatherIntentResolver {
    fun resolve(intent: WeatherIntent, context: ResolvedQuery?): ResolvedQuery {
        val inherit = intent.isFollowUp && context != null
        // "Yağmur var mı?" → "Peki akşam?": the evening is asked about the rain, not about the weather in general.
        val topic = if (inherit && !intent.hasTopic) context!!.topic else intent.topic
        // "Yarın hava nasıl?" → "Kar ne zaman yağacak?": asking when is not asking about tomorrow.
        val keepsDay = inherit && !(intent.asksWhen && topic.looksAheadWhenUndated)
        val date = intent.date ?: if (keepsDay) context!!.date else DateReference.Today
        val inheritsTime = keepsDay && intent.date == null && intent.dayPart == null && !intent.namesSpan
        val dayPart = if (inheritsTime) context!!.dayPart else intent.dayPart
        // A place named in the question replaces the one of the conversation. A name that is only a guess does not:
        // until the app finds it, the conversation's place stays.
        val namesPlace = intent.province != null || intent.namedPlace != null ||
            (intent.placeMention != null && !intent.placeMentionIsGuess)
        val province = if (namesPlace) intent.province else if (inherit) context!!.province else null
        val namedPlace = if (namesPlace) intent.namedPlace else if (inherit) context!!.namedPlace else null
        val datePhrased = intent.date != null || (keepsDay && context!!.datePhrased)
        return ResolvedQuery(
            topic, date, dayPart, province, namedPlace = namedPlace, placeMention = intent.placeMention,
            placeMentionIsGuess = intent.placeMentionIsGuess, datePhrased = datePhrased,
            dayPartInherited = inheritsTime && dayPart != null,
            later = if (inheritsTime) context!!.later else intent.later,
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
    private val parser = WeatherQueryParser()
    private val resolver = WeatherIntentResolver()

    fun interpret(text: String, now: Instant): ResolvedQuery {
        val t = contextTime
        if (t != null && now.secondsSince(t) > contextLifetimeSeconds) context = null
        val query = resolver.resolve(parser.parse(text), context)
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
