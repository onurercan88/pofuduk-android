package com.pofuduk.app.matchday

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.CharacterView
import com.pofuduk.app.home.ForecastSource
import com.pofuduk.app.home.HomeCard
import com.pofuduk.app.home.OpenMeteoLink
import com.pofuduk.app.home.SPEECH_BAR_HINT
import com.pofuduk.app.home.SpeechBarDialog
import com.pofuduk.app.home.WeatherIcon
import com.pofuduk.app.ui.CloseButton
import com.pofuduk.app.ui.InfoBadge
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.matchday.Club
import com.pofuduk.core.matchday.MatchDayOverview
import com.pofuduk.core.matchday.MatchDayReport
import com.pofuduk.core.matchday.MatchDayState
import com.pofuduk.core.matchday.MatchDayTexts
import com.pofuduk.core.matchday.scarf
import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.ZoneId

/** Home entry card: the next match in a few words (iOS `MatchDayCard`). */
@Composable
fun MatchDayCard(state: MatchDayState, onClick: () -> Unit) {
    val palette = LocalPalette.current
    HomeCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("⚽", fontSize = 28.sp, modifier = Modifier.clearAndSetSemantics {}) // decorative, as on iOS
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(MatchDayTexts.TITLE, color = palette.ink, fontWeight = FontWeight.Bold)
                when (state) {
                    MatchDayState.NoClub -> Small(MatchDayTexts.CHOOSE_CLUB)
                    is MatchDayState.Loading -> {
                        MatchName(state.club.name)
                        Small(MatchDayTexts.LOADING)
                    }
                    is MatchDayState.Failed -> {
                        MatchName(state.club.name)
                        Small(state.reason)
                    }
                    is MatchDayState.Loaded -> {
                        val overview = state.report.overview
                        MatchName(overview.title)
                        overview.whenText?.let { Small(it, palette.ink) }
                        Summary(overview, fontSize = 13.sp, color = palette.inkSecondary)
                        overview.notices.forEach { Small(it) }
                    }
                }
            }
            Icon(PofudukIcons.ChevronRight, contentDescription = null, tint = palette.inkSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun MatchName(text: String) =
    Text(text, color = LocalPalette.current.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Small(text: String, color: Color = LocalPalette.current.inkSecondary) = Text(text, color = color, fontSize = 13.sp, lineHeight = 18.sp)

/** "Maç saatinde 12° · yağmur ihtimali %60" with its symbol. */
@Composable
private fun Summary(overview: MatchDayOverview, fontSize: TextUnit, color: Color) {
    val summary = overview.summary ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        overview.condition?.let { WeatherIcon(it, night = !overview.isDay, Modifier.size(20.dp)) }
        Text(summary, color = color, fontSize = fontSize)
    }
}

/**
 * "Maç Günü": the next match, the weather at its ground and the coming days there (iOS `MatchDayView`). Without a club, the
 * club list. [onLoad]: `forceRefresh` → the load to wait for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchDayDialog(
    state: MatchDayState, onSelect: (Club?) -> Unit, onLoad: (Boolean) -> Job?, onNarrate: () -> Unit, onDismiss: () -> Unit,
    speechBar: @Composable () -> Unit,
) {
    val palette = LocalPalette.current
    var isChoosingClub by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    val refresh = {
        scope.launch {
            isRefreshing = true
            onLoad(true)?.join()
            isRefreshing = false
        }
        Unit
    }
    val club = state.club
    if (club == null || isChoosingClub) {
        ClubPickerDialog(
            club,
            onSelect = { isChoosingClub = false; onSelect(it) },
            onDismiss = { if (club != null) isChoosingClub = false else onDismiss() },
            speechBar = speechBar,
        )
        return
    }
    SpeechBarDialog(onDismiss, speechBar) {
        PullToRefreshBox(
            isRefreshing = isRefreshing, onRefresh = refresh,
            modifier = Modifier
                .fillMaxSize()
                // White cards need a tinted page in the light theme (iOS shows the cloudy gradient here).
                .background(if (palette.isDark) palette.surfaceStrong.copy(alpha = 1f) else Color(0xFFDCE1F4))
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        MatchDayTexts.TITLE, color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    CloseButton(onDismiss)
                }
                ClubFigure(club)
                when (state) {
                    MatchDayState.NoClub -> Unit
                    is MatchDayState.Loading -> HomeCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(24.dp))
                            Text(MatchDayTexts.LOADING, color = palette.ink)
                        }
                    }
                    is MatchDayState.Failed -> HomeCard {
                        Text(MatchDayTexts.FAILURE_TITLE, color = palette.ink, fontWeight = FontWeight.Bold)
                        Text(state.reason, color = palette.ink)
                        PillButton("Tekrar dene", { onLoad(false) }, primary = false)
                    }
                    is MatchDayState.Loaded -> Report(state.report, onNarrate)
                }
                PillButton(MatchDayTexts.CHANGE_CLUB, { isChoosingClub = true }, primary = false)
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/**
 * Pofuduk at the top of the screen, in the scarf of the chosen club. Above the card, not beside its text: that needs the
 * whole width at the large text sizes.
 */
@Composable
private fun ClubFigure(club: Club) {
    val scarf = club.scarf
    Box(
        // Lower than he is: he stands on the card. Without a scarf he says nothing new.
        Modifier.height(124.dp).clearAndSetSemantics {
            if (scarf != null) {
                contentDescription = MatchDayTexts.scarfLabel(club.name)
                role = Role.Image
            }
        },
    ) {
        CharacterView(CharacterAppearance(CharacterMood.HAPPY, WeatherTheme.CLOUDY), size = 140.dp, showsEffects = false, clubScarf = scarf)
    }
}

@Composable
private fun Report(report: MatchDayReport, onNarrate: () -> Unit) {
    val palette = LocalPalette.current
    val overview = report.overview
    HomeCard {
        overview.competition?.let { Small(it) }
        Text(
            overview.title, color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() },
        )
        overview.whenText?.let { Text(it, color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        overview.groundClock?.let { Small(it) }
        overview.place?.let { Small(it) }
        Summary(overview, fontSize = 16.sp, color = palette.ink)
        overview.notices.forEach { InfoBadge(it) }
    }
    // The screen stays while he is heard, with the speech bar under it; otherwise the home screen closes it.
    PillButton(
        MatchDayTexts.TELL, onNarrate,
        Modifier.fillMaxWidth().semantics { contentDescription = "${MatchDayTexts.TELL}. $SPEECH_BAR_HINT" },
        icon = PofudukIcons.SpeakerOn,
    )
    if (overview.hours.isNotEmpty()) Hours(overview.hours)
    TitledCard(MatchDayTexts.COMMENT_TITLE) {
        Text(report.briefing.sentences.joinToString(" "), color = palette.ink, fontSize = 16.sp, lineHeight = 23.sp)
    }
    if (overview.comingDays.isNotEmpty()) ComingDays(overview.comingDays, overview.comingNote)
    Sources(report)
}

@Composable
private fun Hours(hours: List<MatchDayOverview.Hour>) {
    val palette = LocalPalette.current
    TitledCard(MatchDayTexts.FORECAST_TITLE) {
        val anyRain = hours.any { it.chance != null }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            hours.forEach { hour ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.widthIn(min = 60.dp).clearAndSetSemantics { contentDescription = hour.accessibilityLabel },
                ) {
                    Text(if (hour.isKickoff) "⚽" else " ", fontSize = 12.sp)
                    Text(
                        hour.clock, color = if (hour.isKickoff) palette.ink else palette.inkSecondary, fontSize = 13.sp,
                        fontWeight = if (hour.isKickoff) FontWeight.Bold else FontWeight.Normal,
                    )
                    WeatherIcon(hour.condition, night = !hour.isDay, Modifier.size(28.dp))
                    Text(hour.temperature, color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    if (anyRain) Text(hour.chance?.let { "%$it" } ?: " ", color = palette.accent, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ComingDays(days: List<MatchDayOverview.Day>, note: String) {
    val palette = LocalPalette.current
    TitledCard(MatchDayTexts.COMING_TITLE) {
        days.forEach { day ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clearAndSetSemantics { contentDescription = day.accessibilityLabel },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WeatherIcon(day.condition, night = !day.isDay, Modifier.size(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(day.name, color = palette.ink, fontSize = 16.sp)
                    Small(day.words)
                }
                Text(day.temperatures, color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Small(note)
    }
}

@Composable
private fun Sources(report: MatchDayReport) {
    val snapshot = report.facts.snapshot
    val zone = ZoneId.systemDefault()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        snapshot?.let { ForecastSource(it, zone) }
        if (snapshot?.source != WeatherDataSource.DEMO) {
            if (report.facts.past != null) OpenMeteoLink("Son günler (hava modelinin hesabı): Open-Meteo.com (CC BY 4.0)")
            Credit(MatchDayTexts.fixturesUpdated(report.facts.fixturesUpdatedAt, zone))
        }
        Credit(MatchDayTexts.DISCLAIMER)
    }
}

@Composable
private fun Credit(text: String) = Text(
    text, color = LocalPalette.current.ink, fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center,
    modifier = Modifier.padding(top = 4.dp),
)

@Composable
private fun TitledCard(title: String, content: @Composable ColumnScope.() -> Unit) = HomeCard {
    Text(title, color = LocalPalette.current.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
    content()
}
