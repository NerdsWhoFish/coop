# Cooper Watch for Android

Cooper Watch is Coop’s native child client for Android 9 and later. It uses the same Coop server, child profiles, and device pairing as the iOS client. Create a child profile and pairing code in Cooper The Cop before setting up the Android app.

## Build and run

Use JDK 17 and install Android SDK Platform 36 and SDK Build-Tools 35.0.0. Set `ANDROID_HOME` to the SDK directory or open this directory in Android Studio so it can configure the SDK.

```sh
./gradlew :app:assembleDebug :app:lintDebug :app:testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open Cooper Watch, enter the same HTTPS origin you use in Cooper The Cop, and enter a one-time child pairing code. For playback, install the latest Android System WebView and Chrome updates available for the device and allow network access to YouTube’s embedded player. Apply the [device restrictions and DNS policy](../docs/DEPLOYMENT.md#4-restrict-the-child-device) as appropriate.

Build checks use the debug APK. On target Android 9 hardware, use an updated WebView and exercise pairing, playback, Shorts, fullscreen and rotation, and revocation before distributing a release.

## Approval notifications

To build with Firebase Cloud Messaging, place the Firebase Android app's `google-services.json` at `android/app/google-services.json`. Its Android package must be `fish.nerdswhofish.coop.child`, and its Firebase project must match the server's FCM project. Keep the file in the build environment. Enable FCM delivery using the [server notification settings](../docs/DEPLOYMENT.md#optional-push-notifications).

The child can see request decisions while the app is open through its foreground refresh. Closed-app notifications also require Google Play services and the device's notification permission.

## Stage a signed release

CI can build and publish just this app. Use **Cut mobile release** with platform `android`. See the [release runbook](../docs/RELEASING.md) for dispatch instructions. The `android-release` environment must allow `main` and supply `COOP_ANDROID_SIGNING` as a protected secret. It contains the original signing identity as a JSON object with `alias`, `keystoreBase64`, and `password`.

Keep the application ID and the signing certificate used by the installed app. Use a version code greater than every published build. Set the variables below in the trusted build environment, supplying the keystore and its passwords from protected storage.

| Variable | Value |
| --- | --- |
| `COOP_ANDROID_VERSION_CODE` | Monotonically increasing positive integer |
| `COOP_ANDROID_VERSION_NAME` | Version shown to the user |
| `COOP_ANDROID_KEYSTORE_FILE` | Absolute path to the release keystore |
| `COOP_ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `COOP_ANDROID_KEY_ALIAS` | Alias of the Android release key |
| `COOP_ANDROID_KEY_PASSWORD` | Release key password |

From the `android` directory, stage and verify the release.

```sh
./gradlew :app:stageRelease && (
  set -eu
  cd app/build/outputs/coop-release
  apk="$(jq -er .apkUrl latest.json)"
  "$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs "$apk"
  test "$(shasum -a 256 "$apk" | cut -d ' ' -f 1)" = "$(jq -r .sha256 latest.json)"
  test "$(wc -c < "$apk" | tr -d '[:space:]')" = "$(jq -r .size latest.json)"
)
```

Compare the reported signer fingerprint with the current signed release or the recorded release certificate for the first build. Keep the keystore available for future updates. The first signed release must be installed directly. To switch from a debug build signed with a different certificate, remove the debug build and pair the signed app again. [Android APK signature verification](https://developer.android.com/tools/apksigner).

## App updates from GitHub

Install an official build that supports GitHub update checks over the existing app once. When the app opens or returns to the foreground, it discovers stable `android-v*` releases in the Coop repository. It also checks before pairing. The phone needs access to `api.github.com`, `github.com`, and `release-assets.githubusercontent.com`. Checks are anonymous and cached for up to 15 minutes while the app is running.

An available update takes the place of the watch screen. Tap **Install update** and confirm in Android's installer. The first time, allow Cooper Watch to install apps if Android asks. The installed app must use the original release signing certificate. The installer verifies the downloaded APK's size, SHA-256, application ID, version code, and signing identity. Updating in place preserves pairing.

Use **Cut mobile release** with platform `android` to distribute a new build. Drafts and release candidates do not prompt stable updates. If update discovery is unavailable, the app opens. A faulty advertised build can be replaced by a corrected APK with a higher version code.

## Use a self-hosted update manifest

Coop operators can choose a different distribution source for both official and custom builds.

1. Upload the `cooper-watch-<versionCode>.apk` named in the manifest to the HTTPS release origin. Keep versioned APKs immutable. Verify the file's size, SHA-256, and signature after upload.
2. Publish `latest.json` in the same directory after the APK is reachable. Both URLs must serve direct HTTPS responses without redirects and be accessible without credentials. Serve the manifest with `Cache-Control: no-store`.
3. Set `updates.android_manifest_url` in TOML, `COOP_UPDATES_ANDROID_MANIFEST_URL` in the environment, or `updates.androidManifestURL` in Helm. Verify `GET /api/v1/setup` includes `androidUpdates.manifestUrl`. The configured source takes precedence over the GitHub source.
4. Open a paired device on the previous signed build, confirm it offers the update, and complete Android’s install prompt. Verify that the new build opens with the existing pairing.

The setup request propagates W3C Trace Context to Coop. GitHub update checks record their outcome under the app's `CoopUpdate` log tag.
