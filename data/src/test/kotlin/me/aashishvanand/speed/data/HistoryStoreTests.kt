package me.aashishvanand.speed.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import me.aashishvanand.speed.engine.ConnectionType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HistoryStoreTests {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val stores = mutableListOf<HistoryStore>()

    @After fun tearDown() = stores.forEach { it.close() }

    private fun entry(offset: Long, jitter: Double? = 1.0) = HistoryEntry(
        dateMillis = 1_000_000_000L + offset * 1000,
        downloadMbps = 100.0,
        uploadMbps = 50.0,
        pingMs = 10.0,
        jitterMs = jitter,
        ispName = "Test ISP",
        connectionTypeCode = ConnectionType.WIFI.code
    )

    private fun memory() = HistoryStore.inMemory(context).also { stores += it }

    @Test fun recordKeepsTheFirstEntry() = runBlocking {
        val store = memory()
        store.record(entry(0))
        assertEquals(1, store.all().size)
    }

    @Test fun recordKeepsEveryEntryBelowTheLimit() = runBlocking {
        val store = memory()
        repeat(5) { store.record(entry(it.toLong())) }
        assertEquals(5, store.all().size)
    }

    @Test fun recordPrunesOldestBeyondTheLimit() = runBlocking {
        val store = memory()
        val total = HistoryStore.RETENTION_LIMIT + 3
        for (i in 0 until total) store.record(entry(i.toLong()))
        val all = store.all()
        assertEquals(HistoryStore.RETENTION_LIMIT, all.size)
        assertEquals(entry(3).dateMillis, all.minOf { it.dateMillis })
    }

    @Test fun storesMissingJitter() = runBlocking {
        val store = memory()
        store.record(entry(0, jitter = null))
        assertNull(store.all().first().jitterMs)
    }

    @Test fun entriesAreNewestFirstAndObservable() = runBlocking {
        val store = memory()
        store.record(entry(1))
        store.record(entry(5))
        store.record(entry(3))
        assertEquals(listOf(5L, 3L, 1L).map { entry(it).dateMillis }, store.entries.first().map { it.dateMillis })
    }

    @Test fun deleteAndClearAll() = runBlocking {
        val store = memory()
        repeat(3) { store.record(entry(it.toLong())) }
        val first = store.all().first()
        store.delete(listOf(first.id))
        assertEquals(2, store.all().size)
        store.deleteAll()
        assertEquals(0, store.all().size)
        assertNull(store.health.value.lastError)
    }

    @Test fun opensAnOnDiskStoreAndKeepsDataAcrossReopen() = runBlocking {
        val name = "reopen-${System.nanoTime()}.db"
        HistoryStore.open(context, name).also { it.record(entry(0)) }.close()
        val reopened = HistoryStore.open(context, name).also { stores += it }
        assertEquals(1, reopened.all().size)
        assertFalse(reopened.health.value.didResetUnreadableStore)
    }

    @Test fun replacesAnUnreadableStore() = runBlocking {
        val name = "broken-${System.nanoTime()}.db"
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        path.writeText("not a database, just some text that is long enough to not be a header")
        val store = HistoryStore.open(context, name).also { stores += it }
        assertTrue(store.health.value.didResetUnreadableStore)
        // The bad file is kept beside the new store, not deleted.
        assertTrue(File(path.path + ".unreadable").exists())
        // And the new store works.
        store.record(entry(0))
        assertEquals(1, store.all().size)
    }

    @Test fun clearAllAlsoRemovesLocalHistoryDerivatives() = runBlocking {
        val name = "cleanup-${System.nanoTime()}.db"
        val store = HistoryStore.open(context, name).also { stores += it }
        store.record(entry(0))
        val unreadable = File(context.getDatabasePath(name).path + ".unreadable").apply { writeText("old database") }
        val export = File(context.cacheDir, "exports/test/result.csv").apply {
            parentFile?.mkdirs()
            writeText("old export")
        }

        store.deleteAll()

        assertTrue(store.all().isEmpty())
        assertFalse(unreadable.exists())
        assertFalse(export.exists())
    }
}

class HistoryCsvTests {
    @Test fun writesOldestFirstWithTheIosColumns() {
        val newer = HistoryEntry(2, 1_700_000_100_000, 500.5, 90.0, 11.0, null, "Acme, \"Fiber\"", "ethernet")
        val older = HistoryEntry(1, 1_700_000_000_000, 100.0, 50.0, 10.0, 1.5, null, "wifi")
        val csv = HistoryCsv.format(listOf(newer, older)).lines()
        assertEquals("date,connection,download_mbps,upload_mbps,latency_ms,jitter_ms,isp", csv[0])
        assertEquals("2023-11-14T22:13:20Z,Wi-Fi,100.0,50.0,10.0,1.5,", csv[1])
        assertEquals("2023-11-14T22:15:00Z,Ethernet,500.5,90.0,11.0,,\"Acme, \"\"Fiber\"\"\"", csv[2])
    }

    @Test fun spreadsheetFormulasAreImportedAsText() {
        assertEquals("'=1+1", HistoryCsv.escape("=1+1"))
        assertEquals("\"'  @SUM(1,2)\"", HistoryCsv.escape("  @SUM(1,2)"))
        assertEquals("\"'+cmd,still text\"", HistoryCsv.escape("+cmd,still text"))
        assertEquals("Acme Fiber", HistoryCsv.escape("Acme Fiber"))
        assertEquals("", HistoryCsv.escape(""))
    }
}
