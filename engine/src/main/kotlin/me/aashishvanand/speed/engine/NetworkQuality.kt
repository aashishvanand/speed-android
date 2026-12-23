package me.aashishvanand.speed.engine

/** The five grades speed.cloudflare.com shows for each network experience. */
enum class QualityGrade(val label: String) {
    BAD("Bad"),
    POOR("Poor"),
    AVERAGE("Average"),
    GOOD("Good"),
    GREAT("Great")
}

/**
 * Step function mapping a value to one of `values.size` buckets via ascending
 * [thresholds] (`thresholds.size == values.size - 1`). Direct port of
 * scaleThreshold from github.com/cloudflare/speedtest.
 */
private fun scaleThreshold(thresholds: DoubleArray, values: DoubleArray): (Double) -> Double = { value ->
    var i = 0
    while (i < thresholds.size && value >= thresholds[i]) i++
    values[i]
}

/**
 * Cloudflare's published AIM (Aggregated Internet Measurement) scoring: each
 * raw metric is converted to points via threshold tables, the points for each
 * experience are summed, and the sum is classified bad…great. Thresholds and
 * weights are a direct port of the scoring tables in
 * github.com/cloudflare/speedtest (src/config/internalConfig.ts).
 *
 * None of Cloudflare's three experiences factor in upload bandwidth; only
 * download does, and only for streaming. That's their real table.
 */
data class NetworkQuality(
    val videoStreaming: QualityGrade,
    val onlineGaming: QualityGrade,
    val videoChatting: QualityGrade
) {
    companion object {
        /** The larger loaded median minus the idle one, never below 0; null when neither phase was measured. */
        fun loadedLatencyIncrease(idleMs: Double, downloadMs: Double?, uploadMs: Double?): Double? =
            listOfNotNull(downloadMs, uploadMs).maxOrNull()?.let { maxOf(0.0, it - idleMs) }

        /**
         * @param download p90 download bandwidth in Mbps.
         * @param latencyMs unloaded (idle) latency.
         * @param jitterMs unloaded jitter; `null` makes the score unavailable.
         * @param loadedLatencyIncreaseMs max(loaded DL, loaded UL) − idle latency;
         *   `null` makes the score unavailable.
         * @param packetLoss fraction 0…1. Not measured (it needs a TURN server), so 0,
         *   which is also what Cloudflare's JS engine falls back to.
         *
         * Returns null when jitter or the loaded-latency increase wasn't
         * measured: in these tables lower is better, so substituting 0 would
         * score a missing measurement as ideal.
         */
        fun of(
            download: Double,
            latencyMs: Double,
            jitterMs: Double?,
            loadedLatencyIncreaseMs: Double?,
            packetLoss: Double = 0.0
        ): NetworkQuality? {
            if (loadedLatencyIncreaseMs == null || jitterMs == null) return null
            val packetLossScore = scaleThreshold(doubleArrayOf(0.01, 0.05, 0.25, 0.5), doubleArrayOf(10.0, 5.0, 0.0, -10.0, -20.0))(packetLoss)
            val latencyScore = scaleThreshold(doubleArrayOf(10.0, 20.0, 50.0, 100.0, 500.0), doubleArrayOf(20.0, 10.0, 5.0, 0.0, -10.0, -20.0))(latencyMs)
            val loadedScore =
                scaleThreshold(doubleArrayOf(10.0, 20.0, 50.0, 100.0, 500.0), doubleArrayOf(20.0, 10.0, 5.0, 0.0, -10.0, -20.0))(loadedLatencyIncreaseMs)
            val jitterScore = scaleThreshold(doubleArrayOf(10.0, 20.0, 100.0, 500.0), doubleArrayOf(10.0, 5.0, 0.0, -10.0, -20.0))(jitterMs)
            val downloadScore = scaleThreshold(doubleArrayOf(1.0, 10.0, 50.0, 100.0), doubleArrayOf(0.0, 5.0, 10.0, 20.0, 30.0))(download)

            fun classify(points: List<Double>, thresholds: DoubleArray): QualityGrade {
                val sum = maxOf(0.0, points.sum())
                val idx = scaleThreshold(thresholds, doubleArrayOf(0.0, 1.0, 2.0, 3.0, 4.0))(sum).toInt()
                return QualityGrade.entries[idx]
            }

            return NetworkQuality(
                videoStreaming = classify(listOf(latencyScore, packetLossScore, downloadScore, loadedScore), doubleArrayOf(15.0, 20.0, 40.0, 60.0)),
                onlineGaming = classify(listOf(latencyScore, packetLossScore, loadedScore), doubleArrayOf(5.0, 15.0, 25.0, 30.0)),
                videoChatting = classify(listOf(latencyScore, jitterScore, packetLossScore, loadedScore), doubleArrayOf(5.0, 15.0, 25.0, 40.0))
            )
        }
    }
}
