package com.pofuduk.app.widget

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.pofuduk.app.R
import com.pofuduk.app.ui.theme.DarkPalette
import com.pofuduk.app.ui.theme.LightPalette
import com.pofuduk.app.ui.theme.backgroundGradient
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.mock.MockWeatherData.Scenario
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.widget.WidgetContent
import com.pofuduk.core.widget.WidgetForecast
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Debug builds only: pictures of the real widget views, inflated as a launcher does it, for invented forecasts in every size, light
 * and dark and with large fonts. Says WRONG when a text is cut, he is cut or too small, or a colour differs from the app's.
 *
 *     adb shell am start -W -n com.pofuduk.app/.widget.WidgetCheckActivity ; adb logcat -s WidgetCheck
 *
 * They land in the app's own folder on the shared storage (`Android/data/com.pofuduk.app/files/widget-check`); `preview.webp` is the
 * picture for the widget list (drawable-nodpi/widget_preview.webp).
 */
class WidgetCheckActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        thread(name = "widget-check") {
            runCatching {
                checkColours()
                checkCharacter()
                draw()
            }.onFailure { Log.e(TAG, "WRONG: failed", it) }
            Log.i(TAG, "done")
            finish()
        }
    }

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(ZoneId.of("Europe/Istanbul")).toInstant()

    private fun content(
        scenario: Scenario, fetched: String, at: String = fetched, name: String = "İstanbul", district: String? = "Kadıköy",
        source: LocationSource = LocationSource.MANUAL, second: WeatherDataSource? = null,
    ): WidgetContent {
        val s = MockWeatherData.snapshot(scenario, at("2026-11-${fetched}"))
        val place = s.place.copy(name = name, district = district, source = source)
        return WidgetContent(WidgetForecast.of(s.copy(source = WeatherDataSource.APPLE_WEATHER, place = place, crossCheckSource = second)), at("2026-11-$at"))
    }

    private val contents: Map<String, WidgetContent> by lazy {
        mapOf(
            "sunny" to content(Scenario.SUNNY, "14T11:00"),
            "rainy" to content(Scenario.RAINY_AFTERNOON, "14T14:10", second = WeatherDataSource.OPEN_METEO),
            "forecast" to content(Scenario.RAINY_AFTERNOON, "14T11:00", "14T14:20", second = WeatherDataSource.OPEN_METEO),
            "stormy" to content(Scenario.STORMY, "14T13:00", name = "Bursa", district = "Mustafakemalpaşa", second = WeatherDataSource.OPEN_METEO),
            "snowy" to content(Scenario.SNOWY, "14T10:00", name = "Erzurum", district = null),
            "cloudy" to content(Scenario.CLOUDY, "14T10:00", name = "Kahramanmaraş", district = null, source = LocationSource.IP_APPROXIMATE),
            "windy" to content(Scenario.WINDY, "14T11:00", name = "Çanakkale", district = "Gökçeada"),
            "night" to content(Scenario.SUNNY, "14T23:00"),
            "long" to content(Scenario.RAINY_AFTERNOON, "14T11:00", name = "Afyonkarahisar", district = "Sinanpaşa", source = LocationSource.LAST_KNOWN),
            "asleep" to content(Scenario.SUNNY, "14T11:00", "15T11:00"),
            "nodata" to WidgetContent(null, at("2026-11-14T11:00")),
        )
    }

    private val folder by lazy { File(getExternalFilesDir(null), "widget-check").apply { mkdirs() } }

    /** One sheet per size and font: every content, light on the left and dark on the right. */
    private fun draw() {
        // The five of the map, and what launchers really give.
        val sizes = WidgetRenderer.standardSizes + listOf(
            SizeF(130f, 220f), SizeF(170f, 180f), SizeF(180f, 240f), SizeF(276f, 220f), SizeF(338f, 158f), SizeF(363f, 200f), SizeF(380f, 110f), SizeF(390f, 320f),
        )
        for (font in listOf(0.8f, 1.0f, 1.3f, 2.0f)) for (size in sizes) {
            val density = resources.displayMetrics.density
            val w = (size.width * density).roundToInt()
            val h = (size.height * density).roundToInt()
            val gap = (8 * density).roundToInt()
            val perRow = if (WidgetPlan.isMedium(size)) 2 else 4 // a light and a dark one each
            val rows = (contents.size + perRow / 2 - 1) / (perRow / 2)
            val sheet = Bitmap.createBitmap(perRow * (w + gap) + gap, rows * (h + gap) + gap, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet).apply { drawColor(0xFF6F8F86.toInt()) }
            contents.entries.forEachIndexed { i, (name, content) ->
                for (dark in listOf(false, true)) {
                    val column = (i % (perRow / 2)) * 2 + if (dark) 1 else 0
                    val picture = picture(content, size, font, dark, "$name ${size.width.toInt()}x${size.height.toInt()} font $font ${if (dark) "dark" else "light"}")
                    canvas.drawBitmap(picture, (gap + column * (w + gap)).toFloat(), (gap + i / (perRow / 2) * (h + gap)).toFloat(), null)
                }
            }
            save(sheet, "${size.width.toInt()}x${size.height.toInt()}-font${(font * 100).toInt()}")
        }
        val now = Instant.now()
        val preview = picture(WidgetContent(WidgetForecast.sample(now), WidgetForecast.sampleMoment(now)), SizeF(338f, 180f), 1f, dark = false, "preview")
        @Suppress("DEPRECATION") // the successor needs Android 11; 100 = lossless
        File(folder, "preview.webp").outputStream().use { preview.compress(Bitmap.CompressFormat.WEBP, 100, it) }
        Log.i(TAG, folder.path)
    }

    private fun save(bitmap: Bitmap, name: String) =
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun configured(font: Float, dark: Boolean): Context = createConfigurationContext(
        Configuration(resources.configuration).apply {
            fontScale = font
            uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        },
    ).apply { setTheme(android.R.style.Theme_DeviceDefault_DayNight) }

    private fun picture(content: WidgetContent, size: SizeF, font: Float, dark: Boolean, name: String): Bitmap {
        val context = configured(font, dark)
        val density = resources.displayMetrics.density
        val w = (size.width * density).roundToInt()
        val h = (size.height * density).roundToInt()
        val view = WidgetRenderer(context, content).views(size).apply(context, FrameLayout(context))
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        check(view, name)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun check(view: View, name: String) {
        if (view.visibility != View.VISIBLE) return
        val id = if (view.id == View.NO_ID) "" else view.resources.getResourceEntryName(view.id)
        val parent = view.parent as? ViewGroup
        if (parent != null && parent.width > 0 && (view.top < 0 || view.left < 0 || view.bottom > parent.height || view.right > parent.width)) {
            Log.w(TAG, "WRONG: $name: $id reaches out of its parent by ${view.bottom - parent.height}/${view.right - parent.width}")
        }
        if (view is TextView) {
            val layout = view.layout
            if (layout.height > view.height - view.paddingTop - view.paddingBottom) Log.w(TAG, "WRONG: $name: $id is too low for \"${view.text}\"")
            if ((0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }) Log.w(TAG, "WRONG: $name: $id is cut: \"${view.text}\"")
        }
        if (view is ImageView && view.id == R.id.widget_pofuduk) {
            val dp = view.height / resources.displayMetrics.density
            if (dp < 30) Log.w(TAG, "WRONG: $name: he is only ${dp.toInt()} dp high")
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) check(view.getChildAt(i), name)
    }

    /** Nothing of him may be cut off at the edge of his picture. */
    private fun checkCharacter() {
        for (theme in WeatherTheme.entries) for (mood in listOf(CharacterMood.HAPPY, CharacterMood.IDLE, CharacterMood.WARNING, CharacterMood.SLEEPING, CharacterMood.CELEBRATING)) {
            val b = WidgetPicture.character(theme, mood)
            fun alpha(x: Int, y: Int) = b.getPixel(x, y) ushr 24
            val edges = mapOf(
                "top" to (0 until b.width).maxOf { alpha(it, 0) }, "bottom" to (0 until b.width).maxOf { alpha(it, b.height - 1) },
                "left" to (0 until b.height).maxOf { alpha(0, it) }, "right" to (0 until b.height).maxOf { alpha(b.width - 1, it) },
            )
            if (edges.values.any { it > 10 }) Log.w(TAG, "WRONG: $theme $mood touches the edge: $edges")
        }
    }

    private fun checkColours() {
        for (dark in listOf(false, true)) {
            val context = configured(1f, dark)
            val palette = if (dark) DarkPalette else LightPalette
            fun same(name: String, color: Color) {
                val resource = context.getColor(resources.getIdentifier("widget_$name", "color", packageName))
                val wanted = color.toArgb()
                if ((0..24 step 8).any { abs((resource ushr it and 255) - (wanted ushr it and 255)) > 1 }) {
                    Log.w(TAG, "WRONG: widget_$name is ${Integer.toHexString(resource)}, the app has ${Integer.toHexString(wanted)}")
                }
            }
            same("ink", palette.ink)
            same("ink_secondary", if (dark) palette.inkSecondary else palette.ink)
            same("bubble", palette.surfaceStrong)
            same("panel", palette.surface)
            same("bubble_night", DarkPalette.surfaceStrong)
            same("panel_night", DarkPalette.surface)
            for (theme in WeatherTheme.entries) {
                val (top, bottom) = backgroundGradient(theme, dark)
                same("${theme.name.lowercase()}_top", top)
                same("${theme.name.lowercase()}_bottom", bottom)
            }
        }
    }

    private companion object {
        const val TAG = "WidgetCheck"
    }
}
