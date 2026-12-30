package com.pofuduk.app.longrange

import androidx.compose.material3.Icon
import com.pofuduk.app.ui.InfoBadge
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.CloseButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pofuduk.app.character.CharacterView
import com.pofuduk.app.home.HomeCard
import com.pofuduk.app.home.SHORTEST_REFRESH_MILLIS
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.engine.DayOutlookSeries
import com.pofuduk.core.engine.DayTendency
import com.pofuduk.core.longrange.ForecastAgreement
import com.pofuduk.core.longrange.ForecastConfidence
import com.pofuduk.core.longrange.ForecastModelID
import com.pofuduk.core.longrange.ForecastPeriod
import com.pofuduk.core.longrange.ForecastProvenance
import com.pofuduk.core.longrange.LongRangeAnalysis
import com.pofuduk.core.longrange.LongRangeChartDay
import com.pofuduk.core.longrange.LongRangeSummary
import com.pofuduk.core.longrange.LongRangeWeatherSummaryEngine
import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.util.roundedInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the long-range screen shows (iOS `LongRangeViewModel.State`). */
sealed interface LongRangeUiState {
    data object Loading : LongRangeUiState
    data class Loaded(val analysis: LongRangeAnalysis) : LongRangeUiState
    data class Failed(val message: String) : LongRangeUiState
}

/** "Önümüzdeki Günlerde Hava Nasıl?" (iOS `LongRangeForecastView`). [onLoad]: the load to wait for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LongRangeDialog(
    state: LongRangeUiState,
    /** The days after tomorrow: the home screen's forecast (no extra request), then the report's; null hides their card. */
    nextDays: DayOutlookSeries?,
    onLoad: () -> Job?,
    onNarrate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    val refresh = {
        scope.launch {
            isRefreshing = true
            val load = onLoad()
            delay(SHORTEST_REFRESH_MILLIS) // a stored report is there at once, and the arrow only leaves when it was seen
            load?.join()
            isRefreshing = false
        }
        Unit
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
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
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Önümüzdeki Günler", color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    CloseButton(onDismiss)
                }
                when (state) {
                    LongRangeUiState.Loading -> HomeCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(24.dp))
                            Text("Gelecek günleri inceliyorum…", color = palette.ink)
                        }
                    }
                    is LongRangeUiState.Failed -> HomeCard {
                        Text(state.message, color = palette.ink)
                        PillButton("Tekrar dene", { onLoad() }, primary = false)
                    }
                    is LongRangeUiState.Loaded -> {
                        // The subtitles are on the home screen, so this closes the screen, like the travel screen does.
                        PillButton(
                            "Pofuduk anlatsın", onNarrate,
                            Modifier.fillMaxWidth()
                                .semantics { contentDescription = "Pofuduk anlatsın. Raporu bölüm bölüm anlatır; altyazı ana ekranda görünür." },
                            icon = PofudukIcons.SpeakerOn,
                        )
                        Report(state.analysis, nextDays)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

// Open: the overview, the coming days, the charts and the first week. The rest opens on tap.
@Composable
private fun Report(analysis: LongRangeAnalysis, nextDays: DayOutlookSeries?) {
    Header(analysis)
    OverviewCard(analysis)
    if (nextDays != null) NextDaysOutlookCard(nextDays)
    ChartsCard(analysis)
    FirstWeekCard(analysis)
    FoldedSection(analysis, LongRangeSummary.Section.Kind.LONG_RANGE)
    FoldedSection(analysis, LongRangeSummary.Section.Kind.WIND)
    FoldedSection(analysis, LongRangeSummary.Section.Kind.ATMOSPHERE)
    CollapsibleCard("Senaryo uyumu") { AgreementList(analysis.confidence, analysis.agreementNote) }
    FoldedSection(analysis, LongRangeSummary.Section.Kind.ADVICE)
    FoldedSection(analysis, LongRangeSummary.Section.Kind.RELIABILITY)
    DetailsCard(analysis)
    SourcesCard(analysis)
}

@Composable
private fun Header(analysis: LongRangeAnalysis) {
    val palette = LocalPalette.current
    val report = analysis.report
    fun stamp(instant: java.time.Instant) = LongRangeFormat.date(instant, "d MMMM HH:mm", report.timeZone)
    HomeCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.clearAndSetSemantics {}) {
                CharacterView(CharacterAppearance(CharacterMood.HAPPY, WeatherTheme.CLOUDY), size = 60.dp, showsEffects = false)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(analysis.placeName, color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Analiz: ${stamp(report.generatedAt)}", color = palette.ink, fontSize = 13.sp)
                if (analysis.isDemo) {
                    InfoBadge("Örnek veri — gerçek tahmin değil")
                } else {
                    // Each model has its own run: they start at different hours and one may be a day behind.
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Model çalıştırmaları (yerel saat):", color = palette.ink, fontSize = 13.sp)
                        analysis.modelRuns.forEach { item ->
                            Text("${item.name}, ${item.members} senaryo: ${stamp(item.run)}${if (item.isOld) " · eski" else ""}",
                                color = palette.ink, fontSize = 13.sp)
                        }
                    }
                }
                if (report.isStale || report.isCachedFallback) InfoBadge("Güncel olmayan veri")
            }
        }
    }
}

@Composable
private fun CardTitle(text: String) {
    Text(text, color = LocalPalette.current.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Caption(text: String) {
    Text(text, color = LocalPalette.current.inkSecondary, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
private fun OverviewCard(analysis: LongRangeAnalysis) {
    val section = analysis.summary.section(LongRangeSummary.Section.Kind.OVERVIEW) ?: return
    HomeCard {
        CardTitle(section.title)
        BulletList(section.sentences)
    }
}

/** The next three days and days 4 to 7 in one card, each under its own heading. */
@Composable
private fun FirstWeekCard(analysis: LongRangeAnalysis) {
    val parts = listOf(LongRangeSummary.Section.Kind.FIRST_DAYS, LongRangeSummary.Section.Kind.MID_RANGE)
        .mapNotNull { analysis.summary.section(it) }
    if (parts.isEmpty()) return
    val palette = LocalPalette.current
    HomeCard {
        CardTitle("İlk bir hafta")
        parts.forEach { part ->
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = palette.inkSecondary.copy(alpha = 0.25f))
            Text(part.title, color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            BulletList(part.sentences)
        }
    }
}

/** A section that is only a title until it is tapped. */
@Composable
private fun FoldedSection(analysis: LongRangeAnalysis, kind: LongRangeSummary.Section.Kind) {
    val section = analysis.summary.section(kind) ?: return
    CollapsibleCard(section.title) { BulletList(section.sentences) }
}

/** A card that opens on tap, like "Meteorolojik Detaylar". */
@Composable
private fun CollapsibleCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    HomeCard {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Gizle" else "Göster") { expanded = !expanded }
                .semantics { stateDescription = if (expanded) "açık" else "kapalı" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { CardTitle(title) }
            Icon(
                if (expanded) PofudukIcons.ChevronUp else PofudukIcons.ChevronDown,
                contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp),
            )
        }
        if (expanded) content()
    }
}

/** One sentence per line behind a dot: quicker to scan than a block of text. */
@Composable
private fun BulletList(sentences: List<String>) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        sentences.forEach { sentence ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("•", color = palette.accent, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.clearAndSetSemantics {})
                Text(sentence, color = palette.ink, fontSize = 16.sp, lineHeight = 22.sp)
            }
        }
    }
}

// Charts

private enum class LongRangeChartKind(
    /** The name on its button. */
    val label: String,
) {
    TEMPERATURE("Sıcaklık"), RAIN("Yağış"), SNOW("Kar"), SNOW_DEPTH("Kar kalınlığı"), WIND("Rüzgâr"), PRESSURE("Basınç"), HUMIDITY("Nem");

    /** Whether there is anything to draw. Snow: only when some scenario has it (no empty chart). */
    fun has(analysis: LongRangeAnalysis): Boolean = when (this) {
        TEMPERATURE -> analysis.days.any { it.high != null }
        RAIN -> analysis.days.any { it.rainChance != null }
        SNOW -> analysis.days.any { (it.snowChance ?: 0) > 0 }
        SNOW_DEPTH -> analysis.days.any { (it.snowDepthCm ?: 0.0) >= 1 }
        WIND -> analysis.days.any { it.wind != null }
        PRESSURE -> analysis.days.any { it.pressure != null }
        HUMIDITY -> analysis.days.any { it.humidity != null }
    }
}

/**
 * All the charts in one card, side by side: swipe, or tap a name, for the next one, so the screen no longer grows
 * with every chart. The card is as tall as its tallest chart.
 */
@Composable
private fun ChartsCard(analysis: LongRangeAnalysis) {
    val charts = LongRangeChartKind.entries.filter { it.has(analysis) }
    if (charts.isEmpty()) return
    val pager = rememberPagerState { charts.size }
    val names = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Swiping moves the names too, so the highlighted one stays in sight.
    LaunchedEffect(pager.currentPage) { names.animateScrollToItem((pager.currentPage - 1).coerceAtLeast(0)) }
    HomeCard {
        LazyRow(state = names, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(charts) { index, chart ->
                ChartName(chart.label, selected = index == pager.currentPage) { scope.launch { pager.animateScrollToPage(index) } }
            }
        }
        // Every page is measured, so the card does not change height while swiping.
        HorizontalPager(
            pager, Modifier.fillMaxWidth().padding(top = 6.dp), pageSpacing = 16.dp, verticalAlignment = Alignment.Top,
            beyondViewportPageCount = charts.size,
        ) { page ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { ChartPage(analysis, charts[page]) }
        }
    }
}

@Composable
private fun ChartName(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(50))
            .background(if (selected) palette.accent else palette.ink.copy(alpha = 0.08f))
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = if (selected) palette.inkInverse else palette.ink, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun ChartPage(analysis: LongRangeAnalysis, chart: LongRangeChartKind) {
    when (chart) {
        LongRangeChartKind.TEMPERATURE -> TemperatureChartPage(analysis)
        LongRangeChartKind.RAIN -> ShareChartPage(
            analysis, "Yağış grafiği", { it.rainChance }, "yağışlı",
            "Her sütun, o gün en az 1 milimetre yağış gösteren senaryoların payı; yağış miktarı değildir. Soluk sütunlar 8. günden sonrasıdır: yalnız eğilim.",
        )
        LongRangeChartKind.SNOW -> ShareChartPage(
            analysis, "Kar grafiği", { it.snowChance }, "karlı",
            "Her sütun, o gün kar yağışı gösteren senaryoların payı; kar miktarı değildir. Soluk sütunlar 8. günden sonrasıdır: yalnız eğilim.",
        )
        LongRangeChartKind.SNOW_DEPTH -> TrendChartPage(
            analysis, "Kar kalınlığı grafiği (cm)", "Kar kalınlığı", { it.snowDepthCm }, { it.snowDepthRange }, true, "santimetre",
            "Çizgi, günün sonunda yerdeki kar kalınlığının senaryolar arasındaki orta değeri. Gölgeli alan, senaryoların yüzde 80'inin kaldığı aralık. Model 25–50 kilometre genişliğinde bir ızgara kullanır: sokaktaki kar kalınlığı değildir. 8. günden sonrası yalnız eğilimdir.",
        )
        LongRangeChartKind.WIND -> TrendChartPage(
            analysis, "Rüzgâr grafiği (km/sa)", "Rüzgâr", { it.wind }, { it.windRange }, true, "kilometre",
            "Çizgi, günün en kuvvetli rüzgârının senaryolar arasındaki orta değeri. Gölgeli alan, senaryoların yüzde 80'inin kaldığı aralık. 8. günden sonrası yalnız eğilimdir.",
        )
        LongRangeChartKind.PRESSURE -> TrendChartPage(
            analysis, "Basınç grafiği (hPa)", "Basınç", { it.pressure }, { it.pressureRange }, false, "hektopaskal",
            "Çizgi, günlük ortalama deniz seviyesi basıncının orta değeri. Gölgeli alan, senaryoların yüzde 80'inin kaldığı aralık. Düşen basınç çoğunlukla havanın bozulduğunu, yükselen basınç düzeldiğini gösterir; kesin bir kural değildir. 8. günden sonrası yalnız eğilimdir.",
        )
        LongRangeChartKind.HUMIDITY -> TrendChartPage(
            analysis, "Nem grafiği (%)", "Nem", { it.humidity }, { it.humidityRange }, false, "yüzde",
            "Çizgi, günlük ortalama bağıl nemin senaryolar arasındaki orta değeri. Gölgeli alan, senaryoların yüzde 80'inin kaldığı aralık. Nem tek başına yağış anlamına gelmez; yüksek nem havanın daha bunaltıcı ya da soğuk hissettirmesine yol açabilir. 8. günden sonrası yalnız eğilimdir.",
        )
    }
}

@Composable
private fun TemperatureChartPage(analysis: LongRangeAnalysis) {
    val palette = LocalPalette.current
    val days = analysis.days
    val values = days.flatMap { listOfNotNull(it.high, it.low, it.highRange?.start, it.highRange?.endInclusive) }
    val description = "Sıcaklık grafiği. " + days.mapNotNull { day ->
        val high = day.high ?: return@mapNotNull null
        val low = day.low?.let { ", en düşük ${it.roundedInt()}" } ?: ""
        "${LongRangeFormat.day(day.dayNumber, analysis)}: en yüksek ${high.roundedInt()}$low derece"
    }.joinToString("; ")
    CardTitle("Sıcaklık grafiği")
    LongRangeChart(
        analysis, ChartAxis.automatic(values, includesZero = false), description, heightDp = 180,
        layers = listOf(
            ChartLayer.Band({ it.highRange }, palette.accent.copy(alpha = 0.18f)),
            ChartLayer.Line({ it.high }, palette.accent),
            ChartLayer.Line({ it.low }, palette.inkSecondary, dashed = true),
        ),
    )
    Caption("Düz çizgi gündüz en yüksek, kesik çizgi gece en düşük sıcaklığın orta değeri. Gölgeli alan, en yüksek sıcaklık için senaryoların yüzde 80'inin kaldığı aralık. 8. günden sonrası yalnız eğilimdir.")
}

/** One bar per day: the share (%) of scenarios that have rain or snow that day. */
@Composable
private fun ShareChartPage(
    analysis: LongRangeAnalysis,
    title: String,
    share: (LongRangeChartDay) -> Int?,
    spoken: String,
    caption: String,
) {
    val palette = LocalPalette.current
    val description = "$title. " + analysis.days.mapNotNull { day ->
        share(day)?.let { "${LongRangeFormat.day(day.dayNumber, analysis)}: ${DayTendency.spokenShare(it, spoken)}" }
    }.joinToString("; ")
    CardTitle(title)
    LongRangeChart(
        analysis, ChartAxis.percent, description, heightDp = 150, xGrid = false,
        layers = listOf(ChartLayer.Bars(share, palette.accent)),
    )
    Caption(caption)
}

/** One line, the scenarios' median, over a band holding the middle 80 % of them: wind, pressure, humidity, snow depth. */
@Composable
private fun TrendChartPage(
    analysis: LongRangeAnalysis,
    title: String,
    seriesName: String,
    median: (LongRangeChartDay) -> Double?,
    band: (LongRangeChartDay) -> ClosedFloatingPointRange<Double>?,
    includesZero: Boolean,
    spokenUnit: String,
    caption: String,
) {
    val palette = LocalPalette.current
    val values = analysis.days.flatMap { day -> listOfNotNull(median(day), band(day)?.start, band(day)?.endInclusive) }
    val description = "$title. " + analysis.days.mapNotNull { day ->
        median(day)?.let { "${LongRangeFormat.day(day.dayNumber, analysis)}: $seriesName ${it.roundedInt()} $spokenUnit" }
    }.joinToString("; ")
    CardTitle(title)
    LongRangeChart(
        analysis, ChartAxis.automatic(values, includesZero), description, heightDp = 150,
        layers = listOf(ChartLayer.Band(band, palette.accent.copy(alpha = 0.18f)), ChartLayer.Line(median, palette.accent)),
    )
    Caption(caption)
}

// Agreement

@Composable
private fun AgreementList(confidence: ForecastConfidence, note: String) {
    val palette = LocalPalette.current
    confidence.periods.forEach { item ->
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Shape and text, so the meaning never depends on colour.
            Icon(symbol(item.agreement), contentDescription = null, tint = palette.accent, modifier = Modifier.padding(top = 2.dp).size(18.dp))
            Column {
                Text(periodTitle(item.period), color = palette.ink, fontWeight = FontWeight.Bold)
                Text(item.agreement.turkishName, color = palette.ink)
            }
        }
    }
    Caption(note)
}

private fun periodTitle(period: ForecastPeriod) = when (period) {
    ForecastPeriod.DETAILED -> "1–3. gün"
    ForecastPeriod.MID_RANGE -> "4–7. gün"
    ForecastPeriod.LONG_RANGE -> "8–16. gün"
}

private fun symbol(agreement: ForecastAgreement) = when (agreement) {
    ForecastAgreement.HIGH -> PofudukIcons.Check
    ForecastAgreement.PARTIAL -> PofudukIcons.HalfCircle
    ForecastAgreement.LOW -> PofudukIcons.Warning
    ForecastAgreement.INSUFFICIENT -> PofudukIcons.Question
}

// Details

@Composable
private fun DetailsCard(analysis: LongRangeAnalysis) {
    val palette = LocalPalette.current
    var member by rememberSaveable { mutableIntStateOf(0) }
    CollapsibleCard("Meteorolojik Detaylar") {
        Term("2 m sıcaklık", "Yerden 2 metre yükseklikteki sıcaklık. Günlük hayatta hissettiğine en yakın olanı budur.")
        Term("850 hPa sıcaklığı", "Yaklaşık 1,5 kilometre yukarıdaki sıcaklık. Hava kütlesinin soğuk mu ılık mı olduğunu anlatır; hissedilen sıcaklık değildir.")
        Term("SPAG", "Her çizgi bir senaryonun gündüz en yüksek sıcaklığı. Çizgiler açıldıkça belirsizlik artar.")
        MemberChart(analysis, member)
        Term("PXX", "Tek bir senaryoyu seçip çizgisini izleyebilirsin. P00 kontrol senaryosu; diğerleri küçük farklarla başlatılır.")
        MemberPicker(analysis.memberNumbers, member) { member = it }
        Term("AVG ve SPR", "AVG senaryoların ortalaması. SPR, senaryoların ortalama çevresindeki yayılımı; küçük olması tahminin doğru çıkacağını garanti etmez.")
        analysis.days.forEach { day ->
            val mean = day.highMean ?: return@forEach
            val spread = day.highSpread ?: return@forEach
            Text(row(analysis, day, mean, spread, member), color = palette.ink, fontSize = 13.sp)
        }
        Term("Model karşılaştırması", comparisonText(analysis))
    }
}

/** What the two models say about each other; without a second model the card says there is none. */
private fun comparisonText(analysis: LongRangeAnalysis): String {
    val lines = LongRangeWeatherSummaryEngine().comparison(analysis.report)
    if (lines.isNotEmpty()) return lines.joinToString(" ")
    return if (analysis.report.secondModel == null && analysis.report.otherModels.isEmpty()) {
        "Henüz yok: bu rapor yalnız NOAA GEFS senaryolarına dayanıyor."
    } else {
        "Modeller karşılaştırılamadı: ortak gün yetersiz."
    }
}

private fun row(analysis: LongRangeAnalysis, day: LongRangeChartDay, mean: Double, spread: Double, member: Int): String {
    var text = "${LongRangeFormat.day(day.dayNumber, analysis)}: AVG ${LongRangeFormat.number(mean)}°, SPR ${LongRangeFormat.number(spread)}°"
    day.upperAir?.let { text += ", 850 hPa ${LongRangeFormat.number(it)}°" }
    day.memberHighs[member]?.let { text += ", ${LongRangeAnalysis.memberName(member)} ${LongRangeFormat.number(it)}°" }
    return text
}

@Composable
private fun Term(name: String, explanation: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(name, color = LocalPalette.current.ink, fontWeight = FontWeight.Bold)
        Caption(explanation)
    }
}

/** Every member's daily high; the chosen one is drawn last, on top of the others. */
@Composable
private fun MemberChart(analysis: LongRangeAnalysis, member: Int) {
    val palette = LocalPalette.current
    val values = analysis.days.flatMap { it.memberHighs.values }
    val order = analysis.memberNumbers.filter { it != member } + analysis.memberNumbers.filter { it == member }
    // 31 lines can't be read aloud; the table below carries the numbers.
    LongRangeChart(
        analysis, ChartAxis.automatic(values, includesZero = false), description = null, heightDp = 180, xGrid = false,
        layers = order.map { number ->
            if (number == member) ChartLayer.Line({ it.memberHighs[number] }, palette.accent, width = 3f)
            else ChartLayer.Line({ it.memberHighs[number] }, palette.inkSecondary.copy(alpha = 0.22f), width = 1f)
        },
    )
}

@Composable
private fun MemberPicker(members: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        PillButton(
            "Senaryo: ${LongRangeAnalysis.memberName(selected)}", { open = true },
            trailingIcon = PofudukIcons.ChevronDown, primary = false,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            members.forEach { number ->
                DropdownMenuItem(text = { Text(LongRangeAnalysis.memberName(number)) }, onClick = { onSelect(number); open = false })
            }
        }
    }
}

// Sources

@Composable
private fun SourcesCard(analysis: LongRangeAnalysis) {
    HomeCard {
        CardTitle("Veri kaynağı")
        (analysis.summary.section(LongRangeSummary.Section.Kind.SOURCES)?.sentences ?: emptyList()).forEach { Caption(it) }
        if (!analysis.isDemo) {
            SourceLink("NOAA/NCEP model verisi", "https://nomads.ncep.noaa.gov/")
            analysis.report.otherModels.forEach { source ->
                when (source.model) {
                    ForecastModelID.GEM_ENSEMBLE ->
                        SourceLink("Kanada GEM: Environment and Climate Change Canada", "https://eccc-msc.github.io/open-data/en/licence/")
                    ForecastModelID.ICON ->
                        SourceLink("ICON: Deutscher Wetterdienst", "https://www.dwd.de/EN/service/legal_notice/legal_notice_node.html")
                    else -> Unit
                }
            }
            if (analysis.report.provenance == ForecastProvenance.OPEN_METEO) {
                SourceLink("Veri: Open-Meteo.com", "https://open-meteo.com/")
                SourceLink("Lisans: CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/")
            }
        }
    }
}

@Composable
private fun SourceLink(title: String, address: String) {
    val uri = LocalUriHandler.current
    Text(
        title, color = LocalPalette.current.accent, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { uri.openUri(address) }
            .padding(vertical = 12.dp),
    )
}

