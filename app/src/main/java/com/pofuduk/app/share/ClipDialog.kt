package com.pofuduk.app.share

import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pofuduk.app.home.HomeCard
import com.pofuduk.app.speech.SpokenSound
import com.pofuduk.app.ui.CloseButton
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.clip.ClipRecipient
import com.pofuduk.core.clip.WeatherClip
import com.pofuduk.core.clip.WeatherClipTexts
import java.io.File

/** "Pofuduk'tan Video Gönder": whom he greets, the video, and the way to the app that sends it (iOS `ClipView`). */
@Composable
fun ClipDialog(state: ClipUiState, studio: ClipStudio, playsAtOnce: Boolean) {
    val palette = LocalPalette.current
    Dialog(onDismissRequest = studio::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        if (state.progress != null) KeepScreenOn()
        Column(
            Modifier
                .fillMaxSize()
                .background(if (palette.isDark) palette.surfaceStrong.copy(alpha = 1f) else Color(0xFFDCE1F4))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    WeatherClipTexts.CARD_TITLE, color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                CloseButton(studio::close)
            }
            val context = LocalContext.current
            val file = state.file?.takeIf(File::exists) // the system may have emptied the cache meanwhile
            when {
                file != null -> {
                    ClipPlayer(file, state.clip, playsAtOnce)
                    PillButton(WeatherClipTexts.SHARE, { if (file.exists()) shareClip(context, file) else studio.again() }, Modifier.fillMaxWidth(), icon = PofudukIcons.External)
                    PillButton(WeatherClipTexts.AGAIN, studio::again, primary = false)
                }
                state.progress != null -> Making(state.progress, onCancel = { studio.cancel() })
                state.isFetching -> HomeCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(24.dp))
                        Text(WeatherClipTexts.FETCHING, color = palette.ink)
                    }
                }
                else -> {
                    state.problem?.let { problem ->
                        HomeCard {
                            Text(problem, color = palette.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            if (state.clip == null) PillButton("Tekrar dene", studio::fetch, primary = false)
                        }
                    }
                    state.clip?.let { clip ->
                        Choice(state.recipient, clip, studio::choose)
                        PillButton(WeatherClipTexts.MAKE, studio::make, Modifier.fillMaxWidth())
                    }
                }
            }
            Text(WeatherClipTexts.NOTE, color = palette.inkSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Choice(recipient: ClipRecipient, clip: WeatherClip, onChoose: (ClipRecipient) -> Unit) {
    val palette = LocalPalette.current
    HomeCard {
        Text(WeatherClipTexts.WHO, color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ClipRecipient.entries.forEach { one ->
                FilterChip(
                    selected = one == recipient,
                    onClick = { onChoose(one) },
                    label = { Text(one.title, fontSize = 15.sp, modifier = Modifier.padding(vertical = 8.dp)) },
                    shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = palette.ink, selectedContainerColor = palette.accent, selectedLabelColor = palette.inkInverse,
                    ),
                )
            }
        }
    }
    HomeCard {
        Text("${clip.place} · ${clip.date}", color = palette.inkSecondary, fontSize = 13.sp)
        Text("“${clip.sentences.joinToString(" ")}”", color = palette.ink, fontSize = 17.sp, lineHeight = 24.sp)
    }
}

@Composable
private fun Making(progress: Double, onCancel: () -> Unit) {
    val palette = LocalPalette.current
    HomeCard {
        Text(WeatherClipTexts.progress(progress), color = palette.ink, fontWeight = FontWeight.SemiBold)
        LinearProgressIndicator(
            progress = { progress.toFloat() }, color = palette.accent, trackColor = palette.accent.copy(alpha = 0.18f),
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        )
        PillButton(WeatherClipTexts.CANCEL, onCancel, primary = false)
    }
}

/** Making a clip takes a while, and it stops when the screen goes dark. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** The finished clip; a tap stops it and lets it go on. */
@Composable
private fun ClipPlayer(file: File, clip: WeatherClip?, playsAtOnce: Boolean) {
    val palette = LocalPalette.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val app = LocalContext.current.applicationContext
    var isPlaying by remember(file) { mutableStateOf(false) }
    var hasPlayed by rememberSaveable(file.path) { mutableStateOf(false) }
    val sound = remember(file) { SpokenSound(app, AudioAttributes.CONTENT_TYPE_MOVIE) }
    val player = remember(file) {
        MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            // Headphones pulled out, a call or another player: as after a tap.
            sound.onLost = {
                pause()
                isPlaying = false
            }
            setOnCompletionListener {
                isPlaying = false
                sound.close()
            }
            setOnPreparedListener {
                // Once, and not in the background nor under the sheet of apps: nothing would pause it there.
                if (playsAtOnce && !hasPlayed && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    sound.open()
                    it.start()
                    isPlaying = true
                    hasPlayed = true
                } else {
                    it.seekTo(0) // shows the first picture
                }
            }
            setDataSource(file.path)
        }
    }
    DisposableEffect(player) {
        onDispose {
            sound.close() // first: a late loss must not reach a player that is gone
            player.release()
        }
    }
    val pause = {
        if (isPlaying) player.pause()
        isPlaying = false
        sound.close()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { pause() }
    Box(
        Modifier
            .widthIn(max = 260.dp)
            .fillMaxWidth()
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(20.dp))
            .background(palette.accent.copy(alpha = 0.12f))
            .clickable(onClickLabel = if (isPlaying) "Durdur" else "Oynat") {
                if (isPlaying) {
                    pause()
                } else {
                    sound.open()
                    player.start()
                    isPlaying = true
                }
            }
            .semantics { contentDescription = "Hazırlanan video. ${clip?.sentences?.joinToString(" ").orEmpty()}" },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { context ->
                TextureView(context).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        private var isPrepared = false

                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            player.setSurface(Surface(texture))
                            if (!isPrepared) player.prepareAsync()
                            isPrepared = true
                        }

                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean = true
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (!isPlaying) {
            Box(Modifier.size(64.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(PofudukIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
            }
        }
    }
}
