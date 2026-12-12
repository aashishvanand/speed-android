package me.aashishvanand.speed.engine

import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * One way of writing a speed, shared by the results screen and history so the
 * same measurement never reads differently in two places.
 *
 * Precision scales with magnitude, so slow links don't round to "0": 0.42 Mbps,
 * 4.2 Mbps, 42 Mbps, 420 Mbps, 1.23 Gbps, 12.3 Gbps. Thresholds sit at the
 * rounding boundary, so 999.7 Mbps reads "1.00 Gbps", never "1000 Mbps".
 * Numbers follow the region's decimal separator ("4,2 Mbps" in Germany).
 */
object SpeedFormat {
    fun value(mbps: Double, locale: Locale = Locale.getDefault()): String {
        val v = if (mbps.isFinite()) maxOf(mbps, 0.0) else 0.0
        if (v >= 999.5) {
            val gbps = v / 1000
            return number(gbps, if (gbps < 9.995) 2 else 1, locale)
        }
        if (v < 0.995) return number(v, 2, locale)
        if (v < 9.95) return number(v, 1, locale)
        return number(v, 0, locale)
    }

    fun unit(mbps: Double): String = if (mbps.isFinite() && mbps >= 999.5) "Gbps" else "Mbps"

    /** "42 Mbps". */
    fun text(mbps: Double, locale: Locale = Locale.getDefault()): String = "${value(mbps, locale)} ${unit(mbps)}"

    /** "12 ms", "1.6 ms". */
    fun milliseconds(ms: Double, fractionDigits: Int = 0, locale: Locale = Locale.getDefault()): String =
        "${number(if (ms.isFinite()) maxOf(ms, 0.0) else 0.0, fractionDigits, locale)} ms"

    /** A fixed number of decimals in [locale]'s format, rounding half away from zero, without grouping. */
    fun number(value: Double, fractionDigits: Int, locale: Locale = Locale.getDefault()): String {
        val format = NumberFormat.getNumberInstance(locale)
        format.minimumFractionDigits = fractionDigits
        format.maximumFractionDigits = fractionDigits
        format.isGroupingUsed = false
        format.roundingMode = RoundingMode.HALF_UP
        return format.format(value.toBigDecimal())
    }

    /** "1.9 GB", "452 MB": a byte count for "data used", in decimal (SI) units like the system file size format. */
    fun bytes(count: Long, locale: Locale = Locale.getDefault()): String {
        val c = maxOf(count, 0L).toDouble()
        return when {
            c < 1_000 -> "${count.coerceAtLeast(0)} bytes"
            c < 1_000_000 -> "${number(c / 1e3, 0, locale)} KB"
            c < 1_000_000_000 -> "${number(c / 1e6, if (c < 10e6) 1 else 0, locale)} MB"
            else -> "${number(c / 1e9, if (c < 10e9) 2 else 1, locale)} GB"
        }
    }
}
