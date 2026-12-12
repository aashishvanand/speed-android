# TODO — Edge Speed for Android

An Android port of [speed-ios](../speed-ios) (Edge Speed): a native internet
speed test on the public speed.cloudflare.com endpoints, for phones, tablets,
foldables and Android TV / Google TV from one codebase. The source of truth for
behaviour is `speed-ios/Packages/CFSpeedKit/Sources/CFSpeedKit/`.

> Unofficial, like the iOS app: not affiliated with or endorsed by Cloudflare, Inc.

Open work is tracked as GitHub issues in
[aashishvanand/speed-android](https://github.com/aashishvanand/speed-android/issues) —
one issue per item, so progress (and branching/PRs) is per item. This file is
only a pointer; do not add items here.

On 2026-12-12 every open item from the former local-only `TODO.md` was moved
to an issue (original wording preserved in each issue body):

## Open

Decisions:

- [#1](https://github.com/aashishvanand/speed-android/issues/1) — Decide: privacy policy — Android section on speed-ios website branch, or shared page?

Engine:

- [#2](https://github.com/aashishvanand/speed-android/issues/2) — Run the smoke test on Android 7.x (API 24/25)
- [#3](https://github.com/aashishvanand/speed-android/issues/3) — Check Android failure mapping: mobile data blocked for the app → DataNotAllowed
- [#4](https://github.com/aashishvanand/speed-android/issues/4) — Check Android failure mapping: captive portal → Unreachable with captive-portal wording

Adaptive UI — Tablet / ChromeOS:

- [#5](https://github.com/aashishvanand/speed-android/issues/5) — Tablet/ChromeOS: verify free-form windows survive continuous resizing at awkward sizes
- [#6](https://github.com/aashishvanand/speed-android/issues/6) — Tablet/ChromeOS: verify keyboard and mouse (right-click, hover; watch for stray new run after Enter on Cancel)

Adaptive UI — Foldables:

- [#7](https://github.com/aashishvanand/speed-android/issues/7) — Foldables: repeat tabletop, book, fold-mid-run and rear display on a real foldable

Adaptive UI — Android TV / Google TV:

- [#8](https://github.com/aashishvanand/speed-android/issues/8) — Android TV: Compose for TV 10-foot layout (androidx.tv.material3)
- [#9](https://github.com/aashishvanand/speed-android/issues/9) — Android TV: profile graph cost on low-end (1–2 GB RAM) hardware
- [#10](https://github.com/aashishvanand/speed-android/issues/10) — Meet the Play TV app quality checklist (depends on #8 and #9)

Accessibility:

- [#11](https://github.com/aashishvanand/speed-android/issues/11) — Accessibility: Switch Access and Voice Access labels on every control (on-device check)
- [#12](https://github.com/aashishvanand/speed-android/issues/12) — Accessibility: run Accessibility Scanner (phone, tablet, fold) and TalkBack on TV

Performance and security follow-ups:

- [#13](https://github.com/aashishvanand/speed-android/issues/13) — Prevent untrusted cold launches from consuming data automatically (opt-in auto-test and/or single-run coordinator + cooldown)
- [#14](https://github.com/aashishvanand/speed-android/issues/14) — Add Gradle dependency verification and test a clean CI build with empty dependency caches
- [#15](https://github.com/aashishvanand/speed-android/issues/15) — Investigate the nine Roborazzi baseline mismatches in a controlled macOS/JDK environment
- [#16](https://github.com/aashishvanand/speed-android/issues/16) — Measure performance fixes on hardware: cold startup (StrictMode, Macrobenchmark) and fallback world map cost

Play Store:

- [#17](https://github.com/aashishvanand/speed-android/issues/17) — Add upload + Play App Signing SHA-1s to the Maps key and set the MAPS_API_KEY repository secret
- [#18](https://github.com/aashishvanand/speed-android/issues/18) — Listing text adapted from speed-ios/AppStore/README.md
- [#19](https://github.com/aashishvanand/speed-android/issues/19) — Data safety form: no data collected or shared by the developer
- [#20](https://github.com/aashishvanand/speed-android/issues/20) — Update privacy policy and terms (speed-ios website branch) to cover Android (blocked by #1)
- [#21](https://github.com/aashishvanand/speed-android/issues/21) — Screenshots per form factor from demo mode, captured by script
- [#22](https://github.com/aashishvanand/speed-android/issues/22) — Declare large-screen and TV support; opt in to the TV form factor in Play Console
- [#23](https://github.com/aashishvanand/speed-android/issues/23) — Content rating questionnaire, target audience (not for children), no ads

Later / out of scope for v1:

- [#24](https://github.com/aashishvanand/speed-android/issues/24) — Localization: translate strings.xml once a language list is chosen
- [#25](https://github.com/aashishvanand/speed-android/issues/25) — Home screen widget (Glance) with the last result
- [#26](https://github.com/aashishvanand/speed-android/issues/26) — Quick Settings tile to start a test

Open questions carried over from iOS (check on Android as well):

- [#27](https://github.com/aashishvanand/speed-android/issues/27) — p90 on slow or bursty uplinks: compare against steady-state bytes ÷ time at 1–5 Mbps
- [#28](https://github.com/aashishvanand/speed-android/issues/28) — Measure whether moving /locations after the idle batch changes idle latency/jitter on Android
- [#29](https://github.com/aashishvanand/speed-android/issues/29) — Compare Android and iOS results back-to-back on the same Wi-Fi

## Considered, not doing

Recorded as closed wontfix in
[#30](https://github.com/aashishvanand/speed-android/issues/30) (Wear OS and
Android Auto, packet loss).

## History

Completed items used to be removed from the former local-only `TODO.md` as
they were done; that record now lives in git history and `CHANGELOG.md`.

**Status (2026-11-26):** project setup, the engine port, data, app behaviour,
testing and CI are done. 78 engine tests (incl. a Swift↔Kotlin cross-check;
plus 1 live test, skipped by default), 9 data tests and 54 Robolectric UI tests pass; ktlint and lint are clean; an
instrumented smoke test passes on the tablet emulator, and a real speed test
passes on the tablet, Pixel 9 Pro Fold and Google TV emulators (Android 16).
The release workflow hasn't run yet (it needs the repo secrets and a first AAB
uploaded by hand).
Decisions taken: app name "Edge Speed" (same as iOS), applicationId
`me.aashishvanand.speed`, minSdk 24 (Play services Maps 20 needs it) /
targetSdk 37 / compileSdk 37, Material You dynamic colour on Android 12+ with
the orange palette below that, a static Google map (lite mode) of the server
and the user's IP-estimated city on phones/tablets/foldables with Play
services, the bundled dot map on TV and without Play services, no location
permission, one AAB for every form factor, ktlint (android_studio style).
Maps key: GCP project `edge-speed-android`, restricted to the package + debug
SHA-1 and to the Maps SDK for Android; `MAPS_API_KEY` in local.properties / CI.

## Working an issue

Branch per issue from `dev` — e.g. `fix/13-cold-launch-opt-in` — or
`gh issue develop <N> --base dev --checkout` to create a linked branch.
Put `Closes #N` in the PR so merging closes the issue.
