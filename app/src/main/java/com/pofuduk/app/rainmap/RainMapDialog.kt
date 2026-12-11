package com.pofuduk.app.rainmap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pofuduk.app.AppClock
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.ui.CloseButton
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.RoundIconButton
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.Place
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapManifest
import com.pofuduk.core.rainmap.RainMapProviding
import kotlin.math.roundToInt

// The colours the images are drawn with (RAIN and SNOW in tools/rain-map/build_frames.py of the iOS repo).
private val rainColors = listOf(
    Color(130, 185, 255), Color(80, 145, 245), Color(60, 90, 225),
    Color(130, 75, 215), Color(200, 70, 190), Color(245, 195, 45),
)
private val snowColors = listOf(Color(150, 230, 215), Color(60, 200, 180), Color(20, 150, 140), Color(10, 100, 105))

/**
 * "Yağış Haritası": the next 24 hours of rain and snow over Turkey, hour by hour. A model forecast, not radar.
 * Full screen, so that moving the map never drags the screen away (iOS `RainMapView`).
 */
@Composable
fun RainMapDialog(provider: RainMapProviding, place: Place?, onDismiss: () -> Unit) {
    val viewModel: RainMapViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reduceMotion = rememberReduceMotion()
    val palette = LocalPalette.current
    var mapFailed by remember { mutableStateOf(false) }

    LaunchedEffect(provider) { viewModel.open(provider, autoPlay = !reduceMotion) }
    DisposableEffect(Unit) { onDispose { viewModel.stop() } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(if (palette.isDark) palette.surfaceStrong.copy(alpha = 1f) else Color(0xFFDCE1F4))
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Yağış Haritası", color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() })
                CloseButton(onDismiss)
            }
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
            // Below the map, not over it: the map's attribution stays visible.
            val largeText = LocalConfiguration.current.fontScale > 1.3f
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (largeText) 340.dp else 260.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (mapFailed) Text("Harita altlığı yüklenemedi.", color = palette.ink, fontSize = 13.sp)
                val loaded = state.loaded
                val error = state.error
                if (error != null) {
                    Text(error, color = palette.ink)
                    PillButton("Tekrar dene", { viewModel.open(provider, autoPlay = !reduceMotion) })
                } else if (loaded == null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(24.dp))
                        Text("Harita hazırlanıyor…", color = palette.ink)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RoundIconButton(
                            if (state.isPlaying) PofudukIcons.Pause else PofudukIcons.Play,
                            label = if (state.isPlaying) "Durdur" else "Oynat", compact = true,
                        ) { if (state.isPlaying) viewModel.stop() else viewModel.play() }
                        Column {
                            Text(state.hourTitle, color = palette.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(state.hourDetail, color = palette.inkSecondary, fontSize = 13.sp)
                        }
                    }
                    val count = loaded.frames.size
                    if (count > 1) {
                        val title = state.hourTitle
                        Slider(
                            value = state.index.toFloat(),
                            onValueChange = { viewModel.select(it.roundToInt()) },
                            valueRange = 0f..(count - 1).toFloat(),
                            colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent),
                            modifier = Modifier.semantics {
                                contentDescription = "Saat"
                                stateDescription = title
                            },
                        )
                    }
                    Legend("Yağmur", "hafif", "kuvvetli", rainColors)
                    Legend("Kar", "hafif", "yoğun", snowColors)
                    Notes(loaded.manifest)
                }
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
private fun Notes(manifest: RainMapManifest) {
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
        if (RainMap.isStale(manifest, AppClock.now())) note("Veriler güncel olmayabilir.")
        note("Radar görüntüsü değil, bilgisayar modeli tahminidir: yer ve saat kayabilir, mahalle ayrıntısı göstermez.")
        note("Güncelleme ${TurkishFormatting.clockTime(manifest.publishedAt, RainMapUiState.TURKEY)}")
        link(manifest.attribution, "https://www.dwd.de/")
        link("Harita: OpenFreeMap © OpenMapTiles, veriler OpenStreetMap", "https://openfreemap.org/")
    }
}
