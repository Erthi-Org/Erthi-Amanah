# Debug Lint triage

Scope is the Android Lint HTML report at `287078c`. The report header shows 191 warnings and zero errors. The issue table displays the per-check occurrence counts below. They sum to 193. Use the header as the published warning total and the table for per-check follow-up. [Lint artifact](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46282917551/artifacts/15318049760)

| Category | Detector occurrences | Disposition |
| --- | --- | --- |
| Correctness and privacy | QueryPermissionsNeeded 3 | Launch explicit user-initiated SMS and email intents directly and handle a missing handler. Package enumeration is unnecessary |
| Recovery and performance | ApplySharedPref 1 | Recovery worker writes the failure marker synchronously on its I/O dispatcher before returning failure. Room retains the journal as the recovery source |
| Security and maintainability | GradleDependency 90, AndroidGradlePluginVersion 3 | Review actual resolved runtime coordinates and advisories. Prioritize supported security updates and validate each toolchain change before landing |
| Compatibility | OldTargetApi 1, UnusedAttribute 2, ObsoleteSdkInt 1 | Keep upgrade scope pinned while validating the newer target's behavior changes, manifest attributes and icon packaging |
| Accessibility and content | Typos 13 | Review translated and intentional brand terms in context with Arabic/English reviewers. Human accessibility acceptance remains open |
| Performance | AutoboxingStateCreation 2, KaptUsageInsteadOfKsp 1, IconLocation 1 | Use primitive Compose recording state. Validate KSP migration and launcher asset density separately |
| Maintainability and informational | UnusedResources 74, UseTomlInstead 1 | Confirm dynamic and locale usage before pruning resources. Put the unchanged test JSON dependency into the existing version catalog |

The broader review includes app-private storage, FileProvider paths, screen protection, dependency verification and human accessibility checks. The provider's allowed path is scoped to its export directory. The app's document picker remains the normal export path.
