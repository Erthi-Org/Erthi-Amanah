# Local backup compatibility

| Magic | Keying | Behavior |
| --- | --- | --- |
| WASI_BAK | Device key | Legacy JSON archive. Recovery needs the original device key. |
| WASI_BAK2 | Passphrase-derived archive key | Legacy encrypted JSON. Fields exported under the device key can still require that original key. |
| WASI_BAK3 | Passphrase-derived archive key | Streams encrypted metadata and attachment chunks. The two authenticated flags `portableDocumentsPlaintext` and `portableWillContentPlaintext` identify content decoded from the source Keystore before passphrase encryption. |
| WASI_BAK4 | Device key | Streaming device-bound format. Copying it to a device with a different Keystore does not transfer its key. |
| WASI_BAK5 | Passphrase-derived archive key | Current portable export. It retains encrypted metadata and chunks and requires an authenticated seal over the complete serialized body. |

A portable restore encrypts wills and attachments under the destination key. Old portable archives may contain a source-key-encrypted will or attachment inside the passphrase-encrypted archive. The app requires the original key to authenticate those values. If authentication fails, it rejects the restore rather than committing an unreadable value. Open the archive on the original device and export a new copy when possible.

CI uses synthetic records. The Android 15 acceptance job rejects wrong passphrase, changed ciphertext and truncation before replacing destination records, reads the restored will and vault data, opens the restored image and checks it after reboot. Physical devices and historical format fixtures remain separate gates.

## Current portable format

BAK5 starts with the nine-byte `WASI_BAK5` magic. The body starts with the 32-byte PBKDF2 salt and has the same framing as BAK3, with authenticated metadata version 5. The last 28 bytes are a 12-byte random GCM IV and a 16-byte tag over an empty message. Its associated data is the ASCII label `WASI_BAK5 archive seal` followed by the SHA-256 digest of the body from the salt through the last chunk. The seal binds record IDs, their order, lengths and ciphertext. The body is limited to 2 GiB. The 500 MiB Drive transfer limit also applies to Drive copies. Local and Drive imports validate the tag and EOF before starting the Room restore. Earlier versions remain available through their own readers. An older app requires an update to import a BAK5 export.

The local export builds the encrypted archive in private storage before sending it to the document provider. A provider may expose an incomplete destination during transfer. The reader rejects incomplete BAK5 copies. Provider-specific atomic publication remains an acceptance item.

## Restore publication

New restores stage attachments in a session-specific directory. After the recovery journal is written, the app moves validated files to fresh names and syncs their destination directories. The Room transaction installs the restored records and clears the journal together. If publication fails before that transaction commits, the original rows and their attachment paths remain usable. Recovery checks the session identifiers, paths and expected file digests before deleting incoming files. Existing post-commit journals from older builds continue to replay.

At startup, recovery can remove abandoned staging directories with the current writer's exact session-name format. It checks the journal first and leaves currently active staging directories alone. A pending journal with invalid paths or integrity metadata remains in place for investigation. The fault lab exercises real Android process stops while holding the ordinary import path at specific boundaries. [Lab and acceptance scope](RESTORE-FAULT-LAB.md)

The BAK4 reader verifies the metadata version and authenticates document envelopes before publishing paths. The legacy BAK and BAK2 JSON readers require an embedded file when the writer declared one. Historical plaintext document bytes are imported into encrypted storage. A document identified as a device-encrypted envelope must authenticate with the current device key. BAK4 does not carry the complete archive seal introduced in BAK5. Historical media and fixture coverage are tracked separately. The JSON regression fixtures reproduce the envelope and document fields of the writer at `ed4a745`.

Historical BAK2 writers stored some Keystore-encrypted fields directly inside the passphrase-encrypted JSON. The 1.0 reader authenticates these marked fields with the originating key before re-encrypting them. It rolls back the restore if that key is unavailable or the field is damaged. BAK4 validates historical single-block and chunked audio/video envelopes before Room can reference them. Those modes authenticate their ciphertext blocks, while complete-body authentication remains specific to BAK5.

The path-only JSON writer at `d172d0e` stored a document path without its bytes. Restoration of such a record depends on the original installation and the surviving file. The reader limits the path to the app's document directory, stages a fresh bounded copy and verifies the original envelope or encrypts historical plaintext before publishing the new path. A missing or damaged referenced file prevents replacement. The format carries no hash of a path-only file, so it cannot prove that the retained bytes match those present at backup time.

Current BAK4 and BAK5 writers preserve record creation and last-update timestamps. Older archives without these optional fields remain readable and use the restoration time for the missing value. The fault lab compares known timestamps and the local beneficiary preference alongside record contents and attachment bytes.
