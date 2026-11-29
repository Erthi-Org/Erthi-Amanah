#!/usr/bin/env bash
set -euo pipefail

mode=$1
package=com.erthi.amanah.debug
runner=$package.test/androidx.test.runner.AndroidJUnitRunner
transfer="$RUNNER_TEMP/portable-fixture"
report=build/installed-upgrade-evidence
files=(upgrade-portable.wasi source-document.wasi_doc install-upgrade-document.digest)

run_phase() {
    adb shell am instrument -w -r \
        -e class 'com.erthi.amanah.InstalledUpgradeTest#portableBackupAcrossIndependentKeystores' \
        -e portablePhase "$1" "$runner" | tr -d '\r' | tee "$report/portable-$1.txt"
    grep -Fxq 'OK (1 test)' "$report/portable-$1.txt"
}

case "$mode" in
    export)
        run_phase export
        mkdir -p "$transfer"
        for name in "${files[@]}"; do
            adb exec-out run-as "$package" cat "files/$name" > "$transfer/$name"
            test -s "$transfer/$name"
        done
        ;;
    import)
        test -z "$(adb shell pm path "$package" | tr -d '\r')"
        adb install "$2"
        adb install -t "$3"
        for name in "${files[@]}"; do
            adb shell -T "run-as $package sh -c 'mkdir -p files && cat > files/$name'" < "$transfer/$name"
        done
        run_phase import
        bash .github/scripts/android-reboot.sh
        run_phase reopen
        ;;
    *) exit 2 ;;
esac
