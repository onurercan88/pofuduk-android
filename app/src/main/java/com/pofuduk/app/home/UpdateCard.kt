package com.pofuduk.app.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.UpdateAvailability
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.update.AppVersion
import com.pofuduk.core.update.StoreVersionSource
import com.pofuduk.core.update.UpdateNotice
import com.pofuduk.core.update.UpdateTexts
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google's in-app update library, only asked, never told to update: "Güncelle" opens the store page, as on the iPhone. It knows staged
 * releases and test tracks. Without Google Play, or for an app that did not come from it, it fails, and the card stays away.
 */
class PlayStoreVersionSource(context: Context) : StoreVersionSource {
    private val manager by lazy { AppUpdateManagerFactory.create(context.applicationContext) }

    override suspend fun newestVersion(): AppVersion? = suspendCancellableCoroutine { waiting ->
        manager.appUpdateInfo
            .addOnSuccessListener { info ->
                val isThere = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
                waiting.resume(if (isThere) AppVersion.ofCode(info.availableVersionCode()) else null)
            }
            .addOnFailureListener { waiting.resumeWithException(it) }
    }
}

/** Whether the card "Pofuduk'un yeni sürümü var." is on the home screen (iOS `UpdateCardModel`). The rules are [UpdateNotice]'s. */
class UpdateCardState(private val notice: UpdateNotice, private val source: StoreVersionSource, private val now: () -> Instant) {
    /** The store has a newer version, and it was not put off. */
    var isDue by mutableStateOf(notice.isShown(now()))
        private set

    /** Debug builds only (`--ez updateCard true`): the card without any news, over sample weather, too. */
    var isSample by mutableStateOf(false)
        private set

    suspend fun refresh() {
        notice.ask(source, now())
        isDue = notice.isShown(now())
    }

    /** "Sonra" */
    fun putOff() {
        notice.putOff(now())
        isSample = false
        isDue = false
    }

    fun showSample() {
        isSample = true
    }

    /** "Verilerimi sil" */
    fun erase() {
        notice.erase()
        isDue = false
    }
}

/** Small on purpose: the weather is what the screen is for. */
@Composable
fun UpdateCard(onLater: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val sentence = @Composable { modifier: Modifier ->
        Text(UpdateTexts.SENTENCE, color = palette.ink, fontSize = 16.sp, modifier = modifier)
    }
    val later = @Composable { modifier: Modifier ->
        Box(
            modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = UpdateTexts.LATER_HINT, onClick = onLater)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(UpdateTexts.LATER, color = palette.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    val update = @Composable { modifier: Modifier ->
        PillButton(
            UpdateTexts.UPDATE, onClick = { openStorePage(context) }, horizontalPadding = 16.dp,
            // Only what TalkBack says: the button's own click stays.
            modifier = modifier.semantics { onClick(UpdateTexts.UPDATE_HINT, action = null) },
        )
    }
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = palette.surface,
        border = BorderStroke(1.dp, palette.surfaceStroke),
    ) {
        BoxWithConstraints(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            // The width as the letters see it: twice as large ones have half the room.
            val room = maxWidth / LocalDensity.current.fontScale
            when {
                room >= 280.dp -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    sentence(Modifier.weight(1f))
                    later(Modifier)
                    update(Modifier)
                }
                room >= 180.dp -> Column {
                    sentence(Modifier.padding(top = 4.dp))
                    Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        later(Modifier)
                        update(Modifier)
                    }
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    sentence(Modifier.padding(vertical = 4.dp))
                    update(Modifier.fillMaxWidth())
                    later(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Pofuduk in Google Play's own app (not in another shop that answers `market:`, too), otherwise on its page. */
private fun openStorePage(context: Context) {
    val id = context.packageName
    val shop = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).setPackage("com.android.vending")
    val page = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))
    for (intent in listOf(shop, page)) {
        try {
            return context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }
}
