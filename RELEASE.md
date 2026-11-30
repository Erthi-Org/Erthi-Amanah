# Wasiyyati 1.0 signing and distribution plan

## Internal acceptance

Download `erthi-amanah-debug` from the exact branch-push run recorded in the acceptance report. The internal package is `com.erthi.amanah.debug`. Its version name is `1.0.0-debug`. The ordinary artifact uses versionCode 4 for the historical replacement regression. The stable CI Debug certificate and private versionCode 5 upgrade fixture serve internal testing. Use synthetic records only. The normal distributed Debug APK excludes the opt-in Android fault controls.

From the extracted artifact directory, verify the package before installation.

```bash
sha256sum --check SHA256SUMS
apksigner verify --verbose --print-certs app-debug.apk
apkanalyzer manifest application-id app-debug.apk
apkanalyzer manifest version-code app-debug.apk
```

Check the certificate against the approved CI Debug fingerprint `3600e8ff78aad20c39a91f50a619cf4b5b1d77265d15328ec1c317be91ebabea`. Check `app-debug.provenance.txt` against the recorded Git commit and tree. A retained installation using another certificate or package ID requires its own authorized migration path. Do not uninstall it as an upgrade workaround.

## Production authorization

1. The owner approves the exact release candidate, privacy policy, audience and distribution channel after completing [1.0 acceptance](docs/V1_RELEASE_SCOPE.md). Keep the accepted commit, tree, audit and SBOM together.
2. Inventory any retained production-signed installations and their package ID, versionCode and signing-certificate lineage. Select a versionCode above the greatest affected distribution version and verify migration with that identity on approved devices. Escalate any missing signer or historical appDataFolder recovery problem before replacing an installation.
3. The owner designates the production signer, key custodian, secure signing environment, access and recovery procedures. Keep keys and secrets outside Git. Issue signing authorization separately from release approval. Record the certificate fingerprints for the intended APK or channel-specific app-signing agreement.
4. Build and verify the approved release artifact, including manifest, certificate, checksum, packaged licenses and independently reproducible provenance. Test installation, upgrade and portable restore with the intended packaging and signing. Record the APK and AAB identities separately if both are supplied.
5. Obtain the owner's separate distribution authorization for the approved channel and audience. Archive the signed release artifacts, checksums, test reports, privacy approval and [release notes](docs/V1_RELEASE_NOTES.md). Work with the owner on a signed higher-version recovery release if an upgrade issue appears. Preserve retained installations and backups during triage.

The current workflow supplies a debug artifact for internal testing. The main-only workflow has a separate unsigned build. Release signing, distribution and publication require the owner's authorization.

[Release gates](docs/RELEASE_GATES.md) · [Device checklist](docs/ACCEPTANCE.md)
