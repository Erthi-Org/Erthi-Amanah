# Testing — Erthi Amanah

## Running Tests

```bash
# Unit tests only
./gradlew testDebugUnitTest

# Generate test reports
./gradlew testDebugUnitTest --continue
# Reports: app/build/reports/tests/testDebugUnitTest/index.html
```

## Test Coverage

### Unit Tests (automated, run in CI)

| Test file | What it covers |
|---|---|
| `CryptoManagerTest` | EncryptedData serialization, PIN validation rules |
| `DebtEntityTest` | Entity defaults, direction enum, edge cases |
| `NavigationScreenTest` | Route uniqueness, specific route values |

### Integration Tests (require connected device or emulator)

```bash
./gradlew connectedAndroidTest
```

| Area | Status |
|---|---|
| Room database CRUD | Requires emulator |
| Biometric authentication | Requires physical device |
| Cloud backup (Google Drive) | Requires device + Google account |
| Emergency dialler intent | Requires emulator with phone capability |
| File provider export | Requires emulator |

### Physical Device Tests (not automated)

The following features require manual testing on a real Android device:

- Biometric unlock (fingerprint / face)
- Emergency call initiation
- Location sharing in emergency SOS
- Cloud backup to Google Drive / OneDrive / Dropbox
- Storage Access Framework file export
- WorkManager background periodic backup
- Boot receiver re-registration

### RTL Layout Verification

Test RTL layout on an Arabic-locale emulator:
```
Settings → System → Language → Add Arabic → Set as default
```

Verify all screens display correctly in RTL direction.

## CI Verification

GitHub Actions runs the following on every push and PR:
1. `./gradlew testDebugUnitTest` — unit tests
2. `./gradlew assembleDebug` — debug APK build
3. `./gradlew lintDebug` — static analysis (non-blocking)

The Android 15 instrumentation and screenshots job runs on branch pushes and manual dispatch. Check that job on the exact commit before relying on a successful pull-request run. The instrumentation suite creates v1 and v2 Room fixtures from historical table definitions under `app/src/androidTest/assets/migrations`, then checks the production migration and preserved records. Keep the app-wide screenshot flag active while entering and leaving the vault.

For portable backup recovery, exercise current exports on two devices. Test the earliest BAK3 exports on the original device and check that an unavailable key aborts restore before the journal or live records are changed. Re-export from the original device to create a portable copy. Use synthetic attachments and verify that each restored document opens.

Compare the downloaded Debug APK with the size and SHA-256 in `app-debug.provenance.txt`. Check its certificate separately and keep physical-device release checks open until their results are recorded.

A passing CI run confirms the project compiles and unit tests pass. It does not confirm UI correctness or device-specific behaviour.
