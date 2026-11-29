# Wasiyyati 1.0 engineering acceptance report

This report records the release candidate's evidence boundaries and independent acceptance work. The latest package, SHA-256, signer, test counts and run identifiers are pinned in [draft PR #4](https://github.com/Erthi-Org/Erthi-Amanah/pull/4). Use the branch-push run matching the candidate rather than the lighter pull-request workflow.

## Data integrity

| Scenario | Recorded results and scope |
| --- | --- |
| Signed in-place upgrade and Room migration | The reference at `7d8b31b` passed API 26/35 versionCode 4 replacement and 4→5 same-signer upgrades, including synthetic will, vault, beneficiary and attachment verification after reboot. Historical Room migrations 1→2, 1→3 and 2→3 retain rows and schema. [Reference CI](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46286167944) |
| Independent portable recovery | The same run exported on one API 35 emulator and imported on another with independent Android Keystore keys. Wrong passphrase, altered archive and truncation preserved the destination. Restore verified readable encrypted records and attachment contents after reboot. [API 35 evidence](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46286167944/artifacts/15319594914) |
| Historical archive compatibility | The Android tests use the WASI_BAK and BAK2 writer envelopes from `ed4a745`, a BAK3 fixture based on its recorded writer, and BAK4 bytes exported through the application. They cover original-key recovery, damaged attachments, unsafe names, incomplete references, historical plaintext documents and BAK2 fields requiring the originating key. BAK5 tests also cover the footer, trailing data and framing bounds. Match each test result to the recorded tree. [Formats and constraints](BACKUP-FORMAT.md) |
| Abrupt interruption | Twelve process stops on API 35 at `ec65b7c` produced exactly the original or committed fixture. The inside-Room test rebooted before verification. Tests compare decoded rows and attachments, ensure session-owned cleanup and preserve unrelated files. The suite also tests corrupted metadata and staged-file ownership. [Process lab](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46293561899/artifacts/15323286567) · [Ordinary Android tests](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46293561899/artifacts/15323138866) |
| User cancellation and Android storage providers | API 35 at `3e737c5` passed cancellation between two attachment moves and a retry on the same archive. Read the separate lab group reports to distinguish provider, internal storage and disconnection results. Verify an independently exhausted destination and real SAF providers before public approval. [Cancellation and initial group reports](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46294427366/artifacts/15323379461) |
| Hardware | Independent-device migration and provider acceptance still require two approved physical devices, a retained installation and synthetic fixtures. [Execution checklist](ACCEPTANCE.md) |

## Security review

- The 1.0 freeze preserves the existing cryptographic algorithms, key relationships and archive readers. Verify archive and attachment authenticity before publication, and require the source key where historical writers retained device-bound ciphertext. [Security design](../SECURITY.md)
- The retry budget is serialized for PIN unlock, PIN change and local will access. API 35 at `3e737c5` retained its elapsed-time lock after forward and backward wall-clock movement and reinstated the lock across an actual reboot. Biometric enrollment, key invalidation and PIN fallback are separate hardware tests. [Lockout reports](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46294427366/artifacts/15323379461)
- The release candidate suppresses Recents screenshots on API 33 and newer alongside `FLAG_SECURE`. Verify screen recording, rotation, external display and sensitive clipboard behavior on target devices. Direct Google Drive is disabled pending archive continuity and approved OAuth testing. [Release scope](V1_RELEASE_SCOPE.md)
- Review exact-tree Lint for errors and prioritized security and correctness findings. Query the exact Debug runtime SBOM against OSV and record its component count and lookup date. Check permissions and exported components in the merged APK, and keep the Android fault provider confined to the private instrumented test. [Lint triage](LINT-TRIAGE.md) · [Licenses and SBOM obligations](LICENSE-COMPLIANCE.md)
- Independent security review, bundle license review and privacy approval remain mandatory. [Privacy draft](../PRIVACY.md) · [Review and release authorization](../RELEASE.md)

## Candidate packet

Use the exact-tree branch run linked in PR #4 for the ordinary Debug APK, signature verification, checksum, JVM report, Android tests and real screenshots, Lint, runtime SBOM, fault-lab and installed-upgrade evidence. Use the [user guide](USER-GUIDE.md), [release notes](V1_RELEASE_NOTES.md), [physical-device checklist](ACCEPTANCE.md) and [signing and distribution plan](../RELEASE.md) from the same branch.
