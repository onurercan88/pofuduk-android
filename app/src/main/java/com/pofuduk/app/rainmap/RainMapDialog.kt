package com.pofuduk.app.rainmap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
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
import com.pofuduk.core.rainmap.RainMapContent
import com.pofuduk.core.rainmap.RainMapKind
import com.pofuduk.core.rainmap.RainMapPalette
import com.pofuduk.core.rainmap.RainMapProviding
import com.pofuduk.core.rainmap.RainMapTotals
import kotlin.math.roundToInt

/** The page behind the map and the panel: plain, like the iOS screen (system background), no tinted card. */
private fun pageColor(palette: PofudukPalette): Color = if (palette.isDark) palette.surfaceStrong.copy(alpha = 1f) else Color.White

/**
 * "Yağış Haritası": the rain, sleet and snow of the next 24 hours around the place, six hours at a time or hour by hour.
 * A model forecast, not radar. Full screen, so that moving the map never drags the screen away (iOS `RainMapView`).
 *
 * [hourly] is the place's own hourly forecast (from [hourlySource], an attribution such as "Apple Weather"): it gives the
 * "Toplam yağış" section its millimetres and centimetres, which the map's colours only tell roughly.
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
    val close = {
        viewModel.close()
        onDismiss()
    }

    LaunchedEffect(provider) { viewModel.open(provider, place) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh(provider, place) }
    DisposableEffect(Unit) { onDispose { viewModel.pause() } }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BarIcons(dark = palette.isDark)
        Column(
            Modifier
                .fillMaxSize()
                .background(pageColor(palette))
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Header(close)
            Hairline()
            RainOverlayMap(
                shown = state.frame,
                place = place,
                onMapLoaded = { mapFailed = !it },
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .semantics { contentDescription = "Yağış haritası. ${state.title}" },
            )
            Hairline()
            // Below the map, not over it: the map's attribution stays visible.
            // It follows the screen: about 45 % (55 % with large text); on its side, half of what is left for each.
            val configuration = LocalConfiguration.current
            val share = if (configuration.fontScale > 1.3f) 0.55f else 0.45f
            Column(
                Modifier
                    .fillMaxWidth()
                    // The same while it loads: the map would change its size under the circle.
                    .then(
                        if (configuration.screenHeightDp < 480) Modifier.weight(1f)
                        else Modifier.height((configuration.screenHeightDp * share).dp.coerceIn(250.dp, 460.dp)),
                    )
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
                        PillButton("Tekrar dene", { viewModel.open(provider, place) })
                    }
                } else if (loaded == null) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(28.dp))
                        Text("Harita hazırlanıyor…", color = palette.ink, fontSize = 13.sp)
                    }
                } else {
                    val hourByHour = state.mode == RainMapMode.HOURS
                    Segmented(listOf("6 saatlik", "Saat saat"), if (hourByHour) 1 else 0) {
                        viewModel.select(if (it == 1) RainMapMode.HOURS else RainMapMode.PERIODS, autoPlay = !reduceMotion)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RoundIconButton(
                            if (state.isPlaying) PofudukIcons.Pause else PofudukIcons.Play,
                            label = if (state.isPlaying) "Durdur" else "Oynat", compact = true,
                        ) { if (state.isPlaying) viewModel.stop() else viewModel.play() }
                        Column(Modifier.semantics(mergeDescendants = true) {}) {
                            Text(state.title, color = palette.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(state.detail, color = palette.inkSecondary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        }
                    }
                    if (!hourByHour) {
                        PeriodChips(loaded, state.period, viewModel::selectPeriod)
                    } else if (loaded.hours.size > 1) {
                        HourSlider(loaded.hours.size, state.hour, state.title, viewModel::selectHour)
                    }
                    // The totals of this place, in the chosen period or up to the hour on the slider.
                    val window = if (place != null && hourly.isNotEmpty()) state.totalsWindow(AppClock.now()) else null
                    val totals = window?.let { (from, until) ->
                        remember(hourly, from, until) { RainMapTotals.total(hourly, from, until) }
                    }

                    @Composable
                    fun totalsSection() {
                        if (totals == null || place == null) return
                        TotalsSection(totals, window.first, window.second, place.name, hourlySource) {
                            if (hourByHour) {
                                Segmented(listOf("Seçili saate kadar", "${loaded.hours.size} saat"), if (state.totalsWholeMap) 1 else 0) {
                                    viewModel.selectTotals(wholeMap = it == 1)
                                }
                            }
                        }
                    }
                    if (hourByHour) totalsSection()
                    Legend(state.levels, state.frame?.hours ?: 1)
                    if (!hourByHour) {
                        if (state.surroundings.isNotEmpty()) Text(state.surroundings, color = palette.ink, fontSize = 16.sp)
                        totalsSection()
                    }
                    Notes(loaded, totals, stale = totals != null && forecastStale)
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

/** One button for each period, and one for all of them together. */
@Composable
private fun PeriodChips(loaded: RainMapContent, shown: Int, onSelect: (Int) -> Unit) {
    val now = AppClock.now()
    // "12.00–18.00" is 5.8 times as wide as its letters are high, whatever the text and display size.
    val textWidth = with(LocalDensity.current) { 13.sp.toDp() } * 5.8f
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inRow = listOf(4, 2).firstOrNull { (maxWidth - 8.dp * (it - 1)) / it >= textWidth } ?: 1
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            loaded.periods.indices.chunked(inRow).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { index ->
                        val period = loaded.periods[index]
                        Chip(
                            RainMap.clockSpan(period, RainMapUiState.TURKEY), RainMap.spanLabel(period, now, RainMapUiState.TURKEY),
                            index == shown, Modifier.weight(1f),
                        ) { onSelect(index) }
                    }
                }
            }
            loaded.total?.let { total ->
                val text = "${total.hours} saatin toplamı"
                Chip(text, text, shown == loaded.periods.size, Modifier.fillMaxWidth()) { onSelect(loaded.periods.size) }
            }
        }
    }
}

@Composable
private fun Chip(text: String, spoken: String, isShown: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(if (isShown) palette.accent else palette.accent.copy(alpha = 0.14f))
            .selectable(selected = isShown, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, color = if (isShown) palette.inkInverse else palette.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * "Toplam yağış": how much rain (mm) or snow (cm) the place's forecast adds up to between [from] and [until].
 * The numbers come from the hourly forecast, not from the colours on the map.
 */
@Composable
private fun TotalsSection(
    amount: RainMapTotals.Amount,
    from: Instant,
    until: Instant,
    placeName: String,
    source: String,
    choice: @Composable () -> Unit,
) {
    val palette = LocalPalette.current
    val now = AppClock.now()
    val window = "${RainMap.hourLabel(from, now, RainMapUiState.TURKEY)} – ${RainMap.hourLabel(until, now, RainMapUiState.TURKEY)} arası"

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Toplam yağış", color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        // Outside the merged node below: TalkBack must be able to reach and use the choices.
        choice()
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                contentDescription = "Toplam yağış, $placeName, $window: ${RainMapTotals.spoken(amount)}"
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

private val kinds = listOf(RainMapKind.RAIN to "Yağmur", RainMapKind.SLEET to "Karla karışık", RainMapKind.SNOW to "Kar")

/** The three rows of colours over the amounts at which they begin. */
@Composable
private fun Legend(levels: List<Double>, hours: Int) {
    if (levels.isEmpty()) return
    val palette = LocalPalette.current
    val lowest = RainMap.number(levels.first())
    val spoken = "Renkler: yağmur mavi, karla karışık yeşil, kar mor. Açık renk $lowest milimetreden başlar, " +
        "en koyusu ${RainMap.number(levels.last())} milimetre ve üstü. Boyasız alanda yağış beklenmiyor ya da çok az."
    val line = with(LocalDensity.current) { 19.sp.toDp() }

    @Composable
    fun label(text: String, modifier: Modifier = Modifier, size: TextUnit = 13.sp) = Box(modifier.height(line), contentAlignment = Alignment.CenterStart) {
        Text(text, color = palette.ink, fontSize = size, maxLines = 1, softWrap = false)
    }

    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (hours == 1) "1 saatlik yağış (mm)" else "$hours saatlik toplam yağış (mm)", color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column { kinds.forEach { (_, name) -> label(name) } }
            BoxWithConstraints(Modifier.weight(1f)) {
                // Very large text: "20+" is 1.8 times as wide as it is high and has to fit under its colour.
                val number = with(LocalDensity.current) { minOf(13.sp.toPx(), maxWidth.toPx() / levels.size / 1.9f).toSp() }
                Column {
                    kinds.forEach { (kind, _) ->
                        Row(Modifier.fillMaxWidth().height(line).padding(vertical = 2.dp)) {
                            levels.indices.forEach { Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF000000.toInt() or RainMapPalette.color(kind, it)))) }
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        levels.forEachIndexed { index, level ->
                            label(RainMap.number(level) + if (index == levels.lastIndex) "+" else "", Modifier.weight(1f), number)
                        }
                    }
                }
            }
        }
        Text("Boyasız alan: $lowest mm altı ya da yağış yok. Kar, eriyince çıkacağı su olarak yazılır.", color = palette.inkSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun Notes(loaded: RainMapContent, totals: RainMapTotals.Amount?, stale: Boolean) {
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
        if (stale || RainMap.isStale(loaded.publishedAt, AppClock.now())) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(PofudukIcons.Warning, contentDescription = null, tint = palette.inkSecondary, modifier = Modifier.size(14.dp))
                note("Veriler güncel olmayabilir")
            }
        }
        note("Radar görüntüsü değil, bilgisayar modeli tahminidir: yer ve saat kayabilir, mahalle ayrıntısı göstermez.")
        note("Yağışın beşte birinden azı karsa yağmur, beşte dördünden çoğu karsa kar, arası karla karışık boyanır.")
        if (totals != null) {
            note("Toplam yağış, yerin saatlik tahmininden hesaplanır; haritadaki renkler başka bir modelden gelir, biraz farklı çıkabilir.")
            if (totals.hasSnow) note("Kar kalınlığı yaklaşıktır: 10 mm su yaklaşık 7 cm kar sayılır.")
        }
        note("Güncelleme ${TurkishFormatting.clockTime(loaded.publishedAt, RainMapUiState.TURKEY)}")
        link(loaded.attribution, "https://www.dwd.de/")
        link("Harita: OpenFreeMap © OpenMapTiles, veriler OpenStreetMap", "https://openfreemap.org/")
        link("Kıyı çizgisi: © OpenStreetMap katkıda bulunanlar", "https://www.openstreetmap.org/copyright")
        note("Kabartma: NOAA ETOPO 2022")
    }
}
