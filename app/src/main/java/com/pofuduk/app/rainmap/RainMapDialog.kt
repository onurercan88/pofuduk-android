package com.pofuduk.app.rainmap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pofuduk.app.AppClock
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.RoundIconButton
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.app.ui.theme.PofudukPalette
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.Place
import java.time.Instant
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapManifest
import com.pofuduk.core.rainmap.RainMapProviding
import com.pofuduk.core.rainmap.RainMapTotals
import kotlin.math.roundToInt

// The colours the images are drawn with (RAIN and SNOW in tools/rain-map/build_frames.py of the iOS repo).
private val rainColors = listOf(
    Color(130, 185, 255), Color(80, 145, 245), Color(60, 90, 225),
    Color(130, 75, 215), Color(200, 70, 190), Color(245, 195, 45),
)
private val snowColors = listOf(Color(150, 230, 215), Color(60, 200, 180), Color(20, 150, 140), Color(10, 100, 105))

/** The page behind the map and the panel: plain, like the iOS screen (system background), no tinted card. */
private fun pageColor(palette: PofudukPalette): Color = if (palette.isDark) palette.surfaceStrong.copy(alpha = 1f) else Color.White

/**
 * "Yağış Haritası": the next 24 hours of rain and snow over Turkey, hour by hour. A model forecast, not radar.
 * Full screen, so that moving the map never drags the screen away (iOS `RainMapView`).
 *
 * [hourly] is the place's own hourly forecast (from [hourlySource], an attribution such as "Apple Weather"): it gives the
 * "Toplam yağış" section its millimetres and centimetres, which the map's images do not carry.
 */
@Composable
fun RainMapDialog(
    provider: RainMapProviding,
    place: Place?,
    hourly: List<HourlyForecast>,
    hourlySource: String,
    forecastStale: Boolean,
    onDismiss: () -> Unit,
) {
    val viewModel: RainMapViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reduceMotion = rememberReduceMotion()
    val palette = LocalPalette.current
    var mapFailed by remember { mutableStateOf(false) }
    // 0: up to the hour on the slider, 1: all the hours of the map.
    var totalsMode by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(provider) { viewModel.open(provider, autoPlay = !reduceMotion) }
    DisposableEffect(Unit) { onDispose { viewModel.close() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BarIcons(dark = palette.isDark)
        Column(
            Modifier
                .fillMaxSize()
                .background(pageColor(palette))
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Header(onDismiss)
            Hairline()
            RainOverlayMap(
                bounds = state.loaded?.manifest?.bounds ?: RainMap.coverage,
                image = state.image,
                place = place?.coordinate,
                placeName = place?.name.orEmpty(),
                dark = palette.isDark,
                onMapLoaded = { mapFailed = !it },
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .semantics { contentDescription = "Yağış haritası. ${state.hourTitle}" },
            )
            Hairline()
            // Below the map, not over it: the map's attribution stays visible.
            // iOS keeps it at 250 pt; here it also holds the totals, so it follows the screen: about 45 % (55 % with large text).
            val configuration = LocalConfiguration.current
            val share = if (configuration.fontScale > 1.3f) 0.55f else 0.45f
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = (configuration.screenHeightDp * share).dp.coerceIn(250.dp, 460.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (mapFailed) Text("Harita altlığı yüklenemedi.", color = palette.ink, fontSize = 13.sp)
                val loaded = state.loaded
                val error = state.error
                if (error != null) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(error, color = palette.ink, textAlign = TextAlign.Center)
                        PillButton("Tekrar dene", { viewModel.open(provider, autoPlay = !reduceMotion) })
                    }
                } else if (loaded == null) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(28.dp))
                        Text("Harita hazırlanıyor…", color = palette.ink, fontSize = 13.sp)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RoundIconButton(
                            if (state.isPlaying) PofudukIcons.Pause else PofudukIcons.Play,
                            label = if (state.isPlaying) "Durdur" else "Oynat", compact = true,
                        ) { if (state.isPlaying) viewModel.stop() else viewModel.play() }
                        Column {
                            Text(state.hourTitle, color = palette.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(state.hourDetail, color = palette.inkSecondary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        }
                    }
                    val count = loaded.frames.size
                    if (count > 1) HourSlider(count, state.index, state.hourTitle, viewModel::select)
                    // The totals of this place, from the window the slider or the switch chooses: hours that begin from the
                    // running hour (first image) until the end of the shown one (or of the last image).
                    val starts = remember(loaded) { loaded.frames.map { it.start } }
                    val window = RainMapTotals.window(starts, state.index, wholeMap = totalsMode == 1)
                    val totals = if (place != null && hourly.isNotEmpty() && window != null) {
                        val (from, until) = window
                        remember(hourly, from, until) { RainMapTotals.total(hourly, from, until) }.let { Triple(it, from, until) }
                    } else {
                        null
                    }
                    if (totals != null && place != null) {
                        TotalsSection(totals.first, totals.second, totals.third, starts.size, totalsMode, { totalsMode = it }, place.name, hourlySource)
                    }
                    Legend("Yağmur", "hafif", "kuvvetli", rainColors)
                    Legend("Kar", "hafif", "yoğun", snowColors)
                    Notes(loaded.manifest, totals?.first, stale = totals != null && forecastStale)
                }
            }
        }
    }
}

/** The status and navigation bars sit on the page colour, so their symbols follow it (dark on white, light on dark). */
@Composable
private fun BarIcons(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/** What the iOS navigation bar shows: the title in the middle, "Kapat" at the trailing edge. */
@Composable
private fun Header(onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    // The title keeps clear of "Kapat" (about 50 dp wide at the normal font size, more with large text) and wraps instead.
    val fontScale = LocalDensity.current.fontScale
    val reserved = (24 + 50 * fontScale).dp
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        Text(
            "Yağış Haritası", color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
                // With large text only the "Kapat" side is kept clear, so the one word "Haritası" still fits a narrow phone.
                .padding(start = if (fontScale >= 1.5f) 0.dp else reserved, end = reserved)
                .semantics { heading() },
        )
        Text(
            "Kapat", color = palette.accent, fontSize = 17.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onDismiss)
                .padding(horizontal = 12.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalPalette.current.ink.copy(alpha = 0.12f)))
}

/** The hour slider: a thin track and a white round thumb, stepping from hour to hour (iOS `Slider(step: 1)`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HourSlider(count: Int, index: Int, title: String, onSelect: (Int) -> Unit) {
    val palette = LocalPalette.current
    val fraction = index.toFloat() / (count - 1)
    Slider(
        value = index.toFloat(),
        onValueChange = { onSelect(it.roundToInt()) },
        valueRange = 0f..(count - 1).toFloat(),
        steps = count - 2,
        thumb = {
            Box(
                Modifier.size(28.dp)
                    .shadow(3.dp, CircleShape)
                    .background(if (palette.isDark) palette.ink else Color.White, CircleShape),
            )
        },
        track = {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(palette.accent.copy(alpha = 0.22f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(palette.accent))
            }
        },
        modifier = Modifier.semantics {
            contentDescription = "Saat"
            stateDescription = title
        },
    )
}

/**
 * "Toplam yağış": how much rain (mm) or snow (cm) the place's forecast adds up to, up to the hour on the slider or over
 * all the hours of the map. The numbers come from the hourly forecast, not from the colours on the map.
 */
@Composable
private fun TotalsSection(
    amount: RainMapTotals.Amount,
    from: Instant,
    until: Instant,
    hours: Int,
    mode: Int,
    onMode: (Int) -> Unit,
    placeName: String,
    source: String,
) {
    val palette = LocalPalette.current
    val now = AppClock.now()
    val window = "${RainMap.hourLabel(from, now, RainMapUiState.TURKEY)} – ${RainMap.hourLabel(until, now, RainMapUiState.TURKEY)} arası"
    val choices = listOf("Seçili saate kadar", "$hours saat")

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Toplam yağış", color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        // Outside the merged node below: TalkBack must be able to reach and use the two choices.
        Segmented(choices, mode, onMode)
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                contentDescription = "Toplam yağış, $placeName, ${choices[mode]}, $window: ${RainMapTotals.spoken(amount)}"
            },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val rows = listOfNotNull(
                    amount.takeIf { it.hasRain }?.let { PofudukIcons.Drop to RainMapTotals.rainText(it.rainMm) },
                    amount.takeIf { it.hasSnow }?.let { PofudukIcons.Snowflake to RainMapTotals.snowText(it.snowCm) },
                )
                if (rows.isEmpty()) {
                    Text(RainMapTotals.lines(amount).single(), color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                rows.forEach { (icon, text) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
                        Text(text, color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text("$placeName · $window · $source", color = palette.inkSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** A two-or-more way switch in the iOS segmented look: a grey track with a raised thumb under the chosen one. */
@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(10.dp)
    val inner = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(palette.ink.copy(alpha = 0.07f), shape).padding(2.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { position, text ->
            val on = position == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    // Opaque, so the little shadow under the chosen one does not show through its own fill.
                    .then(if (on) Modifier.shadow(1.dp, inner).background(if (palette.isDark) lerp(pageColor(palette), palette.ink, 0.2f) else Color.White, inner) else Modifier)
                    .clip(inner)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(position) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(text, color = palette.ink, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Legend(name: String, from: String, to: String, colors: List<Color>) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$name renkleri: $from ile $to arası" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("$name: $from", color = palette.ink, fontSize = 13.sp)
        Box(Modifier.weight(1f).height(8.dp).background(Brush.horizontalGradient(colors), CircleShape))
        Text(to, color = palette.ink, fontSize = 13.sp)
    }
}

@Composable
private fun Notes(manifest: RainMapManifest, totals: RainMapTotals.Amount?, stale: Boolean) {
    val palette = LocalPalette.current
    val uri = LocalUriHandler.current

    @Composable
    fun note(text: String) = Text(text, color = palette.inkSecondary, fontSize = 13.sp)

    @Composable
    fun link(text: String, address: String) = Text(
        text, color = palette.inkSecondary, fontSize = 13.sp, textDecoration = TextDecoration.Underline,
        modifier = Modifier.heightIn(min = 32.dp).clickable(role = Role.Button) { uri.openUri(address) },
    )

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // The map, or the forecast the totals come from, may be old (the cached forecast is served for hours when a provider fails).
        if (stale || RainMap.isStale(manifest, AppClock.now())) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(PofudukIcons.Warning, contentDescription = null, tint = palette.inkSecondary, modifier = Modifier.size(14.dp))
                note("Veriler güncel olmayabilir")
            }
        }
        note("Radar görüntüsü değil, bilgisayar modeli tahminidir: yer ve saat kayabilir, mahalle ayrıntısı göstermez.")
        if (totals != null) {
            note("Toplam yağış, yerin saatlik tahmininden hesaplanır; haritadaki renkler başka bir modelden gelir, biraz farklı çıkabilir.")
            if (totals.hasSnow) note("Kar kalınlığı yaklaşıktır: 10 mm su yaklaşık 7 cm kar sayılır.")
        }
        note("Güncelleme ${TurkishFormatting.clockTime(manifest.publishedAt, RainMapUiState.TURKEY)}")
        link(manifest.attribution, "https://www.dwd.de/")
        link("Harita: OpenFreeMap © OpenMapTiles, veriler OpenStreetMap", "https://openfreemap.org/")
    }
}
