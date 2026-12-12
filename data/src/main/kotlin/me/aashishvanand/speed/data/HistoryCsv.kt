package me.aashishvanand.speed.data

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Display name for a connection type, as used in the CSV and the UI. */
val me.aashishvanand.speed.engine.ConnectionType.displayName: String
    get() = when (this) {
        me.aashishvanand.speed.engine.ConnectionType.WIFI -> "Wi-Fi"
        me.aashishvanand.speed.engine.ConnectionType.CELLULAR -> "Mobile"
        me.aashishvanand.speed.engine.ConnectionType.ETHERNET -> "Ethernet"
        me.aashishvanand.speed.engine.ConnectionType.OTHER -> "Other"
        me.aashishvanand.speed.engine.ConnectionType.UNKNOWN -> "Unknown"
    }

object HistoryCsv {
    const val HISTORY_FILE_NAME = "Edge Speed History.csv"
    const val RESULT_FILE_NAME = "Edge Speed Result.csv"

    private val iso8601 = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

    /**
     * CSV of [entries] (given newest first, as stored), written oldest first so
     * a spreadsheet reads it as a timeline. Same columns as the iOS export.
     * Free text (ISP names like "Acme, Inc.") is escaped per RFC 4180.
     */
    fun format(entries: List<HistoryEntry>): String {
        val lines = mutableListOf("date,connection,download_mbps,upload_mbps,latency_ms,jitter_ms,isp")
        for (entry in entries.sortedBy { it.dateMillis }) {
            lines += listOf(
                iso8601.format(Instant.ofEpochMilli(entry.dateMillis)),
                entry.connectionType.displayName,
                entry.downloadMbps.toString(),
                entry.uploadMbps.toString(),
                entry.pingMs.toString(),
                entry.jitterMs?.toString() ?: "",
                entry.ispName ?: ""
            ).joinToString(",") { escape(it) }
        }
        return lines.joinToString("\n")
    }

    internal fun escape(field: String): String {
        // ISP names come from the network. A leading formula marker can execute
        // when an exported CSV is opened in a spreadsheet, even inside quotes.
        // Prefix it with an apostrophe so spreadsheet apps import it as text.
        val firstToken = field.firstOrNull { !it.isWhitespace() }
        val safe = if (firstToken != null && firstToken in FORMULA_PREFIXES) "'$field" else field
        if (safe.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return safe
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    private val FORMULA_PREFIXES = setOf('=', '+', '-', '@')
}
