package com.pofuduk.core.update

import com.pofuduk.core.store.KeyValueStore
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.time.Instant

/** Where the newest version is asked: Google Play here, the App Store in the iOS app (`AppStoreVersionSource` there). */
interface StoreVersionSource {
    /** The newest version this phone can install; null when the store has none for it. Throws when the store gave no usable answer. */
    suspend fun newestVersion(): AppVersion?
}

/** The words of the card, the same in both apps. It names no version: Google Play tells only a version code. */
object UpdateTexts {
    const val SENTENCE = "Pofuduk'un yeni sürümü var."
    const val UPDATE = "Güncelle"
    const val LATER = "Sonra"

    /** TalkBack puts "için iki kez dokunun" behind them (iOS has whole sentences for VoiceOver). */
    const val UPDATE_HINT = "Mağaza sayfasını açmak"
    const val LATER_HINT = "Bu kartı bir hafta gizlemek"
}

/**
 * "Pofuduk'un yeni sürümü var.": when the store is asked, and when the home screen shows the card. What the store said is kept, so
 * the card is there at once the next time, without another question. Kept on this phone only.
 *
 * [installed]: null when the app cannot tell its own version; then nothing is asked or shown.
 */
class UpdateNotice(private val installed: AppVersion?, private val store: KeyValueStore) {
    fun isShown(now: Instant): Boolean {
        val newest = version(NEWEST) ?: return false
        if (installed == null || newest <= installed) return false
        val putOff = version(LATER_VERSION)
        if (putOff == null || newest > putOff) return true
        return !isRunning(LATER_PAUSE, LATER_AT, now)
    }

    /** "Sonra" */
    fun putOff(now: Instant) {
        val newest = version(NEWEST) ?: return
        store.putString(LATER_VERSION, newest.text)
        store.putString(LATER_AT, now.toEpochMilli().toString())
    }

    /**
     * Asks the store, unless it was asked in the last day. A question without a usable answer counts, too, and what was known
     * before stays.
     */
    suspend fun ask(source: StoreVersionSource, now: Instant) {
        if (installed == null || isRunning(ASKING_PAUSE, ASKED_AT, now)) return
        store.putString(ASKED_AT, now.toEpochMilli().toString())
        val newest = try {
            source.newestVersion()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        if (newest != null) store.putString(NEWEST, newest.text) else store.remove(NEWEST)
    }

    /** "Verilerimi sil" */
    fun erase() = listOf(ASKED_AT, NEWEST, LATER_VERSION, LATER_AT).forEach(store::remove)

    private fun version(key: String): AppVersion? = store.getString(key)?.let(AppVersion::parse)

    /** Not before its start either: a phone whose clock was once far ahead must not wait for that day. */
    private fun isRunning(pause: Duration, key: String, now: Instant): Boolean {
        val start = store.getString(key)?.toLongOrNull() ?: return false
        return now.toEpochMilli() - start in 0 until pause.toMillis()
    }

    companion object {
        /** The store is asked at most once in this time. */
        val ASKING_PAUSE: Duration = Duration.ofDays(1)

        /** "Sonra" hides the card for this long, or until a still newer version comes. */
        val LATER_PAUSE: Duration = Duration.ofDays(7)

        private const val ASKED_AT = "pofuduk.update.askedAt"
        private const val NEWEST = "pofuduk.update.newest"
        private const val LATER_VERSION = "pofuduk.update.laterVersion"
        private const val LATER_AT = "pofuduk.update.laterAt"
    }
}
