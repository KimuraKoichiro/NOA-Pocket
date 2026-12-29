#!/bin/bash
set -euo pipefail
# Capture stock System UI on the same virtual device before installation.
# This distinguishes an AVD display-cutout issue from a Compose inset bug.
mkdir -p shots
adb shell am start -W -a android.settings.SETTINGS
sleep 2
adb exec-out screencap -p > shots/settings-before.png
adb shell input keyevent KEYCODE_HOME
adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w io.noa.pocket.test/io.noa.pocket.ScreenRunner | tee shots/status.txt
adb exec-out run-as io.noa.pocket tar -C files/shots -cf - . | tar -C shots -xf -
grep NOA_SCREEN_OK shots/status.txt
test "$(find shots -name 'UI-*.png' | wc -l)" -eq 44
adb exec-out run-as io.noa.pocket cat files/dark-shell.png > shots/dark-shell.png
