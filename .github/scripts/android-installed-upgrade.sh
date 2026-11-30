#!/usr/bin/env bash
set -euo pipefail

preflight=false
if [[ ${1:-} == --preflight ]]; then
    preflight=true
    shift
fi
test "$#" -eq 4
baseline=$1
candidate=$2
test_apk=$3
higher=$4
report_dir=build/installed-upgrade-evidence
mkdir -p "$report_dir"
package=com.erthi.amanah.debug
test_package=$package.test
expected_cert=3600e8ff78aad20c39a91f50a619cf4b5b1d77265d15328ec1c317be91ebabea
expected_baseline=8c1615fa8aa712c870ed957d1471e784b35ec3bdac3d464ba01e9dafffea164a

sdk_tools="$ANDROID_HOME/build-tools/35.0.0/apksigner"
aapt="$ANDROID_HOME/build-tools/35.0.0/aapt"
provenance="$(dirname "$candidate")/app-debug.provenance.txt"

diagnostics="$report_dir/preflight.txt"
exec 3>&1
exec > >(tee "$diagnostics" >&3) 2>&1

fail() {
    printf '::error::%s\n' "$*" >&2
    exit 1
}

match() {
    [[ "$2" == "$3" ]] || fail "$1 mismatch. Expected '$2', received '$3'."
}

for file in "$baseline" "$candidate" "$test_apk" "$higher" "$provenance"; do
    [[ -s "$file" ]] || fail "Missing input: $file"
done
[[ -x "$sdk_tools" && -x "$aapt" ]] || fail "Android SDK Build Tools 35.0.0 are missing"

certificate() {
    local details
    details=$("$sdk_tools" verify --print-certs "$1") || return
    awk -F': ' 'tolower($1) ~ /certificate sha-256 digest$/ { print tolower($NF); exit }' <<< "$details"
}

hash() {
    sha256sum "$1" | cut -d ' ' -f1
}

identity() {
    "$aapt" dump badging "$1" | sed -n "s/^package: name='\([^']*\)' versionCode='\([^']*\)'.*/\1 \2/p"
}

baseline_hash=$(hash "$baseline")
candidate_hash=$(hash "$candidate")
baseline_cert=$(certificate "$baseline")
candidate_cert=$(certificate "$candidate")
test_cert=$(certificate "$test_apk")
higher_cert=$(certificate "$higher")
higher_hash=$(hash "$higher")
read -r baseline_package baseline_version <<< "$(identity "$baseline")"
read -r candidate_package candidate_version <<< "$(identity "$candidate")"
read -r higher_package higher_version <<< "$(identity "$higher")"
expected_candidate=$(sed -n 's/^apk_sha256=//p' "$provenance")
expected_commit=$(sed -n 's/^commit=//p' "$provenance")

printf 'baseline_sha256=%s\ncandidate_sha256=%s\n' "$baseline_hash" "$candidate_hash"
printf 'baseline_cert=%s\ncandidate_cert=%s\ntest_cert=%s\n' "$baseline_cert" "$candidate_cert" "$test_cert"
match 'Historical APK checksum' "$expected_baseline" "$baseline_hash"
match 'Historical APK certificate' "$expected_cert" "$baseline_cert"
match 'Candidate APK certificate' "$expected_cert" "$candidate_cert"
match 'Instrumentation APK certificate' "$expected_cert" "$test_cert"
match 'Higher-version APK certificate' "$expected_cert" "$higher_cert"
match 'Higher-version APK package' "$package" "$higher_package"
match 'Higher-version APK versionCode' '5' "$higher_version"
match 'Historical APK package' "$package" "$baseline_package"
match 'Candidate APK package' "$package" "$candidate_package"
match 'Historical APK versionCode' '4' "$baseline_version"
match 'Same-version candidate versionCode' "$baseline_version" "$candidate_version"
match 'Candidate APK checksum' "$expected_candidate" "$candidate_hash"
match 'Candidate source revision' "$(git rev-parse HEAD)" "$expected_commit"

exec 1>&3 2>&3 3>&-
if $preflight; then exit 0; fi

{
    printf 'api=%s\n' "$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
    printf 'baseline_commit=46cfd0d1d1db73111b81fe9331654ffc238432dc\n'
    printf 'baseline_sha256=%s\nbaseline_version_code=%s\n' "$expected_baseline" "$baseline_version"
    printf 'candidate_commit=%s\ncandidate_sha256=%s\ncandidate_version_code=%s\n' "$expected_commit" "$expected_candidate" "$candidate_version"
    printf 'higher_version_code=%s\nhigher_sha256=%s\n' "$higher_version" "$higher_hash"
    printf 'package=%s\ncertificate_sha256=%s\n' "$package" "$expected_cert"
} | tee "$report_dir/provenance.txt"

test -z "$(adb shell pm path "$package" | tr -d '\r')"
adb install "$baseline" | tee "$report_dir/install-baseline.txt"
adb install -t "$test_apk"

run_phase() {
    local output="${2:-$1}"
    adb shell am instrument -w -r \
        -e class "com.erthi.amanah.InstalledUpgradeTest#preserveFixtureAcrossPackageReplacement" \
        -e upgradePhase "$1" "$test_package/androidx.test.runner.AndroidJUnitRunner" |
        tr -d '\r' | tee "$report_dir/$output.txt"
    grep -Fxq 'OK (1 test)' "$report_dir/$output.txt"
}

run_phase seed
adb shell am force-stop "$package"
adb install -r "$candidate" | tee "$report_dir/install-replacement.txt"
grep -Fxq 'Success' "$report_dir/install-replacement.txt"
run_phase verify
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 35 ]; then
    bash .github/scripts/android-portable-evidence.sh export
fi

adb shell am force-stop "$package"
adb install -r "$higher" | tee "$report_dir/install-higher-version.txt"
grep -Fxq 'Success' "$report_dir/install-higher-version.txt"
run_phase verify verify-higher-version
bash .github/scripts/android-reboot.sh
run_phase verify verify-higher-after-reboot
