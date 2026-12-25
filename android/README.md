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

## Publish and configure updates

1. Upload the `cooper-watch-<versionCode>.apk` named in the manifest to the HTTPS release origin. Keep versioned APKs immutable. Verify the uploaded file's size, SHA-256 and signature.
2. Replace `latest.json` only after the APK is reachable. Keep it in the same directory as the APK, which the generated manifest references by relative name. Both URLs must serve direct HTTPS responses without redirects and be reachable from the child's device without credentials. Serve the manifest with `Cache-Control: no-store`.
3. Point Coop at the manifest URL using `updates.android_manifest_url` in TOML, `COOP_UPDATES_ANDROID_MANIFEST_URL` in the environment, or `updates.androidManifestURL` in Helm. Verify the public `GET /api/v1/setup` response includes the configured URL as `androidUpdates.manifestUrl`. The Android manifest can be advertised alongside iOS Fledge updates.
4. Open a paired device on the previous signed build, foreground the app, and confirm it offers the update. Approve Android's system install prompt and verify the new build still has the pairing. On a fresh install of the previous build, enter the Coop server and verify that the update is offered before pairing.

Cooper Watch checks at launch, on foreground entry, and during pairing. A valid higher release requires an update. Missing or invalid metadata allows the installed app to open. The installer checks the APK's size, SHA-256, application ID, version code and signing identity before asking Android to install it. A parent may need to allow Cooper Watch to install apps in Android settings. Publish a corrected APK with a higher version code if an advertised build is faulty.

API requests propagate W3C Trace Context to Coop. Server traces and the existing native diagnostics configuration can help verify the pair and restore steps.
