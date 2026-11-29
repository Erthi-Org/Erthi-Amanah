#!/usr/bin/env bash
set -euo pipefail

apk=$1
commit=$2
output=$3
package=com.erthi.amanah.debug
activity="$package/com.erthi.amanah.MainActivity"

mkdir -p "$output"
{
    printf 'commit=%s\n' "$commit"
    printf 'apk_bytes=%s\n' "$(stat -c '%s' "$apk")"
    printf 'apk_sha256=%s\n' "$(sha256sum "$apk" | cut -d ' ' -f1)"
    printf 'android_api=%s\n' "$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
    printf 'android_fingerprint=%s\n' "$(adb shell getprop ro.build.fingerprint | tr -d '\r')"
    adb shell 'grep "^MemTotal:" /proc/meminfo' | tr -d '\r'
} > "$output/environment.txt"

# Warm the on-disk caches once, then measure fresh processes on the untouched welcome screen.
adb shell am start -W -n "$activity" > "$output/setup.txt"
for sample in 1 2 3; do
    adb shell am force-stop "$package"
    adb shell am start -W -n "$activity" | tr -d '\r' > "$output/cold-$sample.txt"
    grep -Eq '^TotalTime: [0-9]+$' "$output/cold-$sample.txt"
    sleep 2
    adb shell dumpsys meminfo "$package" | tr -d '\r' > "$output/memory-$sample.txt"
    grep -q 'TOTAL PSS:' "$output/memory-$sample.txt"

    before=$(adb shell pidof "$package" | tr -d '\r')
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell am start -W -n "$activity" | tr -d '\r' > "$output/resume-$sample.txt"
    after=$(adb shell pidof "$package" | tr -d '\r')
    printf 'same_process=%s\n' "$([[ "$before" == "$after" ]] && printf yes || printf no)"         >> "$output/resume-$sample.txt"
done
