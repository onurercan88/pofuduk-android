package com.pofuduk.app

import android.app.Application
import android.content.Context
import com.pofuduk.app.background.RefreshWorker
import com.pofuduk.app.data.SharedPreferencesStore
import com.pofuduk.app.home.PlayStoreVersionSource
import com.pofuduk.app.location.DeviceLocationProvider
import com.pofuduk.app.location.LocationService
import com.pofuduk.app.notifications.NotificationChannels
import com.pofuduk.app.notifications.NotificationCoordinator
import com.pofuduk.app.speech.RealisticVoice
import com.pofuduk.core.engine.WeatherProviderFallbackEngine
import com.pofuduk.core.longrange.LongRangeForecastService
import com.pofuduk.core.longrange.OpenMeteoComparisonModel
import com.pofuduk.core.matchday.MatchDayService
import com.pofuduk.core.matchday.OpenMeteoPastWeather
import com.pofuduk.core.matchday.WorkerNextMatchProvider
import com.pofuduk.core.minigame.KeyValueWeatherAdventureScoreStore
import com.pofuduk.core.model.UserPreferencesStore
import com.pofuduk.core.provider.OpenMeteoProvider
import com.pofuduk.core.provider.UrlConnectionHttpClient
import com.pofuduk.core.conversation.DestinationResolver
import com.pofuduk.core.conversation.PlaceLookup
import com.pofuduk.core.conversation.PlacePickerSearch
import com.pofuduk.core.provider.OpenMeteoTimeZone
import com.pofuduk.core.rainmap.PublishedRainMapProvider
import com.pofuduk.core.provider.WeatherKitProxyProvider
import com.pofuduk.core.provider.WeatherRepository
import com.pofuduk.core.quiz.KeyValueQuizHistoryStore
import com.pofuduk.core.repository.CachedWeatherRepository
import com.pofuduk.core.repository.CrossCheckedWeatherRepository
import com.pofuduk.core.repository.FileWeatherCacheStore
import com.pofuduk.core.repository.PrecipitationSecondOpinionRepository
import com.pofuduk.core.skyworld.StoredSkyWorldProgressStore
import com.pofuduk.core.update.StoreVersionSource
import java.io.File

/** Shared dependencies for the UI and background work (one instance per process). */
class AppGraph(context: Context) {
    private val app = context.applicationContext
    val keyValue = SharedPreferencesStore(app)
    val location = LocationService(DeviceLocationProvider(app), keyValue)
    /** "Kadıköy'de hava nasıl?": the platform geocoder, and Open-Meteo for the time zone of a place abroad. */
    val placeLookup = PlaceLookup(
        search = location::findAnywhere,
        zoneAt = OpenMeteoTimeZone(UrlConnectionHttpClient(5_000, retry = false))::zoneAt,
    )
    /** "Nereye?" in the travel screen: the offline lists and the platform geocoder. */
    val destinations = DestinationResolver(inTurkey = location::search, anywhere = location::findAnywhere)
    /** "Konum seç": the platform geocoder, first in Turkey. */
    val placePicker = PlacePickerSearch(inTurkey = location::search, anywhere = location::findAnywhere)
    val cache = FileWeatherCacheStore(File(app.cacheDir, "forecasts"))

    /** Apple Weather through Pofuduk's proxy when configured (see app/build.gradle.kts), Open-Meteo as fallback. */
    val appleWeatherEnabled = BuildConfig.WEATHERKIT_PROXY_URL.isNotBlank()

    val repository: WeatherRepository = run {
        fun appleWeather(timeoutMillis: Int) = WeatherKitProxyProvider(
            UrlConnectionHttpClient(timeoutMillis, retry = false), BuildConfig.WEATHERKIT_PROXY_URL, BuildConfig.WEATHERKIT_APP_KEY,
        )
        val providers = listOfNotNull(
            if (appleWeatherEnabled) appleWeather(6_000) else null,
            OpenMeteoProvider(UrlConnectionHttpClient()),
        )
        val cached = CachedWeatherRepository(WeatherProviderFallbackEngine(providers), cache)
        if (!appleWeatherEnabled) return@run cached
        // When the forecast fell back to Open-Meteo, "now" is still cross-checked against Apple Weather (as on iOS).
        val checked = CrossCheckedWeatherRepository(cached, appleWeather(4_000))
        // An Apple forecast is checked the other way round: rain Open-Meteo sees but Apple misses is added.
        PrecipitationSecondOpinionRepository(checked, OpenMeteoProvider(UrlConnectionHttpClient(5_000, retry = false)))
    }
    /**
     * "Önümüzdeki Günlerde Hava Nasıl?": Open-Meteo's GEFS ensemble with the ECMWF ensemble as the second model, and
     * Canada's GEM and Germany's ICON ensembles for the comparison only, the sources the iOS app uses (Open-Meteo
     * confirmed on 2026-12-02 that the free, ad-free app is non-commercial use). Up to 12 requests per report.
     */
    val longRange = LongRangeForecastService.openMeteo(
        UrlConnectionHttpClient(), File(app.cacheDir, "long-range"), comparisonModels = OpenMeteoComparisonModel.all,
    )
    /** "Yağış Haritası": the published hourly images (the same files for every phone). */
    val rainMap = PublishedRainMapProvider(UrlConnectionHttpClient(retry = false))
    /** "Maç Günü"; null until the owner runs the fixtures Worker (`pofuduk.matchDayUrl` in gradle.properties). */
    val matchDay: MatchDayService? = BuildConfig.MATCHDAY_URL.trimEnd('/').takeIf { it.startsWith("https://") }?.let { url ->
        MatchDayService(
            WorkerNextMatchProvider(UrlConnectionHttpClient(), url), repository,
            // The last days at the ground are an extra: the match does not wait long for them.
            OpenMeteoPastWeather(UrlConnectionHttpClient(5_000, retry = false)),
        )
    }
    /** Who says that Google Play has a newer version ("Pofuduk'un yeni sürümü var."). */
    val storeVersions: StoreVersionSource = PlayStoreVersionSource(context)
    val userPreferences = UserPreferencesStore(keyValue)
    val quizHistory = KeyValueQuizHistoryStore(keyValue)
    val adventureScores = KeyValueWeatherAdventureScoreStore(keyValue)
    /** The Sky World's stars, badges, accessories and settings, on this device only. */
    val skyWorldProgress = StoredSkyWorldProgressStore(keyValue)
    val notifications = NotificationCoordinator(app, keyValue)
    /** "Gerçekçi ses"; null on phones that cannot run it. */
    val realisticVoice: RealisticVoice? by lazy { if (RealisticVoice.isSupported(app)) RealisticVoice(app) else null }
}

class PofudukApplication : Application() {
    val graph by lazy { AppGraph(this) }

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.create(this)
        RefreshWorker.schedule(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) graph.realisticVoice?.release()
    }
}

val Context.graph: AppGraph get() = (applicationContext as PofudukApplication).graph
