package com.pofuduk.app.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pofuduk.app.ui.CloseButton
import com.pofuduk.app.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The licences that have to travel with the app, from `assets/licenses`. LiteRT's own list is long (35,000 lines), so it is shown line by line. */
@Composable
fun OpenSourceNoticesDialog(onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val lines by produceState(emptyList<String>()) { value = withContext(Dispatchers.IO) { noticeLines(context) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(palette.surfaceStrong.copy(alpha = 1f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Açık kaynak bildirimleri", color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                CloseButton(onDismiss)
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(lines) { Text(it, color = palette.ink, fontSize = 13.sp, lineHeight = 18.sp) }
            }
        }
    }
}

private fun noticeLines(context: Context): List<String> =
    listOf(
        "bildirimler.txt", "LiteRT-LICENSE.txt", "Nunito-OFL.txt", "MapLibre-LICENSE.txt", "GooglePlay-THIRD_PARTY_NOTICE.txt",
        "LiteRT-THIRD_PARTY_NOTICE.txt",
    ).flatMap { name ->
        context.assets.open("licenses/$name").bufferedReader().useLines { it.map(String::trimEnd).toList() } + listOf("", "")
    }
