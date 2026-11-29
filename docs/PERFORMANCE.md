# Android performance baseline

The Android 15 CI evidence job measures two APKs in the same disposable Pixel 6–profile emulator when the historical artifact remains available. Both runs stop at the welcome screen with no personal records. The historical APK is tied to its pinned commit and the candidate to the run's checked-out commit. Both reports include artifact size and SHA-256, Android API and fingerprint, and emulator memory size.

The command logs record three process-cold `am start -W` samples after a cache-warming launch and three foreground resume samples. A resume includes whether the PID stayed the same. `dumpsys meminfo` is collected two seconds after each cold launch. Compare median cold `TotalTime` and median `TOTAL PSS` for that run. Record the Activity Manager state for resume events. A foreground resume measures a live-process transition. Warm Activity recreation needs a separate scenario.

Find these logs under `build/visual-evidence/performance` in the Android 15 artifact. Compare paired captures from the same runner. The APK used for this job uses the disposable emulator test signing configuration, and the distribution-proof Debug APK is published by the build job.

Further acceptance needs physical low-memory devices, warm Activity recreation, frame timing, CPU, battery, Room/encryption latency, large fixture search/backup/restore, attachment loading, ANR checks and long sessions. A simulated emulator cannot establish battery or hardware performance. W26 remains open until the defined benchmark scope has evidence.
