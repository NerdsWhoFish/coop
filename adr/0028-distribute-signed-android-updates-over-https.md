# Distribute signed Android updates over HTTPS

- Status: proposed
- Date: 2026-12-24

## Context and problem statement

Cooper Watch for Android needs a release and required-update path that preserves pairing on Android 9 and newer.
Families already enter one Coop server address. The current Fledge integration publishes iOS archives and advertises their iOS installation metadata.
Android sideloads an APK and requires the signing identity to match when updating an installed app.

## Decision drivers

- Preserve local data and the ability to install a first release on Android 9.
- Reuse the configured Coop address and its public setup endpoint.
- Make a new build installable before advertising it as required.
- Keep signing keys on the trusted build system and release storage outside Coop.
- Keep the app available if update metadata becomes unreachable.

## Considered options

### Use an app store or managed device fleet

- Good, because the distribution service can handle release discovery and staged rollouts.
- Bad, because the initial sideloaded distribution would depend on store publishing or device management.

### Add Android support to the existing Fledge integration

- Good, because operators could use one distribution service for both platforms.
- Bad, because Coop's existing Fledge contract is tied to iOS archives and installation. Android package hosting, validation and clients would need a separate contract before shipping.

### Add an Android release manifest and APK storage to Coop

- Good, because a household could serve releases from the same application origin.
- Bad, because serving large binaries would bring release storage and publication permissions back into Coop.

### Advertise a signed APK manifest hosted on an HTTPS release origin

- Good, because a standard HTTPS artifact host can serve immutable packages and the current manifest.
- Bad, because the release operator has to protect both publishing access and the persistent Android signing key.

## Decision outcome

Stage the signed APK and its manifest in one Gradle task. Keep the application ID and signing key stable, increase `versionCode` with each published build, and publish the versioned APK before replacing `latest.json` on the same HTTPS origin.
Coop includes the configured manifest URL in `/api/v1/setup` alongside the existing iOS update source when both are configured.

The Android client checks on launch, on foreground entry and before completing pairing. A valid manifest with a higher build gates entry to the normal app. If metadata is unavailable or invalid, the check allows the installed app to open.
The installer verifies size, SHA-256, application ID, target build and the installed app's signing certificates before passing the package to Android for user confirmation.

See the [Android release runbook](../android/README.md#stage-a-signed-release).

## Consequences

- A signed in-place update preserves pairing. An install with a different signing identity requires a fresh install and pairing.
- A faulty advertised build needs a corrected release with a higher version code for devices that already installed it.
- The required-update screen covers a valid higher release even when its APK is momentarily unreachable. Publication order and availability checks matter.
- The first update-aware Android build must be installed directly before the app can enforce subsequent updates.
- Operators can enable Android release checks independently of the iOS Fledge integration.
