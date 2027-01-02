package com.pofuduk.app.location

import com.pofuduk.core.engine.LocationPreferenceStore
import com.pofuduk.core.engine.LocationResolver
import com.pofuduk.core.model.LocationMode
import com.pofuduk.core.model.LocationPreference
import com.pofuduk.core.model.LocationResolution
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.store.KeyValueStore
import java.time.Instant

/** App-facing location API. Policy lives in [LocationResolver] (core). No IP location on Android. */
class LocationService(private val device: DeviceLocationProvider, private val kv: KeyValueStore) {
    private val store = LocationPreferenceStore(kv)
    private val resolver = LocationResolver()

    var preference: LocationPreference = store.load()
        private set

    private var askedBefore: Boolean
        get() = kv.getString(ASKED_KEY) == "1"
        set(value) = if (value) kv.putString(ASKED_KEY, "1") else kv.remove(ASKED_KEY)

    val permission get() = device.permission(askedBefore)

    suspend fun resolve(): LocationResolution {
        val result = resolver.resolve(preference, permission, gps = { device.currentPlace() }, ip = null)
        // A last-known fallback must not refresh its own timestamp (it would never expire).
        if (result is LocationResolution.Resolved && result.place.source != LocationSource.LAST_KNOWN) {
            preference = preference.copy(lastPlace = LocationPreference.coarsened(result.place), lastPlaceAt = Instant.now())
            store.save(preference)
        }
        return result
    }

    /** The system prompt was answered (granted or not). Switches back to device location. */
    fun permissionAnswered() {
        askedBefore = true
        setMode(LocationMode.AUTOMATIC)
    }

    fun setMode(mode: LocationMode) {
        preference = preference.copy(mode = mode)
        store.save(preference)
    }

    fun selectManual(place: Place) {
        preference = preference.copy(mode = LocationMode.MANUAL, manualPlace = place.copy(source = LocationSource.MANUAL))
        store.save(preference)
    }

    suspend fun search(query: String): List<Place> = device.search(query)

    /** The whole world, for what neither the offline lists nor [search] know. */
    suspend fun findAnywhere(name: String): List<Place> = device.findAnywhere(name)

    /** Forget the saved location choice and last place. */
    fun reset() {
        store.clear()
        askedBefore = false
        preference = LocationPreference()
    }

    private companion object {
        const val ASKED_KEY = "pofuduk.locationPermissionAsked"
    }
}
