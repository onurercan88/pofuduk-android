package com.pofuduk.app.travel

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.CloseButton
import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.AppClock
import com.pofuduk.app.home.HomeViewModel
import com.pofuduk.app.home.SPEECH_BAR_HINT
import com.pofuduk.app.home.SpeechBarDialog
import com.pofuduk.app.home.TravelUiState
import com.pofuduk.app.home.WeatherIcon
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.TravelWeatherSummaryEngine
import java.time.LocalDate
import java.time.ZoneId

/** "Seyahat Hava Durumu": destination search, dates, comparison with the current place and a packing list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TravelDialog(t: TravelUiState, viewModel: HomeViewModel, onDismiss: () -> Unit, speechBar: @Composable () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val today = AppClock.now().atZone(ZoneId.systemDefault()).toLocalDate()
    val pickDate = { initial: LocalDate, min: LocalDate, onPicked: (LocalDate) -> Unit ->
        DatePickerDialog(context, { _, y, m, d -> onPicked(LocalDate.of(y, m + 1, d)) }, initial.year, initial.monthValue - 1, initial.dayOfMonth)
            .apply { datePicker.minDate = min.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
            .show()
    }
    val zone = ZoneId.systemDefault()
    fun label(d: LocalDate) = TurkishFormatting.longDate(d.atTime(12, 0).atZone(zone).toInstant(), zone)

    SpeechBarDialog(onDismiss, speechBar) {
        Column(
            Modifier
                .fillMaxSize()
                .background(palette.surfaceStrong.copy(alpha = 1f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Seyahat Hava Durumu", color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() })
                CloseButton(onDismiss)
            }

            Title("Nereye?")
            OutlinedTextField(
                value = t.query, onValueChange = viewModel::travelQuery, singleLine = true, shape = RoundedCornerShape(18.dp),
                label = { Text("Şehir veya ilçe") }, modifier = Modifier.fillMaxWidth(),
                // Inside the field, so the page does not jump.
                trailingIcon = if (!t.isSearching) null else {
                    { CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp)) }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.ink, unfocusedTextColor = palette.ink,
                    focusedBorderColor = palette.accent, focusedLabelColor = palette.accent, unfocusedLabelColor = palette.inkSecondary,
                ),
            )
            t.candidates.forEach { place ->
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { viewModel.selectDestination(place) }
                        .padding(vertical = 10.dp),
                ) {
                    Text(place.district ?: place.name, color = palette.ink, fontSize = 17.sp)
                    place.province?.takeIf { it != place.district }?.let { Text(it, color = palette.inkSecondary, fontSize = 13.sp) }
                }
                HorizontalDivider(color = palette.inkSecondary.copy(alpha = 0.15f))
            }

            Title("Ne zaman?")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(
                    "Gidiş: ${label(t.departure)}", { pickDate(t.departure, today) { d -> viewModel.setTravelDates(d, t.returnDate) } },
                    icon = PofudukIcons.Calendar, primary = false,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(
                    t.returnDate?.let { "Dönüş: ${label(it)}" } ?: "Dönüş tarihi ekle",
                    { pickDate(t.returnDate ?: t.departure.plusDays(1), t.departure) { d -> viewModel.setTravelDates(t.departure, d) } },
                    icon = PofudukIcons.Calendar, primary = false,
                )
                if (t.returnDate != null) {
                    TextButton(onClick = { viewModel.setTravelDates(t.departure, null) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Kaldır", color = palette.accent)
                    }
                }
            }
            Text("En fazla ${TravelWeatherSummaryEngine.MAX_TRAVEL_DAYS} gün gösterilir.", color = palette.inkSecondary, fontSize = 13.sp)

            PillButton(
                "Hava durumunu göster", viewModel::showTravelWeather, Modifier.fillMaxWidth(),
                enabled = t.destination != null && !t.isLoading, loading = t.isLoading,
            )
            t.error?.let { Text(it, color = palette.inkSecondary) }

            t.summary?.let { s ->
                Card {
                    Text(s.briefing.fullText, color = palette.ink, fontSize = 17.sp, lineHeight = 24.sp)
                    PillButton(
                        "Pofuduk anlatsın", viewModel::speakTravel,
                        Modifier.semantics { contentDescription = "Pofuduk anlatsın. $SPEECH_BAR_HINT" },
                        icon = PofudukIcons.SpeakerOn, primary = false,
                    )
                }
                if (s.days.isNotEmpty()) {
                    Title("Günlük")
                    val destZone = s.destination.timeZone
                    s.days.forEach { day ->
                        Row(
                            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            WeatherIcon(day.condition, night = false, Modifier.size(28.dp))
                            Column(Modifier.weight(1f)) {
                                Text(TurkishFormatting.longDate(day.date, destZone), color = palette.ink, fontWeight = FontWeight.SemiBold)
                                Text(TurkishFormatting.conditionName(day.condition), color = palette.inkSecondary, fontSize = 13.sp)
                                val originName = s.origin?.name
                                if (day.originMaxTemperature != null && originName != null) {
                                    Text("$originName: en yüksek ${TurkishFormatting.shortTemperature(day.originMaxTemperature!!)}",
                                        color = palette.inkSecondary, fontSize = 13.sp)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${TurkishFormatting.shortTemperature(day.maxTemperature)} / ${TurkishFormatting.shortTemperature(day.minTemperature)}",
                                    color = palette.ink, fontWeight = FontWeight.SemiBold)
                                day.precipitationProbability?.takeIf { it >= 20 }?.let {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Icon(PofudukIcons.Drop, contentDescription = "Yağış", tint = palette.accent, modifier = Modifier.size(13.dp))
                                        Text("%$it", color = palette.accent, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = palette.inkSecondary.copy(alpha = 0.15f))
                    }
                }
                if (s.packing.isNotEmpty()) {
                    Title("Yanına al")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        s.packing.forEach {
                            Text("${it.symbol} ${it.name}", color = palette.ink, fontSize = 14.sp,
                                modifier = Modifier.background(palette.surface, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
            }
            Text(
                "Yol ve trafik durumu bilgisi verilmez; yalnızca hava tahmini gösterilir. Tahminler yerel saate göredir.",
                color = palette.inkSecondary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, color = LocalPalette.current.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(LocalPalette.current.surface, RoundedCornerShape(24.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}
