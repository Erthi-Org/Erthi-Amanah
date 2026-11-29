# Release gates

The development candidate is reviewed in [PR #4](https://github.com/Erthi-Org/Erthi-Amanah/pull/4). The branch includes the head of PR #2 at `6e3fa17` as an ancestor. Review the new commits in #4 and the combined diff before any authorized merge.

## Automation and fixture scope

- `android-ci.yml` runs normal Debug build, JVM, Lint and an Android 15 suite on branch pushes. The in-place test runs on API 26 and 35 for pushes to the hardening branch. It installs the verified old Debug artifact from `46cfd0d` and seeds synthetic encrypted data. It stops the process, uses `adb install -r` with the candidate from the same CI run, then verifies persisted values, PIN, vault decryption, and the attachment’s digest and actual image preview. Both fixtures use versionCode 4. This covers replacement of that historical Debug build, while historical DB 1 and 2 are covered by separate Room fixture tests.
- The API 35 upgrade job exports a passphrase-encrypted portable archive on the first emulator, then restores it on a fresh emulator with independent Keystore keys. It checks that source attachment ciphertext fails on the destination, rejects wrong passphrase, tampering, and truncation without changing live data, then decrypts the successful restore and checks it again after reboot. The [branch-push run at `98e55c9`](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46267172830) passed this check and both same-version replacement jobs. This verifies W01 and W05 within their emulator scope.
- The stable Debug-signed test APK runs only inside the job. Published evidence contains verification logs and the ordinary Debug artifact. Production signing uses its own approval and certificate.
- A corrupt or misplaced restore journal must retain its record and leave unrelated files intact. The recovery worker checks the session directory and all referenced paths before publishing and rejects malformed integrity metadata. The legacy parser accepts absent integrity metadata and still requires the staged file for validation.

## Open acceptance criteria

| Gate | Test or decision still required |
| --- | --- |
| Historical installation on hardware | Upgrade a retained distribution-signed installation to a higher versionCode with synthetic records and existing schema/PIN history. Record both package IDs, version codes and certificates. Test relaunch and reboot. |
| Independent restore | Repeat the verified two-emulator scenario on physical devices with real document providers. Exercise old exports on the original Keystore and verify safe rejection when a required key is unavailable. |
| Recovery | Verify actual process interruption, storage exhaustion, provider revocation and reboot beyond journal fixtures. |
| Authentication | Validate enrolled biometrics, enrollment changes, key invalidation, PIN fallback and lockout after real reboot on hardware. |
| Accessibility and performance | Run TalkBack, Switch Access, keyboard, large fonts and protected semantics checks on devices. Capture comparable startup, memory, frame and backup timing. |
| Cloud | Provider-specific OAuth, revocation, quota and retry acceptance requires approved accounts and fixtures. |
| Security and licensing | Complete independent security review, bundled asset/notice review and privacy policy approval. |
| Posthumous disclosure | Production access remains gated on the owner’s legal, scholarly, security and identity-verification approval. |
| Signing and distribution | Owner-approved release signing, distribution and publication. The unsigned main-only build job is separate from these approvals. |
