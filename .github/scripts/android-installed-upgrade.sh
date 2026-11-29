#!/usr/bin/env bash
set -euo pipefail

test "$#" -eq 3
baseline=$1
candidate=$2
test_apk=$3
report_dir=build/installed-upgrade-evidence
mkdir -p "$report_dir"
package=com.erthi.amanah.debug
test_package=$package.test
expected_cert=3600e8ff78aad20c39a91f50a619cf4b5b1d77265d15328ec1c317be91ebabea
expected_baseline=8c1615fa8aa712c870ed957d1471e784b35ec3bdac3d464ba01e9dafffea164a

sdk_tools=$(find "$ANDROID_HOME/build-tools" -name apksigner -type f | sort -V | tail -1)
test -x "$sdk_tools"
aapt="$(dirname "$sdk_tools")/aapt"
test -x "$aapt"

certificate() {
    "$sdk_tools" verify --print-certs "$1" |
        awk '/^Signer #1 certificate SHA-256 digest: / { print $NF }'
}

hash() {
    sha256sum "$1" | cut -d ' ' -f1
}

identity() {
    "$aapt" dump badging "$1" | sed -n "s/^package: name='\([^']*\)' versionCode='\([^']*\)'.*/\1 \2/p"
}

test "$(hash "$baseline")" = "$expected_baseline"
test "$(certificate "$baseline")" = "$expected_cert"
test "$(certificate "$candidate")" = "$expected_cert"
test "$(certificate "$test_apk")" = "$expected_cert"
read -r baseline_package baseline_version <<< "$(identity "$baseline")"
read -r candidate_package candidate_version <<< "$(identity "$candidate")"
test "$baseline_package" = "$package"
test "$candidate_package" = "$package"
test "$candidate_version" -ge "$baseline_version"

expected_candidate=$(sed -n 's/^apk_sha256=//p' "$(dirname "$candidate")/app-debug.provenance.txt")
expected_commit=$(sed -n 's/^commit=//p' "$(dirname "$candidate")/app-debug.provenance.txt")
test "$(hash "$candidate")" = "$expected_candidate"
test "$(git rev-parse HEAD)" = "$expected_commit"

{
    printf 'api=%s\n' "$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
    printf 'baseline_commit=46cfd0d1d1db73111b81fe9331654ffc238432dc\n'
    printf 'baseline_sha256=%s\nbaseline_version_code=%s\n' "$expected_baseline" "$baseline_version"
    printf 'candidate_commit=%s\ncandidate_sha256=%s\ncandidate_version_code=%s\n' "$expected_commit" "$expected_candidate" "$candidate_version"
    printf 'package=%s\ncertificate_sha256=%s\n' "$package" "$expected_cert"
} | tee "$report_dir/provenance.txt"

test -z "$(adb shell pm path "$package" | tr -d '\r')"
adb install "$baseline" | tee "$report_dir/install-baseline.txt"
adb install -t "$test_apk"

run_phase() {
    adb shell am instrument -w -r \
        -e class "com.erthi.amanah.InstalledUpgradeTest#preserveFixtureAcrossPackageReplacement" \
        -e upgradePhase "$1" "$test_package/androidx.test.runner.AndroidJUnitRunner" |
        tr -d '\r' | tee "$report_dir/$1.txt"
    grep -Fxq 'OK (1 test)' "$report_dir/$1.txt"
}

run_phase seed
adb shell am force-stop "$package"
adb install -r "$candidate" | tee "$report_dir/install-replacement.txt"
grep -Fxq 'Success' "$report_dir/install-replacement.txt"
run_phase verify
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 35 ]; then
    bash .github/scripts/android-portable-evidence.sh export
fi
