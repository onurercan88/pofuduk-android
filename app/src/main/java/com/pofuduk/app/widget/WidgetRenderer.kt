package com.pofuduk.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.toArgb
import androidx.core.os.BundleCompat
import com.pofuduk.app.MainActivity
import com.pofuduk.app.R
import com.pofuduk.app.ui.theme.DarkPalette
import com.pofuduk.app.ui.theme.LightPalette
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.widget.WidgetContent
import com.pofuduk.core.widget.WidgetHour

/**
 * Turns [WidgetContent] into the views a launcher can show. Colours are resources, so a switch between light and dark needs no
 * update; only the night sky sets the dark ones itself.
 */
internal class WidgetRenderer(private val context: Context, private val content: WidgetContent) {
    private val isNight = content.theme == WeatherTheme.NIGHT
    private val character: Bitmap by lazy { WidgetPicture.character(content.theme, content.mood) }
    private val lightIcons = HashMap<WidgetHour, Bitmap>()
    private val darkIcons = HashMap<WidgetHour, Bitmap>()

    /** For one widget on the home screen; [options] = what the launcher says about its size. */
    fun render(options: Bundle): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // The launcher takes the biggest that fits. The sizes it named come out exactly; the others are for the moments
            // in which it has changed the size and this app has not answered yet.
            val named = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                .orEmpty().filter { it.width > 0 && it.height > 0 }.take(MAX_NAMED_SIZES)
            return RemoteViews((named + standardSizes).distinct().associateWith(::views))
        }
        fun size(width: String, height: String) =
            SizeF(options.getInt(width).toFloat(), options.getInt(height).toFloat()).takeIf { it.width > 0 && it.height > 0 } ?: defaultSize
        return RemoteViews(
            views(size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)), // landscape
            views(size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
        )
    }

    /** The widget at one size in dp. */
    fun views(size: SizeF): RemoteViews {
        val plan = WidgetPlan.of(context, content, size)
        return RemoteViews(context.packageName, R.layout.widget_frame).apply {
            removeAllViews(android.R.id.background)
            addView(android.R.id.background, inside(plan))
            setInt(android.R.id.background, "setBackgroundResource", background(content.theme))
            setContentDescription(android.R.id.background, content.accessibilityLabel)
            setOnClickPendingIntent(android.R.id.background, openApp())
        }
    }

    private fun inside(plan: WidgetPlan) = RemoteViews(context.packageName, plan.layout).apply {
        setImageViewBitmap(R.id.widget_pofuduk, character)
        strong(R.id.widget_degrees, content.temperature, plan.degrees)
        when (plan.layout) {
            R.layout.widget_small -> {
                strong(R.id.widget_place_above, content.placeName.takeIf { plan.isPlaceAbove }, plan.place)
                strong(R.id.widget_place, content.placeName.takeIf { !plan.isPlaceAbove }, plan.place)
                small(R.id.widget_time, content.smallDataLine, plan.small)
            }
            R.layout.widget_small_low -> {
                strong(R.id.widget_place, content.placeName, plan.place)
                small(R.id.widget_time, content.smallDataLine, plan.small)
            }
            R.layout.widget_medium -> {
                strong(R.id.widget_place, plan.header, plan.place)
                small(R.id.widget_range, plan.range, plan.small)
                small(R.id.widget_condition, content.conditionTitle, plan.condition)
                footer(plan)
                hours(plan)
            }
            R.layout.widget_medium_low -> {
                strong(R.id.widget_place, plan.header, plan.place)
                small(R.id.widget_condition, lowConditionLine(content), plan.condition)
                footer(plan)
            }
        }
        small(R.id.widget_sources, sourceLine(content, isMedium = plan.layout == R.layout.widget_medium || plan.layout == R.layout.widget_medium_low), plan.sources)
        strong(R.id.widget_sentence, plan.sentence, plan.sentenceSize)
        setViewVisibility(R.id.widget_tail, if (plan.sentence == null) View.GONE else View.VISIBLE)
        if (isNight) {
            setInt(R.id.widget_sentence, "setBackgroundResource", R.drawable.widget_bubble_night)
            setInt(R.id.widget_tail, "setColorFilter", DarkPalette.surfaceStrong.toArgb())
        }
    }

    private fun RemoteViews.footer(plan: WidgetPlan) {
        small(R.id.widget_data_above, plan.data.takeIf { plan.isDataAbove }, plan.sources)
        small(R.id.widget_data, plan.data.takeIf { !plan.isDataAbove }, plan.sources)
    }

    private fun RemoteViews.hours(plan: WidgetPlan) {
        setViewVisibility(R.id.widget_hours, if (plan.hours == 0) View.GONE else View.VISIBLE)
        if (isNight) setInt(R.id.widget_hours, "setBackgroundResource", R.drawable.widget_panel_night)
        for (hour in content.hours.take(plan.hours)) {
            addView(
                R.id.widget_hours,
                RemoteViews(context.packageName, R.layout.widget_hour).apply {
                    small(R.id.widget_hour_label, hour.label, plan.hourSmall)
                    strong(R.id.widget_hour_degrees, hour.temperature, plan.hourDegrees)
                    small(R.id.widget_hour_chance, hour.chance.takeIf { plan.showsChance }, plan.hourSmall)
                    icon(hour)
                },
            )
        }
    }

    private fun RemoteViews.icon(hour: WidgetHour) {
        fun dark() = darkIcons.getOrPut(hour) { WidgetPicture.icon(hour.condition, !hour.isDay, DarkPalette) }
        fun light() = lightIcons.getOrPut(hour) { WidgetPicture.icon(hour.condition, !hour.isDay, LightPalette) }
        when {
            isNight -> setImageViewBitmap(R.id.widget_hour_icon, dark())
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> icons(light(), dark())
            else -> setImageViewBitmap(R.id.widget_hour_icon, if (isDarkNow()) dark() else light())
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun RemoteViews.icons(light: Bitmap, dark: Bitmap) =
        setIcon(R.id.widget_hour_icon, "setImageIcon", Icon.createWithBitmap(light), Icon.createWithBitmap(dark))

    private fun isDarkNow() =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** No text = not there. */
    private fun RemoteViews.text(id: Int, text: String?, size: Float) {
        setViewVisibility(id, if (text.isNullOrEmpty()) View.GONE else View.VISIBLE)
        if (text.isNullOrEmpty()) return
        setTextViewText(id, text)
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, size)
    }

    private fun RemoteViews.strong(id: Int, text: String?, size: Float) {
        text(id, text, size)
        if (isNight) setTextColor(id, DarkPalette.ink.toArgb())
    }

    private fun RemoteViews.small(id: Int, text: String?, size: Float) {
        text(id, text, size)
        if (isNight) setTextColor(id, DarkPalette.inkSecondary.toArgb())
    }

    /**
     * Exactly what the launcher's icon sends. `getLaunchIntentForPackage` names the package too, which up to Android 13 makes
     * it another intent: a second activity would open over the one still in memory.
     */
    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        /** Small low, small, medium low, medium with 4 and with 5 hours. */
        val standardSizes = listOf(SizeF(110f, 100f), SizeF(110f, 150f), SizeF(250f, 100f), SizeF(250f, 150f), SizeF(310f, 150f))

        private val defaultSize = SizeF(250f, 150f)

        /** A map of sizes holds at most 16; a foldable names four. */
        private const val MAX_NAMED_SIZES = 6

        fun background(theme: WeatherTheme): Int = when (theme) {
            WeatherTheme.SUNNY -> R.drawable.widget_bg_sunny
            WeatherTheme.RAINY -> R.drawable.widget_bg_rainy
            WeatherTheme.STORMY -> R.drawable.widget_bg_stormy
            WeatherTheme.SNOWY -> R.drawable.widget_bg_snowy
            WeatherTheme.CLOUDY -> R.drawable.widget_bg_cloudy
            WeatherTheme.WINDY -> R.drawable.widget_bg_windy
            WeatherTheme.NIGHT -> R.drawable.widget_bg_night
        }

        /** "Apple Weather, Open-Meteo.com". Asleep the small widget says "Güncel veri yok" here, the medium one in its data line. */
        fun sourceLine(content: WidgetContent, isMedium: Boolean): String =
            content.sourceText(WeatherDataSource.APPLE_WEATHER.attribution)
                .ifEmpty { content.dataLine.takeUnless { isMedium }.orEmpty() }

        /** 4x1: "Parçalı bulutlu · 9° / 18°"; the hour of the forecast is more important there. */
        fun lowConditionLine(content: WidgetContent): String? =
            content.temperature?.let { listOfNotNull(content.forecastNote ?: content.conditionTitle, content.range).joinToString(" · ") }
    }
}
