#!/usr/bin/env bash
# Run by .github/workflows/device.yml once the emulator has booted: the on-device tests, then each
# demo screen (the debug build's ui_preview, which never signs in, calls or sends) as a screenshot
# and its on-screen text. Fails if a test fails or a screen crashes the app.
set -euo pipefail
export ANDROID_SERIAL=emulator-5554
app=si.zya.grokwear
out=build/device-check
mkdir -p "$out"

# checkTestDevice runs first and confirms this is an emulator without Grok Wear.
./gradlew --configuration-cache :app:connectedDebugAndroidTest

screens=(
  welcome alerts_setup button_setup
  bots home_page home_main home_needs_you home_update home_drag home_long_name home_empty bot_list
  home_primary home_pinned home_overflow home_sections bot_actions bot_details
  ready ready_long ready_question ready_approval ready_approval_long ready_working reader compose_review compose_edit
  listening thinking speaking muted paused call_transcript audio_route ended ended_saving ended_no_words ended_later ended_not_saved done dropped
  calling connected captions captions_long captions_scrolled captions_user captions_muted reconnecting ambient ambient_calling ambient_muted
  settings microphone app_icon signout_confirm report update
  voice_settings voice_settings_voices voice_settings_speeds voice_settings_languages voice_settings_saving
  voice_settings_failed voice_settings_readonly voice_settings_unknown
)
adb install -r app/build/outputs/apk/debug/app-debug.apk >/dev/null
crashed=()
for screen in "${screens[@]}"; do
  adb logcat -c
  adb shell am start -W -S -n "$app/.MainActivity" --ez ui_preview true --es preview_screen "$screen" >/dev/null
  sleep 3
  adb exec-out screencap -p > "$out/$screen.png"
  # The text and content descriptions on screen, one per line, for a diff against main.
  if adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb pull /sdcard/ui.xml "$out/$screen.xml" >/dev/null 2>&1; then
    python3 -I - "$out/$screen.xml" > "$out/$screen.txt" <<'PY'
import sys,xml.etree.ElementTree as E
for node in E.parse(sys.argv[1]).iter('node'):
    for key in ('text','content-desc'):
        value=node.get(key,'').strip()
        if value: print(value)
PY
    rm "$out/$screen.xml"
  fi
  if adb logcat -d -b crash | grep -q "Process: $app"; then
    crashed+=("$screen")
    adb logcat -d -b crash > "$out/$screen-crash.txt"
  fi
done
adb uninstall "$app" >/dev/null

echo "Saved ${#screens[@]} screens to $out."
if (( ${#crashed[@]} )); then
  echo "Grok Wear crashed on: ${crashed[*]}" >&2
  exit 1
fi
