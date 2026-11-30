# وصيتي — Wasiyyati acceptance packet

## الملخص التنفيذي | Executive summary

وصيتي تطبيق Android محلي من مبادرة ERTHI لإدارة الوصايا والمرفقات والخزنة. مسودة PR #4 مخصصة للقبول الهندسي باستخدام بيانات اصطناعية. تُقاس جاهزية 1.0 وفق [نطاق الإصدار](V1_RELEASE_SCOPE.md). التحقق الهندسي الحالي 13/32 (40.63%) والتغطية 28/32 (87.50%). يعرض سجل التكامل والمصفوفة نتائج الدفعات اللاحقة حسب الـSHA. [المصفوفة](FEATURE-PARITY.md) · [مسودة طلب الدمج](https://github.com/Erthi-Org/Erthi-Amanah/pull/4)

Wasiyyati stores wills, attachments and vault entries locally by default. The verified baseline passed signed Debug APK replacement at versionCode 4 on API 26 and 35, and portable restore with a second API 35 emulator and reopen after reboot. Separate evidence is required for hardware, accessibility, independent review, and production authorization. [Baseline CI](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46267172830) · [Release gates](RELEASE_GATES.md)

| Evidence dimension | Status and scope |
| --- | --- |
| Code complete | Tracked per requirement and commit in the matrix |
| Engineering verified | 13/32 including historical archive compatibility (W03), Android 15 process recovery (W06), and separate destination-capacity and provider faults (W07). Each result applies to its recorded tree |
| Cryptography verified | W08 primitive and regression scope. Hardware key assurance remains open |
| Data recovery verified | W05 emulator scope, including independent Keystores and reboot after restore |
| Independent security / physical devices / accessibility | External acceptance pending |
| Legal / religious | Posthumous disclosure approvals pending |
| Release candidate / production / distribution | Owner gates pending |

## نموذج التهديد | Threat model

| Scenario | Current control and remaining evidence |
| --- | --- |
| Lost, stolen or shared device | Screen lock, local PIN retry limits, application lifecycle lock, app-private storage and vault session key. Test unattended foreground access, reboot, key invalidation and managed-profile isolation |
| Compromised device or process | Retain minimum permissions, exclude app data from managed Android backups and restrict URI sharing. OS or process compromise may expose data available to that process |
| Stolen portable backup | AES-256-GCM and PBKDF2-HMAC-SHA256 with a random salt. Passphrase quality and custody remain material to offline guessing risk |
| Wrong key, modified file, malicious archive or partial provider write | Parsing bounds, path checks, authenticated metadata and BAK5 complete-body seal. Device-bound legacy attachments require the original key. Exercise old versions and loss of provider access |
| Process death, storage exhaustion or reboot during restore | Fresh attachment names, directory sync and Room journal. Exercise on-disk recovery and compare database rows and attachment digests before and after failure |
| Recents, screen recording, screenshots, clipboard and logs | Protected activity window. Confirm on multiple Android versions and external display. Review explicit exports, clipboard access and diagnostics with synthetic canaries |
| Unauthorized beneficiary or altered disclosure request | Keep production disclosure disabled. Require explicit scoped grants, verified identity, review and a hold for disputes. Exercise a synthetic authorization workflow before any integration |

The application's present algorithms, key relationships and gaps are recorded in the security and backup documents. [Security architecture](../SECURITY.md) · [Encryption and backup format](BACKUP-FORMAT.md)

## قبول الأجهزة الفعلية | Physical-device acceptance

1. Use two organization-approved devices with different Android versions and biometric implementations. Record OS patch, package ID, version code, signing certificate, candidate Git tree, device labels and synthetic dataset digest.
2. Upgrade a retained installation in place. Verify wills, vault, attachments, beneficiaries, settings, PIN and decryption after relaunch and reboot. Exercise the Room fixture routes 1→2, 1→3 and 2→3 separately. Record certificate continuity and whether the version code increased.
3. Export a portable archive on A. Import on B with an independent Keystore. Verify will text, vault entries and fixture hashes after reboot. Confirm that wrong passphrase, modified footer, truncation and unavailable old keys leave the destination canaries intact.
4. Use Android's document picker with each approved provider. Cancel, revoke the URI grant, cut the provider connection and fill internal and destination storage independently. Terminate the process while reading, after journaling, between attachment moves, during the transaction, and after commit. Reboot and compare rows and attached bytes with the expected fixture state.
5. Enroll a strong biometric, exercise cancellation, lockout and PIN fallback, then change enrollment and device credentials. Record hardware-backed Keystore properties when observable. Verify that unavailable keys fail safely and that usable portable backups remain recoverable.
6. Exercise TalkBack, Switch Access, keyboard navigation, 200% text, contrast and RTL/LTR. Use artificial secrets to test hidden password semantics. Capture the paired startup, frame, memory and backup timing baseline on the same devices. For Work Profile, test installation, pause/resume, isolation and profile deletion on a disposable profile.

معيار القبول هو تطابق السجلات وبصمات المرفقات بعد كل انتقال، وتوثيق الرسائل وإصدار Android والـSHA. فقدان ملف العمل قد يزيل بيانات التطبيق ومفاتيحه داخل ذلك الملف الشخصي.

## قرارات المالك | Owner decisions

| Decision and options | Risk | Engineering recommendation and evidence | Requirements |
| --- | --- | --- | --- |
| Approve a targeted device matrix or commission a managed device lab | Emulator behavior may differ from OEM storage and Keystore behavior | Use two approved devices and repeat critical cases on oldest supported and current versions. Record separate hardware sign-off | W01, W05, W06, W07, W09, W11, W12, W14 |
| Select Drive test account and certify individual providers, or support document-picker export only | Consent, scope, online revocation and quota behavior vary by provider | Accept direct Google Drive only after account/OAuth, revoke, quota and retry tests. Validate OneDrive, Dropbox and Proton as Android document providers where supported. Record provider version and limitations | W22, W23 |
| Approve the privacy wording or request jurisdiction-specific revisions | Provider and external sharing behavior can affect disclosure duties | Review user-initiated transmission, local deletion, key loss and profile removal with privacy owner. [Draft privacy policy](../PRIVACY.md) | W27, W32 |
| Approve asset provenance and independent security review, or limit distribution to internal Debug use | Unresolved redistribution rights or cryptographic/lifecycle gaps | Review original design assets and bundled licenses. Give a reviewer the specific commit, SBOM, format specification, migration tests and open risk register | W24, W27, W30, W31 |
| Keep posthumous access disabled, approve a synthetic review pilot, or design a regulated pathway | Irreversible disclosure, fraud, disputed identity and jurisdiction-specific requirements | Keep production disabled. Obtain independent legal, religious, identity and security approval before designing any live key custody or disclosure | W19, W20, W32 |
| Approve signing policy and internal pilot, or authorize a specific public channel after acceptance | Signer loss, unsafe update, unauthorized publication | Approve signing custody, verify prior certificate and higher versionCode upgrade, require independent and hardware reports, confirm distribution scope before publication | W01, W29, W32 |

## تفويض المستفيد | Proposed beneficiary and posthumous workflow

Keep grants scoped to explicit records and recipients. Support create, review, revoke and audit events with minimum necessary identifiers. A synthetic workflow can demonstrate request → identity and evidence review → hold, reject or approve → separately authorized release. Recheck revocation immediately before release. Access to the vault as a whole requires a distinct design and approval.

A production design needs a jurisdiction-specific definition of legal authority and death documentation, independent verification, dual human review, fraud checks, contest and appeal procedures, durable revocation, emergency stop and auditable access. Jurisdiction and religious review must cover the formal requirements for wills, witnesses, beneficiaries, disputes and eligible disclosures. Inactivity has no evidentiary role. Owner and reviewer must approve any key custody, retrieval and recovery policy. W20 remains Blocked.

| Synthetic case | Inputs and decision | Expected audit facts |
| --- | --- | --- |
| Approve for review | Subject S-01, recipient R-01, record W-01, independent reviewers A and B agree | Request, evidence reference, two reviewer decisions and explicit scope. Keep release pending separate authorization |
| Reject | Recipient R-02 requests W-01 with mismatched identity or unverifiable evidence | Request and rejection reason code. No scope granted |
| Hold | A competing request or dispute appears for W-01 | Create dispute hold, stop any release step and record the assigned reviewer |
| Revoke | Owner revokes R-01 before release | Record time and scope of revocation. A replayed approval remains ineligible |

تقتصر التجربة على هويات وسجلات اصطناعية. تعتمد الإتاحة الفعلية على التحقق من الهوية والوفاة، والمراجعة البشرية، وفحص الإلغاء والنزاعات، واعتماد الضوابط القانونية والشرعية والأمنية في النطاق القضائي المعني.

## Independent review and signing handoff

- Map evidence to OWASP MASVS storage, cryptography, authentication, platform, network, code and privacy. Review encryption key separation, GCM parameters and backup compatibility, data retained on failed restore, URI lifetime, protected UI and sensitive semantics.
- Reproduce Android and JVM test reports at the supplied tree. Review unresolved lint findings, runtime dependency and license inventories, advisories and Gradle verification inputs. Compare APK signature, package, versionCode and SHA-256.
- Record reviewer identity, scope, findings and retest results. Record accepted residual risks and input from physical-device, accessibility, privacy, legal and religious reviewers.
- After approval, use the authorized release signing process and verify both APK and AAB outputs. Archive release notes, checksum, SBOM, migration, performance, accessibility and security reports. Obtain explicit publication authorization for the proposed channel.

[Testing](../TESTING.md) · [Licenses](LICENSE-COMPLIANCE.md) · [Cloud providers](CLOUD-PROVIDERS.md)

## Wasiyyati 1.0 physical journey worksheet

Use two approved devices labeled A and B. Record the model, Android version, security patch, profile, biometric configuration, package ID, versionCode, Git commit and tree, APK SHA-256 and signing-certificate fingerprint for each installation. Use only synthetic fixtures. The same journey continues across both devices and the retained installation. Leave a step pending when its required device, account, provider or authorization is unavailable.

| Sequence | Actions and required observations | Result and evidence |
| --- | --- | --- |
| 1–3 | Install on A. Create a PIN and enroll an available strong biometric. Record cancellation, changed enrollment, Android Keystore invalidation, PIN fallback, failed attempts and session lock. | Pending physical test |
| 4–10 | Create a text will, record audio and video with actual permissions, add an image/document, a beneficiary with a local preference, and a vault record. Test search and previews. Change orientation, interrupt recording and test local file replacement. | Pending physical test |
| 11–14 | Background, screen off, expire the session, and reopen. Confirm protected windows, Recents, recording/screenshot behavior, clipboard expiry and preservation of a newer clip. Recheck all fixture records and make BAK5 with a synthetic passphrase. | Pending physical test |
| 15–21 | Import on B with an independent Keystore. Reject a wrong passphrase and altered/truncated bytes, then cancel during staging. Use a real provider for cancelled access, revoked grants, disconnection and independent destination exhaustion. Restart, retry and compare decoded rows and attachment hashes after reboot. | Pending physical test |
| 22–24 | Upgrade a retained signed installation on A. Verify signer lineage, higher versionCode, records, preferences and keys after reboot. Delete the synthetic records and verify that referenced and shared attachments follow the documented deletion policy. | Pending physical test |
| Language and access | Test Arabic RTL and English LTR under both Android light/dark settings, increased font size, contrast, touch targets, keyboard, TalkBack, Switch Access and spoken password behavior. Check lock and isolation on a disposable Work Profile where applicable. | Pending accessibility review |
| Timings and faults | On each approved device record cold startup, PSS, search, document opening, media playback, backup and restore durations plus any crash or ANR. Use the same installation and synthetic workload for comparisons. | Pending performance review |

Record a reviewer and owner decision separately. Emulator suites cover documented portions of this route and remain separate from the integrated device journey.

The two-emulator BAK5 upgrade fixture now includes synthetic encrypted audio and video payloads. After import and after reboot, the actual playback decryption paths must return the original bytes. This verifies archive/media interoperability. Recording, decoding real recordings on hardware, and interruption with an active microphone or camera remain steps in the physical journey.
