package com.pofuduk.core.matchday

import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.provider.WeatherException
import kotlinx.coroutines.CancellationException
import java.net.URLEncoder

/** Why the next match could not be had. The weather has its own `WeatherError`. */
enum class MatchDayError {
    NETWORK,

    /** The fixtures service has no data yet, is asked too often or fails for the moment. */
    NOT_READY,

    /** The service does not know this club (its club list is older than the app's). */
    UNKNOWN_CLUB,
    INVALID_RESPONSE;

    /** Short Turkish explanation for the user. */
    val turkishExplanation: String
        get() = when (this) {
            NETWORK -> "Maç bilgisine ulaşamadım. İnternet bağlantını kontrol edebilirsin."
            NOT_READY -> "Maç bilgisi şu an hazır değil, biraz sonra tekrar deneyelim."
            UNKNOWN_CLUB -> "Bu takımın maçlarını henüz takip edemiyorum."
            INVALID_RESPONSE -> "Maç bilgisi servisinden anlaşılır bir yanıt alamadım."
        }
}

/** Carries a [MatchDayError] (iOS throws the enum itself). Not a [MatchDayException]: that one is about unreadable data. */
class MatchDayFailure(val error: MatchDayError) : Exception(error.name)

interface NextMatchProvider {
    /** Throws [MatchDayFailure]. */
    suspend fun nextMatch(clubId: String): NextMatchResponse
}

/**
 * `GET /next?club=<id>` of the owner-run fixtures Worker (tools/match-fixtures-worker in the iOS repo). Only the club's id
 * is sent. [baseUrl]: the Worker's address without a path or a slash at the end, e.g. "https://fixtures.example.workers.dev".
 */
class WorkerNextMatchProvider(private val http: HttpClient, private val baseUrl: String) : NextMatchProvider {
    /** The Worker answers this exact query only: one `club`, nothing else. */
    internal fun url(clubId: String): String = "$baseUrl/next?club=" + URLEncoder.encode(clubId, "UTF-8").replace("%3A", ":")

    override suspend fun nextMatch(clubId: String): NextMatchResponse {
        val response = try {
            http.get(url(clubId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw MatchDayFailure(MatchDayError.NETWORK)
        }
        when (response.statusCode) {
            200 -> Unit
            400 -> throw MatchDayFailure(MatchDayError.UNKNOWN_CLUB)
            429, in 500..599 -> throw MatchDayFailure(MatchDayError.NOT_READY)
            else -> throw MatchDayFailure(MatchDayError.INVALID_RESPONSE)
        }
        // An answer about another club would put the wrong stadium on the screen.
        return try {
            NextMatchResponse.decode(response.body).takeIf { it.club == clubId }
        } catch (e: MatchDayException) {
            null
        } ?: throw MatchDayFailure(MatchDayError.INVALID_RESPONSE)
    }
}
