package me.aashishvanand.speed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoStartCoordinatorTests {
    @Test fun rejectsConcurrentRunWhileOneIsInFlight() {
        var now = 1_000_000L
        val coordinator = AutoStartCoordinator(cooldownMs = 60_000L, clockMs = { now })

        val first = coordinator.tryAcquire(lastPersistedEpochMs = 0L)
        assertEquals(1_000_000L, first)
        assertTrue(coordinator.isInFlight)
        coordinator.commit(first!!)

        // Even well past the cooldown, a second automatic run cannot overlap.
        now += 10 * 60_000L
        assertNull(coordinator.tryAcquire(lastPersistedEpochMs = 0L))

        coordinator.release()
        assertFalse(coordinator.isInFlight)
        assertEquals(now, coordinator.tryAcquire(lastPersistedEpochMs = 0L))
    }

    @Test fun enforcesCooldownAcrossRepeatedLaunchesInSameProcess() {
        var now = 1_000_000L
        val coordinator = AutoStartCoordinator(cooldownMs = AutoStartCoordinator.DEFAULT_COOLDOWN_MS, clockMs = { now })

        val startedAt = requireNotNull(coordinator.tryAcquire(lastPersistedEpochMs = 0L))
        coordinator.commit(startedAt)
        coordinator.release()

        now += AutoStartCoordinator.DEFAULT_COOLDOWN_MS - 1
        assertNull(coordinator.tryAcquire(lastPersistedEpochMs = 0L))

        now += 1
        assertEquals(now, coordinator.tryAcquire(lastPersistedEpochMs = 0L))
    }

    @Test fun abandonedAttemptDoesNotStartCooldown() {
        var now = 1_000_000L
        val coordinator = AutoStartCoordinator(cooldownMs = 300_000L, clockMs = { now })

        assertNotNull(coordinator.tryAcquire(lastPersistedEpochMs = 0L))
        coordinator.release()

        // A rejected attempt must not block a fresh eligible launch.
        now += 1_000L
        assertEquals(now, coordinator.tryAcquire(lastPersistedEpochMs = 0L))
    }

    @Test fun enforcesPersistedCooldownAcrossFreshProcessInstances() {
        var now = 5_000_000L
        val firstProcess = AutoStartCoordinator(cooldownMs = 300_000L, clockMs = { now })
        val persisted = requireNotNull(firstProcess.tryAcquire(lastPersistedEpochMs = 0L))
        firstProcess.commit(persisted)
        firstProcess.release()

        // Simulate a cold relaunch in a new process before cooldown expires.
        now += 30_000L
        val secondProcess = AutoStartCoordinator(cooldownMs = 300_000L, clockMs = { now })
        assertNull(secondProcess.tryAcquire(lastPersistedEpochMs = persisted))

        now += 270_000L
        assertEquals(now, secondProcess.tryAcquire(lastPersistedEpochMs = persisted))
    }

    @Test fun recoversIfSystemClockMovesBackwards() {
        var now = 5_000_000L
        val coordinator = AutoStartCoordinator(cooldownMs = 300_000L, clockMs = { now })

        val startedAt = requireNotNull(coordinator.tryAcquire(lastPersistedEpochMs = 0L))
        coordinator.commit(startedAt)
        coordinator.release()

        now = 1_000_000L
        assertEquals(1_000_000L, coordinator.tryAcquire(lastPersistedEpochMs = 5_000_000L))
    }
}
