package me.aashishvanand.speed.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import me.aashishvanand.speed.engine.ConnectionType
import me.aashishvanand.speed.engine.TestResult

/**
 * A locally persisted record of one completed speed test. Mirrors the iOS
 * `HistorySchemaV2` model: jitter is nullable because a run with a single
 * idle-latency sample has none to record.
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
    @ColumnInfo(name = "connectionType") val connectionTypeCode: String
) {
    val connectionType: ConnectionType get() = ConnectionType.fromCode(connectionTypeCode) ?: ConnectionType.UNKNOWN

    companion object {
        /** The history row for a finished run: the headline (p90) speeds and the idle latency. */
        fun from(result: TestResult, connectionType: ConnectionType) = HistoryEntry(
            dateMillis = result.dateMillis,
            downloadMbps = result.download.p90Mbps,
            uploadMbps = result.upload.p90Mbps,
            pingMs = result.idleLatency.medianMs,
            jitterMs = result.idleLatency.jitterMs,
            ispName = result.meta.ispName,
            connectionTypeCode = connectionType.code
        )
    }
}
