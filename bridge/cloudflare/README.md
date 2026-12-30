# AgentDroid Signal Worker

The HTTPS signal server for AgentDroid. It runs on Cloudflare Workers + D1; the Android phone makes outbound HTTPS requests and exposes no inbound port.

## Deploy

AgentDroid supports two deployment paths. **The recommended path is automatic setup from the Android app**; the terminal instructions are only an optional manual alternative.

### Automatic deployment from Android (recommended)

You need a Cloudflare account, its 32-character Account ID and a scoped Cloudflare API Token. Create the token for the target account with:

- **D1: Write**
- **Workers Scripts: Write**

Do not use a Global API Key. Browser Run - Edit is not required because the Worker uses the Browser Run binding. Cloudflare's current API accepts Bearer tokens for both D1 database operations and Worker script upload. See [D1 database creation](https://developers.cloudflare.com/api/d1/methods/create/) and [Worker upload permissions](https://developers.cloudflare.com/api/workers/legacy/scripts/methods/update/).

In AgentDroid, open **Signal settings → Automatic Cloud Hosting**:

1. Enter the Cloudflare Account ID and paste the scoped API Token.
2. Optionally tap **Verify Cloudflare access**. This check is read-only; the Host button performs the same verification itself.
3. Tap **Host AgentDroid on Cloudflare** and confirm the deployment.

The Android app then performs the provisioning directly through the Cloudflare HTTPS API:

1. Creates or reuses the app's D1 database.
2. Applies the five SQL migration files bundled in the APK and checks the required tables.
3. Generates a cryptographically random `SETUP_CODE`.
4. Creates or reuses the account's `workers.dev` subdomain.
5. Uploads the bundled Worker with its D1 binding, Browser Run binding and `SETUP_CODE` secret binding.
6. Calls `/api/health` to verify the Worker, schema and secret.
7. Saves the Worker URL, stores the control credential encrypted and pairs this phone automatically.

No computer, Node.js, npm installation, Wrangler login, manual database ID edit, `openssl`, `wrangler secret put` or separate `wrangler deploy` command is required. After successful access verification, the Account ID and API token are saved on this phone using Android Keystore-backed AES-GCM encryption. They are not stored as plaintext preferences or sent to the Worker; revoke the Cloudflare token at any time to invalidate the saved credential.

Cloudflare may apply account-plan usage limits or charges. Keep AgentDroid open until deployment and device pairing finish. The phone must be online during provisioning.

### Allow AI website access from AgentDroid (optional)

After saving a Cloudflare token on the phone, open **Signal settings → AI Website Access → Enable AI crawling access**. Enter the exact root domain shown in the Cloudflare Websites list and review the confirmation before applying the change.

For this optional feature, add these Zone permissions to the same scoped API token, limited to the target zone:

- **Zone Read**
- **Bot Management Read**
- **Bot Management Write**

The app finds the zone, reads its current Bot Management configuration, updates the AI assistant/agent and AI search policies to the allow state, permits the supported Personal Agents, enables Cloudflare Bot Preference Sync, and verifies the result. It also disables Cloudflare's AI crawler link-maze protection for that zone. Bot Preference Sync serves the zone's existing AI Search, AI User and AI Training choices through Cloudflare-managed robots.txt; the current AI model-training choice itself remains unchanged. Existing Bot Management settings are read first and preserved where writable.

This is a zone-level preference, not a universal bypass. Other WAF/custom rules, rate limits, authentication requirements, origin controls and the website itself can still deny access. The setting cannot authorize crawlers on domains that are not in the user's Cloudflare account.

**Do not enter a `workers.dev` address into this action.** A `workers.dev` hostname is served through Cloudflare's shared managed zone; it is not a zone in the account's Cloudflare Websites list, so the Zone Bot Management API cannot change its AI crawler policy. Cloudflare also enforces Browser Integrity Check on `workers.dev` hostnames and does not let individual Worker owners disable it. Automated clients should send a descriptive `User-Agent`. For more control, serve the Worker on a custom domain in a zone you own and create any required narrow security exception there. This AI Website Access button changes zone AI policies; it does not configure Worker routing or Browser Integrity Check.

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
npx wrangler deploy
```

After manual deployment, paste the Worker URL into AgentDroid > Signal settings, tap **Test Worker connection**, enter the exact `SETUP_CODE` you uploaded, generate or enter exactly 12 decimal digits and tap **Pair**.

The `SETUP_CODE` is not the 12-digit control code or the 20-digit approval challenge. Never share `SETUP_CODE` with ChatGPT. When pairing succeeds, the app stores the 12-digit control code and a fresh 256-bit device token encrypted using Android Keystore. D1 stores a server-keyed HMAC digest of the control code, a SHA-256 digest of the device token and a limited handset profile (manufacturer/model, Android release/API level and app version). No serial, IMEI or Android ID is collected.

Re-pairing replaces the control/device credentials, expires all pending/approved sessions and fails queued/running jobs. This is the credential-revocation action.

## Two-stage approval protocol

The root route returns a generic 404.

- GET /secret=12_DIGITS/ starts a new pending approval; it does not grant access or execute a command.
- The Worker returns a random 20-digit challenge, an approval ID and a per-request 256-bit session URL.
- AgentDroid's foreground main screen polls pending approvals and asks the owner to enter the exact challenge.
- The owner must choose Accept this AI or Reject this AI.
- Accept requires the correct challenge and grants only that one session for 12 hours.
- Reject permanently denies that request. Its session URL always returns 403.
- The 20-digit challenge expires after five minutes. Five incorrect attempts reject the request.
- A new opening of the 12-digit URL always creates a new request, requiring another owner decision.

The challenge proves that the requester who opened the URL received the matching value; it does not cryptographically prove that the requester is ChatGPT. The owner must only accept a request they just initiated.

## Routes

- GET /api/health — public deployment check. Returns Worker, D1, required-table migration and pairing-secret readiness; it does not expose credentials or device data. Use AgentDroid > Signal > Test Worker connection.
- The public root route intentionally returns a generic 404. Do not use the root URL as a health check.

The root project file [AGENTDROID_CONTROL.md](../../AGENTDROID_CONTROL.md) is the authoritative operator contract. It contains the exact URL grammar and instructions for ChatGPT.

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
- GET /api/device/approvals
- POST /api/device/approval
- GET /api/device/next
- POST /api/device/result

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

AgentDroid polls every six seconds while its MainActivity is foregrounded. Pending approval prompts also require the app to be foregrounded. Android may pause the app when backgrounded, killed or restricted by battery settings. Keep AgentDroid open during approval and phone-side commands. Headless commands do not require the phone to be online.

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
