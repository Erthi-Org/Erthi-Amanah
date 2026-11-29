#!/usr/bin/env bash
set -euo pipefail

adb reboot
timeout 120 adb wait-for-device
for _ in $(seq 1 60); do
    if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; then
        exit 0
    fi
    sleep 2
done

printf '::error::Android failed to complete reboot in the allotted time.\n' >&2
exit 1
