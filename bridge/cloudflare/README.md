# AgentDroid Signal Worker

The HTTPS signal server for AgentDroid. It runs on Cloudflare Workers + D1; the Android phone makes outbound HTTPS requests and exposes no inbound port.

## Deploy

AgentDroid supports two deployment paths. **The recommended path is automatic setup from the Android app**; the terminal instructions are only an optional manual alternative.

### Automatic deployment from Android (recommended)

You need a Cloudflare account, its 32-character Account ID, an **active root website zone** already listed in Cloudflare Websites (for example, `toptstudio.xyz`), a Worker subdomain inside that zone (for example, `agent.toptstudio.xyz`), and a scoped Cloudflare API Token. You do not need to create the subdomain DNS record manually; Cloudflare creates it when the Worker custom domain is attached. Create the token for the target account/zone with:

- **Account — D1 Edit** (the API reference also calls this D1 Write)
- **Account — Workers Scripts Edit** (the API reference also calls this Workers Scripts Write)
- **Zone — Zone Read**, scoped to the root website zone

Do not use a Global API Key. Browser Run - Edit is not required because the Worker uses the Browser Run binding. Cloudflare's current API accepts Bearer tokens for both D1 database operations and Worker script upload. See [D1 database creation](https://developers.cloudflare.com/api/d1/methods/create/) and [Worker upload permissions](https://developers.cloudflare.com/api/workers/legacy/scripts/methods/update/).

In AgentDroid, open **Signal settings → Automatic Cloud Hosting**:

1. Enter the Worker subdomain inside your active root zone, such as `agent.toptstudio.xyz` when `toptstudio.xyz` is listed as active in Cloudflare Websites.
2. Enter the Cloudflare Account ID and paste the scoped API Token.
3. Optionally tap **Verify Cloudflare access**. This read-only check confirms the hostname belongs to an active zone in this account; the Host button repeats the checks.
4. Tap **Host AgentDroid on Cloudflare** and confirm the deployment.

The Android app provisions directly through the Cloudflare HTTPS API:

1. Confirms that the selected hostname is covered by an active website zone in the selected account.
2. Creates or reuses the app's D1 database and applies its bundled SQL migrations.
3. Generates a cryptographically random `SETUP_CODE`.
4. Uploads the Worker with its D1 binding, Browser Run binding and `SETUP_CODE` secret binding.
5. Checks the exact custom-domain binding without detaching it. It updates the existing AgentDroid Worker script in place, preserving the current Custom Domain, managed DNS record and certificate.
6. Reasserts the Custom Domain through Cloudflare's `PUT /accounts/{account_id}/workers/domains` API. If another Worker currently owns the exact hostname, the app sets `override_existing_origin: true` after the user's explicit confirmation. Cloudflare performs the hostname-only reassignment; AgentDroid does not delete the old Worker script or its data, delete the domain binding, or recreate the DNS record. The existing D1 database and rows are preserved and only missing migrations are applied.

After provisioning, the app requests `/api/health` once. Signal HTTPS first uses Android's system DNS; if that resolver returns no address, it uses Cloudflare's DNS-over-HTTPS resolver at `https://cloudflare-dns.com/dns-query` while retaining the original hostname for TLS certificate verification and the HTTP Host header. If both resolvers return no A/AAAA address, the app reports that public DNS did not return a record rather than blaming D1. The **Repair Cloudflare hostname** action reasserts only the existing Custom Domain attachment, then tests `/api/health`; it does not redeploy the Worker or modify D1.

A hostname transfer is performed only after the user confirms the in-app hosting or repair dialog. The previous Worker script and its data remain intact. If Cloudflare reports a conflicting standalone CNAME on the exact hostname, AgentDroid stops with a targeted DNS-conflict message rather than deleting unrelated records.

Android validates the custom-domain HTTPS certificate using the platform's trusted CA store and normal hostname verification. AgentDroid intentionally does not pin Cloudflare's public edge certificate for the custom domain because Cloudflare rotates those certificates and issuing CAs; the Cloudflare API endpoint retains its separate API-client TLS policy.

AgentDroid does **not** create, enable, disable or otherwise modify a `workers.dev` route. Any existing workers.dev address is left untouched. It remains optional and can be enabled or disabled separately in Cloudflare.

No computer, Node.js, npm installation, Wrangler login, manual database ID edit, `openssl`, `wrangler secret put` or separate `wrangler deploy` command is required. After successful access verification, the Account ID and API token are saved on this phone using Android Keystore-backed AES-GCM encryption. They are not stored as plaintext preferences or sent to the Worker; revoke the Cloudflare token at any time to invalidate the saved credential.

Cloudflare may apply account-plan usage limits or charges. Keep AgentDroid open until deployment and device pairing finish. The phone must be online during provisioning.

### Allow AI website access from AgentDroid (optional)

After saving a Cloudflare token on the phone, open **Signal settings → AI Website Access → Enable AI crawling access**. Enter the exact root domain shown in the Cloudflare Websites list and review the confirmation before applying the change.

For this optional feature, add these Zone permissions to the same scoped API token, limited to the root website zone:

- **Bot Management Read**
- **Bot Management Edit** (the API reference also calls this Bot Management Write)

For example, when the Worker is hosted at `agent.toptstudio.xyz`, enter `toptstudio.xyz` for AI Website Access. The Worker hostname is a subdomain; the AI preference is applied to the root zone.

The app finds the zone, reads its current Bot Management configuration, updates the AI assistant/agent and AI search policies to the allow state, permits the supported Personal Agents, enables Cloudflare Bot Preference Sync, and verifies the result. It also disables Cloudflare's AI crawler link-maze protection for that zone. Bot Preference Sync serves the zone's existing AI Search, AI User and AI Training choices through Cloudflare-managed robots.txt; the current AI model-training choice itself remains unchanged. Existing Bot Management settings are read first and preserved where writable.

This is a zone-level preference, not a universal bypass. Other WAF/custom rules, rate limits, authentication requirements, origin controls and the website itself can still deny access. The setting cannot authorize crawlers on domains that are not in the user's Cloudflare account.

**Custom domains are the primary AgentDroid hosting address.** A workers.dev hostname is served through Cloudflare's shared managed zone, not a website zone in your account. Cloudflare recommends custom domains/routes for production Workers and supports disabling the separate workers.dev route. AgentDroid's automatic host flow uses the hostname you enter and does not touch workers.dev. Keep that address only as a separate optional test endpoint when you choose to enable it in Cloudflare. The AI Website Access button is a separate zone-level feature and cannot configure the shared workers.dev zone.

### Manual deployment (optional)

Use this route only when you prefer to deploy from a computer or are not using the app's automatic host setup. Prerequisites: Cloudflare account, Node.js/npm and Wrangler.

```sh
cd bridge/cloudflare
npm install
npx wrangler login
npx wrangler d1 create agentdroid-signal
# Copy the returned database_id into wrangler.jsonc.
# Replace REPLACE_WITH_D1_DATABASE_ID.
npx wrangler d1 migrations apply agentdroid-signal --remote
openssl rand -hex 32
npx wrangler secret put SETUP_CODE
# Add your custom hostname as a Wrangler custom-domain route before deploying.
# workers_dev remains disabled unless you explicitly enable it.
npx wrangler deploy
```

After manual deployment, paste the custom-domain Worker URL into AgentDroid > Signal settings, tap **Test Worker connection**, enter the exact `SETUP_CODE` you uploaded, generate or enter exactly 12 decimal digits and tap **Pair**.

The `SETUP_CODE` is not the 12-digit control code or the 20-digit approval challenge. Never share `SETUP_CODE` with anyone or include it in a control URL; it is an installation secret. When pairing succeeds, the app stores the 12-digit control code and a fresh 256-bit device token encrypted using Android Keystore. D1 stores a server-keyed HMAC digest of the control code, a SHA-256 digest of the device token and a limited handset profile (manufacturer/model, Android release/API level and app version). No serial, IMEI or Android ID is collected.

Re-pairing replaces the control/device credentials, expires all pending/approved sessions and fails queued/running jobs. This is the credential-revocation action.

## Two-stage approval protocol

The root route redirects to the public health endpoint.

- GET /secret=12_DIGITS/ starts a new pending approval; it does not grant access or execute a command.
- The Worker returns a random 20-digit challenge, an approval ID and a per-request 256-bit session URL.
- AgentDroid's foreground main screen polls pending approvals and asks the owner to enter the exact challenge.
- The owner must choose Accept this AI or Reject this AI.
- Accept requires the correct challenge and grants only that one session for 12 hours.
- Reject permanently denies that request. Its session URL always returns 403.
- The 20-digit challenge expires after five minutes. Five incorrect attempts reject the request.
- A new opening of the 12-digit URL always creates a new request, requiring another owner decision.

The challenge proves that the requester who opened the URL received the matching value; it does not identify the requester, its software or its provider. The owner must only accept a request they intentionally initiated.

## Routes

- GET / — redirects to /api/health so opening the custom-domain URL displays the public service status.
- GET /api/health — public deployment check. Returns Worker, D1, required-table migration and pairing-secret readiness; it does not expose credentials or device data. Use AgentDroid > Signal > Test Worker connection.

The Android automatic-host flow uses one final direct HTTPS GET to `https://<custom-hostname>/api/health` after provisioning and before pairing. It validates the Worker, D1 database, schema, missing-table list and pairing-secret readiness; it does not wait in a five-minute DNS polling loop. If the phone cannot resolve the hostname, the Cloudflare deployment remains attached and the app retains the pairing secret for a later retry.

The root project file [AGENTDROID_CONTROL.md](../../AGENTDROID_CONTROL.md) documents the owner-authorized API, URL grammar and external-client privacy requirements.

Before approval:
- GET /secret=12_DIGITS/

After approval, all commands use the returned /session=RANDOM_TOKEN/ URL:
- GET /session=TOKEN/
- GET /session=TOKEN/command=NAME?request_id=UUID
- GET /session=TOKEN/get=JOB_ID

Phone command allowlist: crawl, inspect, audit, diagnostics, logs and html.

Cloud headless command allowlist: headless_html and headless_markdown.

Internal device-only endpoints:
- POST /api/pair (requires X-Setup-Code)
- POST /api/device/profile (requires the device-token Authorization header; saves a limited handset profile)
- POST /api/device/heartbeat (keeps the phone online during remote work and refreshes the active job timeout)
- POST /api/device/publish (publishes a local same-origin crawl to the newest active approved session)
- GET /api/device/approvals
- POST /api/device/approval
- GET /api/device/next
- POST /api/device/result (idempotent result receipt for safe upload retries)

Phone polling and result upload require the separate 256-bit device token in the Authorization header. The token is never embedded in a URL.

Every command requires a unique request ID. Duplicate request IDs map to the original job within the approved session.

## Headless Chrome

The Worker uses the Cloudflare Browser Run binding BROWSER:
- headless_html calls the content Quick Action to return fully rendered HTML, including the head element after JavaScript execution.
- headless_markdown calls the markdown Quick Action.

This is Cloudflare-hosted Chrome, separate from the Android WebView. It has no Android cookies or logged-in phone session. It only accepts public HTTP/HTTPS target URLs, standard ports, no URL credentials and basic private-address/hostname rejection rules. Do not request internal or authenticated resources. A result is limited to about 90 KB of rendered content, and all stored results are limited to 250 KB.

Cloudflare documentation:
- https://developers.cloudflare.com/browser-run/
- https://developers.cloudflare.com/browser-run/quick-actions/
- https://developers.cloudflare.com/browser-run/quick-actions/content-endpoint/

Cloudflare plan limits can change. Check the current Browser Run usage limits before large crawls.

## Android operation

AgentDroid polls every six seconds while idle. During a remote phone command, the activity keeps the signal loop alive, sends an authenticated heartbeat every ten seconds with the active job ID, and uses a foreground status notification. Cloudflare considers the phone online for 30 seconds after the latest heartbeat and refreshes the active job timeout while the heartbeat is valid. The Android app stores a command result locally before uploading it and retries until the Worker confirms saved=true; the Worker accepts an identical retry if the first acknowledgement was lost. Keep AgentDroid open during approval and phone-side commands and allow its foreground notification. Android may still pause or kill apps under aggressive battery restrictions. Headless commands do not require the phone to be online.

The in-app Crawl button runs a local same-origin crawl. After completion, the owner can explicitly choose Share result. That authenticated device-only publish action first lists active approved sessions so the owner can choose the intended AI client, then stores the crawl as a completed job in that selected session. The approved client retrieves it using its own session URL with /get=JOB_ID (or /get=latest). Publishing does not create or approve a session.

WorkManager periodic work has a 15-minute minimum interval, so it is not a substitute for a live six-second control channel. Do not promise always-on phone control while Android has stopped the app.

## Security notes

- Control code: exactly 12 decimal digits; it is an initial rendezvous key only.
- Approval challenge: exactly 20 random decimal digits, unique per request, five-minute TTL.
- Session token: 256 random bits, valid for 12 hours only after owner acceptance.
- Device token: 256 random bits, generated and encrypted by Android Keystore.
- SETUP_CODE: at least 24 random characters, stored as a Worker secret.
- D1 stores HMAC-SHA-256 control-code and challenge digests, a device-token hash, a limited Android handset profile, approval status and bounded job results. Requester device labels are inferred from untrusted User-Agent strings.
- A rejected session token cannot be revived. Re-pairing invalidates every active session.
- Worker responses are no-store and no-referrer.
- The phone has no inbound HTTP port and no native JavaScript interface exposed to website code.
- Do not send credentials, cookies, private pages or authenticated data to hosted headless Chrome.
