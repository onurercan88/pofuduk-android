package com.pofuduk.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationError
import com.pofuduk.core.model.LocationException
import com.pofuduk.core.model.LocationPermission
import com.pofuduk.core.model.LocationPreference
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.Locale
import kotlin.coroutines.resume

/**
 * One-shot device location: coarse permission only, foreground only, no Google Play Services dependency.
 * The fix is coarsened to ~1 km (2 decimals) *before* it is used anywhere (geocoding, forecast, storage).
 */
class DeviceLocationProvider(context: Context) {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(LocationManager::class.java)
    private val turkish = Locale.forLanguageTag("tr-TR")

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun servicesEnabled(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        manager.isLocationEnabled
    } else {
        manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) || manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
    }

    /** [askedBefore]: the app already showed the system prompt once (Android can't tell "never asked" apart). */
    fun permission(askedBefore: Boolean): LocationPermission = when {
        hasPermission() -> if (servicesEnabled()) LocationPermission.AUTHORIZED else LocationPermission.SERVICES_DISABLED
        askedBefore -> LocationPermission.DENIED
        else -> LocationPermission.NOT_DETERMINED
    }

    /**
     * Everyone asking while a request runs shares it. A second caller (e.g. pull-to-refresh during the launch load)
     * joins it instead of starting over; a cancelled caller never cancels the shared request.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var inFlight: Deferred<Place>? = null

    suspend fun currentPlace(): Place {
        if (!hasPermission()) throw LocationException(LocationError.PERMISSION_DENIED)
        if (!servicesEnabled()) throw LocationException(LocationError.UNAVAILABLE)
        val request = synchronized(this) {
            inFlight?.takeIf { it.isActive } ?: scope.async { locate() }.also { inFlight = it }
        }
        return request.await()
    }

    private suspend fun locate(): Place {
        // Weather needs the district/city: a fresh system fix is used right away; otherwise ask the providers (one
        // budget for all), and on timeout a cached fix up to 30 min old still beats "konumunu belirleyemedim".
        val location = lastKnown(FRESH_FIX_AGE_MINUTES) ?: freshLocation() ?: lastKnown(FALLBACK_FIX_AGE_MINUTES)
            ?: throw LocationException(LocationError.UNAVAILABLE)
        val coordinate = Coordinate(location.latitude, location.longitude)
        return LocationPreference.coarsened(place(coordinate))
    }

    /** Coarse fixes (approximate location) are a few km wide; a forecast only needs the district/city. */
    private fun Location.isUsable(): Boolean = !hasAccuracy() || accuracy <= MAX_USABLE_ACCURACY_M

    private val providers: List<String>
        get() = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }.filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }

    @SuppressLint("MissingPermission") // checked in currentPlace(); SecurityException handled per provider
    private fun lastKnown(maxAgeMinutes: Long): Location? {
        val maxAgeNanos = maxAgeMinutes * 60 * 1_000_000_000
        return providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < maxAgeNanos && it.isUsable() }
            .maxByOrNull { it.elapsedRealtimeNanos }
    }

    /**
     * Asks all enabled providers at once and takes the first fix, within one overall budget — a silent provider
     * (e.g. network without a connection) can no longer delay the others.
     */
    @SuppressLint("MissingPermission")
    private suspend fun freshLocation(): Location? = withTimeoutOrNull(FRESH_BUDGET_MS) {
        channelFlow {
            for (provider in providers) {
                launch {
                    val location = try {
                        single(provider)
                    } catch (e: SecurityException) {
                        null // e.g. GPS with coarse-only permission before Android 12
                    }
                    if (location != null && location.isUsable()) send(location)
                }
            }
        }.firstOrNull()
    }

    private companion object {
        /** How long to wait for a fix. A cold start indoors can take several seconds. */
        const val FRESH_BUDGET_MS = 12_000L
        /** A system-cached fix this recent is used right away. */
        const val FRESH_FIX_AGE_MINUTES = 2L
        /** When no fresh fix arrives in time, a cached fix up to this old is still used. */
        const val FALLBACK_FIX_AGE_MINUTES = 30L
        const val MAX_USABLE_ACCURACY_M = 25_000f
        val TURKEY_BOUNDS = doubleArrayOf(35.8, 25.6, 42.2, 44.9)
    }

    @SuppressLint("MissingPermission")
    private suspend fun single(provider: String): Location? = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            manager.getCurrentLocation(provider, signal, context.mainExecutor) { cont.resume(it) }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (cont.isActive) cont.resume(location)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                override fun onProviderDisabled(provider: String) {
                    if (cont.isActive) cont.resume(null)
                }
            }
            cont.invokeOnCancellation { manager.removeUpdates(listener) }
            @Suppress("DEPRECATION")
            manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        }
    }

    /** Province/district for a (coarsened) coordinate; offline nearest-province fallback. */
    private suspend fun place(coordinate: Coordinate): Place {
        val rounded = LocationPreference.coarsened(placeAt(coordinate, null, null, null)).coordinate
        val address = reverseGeocode(rounded)
        val province = address?.adminArea?.let(::cleanProvince)
        val district = address?.subAdminArea ?: address?.locality
        val fallback = if (address == null) TurkishProvinces.nearest(rounded)?.name else null
        // Abroad the city is the natural name, as in the search; in Turkey the province.
        val isAbroad = address?.countryCode?.let { it != "TR" } ?: false
        val name = address?.locality?.takeIf { isAbroad } ?: province ?: fallback ?: district ?: PlaceMention.UNNAMED_HERE
        return placeAt(rounded, name, district?.takeIf { it != name }, province ?: fallback)
    }

    private fun placeAt(c: Coordinate, name: String?, district: String?, province: String?) = Place(
        name = name ?: PlaceMention.UNNAMED_HERE, district = district, province = province, coordinate = c,
        timeZoneIdentifier = ZoneId.systemDefault().id, source = LocationSource.GPS,
    )

    /** Geocoders sometimes return "İstanbul İli"/"Istanbul Province"; match against the offline list when possible. */
    private fun cleanProvince(raw: String): String {
        val trimmed = raw.removeSuffix(" İli").removeSuffix(" Province").trim()
        return TurkishProvinces.all.firstOrNull { TurkishProvinces.normalize(it.name) == TurkishProvinces.normalize(trimmed) }?.name
            ?: trimmed
    }

    private suspend fun reverseGeocode(c: Coordinate): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, turkish)
        return withTimeoutOrNull(8_000) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(c.latitude, c.longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) { if (cont.isActive) cont.resume(addresses.firstOrNull()) }
                        override fun onError(errorMessage: String?) { if (cont.isActive) cont.resume(null) }
                    })
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching { geocoder.getFromLocation(c.latitude, c.longitude, 1)?.firstOrNull() }.getOrNull()
                }
            }
        }
    }

    /** District/city search limited to Turkey (Android Geocoder; the query text goes to the platform geocoder). */
    suspend fun search(query: String): List<Place> = geocodeName(query, TURKEY_BOUNDS)
        .filter { it.countryCode == "TR" }
        .map { place(it, query) }
        .distinctBy { it.displayName }

    /**
     * Anywhere in the world: a name in a question that no offline list knows ("Kadıköy'de hava nasıl?"). The geocoder
     * tells no time zone, so a result abroad has an empty one ([com.pofuduk.core.conversation.PlaceLookup] asks for it).
     */
    suspend fun findAnywhere(name: String): List<Place> = geocodeName(name, bounds = null).map { place(it, name) }

    /** [bounds]: south, west, north, east; null = the whole world. */
    private suspend fun geocodeName(query: String, bounds: DoubleArray?): List<Address> {
        if (!Geocoder.isPresent() || query.trim().length < 2) return emptyList()
        val geocoder = Geocoder(context, turkish)
        val addresses: List<Address> = withTimeoutOrNull(8_000) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    val listener = object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) { if (cont.isActive) cont.resume(addresses) }
                        override fun onError(errorMessage: String?) { if (cont.isActive) cont.resume(emptyList()) }
                    }
                    if (bounds == null) {
                        geocoder.getFromLocationName(query, 8, listener)
                    } else {
                        geocoder.getFromLocationName(query, 8, bounds[0], bounds[1], bounds[2], bounds[3], listener)
                    }
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching {
                        if (bounds == null) {
                            geocoder.getFromLocationName(query, 8).orEmpty()
                        } else {
                            geocoder.getFromLocationName(query, 8, bounds[0], bounds[1], bounds[2], bounds[3]).orEmpty()
                        }
                    }.getOrDefault(emptyList())
                }
            }
        } ?: emptyList()
        return addresses.filter { it.hasLatitude() && it.hasLongitude() }
    }

    /**
     * In Turkey the province is the natural name, abroad the city. A result with neither (a country) is not a place to
     * give a forecast for ([PlaceMention.UNNAMED_PLACE]).
     */
    private fun place(a: Address, query: String): Place {
        val inTurkey = a.countryCode == "TR"
        val province = a.adminArea?.let(::cleanProvince)
        val district = a.subAdminArea ?: a.locality ?: a.featureName
        val name = if (inTurkey) province ?: district ?: query else a.locality ?: province ?: PlaceMention.UNNAMED_PLACE
        return Place(
            name = name, district = district?.takeIf { it != name }, province = province,
            coordinate = LocationPreference.coarsened(placeAt(Coordinate(a.latitude, a.longitude), null, null, null)).coordinate,
            timeZoneIdentifier = if (inTurkey) "Europe/Istanbul" else "", source = LocationSource.MANUAL,
        )
    }
}
