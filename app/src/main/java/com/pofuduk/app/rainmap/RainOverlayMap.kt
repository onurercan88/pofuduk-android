package com.pofuduk.app.rainmap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.Place
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapFrame
import com.pofuduk.core.rainmap.RainMapLines
import com.pofuduk.core.rainmap.RainMapPalette
import com.pofuduk.core.rainmap.RainMapSurroundings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow

// OpenFreeMap: no account or key, no cookies; the map data is OpenStreetMap's (credited by the map itself).
// Always the light one: the colours of the rain are made for it (the iOS map is the same).
private const val STYLE = "https://tiles.openfreemap.org/styles/positron"

private const val RAIN = "pofuduk-rain"
private const val RELIEF = "pofuduk-relief"
private const val SHORE = "pofuduk-shore"
private const val CIRCLE = "pofuduk-circle"
private const val PLACE = "pofuduk-place"
private const val RADIUS = "pofuduk-radius"

private val ink = Color.rgb(43, 48, 84)
private const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

/**
 * A map with the rain on it, printed-map style: opaque colours with thin outlines, the relief shaded over them, the shore,
 * and a dashed circle around the place. All of it are layers of the map itself, below the place names, and the map keeps
 * its attribution button.
 */
@Composable
fun RainOverlayMap(
    shown: RainMapFrame?,
    place: Place?,
    /** false when the map under the rain could not be loaded, true once it is there. */
    onMapLoaded: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = remember { newMapView(context) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var scale by remember { mutableStateOf<MapScale?>(null) }
    val drawn = remember { IdentityHashMap<RainMapFrame, String>() }
    val report by rememberUpdatedState(onMapLoaded)

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { view.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> { view.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> { view.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> { view.onStop(); started = false }
                else -> Unit
            }
        }
        val failure = MapView.OnDidFailLoadingMapListener { report(false) }
        view.addOnDidFailLoadingMapListener(failure)
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.removeOnDidFailLoadingMapListener(failure)
            if (resumed) view.onPause()
            if (started) view.onStop()
            view.onDestroy()
        }
    }

    LaunchedEffect(view) {
        view.getMapAsync { ready ->
            ready.uiSettings.isRotateGesturesEnabled = false
            ready.uiSettings.isTiltGesturesEnabled = false
            // No closer than a city: the forecast has no street detail. No further than the relief is drawn (from 3.5),
            // which still shows all of the data on a narrow phone.
            ready.setMinZoomPreference(FURTHEST)
            ready.setMaxZoomPreference(9.0)
            val middle = place?.coordinate
            if (middle != null) {
                // The whole circle, with a little around it (at the size the map has on the screen).
                val widthDp = minOf(view.width, view.height).coerceAtLeast(1) / context.resources.displayMetrics.density
                val across = RainMapSurroundings.RADIUS_KM * 2 * 1000 * 1.08
                val zoom = log2(EARTH_M * cos(middle.latitude * PI / 180) / across * widthDp / TILE_DP)
                ready.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(middle.latitude, middle.longitude), zoom.coerceIn(FURTHEST, 9.0)))
            } else {
                val all = with(RainMap.coverage) { LatLngBounds.from(north, east, south, west) }
                ready.moveCamera(CameraUpdateFactory.newLatLngBounds(all, 0))
            }
            val measure = { scale = ready.cameraPosition.let { at -> at.target?.let { MapScale.fitting(at.zoom, it.latitude) } } }
            ready.addOnCameraMoveListener { measure() }
            ready.addOnCameraIdleListener { measure() }
            measure()
            map = ready
        }
    }

    LaunchedEffect(map) {
        val ready = map ?: return@LaunchedEffect
        val shore = withContext(Dispatchers.Default) { shore(context) }
        ready.setStyle(STYLE) { loaded ->
            loaded.nameInTurkish()
            loaded.recolour()
            loaded.addRain(shore)
            if (place != null) loaded.mark(place, context.resources.displayMetrics.density)
            style = loaded
            report(true)
        }
    }

    LaunchedEffect(style, shown) {
        val loaded = style ?: return@LaunchedEffect
        val json = shown?.let { frame -> drawn[frame] ?: withContext(Dispatchers.Default) { geoJson(frame) }.also { drawn[frame] = it } }
        if (loaded.isFullyLoaded) loaded.getSourceAs<GeoJsonSource>(RAIN)?.setGeoJson(json ?: EMPTY)
    }

    Box(modifier) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        scale?.let { ScaleBar(it, Modifier.align(Alignment.TopStart).padding(12.dp)) }
        North(Modifier.align(Alignment.TopEnd).padding(12.dp))
    }
}

private val inkColor = androidx.compose.ui.graphics.Color(ink)

/** The length of a round distance on the map. Always read from the light map, so always dark on white. */
@Composable
private fun ScaleBar(scale: MapScale, modifier: Modifier) {
    Column(
        modifier.clearAndSetSemantics {}
            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text("${scale.km} km", color = inkColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Box(Modifier.width(scale.widthDp.dp).height(5.dp).background(androidx.compose.ui.graphics.Color.White).padding(1.dp).background(inkColor))
    }
}

/** Which way is north ("K"); the map does not turn. */
@Composable
private fun North(modifier: Modifier) {
    Column(
        modifier.clearAndSetSemantics {}
            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("▲", color = inkColor, fontSize = 9.sp, lineHeight = 10.sp)
        Text("K", color = inkColor, fontSize = 12.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/** The world is this wide at the equator, and this many dp at zoom 0. */
private const val EARTH_M = 40_075_016.686
private const val TILE_DP = 512.0

/** The library draws tiles of level 5 in 256 dp from here on, and the relief has none above them. */
private const val FURTHEST = 3.55

private data class MapScale(val km: Int, val widthDp: Double) {
    companion object {
        /** The longest round distance that takes at most 90 dp. */
        fun fitting(zoom: Double, latitude: Double): MapScale {
            val kmPerDp = EARTH_M * cos(latitude * PI / 180) / (TILE_DP * 2.0.pow(zoom)) / 1000
            val km = listOf(1000, 500, 200, 100, 50, 20, 10, 5, 2).firstOrNull { it / kmPerDp <= 90 } ?: 1
            return MapScale(km, km / kmPerDp)
        }
    }
}

/** "Verilerimi sil": the map tiles kept on the phone show where the user looked. */
fun clearMapCache(context: Context) {
    MapLibre.getInstance(context)
    OfflineManager.getInstance(context).clearAmbientCache(null)
}

private fun newMapView(context: Context): MapView {
    MapLibre.getInstance(context)
    // A texture view draws correctly inside the full-screen dialog.
    // The map's "i" (credits) button, in the corner the hidden logo would have taken.
    val edge = (8 * context.resources.displayMetrics.density).toInt()
    val options = MapLibreMapOptions.createFromAttributes(context).textureMode(true).logoEnabled(false)
        .attributionMargins(intArrayOf(edge, edge, edge, edge))
    return MapView(context, options).apply { onCreate(null) }
}

/** The areas of a frame in the order they are painted: each over the lighter one of its kind. */
private fun geoJson(frame: RainMapFrame): String = buildString {
    fun colour(rgb: Int) = String.format(Locale.ROOT, "#%06X", rgb)
    append("""{"type":"FeatureCollection","features":[""")
    frame.areas.forEachIndexed { index, area ->
        val fill = RainMapPalette.color(area.kind, area.level)
        if (index > 0) append(',')
        append("""{"type":"Feature","properties":{"order":$index,"fill":"${colour(fill)}","line":"${colour(RainMapPalette.outline(fill))}"},""")
        append(""""geometry":{"type":"MultiPolygon","coordinates":""")
        append(area.shapes.joinToString(",", "[", "]") { shape -> shape.joinToString(",", "[", "]") { points(it + it.first()) } })
        append("}}")
    }
    append("]}")
}

private fun points(line: List<Coordinate>) = line.joinToString(",", "[", "]") { "[${it.longitude},${it.latitude}]" }

/** The shore that comes with the app (tools/rain-map/build_base.py in the iOS repo). */
private fun shore(context: Context): String {
    val lines = context.assets.open("rainmap/coast.json").use { RainMapLines.coast(it.readBytes()) }
    return """{"type":"MultiLineString","coordinates":${lines.joinToString(",", "[", "]", transform = ::points)}}"""
}

/** Cream land and pale sea like a printed map; woods, parks and towns would mix with the colours of the rain. */
private fun Style.recolour() {
    getLayerAs<BackgroundLayer>("background")?.setProperties(PropertyFactory.backgroundColor(Color.rgb(247, 243, 234)))
    getLayerAs<FillLayer>("water")?.setProperties(PropertyFactory.fillColor(Color.rgb(213, 223, 230)))
    layers.filter { it.id == "park" || it.id.startsWith("land") }.forEach { it.setProperties(PropertyFactory.visibility(Property.NONE)) }
}

/** From the lowest to the highest: the rain, its outlines, the relief, the shore; borders and names stay above them. */
private fun Style.addRain(shore: String) {
    val above = layers.firstOrNull { it.id.startsWith("boundary") || it is SymbolLayer }?.id
    fun add(layer: Layer) = if (above != null) addLayerBelow(layer, above) else addLayer(layer)

    addSource(GeoJsonSource(RAIN, EMPTY))
    add(
        FillLayer(RAIN, RAIN).withProperties(
            PropertyFactory.fillColor(Expression.toColor(Expression.get("fill"))),
            PropertyFactory.fillSortKey(Expression.get("order")),
        ),
    )
    add(
        LineLayer("$RAIN-line", RAIN).withProperties(
            PropertyFactory.lineColor(Expression.toColor(Expression.get("line"))),
            PropertyFactory.lineSortKey(Expression.get("order")),
            PropertyFactory.lineWidth(0.7f),
        ),
    )
    // Pictures of 512 pixels on 256 dp: sharp on a phone.
    val tiles = TileSet("2.1.0", "asset://rainmap/relief/{z}/{x}/{y}.webp").apply { minZoom = 5f; maxZoom = 7f }
    addSource(RasterSource(RELIEF, tiles, 256))
    add(RasterLayer(RELIEF, RELIEF).withProperties(PropertyFactory.rasterOpacity(0.6f), PropertyFactory.rasterFadeDuration(0f)))
    addSource(GeoJsonSource(SHORE, shore))
    add(LineLayer("$SHORE-halo", SHORE).withProperties(PropertyFactory.lineColor(Color.WHITE), PropertyFactory.lineWidth(3f)))
    add(LineLayer(SHORE, SHORE).withProperties(PropertyFactory.lineColor(Color.rgb(51, 61, 77)), PropertyFactory.lineWidth(1f)))
}

/**
 * The styles write English names ("Turkey"); the data has the Turkish ones. They are not put in capitals either:
 * the map would write "TÜRKIYE". Road numbers stay as they are.
 */
private fun Style.nameInTurkish() {
    val turkish = Expression.coalesce(Expression.get("name:tr"), Expression.get("name:latin"), Expression.get("name"))
    layers.filterIsInstance<SymbolLayer>()
        .filter { it.textField.expression?.toString()?.contains("name") == true }
        .forEach {
            it.setProperties(PropertyFactory.textField(turkish), PropertyFactory.textTransform(Property.TEXT_TRANSFORM_NONE))
        }
}

/** The place on the home screen, a ring and its name, and the dashed circle around it. */
private fun Style.mark(place: Place, density: Float) {
    val circle = RainMapSurroundings.circle(place.coordinate)
    addSource(GeoJsonSource(CIRCLE, """{"type":"LineString","coordinates":${points(circle)}}"""))
    val dashes = LineLayer(CIRCLE, CIRCLE).withProperties(
        PropertyFactory.lineColor(ink), PropertyFactory.lineOpacity(0.85f), PropertyFactory.lineWidth(1.5f),
        PropertyFactory.lineDasharray(arrayOf(4f, 3f)),
    )
    layers.firstOrNull { it is SymbolLayer }?.let { addLayerBelow(dashes, it.id) } ?: addLayer(dashes)
    chip(RADIUS, circle.first(), "${RainMapSurroundings.RADIUS_KM} km", 11f, density, Property.ICON_ANCHOR_CENTER, above = 0f)

    addSource(GeoJsonSource(PLACE, """{"type":"Point","coordinates":[${place.coordinate.longitude},${place.coordinate.latitude}]}"""))
    for ((width, color) in listOf(6f to Color.WHITE, 3f to ink)) {
        addLayer(
            CircleLayer("$PLACE-ring-$width", PLACE).withProperties(
                PropertyFactory.circleRadius(6f - width / 2),
                PropertyFactory.circleColor(Color.TRANSPARENT),
                PropertyFactory.circleStrokeWidth(width),
                PropertyFactory.circleStrokeColor(color),
            ),
        )
    }
    chip("$PLACE-name", place.coordinate, place.name, 14f, density, Property.ICON_ANCHOR_BOTTOM, above = 12f)
}

/** Words on a white chip. The map's own names keep clear of it, so the city is not named twice. */
private fun Style.chip(id: String, at: Coordinate, text: String, size: Float, density: Float, anchor: String, above: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = size * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val side = 6 * density
    val edge = 2 * density
    val height = paint.fontMetrics.run { descent - ascent }
    val bitmap = Bitmap.createBitmap(ceil(paint.measureText(text) + 2 * side).toInt(), ceil(height + 2 * edge).toInt(), Bitmap.Config.ARGB_8888)
    bitmap.density = (density * 160).toInt()
    Canvas(bitmap).apply {
        val box = RectF(0.5f, 0.5f, bitmap.width - 0.5f, bitmap.height - 0.5f)
        val shape = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(240, 255, 255, 255) }
        drawRoundRect(box, 5 * density, 5 * density, shape)
        shape.apply { style = Paint.Style.STROKE; strokeWidth = density / 2; color = Color.argb(64, 43, 48, 84) }
        drawRoundRect(box, 5 * density, 5 * density, shape)
        drawText(text, side, edge - paint.fontMetrics.ascent, paint)
    }
    addImage(id, bitmap)
    addSource(GeoJsonSource(id, """{"type":"Point","coordinates":[${at.longitude},${at.latitude}]}"""))
    addLayer(
        SymbolLayer(id, id).withProperties(
            PropertyFactory.iconImage(id),
            PropertyFactory.iconAnchor(anchor),
            PropertyFactory.iconOffset(arrayOf(0f, -above)),
            PropertyFactory.iconPadding(6f),
            PropertyFactory.iconAllowOverlap(true),
        ),
    )
}
