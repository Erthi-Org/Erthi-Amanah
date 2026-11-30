# Wasiyyati security architecture

Wasiyyati stores Room tables in the Android app sandbox. Sensitive fields are encrypted before storage, while some labels, timestamps and file metadata remain visible in the local database. Attachment ciphertext lives in app-private storage. Android's backup rules exclude app data. The application applies `FLAG_SECURE` to the activity window and clears its unlocked vault session on backgrounding or screen-off, with a time-limited exception for the Android document picker.

## Keys and authentication

| Purpose | Current design |
| --- | --- |
| Will fields and attachments | AES-256-GCM under Android Keystore alias `erthi_vault_key`. These paths still share that alias. GCM uses 12-byte IVs and 128-bit tags. Hardware backing depends on the device |
| Vault items | Random 256-bit AES session key protects migrated vault fields. The PIN envelope is bound to both a PIN-derived key and the device key. Legacy fields may use the device key until migration |
| Biometric vault unlock | A Keystore RSA-OAEP private-key operation gated by strong biometric authentication is passed through Android BiometricPrompt. A PIN can unlock the vault when the biometric path is unavailable and the PIN envelope remains usable |
| PIN verifier | PBKDF2-HMAC-SHA256 with a per-PIN random salt and 310,000 iterations. The legacy salted SHA-256 verifier is migrated after successful verification. Retry timing uses elapsed time and a boot marker |
| Portable backup | An independently salted PBKDF2-HMAC-SHA256 derivation at 310,000 iterations yields the AES-256-GCM archive key. New BAK5 exports authenticate the complete serialized archive. Local device-bound historical formats require their original key |

Cryptographic primitive tests, synthetic restore, and emulator Keystore evidence apply to their recorded commits. Physical key invalidation, hardware backing, separate will and attachment keys, and an independent assessment remain open. A valid portable archive and passphrase are the recovery route when a device key is unavailable. The design assumes Android can enforce process isolation and Keystore policy.

[Threat model and review scope](docs/ACCEPTANCE.md) · [Backup formats](docs/BACKUP-FORMAT.md) · [Privacy draft](PRIVACY.md)

Report a vulnerability through GitHub's security reporting controls where available, or contact ERTHI privately. Include the affected version and synthetic evidence. [Project](https://github.com/Erthi-Org/Erthi-Amanah)

PIN attempts for unlock, PIN change and protected will preferences share one persisted rate-limit transaction. The foreground vault locks after five minutes without user interaction, using Android elapsed time. Background and screen-off lock paths still apply. The disposable Android lab moves wall time in both directions, starts a new process and reboots to exercise persistence.
