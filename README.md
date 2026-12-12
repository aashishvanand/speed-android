# Edge Speed for Android

A native internet speed test on the public speed.cloudflare.com endpoints,
for phones, tablets, foldables, ChromeOS and Android TV from one APK. The
Android port of [speed-ios](../speed-ios): measurements, scoring and failure
handling match the iOS engine, so the same link gives the same numbers on both.

> Unofficial: not affiliated with or endorsed by Cloudflare, Inc.

## What it measures

- **Idle latency and jitter**: up to 10 sequential probes, request start to
  response headers minus the edge's reported `Server-Timing`.
- **Download and upload**: 6 parallel workers for 8 s each, sampled every
  200 ms; the first 20% (at least 1 s) is dropped as ramp-up and the headline is
  the 90th percentile.
- **Loaded latency** during both transfers, and Cloudflare's AIM quality grades
  for streaming, gaming and video chat.

No analytics, crash reporting or ads, and no location permission. Measurement
traffic goes only to speed.cloudflare.com. The Server Location map is a static
Google map (lite mode) showing the server and your approximate city, which is
Cloudflare's estimate from your IP, so Google serves the map tiles. On TV,
without Google Play services, or in a build with no Maps key, it's a bundled dot
grid that fetches nothing. History stays on the device and is excluded from
backups.

The Maps key is read from `MAPS_API_KEY` (environment or `local.properties`) and
is never committed. It is restricted to this package's signing SHA-1s and the
Maps SDK for Android.

## Layout

```
:engine   pure Kotlin/JVM port of CFSpeedKit (OkHttp, coroutines), no Android deps
:data     Room history, DataStore settings, connectivity monitor
:app      Compose UI for every form factor, one activity
scripts/  icon, TV banner and world-map generators; cross-check/ exports iOS results
```

## Build and test

```sh
./gradlew :engine:test                 # engine tests against a local fake server (~25 s)
./gradlew :data:testDebugUnitTest :app:testDebugUnitTest   # Room + Compose UI tests via Robolectric
./gradlew :app:lintDebug :app:assembleRelease
./gradlew ktlintCheck                  # style; ktlintFormat fixes most of it
./gradlew :app:verifyRoborazziDebug    # screenshots vs app/src/test/screenshots (recordRoborazziDebug to update)
./gradlew :app:formFactorsGroupDebugAndroidTest   # smoke test on phone, tablet and fold emulators
CF_SPEEDTEST_LIVE=1 ./gradlew :engine:test --tests '*LiveIntegrationTest*'   # opt-in, hits the real endpoint
```

Debug builds have a screenshot mode with sample data and no network traffic:

```sh
adb shell am start -n me.aashishvanand.speed/.MainActivity -e demo result   # or download, details, history
```

`CrossCheckTests` compare the Kotlin engine with the Swift one on a shared
fixture (`engine/src/test/resources/cross-check.json`). After changing either
engine's maths, regenerate it from speed-ios with
`scripts/cross-check/export-from-swift.sh` (macOS, needs Swift 6).

Release signing reads `keystore.properties` (gitignored) with `storeFile`,
`storePassword`, `keyAlias` and `keyPassword`. The version lives in
`gradle.properties`. Pushing to the `release` branch builds a signed AAB and
uploads it to Play internal testing (see `.github/workflows/release.yml` for
the secrets it needs).

## License

MIT. See [LICENSE](LICENSE).
