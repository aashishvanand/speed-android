package me.aashishvanand.speed.engine

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The same inputs give the same numbers and grades as the iOS engine.
 *
 * `cross-check.json` holds inputs plus what CFSpeedKit (Swift) computed for
 * them, exported by `scripts/cross-check/export-from-swift.sh`. If a constant
 * or formula drifts on either side, this fails with the case that differs.
 */
class CrossCheckTests {
    private val fixture: JsonObject = Json.parseToJsonElement(
        checkNotNull(javaClass.classLoader.getResource("cross-check.json")) { "cross-check.json missing" }.readText()
    ).jsonObject

    private fun cases(key: String) = fixture.getValue(key).jsonArray.map { it.jsonObject }
    private fun JsonObject.expected() = getValue("expected").jsonObject
    private val JsonElement.d get() = jsonPrimitive.double
    private val JsonElement.optD get() = if (this is JsonNull) null else jsonPrimitive.double
    private fun JsonElement.doubles() = jsonArray.map { it.d }
    private fun JsonElement.optDoubles() = if (this is JsonNull) null else doubles()

    private fun near(message: String, expected: Double, actual: Double) =
        assertEquals(message, expected, actual, 1e-9 * maxOf(1.0, kotlin.math.abs(expected)))

    @Test fun latencySummaries() {
        val all = cases("latency")
        for ((i, c) in all.withIndex()) {
            val expected = c.expected().getValue("summary")
            val actual = LatencySummary.of(c.getValue("samples").doubles())
            if (expected is JsonNull) {
                assertNull("latency[$i]", actual)
                continue
            }
            val e = expected.jsonObject
            checkNotNull(actual) { "latency[$i] is null in Kotlin" }
            near("latency[$i].min", e.getValue("minMs").d, actual.minMs)
            near("latency[$i].avg", e.getValue("avgMs").d, actual.avgMs)
            near("latency[$i].median", e.getValue("medianMs").d, actual.medianMs)
            near("latency[$i].max", e.getValue("maxMs").d, actual.maxMs)
            val jitter = e.getValue("jitterMs").optD
            if (jitter == null) assertNull("latency[$i].jitter", actual.jitterMs) else near("latency[$i].jitter", jitter, actual.jitterMs!!)
        }
        assert(all.size > 30)
    }

    @Test fun rampUpWindow() {
        for (c in cases("rampUp")) {
            val d = c.getValue("durationSeconds").d
            near("rampUp($d)", c.expected().getValue("seconds").d, rampUpSeconds(d))
        }
    }

    @Test fun throughputSummaries() {
        for ((i, c) in cases("throughput").withIndex()) {
            val samples = c.getValue("samples").jsonArray.map { s ->
                val (start, end, mbps) = s.jsonArray.map { it.d }
                ThroughputSample(start, end, mbps)
            }
            val actual = summarize(c.getValue("totalBytes").jsonPrimitive.long, samples, c.getValue("durationSeconds").d)
            val e = c.expected()
            near("throughput[$i].mean", e.getValue("meanMbps").d, actual.meanMbps)
            near("throughput[$i].median", e.getValue("medianMbps").d, actual.medianMbps)
            near("throughput[$i].p25", e.getValue("p25Mbps").d, actual.p25Mbps)
            near("throughput[$i].p75", e.getValue("p75Mbps").d, actual.p75Mbps)
            near("throughput[$i].p90", e.getValue("p90Mbps").d, actual.p90Mbps)
        }
    }

    private fun assertGrades(label: String, expected: JsonElement, actual: NetworkQuality?) {
        if (expected is JsonNull) {
            assertNull(label, actual)
            return
        }
        val e = expected.jsonObject
        checkNotNull(actual) { "$label is null in Kotlin" }
        assertEquals("$label.streaming", e.getValue("videoStreaming").jsonPrimitive.content, actual.videoStreaming.label)
        assertEquals("$label.gaming", e.getValue("onlineGaming").jsonPrimitive.content, actual.onlineGaming.label)
        assertEquals("$label.chatting", e.getValue("videoChatting").jsonPrimitive.content, actual.videoChatting.label)
    }

    @Test fun qualityGrades() {
        for ((i, c) in cases("quality").withIndex()) {
            val actual = NetworkQuality.of(
                download = c.getValue("download").d,
                latencyMs = c.getValue("latencyMs").d,
                jitterMs = c.getValue("jitterMs").optD,
                loadedLatencyIncreaseMs = c.getValue("loadedLatencyIncreaseMs").optD
            )
            assertGrades("quality[$i] $c", c.expected().getValue("grades"), actual)
        }
    }

    @Test fun resultQualityFromLoadedLatency() {
        for ((i, c) in cases("results").withIndex()) {
            val result = TestResult(
                meta = NetworkMeta(),
                idleLatency = LatencySummary.of(c.getValue("idle").doubles())!!,
                download = ThroughputSummary.ZERO.copy(durationSeconds = 8.0, p90Mbps = c.getValue("downloadP90").d),
                downloadLoadedLatency = c.getValue("downloadLoaded").optDoubles()?.let { LatencySummary.of(it) },
                upload = ThroughputSummary.ZERO,
                uploadLoadedLatency = c.getValue("uploadLoaded").optDoubles()?.let { LatencySummary.of(it) }
            )
            assertGrades("results[$i]", c.expected().getValue("grades"), result.quality)
        }
    }

    @Test fun speedText() {
        val german = Locale.GERMANY
        for (c in cases("speedFormat")) {
            val mbps = c.getValue("mbps").d
            val e = c.expected()
            assertEquals("text($mbps)", e.getValue("text").jsonPrimitive.content, SpeedFormat.text(mbps, Locale.ROOT))
            assertEquals("de($mbps)", e.getValue("de").jsonPrimitive.content, SpeedFormat.text(mbps, german))
        }
    }
}
