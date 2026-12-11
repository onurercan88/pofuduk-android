package com.pofuduk.core.conversation

import com.pofuduk.core.util.secondsSince
import java.time.Instant

/**
 * Merges a parsed intent with conversation context (spec: WeatherIntentResolver).
 * "Yarın hava nasıl?" → "Peki yağmur var mı?" keeps "yarın"; a new date or city replaces context.
 */
class WeatherIntentResolver {
    fun resolve(intent: WeatherIntent, context: ResolvedQuery?): ResolvedQuery {
        val inherit = intent.isFollowUp && context != null
        val date = intent.date ?: if (inherit) context!!.date else DateReference.Today
        val dayPart = intent.dayPart ?: if (inherit && intent.date == null) context!!.dayPart else null
        val province = intent.province ?: if (inherit) context!!.province else null
        // "Yağmur var mı?" → "Peki akşam?": the evening is asked about the rain, not about the weather in general.
        val topic = if (inherit && !intent.hasTopic) context!!.topic else intent.topic
        return ResolvedQuery(topic, date, dayPart, province)
    }
}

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

    fun reset() {
        context = null
        contextTime = null
    }
}
