#!/usr/bin/env bash
# Captures Play Store screenshots from Android emulators using the debug-only
# demo mode (see app/src/main/kotlin/me/aashishvanand/speed/DemoMode.kt):
# fixed sample numbers, no network test, no real IP address.
#
#   scripts/take-screenshots.sh             # phone, tablet7, tablet10, tv, fold
#   scripts/take-screenshots.sh phone tv    # just those targets
#   scripts/take-screenshots.sh phone       # phone only
#
# Targets: phone, tablet7, tablet10, tv, fold.
# Output: PlayStore/screenshots/<device>/NN-<scene>-<appearance>.png
#
# AVDs are created with avdmanager if missing (override names with
# AVD_PHONE=..., AVD_TABLET7=..., AVD_TABLET10=..., AVD_TV=..., AVD_FOLD=...).
# Requires ANDROID_HOME/ANDROID_SDK_ROOT or sdk.dir in local.properties.
set -euo pipefail
cd "$(dirname "$0")/.."

OUT=PlayStore/screenshots
PKG=me.aashishvanand.speed
APK=app/build/outputs/apk/debug/app-debug.apk

AVD_PHONE="${AVD_PHONE:-edge_speed_pixel9}"
AVD_TABLET7="${AVD_TABLET7:-edge_speed_tablet7}"
AVD_TABLET10="${AVD_TABLET10:-edge_speed_tablet}"
AVD_TV="${AVD_TV:-edge_speed_tv}"
AVD_FOLD="${AVD_FOLD:-edge_speed_fold}"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -f local.properties ]; then
  SDK=$(sed -n 's/^sdk\.dir=//p' local.properties | head -1)
fi
if [ -z "$SDK" ]; then
  if [ -d "$HOME/Library/Android/sdk" ]; then
    SDK="$HOME/Library/Android/sdk"
  else
    SDK="$HOME/Android/Sdk"
  fi
fi

ADB="$SDK/platform-tools/adb"
EMULATOR="$SDK/emulator/emulator"
AVDMANAGER="$SDK/cmdline-tools/latest/bin/avdmanager"
ARCH=$(uname -m)
if [ "$ARCH" = "arm64" ] || [ "$ARCH" = "aarch64" ]; then ARCH=arm64-v8a; fi

for tool in "$ADB" "$EMULATOR" "$AVDMANAGER"; do
  if [ ! -x "$tool" ]; then
    echo "Missing Android SDK tool: $tool" >&2
    exit 1
  fi
done

if [ $# -eq 0 ]; then
  targets=(phone tablet7 tablet10 tv fold)
else
  targets=("$@")
fi

serial=""
emu_pid=""

cleanup() {
  if [ -n "$serial" ]; then
    "$ADB" -s "$serial" emu kill >/dev/null 2>&1 || true
  fi
  if [ -n "$emu_pid" ]; then
    wait "$emu_pid" 2>/dev/null || true
  fi
  serial=""
  emu_pid=""
}
trap cleanup EXIT

system_image() { # kind (google_apis_playstore|google-tv)
  local kind=$1 dir api image
  while IFS= read -r dir; do
    image=$(basename "$(dirname "$(dirname "$dir")")")
    api=${image#android-}
    if [ -n "$api" ]; then
      echo "android-$api;$kind;$ARCH"
      return
    fi
  done < <(find "$SDK/system-images" -mindepth 3 -maxdepth 3 -type d -path "*/$kind/$ARCH" 2>/dev/null | sort -Vr)
  return 1
}

ensure_avd() { # avd device kind
  local avd=$1 device=$2 kind=$3
  if "$EMULATOR" -list-avds | grep -qx "$avd"; then
    return
  fi
  local image
  if ! image=$(system_image "$kind"); then
    echo "No $kind system image for $ARCH; install one with sdkmanager" >&2
    exit 1
  fi
  echo "  creating AVD $avd ($device, $image)"
  echo no | "$AVDMANAGER" create avd -n "$avd" -k "system-images;$image" -d "$device" --force >/dev/null
}

boot_emulator() { # avd port
  local avd=$1 port=$2
  # A running emulator on this port would be captured, and killed by cleanup.
  if "$ADB" devices | grep -q "^emulator-$port[[:space:]]"; then
    echo "emulator-$port is already running; close it and try again" >&2
    exit 1
  fi
  serial="emulator-$port"
  "$EMULATOR" -avd "$avd" -port "$port" -no-snapshot -no-audio -no-boot-anim \
    -gpu swiftshader_indirect -no-window >/dev/null 2>&1 &
  emu_pid=$!
  "$ADB" -s "$serial" wait-for-device >/dev/null 2>&1
  local i
  for i in $(seq 1 180); do
    if [ "$("$ADB" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
      "$ADB" -s "$serial" shell wm dismiss-keyguard >/dev/null 2>&1 || true
      return
    fi
    if ! kill -0 "$emu_pid" 2>/dev/null; then
      echo "Emulator $avd exited during boot" >&2
      exit 1
    fi
    sleep 2
  done
  echo "Emulator $avd did not finish booting" >&2
  exit 1
}

shoot() { # serial out-dir index scene appearance
  local s=$1 out=$2/$3-$4-$5.png
  "$ADB" -s "$s" shell am force-stop "$PKG"
  "$ADB" -s "$s" shell am start -W -n "$PKG/.MainActivity" -e demo "$4" >/dev/null 2>&1 || true
  sleep 4
  local attempt
  for attempt in 1 2 3; do
    "$ADB" -s "$s" exec-out screencap -p > "$out"
    if [ "$(wc -c < "$out")" -gt 5000 ]; then
      break
    fi
    echo "  $out: blank capture on attempt $attempt, retrying" >&2
    sleep 2
    "$ADB" -s "$s" shell am start -W -n "$PKG/.MainActivity" -e demo "$4" >/dev/null 2>&1 || true
    sleep 2
  done
  echo "  $out"
}

capture_device() { # target avd device kind port scenes
  local target=$1 avd=$2 device=$3 kind=$4 port=$5 scenes=$6
  local label
  label=$target
  echo "$label ($avd)"
  ensure_avd "$avd" "$device" "$kind"
  boot_emulator "$avd" "$port"
  "$ADB" -s "$serial" install -r "$APK" >/dev/null
  mkdir -p "$OUT/$target"
  rm -f "$OUT/$target"/*.png

  local i=1 scene appearance
  for entry in $scenes; do
    scene=${entry%%:*}
    appearance=${entry##*:}
    if [ "$appearance" = "dark" ]; then
      "$ADB" -s "$serial" shell cmd uimode night yes >/dev/null 2>&1 || true
      sleep 1
    else
      "$ADB" -s "$serial" shell cmd uimode night no >/dev/null 2>&1 || true
      sleep 1
    fi
    shoot "$serial" "$OUT/$target" "$(printf %02d "$i")" "$scene" "$appearance"
    i=$((i + 1))
  done
  cleanup
}

# Build the debug APK that includes DemoMode.
./gradlew :app:assembleDebug -q

for t in "${targets[@]}"; do
  case $t in
    phone)
      capture_device phone "$AVD_PHONE" pixel_9_pro google_apis_playstore 5554 \
        "result:light download:light history:light details:dark"
      ;;
    tablet7)
      capture_device tablet7 "$AVD_TABLET7" "Nexus 7 2013" google_apis_playstore 5556 \
        "result:light download:light history:light details:dark"
      ;;
    tablet10)
      capture_device tablet10 "$AVD_TABLET10" pixel_tablet google_apis_playstore 5558 \
        "result:light download:light history:light details:dark"
      ;;
    tv)
      capture_device tv "$AVD_TV" tv_1080p google-tv 5560 \
        "result:dark download:dark history:dark"
      ;;
    fold)
      capture_device fold "$AVD_FOLD" pixel_9_pro_fold google_apis_playstore 5562 \
        "result:light download:light history:light details:dark"
      ;;
    *)
      echo "Unknown target $t (phone, tablet7, tablet10, tv, fold)" >&2
      exit 1
      ;;
  esac
done
