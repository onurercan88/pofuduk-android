package com.pofuduk.app.rainmap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.rainmap.RainMapBounds
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import org.maplibre.geojson.Point

// OpenFreeMap: no account or key, no cookies; the map data is OpenStreetMap's (credited by the map itself).
private const val LIGHT_STYLE = "https://tiles.openfreemap.org/styles/positron"
private const val DARK_STYLE = "https://tiles.openfreemap.org/styles/dark"

private const val RAIN = "pofuduk-rain"
private const val PLACE = "pofuduk-place"

/**
 * A map with a rain image over it. The image is a layer of the map itself, below the place names, and the map keeps
 * its attribution button.
 */
@Composable
fun RainOverlayMap(
    bounds: RainMapBounds,
    image: Bitmap?,
    place: Coordinate?,
    placeName: String,
    dark: Boolean,
    /** false when the map under the images could not be loaded, true once it is there. */
    onMapLoaded: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = remember { newMapView(context) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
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
            // No closer than a city: the forecast has no street detail.
            ready.setMinZoomPreference(3.0)
            ready.setMaxZoomPreference(9.0)
            if (place != null) {
                ready.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(place.latitude, place.longitude), 5.6))
            } else {
                val all = LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west)
                ready.moveCamera(CameraUpdateFactory.newLatLngBounds(all, 0))
            }
            map = ready
        }
    }

    LaunchedEffect(map, dark) {
        style = null
        map?.setStyle(if (dark) DARK_STYLE else LIGHT_STYLE) { loaded ->
            loaded.nameInTurkish()
            if (place != null) loaded.mark(place, placeName, dark)
            style = loaded
            report(true)
        }
    }

    LaunchedEffect(style, bounds, image) {
        val loaded = style ?: return@LaunchedEffect
        if (image != null && loaded.isFullyLoaded) loaded.show(image, bounds)
    }

    AndroidView(factory = { view }, modifier = modifier)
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

private fun Style.show(image: Bitmap, bounds: RainMapBounds) {
    // The images are Web Mercator, like the map: the corners are enough.
    val corners = LatLngQuad(
        LatLng(bounds.north, bounds.west), LatLng(bounds.north, bounds.east),
        LatLng(bounds.south, bounds.east), LatLng(bounds.south, bounds.west),
    )
    val source = getSourceAs<ImageSource>(RAIN)
    if (source != null) {
        source.setCoordinates(corners)
        source.setImage(image)
        return
    }
    addSource(ImageSource(RAIN, corners, image))
    val layer = RasterLayer(RAIN, RAIN).withProperties(PropertyFactory.rasterFadeDuration(0f))
    val firstLabel = layers.firstOrNull { it is SymbolLayer }
    if (firstLabel != null) addLayerBelow(layer, firstLabel.id) else addLayer(layer)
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

/** A dot and the name for the place on the home screen. */
private fun Style.mark(place: Coordinate, name: String, dark: Boolean) {
    addSource(GeoJsonSource(PLACE, Point.fromLngLat(place.longitude, place.latitude)))
    addLayer(
        CircleLayer("$PLACE-dot", PLACE).withProperties(
            PropertyFactory.circleRadius(6f),
            PropertyFactory.circleColor(Color.rgb(98, 91, 214)),
            PropertyFactory.circleStrokeWidth(2.5f),
            PropertyFactory.circleStrokeColor(Color.WHITE),
        ),
    )
    addLayer(
        SymbolLayer("$PLACE-name", PLACE).withProperties(
            PropertyFactory.textField(name),
            PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
            PropertyFactory.textSize(14f),
            // On top of the map's own names and with room around it, so the city is not named twice.
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_BOTTOM),
            PropertyFactory.textOffset(arrayOf(0f, -0.7f)),
            PropertyFactory.textPadding(20f),
            PropertyFactory.textColor(if (dark) Color.WHITE else Color.rgb(43, 48, 84)),
            PropertyFactory.textHaloColor(if (dark) Color.BLACK else Color.WHITE),
            PropertyFactory.textHaloWidth(1.5f),
        ),
    )
}
