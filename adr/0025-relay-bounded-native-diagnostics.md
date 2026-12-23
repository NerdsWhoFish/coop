# Relay bounded native diagnostics through Coop

## Status

Accepted

## Context and problem statement

Server request spans explain responses Coop sent. Operators also need an iOS view of timeouts, playback lease failures and API latency without collecting family or playback data.

## Considered options

1. Send bounded diagnostics through an operator-enabled endpoint authenticated by the app's existing session.
2. Give apps direct access to an observability collector.
3. Keep only on-device diagnostics and server traces.

## Decision outcome

Use the existing parent and paired device bearer credentials with separate native relay routes. The operator enables collection on the server. The apps observe the capability on authenticated responses and submit diagnostics to the same HTTPS server with a single in-flight report and no automatic replay. The relay validates a fixed operation and outcome, bounded duration and W3C context. It emits a correlated span and structured log through the server's existing telemetry configuration.

Collection covers selected API operations, including failed playback lease requests. The report carries no account or device identifiers, watched content, HTTP targets or request data. The relay adds no child or household identity.

## Consequences

- Operators can correlate native failures with backend work while apps keep general collector credentials outside their packages.
- Disabled deployments continue without mobile export.
- Rate limiting, outages and suspended apps can drop reports. The business request continues independently of delivery.
- Direct ingestion would require a second mobile authentication boundary. Local-only logging leaves operators without remote native failure evidence.
