package com.pofuduk.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.pofuduk.app.home.HomeScreen
import com.pofuduk.app.home.HomeViewModel
import com.pofuduk.app.quiz.QuizViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: HomeViewModel by viewModels()
    private val quiz: QuizViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG && savedInstanceState == null) applyDebugExtras()
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            HomeScreen(state, viewModel, quiz)
        }
    }

    /**
     * Debug builds only (store screenshots / art, see RELEASE_CHECKLIST.md):
     *   --es clock 2026-11-14T09:00   fixed local Istanbul time
     *   --es demo RAINY_AFTERNOON      labelled demo scenario
     *   --ez art true                  export store art to files/store-art
     */
    private fun applyDebugExtras() {
        // Read before the view model below is made: --ei gameSeconds 12   --ez gameForgiving true
        val gameSeconds = intent.getIntExtra("gameSeconds", 0)
        var game = com.pofuduk.core.minigame.WeatherAdventureConfiguration()
        if (gameSeconds > 0) game = game.copy(duration = gameSeconds.toDouble())
        if (intent.getBooleanExtra("gameForgiving", false)) game = game.copy(invulnerability = 3600.0)
        com.pofuduk.app.minigame.AdventureDebug.configuration = game
        intent.getStringExtra("clock")?.let { text ->
            runCatching { java.time.LocalDateTime.parse(text).atZone(java.time.ZoneId.of("Europe/Istanbul")).toInstant() }
                .getOrNull()?.let { fixed -> AppClock.now = { fixed } }
        }
        if (intent.getBooleanExtra("art", false)) android.util.Log.d("Pofuduk", "store art: ${StoreArt.export(this)}")
        intent.getStringExtra("demo")?.let { name ->
            runCatching { com.pofuduk.core.mock.MockWeatherData.Scenario.valueOf(name) }.getOrNull()?.let(viewModel::setDemo)
        }
        //   --ez updateCard true   the card "Pofuduk'un yeni sürümü var."
        if (intent.getBooleanExtra("updateCard", false)) viewModel.update.showSample()
        //   --ez skyWorld true   opens the Sky World at once
        if (intent.getBooleanExtra("skyWorld", false)) viewModel.openSkyWorld()
        //   --ez stormShowcase true   the storm valley with one of everything, standing still
        if (intent.getBooleanExtra("stormShowcase", false)) {
            viewModel.openSkyWorld()
            viewModel.skyWorld?.debugStormShowcase()
        }
        //   --es ask "Akşam yağmur var mı?"   --es travel Bursa   --ez settings true   --ez longRange true   --ez rainMap true
        //   --ez clips true
        //   --ez matchDay true   --es matchDayClub fenerbahce (shown, not kept as the favourite)
        //   --ez tellMatchDay true   with matchDay: presses "Pofuduk anlatsın", too (with the sound on, the speech bar shows)
        intent.getStringExtra("matchDayClub")?.let { viewModel.showClubForScreenshot(it) }
        val ask = intent.getStringExtra("ask")
        val travel = intent.getStringExtra("travel")?.let { com.pofuduk.core.data.TurkishProvinces.search(it).firstOrNull() }
        val settings = intent.getBooleanExtra("settings", false)
        val longRange = intent.getBooleanExtra("longRange", false)
        val rainMap = intent.getBooleanExtra("rainMap", false)
        val matchDay = intent.getBooleanExtra("matchDay", false)
        val tellMatchDay = intent.getBooleanExtra("tellMatchDay", false)
        val clips = intent.getBooleanExtra("clips", false)
        if (ask != null || travel != null || settings || longRange || rainMap || matchDay || clips) {
            lifecycleScope.launch {
                viewModel.state.first { it.loadState == com.pofuduk.app.home.LoadState.Loaded && it.speechAvailable != null }
                kotlinx.coroutines.delay(1_500) // let the automatic briefing start first
                ask?.let(viewModel::ask)
                travel?.let {
                    viewModel.openTravel()
                    viewModel.selectDestination(it.place)
                    viewModel.showTravelWeather()
                }
                if (settings) viewModel.openSettings()
                if (longRange) viewModel.openLongRange()
                if (rainMap) viewModel.openRainMap()
                if (matchDay) viewModel.openMatchDay()
                if (clips) viewModel.openClips()
                if (matchDay && tellMatchDay) {
                    viewModel.matchDay.state.first { it is com.pofuduk.core.matchday.MatchDayState.Loaded }
                    viewModel.narrateMatchDay()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.isOnScreen = true
        quiz.appDidReturn()
    }

    /** The window lost the focus and the app was not left since: quick settings, the notification shade or a dialog. */
    private var isOnlyCovered = false

    override fun onResume() {
        super.onResume()
        isOnlyCovered = false
        viewModel.onResume()
    }

    /** The game waits whenever something else is in front: another app, the notification shade, a system dialog. */
    override fun onPause() {
        super.onPause()
        if (!isChangingConfigurations) {
            viewModel.adventure.appBecameInactive()
            viewModel.skyWorld?.pauseForBackground()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // (The Sky World has a window of its own and pauses on that window's focus.)
        if (!hasFocus && !isChangingConfigurations) viewModel.adventure.appBecameInactive()
        // After anything else onResume has just looked.
        if (hasFocus && isOnlyCovered) viewModel.recover()
        isOnlyCovered = !hasFocus
    }

    override fun onStop() {
        super.onStop()
        // Never keep talking in the background.
        if (!isChangingConfigurations) {
            viewModel.isOnScreen = false
            viewModel.appDidLeave()
            viewModel.clips?.appLeftScreen()
            quiz.appDidLeave()
        }
    }
}
