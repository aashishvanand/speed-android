package me.aashishvanand.speed

import android.net.TrafficStats
import android.os.Process

/** IPv4 (20) and TCP (20) headers plus the TCP timestamp option (12). */
private const val HEADER_BYTES_PER_PACKET = 52L

/**
 * Cumulative payload bytes this app has sent since boot, or null where the
 * device doesn't keep the counters.
 *
 * This is what left the TCP send buffer, not what was copied into it: on a slow
 * uplink most of an upload phase's writes never leave the phone in time. The OS
 * counts whole IP packets, so headers are taken off to stay comparable with
 * iOS and speed.cloudflare.com, which count request bodies. IPv6 headers are
 * 20 bytes longer, which leaves about 1% in.
 */
internal fun transmittedPayloadBytes(): Long? {
    val uid = Process.myUid()
    val bytes = TrafficStats.getUidTxBytes(uid)
    // Read second: if the OS cache expires between the two calls, the result
    // dips instead of jumping, and the engine ignores a dip.
    val packets = TrafficStats.getUidTxPackets(uid)
    if (bytes < 0 || packets < 0) return null
    return maxOf(0L, bytes - packets * HEADER_BYTES_PER_PACKET)
}
