# Wasiyyati hardening integration log

| Tree or commit | Batch and evidence |
| --- | --- |
| `98e55c9` | Reference candidate. 110 JVM and 25 Android 15 tests. Signed Debug replacement on API 26/35 with versionCode 4, independent-emulator restore after reboot, and 191 Lint warnings. [Branch-push CI](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46267172830) |
| `043d7ef` | Reconciled W01 and W05 in the 32-row reconstruction. Original tested scope recorded in release gates. [CI](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46282101294) |
| `262fa6b` / `179b604` | New restore journal preserves original records until attachment publication. The first run caught an unavailable Android flag. The follow-up used the public flag API. Regression fixtures cover idempotent rollback and protection of unrelated files. [First run](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46282333373) · [Corrected run](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46282592237) |
| `462f2e9` / `287078c` | Authenticated BAK5 body seal, bounded export, and Android FileProvider checks for a missing source and historical BAK3 attachment behavior. W04 is verified at `287078c` with 28 Android 15 tests. W03, W06 and W07 remain Partial. [Build and Lint](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46282917551/job/141408940902) · [Android tests and screenshots](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46282917551/job/141408941155) |
| `d480c9c` / `d8e1759` | Added Debug dependency and signature evidence generation, acceptance packet and privacy draft. CI exposed compatibility issues with its XML API, addressed in the subsequent build correction. |
| `8858018` | Corrected XML API compatibility. The GitHub runner produced the CycloneDX SBOM and license inventory. [Debug dependency evidence](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46283585205/artifacts/15319291310) |
| `502f53e` | Added PIN changes with reauthentication. Android instrumentation passed. Lint required translations into the additional supported locales, supplied in the next integration batch. [Android PIN and regression tests](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46283675714/job/141411322271) |
| `e2c2793` | Added a marked-sensitive clipboard entry with best-effort expiry, tightened FileProvider scope and addressed selected Lint findings. [Triage](LINT-TRIAGE.md) |
| `5197c50` | Draft creation, update and search through the normal UI. Added localized strings for the app's supported languages and captured real Android screens. [Android evidence](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46284393953/artifacts/15319747495) |
| `d32a7c0` | First paired cold startup and PSS comparison, 30 Android 15 tests, 15 candidate screenshots and 181 Lint warnings. W26 moves to Partial. [Performance report](PERFORMANCE.md) · [Signed Debug package](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46284499521/artifacts/15319088127) |
| `4027777` / `b26a092` | Added beneficiary contact edits and independently updated local will preferences. Fixed missing required relationship constructor fields. The isolation test uses synthetic contacts. |
| `c800813` | Audio recording now saves encrypted chunks with a Room will reference and opens existing recordings from the list. Added byte verification and corrupt-playback cleanup coverage. |

The [release gates](RELEASE_GATES.md) and [acceptance packet](ACCEPTANCE.md) track external approvals and device work. Production distribution requires owner authorization.

The next W06 batch adds a branch CI fault lab with twelve process-stop checkpoints and a boot during recovery. It also recovers orphaned staging directories while protecting live sessions and leaving invalid journal records available for investigation. [Fault-lab protocol](RESTORE-FAULT-LAB.md)
