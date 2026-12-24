package com.pofuduk.core.model

import com.pofuduk.core.store.KeyValueStore

/**
 * Whether Pofuduk has been heard saying who he is. "Ben Pofuduk" belongs to the first thing he tells on this phone;
 * afterwards he is known and goes straight to the weather.
 *
 * [knowsUser]: a place is already kept, so an older version, which said it every time, has introduced him. Settled once,
 * before the first forecast: a new user's place is kept before he has said a word.
 */
class IntroductionStore(private val store: KeyValueStore, knowsUser: Boolean) {
    init {
        if (store.getString(KEY) == null) store.putString(KEY, if (knowsUser) "1" else "0")
    }

    val isDone: Boolean get() = store.getString(KEY) == "1"

    fun markDone() = store.putString(KEY, "1")

    /** "Verilerimi sil": a fresh start, he introduces himself again. */
    fun reset() = store.putString(KEY, "0")

    private companion object {
        const val KEY = "pofuduk.introduced"
    }
}
