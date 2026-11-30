# Wasiyyati 1.0 release scope

Owner decision of 29 November 2026. This scope freezes feature development and governs the internal candidate and eventual public release. PR #4 remains open as a draft. Historical verification and the 32 long-term requirements remain in [FEATURE-PARITY.md](FEATURE-PARITY.md).

## Included in 1.0

- Local text wills, with creation, editing, deletion, search and attachment preservation. The existing audio and video flows are candidates for inclusion subject to the same on-device persistence, interruption and playback checks. Existing encrypted records and attachments must remain readable even if creation is isolated after an acceptance failure.
- Password vault, existing categories and search, record editing and deletion, password generation, explicit sensitive clipboard copy and automatic session lock.
- Documents, attachment viewing and replacement, local beneficiary contact management and existing local choices.
- Local PIN creation and change, biometrics with PIN fallback, lock on background and screen-off, and foreground inactivity lock.
- Device-bound and passphrase-encrypted portable backups via the Android document picker. A user may choose an installed provider through the picker. Support claims apply to the tested providers and devices.
- Arabic and English, settings, navigation and the existing dark appearance. Test it with Android set to light and dark. A separate light palette is deferred under the freeze.

## Deferred

| Scope | 1.0 decision |
| --- | --- |
| Actual posthumous access | Disabled. Retain existing local preferences and data. No live access or disclosure workflow is in scope. |
| Expanded cloud integrations | No new providers. Direct Drive is disabled in this candidate and requires account authorization, revocation, safe failure and existing-archive recovery evidence before inclusion. The picker remains available. |
| Beneficiary expansion | Per-record sharing, remote identity and additional beneficiary workflows are deferred. |
| Media expansion | New formats, new capture modes and new export features are deferred. Validate the current supported flows. |
| Redesign and optional improvements | Deferred. Fix reproducible security, integrity, stability and accessibility defects affecting this scope. |

## Mandatory acceptance

Record each gate against a commit, Git tree, APK signer and SHA-256 where applicable. Record Failed or Pending until the corresponding evidence exists. Report 1.0 readiness as accepted gates out of the seven below. Each gate has equal weight in that progress indicator, and every gate is mandatory for public release. A deferred feature contributes zero verification to the long-term matrix. An internal Debug artifact can be tested while public gates remain pending.

| Gate | Required evidence |
| --- | --- |
| R1 Existing data and upgrade | Same-signer higher-version installation on oldest supported and current test Android versions, Room historical migration fixtures, PIN/vault reopening, and original row and attachment digests after restart and reboot. Retain W01, W02, W08 and W16 evidence. |
| R2 Backups and recovery | W03 historical readers and key dependencies, W04 BAK3, W05 portable independent-Keystore restore, W06 actual process interruption and safe recovery, W07 actual internal and separate destination capacity, revoked access, interruption and cancellation. Compare original rows and files on every failure and destination rows and files on success. Repeat on physical devices with the approved picker provider, including destination storage and disconnected provider. |
| R3 Product regression | Test existing will CRUD, audio and video, vault CRUD and clipboard, documents, beneficiaries, authentication and automatic lock, picker, settings, Arabic and English, light and dark Android system settings and navigation. Isolate any optional incomplete entry point that fails safety acceptance while preserving its persisted data. |
| R4 Security | Triage Lint and runtime dependency advisories. Review sensitive logging, exposed Android components, temporary files, keys and permissions. An independent reviewer must accept remaining findings, including the implications of any isolated feature. |
| R5 Physical devices and usability | Execute the device checklist in [ACCEPTANCE.md](ACCEPTANCE.md). Record biometrics, display capture and Recents, app lifecycle, Arabic and English accessibility, actual media and storage providers. Record reproducible crash, ANR and integrity results and comparable performance. |
| R6 Candidate packet | Internal APK, verified checksum and signature, exact-tree JVM and Android reports, data integrity and security reports, SBOM, real screenshots, user guide, privacy draft, release notes and signing/distribution plan. Use synthetic records. |
| R7 External approvals | Obtain the owner's acceptance, independent security review, hardware acceptance, bundle license approval, privacy approval, production signing authorization and specific distribution authorization. A public release waits for all gates. |

## Release gate status

Record the exact internal APK and CI runs in [draft PR #4](https://github.com/Erthi-Org/Erthi-Amanah/pull/4). Evidence in this repository certifies emulator use unless it identifies a physical device and reviewer.

| Gate | Status |
| --- | --- |
| R1 | Accepted for the internal candidate once its API 26 and API 35 same-signer jobs pass. Repeat with the approved distribution signer on a retained physical installation before public approval. |
| R2 | Pending the approved two-device recovery route and storage-provider tests. Existing private Google Drive users also need verified continuity before their upgrade. |
| R3 | Pending physical media, biometric and full integrated regression. |
| R4 | Pending independent security review. |
| R5 | Pending physical devices, accessibility and performance acceptance. |
| R6 | Accepted for a candidate only once the exact-tree packet is assembled and its checksums are verified. |
| R7 | Pending owner, privacy, rights, signing and distribution authorizations. |

## Remaining risks and required checks

- Existing device-bound archives can require their original Android Keystore. Test on the originating installation and confirm a safe rejection on an independent installation where applicable.
- On device cancellation or abrupt process death during file writes, test the original records and every attachment. A cancelled or failed provider export may leave a partial output document at that provider. Confirm that rejection and a fresh export behave safely, and instruct internal testers to discard the failed output.
- A provider reached via the picker owns its copy and controls its retention, offline behavior, quota and available space. Direct Drive archives from earlier builds can be in the application's private Drive folder, outside the picker. Preserve the original installation and archive access until these users have an approved, verified recovery path before upgrade.
- A clipboard entry is subject to Android focus and process lifetime. Validate foreground expiry, preservation of a newer clip and behavior after backgrounding on approved hardware.
- Secure display guarantees depend on the OS and device. Verify screenshots, recording, Recents and rotation on approved hardware with synthetic secrets.
- Validate media, protected activity/session behavior, local deletes, and storage with synthetic fixtures on the approved hardware before including them in public support statements.

Use the [engineering acceptance report](V1_ACCEPTANCE_REPORT.md), [acceptance packet](ACCEPTANCE.md), [release gates](RELEASE_GATES.md), [security architecture](../SECURITY.md), [backup format](BACKUP-FORMAT.md), [privacy draft](../PRIVACY.md), [user guide](USER-GUIDE.md) and [signing plan](../RELEASE.md). Track exact CI evidence in the [integration log](INTEGRATION-LOG.md) and [draft PR #4](https://github.com/Erthi-Org/Erthi-Amanah/pull/4).
