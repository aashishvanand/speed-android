package me.aashishvanand.speed.data

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsRepositoryTests {
    @Test fun automaticTestingDefaultsToOff() = runTest {
        assertFalse(AppSettings().startsAutomatically)
        assertEquals(0L, AppSettings().lastAutoStartEpochMs)

        val repo = SettingsRepository(ApplicationProvider.getApplicationContext())
        val initial = repo.settings.first()
        assertFalse(initial.startsAutomatically)
        assertEquals(0L, initial.lastAutoStartEpochMs)
        assertTrue(initial.warnsBeforeMeteredTest)
    }

    @Test fun optInAndLastAutoStartTimestampPersist() = runTest {
        val repo = SettingsRepository(ApplicationProvider.getApplicationContext())
        repo.setStartsAutomatically(true)
        repo.recordAutoStart(1_700_000_000_000L)

        val updated = repo.settings.first()
        assertTrue(updated.startsAutomatically)
        assertEquals(1_700_000_000_000L, updated.lastAutoStartEpochMs)
    }
}
