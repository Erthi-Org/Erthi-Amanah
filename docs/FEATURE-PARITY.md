# Wasiyyati requirements and evidence

The original 32-row matrix and its identifiers were absent from the published branch at `eb75faf`. The IDs below belong to this reconstruction from the owner’s release brief and repository. They do not map to historical IDs or reconstruct historical results. Keep these 32 rows and their acceptance criteria stable. The initial evidence comes from [CI for eb75faf](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46261947934). Refer to [release gates](RELEASE_GATES.md) for approvals and device work and the [open-row audit](ENGINEERING-ACCEPTANCE-AUDIT.md) for evidence, risks and remaining tests.

Verified requires the acceptance evidence for the stated scope. Implemented has code or automation and awaits its acceptance result. Partial covers a subset of the requirement. Missing has no implementation evidence. Blocked requires an external integration, device, approval, or policy decision.

| ID | Requirement and acceptance evidence | Baseline at eb75faf | Published engineering evidence |
| --- | --- | --- | --- |
| W01 | In-place replacement of a trusted signed Debug APK on API 26 and 35, retaining records, settings, PIN and keys | Missing | Verified |
| W02 | Room 1→2, 1→3 and 2→3 with schema and record preservation | Verified | Verified |
| W03 | Local encrypted archive parse, export and restore across supported format versions using real fixtures | Partial | Verified |
| W04 | Unreadable legacy BAK3 attachment rejected before restore commits | Partial | Verified |
| W05 | Portable restore between two independent Android instances, including decrypted attachment bytes and restart | Partial | Verified |
| W06 | Restore journal recovery for interrupted publication, including corrupt metadata and correct file ownership | Partial | Verified |
| W07 | Storage full, cancellation, revoked file access and device reboot exercised with consistent data | Partial | Verified |
| W08 | AES-GCM and password KDF core round trip, wrong-key and tampering regression on synthetic data | Verified | Verified |
| W09 | Keystore separation, invalidation and recovery on physical devices | Blocked | Blocked |
| W10 | PIN verifier PBKDF2 and legacy hash regression under JVM | Verified | Verified |
| W11 | PIN creation/change, lifecycle lockout, wall-clock changes and reset across real device restart | Partial | Partial |
| W12 | Biometric enrollment, invalidation and PIN fallback on enrolled hardware | Blocked | Blocked |
| W13 | Window protection during vault entry and exit on Android | Verified | Verified |
| W14 | Screen capture protection in Recents, recording, rotation and process recreation | Partial | Partial |
| W15 | Vault CRUD, categories, search/filter, generation, strength, clipboard and automatic locking | Partial | Partial |
| W16 | PIN-encrypted vault migration preserves synthetic legacy records and idempotence | Verified | Verified |
| W17 | Will CRUD, drafts, encrypted content, search, attachments and safe export | Partial | Partial |
| W18 | Documents picker and encrypted image preview using a real Android test attachment | Verified | Verified |
| W19 | Beneficiary CRUD and an auditable synthetic grant/revoke workflow | Partial | Partial |
| W20 | Production posthumous disclosure with approved legal, scholarly and technical controls | Blocked | Blocked |
| W21 | Audio and video wills with recording, playback, lifecycle and encrypted restore | Partial | Partial |
| W22 | Google Drive client-side encrypted backup and real provider acceptance | Partial | Partial |
| W23 | Other officially supported cloud providers and adapter compatibility | Missing | Partial |
| W24 | Approved branding, icon licensing, themes, and Arabic/English layout | Partial | Partial |
| W25 | TalkBack, Switch Access, keyboard, font scale, contrast and sensitive semantics acceptance | Partial | Partial |
| W26 | Comparable startup, memory, battery, backup/restore and UI performance benchmarks | Missing | Partial |
| W27 | MASVS review with evidence and independent security assessment | Partial | Partial |
| W28 | Static analysis findings triaged with security and correctness issues resolved | Partial | Partial |
| W29 | Build, JVM, Android 15 checks, signed Debug APK and independently verifiable provenance | Verified | Verified |
| W30 | CycloneDX runtime inventory, inherited license review and asset distribution obligations | Partial | Partial |
| W31 | Actual Arabic/English visual evidence for agreed screens and both themes | Partial | Partial |
| W32 | Owner-approved release signing, privacy policy, distribution and publication gates | Blocked | Blocked |

The baseline at `eb75faf` has 7 Verified, 0 Implemented, 18 Partial, 3 Missing and 4 Blocked. At `98e55c95b6e32a2e5dec61e69eb89646622c18f1` the matrix has **9 Verified, 0 Implemented, 17 Partial, 2 Missing and 4 Blocked**. Engineering verification is **9/32 (28.13%)**. Implementation coverage counts Verified, Implemented and Partial and is **26/32 (81.25%)**.

- W01 is Verified for the signed Debug APK replacement on [API 26](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46267172830/job/141361436184) and [API 35](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46267172830/job/141361436181). Both APKs used versionCode 4. Higher-versionCode and distribution-signed hardware upgrades remain release gates.
- W05 is Verified for the [API 35 portable restore](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46267172830/job/141361436181) on two independent emulators, including integrity rejection and successful reopen after reboot. Physical-device acceptance remains open.
- [Branch-push CI](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46267172830) tested the branch head with Git tree `ee72a25f681ec927324d895003ac8902f363fb9b`. The parallel pull-request workflow skipped the emulator gates. The release-readiness job was skipped in both runs.

At `287078c24d1eddfc058497921c8aa4570f1ab94b`, W04 was verified on API 35 through the synthetic historical BAK3 fixture. It authenticates a valid originating-key attachment and rejects damaged and foreign-key payloads before changing live data. The matrix now has **10 Verified, 0 Implemented, 16 Partial, 2 Missing and 4 Blocked**. Engineering verification is **10/32 (31.25%)**. Implementation coverage remains **26/32 (81.25%)**. [Android evidence](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46282917551/job/141408941155) · [Integration log](INTEGRATION-LOG.md)

W26 moved from Missing to Partial with the first paired startup and memory measurements at `d32a7c0a3ebe9751acdce1e364d8684b32f599ab`. That evidence gave **10 Verified, 0 Implemented, 17 Partial, 1 Missing and 4 Blocked**. Engineering verification is **10/32 (31.25%)** and implementation coverage is **27/32 (84.38%)**. [Performance evidence](PERFORMANCE.md)

W23 moves to Partial with the common archive transfer interface and its Android document and Google Drive adapters. Native third-party integrations and approval with actual providers remain open. That snapshot had **10 Verified, 0 Implemented, 18 Partial, 0 Missing and 4 Blocked**. Engineering verification is **10/32 (31.25%)** and implementation coverage is **28/32 (87.50%)**. [Provider status](CLOUD-PROVIDERS.md)

W06 is Verified for Android 15 emulator recovery and journal-ownership tests at `ec65b7cbad68ff415cfe31c4405ea69e60a90f22`. The fault artifact verifies ten precommit stops preserving the original records and two postcommit stops preserving the restored records. The inside-Room case includes a reboot. The matching JVM and ordinary Android tests cover corrupted staging and session-ownership validation. At that run, the matrix had **11 Verified, 0 Implemented, 17 Partial, 0 Missing and 4 Blocked**. Engineering verification was **11/32 (34.38%)**. Implementation coverage is **28/32 (87.50%)**. Wasiyyati 1.0 has separate gates in [release scope](V1_RELEASE_SCOPE.md). [Process recovery artifact](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46293561899/artifacts/15323286567) · [Ordinary Android tests](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46293561899/artifacts/15323138866)

W03 is Verified for the release reader and writer with synthetic records. The corpus uses historical writer envelopes for WASI_BAK and BAK2, a BAK3 fixture from its recorded writer, and actual BAK4 and BAK5 exports. Android verifies authentication, original-key dependencies, malformed or unsupported framing, and historical retained-document ownership. A path-only archive still depends on the original document being available. [Historical writer provenance](BACKUP-FORMAT.md) · [Historical and malformed archive tests](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46340421237/artifacts/15342137919) · [Reference independent-Keystore BAK5 restore](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46286167944/artifacts/15319594914)

The W07 emulator artifact at `e1c8f7c` records a mounted public disk distinct from application storage. The app wrote 2,228,224 bytes before the destination reached zero free blocks, preserved the original dataset, rejected the partial archive, freed space, exported again and restored the documented rows and attachments. The same lab confirms internal capacity exhaustion, cancellation between moves, actual URI revocation, provider-process death, partial provider writes, retry and reboot. The packet job verifies the fresh lab result and its recorded direct kernel probe for each candidate. R2 and R5 retain physical-device and real-provider acceptance. [W07 emulator reports](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46341605713/artifacts/15343310187) · [Fault lab method](RESTORE-FAULT-LAB.md)

The matrix now has **13 Verified, 0 Implemented, 15 Partial, 0 Missing and 4 Blocked**. Engineering verification is **13/32 (40.63%)** and implementation coverage is **28/32 (87.50%)**.
