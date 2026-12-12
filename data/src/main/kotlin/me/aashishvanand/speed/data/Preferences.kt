package me.aashishvanand.speed.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class AppSettings(
    /**
     * Whether a test starts by itself: on launch, on return to the app, and
     * when the network comes back after a dropped run. A full test can move a
     * gigabyte or more each way on a fast link, so people on capped plans the
     * OS can't see can turn that off.
     */
    val startsAutomatically: Boolean = true,
    /** Ask before a manual test on a metered network or with Data Saver on. */
    val warnsBeforeMeteredTest: Boolean = true
)

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    val settings: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            startsAutomatically = prefs[STARTS_AUTOMATICALLY] ?: true,
            warnsBeforeMeteredTest = prefs[WARNS_BEFORE_METERED] ?: true
        )
    }

    suspend fun setStartsAutomatically(value: Boolean) {
        store.edit { it[STARTS_AUTOMATICALLY] = value }
    }

    suspend fun setWarnsBeforeMeteredTest(value: Boolean) {
        store.edit { it[WARNS_BEFORE_METERED] = value }
    }

    private companion object {
        val STARTS_AUTOMATICALLY = booleanPreferencesKey("startsAutomatically")
        val WARNS_BEFORE_METERED = booleanPreferencesKey("warnsBeforeMeteredTest")
    }
}
