package com.pofuduk.core.conversation

import com.pofuduk.core.model.Place
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * "Konum seç": the rows of "İlçe ve şehir sonuçları". The provinces and the cities of the offline world list have sections
 * of their own below them.
 */
class PlacePickerSearch(
    private val inTurkey: suspend (text: String) -> List<Place>,
    private val anywhere: suspend (text: String) -> List<Place>,
) {
    /**
     * What is found in Turkey, and a longer list if the geocoder knows places abroad ([PlacesAbroad]): they go to the end, so
     * no result moves under the finger. Their time zone is still empty ([PlaceLookup.withTimeZone]).
     */
    fun results(text: String): Flow<List<Place>> = flow {
        val found = inTurkey(text)
        emit(found)
        if (!PlacesAbroad.isSearchNeeded(text, found)) return@flow
        val abroad = PlacesAbroad.additions(anywhere(text), text)
        if (abroad.isNotEmpty()) emit(found + abroad)
    }
}
