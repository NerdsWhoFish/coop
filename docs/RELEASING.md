# Releasing Coop

The server, Android app, and iOS apps can be released independently from `main`.

| Changes to ship | GitHub Actions workflow | Output |
| --- | --- | --- |
| Backend, browser app, or Helm chart | **Cut server release** | `v*` tag, Go archives, OCI image, and Helm chart |
| Cooper Watch for Android | **Cut mobile release**, platform `android` | Signed APK and checksum manifest on an `android-v*` GitHub release |
| Cooper The Cop or Cooper Watch for iOS | **Cut mobile release**, platform `ios` | Both signed iOS apps in Fledge and an `ios-v*` source tag |

Dispatch the workflow from `main` with **Dry run** enabled to build and verify signatures without publishing. Disable **Dry run** to publish. Use both relevant workflows for a coordinated server and app change. Deploy the server first if the client requires a new API.

The server workflow uses Quill to select the next version and stamp the chart. Use the immutable image digest from the release for deployment. The mobile workflow takes an explicit version and converts it to an increasing native build number for the selected platform. For an iOS run interrupted after publishing the first app, re-run the same workflow run. It verifies the reserved tag and checks which app still needs uploading.

To release just the Android app:

```console
gh workflow run cut-mobile-release.yml --ref main \
  -f platform=android -f version=v1.9.2 -f dry-run=false
```

Select `platform=ios` with the same command to release the iOS apps. Append `-rc.1` to a mobile version to produce a release candidate. Official Android builds with GitHub update support discover published stable Android releases automatically. Older builds can install the APK from GitHub with a browser. See the [Android update instructions](../android/README.md#app-updates-from-github).

## Verify a release

Download the release assets and verify their checksums:

```console
sha256sum --check SHA256SUMS
```

Verify the GitHub provenance attestation:

```console
gh attestation verify coop_0.1.0_linux_arm64.tar.gz --repo NerdsWhoFish/coop
```

Verify the container signature with the release workflow identity:

```console
cosign verify \
  --certificate-identity 'https://github.com/NerdsWhoFish/coop/.github/workflows/cut-release.yml@refs/heads/main' \
  --certificate-oidc-issuer https://token.actions.githubusercontent.com \
  ghcr.io/nerdswhofish/coop@sha256:REPLACE_ME
```

The OCI image also carries BuildKit provenance and an SBOM as registry referrers.

## Rollback boundary

The server applies forward database migrations before listening.
Do not roll the binary back across a migration until the release notes confirm that the older binary accepts the newer schema or the database has been restored from the matching backup.
