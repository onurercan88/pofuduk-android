package com.pofuduk.app.skyworld

import androidx.activity.compose.BackHandler
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalView
import android.os.PowerManager
import android.view.ViewTreeObserver
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.minigame.AdventureButton
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.minigame.AdventureSpokenText
import com.pofuduk.app.minigame.PortraitWhileShown
import com.pofuduk.app.ui.DialogBarIcons
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.app.ui.theme.PofudukTheme
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.skyworld.SkyBadge
import com.pofuduk.core.skyworld.SkyCameraPlan
import com.pofuduk.core.skyworld.SkyDailyTask
import com.pofuduk.core.skyworld.SkyFlight
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyIsland
import com.pofuduk.core.skyworld.SkyVec3
import com.pofuduk.core.skyworld.SkyWorldLayout
import com.pofuduk.core.skyworld.SkyWorldTexts
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private val SkyTop = Color(0.55f, 0.72f, 0.97f)
private val SkyHorizon = Color(0.95f, 0.90f, 1.0f)

/** The island's ground and accent colours (list rows, cards, flat view). */
internal fun SkyIsland.ground(): Color = when (this) {
    SkyIsland.SUN -> Color(0.99f, 0.84f, 0.45f)
    SkyIsland.RAINFOREST -> Color(0.50f, 0.80f, 0.55f)
    SkyIsland.SNOW -> Color(0.93f, 0.97f, 1.0f)
    SkyIsland.STORM -> Color(0.62f, 0.55f, 0.80f)
    SkyIsland.RAINBOW -> Color(0.95f, 0.78f, 0.93f)
}

internal fun SkyIsland.accent(): Color = when (this) {
    SkyIsland.SUN -> Color(0.97f, 0.62f, 0.10f)
    SkyIsland.RAINFOREST -> Color(0.16f, 0.58f, 0.36f)
    SkyIsland.SNOW -> Color(0.12f, 0.52f, 0.80f)
    SkyIsland.STORM -> Color(0.45f, 0.32f, 0.80f)
    SkyIsland.RAINBOW -> Color(0.84f, 0.30f, 0.62f)
}

/**
 * The Sky World in a window of its own over the home screen: touches and TalkBack stay in it (the home screen is still
 * there underneath, as it was), and it also covers the loading picture, so the two follow each other without a flash.
 * Nothing is shown without a world or the loading picture.
 */
@Composable
fun SkyWorldHost(hub: SkyWorldHub?, isLoading: Boolean, feedback: AdventureFeedback) {
    if (hub == null && !isLoading) return
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        ),
    ) {
        // Every sky here is light, also at night, but not the storm's.
        DialogBarIcons(dark = hub?.session is StormEscapeSession)
        if (hub != null) SkyWorldScreen(hub, feedback) else SkyWorldLoading()
    }
}

/**
 * The whole Sky World: the world behind, the top bar, Pofuduk's caption, and below it either the island list or the
 * chosen island's card. A mini game takes the whole screen while it is played.
 */
@Composable
fun SkyWorldScreen(hub: SkyWorldHub, feedback: AdventureFeedback) {
    PortraitWhileShown()
    val systemStill = rememberReduceMotion()
    LaunchedEffect(hub) {
        hub.systemReducesMotion = systemStill
        hub.begin()
    }
    // Whatever covers the screen (the notification shade, a call) pauses it: this window loses focus, not the activity's.
    val view = LocalView.current
    DisposableEffect(view, hub) {
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus -> if (!hasFocus) hub.pauseForBackground() }
        view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        onDispose { view.viewTreeObserver.removeOnWindowFocusChangeListener(listener) }
    }
    val session = hub.session
    BackHandler(enabled = session == null) {
        when {
            hub.sheet != null -> hub.sheet = null
            hub.selected != null -> hub.backToSquare()
            else -> hub.close()
        }
    }
    // Into a game and back out: through the clouds (they only fade with Reduce Motion).
    val still = systemStill || hub.progress.reducesCameraMotion
    // A new screen starts covered (not a frame later), except the very first one.
    val started = remember { booleanArrayOf(false) }
    val cover = remember(session == null) { Animatable(if (started[0]) 1f else 0f) }
    LaunchedEffect(cover) {
        started[0] = true
        if (cover.value > 0f) cover.animateTo(0f, tween(if (still) 300 else 800, easing = FastOutSlowInEasing))
    }
    PofudukTheme(forceLight = true) {
        Box(Modifier.fillMaxSize()) {
            if (session != null) {
                GameScreen(hub, session, feedback)
            } else {
                Square(hub, still)
                hub.sheet?.let { SkyWorldSheetView(hub, it) }
            }
            SkyCloudCurtain(cover.value, still)
        }
    }
}

@Composable
private fun GameScreen(hub: SkyWorldHub, session: SkyGameSession, feedback: AdventureFeedback) {
    when (session) {
        is StarCatcherSession -> StarCatcherGame(session, feedback) { hub.leaveGame() }
        is StormEscapeSession -> StormEscapeGame(session, feedback) { hub.leaveGame() }
        is WaterCycleSession -> WaterCycleGame(session, feedback) { hub.leaveGame() }
        is SnowflakeSession -> SnowflakeGame(session, feedback) { hub.leaveGame() }
        is RainbowSession -> RainbowGame(session, feedback) { hub.leaveGame() }
        else -> Unit
    }
}

// The square

@Composable
private fun Square(hub: SkyWorldHub, reducesMotion: Boolean) {
    // TalkBack reads the caption itself; the voice stays quiet then.
    val announcement = hub.captionAnnouncement
    val captionCount = hub.audio.captionCount
    Box(Modifier.fillMaxSize()) {
        FlatWorld(hub, reducesMotion)
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 8.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TopBar(hub)
            // Scrolls only when it has to (small phone, large text); the top bar stays where it is.
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.BottomCenter) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Caption(hub)
                    val info = hub.selectedInfo
                    if (info != null) IslandCard(info, hub) else IslandList(hub)
                }
            }
        }
    }
    LaunchedEffect(captionCount) { announcement?.let { hub.world.audio.announceCaption(it) } }
}

@Composable
private fun TopBar(hub: SkyWorldHub) {
    val palette = LocalPalette.current
    val progress = hub.progress
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundBarButton(SkyWorldTexts.EXIT_BUTTON, { hub.close() }) { glyphHome(palette.ink) }
            Text(
                SkyWorldTexts.SQUARE_TITLE, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .heightIn(min = 44.dp)
                    .background(palette.surfaceStrong, RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics { heading() },
            )
            Spacer(Modifier.weight(1f))
            RoundBarButton(SkyWorldTexts.SETTINGS_TITLE, { hub.sheet = SkyWorldSheet.SETTINGS }) { glyphGear(palette.ink) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val done = hub.world.dailyTasks().count { it.isDone }
            Pill("${progress.totalStars} yıldız", "${progress.totalStars}", { glyphStar(Color(0.70f, 0.44f, 0f)) }) { hub.sheet = SkyWorldSheet.BADGES }
            Pill("Seviye ${progress.level}. Sonraki seviye ${hub.nextLevelAt} yıldızda.", "Seviye ${progress.level}", { glyphLevel(palette.accent) }) { hub.sheet = SkyWorldSheet.BADGES }
            Pill("${progress.badges.size} rozet, toplam ${SkyBadge.entries.size}", "${progress.badges.size}/${SkyBadge.entries.size}", { glyphBadge(palette.accent) }) { hub.sheet = SkyWorldSheet.BADGES }
            Pill("Bugünün mini görevleri", "$done/${SkyDailyTask.entries.size}", { glyphChecklist(palette.ink) }) { hub.sheet = SkyWorldSheet.DAILY }
            Pill(SkyWorldTexts.CHARACTER_TITLE, "Kıyafet", { glyphShirt(palette.accent) }) { hub.sheet = SkyWorldSheet.CHARACTERS }
        }
    }
}

@Composable
private fun RoundBarButton(label: String, onClick: () -> Unit, glyph: DrawScope.() -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(palette.surfaceStrong)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { SkyGlyph(20, glyph) }
}

@Composable
private fun Pill(label: String, text: String, glyph: DrawScope.() -> Unit, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .background(palette.surfaceStrong)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp)
            .semantics { contentDescription = label },
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        SkyGlyph(16, glyph)
        Text(text, color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** What Pofuduk is saying, with the word lit up. */
@Composable
private fun Caption(hub: SkyWorldHub) {
    val audio = hub.audio
    if (audio.captionLines.isEmpty()) return
    val palette = LocalPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            // Opaque underneath: in the flat view the island names would show through the words.
            .background(Color.White, RoundedCornerShape(16.dp))
            .background(palette.surfaceStrong, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        Alignment.Center,
    ) { AdventureSpokenText(audio.captionLines, audio.track, 16.sp) }
}

// The flat world

/**
 * The world drawn flat: the islands sit where the 3D camera would show them. The islands are buttons, and the list
 * below always works too. What moves reads the clock while drawing and has a layer of its own, so a frame neither
 * composes anything nor draws the still parts (bridges, islands) again.
 */
@Composable
private fun FlatWorld(hub: SkyWorldHub, reducesMotion: Boolean) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val cloud = remember { cloudBodyPath() }
    // As in the iOS world, less movement stills the islands, the clouds and the weather; he himself only grows calmer.
    SkyFrameLoop { hub.tick(it) }
    val motion = remember(hub, reducesMotion) {
        val saver = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        SquareMotion(
            { hub.squareTime }, hub.progress.graphicsQuality.effectDensity(isLowPowerMode = saver), reducesMotion,
            bobs = !hub.audio.usesScreenReader, // a button that moves with every frame keeps TalkBack busy
        )
    }
    LaunchedEffect(hub) { snapshotFlow { hub.audio.track.status == PlaybackStatus.SPEAKING }.collect { hub.voiceChanged(it) } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0.62f, 0.78f, 0.98f), Color(0.93f, 0.90f, 1.0f))))) {
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        val aspect = width / max(1f, height)
        fun point(x: Float, y: Float) = Offset((x + 1) / 2 * width, (1 - y) / 2 * height)

        val squareProjection = SkyCameraPlan.overview.project(SkyVec3(0f, 0.9f, 0f), aspect)
        val squareStand = squareProjection?.let {
            // In the middle of the square's white cloud.
            FlatStand(point(it.x, it.y), 2 * SkyWorldLayout.SQUARE_RADIUS * it.size * height / 2, ground = 0.36f)
        }

        // Where Pofuduk is going: the square, or the front right of the chosen island. The camera comes closer to it and
        // puts the island in the upper half, above the card (as the 3D world's camera does).
        val destination = hub.selected
        var landing: FlatStand? = null
        // Pixels per metre at the island he goes to: he bobs with it once he is there.
        var landingScale = 0f
        var cameraTarget = FlatCamera.HOME
        if (destination != null) {
            val placement = SkyWorldLayout.placement(destination)
            SkyCameraPlan.overview.project(placement.position, aspect)?.let { p ->
                val centre = point(p.x, p.y)
                val u = p.size * height / 2
                val diameter = 2 * u * SkyFlight.stand(destination).scale / SkyFlight.square.scale
                val feet = islandSurface(centre, u, placement.radius, 0.5f, 0.62f)
                landing = FlatStand(Offset(feet.x, feet.y - 0.22f * diameter), diameter, ground = 0.22f)
                landingScale = u
                cameraTarget = FlatCamera(CLOSE_UP, width / 2 - centre.x * CLOSE_UP, 0.42f * height - centre.y * CLOSE_UP)
            }
        }
        val skyClouds = remember(width, height) { SkyClouds(width, height) }
        val target = landing ?: squareStand
        // He and the camera start from where they were last seen, so a move that is cut short never jumps.
        val started = remember { booleanArrayOf(false) }
        val lastSeen = remember { arrayOfNulls<FlatStand>(1) }
        val lastCamera = remember { arrayOf(FlatCamera.HOME) }
        val from = remember(destination) { lastSeen[0] }
        val cameraFrom = remember(destination) { lastCamera[0] }
        val progress = remember(destination) { Animatable(if (!started[0] || reducesMotion) 1f else 0f) }
        LaunchedEffect(progress) {
            started[0] = true
            if (progress.value < 1f) progress.animateTo(1f, tween((SkyFlight.duration(false) * 1000).toInt(), easing = LinearEasing))
        }
        /** [bob]: how far the island he is landing on is above its place right now (pixels). */
        fun standNow(bob: Float = 0f): FlatStand? {
            val to = target ?: return null
            val start = from ?: to
            val e = SkyCameraPlan.ease(progress.value)
            val distance = (to.center - start.center).getDistance()
            val lift = sin(e * PI.toFloat()) * (0.2f * to.diameter + 0.12f * distance)
            return FlatStand(
                Offset(
                    start.center.x + (to.center.x - start.center.x) * e,
                    start.center.y + (to.center.y - start.center.y) * e - lift - bob * progress.value,
                ),
                start.diameter + (to.diameter - start.diameter) * e,
                start.ground + (to.ground - start.ground) * e,
                lift,
            )
        }
        fun cameraNow(): FlatCamera {
            val e = SkyCameraPlan.ease(progress.value)
            val now = FlatCamera(
                cameraFrom.scale + (cameraTarget.scale - cameraFrom.scale) * e,
                cameraFrom.x + (cameraTarget.x - cameraFrom.x) * e,
                cameraFrom.y + (cameraTarget.y - cameraFrom.y) * e,
            )
            lastCamera[0] = now
            return now
        }

        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val camera = cameraNow()
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = camera.scale
                scaleY = camera.scale
                translationX = camera.x
                translationY = camera.y
            },
        ) {
            // The clouds drift behind everything, in a layer of their own: they are drawn with every frame.
            Canvas(Modifier.fillMaxSize().graphicsLayer()) { skyClouds.draw(this, motion) }
            // The bridges lie behind the square and the islands.
            Canvas(Modifier.fillMaxSize()) { drawBridges(SkyWorldLayout.bridges) }
            // The square: a white cloud (Pofuduk stands on it, or flies to an island and leaves it empty).
            if (squareStand != null) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = squareStand.diameter / 2
                    drawOval(Color.White, Offset(squareStand.center.x - r * 1.2f, squareStand.center.y + r * 0.35f), Size(r * 2.4f, r * 0.7f))
                }
            }
            // The islands far to near.
            for (placement in SkyWorldLayout.placements.sortedBy { it.position.z }) {
                val p = SkyCameraPlan.overview.project(placement.position, aspect) ?: continue
                IslandSpot(placement, point(p.x, p.y), p.size * height / 2, hub.selected == placement.island, destination == null, motion) { hub.select(placement.island) }
            }
            // Pofuduk, over everything.
            val outfit = hub.outfit
            Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                val bob = if (destination == null) 0f else motion.bob(SkyWorldLayout.placement(destination)) * landingScale
                val stand = standNow(bob) ?: return@Canvas
                lastSeen[0] = stand
                val pose = hub.pose()
                // His shadow lies where he would land, and is smaller while he jumps.
                val groundY = stand.center.y + stand.lift + stand.ground * stand.diameter
                val shadowWidth = stand.diameter * 0.8f * max(0.4f, 1 - pose.offset.y * 0.8f)
                drawOval(Color.Black.copy(alpha = 0.12f), Offset(stand.center.x - shadowWidth / 2, groundY - shadowWidth * 0.1f), Size(shadowWidth, shadowWidth * 0.2f))
                drawPofudukAt(stand.center, stand.diameter, CharacterMood.IDLE, WeatherTheme.CLOUDY, hub.squareTime, cloud, outfit, pose = pose)
            }
            // A tap on him is answered (the clouds around him are not buttons). It stays while he hops and bobs a little.
            val tapSize = with(density) { ((target?.diameter ?: 0f) / 2).toDp() }
            Box(
                Modifier
                    .offset {
                        val stand = standNow()
                        if (stand == null) IntOffset.Zero
                        else IntOffset((stand.center.x - stand.diameter / 2).roundToInt(), (stand.center.y - stand.diameter / 2).roundToInt())
                    }
                    .size(tapSize * 2)
                    .clip(CircleShape)
                    .clickable(null, indication = null, onClickLabel = "Pofuduk'a dokun") { hub.tapPofuduk() }
                    .clearAndSetSemantics {},
            )
        }
    }
}

/** How much closer the camera comes to a chosen island. */
private const val CLOSE_UP = 1.3f

/** The flat world's camera: everything is drawn at [scale] and moved by ([x], [y]). */
private class FlatCamera(val scale: Float, val x: Float, val y: Float) {
    companion object {
        val HOME = FlatCamera(1f, 0f, 0f)
    }
}

/**
 * Pofuduk's place on the screen: where his middle is, how wide he is, how far under his middle his shadow lies (in
 * widths) and how high he flies above the straight way.
 */
private class FlatStand(val center: Offset, val diameter: Float, val ground: Float, val lift: Float = 0f)

// Islands: list and card

/** The five islands as a list: always there, so the world works without a finger on the islands and with TalkBack. */
@Composable
private fun IslandList(hub: SkyWorldHub) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            SkyWorldTexts.LIST_TITLE, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier
                .background(palette.surfaceStrong, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .semantics { heading() },
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            hub.islands.forEach { info -> IslandRow(info) { hub.select(info.island) } }
        }
    }
}

@Composable
private fun IslandRow(info: IslandInfo, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier
            .width(150.dp)
            .fillMaxHeight()
            .heightIn(min = 96.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surfaceStrong)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(10.dp)
            .clearAndSetSemantics { contentDescription = info.spokenSummary },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SkyGlyph(28) { islandGlyph(info.island, info.island.accent()) }
        Text(info.island.displayName, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(
            if (info.isPlayable) (if (info.bestScore > 0) "${SkyWorldTexts.BEST_SCORE_LABEL}: ${info.bestScore}" else SkyWorldTexts.NO_SCORE_YET) else "Çok yakında",
            color = palette.inkSecondary, fontSize = 13.sp, textAlign = TextAlign.Center,
        )
        if (info.hasBadge) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                SkyGlyph(14) { glyphBadge(palette.accent) }
                Text("Rozet", color = palette.ink, fontSize = 13.sp)
            }
        }
    }
}

/** The chosen island: its name, a short description, the best score and "Oyna". */
@Composable
private fun IslandCard(info: IslandInfo, hub: SkyWorldHub) {
    val palette = LocalPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(palette.surfaceStrong, RoundedCornerShape(22.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            SkyGlyph(32) { islandGlyph(info.island, info.island.accent()) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(info.island.displayName, color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
                Text(info.game.title, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("${info.island.atmosphere} ${info.game.summary}", color = palette.ink, fontSize = 16.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                SkyGlyph(14) { glyphTrophy(palette.inkSecondary) }
                Text(
                    "${SkyWorldTexts.BEST_SCORE_LABEL}: ${if (info.bestScore > 0) info.bestScore.toString() else SkyWorldTexts.NO_SCORE_YET}",
                    color = palette.inkSecondary, fontSize = 14.sp,
                )
            }
            Text("Mod: ${hub.progress.difficulty.title}", color = palette.inkSecondary, fontSize = 14.sp)
        }
        if (!info.isPlayable) Text("Bu oyun çok yakında burada olacak.", color = palette.inkSecondary, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AdventureButton("Meydana dön", Modifier.weight(1f), prominent = false) { hub.backToSquare() }
            AdventureButton(SkyWorldTexts.PLAY_BUTTON, Modifier.weight(1f)) { hub.play() }
        }
    }
}

// Loading

/** Shown while the world is made: the face he has just laughed with on the home screen, and the system's spinner. */
@Composable
fun SkyWorldLoading() {
    val cloud = remember { cloudBodyPath() }
    PofudukTheme(forceLight = true) {
        val palette = LocalPalette.current
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(SkyTop, SkyHorizon)))
                .clearAndSetSemantics { contentDescription = SkyWorldTexts.LOADING },
            Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Canvas(Modifier.size(230.dp)) {
                    drawPofudukAt(Offset(size.width / 2, size.height / 2), size.width, CharacterMood.CELEBRATING, WeatherTheme.CLOUDY, 1.0, cloud, emptyList())
                }
                Row(
                    Modifier
                        .background(Color.White, RoundedCornerShape(16.dp))
                        .background(palette.surfaceStrong, RoundedCornerShape(16.dp))
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = palette.accent, strokeWidth = 3.dp)
                    Text(SkyWorldTexts.LOADING, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

// Small symbols, drawn in a 24 × 24 box.

internal fun DrawScope.islandGlyph(island: SkyIsland, color: Color) {
    when (island) {
        SkyIsland.SUN -> glyphSun(color)
        SkyIsland.RAINFOREST -> glyphRainCloud(color)
        SkyIsland.SNOW -> glyphSnowflake(color)
        SkyIsland.STORM -> glyphBoltCloud(color)
        SkyIsland.RAINBOW -> glyphRainbow()
    }
}

/** Each badge's own symbol, as on iOS (`SkyBadge.symbolName`). [inItsColours] false: the rainbow is in [color], too. */
internal fun DrawScope.glyphBadge(badge: SkyBadge, color: Color, inItsColours: Boolean = true) {
    when (badge) {
        SkyBadge.CLOUD_STAR -> translate(0f, 1.5f) { drawPath(cloudShape(), color) } // to the middle of its box
        SkyBadge.SUN -> glyphSun(color)
        SkyBadge.RAINBOW -> glyphRainbow(if (inItsColours) null else color)
        SkyBadge.SNOW_CRYSTAL -> glyphSnowflake(color)
        SkyBadge.STORM_MASTER -> glyphBolt(color)
    }
}

private fun cloudShape(): Path = Path().apply {
    moveTo(6f, 16f)
    cubicTo(2f, 16f, 2f, 10f, 6.5f, 10f)
    cubicTo(7f, 5f, 15f, 4f, 16.5f, 9.5f)
    cubicTo(21.5f, 9f, 22.5f, 16f, 18f, 16f)
    close()
}

private fun DrawScope.glyphRainCloud(color: Color) {
    drawPath(cloudShape(), color)
    for (x in listOf(8f, 12f, 16f)) drawLine(color, Offset(x, 18.5f), Offset(x - 1.5f, 22f), 1.8f, StrokeCap.Round)
}

private fun DrawScope.glyphBoltCloud(color: Color) {
    drawPath(cloudShape(), color)
    val bolt = Path().apply { moveTo(13f, 13f); lineTo(9.5f, 19f); lineTo(12.5f, 19f); lineTo(11f, 23f); lineTo(16f, 16.5f); lineTo(13f, 16.5f); close() }
    drawPath(bolt, Color(1f, 0.82f, 0.30f))
    drawPath(bolt, Color(0.55f, 0.28f, 0.05f), style = Stroke(1f, join = StrokeJoin.Round))
}

private fun DrawScope.glyphSnowflake(color: Color) {
    for (i in 0 until 3) {
        val angle = Math.toRadians(i * 60.0 + 90).toFloat()
        val dx = kotlin.math.cos(angle) * 10f
        val dy = kotlin.math.sin(angle) * 10f
        drawLine(color, Offset(12f - dx, 12f - dy), Offset(12f + dx, 12f + dy), 2.2f, StrokeCap.Round)
    }
    drawCircle(color, 2.2f, Offset(12f, 12f))
}

private fun DrawScope.glyphBolt(color: Color) {
    val bolt = Path().apply { moveTo(14.5f, 2f); lineTo(5f, 13.5f); lineTo(11f, 13.5f); lineTo(9.5f, 22f); lineTo(19f, 10f); lineTo(13f, 10f); close() }
    drawPath(bolt, color)
    drawPath(bolt, color, style = Stroke(1.2f, join = StrokeJoin.Round))
}

/** [only]: all its bands in one colour. */
private fun DrawScope.glyphRainbow(only: Color? = null) {
    val colors = listOf(Color(0.96f, 0.36f, 0.40f), Color(1f, 0.62f, 0.30f), Color(1f, 0.86f, 0.35f), Color(0.35f, 0.65f, 0.95f))
    colors.forEachIndexed { i, c ->
        val r = 10f - i * 2.4f
        val arc = Path().apply { arcTo(androidx.compose.ui.geometry.Rect(12f - r, 19f - r, 12f + r, 19f + r), 180f, 180f, forceMoveTo = true) }
        drawPath(arc, only ?: c, style = Stroke(if (only == null) 2.2f else 1.6f))
    }
}

private fun DrawScope.glyphHome(color: Color) {
    val roof = Path().apply { moveTo(2.5f, 12f); lineTo(12f, 3.5f); lineTo(21.5f, 12f); lineTo(19f, 12f); lineTo(19f, 20.5f); lineTo(14f, 20.5f); lineTo(14f, 14.5f); lineTo(10f, 14.5f); lineTo(10f, 20.5f); lineTo(5f, 20.5f); lineTo(5f, 12f); close() }
    drawPath(roof, color)
    drawPath(roof, color, style = Stroke(1.5f, join = StrokeJoin.Round))
}

private fun DrawScope.glyphGear(color: Color) {
    drawCircle(color, 6.5f, Offset(12f, 12f), style = Stroke(3.2f))
    for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0).toFloat()
        drawLine(color, Offset(12f + kotlin.math.cos(a) * 8f, 12f + kotlin.math.sin(a) * 8f), Offset(12f + kotlin.math.cos(a) * 10.5f, 12f + kotlin.math.sin(a) * 10.5f), 3f, StrokeCap.Round)
    }
    drawCircle(color, 2f, Offset(12f, 12f))
}

private fun DrawScope.glyphLevel(color: Color) {
    drawCircle(color, 9.5f, Offset(12f, 12f))
    val arrow = Path().apply { moveTo(12f, 17f); lineTo(12f, 7.5f); moveTo(7.5f, 11.5f); lineTo(12f, 7f); lineTo(16.5f, 11.5f) }
    drawPath(arrow, Color.White, style = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

internal fun DrawScope.glyphBadge(color: Color) {
    val ribbon = Path().apply { moveTo(8f, 14f); lineTo(6f, 22f); lineTo(12f, 19f); lineTo(18f, 22f); lineTo(16f, 14f); close() }
    drawPath(ribbon, color)
    drawCircle(color, 7f, Offset(12f, 9.5f))
    drawPath(starPath(12f, 9.8f, 3.6f), Color.White)
}

private fun DrawScope.glyphChecklist(color: Color) {
    for (row in 0 until 3) {
        val y = 6f + row * 6f
        drawLine(color, Offset(10f, y), Offset(21f, y), 2.2f, StrokeCap.Round)
        val tick = Path().apply { moveTo(3f, y); lineTo(4.8f, y + 1.8f); lineTo(7.5f, y - 1.6f) }
        drawPath(tick, color, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun DrawScope.glyphShirt(color: Color) {
    val shirt = Path().apply {
        moveTo(8f, 3.5f); lineTo(2.5f, 7f); lineTo(5f, 11.5f); lineTo(7.5f, 10.2f); lineTo(7.5f, 21f); lineTo(16.5f, 21f)
        lineTo(16.5f, 10.2f); lineTo(19f, 11.5f); lineTo(21.5f, 7f); lineTo(16f, 3.5f); quadraticTo(12f, 7.5f, 8f, 3.5f); close()
    }
    drawPath(shirt, color)
}

internal fun DrawScope.glyphTrophy(color: Color) {
    val cup = Path().apply { moveTo(6f, 3.5f); lineTo(18f, 3.5f); lineTo(17f, 11f); cubicTo(16.5f, 14f, 7.5f, 14f, 7f, 11f); close() }
    drawPath(cup, color)
    drawLine(color, Offset(12f, 13.5f), Offset(12f, 18.5f), 2.4f)
    drawRoundRectSimple(color, 7f, 18.5f, 10f, 2.6f)
    drawPath(Path().apply { moveTo(6f, 5f); cubicTo(2f, 5f, 2f, 10f, 7f, 10.5f) }, color, style = Stroke(1.8f))
    drawPath(Path().apply { moveTo(18f, 5f); cubicTo(22f, 5f, 22f, 10f, 17f, 10.5f) }, color, style = Stroke(1.8f))
}

private fun DrawScope.drawRoundRectSimple(color: Color, x: Float, y: Float, w: Float, h: Float) =
    drawRoundRect(color, Offset(x, y), Size(w, h), androidx.compose.ui.geometry.CornerRadius(1.3f, 1.3f))
