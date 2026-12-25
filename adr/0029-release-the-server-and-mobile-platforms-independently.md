# Release the server and mobile platforms independently

- Status: proposed
- Date: 2026-12-24

## Context

The combined Coop workflow waited for two signed iOS archives before the server could publish. Android APKs were signed separately and attached after that release. A screen layout or player change on one platform can often ship without changing any other component.

## Considered options

### Keep one version and publish only the requested artifacts

This preserves a single version line. Coop's Flux source follows server tags, so tagging an app-only change in that namespace can also drive a server deployment. A single version line also makes an interrupted app release compete with a server release for the next version.

### Use independent release versions for the server and each mobile platform

Each workflow can run without the other platforms' runners or credentials. Projects with a new client and server dependency must coordinate the two releases and verify compatibility.

## Decision

Keep the original server tags and use `android-v*` and `ios-v*` for the mobile platforms. Each mobile build increases from the last combined release and the platform's own history. Android publishes a signed installable APK to GitHub Releases. iOS publishes the existing signed parent and child IPAs to Fledge. The server publishes its existing artifacts and retains the chart and image flow.

Mobile-only changes can ship without cluster changes. A single feature can need multiple dispatches, with the minimum supported server shipped first where applicable.
