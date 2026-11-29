# Android performance baseline

The Android 15 CI evidence job measures two APKs in the same disposable Pixel 6–profile emulator when the historical artifact remains available. Both runs stop at the welcome screen with no personal records. The historical APK is tied to its pinned commit and the candidate to the run's checked-out commit. Both reports include artifact size and SHA-256, Android API and fingerprint, and emulator memory size.

The command logs record three process-cold `am start -W` samples after a cache-warming launch and three foreground resume samples. A resume includes whether the PID stayed the same. `dumpsys meminfo` is collected two seconds after each cold launch. Compare median cold `TotalTime` and median `TOTAL PSS` for that run. Record the Activity Manager state for resume events. A foreground resume measures a live-process transition. Warm Activity recreation needs a separate scenario.

Find these logs under `build/visual-evidence/performance` in the Android 15 artifact. Compare paired captures from the same runner. The APK used for this job uses the disposable emulator test signing configuration, and the distribution-proof Debug APK is published by the build job.

## First paired run

| API 35 welcome screen | Baseline `fc7963c` | Candidate `d32a7c0` |
| --- | ---: | ---: |
| Process-cold TotalTime samples (ms) | 4,255 / 6,366 / 4,905 | 1,564 / 2,199 / 2,410 |
| Median TotalTime (ms) | 4,905 | 2,199 |
| Median total PSS (KiB) | 117,784 | 121,488 |
| Same-process foreground resumes | 3/3 | 3/3 |
| APK size (bytes) | 27,537,419 | 27,945,800 |

The same Android 15 runner recorded both sets. The three cold-start samples vary enough that they should not be used to attribute the timing difference to a particular change. [Run artifact](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46284499521/artifacts/15319693134)

Further acceptance needs physical low-memory devices, warm Activity recreation, frame timing, CPU, battery, Room/encryption latency, large fixture search/backup/restore, attachment loading, ANR checks and long sessions. A simulated emulator cannot establish battery or hardware performance. W26 remains Partial until the defined benchmark scope has evidence.
