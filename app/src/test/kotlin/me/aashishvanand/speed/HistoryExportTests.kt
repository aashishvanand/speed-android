package me.aashishvanand.speed

import java.nio.file.Files
import me.aashishvanand.speed.data.HistoryCsv
import me.aashishvanand.speed.ui.createExportFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HistoryExportTests {
    @Test fun laterExportsCannotOverwriteAnAlreadySharedFile() {
        val cache = Files.createTempDirectory("edge-speed-exports").toFile()
        try {
            val first = createExportFile(cache, HistoryCsv.HISTORY_FILE_NAME)
            first.writeText("first export")
            val second = createExportFile(cache, HistoryCsv.HISTORY_FILE_NAME)
            second.writeText("second export")

            assertNotEquals(first, second)
            assertEquals(HistoryCsv.HISTORY_FILE_NAME, first.name)
            assertEquals(HistoryCsv.HISTORY_FILE_NAME, second.name)
            assertEquals("first export", first.readText())
            assertEquals("second export", second.readText())
        } finally {
            cache.deleteRecursively()
        }
    }
}
