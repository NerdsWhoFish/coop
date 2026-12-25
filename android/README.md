# Cooper Watch for Android

Cooper Watch is Coop’s native child client for Android 9 and later. It uses the same Coop server, child profiles, and device pairing as the iOS client. Create a child profile and pairing code in Cooper The Cop before setting up the Android app.

## Build and run

Use JDK 17 and install Android SDK Platform 36 and SDK Build-Tools 35.0.0. Set `ANDROID_HOME` to the SDK directory or open this directory in Android Studio so it can configure the SDK.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open Cooper Watch, enter the same HTTPS origin you use in Cooper The Cop, and enter a one-time child pairing code. For playback, install the latest Android System WebView and Chrome updates available for the device and allow network access to YouTube’s embedded player. Apply the [device restrictions and DNS policy](../docs/DEPLOYMENT.md#4-restrict-the-child-device) as appropriate.

## Development build

The debug APK is for development and device testing. Verify pairing, regular playback, Shorts, fullscreen and rotation, and revocation on the target Android 9 device before relying on it. Closed-app approval notifications and the production release and update flow are pending.

API requests propagate W3C trace context to the existing Coop server. The server records request traces through its existing OpenTelemetry configuration.
