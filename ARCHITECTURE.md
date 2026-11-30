# Architecture — Wasiyyati

## Overview

Erthi Amanah follows **Clean Architecture** with **MVVM** presentation layer, implemented with modern Android libraries.

```
app/src/main/java/com/erthi/amanah/
├── ErthiAmanaApplication.kt       # Hilt application class
├── MainActivity.kt                # Single-activity entry point
├── data/
│   ├── db/                        # Room database, entities, DAOs
│   ├── security/                  # CryptoManager, AuthManager
│   ├── worker/                    # WorkManager background tasks
│   └── di/                        # Hilt modules
├── ui/
│   ├── theme/                     # Color, Typography, Shape, Theme
│   ├── navigation/                # NavGraph, Screen sealed class
│   ├── components/                # Reusable Compose components
│   ├── screens/                   # One package per screen
│   └── viewmodel/                 # Shared ViewModels
└── util/                          # Extensions and constants
```

## Data Flow

```
UI (Compose) → ViewModel → Repository → DAO → Room DB (app-private, sensitive fields encrypted)
                        ↓
                    CryptoManager (Android Keystore AES-256-GCM)
```

## Security Architecture

### Local Storage

- Room database in app-private directory (`/data/data/com.erthi.amanah/databases/`)
- Sensitive string fields encrypted at the application level before writing
- `CryptoManager` uses Android Keystore with AES-256-GCM
- No cloud uploads by default

### Authentication

- `AuthManager` stores a salted PBKDF2-HMAC-SHA256 verifier in app-private DataStore and migrates the historical verifier after PIN authentication
- Biometric authentication via `BiometricPrompt`
- PIN fallback
- App locks on background → `AuthState.Locked`

### Backup

- Portable archives use a separate passphrase-derived key. Device-bound archives rely on the original Android Keystore key
- Android document providers receive an encrypted file selected by the user. Google Drive uses the app-data scope when OAuth is configured
- ERTHI operates no key custody servers
- See [security architecture](SECURITY.md) and [backup formats](docs/BACKUP-FORMAT.md)

## Key Libraries

| Library | Purpose |
|---|---|
| Jetpack Compose | Declarative UI |
| Material 3 | Design system |
| Room | Local SQLite ORM |
| Hilt | Dependency injection |
| DataStore | App-private preferences |
| BiometricPrompt | Biometric auth |
| WorkManager | Background tasks |
| Navigation Compose | Screen navigation |
| Kotlin Coroutines + Flow | Async data streams |
