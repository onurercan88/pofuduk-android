package com.pofuduk.app.matchday

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pofuduk.app.ui.CloseButton
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.data.bundled
import com.pofuduk.core.matchday.Club
import com.pofuduk.core.matchday.ClubCatalog
import com.pofuduk.core.matchday.MatchDayTexts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The favourite club's list, opened from the "Maç Günü" screen and from the settings (iOS `ClubPickerView`). The stadium
 * tells clubs with similar names apart. [onSelect] with null = "Takımı kaldır".
 */
@Composable
fun ClubPickerDialog(selected: Club?, onSelect: (Club?) -> Unit, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    // Read away from the main thread: the first search also reads the whole club list. null = not read yet.
    val clubs by produceState<List<Club>?>(null, query) {
        value = withContext(Dispatchers.Default) { ClubCatalog.bundled.search(query) }
    }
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
                    MatchDayTexts.PICKER_TITLE, color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                CloseButton(onDismiss)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(MatchDayTexts.SEARCH_PROMPT) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.ink, unfocusedTextColor = palette.ink,
                    focusedBorderColor = palette.accent, focusedLabelColor = palette.accent, unfocusedLabelColor = palette.inkSecondary,
                ),
            )
            if (selected != null && query.isEmpty()) {
                PillButton(MatchDayTexts.REMOVE_CLUB, { onSelect(null) }, Modifier.fillMaxWidth().padding(bottom = 8.dp), primary = false)
            }
            // The first reading can take a moment on a slow phone.
            if (clubs == null) {
                CircularProgressIndicator(color = palette.accent, modifier = Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(clubs.orEmpty(), key = { it.id }) { club -> ClubRow(club, club.id == selected?.id) { onSelect(club) } }
                if (clubs?.isEmpty() == true) {
                    item { Text(MatchDayTexts.NOTHING_FOUND, color = palette.inkSecondary, modifier = Modifier.padding(vertical = 12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ClubRow(club: Club, isSelected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { selected = isSelected }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(club.name, color = palette.ink, fontSize = 17.sp)
                Text(club.stadium.name, color = palette.inkSecondary, fontSize = 13.sp)
            }
            if (isSelected) Icon(PofudukIcons.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
        }
        HorizontalDivider(color = palette.inkSecondary.copy(alpha = 0.15f))
    }
}
