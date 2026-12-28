package com.pofuduk.app.skyworld

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.minigame.AdventureButton
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.skyworld.SkyAccessory
import com.pofuduk.core.skyworld.SkyAccessorySlot
import com.pofuduk.core.skyworld.SkyBadge
import com.pofuduk.core.skyworld.SkyDifficulty
import com.pofuduk.core.skyworld.SkyWorldProgress
import com.pofuduk.core.skyworld.SkyWorldTexts

/** The small pages that open over the square: wardrobe, badges, daily tasks and settings. */
@Composable
fun SkyWorldSheetView(hub: SkyWorldHub, sheet: SkyWorldSheet) {
    val palette = LocalPalette.current
    BackHandler { hub.sheet = null }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).clickable(onClick = { hub.sheet = null }, role = null)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 24.dp)
                .background(palette.surfaceStrong.copy(alpha = 1f).compositeOverWhite(), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(enabled = false, onClick = {})
                .navigationBarsPadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (sheet) {
                        SkyWorldSheet.CHARACTERS -> SkyWorldTexts.CHARACTER_TITLE
                        SkyWorldSheet.BADGES -> SkyWorldTexts.COLLECTION_TITLE
                        SkyWorldSheet.DAILY -> SkyWorldTexts.DAILY_TITLE
                        SkyWorldSheet.SETTINGS -> SkyWorldTexts.SETTINGS_TITLE
                    },
                    color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f).semantics { heading() },
                )
                PillButton("Tamam", { hub.sheet = null }, primary = true)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (sheet) {
                    SkyWorldSheet.CHARACTERS -> CharacterSheet(hub)
                    SkyWorldSheet.BADGES -> BadgesSheet(hub)
                    SkyWorldSheet.DAILY -> DailySheet(hub)
                    SkyWorldSheet.SETTINGS -> SettingsSheet(hub)
                }
                Spacer(Modifier.size(12.dp))
            }
        }
    }
}

private fun Color.compositeOverWhite(): Color {
    val a = alpha
    return Color(red * a + (1 - a), green * a + (1 - a), blue * a + (1 - a), 1f)
}

@Composable
private fun Note(text: String) {
    Text(text, color = LocalPalette.current.inkSecondary, fontSize = 14.sp)
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = LocalPalette.current.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
}

/** What Pofuduk can wear: only what was earned by playing; each one says how it is earned. */
@Composable
private fun CharacterSheet(hub: SkyWorldHub) {
    val palette = LocalPalette.current
    val progress = hub.progress
    val cloud = remember { cloudBodyPath() }
    val worn = SkyAccessorySlot.entries.mapNotNull { progress.equippedAccessories[it] }
    if (progress.unlockedAccessories.isNotEmpty()) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            Canvas(
                Modifier
                    .size(130.dp)
                    .semantics {
                        contentDescription = if (worn.isEmpty()) "Pofuduk, aksesuarsız" else "Pofuduk'un üstünde: ${worn.joinToString(", ") { it.displayName }}"
                    },
            ) {
                drawPofudukAt(Offset(size.width / 2, size.height / 2), size.width * 0.8f, CharacterMood.HAPPY, WeatherTheme.CLOUDY, 1.0, cloud, worn)
            }
        }
    }
    Note("Seçtiklerin Gökyüzü Dünyası'nda, meydanda ve oyunlarda Pofuduk'un üstünde görünür. Bir adada o adanın kıyafeti de eklenir.")
    if (progress.unlockedAccessories.isEmpty()) {
        Text(SkyWorldTexts.CHARACTER_EMPTY, color = palette.ink, fontSize = 16.sp)
    }
    for (slot in SkyAccessorySlot.entries) {
        val items = SkyAccessory.entries.filter { it.slot == slot }
        if (items.isEmpty()) continue
        SectionTitle(slot.title)
        items.forEach { AccessoryRow(it, progress, hub) }
    }
}

@Composable
private fun AccessoryRow(item: SkyAccessory, progress: SkyWorldProgress, hub: SkyWorldHub) {
    val palette = LocalPalette.current
    val owned = item in progress.unlockedAccessories
    val worn = progress.equippedAccessories[item.slot] == item
    if (owned) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(palette.surface, RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) { hub.toggleAccessory(item) }
                .padding(horizontal = 12.dp)
                .semantics { stateDescription = if (worn) "Giyiyor" else "Giymiyor" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(item.displayName, color = palette.ink, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(if (worn) "Giyiyor" else "Giy", color = palette.inkSecondary, fontSize = 14.sp)
        }
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .padding(12.dp)
                .semantics(mergeDescendants = true) { stateDescription = "Henüz kazanılmadı" },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("${item.displayName} (kilitli)", color = palette.ink, fontSize = 16.sp)
            Note(item.howToEarn)
        }
    }
}

@Composable
private fun BadgesSheet(hub: SkyWorldHub) {
    val palette = LocalPalette.current
    val progress = hub.progress
    Text(
        "${progress.totalStars} yıldız · Seviye ${progress.level} · Sonraki seviye için ${hub.nextLevelAt} yıldız",
        color = palette.ink, fontSize = 16.sp,
    )
    SectionTitle(SkyWorldTexts.BADGES_TITLE)
    SkyBadge.entries.forEach { badge ->
        val earned = badge in progress.badges
        Row(
            Modifier
                .fillMaxWidth()
                .background(palette.surface, RoundedCornerShape(12.dp))
                .padding(12.dp)
                .semantics(mergeDescendants = true) { stateDescription = if (earned) "Kazanıldı" else "Henüz kazanılmadı" },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SkyGlyph(30) { glyphBadge(badge, if (earned) palette.accent else palette.inkSecondary.copy(alpha = 0.5f), inItsColours = earned) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(badge.displayName, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Note(badge.howToEarn)
            }
            Text(if (earned) "Kazanıldı" else "Kilitli", color = palette.inkSecondary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun DailySheet(hub: SkyWorldHub) {
    val palette = LocalPalette.current
    Note(SkyWorldTexts.DAILY_NOTE)
    hub.world.dailyTasks().forEach { entry ->
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(palette.surface, RoundedCornerShape(12.dp))
                .padding(12.dp)
                .semantics(mergeDescendants = true) { stateDescription = if (entry.isDone) "Tamamlandı" else "Yapılmadı" },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SkyGlyph(22) { if (entry.isDone) glyphCheck(palette.accent) else drawCircle(palette.inkSecondary, 9f, Offset(12f, 12f), style = androidx.compose.ui.graphics.drawscope.Stroke(2f)) }
            Text(entry.task.title, color = palette.ink, fontSize = 16.sp)
        }
    }
}

@Composable
private fun SettingsSheet(hub: SkyWorldHub) {
    val palette = LocalPalette.current
    val progress = hub.progress
    SectionTitle(SkyWorldTexts.DIFFICULTY_TITLE)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SkyDifficulty.entries.forEach { difficulty ->
            PillButton(
                difficulty.title, { hub.selectDifficulty(difficulty) }, Modifier.weight(1f),
                primary = progress.difficulty == difficulty, horizontalPadding = 8.dp,
            )
        }
    }
    Note(progress.difficulty.summary)
    SettingSwitch(SkyWorldTexts.SOUND_TITLE, progress.isSoundOn, enabled = !hub.isMutedAtHome) { on -> hub.update { it.copy(isSoundOn = on) } }
    if (hub.isMutedAtHome) Note("Ses ana ekranda kapalı. Açmak için ana ekrandaki hoparlör düğmesine dokun.")
    SettingSwitch(SkyWorldTexts.REDUCE_CAMERA_TITLE, progress.reducesCameraMotion) { on -> hub.update { it.copy(reducesCameraMotion = on) } }
    SettingSwitch(SkyWorldTexts.EASY_CONTROLS_TITLE, progress.easyControls) { on -> hub.update { it.copy(easyControls = on) } }
    Note("Bu oyunlarda reklam, sohbet, konum, mikrofon, takip ve satın alma yoktur. İlerlemen yalnızca bu cihazda saklanır; Ayarlar'daki \"Verilerimi sil\" onu da siler.")
}

@Composable
private fun SettingSwitch(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(palette.surface, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = if (enabled) palette.ink else palette.inkSecondary, fontSize = 16.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Start)
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
