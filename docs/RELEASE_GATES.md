# Release gates

The development candidate is reviewed in [PR #4](https://github.com/Erthi-Org/Erthi-Amanah/pull/4). The branch includes the head of PR #2 at `6e3fa17` as an ancestor. Review the new commits in #4 and the combined diff before any authorized merge. The owner froze feature development for [Wasiyyati 1.0](V1_RELEASE_SCOPE.md).

## Automation and fixture scope

- `android-ci.yml` runs normal Debug build, JVM, Lint and an Android 15 suite on branch pushes. The in-place test runs on API 26 and 35 for pushes to the hardening branch. It installs the verified old Debug artifact from `46cfd0d` and seeds synthetic encrypted data. It stops the process, uses `adb install -r` with the candidate from the same CI run, then verifies persisted values, PIN, vault decryption, and the attachment’s digest and actual image preview. The historical APK and regular candidate use versionCode 4. The job then installs a private versionCode 5 Debug build with the same signer and checks records after an actual reboot. Historical DB 1 and 2 are covered by separate Room fixture tests. Record the exact run's result before attributing the higher-version evidence.
- The API 35 upgrade job exports a passphrase-encrypted portable archive on the first emulator, then restores it on a fresh emulator with independent Keystore keys. It checks that source attachment ciphertext fails on the destination, rejects wrong passphrase, tampering, and truncation without changing live data, then decrypts the successful restore and checks it again after reboot. The [branch-push run at `98e55c9`](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46267172830) passed this check and both same-version replacement jobs. This verifies W01 and W05 within their emulator scope.
- The stable Debug-signed test APK runs only inside the job. Published evidence contains verification logs and the ordinary Debug artifact. Production signing uses its own approval and certificate.
- New restore sessions use unique attachment destinations. Room changes and journal removal commit together after attachment placement and directory sync. If interrupted before that commit, recovery validates all destinations, then removes only incoming files owned by that session. Existing post-commit journals still use the original replay path. Malformed metadata and unexpected file content retain the journal for investigation.

- New portable exports use BAK5. Check wrong-passphrase, footer tampering, truncation, trailing bytes and successful import across independent Keystores. A synthetic BAK3 fixture derived from the checked-in historical writer exercises valid legacy attachments, damage and unavailable keys through an Android FileProvider. W04 passed at `287078c`. The W03 corpus now covers historical writer fixtures and the original-key and retained-file conditions. Provider-side and hardware acceptance have their own scope under R2. [Current archive evidence](FEATURE-PARITY.md) · [BAK3 Android evidence](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46282917551/job/141408941155)

- The vault offers explicit copying after revealing a password. Verify the sensitive clipboard flag, expiry with foreground access, OS restrictions while backgrounded and preservation of a newer clipboard entry. [Debug Lint triage](LINT-TRIAGE.md)

- The will editor saves a new draft only after Room confirms the write. Editing changes the existing record and preserves attachment references and creation time. Recheck the visual flow, search, record preservation and synthetic data. W17 remains Partial pending attachment linkage and safe export acceptance.

- Editing a beneficiary updates contact fields independently of the legacy local will preference. Saving that preference reauthenticates the PIN and modifies only the matching selection rows. W19 remains Partial pending per-record grant, revoke and audit acceptance. W20 remains Blocked.

- New audio recordings save into a Room will record after encrypted publication and can reopen from the list. The regression checks stored bytes, playback decryption and cleanup on tampering. W21 remains Partial pending actual microphone and camera capture, media interruptions, playback on hardware and media archive restore.

## Open acceptance criteria

| Gate | Test or decision still required |
| --- | --- |
| Historical installation on hardware | Upgrade a retained distribution-signed installation to a higher versionCode with synthetic records and existing schema/PIN history. Record both package IDs, version codes and certificates. Test relaunch and reboot. |
| Independent restore | Repeat the verified two-emulator scenario on physical devices with real document providers. Exercise old exports on the original Keystore and verify safe rejection when a required key is unavailable. |
| Recovery | W06 passed 12 actual process-stop points on an Android 15 emulator, including a reboot after stopping during Room. W07 separately covers zero destination capacity, cancellation, revoked access and provider death on an emulator. Repeat key cases with physical devices and an approved document provider. [Emulator recovery evidence](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46293561899/artifacts/15323286567) |
| Authentication | Validate enrolled biometrics, enrollment changes, key invalidation, PIN fallback and lockout after real reboot on hardware. PIN change reauthenticates the current PIN and saves the new verifier and envelope atomically. Exercise lockout, process restart and device reboot on hardware. |
| Accessibility and performance | Run TalkBack, Switch Access, keyboard, large fonts and protected semantics checks on devices. Capture comparable startup, memory, frame and backup timing. |
| Cloud | Provider-specific OAuth, revocation, quota and retry acceptance requires approved accounts and fixtures. [Provider status](CLOUD-PROVIDERS.md) |
| Security and licensing | Complete independent security review, bundled asset/notice review and privacy policy approval. |
| Posthumous disclosure | Production access remains gated on the owner’s legal, scholarly, security and identity-verification approval. |
| Signing and distribution | Owner-approved release signing, distribution and publication. The unsigned main-only build job is separate from these approvals. |
