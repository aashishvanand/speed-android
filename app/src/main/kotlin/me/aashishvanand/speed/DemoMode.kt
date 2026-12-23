package me.aashishvanand.speed

import android.content.Intent
import me.aashishvanand.speed.data.HistoryEntry
import me.aashishvanand.speed.engine.ConnectionType
import me.aashishvanand.speed.engine.LatencySummary
import me.aashishvanand.speed.engine.NetworkMeta
import me.aashishvanand.speed.engine.RunnerState
import me.aashishvanand.speed.engine.TestPhase
import me.aashishvanand.speed.engine.TestResult
import me.aashishvanand.speed.engine.ThroughputSummary

/**
 * Debug-only screenshot mode, as in the iOS `ScreenshotDemo`. Launch with
 *
 *     adb shell am start -n me.aashishvanand.speed/.MainActivity -e demo result
 *
 * (`result`, `download`, `details` (the result, scrolled to its cards) or
 * `history`) to show made-up but
 * representative numbers with no network traffic, no automatic test, and no
 * real IP address on screen. Release builds ignore the extra.
 */
enum class DemoScene {
    RESULT,
    DOWNLOAD,
    DETAILS,
    HISTORY
    ;

    companion object {
        fun from(intent: Intent?): DemoScene? {
            if (!BuildConfig.DEBUG) return null
            val raw = intent?.getStringExtra("demo") ?: return null
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        }
    }
}

object DemoData {
    /** Addresses and AS numbers come from the documentation ranges (RFC 5737, RFC 5398). */
    val result = TestResult(
        meta = NetworkMeta(
            clientIP = "203.0.113.42",
            colo = "SJC",
            city = "San Jose",
            country = "US",
            asn = "64500",
            ispName = "Example Fiber",
            latitude = 37.3626,
            longitude = -121.9291,
            clientCity = "Sacramento",
            clientRegion = "California",
            clientLatitude = 38.5816,
            clientLongitude = -121.4944
        ),
        idleLatency = LatencySummary.of(
            listOf(10.8, 11.4, 10.9, 12.6, 11.1, 10.7, 13.0, 11.2, 10.9, 11.6, 12.1, 10.8, 11.0, 11.9, 10.6, 11.3, 12.4, 11.0, 10.9, 11.5)
        )!!,
        download = ThroughputSummary(452_000_000, 8.0, 452.1, 468.9, 431.2, 479.5, 487.3),
        downloadLoadedLatency = LatencySummary.of(listOf(18.2, 21.5, 19.8, 24.1, 20.3, 22.7, 19.1, 23.4, 20.9, 21.8)),
        upload = ThroughputSummary(86_000_000, 8.0, 86.4, 89.7, 83.0, 91.2, 92.4),
        uploadLoadedLatency = LatencySummary.of(listOf(24.6, 27.9, 25.3, 29.8, 26.1, 28.4, 25.7, 27.2, 26.8, 30.1))
    )

    fun state(scene: DemoScene): RunnerState {
        val download = samples(peak = 487.0, count = 40, seed = 3)
        val upload = samples(peak = 92.0, count = 40, seed = 11)
        return when (scene) {
            DemoScene.DOWNLOAD -> RunnerState(
                phase = TestPhase.Download,
                downloadSamples = download.take(27),
                downloadMbps = download[26],
                latencyMs = 19.0
            )

            else -> RunnerState(
                phase = TestPhase.Finished,
                result = result,
                meta = result.meta,
                downloadSamples = download,
                uploadSamples = upload,
                downloadMbps = download.last(),
                uploadMbps = upload.last(),
                latencyMs = 11.0
            )
        }
    }

    fun history(now: Long = System.currentTimeMillis()): List<HistoryEntry> {
        val minute = 60_000L
        val hour = 60 * minute
        val day = 24 * hour
        return listOf(
            Row(-4 * minute, 487.3, 92.4, 11.0, ConnectionType.WIFI),
            Row(-5 * hour, 512.8, 95.1, 10.0, ConnectionType.WIFI),
            Row(-day - 2 * hour, 941.6, 902.3, 4.0, ConnectionType.ETHERNET),
            Row(-day - 9 * hour, 186.2, 41.7, 27.0, ConnectionType.CELLULAR),
            Row(-2 * day, 463.9, 88.0, 12.0, ConnectionType.WIFI),
            Row(-3 * day - 4 * hour, 498.4, 93.6, 11.0, ConnectionType.WIFI),
            Row(-4 * day, 224.5, 38.2, 31.0, ConnectionType.CELLULAR),
            Row(-5 * day - 7 * hour, 935.2, 897.8, 5.0, ConnectionType.ETHERNET),
            Row(-6 * day, 476.0, 90.9, 13.0, ConnectionType.WIFI)
        ).map {
            HistoryEntry(
                dateMillis = now + it.offset,
                downloadMbps = it.down,
                uploadMbps = it.up,
                pingMs = it.ping,
                jitterMs = 1.6,
                ispName = if (it.type == ConnectionType.CELLULAR) "Example Mobile" else "Example Fiber",
                connectionTypeCode = it.type.code,
                downloadLatencyMs = it.ping + 10,
                uploadLatencyMs = it.ping + 16,
                colo = "SJC",
                coloCity = "San Jose",
                // Mbps over an 8 s phase each way.
                bytesTransferred = ((it.down + it.up) * 1_000_000).toLong()
            )
        }
    }

    private data class Row(val offset: Long, val down: Double, val up: Double, val ping: Double, val type: ConnectionType)

    /** A plausible throughput trace: a TCP ramp-up, then noise around the peak. */
    private fun samples(peak: Double, count: Int, seed: Long): List<Double> {
        var state = seed.toULong()
        fun noise(): Double {
            state = state * 6364136223846793005uL + 1442695040888963407uL
            return (state shr 33).toDouble() / (1L shl 31).toDouble() - 0.5
        }
        return (0 until count).map { i ->
            val ramp = minOf(1.0, (i + 1) / 7.0)
            maxOf(0.0, peak * (0.9 * ramp + 0.08 * noise() + 0.02))
        }
    }
}
