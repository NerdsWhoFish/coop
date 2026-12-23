# Keep one regular file for the OpenAPI contract

## Status

Accepted. Supersedes the OpenAPI symlink arrangement in [ADR 0006](0006-native-client-project-generation.md).

## Context and problem statement

The native projects and Go server share one API contract. Swift OpenAPI Generator looks for the contract in its target directory. Project-scoped checks take an isolated snapshot, which rejects the tracked link to the original file.

## Considered options

1. Keep one regular file at the generator's expected path.
2. Keep the original location and maintain a second copy for Swift.
3. Change the review system to include the existing symlink.

## Decision outcome

Keep the canonical OpenAPI document at `ios/CoopKit/Sources/CoopKit/openapi.yaml`. Go contract tests and CI validate the same file. The package continues to generate Swift types and operations at build time.

## Consequences

- Go and Swift retain a shared contract that isolated project checks can capture.
- Source readers and workflows must use the new repository path.
- Maintaining two copies creates drift. Changing how project checks follow links requires a separate security review.
