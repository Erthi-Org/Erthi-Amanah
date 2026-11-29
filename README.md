# وصيتي — Wasiyyati

<div align="center">

**وصيتك · أماناتك · شؤونك في مكان آمن**

*Your Will · Your Trusts · Your Affairs in a Safe Place*

[![Android CI](https://github.com/Erthi-Org/Erthi-Amanah/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Erthi-Org/Erthi-Amanah/actions/workflows/android-ci.yml)

</div>

---

Wasiyyati is a free, open-source Android app from ERTHI for personal wills, a password vault, documents, financial obligations and emergency contacts. It stores records locally and encrypts supported sensitive fields and attachments. Development and acceptance are tracked in [draft PR #4](https://github.com/Erthi-Org/Erthi-Amanah/pull/4).

## Features

| Module | Description |
|---|---|
| **Digital Will** | Write or record audio and video wills |
| **Finance** | Bank account references, assets, real estate, gold, business interests |
| **Debts** | Money you owe and money owed to you, with status tracking |
| **Entrusted Property** | Items belonging to others with return instructions |
| **Digital Accounts** | Email, subscriptions, online accounts |
| **Important Documents** | Encrypted file attachments |
| **Family & Beneficiaries** | Manage trusted contacts and beneficiary records |
| **Emergency Center** | One-tap dialling (Egypt: 123, 122, 180, 112) + SOS |
| **Encrypted Backup** | Device-bound and portable archives via the Android document picker. Google Drive integration requires approved OAuth setup and provider acceptance |
| **Password vault** | Categorized encrypted credentials with PIN and supported biometrics |
| **Security** | Biometric + PIN, AES-256-GCM, Android Keystore |

## Privacy Architecture

- ✅ Local storage by default, with user-initiated export and sharing
- ✅ No registration required
- ✅ No cloud servers operated by Erthi
- ✅ No analytics SDKs, no advertising
- ✅ Core record management works offline
- ✅ Encrypted cloud backup is optional — user owns the cloud storage
- ✅ Open-source, auditable code

## Security

- AES-256-GCM authenticated encryption
- Android Keystore for key management (hardware-backed where available)
- Biometric authentication + PIN fallback
- Database stored in app-private storage
- Automatic app lock
- Protected activity window for sensitive screens

## Evidence and recovery

[User guide](docs/USER-GUIDE.md) · [Requirements and verified scope](docs/FEATURE-PARITY.md) · [1.0 release scope](docs/V1_RELEASE_SCOPE.md) · [Acceptance and owner decisions](docs/ACCEPTANCE.md) · [Backup and restore formats](docs/BACKUP-FORMAT.md) · [Security](SECURITY.md) · [Privacy draft](PRIVACY.md)

## Legal Notice

The digital will stored in this application is a personal record. Its legal enforceability depends on the laws of your country and formal witnessing requirements. Consult a lawyer to confirm legal validity.

## Requirements

- Android 8.0 (API 26) or later
- Target: Android 15 (API 35)

## Build

```bash
git clone https://github.com/Erthi-Org/Erthi-Amanah.git
cd Erthi-Amanah
./gradlew assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

Production signing and distribution follow the owner-approved [release plan](RELEASE.md).

## CI / CD

GitHub Actions builds the debug APK and runs unit tests on every push and pull request. The APK artifact is downloadable from the workflow run.

Workflow: `.github/workflows/android-ci.yml`

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

This project is free and open-source. See [LICENSE](LICENSE) for details.

## Organization

GitHub: [https://github.com/Erthi-Org](https://github.com/Erthi-Org)
