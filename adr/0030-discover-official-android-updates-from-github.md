# Discover official Android updates from GitHub

- Status: proposed
- Date: 2026-12-25

## Context

The Android installer from [ADR 0028](0028-distribute-signed-android-updates-over-https.md) already verifies and installs APKs in place. The independent Android workflow from [ADR 0029](0029-release-the-server-and-mobile-platforms-independently.md) publishes those APKs on GitHub. Operators of official builds would otherwise need to mirror both the APK and a manifest before the required-update screen can use the release.

## Considered options

- Keep the self-hosted manifest as the sole source. This keeps requests to infrastructure selected by the operator and requires a separate mirror and publishing process.
- Have Coop proxy GitHub. This centralizes requests and reduces pressure on GitHub's anonymous rate limit. It also makes the server a distributor of mobile packages or introduces a new API.
- Query GitHub from the official APK. This uses the existing release workflow and the existing installer. It depends on both GitHub’s public API and its release asset host being reachable from the phone.

## Decision

Use direct GitHub discovery for apps signed with the official Android certificate when the Coop setup response advertises no custom manifest. Resolve stable tags in the `android-v*` namespace and match the versioned APK in the public release. Use its published size and SHA-256. The installer allows one HTTPS redirect to GitHub's release asset host for this source and still verifies the package and installed signer before asking Android to update.

Keep the direct HTTPS manifest as the explicit override. Keep discovery anonymous, fail open when metadata is unavailable, and cache GitHub results while the app is running. Operators can restrict access to GitHub by configuring their own manifest and artifact host.

## Consequences

The Android workflow publishes updates without a server release or an artifact mirror. Existing installs must manually install an update-aware build once. Android requires installation permission and a confirmation step on the device. GitHub availability affects discovery and downloading, while the custom manifest continues to support independently signed deployments.
