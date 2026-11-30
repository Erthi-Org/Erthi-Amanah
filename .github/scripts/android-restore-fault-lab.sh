#!/usr/bin/env bash
set -euo pipefail

package=com.erthi.amanah.debug
runner="$package.test/androidx.test.runner.AndroidJUnitRunner"
reports=build/restore-fault-lab
mkdir -p "$reports"
instrument() {
    timeout "${RESTORE_LAB_TIMEOUT_SECONDS:-100}" adb shell am instrument -w -r \
        -e class com.erthi.amanah.RestoreFaultLabTest \
        -e labPhase "$1" -e checkpoint "$2" "$runner" | tr -d '\r'
}

process_cases() {
    for checkpoint in archive-read attachment-decrypted attachment-staged before-journal after-journal \
        before-first-move between-moves after-moves before-room inside-room after-room staging-cleanup; do
        instrument prepare "$checkpoint" > "$reports/$checkpoint.prepare.txt"
        grep -Fx 'OK (1 test)' "$reports/$checkpoint.prepare.txt"
        instrument interrupt "$checkpoint" > "$reports/$checkpoint.interrupt.txt" &
        worker=$!
        marker=
        for ((attempt=0; attempt<120; attempt++)); do
            marker=$(adb shell run-as "$package" cat files/fault-lab-checkpoint 2>/dev/null | tr -d '\r' || true)
            [[ "$marker" == "$checkpoint "* ]] && break
            kill -0 "$worker" 2>/dev/null || break
            sleep 0.25
        done
        read -r reached pid <<< "$marker"
        [[ "$reached" == "$checkpoint" && "$pid" =~ ^[0-9]+$ ]]
        adb shell pidof "$package" | tr -d '\r' | grep -Fx "$pid"
        adb shell am force-stop "$package"
        wait "$worker" || true
        if adb shell pidof "$package" | tr -d '\r' | grep -Fxq "$pid"; then
            echo "Target process survived force-stop at $checkpoint" >&2
            exit 1
        fi
        if [[ "$checkpoint" == inside-room ]]; then
            bash .github/scripts/android-reboot.sh
        fi
        instrument verify "$checkpoint" > "$reports/$checkpoint.verify.txt"
        if ! grep -Fx 'OK (1 test)' "$reports/$checkpoint.verify.txt"; then
            adb shell logcat -d -t 500 > "$reports/$checkpoint.logcat.txt" || true
            cat "$reports/$checkpoint.verify.txt"
            exit 1
        fi
        grep -F "RECOVERY_OK $checkpoint " "$reports/$checkpoint.verify.txt" | tee -a "$reports/summary.txt"
    done
}

provider_cases() {
    instrument prepare provider > "$reports/provider.prepare.txt"
    grep -Fx 'OK (1 test)' "$reports/provider.prepare.txt"
    test_package="$package.test"
    receiver="$test_package/com.erthi.amanah.RestoreLabGrantReceiver"
    adb exec-out run-as "$package" cat files/exports/fault-lab.wasi5bak > "$reports/provider-fixture.temp"
    adb shell -T "run-as $test_package sh -c 'mkdir -p files && cat > files/archive'" < "$reports/provider-fixture.temp"
    sha256sum "$reports/provider-fixture.temp" | cut -d ' ' -f1 > "$reports/provider-fixture.sha256"
    rm "$reports/provider-fixture.temp"

    provider_grant() {
        adb shell am broadcast --include-stopped-packages -n "$receiver" --es operation "$1" | tr -d '\r' | tee -a "$reports/provider-grants.txt"
        if ! tail -n 1 "$reports/provider-grants.txt" | grep -Fxq 'Broadcast completed: result=-1'; then
            adb shell logcat -d -t 500 > "$reports/provider-grants.logcat.txt" || true
            return 1
        fi
    }

    provider_importer=
    wait_for_target_file() {
        local attempt
        for ((attempt=0; attempt<100; attempt++)); do
            if adb shell run-as "$package" test -f "files/$1"; then
                return 0
            fi
            kill -0 "$provider_importer" 2>/dev/null || break
            sleep 0.2
        done
        echo "Timed out waiting for the instrumented app: $1" >&2
        return 1
    }

    begin_provider_test() {
        adb shell run-as "$package" rm -f files/provider-ready files/provider-continue \
            files/provider-revoke-ready files/provider-revoked
        instrument "$1" provider > "$reports/$1.txt" &
        provider_importer=$!
        wait_for_target_file provider-ready
        # Starting an instrumentation session can clear the target's transient grants.
        # Grant after the actual recipient process has already entered the test.
        provider_grant grant
        adb shell run-as "$package" touch files/provider-continue
    }

    finish_provider_test() {
        wait "$provider_importer"
        if ! grep -Fx 'OK (1 test)' "$reports/$1.txt"; then
            cat "$reports/$1.txt"
            return 1
        fi
        grep -F "PROVIDER_OK $1" "$reports/$1.txt" | tee -a "$reports/summary.txt"
    }

    for phase in provider-granted provider-interrupted-write; do
        begin_provider_test "$phase"
        finish_provider_test "$phase"
    done
    test "$(adb shell run-as "$test_package" stat -c %s files/partial | tr -d '\r')" = 64

    begin_provider_test provider-revoked
    wait_for_target_file provider-revoke-ready
    provider_grant revoke
    adb shell run-as "$package" touch files/provider-revoked
    finish_provider_test provider-revoked

    adb shell run-as "$test_package" rm -f files/stream-pid
    begin_provider_test provider-disconnected
    local provider_pid=
    for ((attempt=0; attempt<120; attempt++)); do
        provider_pid=$(adb shell run-as "$test_package" cat files/stream-pid 2>/dev/null | tr -d '\r' || true)
        [[ "$provider_pid" =~ ^[0-9]+$ ]] && break
        kill -0 "$provider_importer" 2>/dev/null || break
        sleep 0.25
    done
    [[ "$provider_pid" =~ ^[0-9]+$ ]]
    adb shell pidof "$test_package" | tr -d '\r' | grep -Fx "$provider_pid"
    adb shell run-as "$test_package" kill -9 "$provider_pid"
    finish_provider_test provider-disconnected
    if adb shell pidof "$test_package" | tr -d '\r' | grep -Fxq "$provider_pid"; then
        echo "Provider process survived forced disconnection" >&2
        return 1
    fi

    begin_provider_test provider-retry
    finish_provider_test provider-retry
}

cancellation_cases() {
    instrument prepare user-cancel > "$reports/user-cancel.prepare.txt"
    grep -Fx 'OK (1 test)' "$reports/user-cancel.prepare.txt"
    instrument user-cancel user-cancel > "$reports/user-cancel.txt"
    grep -Fx 'OK (1 test)' "$reports/user-cancel.txt"
    grep -F 'CANCELLATION_OK between-moves' "$reports/user-cancel.txt" | tee -a "$reports/summary.txt"
}

capacity_cases() {
    # The emulator can enforce a larger minimum userdata image than the runner requests.
    local host_free
    host_free=$(df -PB1 "${RUNNER_TEMP:-.}" | awk 'NR == 2 { print $4 }')
    if [[ ! "$host_free" =~ ^[0-9]+$ ]] || ((host_free < 7 * 1024 * 1024 * 1024)); then
        echo "Insufficient host disk headroom for the isolated Android capacity test" >&2
        return 1
    fi
    instrument internal-storage capacity > "$reports/internal-storage.txt"
    grep -Fx 'OK (1 test)' "$reports/internal-storage.txt"
    grep -F 'STORAGE_OK ENOSPC' "$reports/internal-storage.txt" | tee -a "$reports/summary.txt"
}

destination_cases() {
    local report="$reports/destination-volume.txt"
    local before disk mounted attempt worker grant
    before=$(adb shell sm list-disks | tr -d '\r')
    trap 'adb shell sm set-virtual-disk false || true' EXIT
    adb shell sm set-virtual-disk true
    for ((attempt=0; attempt<40; attempt++)); do
        disk=$(comm -13 <(printf '%s\n' "$before" | sed '/^$/d' | sort) \
            <(adb shell sm list-disks | tr -d '\r' | sort))
        [[ "$disk" =~ ^disk:[0-9]+,[0-9]+$ ]] && break
        sleep 0.5
    done
    [[ "$disk" =~ ^disk:[0-9]+,[0-9]+$ ]]
    printf 'Created disposable disk %s\n' "$disk" | tee "$report"
    adb shell sm partition "$disk" public
    for ((attempt=0; attempt<40; attempt++)); do
        mounted=$(adb shell sm list-volumes public | tr -d '\r')
        grep -Eq '^public:[0-9]+,[0-9]+ mounted [0-9A-Fa-f-]+$' <<< "$mounted" && break
        sleep 0.5
    done
    printf '%s\n' "$mounted" | tee -a "$report"
    grep -Eq '^public:[0-9]+,[0-9]+ mounted [0-9A-Fa-f-]+$' <<< "$mounted"

    adb shell run-as "$package" rm -f files/provider-ready files/provider-continue
    adb shell run-as "$package.test" rm -f files/destination-enospc
    RESTORE_LAB_TIMEOUT_SECONDS=175 instrument destination-storage destination > "$reports/destination-storage.txt" &
    worker=$!
    for ((attempt=0; attempt<100; attempt++)); do
        if adb shell run-as "$package" test -f files/provider-ready; then break; fi
        kill -0 "$worker" 2>/dev/null || break
        sleep 0.2
    done
    adb shell run-as "$package" test -f files/provider-ready
    grant=$(adb shell am broadcast --include-stopped-packages \
        -n "$package.test/com.erthi.amanah.RestoreLabGrantReceiver" --es operation grant-removable | tr -d '\r')
    printf '%s\n' "$grant" | tee -a "$report"
    grep -Fxq 'Broadcast completed: result=-1' <<< "$grant"
    adb shell run-as "$package" touch files/provider-continue
    wait "$worker"
    if ! grep -Fx 'OK (1 test)' "$reports/destination-storage.txt"; then
        cat "$reports/destination-storage.txt"
        return 1
    fi
    adb shell run-as "$package.test" cat files/destination-enospc | tr -d '\r' | tee -a "$report"
    grep -Eq '^KERNEL_ENOSPC device=[0-9]+ bytes=[1-9][0-9]+$' "$report"
    grep -F 'DESTINATION_OK ENOSPC ' "$reports/destination-storage.txt" | tee -a "$reports/summary.txt"
}

lockout_cases() {
    verify_lockout() {
        instrument "$1" lockout > "$reports/$1.txt"
        grep -Fx 'OK (1 test)' "$reports/$1.txt"
        grep -F "LOCKOUT_OK $1 " "$reports/$1.txt" | tee -a "$reports/summary.txt"
    }

    # Change only the disposable Android guest clock and restore its configuration.
    automatic_time=$(adb shell settings get global auto_time | tr -d '\r')
    restore_time() {
        adb shell cmd alarm set-time "$(date +%s)000"
        if [[ "$automatic_time" == null ]]; then
            adb shell settings delete global auto_time
        else
            adb shell settings put global auto_time "$automatic_time"
        fi
    }
    trap 'restore_time || true' EXIT
    adb shell settings put global auto_time 0
    verify_lockout lockout-prime
    time_seed=$(adb shell date +%s | tr -d '\r')
    adb shell am force-stop "$package"
    adb shell cmd alarm set-time "$(( (time_seed + 3600) * 1000 ))"
    verify_lockout clock-forward
    adb shell am force-stop "$package"
    adb shell cmd alarm set-time "$(( (time_seed - 3600) * 1000 ))"
    verify_lockout clock-backward
    restore_time
    trap - EXIT
    bash .github/scripts/android-reboot.sh
    verify_lockout lockout-reboot
}

if [[ $# -eq 1 ]]; then
    case "$1" in
        process|provider|cancellation|capacity|destination|lockout) "${1}_cases" ;;
        *) exit 2 ;;
    esac
    exit
fi

test -z "$(adb shell pm path "$package" | tr -d '\r')"
adb install app/build/outputs/apk/debug/app-debug.apk
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
{
    git rev-parse HEAD HEAD^{tree}
    adb shell getprop ro.build.fingerprint
    sha256sum app/build/outputs/apk/debug/app-debug.apk
} > "$reports/provenance.txt"

failed=0
for group in process provider cancellation capacity destination lockout; do
    if bash "$0" "$group"; then
        echo "GROUP_OK $group" | tee -a "$reports/groups.txt"
    else
        echo "GROUP_FAILED $group" | tee -a "$reports/groups.txt"
        failed=1
    fi
done
exit "$failed"
