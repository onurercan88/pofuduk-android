package com.pofuduk.core.widget

import com.pofuduk.core.store.JsonStore
import com.pofuduk.core.store.KeyValueStore

/** The forecast of the home screen widget, on the device only. */
class WidgetForecastStore(store: KeyValueStore) {
    private val json = JsonStore(store, KEY, WidgetForecast.serializer())

    /** null for corrupt data and for the format of another app version. */
    fun load(): WidgetForecast? = json.load()?.takeIf { it.schemaVersion == WidgetForecast.CURRENT_SCHEMA_VERSION }

    fun save(forecast: WidgetForecast) = json.save(forecast)

    /** "Verilerimi sil". */
    fun clear() = json.clear()

    internal companion object {
        const val KEY = "pofuduk.widgetForecast"
    }
}
