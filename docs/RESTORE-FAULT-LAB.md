# Android restore fault lab

The branch-push CI job builds an isolated Debug and instrumentation pair using `-PrestoreFaultLab=true`. The ordinary APK keeps the observer disabled. The isolated emulator starts with no installation of the target package, and CI uploads reports only.

For each checkpoint the host uses a portable archive created by the app's exporter through FileProvider. It seeds two distinct synthetic datasets with a will, a vault item, a beneficiary and two encrypted documents. Instrumentation durably records the target PID and waits at the boundary. The host confirms that PID, runs Android's `am force-stop`, checks that the PID went away, and starts a new instrumented process. The in-transaction case also reboots Android before verification.

| Checkpoints | Expected verified dataset |
| --- | --- |
| Archive read, attachment decryption, attachment staging, before journal | Original rows and intact original document bytes |
| After journal, before the first move, between two moves, after all moves | Original dataset. Worker rolls back only the journal-owned publications |
| Before Room transaction, inside Room transaction after table writes begin | Original dataset. Room and the worker settle the SQLite and file state |
| After Room commit, on entry to staging cleanup | Restored dataset. Both final attachment paths are owned by the restored rows |

Verification decrypts and compares the will, vault item, beneficiary, and both attachments. It also checks the journal, the abandoned staging namespace, the count and ownership of published attachments, and a sentinel in an unrelated directory. CI keeps the per-phase records, tested tree, APK checksum, emulator fingerprint and test output.

Process stops demonstrate app recovery on the recorded emulator. W06 also requires journal-corruption and ownership evidence. W07 has a separate scope covering an actual revoked grant, local and destination capacity, user cancellation, remote write interruption and retry. See [release gates](RELEASE_GATES.md).


## Document-provider boundary

The instrumentation APK installs a separate DocumentsProvider under its own Android UID. Its shell-controlled test receiver grants and revokes a real document URI. The app checks that Android denies a reopened descriptor after revocation, that live rows remain intact, and that restoring the same still-present file succeeds after a fresh grant.

A separate writable document uses a proxy file descriptor to persist the first 64 bytes and return an I/O error. The app must report failure, remove its private export temporary file and preserve the complete source archive and live data. This provider fault exercises the Android I/O boundary. For provider disconnection, a separate paused document supplies part of the actual archive through an Android pipe. The host identifies and stops only the provider process, then verifies the target app rejected the incomplete stream and retained its original data. Actual filesystem exhaustion and cancellation use separate lab cases.

At `db234cf`, the first two provider cases passed, and the provider death also stopped the app because its stream held a stable Android provider reference. The document adapter now uses the platform's unstable client for content URIs so it can handle that failure in the normal error path. The follow-up lab verifies disconnection, actual revoke within the running app, and retry. [Initial provider evidence](https://github.com/Erthi-Org/Erthi-Amanah/actions/runs/46297128553/artifacts/15323799486)

## Internal capacity

The lab uses a bounded Android userdata image and allocates at most 6 GiB after checking host disk headroom inside the disposable app's private storage. An Android filesystem call must return `ENOSPC` before the restore is attempted. A real portable archive contains two five-MiB source documents. The app must reject the import when there is insufficient staging space, preserve both original attachments and all original rows, and successfully retry the same archive after releasing the allocation. The lab removes the allocation even when a check fails. Repeat the capacity and cancellation cases on approved devices and actual providers.


The local restore screen offers cancellation until the Room commit boundary. The lab invokes that action between the first and second file moves. It checks that the old dataset and both documents survive, that journal-owned incoming files disappear, and that retry succeeds. Once commit starts, the UI removes cancellation and waits for the committed result. A provider read already blocked in Android can delay acknowledgement until control returns to the app.

## Independent destination capacity

The disposable Android lab mounts a new 512 MiB virtual public disk through Android's storage service. The separate test provider opens a real descriptor on the removable filesystem, then forwards SAF proxy writes to the kernel with `pwrite`. Android's external-storage UID isolation keeps the native descriptor in the provider process. The test identifies that device separately from internal staging, consumes all but approximately 2 MiB of removable capacity, then exports a larger real BAK5 archive over the granted document URI. It requires a partially written archive and zero available blocks on that filesystem. Before releasing space, the test runs a native positional write on the same full device and checks the kernel errno `ENOSPC`. The app still has free internal space. The test removes the allocation, rejects the partial archive without replacing live rows, then exports again and restores the verified records and attachment bytes. The job removes only the disk it created. This is a local Android/SAF lab boundary. Approved devices and real providers have separate acceptance.
