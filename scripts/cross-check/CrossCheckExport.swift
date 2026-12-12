// Copied into a scratch copy of CFSpeedKit by export-from-swift.sh; never
// added to the speed-ios repo. Reads the fixture inputs, writes CFSpeedKit's
// outputs next to them.
import Foundation
import Testing
@testable import CFSpeedKit

@Test func exportCrossCheck() throws {
    let env = ProcessInfo.processInfo.environment
    guard let inPath = env["CROSS_CHECK_IN"], let outPath = env["CROSS_CHECK_OUT"] else { return }
    var root = try JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: inPath))) as! [String: Any]
    let posix = Locale(identifier: "en_US_POSIX")

    func summary(_ l: LatencySummary?) -> Any {
        guard let l else { return NSNull() }
        return ["jitterMs": l.jitterMs ?? NSNull(), "minMs": l.minMs, "avgMs": l.avgMs, "medianMs": l.medianMs, "maxMs": l.maxMs] as [String: Any]
    }
    func grades(_ q: NetworkQuality?) -> Any {
        guard let q else { return NSNull() }
        return ["videoStreaming": q.videoStreaming.rawValue, "onlineGaming": q.onlineGaming.rawValue, "videoChatting": q.videoChatting.rawValue]
    }
    func doubles(_ v: Any?) -> [Double]? { (v as? [Any])?.map { ($0 as! NSNumber).doubleValue } }
    func optDouble(_ v: Any?) -> Double? { (v as? NSNumber)?.doubleValue }
    func map(_ key: String, _ f: ([String: Any]) -> [String: Any]) {
        root[key] = (root[key] as! [[String: Any]]).map { var c = $0; c["expected"] = f($0); return c }
    }

    map("latency") { ["summary": summary(LatencySummary(samples: doubles($0["samples"])!))] }
    map("rampUp") { ["seconds": rampUpSeconds(forDuration: optDouble($0["durationSeconds"])!)] }
    map("throughput") { c in
        let samples = (c["samples"] as! [[NSNumber]]).map { ThroughputSample(start: $0[0].doubleValue, end: $0[1].doubleValue, mbps: $0[2].doubleValue) }
        let s = summarize(totalBytes: (c["totalBytes"] as! NSNumber).uint64Value, samples: samples, duration: optDouble(c["durationSeconds"])!)
        return ["meanMbps": s.meanMbps, "medianMbps": s.medianMbps, "p25Mbps": s.p25Mbps, "p75Mbps": s.p75Mbps, "p90Mbps": s.p90Mbps]
    }
    map("quality") { c in
        ["grades": grades(NetworkQuality(download: optDouble(c["download"])!, latencyMs: optDouble(c["latencyMs"])!,
                                         jitterMs: optDouble(c["jitterMs"]), loadedLatencyIncreaseMs: optDouble(c["loadedLatencyIncreaseMs"])))]
    }
    map("results") { c in
        let dl = ThroughputSummary(bytes: 0, durationSeconds: 8, meanMbps: 0, medianMbps: 0, p25Mbps: 0, p75Mbps: 0, p90Mbps: optDouble(c["downloadP90"])!)
        let r = TestResult(meta: NetworkMeta(), idleLatency: LatencySummary(samples: doubles(c["idle"])!)!, download: dl,
                           downloadLoadedLatency: doubles(c["downloadLoaded"]).flatMap { LatencySummary(samples: $0) },
                           upload: .zero, uploadLoadedLatency: doubles(c["uploadLoaded"]).flatMap { LatencySummary(samples: $0) })
        return ["grades": grades(r.quality)]
    }
    map("speedFormat") { c in
        let m = optDouble(c["mbps"])!
        return ["text": SpeedFormat.text(m, locale: posix), "de": SpeedFormat.text(m, locale: Locale(identifier: "de_DE"))]
    }

    let data = try JSONSerialization.data(withJSONObject: root, options: [.prettyPrinted, .sortedKeys])
    try data.write(to: URL(fileURLWithPath: outPath))
}
