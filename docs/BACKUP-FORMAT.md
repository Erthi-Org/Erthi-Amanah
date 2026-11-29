# Local backup compatibility

| Magic | Keying | Behavior |
| --- | --- | --- |
| WASI_BAK | Device key | Legacy JSON archive. Recovery needs the original device key. |
| WASI_BAK2 | Passphrase-derived archive key | Legacy encrypted JSON. Fields exported under the device key can still require that original key. |
| WASI_BAK3 | Passphrase-derived archive key | Streams encrypted metadata and attachment chunks. The two authenticated flags `portableDocumentsPlaintext` and `portableWillContentPlaintext` identify content decoded from the source Keystore before passphrase encryption. |
| WASI_BAK4 | Device key | Streaming device-bound format. Copying it to a device with a different Keystore does not transfer its key. |

A portable restore encrypts wills and attachments under the destination key. Old portable archives may contain a source-key-encrypted will or attachment inside the passphrase-encrypted archive. The app requires the original key to authenticate those values. If authentication fails, it rejects the restore rather than committing an unreadable value. Open the archive on the original device and export a new copy when possible.

CI uses synthetic records. The Android 15 acceptance job rejects wrong passphrase, changed ciphertext and truncation before replacing destination records, reads the restored will and vault data, opens the restored image and checks it after reboot. Physical devices and historical format fixtures remain separate gates.
