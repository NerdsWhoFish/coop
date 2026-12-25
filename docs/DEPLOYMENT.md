# Deploying Coop

Coop is a household service, not a public multi-tenant SaaS.
Run one backend per household behind HTTPS, keep PostgreSQL private, and expose only the reverse proxy.

## 1. Create the Google API key

1. Create a dedicated project in [Google Cloud Console](https://console.cloud.google.com/).
2. Open **APIs and Services**, then **Library**, and enable **YouTube Data API v3**.
3. Open **Credentials**, create an API key, and restrict its API scope to **YouTube Data API v3**.
4. If the Coop server has a stable public egress address, also add an IP-address application restriction for that address.
5. Do not add an iOS bundle restriction because the key is used by the server, not either app.
6. Paste the key into the parent app after the first admin signs in.

Every installation needs its own key.
Never bake a key into an image, Helm value, mobile app, screenshot, or demo fixture.

The default YouTube quota is finite and cannot be purchased as an ordinary paid upgrade.
Coop budgets feed, search, and backfill work separately so a search burst cannot starve normal ingestion.

## 2. Choose a deployment

Use [Docker Compose](../deploy/compose/README.md) for one conventional Linux host.
Use the [Helm chart](../deploy/helm/coop/README.md) when PostgreSQL, ingress, secrets, certificates, monitoring, and backups are already cluster services.

In both cases:

- Use an immutable released image digest.
- Store the PostgreSQL DSN and 32-byte authentication encryption key in secret storage.
- Back up the database and encryption key separately.
- Route public traffic through HTTPS only.
- Complete initial setup before exposing the hostname beyond the administrator's network.

## 3. Connect the apps

Install Cooper The Cop on the administrator's device and enter the public HTTPS origin, such as `https://coop.example.net`.
The app appends the API path itself.
Create the family, enroll TOTP, save the recovery code in the authenticator, and configure the YouTube key.

Create each child profile and generate a pairing code from the parent app.
Install Cooper Watch on the child's device, enter the same server origin, and redeem that code.
Pairing codes are single-use and short-lived.

Children can also open the Coop HTTPS URL in a desktop or mobile browser.
The browser shows a short-lived QR code that can be scanned with **Link a computer** in Cooper Watch or **Scan computer code** in a child's Cooper The Cop settings.
The scanner approves the profile, but the QR code alone is not a login credential: the originating browser must also hold its private half of the handoff.
If a camera is unavailable, create a normal one-time pairing code in the parent app and enter it in the browser.
Each linked browser appears as its own revocable device in Cooper The Cop and reports playback independently.
Parents can turn off **Allow computer linking** for an individual child without disconnecting browsers that are already paired.

### Install Cooper Watch on Android

1. Open your Coop HTTPS URL in Chrome on the child's Android device.
2. Open Chrome's menu, choose **Add to Home screen** or **Install and create shortcut**, and select **Install**.
3. Launch **Cooper Watch** from the home screen. If it asks you to link the device, approve its QR code from a paired app or enter a one-time pairing code from Cooper The Cop.

The installed web app opens in its own window and needs a connection to your Coop server and YouTube's embedded player. Apply the child device restrictions below to control access outside Coop.

### Optional: push notifications

On iOS, parents can receive channel requests and children can receive decisions while the apps are closed. Set up APNs with the developer team that signs your builds.

1. On [developer.apple.com](https://developer.apple.com/account) under **Keys**, create a key with **Apple Push Notifications service (APNs)** checked and download the `.p8` file once. Note the key ID and your team ID.
2. Under **Identifiers**, enable the **Push Notifications** capability on both app IDs and save. Do not create push SSL certificates; the `.p8` key replaces them.
3. Give the server the key: set `apns.enabled`, `apns.keyID`, and `apns.teamID` in the Helm values with the PEM contents in your existing secret under `apns-key`, or set `COOP_APNS_ENABLED`, `COOP_APNS_KEY_ID`, `COOP_APNS_TEAM_ID`, and `COOP_APNS_KEY` for Compose.
4. Rebuild and republish both apps so the push entitlement lands in their provisioning profiles.

For Android decision alerts, use the Firebase project from the Cooper Watch Android build.

1. Enable the Firebase Cloud Messaging API in that project. Give a dedicated Google service account for your Coop deployment the `cloudmessaging.messages.create` permission on the project.
2. Store the service account JSON key in the deployment's protected runtime secret store. In Helm, store the JSON in `config.existingSecret` under `fcm-credentials` and set `fcm.enabled: true` and `fcm.projectID`. For Compose, mount the credential read-only and set `COOP_FCM_ENABLED=true`, `COOP_FCM_PROJECT_ID`, and `COOP_FCM_CREDENTIALS_FILE` to its path in the container.
3. Open the paired Android app and allow decision notifications. On devices with Google Play services, the app registers its own installation with Coop.

Push delivery uses outbound HTTPS to Apple for APNs and to Google for FCM. The Android payload contains the registration token and a fixed decision signal. Android shows a generic alert, and the signed-in app fetches decision details from Coop. Delivery is best effort. Children can still see decisions in the open app if push is disabled or unavailable.

## 4. Restrict the child device

Coop controls what its own app serves, but it cannot stop a child from opening YouTube somewhere else.
Use both device restrictions and network filtering.

On iPhone or iPad, use Screen Time to prevent installing or deleting apps, restrict account changes, and remove or constrain browsers as appropriate for the household.
Do not rely on Screen Time alone because another browser or an already-installed YouTube app can bypass Coop.

Apply these DNS rules to the child's device or network policy group:

| Host | Rule | Reason |
| --- | --- | --- |
| Your Coop backend | Allow | API, proxied video thumbnails, pairing, and update checks |
| `*.youtube-nocookie.com` | Allow | Privacy-enhanced player embedded by Coop |
| `*.googlevideo.com` | Allow | Video and audio media used by the embedded player |
| `*.ytimg.com` | Allow | Player artwork and static assets |
| `yt3.ggpht.com` | Allow | Channel artwork returned by YouTube |
| `yt3.googleusercontent.com` | Allow | Channel artwork returned by YouTube |
| `jnn-pa.googleapis.com` | Allow | YouTube player integrity service |
| `fonts.gstatic.com` | Allow | Fonts used by the embedded player |
| `www.youtube.com` | Block | YouTube web client |
| `m.youtube.com` | Block | YouTube mobile web client |
| `youtu.be` | Block | YouTube short links |
| `youtubei.googleapis.com` | Block | Native YouTube application API |

Apply the rules per device when possible so they do not break YouTube for adults on the same network.
Test the native YouTube app, Safari, Coop playback, and playback after moving the child device between Wi-Fi and cellular.
A home-only DNS policy does nothing on cellular or another Wi-Fi network, so use a device-level DNS or VPN profile if the device leaves home.

## 5. Operate and recover

Use `/livez` for process liveness and `/readyz` for traffic readiness.
Readiness includes PostgreSQL and should be the load balancer or orchestrator health check.
The check retries brief database connection failures within a two-second deadline; configure the probe timeout above that deadline.
Persistent failures return HTTP 503 and log the cause with the request's trace ID.

Database operations canceled by their caller emit an info-level `database query canceled` log with trace correlation, without SQL or connection details.
Deadlines and independent database failures retain their existing failure logs, even if the caller cancels at the same time.
Joined connection errors count as cancellation only when every cause is cancellation.

YouTube requests retry transient transport errors, bare 404s, HTTP 408/429, and server errors at most three times within twenty seconds.
Every Data API attempt counts against the family's quota, including failed requests; public Atom feeds remain free.
Exhausted retries retain the per-channel scheduled backoff, and logs identify the failing endpoint.
Catalog refresh spans correlate with upstream spans without recording API keys or request URLs.
Malformed feeds are never cached.

The thumbnail proxy retries transient upstream failures and falls back to smaller YouTube-provided image sizes when a resolution is missing.
It validates the complete image before returning HTTP 200, limits each request to ten seconds, and checks redirect destinations against the image host allowlist.
When every candidate returns HTTP 404 or 410, the proxy returns HTTP 404 with `Cache-Control: no-store` and without recording an error span.
Persistent upstream failures remain HTTP 502.

When a client cancels a request and its work returns a cancellation error, the server records HTTP 499 at info level with trace correlation.
The request and thumbnail spans carry `coop.request.canceled=true` without marking the cancellation as a server failure.
Deadlines and unrelated errors still produce failure telemetry, even if the client disconnects at the same time.

Canceled writes retain their cancellation cause if PostgreSQL transaction cleanup reports that the transaction or connection has already closed.
This does not suppress commit failures or independent rollback failures.

Enable native iOS operation diagnostics with `observability.nativeTelemetry` on the Helm chart, alongside the existing configured OTLP endpoint.
A bare server can enable the relay with `COOP_SERVER_NATIVE_TELEMETRY=true`.

The relay starts disabled.
Both apps require HTTPS and their existing sign-in or pairing credential.
Reports contain a bounded operation, outcome and duration plus per-request W3C trace context.
Successful playback leases generate no native report.
The server limits accepted reports to 120 per minute.
Look for `ios.*` spans and `native.operation` logs on service `coop`.

The server runs migrations before accepting traffic.
Read release notes before rolling back across a schema change.

If a parent loses their authenticator, run this on the Coop host:

```console
coopd auth-reset-totp --email parent@example.com
```

That command clears the enrollment, invalidates in-flight challenges, and revokes every session for that parent.
The next password login starts a new TOTP enrollment.

If an administrator confirms that an email-specific login lockout is accidental, run:

```console
coopd auth-unlock --email parent@example.com
```

This preserves source-address throttles so unlocking one account does not unblock a hostile address.
Neither recovery operation is exposed over HTTP.

The parent app can permanently delete the family and all tenant data from **Family desk**.
Database backups and external server logs are outside that transaction and must follow the operator's published retention policy.

## 6. Back up and restore

Back up a PostgreSQL custom-format dump and the exact authentication encryption key.
Without the matching key, restored YouTube credentials and TOTP enrollments cannot be decrypted.

Restore into a fresh database with the Coop server stopped, restore the matching key, run `coopd migrate`, and check `/readyz` before returning traffic.
Perform a restoration drill before treating the backup as real.

## 7. Prepare an App Review demo

Follow the fictional-data procedure in [deploy/demo/README.md](../deploy/demo/README.md).
Do not publish a universal demo password, TOTP secret, API key, or pairing code in this repository.
