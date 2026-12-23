package me.aashishvanand.speed.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import me.aashishvanand.speed.engine.ConnectionType
import me.aashishvanand.speed.engine.LatencySummary
import me.aashishvanand.speed.engine.NetworkMeta
import me.aashishvanand.speed.engine.TestResult
import me.aashishvanand.speed.engine.ThroughputSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    @Test fun keepsTheFullResultAcrossReopen() = runBlocking {
        val name = "full-${System.nanoTime()}.db"
        val latency = { ms: Double -> LatencySummary.of(listOf(ms, ms + 1, ms + 2))!! }
        val throughput = ThroughputSummary(60_000_000, 8.0, 90.0, 90.0, 80.0, 95.0, 100.0)
        val result = TestResult(
            dateMillis = 5,
            meta = NetworkMeta(colo = "SIN", city = "Singapore", ispName = "Test ISP"),
            idleLatency = latency(10.0),
            download = throughput,
            downloadLoadedLatency = latency(40.0),
            upload = throughput,
            uploadLoadedLatency = null
        )
        HistoryStore.open(context, name).also { it.record(HistoryEntry.from(result, ConnectionType.WIFI)) }.close()
        val saved = HistoryStore.open(context, name).also { stores += it }.all().single()
        assertEquals(41.0, saved.downloadLatencyMs!!, 0.0)
        assertNull(saved.uploadLatencyMs)
        assertEquals("SIN", saved.colo)
        assertEquals("Singapore", saved.coloCity)
        assertEquals(120_000_000L, saved.bytesTransferred)
        assertNotNull(result.quality)
        assertEquals(result.quality, saved.quality)
    }

    /** A database written by version 1 of the schema, using its exported DDL. */
    @Test fun upgradingFromVersion1KeepsEveryEntry() = runBlocking {
        val name = "v1-${System.nanoTime()}.db"
        val path = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL(
                "CREATE TABLE `history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` INTEGER NOT NULL, `downloadMbps` REAL NOT NULL, " +
                    "`uploadMbps` REAL NOT NULL, `pingMs` REAL NOT NULL, `jitterMs` REAL, `ispName` TEXT, `connectionType` TEXT NOT NULL)"
            )
            db.execSQL("CREATE INDEX `index_history_date` ON `history` (`date`)")
            db.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT INTO room_master_table VALUES(42, '47a294b5ae329c4c4e60436549efdba0')")
            db.execSQL("INSERT INTO history VALUES(1, 1000, 100.0, 50.0, 10.0, 1.5, 'Old ISP', 'wifi')")
            db.execSQL("INSERT INTO history VALUES(2, 2000, 200.0, 60.0, 11.0, NULL, NULL, 'cellular')")
            db.version = 1
        }
        val store = HistoryStore.open(context, name).also { stores += it }
        assertEquals(HistoryHealth(), store.health.value)
        assertEquals(
            listOf(
                HistoryEntry(2, 2000, 200.0, 60.0, 11.0, null, null, "cellular"),
                HistoryEntry(1, 1000, 100.0, 50.0, 10.0, 1.5, "Old ISP", "wifi")
            ),
            store.all()
        )
        assertNull(store.all().last().quality)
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
        val newer = HistoryEntry(2, 1_700_000_100_000, 500.5, 90.0, 11.0, null, "Acme, \"Fiber\"", "ethernet", 42.5, 61.0, "SIN", "=Singapore", 123_456_789)
        val older = HistoryEntry(1, 1_700_000_000_000, 100.0, 50.0, 10.0, 1.5, null, "wifi")
        val csv = HistoryCsv.format(listOf(newer, older)).lines()
        assertEquals(
            "date,connection,download_mbps,upload_mbps,latency_ms,jitter_ms,isp," +
                "download_latency_ms,upload_latency_ms,data_center,data_center_city,bytes_transferred",
            csv[0]
        )
        assertEquals("2023-11-14T22:13:20Z,Wi-Fi,100.0,50.0,10.0,1.5,,,,,,", csv[1])
        assertEquals("2023-11-14T22:15:00Z,Ethernet,500.5,90.0,11.0,,\"Acme, \"\"Fiber\"\"\",42.5,61.0,SIN,'=Singapore,123456789", csv[2])
    }

    @Test fun spreadsheetFormulasAreImportedAsText() {
        assertEquals("'=1+1", HistoryCsv.escape("=1+1"))
        assertEquals("\"'  @SUM(1,2)\"", HistoryCsv.escape("  @SUM(1,2)"))
        assertEquals("\"'+cmd,still text\"", HistoryCsv.escape("+cmd,still text"))
        assertEquals("Acme Fiber", HistoryCsv.escape("Acme Fiber"))
        assertEquals("", HistoryCsv.escape(""))
    }
}
