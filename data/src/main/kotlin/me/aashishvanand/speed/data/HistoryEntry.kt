package me.aashishvanand.speed.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import me.aashishvanand.speed.engine.ConnectionType
import me.aashishvanand.speed.engine.NetworkQuality
import me.aashishvanand.speed.engine.TestResult

/**
 * A locally persisted record of one completed speed test. Mirrors the iOS
 * `HistorySchemaV2` model: jitter is nullable because a run with a single
 * idle-latency sample has none to record.
 *
 * Everything after the connection type was added in version 2 of the database,
 * and is null on rows saved before that or when a run didn't measure it.
 */
@Entity(tableName = "history", indices = [Index("date")])
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** When the run finished, epoch milliseconds. */
    @ColumnInfo(name = "date") val dateMillis: Long,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val pingMs: Double,
    val jitterMs: Double?,
    val ispName: String?,
    /** A stable [ConnectionType.code], never a display label. */
    @ColumnInfo(name = "connectionType") val connectionTypeCode: String,
    /** Median latency while downloading, or null when no probe came back. */
    val downloadLatencyMs: Double? = null,
    /** Median latency while uploading, or null when no probe came back. */
    val uploadLatencyMs: Double? = null,
    /** Code of the data center that served the run, e.g. "SIN". */
    val colo: String? = null,
    val coloCity: String? = null,
    /** Every byte the download and upload phases moved. */
    val bytesTransferred: Long? = null
) {
    val connectionType: ConnectionType get() = ConnectionType.fromCode(connectionTypeCode) ?: ConnectionType.UNKNOWN

    /**
     * Graded from the stored measurements rather than stored itself, so it
     * always follows the current scoring tables. Null when an input is missing.
     */
    val quality: NetworkQuality?
        get() = NetworkQuality.of(
            download = downloadMbps,
            latencyMs = pingMs,
            jitterMs = jitterMs,
            loadedLatencyIncreaseMs = NetworkQuality.loadedLatencyIncrease(pingMs, downloadLatencyMs, uploadLatencyMs)
        )

    companion object {
        /** The history row for a finished run: the headline (p90) speeds and the idle latency. */
        fun from(result: TestResult, connectionType: ConnectionType) = HistoryEntry(
            dateMillis = result.dateMillis,
            downloadMbps = result.download.p90Mbps,
            uploadMbps = result.upload.p90Mbps,
            pingMs = result.idleLatency.medianMs,
            jitterMs = result.idleLatency.jitterMs,
            ispName = result.meta.ispName,
            connectionTypeCode = connectionType.code,
            downloadLatencyMs = result.downloadLoadedLatency?.medianMs,
            uploadLatencyMs = result.uploadLoadedLatency?.medianMs,
            colo = result.meta.colo,
            coloCity = result.meta.city,
            bytesTransferred = result.bytesTransferred
        )
    }
}
