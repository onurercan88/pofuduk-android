package com.pofuduk.app.home

import androidx.compose.foundation.shape.RoundedCornerShape
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.CloseButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.conversation.PlacesAbroad
import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.data.WorldCities
import com.pofuduk.core.model.LocationIssue
import com.pofuduk.core.model.Place
import java.util.Locale

/** Pofuduk explains why location helps BEFORE the system prompt, and always offers an alternative. */
@Composable
fun LocationPromptCard(prompt: LocationPrompt, onAllow: () -> Unit, onOpenSettings: (servicesOff: Boolean) -> Unit, onChooseCity: () -> Unit) {
    val palette = LocalPalette.current
    val issue = (prompt as? LocationPrompt.Issue)?.issue
    val blocked = issue == LocationIssue.PERMISSION_DENIED || issue == LocationIssue.SERVICES_DISABLED
    val message = when (prompt) {
        LocationPrompt.Explanation ->
            "Bulunduğun yerin havasını anlatabilmem için yaklaşık konumuna ihtiyacım var. Konumunu yalnızca uygulama açıkken " +
                "ve sadece hava durumu için kullanırım. Seni takip etmem, kimseyle paylaşmam."
        // Android has no IP-based "approximate location" option, so the iOS wording that offers it is not used here.
        is LocationPrompt.Issue -> when (prompt.issue) {
            LocationIssue.PERMISSION_DENIED -> "Konum izni verilmedi. Sorun değil! İstersen bir şehir ya da ilçe seçebilirsin."
            else -> prompt.issue.turkishExplanation
        }
    }
    HomeCard {
        Text(
            if (prompt == LocationPrompt.Explanation) "Neredesin?" else "Konumunu bulamadım",
            color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        Text(message, color = palette.inkSecondary, fontSize = 16.sp, lineHeight = 22.sp)
        Spacer(Modifier.padding(2.dp))
        val wide = Modifier.fillMaxWidth()
        when {
            !blocked -> PillButton(
                if (prompt == LocationPrompt.Explanation) "Konumumu kullan" else "Tekrar dene", onAllow, wide,
                icon = PofudukIcons.LocationArrow.takeIf { prompt == LocationPrompt.Explanation },
            )
            else -> PillButton(
                if (issue == LocationIssue.SERVICES_DISABLED) "Konum servislerini aç" else "Ayarlardan izin ver",
                { onOpenSettings(issue == LocationIssue.SERVICES_DISABLED) }, wide,
            )
        }
        PillButton("Şehir veya ilçe seç", onChooseCity, wide, icon = PofudukIcons.City, primary = false)
    }
}

/** Province and world city lists (offline) + district/city search, first in Turkey, then abroad (platform geocoder). */
@Composable
fun LocationPickerDialog(
    picker: PlacePickerState,
    onSearch: (String) -> Unit,
    onSelect: (Place) -> Unit,
    onUseDevice: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val focus = LocalFocusManager.current // the dialog has its own
        Column(
            Modifier
                .fillMaxSize()
                .background(palette.surfaceStrong.copy(alpha = 1f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Konum seç", color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                CloseButton(onDismiss)
            }
            PillButton(
                "Konumumu kullan", onUseDevice, Modifier.fillMaxWidth().padding(top = 8.dp),
                icon = PofudukIcons.LocationArrow, primary = false,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; onSearch(it) },
                label = { Text("İl, ilçe veya dünya şehri ara") },
                singleLine = true,
                // Inside the field, so the list does not jump.
                trailingIcon = if (!picker.isSearching) null else {
                    { CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp)) }
                },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.ink, unfocusedTextColor = palette.ink,
                    focusedBorderColor = palette.accent, focusedLabelColor = palette.accent, unfocusedLabelColor = palette.inkSecondary,
                ),
            )
            val provinces = TurkishProvinces.search(query)
            val regions = WorldCities.Region.entries.map { it to WorldCities.search(query, it) }.filter { it.second.isNotEmpty() }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                if (query.trim().length >= 2 && picker.results.isNotEmpty()) {
                    item { SectionTitle("İlçe ve şehir sonuçları") }
                    items(picker.results, key = ::resultKey) { place ->
                        if (place.isInTurkey) {
                            PickerRow(place.district ?: place.name, place.province?.takeIf { it != place.district }) { onSelect(place) }
                        } else {
                            PickerRow(place.name, trailing = null, below = PlacesAbroad.detail(place)) {
                                focus.clearFocus() // the keyboard would cover what TappedPlaceStatus says
                                onSelect(place)
                            }
                        }
                    }
                }
                if (provinces.isNotEmpty()) item { SectionTitle("İller") }
                items(provinces, key = { "p-" + it.plate }) { p ->
                    PickerRow(p.name, String.format(Locale.ROOT, "%02d", p.plate)) { onSelect(p.place) }
                }
                for ((region, cities) in regions) {
                    // Without a key: as the first row it would hold the list, and results coming in above it would be out of sight.
                    item { SectionTitle(region.title) }
                    items(cities, key = { "w-" + it.name }) { city ->
                        PickerRow(city.name, city.country) { onSelect(city.place) }
                    }
                }
                if (provinces.isEmpty() && picker.results.isEmpty() && regions.isEmpty() && !picker.isSearching) {
                    item { Text("Sonuç bulunamadı", color = palette.inkSecondary, modifier = Modifier.padding(vertical = 12.dp)) }
                }
            }
            TappedPlaceStatus(picker)
        }
    }
}

/** Two places abroad may have the same name: in different regions they are two rows. */
internal fun resultKey(place: Place): String =
    if (place.isInTurkey) "r-${place.displayName}" else "a-${place.name}|${place.province}"

/** Under the list, so that no row moves: the tapped place is on its way, or could not be loaded. */
@Composable
private fun TappedPlaceStatus(picker: PlacePickerState) {
    val palette = LocalPalette.current
    val text = when {
        picker.loading != null -> "${picker.loading.name} yükleniyor…"
        picker.loadFailed -> "Bu yeri yükleyemedim. İnternet bağlantını kontrol edip tekrar dene."
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (picker.loading != null) CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        Text(text, color = palette.ink, fontSize = 16.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun SectionTitle(text: String) {
    val palette = LocalPalette.current
    Text(
        text, color = palette.inkSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun PickerRow(title: String, trailing: String?, below: String? = null, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = palette.ink, fontSize = 17.sp)
                // The regions abroad have long names: beside the city there is no room for them in large text.
                below?.let { Text(it, color = palette.inkSecondary, fontSize = 13.sp) }
            }
            trailing?.let { Text(it, color = palette.inkSecondary, fontSize = 13.sp, textAlign = TextAlign.End) }
        }
        HorizontalDivider(color = palette.inkSecondary.copy(alpha = 0.15f))
    }
}

@Composable
fun FailedCard(reason: String, onRetry: () -> Unit, onChooseCity: () -> Unit) {
    val palette = LocalPalette.current
    HomeCard {
        Text("Hava durumu alınamadı", color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        Text(reason, color = palette.inkSecondary, fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Tekrar dene", onRetry)
            PillButton("Şehir seç", onChooseCity, primary = false)
        }
    }
}
