# Google Play listing

Everything Play Console asks for, adapted from
`speed-ios/AppStore/README.md` to the Android app. Character limits are noted;
every field below fits its limit.

> **Before submitting:** the privacy policy and terms need their Android
> section from issue #1/#20, and screenshots come from `scripts/take-screenshots.sh`
> (issue #21).

## Store listing

| Field | Value |
|---|---|
| App name (30) | `Edge Speed – Internet Test` (26) |
| Short description (80) | `Internet speed, latency and loaded ping test` (44) |
| Full description (4000) | below |
| App category | Tools |
| Tags | Speed test, Internet, Network |

The home-screen label is **Edge Speed** (`app_name` in `strings.xml`).

Why there's no "CF" or "Cloudflare" in the name, short description or tags: the
open-source tools with "cf" in their names (`cfspeed`, `cf-speedtest`,
`cf_speedtest`, `cloudflare-speed-cli`) are command-line tools on GitHub or
PyPI, which nobody reviews for trademarks. Play's impersonation and IP policies
reject third-party trademarks in the app name or icon without permission, and
users must not think the app is an official Cloudflare product.

The description says the app is **unofficial** and **powered by
speed.cloudflare.com**, then gives a not-affiliated line and the trademark
notice. Avoid "official protocol": "official" next to "Cloudflare" reads as an
endorsement.

## Full description (4000)

```
A fast, honest internet speed test for Android phones, tablets, foldables, Chromebooks, Android TV and Google TV.

Edge Speed is an unofficial speed test app, powered by speed.cloudflare.com. It measures your connection against Cloudflare's global network using the same open-source method as the website, with results as they happen.

WHAT IT MEASURES
• Download and upload speed, reported as the 90th percentile after the connection ramps up
• Idle latency and jitter
• Latency under load, during download and upload, the lag you feel when someone else is streaming
• Which data center served you, and your network provider

NETWORK QUALITY
Grades your connection for video streaming, online gaming and video calls using Cloudflare's published scoring. If a measurement the scoring needs is missing, no grade is shown instead of a guess.

BUILT TO BE TRUSTWORTHY
• Fixed-length test: the same duration on any connection
• Clear failures: offline, captive portal, rate limited or dropped connection are reported as such, never as a 0 Mbps result
• Respects your data plan: automatic tests are off by default, and when enabled only start on unmetered networks with Data Saver off
• History of your last 200 results, stored on your device only, with CSV export
• Works on phones, tablets, foldables, Chromebooks, Android TV and Google TV

PRIVATE BY DESIGN
No ads, no analytics of our own, no account, and no location permission. Tests talk only to Cloudflare's speed test servers. On phones and tablets with Google Play services, Server Location shows a static Google map, so the Google Maps SDK receives your IP address and basic device and usage information; TV and devices without Google Play services use a bundled dot map that fetches nothing.

ACCESSIBLE
Screen reader labels, large text up to 200%, and D-pad focus and navigation on TV.

Open source under the MIT License.

Edge Speed is an unofficial, independent app. It is not affiliated with, endorsed by or supported by Cloudflare, Inc. "Cloudflare" is a trademark of Cloudflare, Inc.

Terms of Use: https://speed-ios-website.aashishvanand.workers.dev/terms
Privacy Policy: https://speed-ios-website.aashishvanand.workers.dev/privacy
```

## What's New (500)

```
First release.
```

## URLs

Served by the `speed-ios-website` Cloudflare Worker, whose source is on the
`website` branch (`npx cf deploy` from that branch to update). Issue #20 adds
the Android section.

| Field | URL |
|---|---|
| Privacy Policy URL | https://speed-ios-website.aashishvanand.workers.dev/privacy |
| Terms of Use | https://speed-ios-website.aashishvanand.workers.dev/terms |
| Support URL | https://speed-ios-website.aashishvanand.workers.dev/support |
| Marketing URL (optional) | https://speed-ios-website.aashishvanand.workers.dev/ |

## Developer contact

Use the developer email and website already on the Play Console account. The
public source is https://github.com/aashishvanand/speed-android.

## Copyright

`2026 Aashish Vivekanand`

## Data safety

Answer **"Yes"** to "Does your app collect or share any of the required user
data types?". Nothing is sent to the developer, but Play counts data collected
by SDKs, and release builds with a Maps key include the Maps SDK for Android.

Google's [Maps SDK disclosure](https://developers.google.com/maps/documentation/android-sdk/play-data-disclosure)
lists what it collects automatically. Suggested mapping to Play's data types
(check it against that page when filling in the form):

| Maps SDK collects | Play data type | Purpose |
|---|---|---|
| Pseudonymous Maps SDK identifier | Device or other IDs | Analytics |
| Crash stack traces and crash metrics | App info and performance: Crash logs | Analytics |
| Request metadata (device model, OS and SDK version) | App info and performance: Diagnostics | Analytics |
| IP address | Declare under the type that fits its use (Device or other IDs) | Analytics |

The app adds no ads or analytics of its own. Requests to speed.cloudflare.com
are its core function, the same as visiting the website; they carry no
identifiers, cookies or results, though Cloudflare necessarily sees the IP
address. History never leaves the device. On TV, without Play services, or
without a Maps key, the app uses its bundled dot map and the map fetches nothing.

The app has no accounts and no in-app purchases, and needs no login, so the
**App access** section is "All functionality available without special access".

## Content rating

Complete the questionnaire with **No** to every content question. There is no
user-generated content, web browsing, messaging, gambling, mature content or
unrestricted internet access. Expected rating: **Everyone**. Target audience:
**13+** / not designed for children (see issue #23).

## Ads

**No, this app does not contain ads.**

## TV and large screens

Declare support for **Android TV / Google TV** and large-screen devices once
the TV checklist in issue #10 and the form-factor declarations in issue #22 are
done. The same APK serves every form factor.

## App Review notes

```
Edge Speed needs no login or account.

On launch it does not run a test unless the user has turned on "Start Tests Automatically"; otherwise tap "Start Test". A test takes about 20 seconds. Tap the clock icon (top right) to see the history of past results.

The app is an unofficial client powered by Cloudflare's public speed test at speed.cloudflare.com (it uses the same endpoints the website uses). It is not affiliated with Cloudflare, which is stated in the app description. The source is public at https://github.com/aashishvanand/speed-android.
```

## Screenshots

Generated by `scripts/take-screenshots.sh` from the debug-only demo mode
(issue #21): fixed sample data, no real network test, no real IP address.

| Device class | Folder | Play Console slot |
|---|---|---|
| Phone | `PlayStore/screenshots/phone/` | Phone screenshots |
| 7" tablet | `PlayStore/screenshots/tablet7/` | 7-inch tablet screenshots |
| 10" tablet | `PlayStore/screenshots/tablet10/` | 10-inch tablet screenshots |
| Android TV (1920×1080) | `PlayStore/screenshots/tv/` | Android TV screenshots |
| Foldable | `PlayStore/screenshots/fold/` | Optional, if the foldable form factor is featured |

Suggested order: result, live test, history, details/dark.

## Graphics

- **App icon:** `PlayStore/icon-512.png` (512 × 512, 32-bit PNG, no alpha).
- **Feature graphic:** 1024 × 500 PNG/JPEG, no transparency, not yet drawn.
- **TV banner:** 1280 × 720, not yet drawn. `scripts/generate-banner.swift`
  only writes the 640 × 360 in-app launcher banner (see issue #10/#22 for the
  TV submission assets).
