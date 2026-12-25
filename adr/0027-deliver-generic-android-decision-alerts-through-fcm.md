# Deliver generic Android decision alerts through FCM

Date: 2026-12-24

## Status

Proposed

## Context and problem statement

Cooper Watch already refreshes channel requests while open. Android should also alert a child to a decision when the app is closed. Self-hosted Coop installations can sit on a private network. [ADR 0020](0020-per-family-apns-push-with-graceful-degradation.md) provides direct APNs delivery and a polling fallback for iOS.

## Considered options

1. Keep foreground refresh alone. It needs no additional credentials, but a closed app cannot tell a child a decision arrived.
2. Run an independent delivery relay or hold a background connection to each family server. A relay would introduce a shared service. Long-running device connections depend on network reachability and Android background execution.
3. Send a data message directly from the family deployment through Firebase Cloud Messaging. This adds a Google dependency and a deployment credential, and allows closed-app delivery without inbound server access.

## Decision outcome

Add optional direct FCM HTTP v1 delivery to Android devices. Use a Firebase project that matches the Android app build and a deployment-owned service account credential mounted at runtime. Keep APNs as defined in [ADR 0020](0020-per-family-apns-push-with-graceful-degradation.md).

Device bearer authentication scopes registration and removal to one pairing. The Android registration is stored separately from APNs, is removed on revocation and is pruned when FCM confirms the token is unregistered. The provider receives the registration token and a fixed `request_decided` signal with a five-minute lifetime. Only Coop holds the decision details. Delivery is best effort and uses bounded background work.

## Consequences

- Family deployments opt in independently and need outbound HTTPS only.
- The open app continues to refresh requests on deployments where push is off or unavailable.
- Google Play services and Android notification permission are required for delivery. Google can observe the fixed event and when it occurs.
- An operator needs a matching Firebase build and server credential. Signed physical device verification is required before relying on the alert path.
