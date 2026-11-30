# Bundled asset and dependency notices

The bundled Noto Kufi Arabic variable font matches the Google Fonts source byte for byte. SHA-256 `494f6b61469d7a02a2d63f0fc4930bb007388d8cfe551de5eb98354e100889f3`. Its upstream copyright and OFL 1.1 terms are copied into APK assets under `licenses/noto-kufi-arabic-OFL.txt`. [Upstream font and license](https://github.com/google/fonts/tree/main/ofl/notokufiarabic)

The language flag SVGs have a bundled MIT notice in `res/raw/flag_icons_license.txt`. The Erthi seal is a project asset. Maintain evidence for rights and original sources, and review embedded library notices and redistribution obligations before publishing a signed production package. Maven license declarations in the Debug SBOM are inventory evidence.

The application depends on Guava transitively. The Android runtime constraint uses `33.7.2-android` to address the reported affected version `32.1.3-android`. Verify the resolved graph and OSV result at the release candidate. [GitHub security advisory](https://github.com/advisories/GHSA-xxph-c9ww-hj94)

Run `./gradlew :app:writeDebugDependencyEvidence` to generate the CycloneDX 1.6 Debug runtime SBOM and the artifact/license inventory. CI publishes them as `debug-dependency-evidence`. The inventory marks missing POMs and declarations that may require parent-POM or upstream license review. Its SHA-256 values identify the resolved binaries and do not establish upstream authenticity. Approval of Gradle verification metadata requires independent sources for expected hashes.
