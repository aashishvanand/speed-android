package me.aashishvanand.speed.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class AppSettings(
    /**
     * Whether a test starts by itself: on launch, on return to the app, and
     * when the network comes back after a dropped run. Off by default so
     * untrusted cold launches can't consume data without explicit opt-in.
     */
    val startsAutomatically: Boolean = false,
    /** Ask before a manual test on a metered network or with Data Saver on. */
    val warnsBeforeMeteredTest: Boolean = true,
    /** Wall-clock time of the most recent launch-time automatic start, for cooldown. */
    val lastAutoStartEpochMs: Long = 0L
)

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    val settings: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            startsAutomatically = prefs[STARTS_AUTOMATICALLY] ?: false,
            warnsBeforeMeteredTest = prefs[WARNS_BEFORE_METERED] ?: true,
            lastAutoStartEpochMs = prefs[LAST_AUTO_START_EPOCH_MS] ?: 0L
        )
    }

    suspend fun setStartsAutomatically(value: Boolean) {
        store.edit { it[STARTS_AUTOMATICALLY] = value }
    }

    suspend fun setWarnsBeforeMeteredTest(value: Boolean) {
        store.edit { it[WARNS_BEFORE_METERED] = value }
    }

    suspend fun recordAutoStart(epochMs: Long) {
        store.edit { it[LAST_AUTO_START_EPOCH_MS] = epochMs }
    }

    private companion object {
        val STARTS_AUTOMATICALLY = booleanPreferencesKey("startsAutomatically")
        val WARNS_BEFORE_METERED = booleanPreferencesKey("warnsBeforeMeteredTest")
        val LAST_AUTO_START_EPOCH_MS = longPreferencesKey("lastAutoStartEpochMs")
    }
}
