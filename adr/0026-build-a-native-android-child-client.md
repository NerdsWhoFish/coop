# Build a native Android child client against the shared API

Date: 2026-12-24

## Status

Proposed

## Context and problem statement

Cooper Watch needs an Android client that feels at home on a phone or tablet and can run on Android 9. Coop can already pair child devices and enforce policy through its shared Go API. The current iOS client combines SwiftUI with a WebKit player and Apple-specific device integrations. A browser client is available for families who want to open their Coop instance in a browser.

## Decision drivers

- Keep the family’s existing deployment, Cooper The Cop app, and child device model.
- Support Android 9 and the current Android platform.
- Keep the official YouTube embed and the existing playback leases and policy checks.
- Test on Android 9 hardware because player behavior depends on the device’s WebView and Google services.

## Considered options

1. Package the current web client in a WebView or Trusted Web Activity. This reuses most of the UI and uses the browser session flow. It carries forward the web interaction model, and a Trusted Web Activity needs origin verification for fullscreen display.
2. Adapt the iOS app with Skip. This could share some SwiftUI code. The player, credentials, and notifications still need Android implementations, and adopting Skip would change the build for both platforms.
3. Build a Kotlin and Jetpack Compose client. This makes Android lifecycle, navigation, and camera integration directly testable and adds a second native UI to maintain.

## Decision outcome

Build the child client in Kotlin and Jetpack Compose with minimum SDK 28. Pair it as an ordinary child device through the existing API. Keep the API contract in the location established by [ADR 0024](0024-keep-one-regular-file-for-the-openapi-contract.md). Use Android Keystore for the paired credential and the official iframe in Android WebView for video, following [ADR 0001](0001-embedded-player-not-stream-proxy.md).

Start with a debug APK and the existing server’s request traces. Android diagnostics export, closed-app push, and production update enforcement need their own integration and physical-device verification before general distribution.

## Consequences

- Android can share server policy, content, profiles, device revocation, and playback reporting with the existing clients.
- Kotlin and Swift UI changes require parity checks across both apps.
- Local Android logs can correlate network operations with existing server traces. Operators need a platform-aware extension to [ADR 0025](0025-relay-bounded-native-diagnostics.md) for remote visibility into Android-side failures.
- Supported devices need a functioning Android WebView capable of running the YouTube embed.
