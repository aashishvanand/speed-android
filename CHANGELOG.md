# Changelog

## 1.0 (1) — unreleased

- First Android build: the CFSpeedKit engine ported to Kotlin/OkHttp (same
  constants, scoring and failure handling as iOS), Room history with CSV
  export, and one adaptive Compose UI for phone, tablet, foldable and TV.
- TV: Start Test is focused at launch, History opens on the newest result, the
  IP address can be revealed with the D-pad, and the main button fits on a
  1080p screen.
- Runs on Android 7.0 (API 24) and later, targeting Android 17 (API 37).
  Android 12+ uses Material You colours; older versions get the orange
  palette and legacy round/square launcher icons.
- Server Location shows a static Google map with the server and your
  approximate city (Cloudflare's IP estimate, labelled "approx."; no location
  permission). TV and devices without Google Play services keep the dot map,
  which now also marks your city when it's far enough from the server.
- Space starts a test from a hardware keyboard on the first press; before,
  the first press only moved focus to History. During a test Space does
  nothing, even with Cancel focused (as on fast.com and Speedtest by Ookla);
  Cancel takes a click, tap, Enter or OK.
- Losing the connection partway through a test ends it as "Connection Lost"
  instead of a normal result built from the seconds before the cut, as
  speed.cloudflare.com and Speedtest by Ookla do. It fails at once when
  Android reports the network gone, or after 3 s without data following a
  failed request; a single dropped request on a working link still finishes.
  speed-ios has the same rule (`LossWatch`, same tests).
- TV: the main button gets the same focus ring as the cards (the outlined
  Cancel button was barely distinguishable when focused).
- TV: focus stays on the main button when a test starts automatically; it
  used to fall to History, so OK mid-test opened History instead of Cancel.
- Upload speed counts what Android reports as sent instead of what was written
  into the send buffer, which overstated slow uplinks.
- Tabletop posture splits exactly at the hinge (it was offset by the top bar).
- An upload phase where the server refused every request now fails as "Test
  Refused" instead of occasionally finishing at 0 Mbps.
- History keeps the full result: latency during download and upload, the
  quality grades, the data center and the data used, with matching CSV columns
  added at the end. Results saved by earlier builds show "Not measured".
