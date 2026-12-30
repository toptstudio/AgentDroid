# AgentDroid Signal Worker

The HTTPS signal server for AgentDroid. It runs on Cloudflare Workers + D1; the Android phone makes outbound HTTPS requests and exposes no inbound port.

## Deploy

Prerequisites: Cloudflare account, Node.js/npm and Wrangler.

For AgentDroid's in-app automatic deployment, create a scoped Cloudflare API Token for the target account with **D1 Write** and **Workers Scripts Write**. The Android setup screen first verifies the token using Cloudflare's token verification endpoint and performs read-only account, D1 and Workers access checks before creating or updating resources. **Browser Run - Edit is not required for deployment** because the Worker uses the Cloudflare Browser Run binding rather than the Browser Run REST API. Keep the token private; AgentDroid only holds it in memory during the deployment.

1. Run npm install in this directory.
2. Authenticate with npx wrangler login.
3. Create D1: npx wrangler d1 create agentdroid-signal.
4. Copy the returned database ID into wrangler.jsonc, replacing REPLACE_WITH_D1_DATABASE_ID.
5. Apply all D1 migrations in order: npx wrangler d1 migrations apply agentdroid-signal --remote.
6. Create a long random pairing secret of at least 24 characters and set it with npx wrangler secret put SETUP_CODE.
7. Deploy with npx wrangler deploy.
8. Copy the deployed HTTPS Worker URL.
9. In AgentDroid > Signal, enter the Worker URL and tap Test Worker connection. The check confirms the Worker, D1 database and SETUP_CODE status.
10. Enter the same SETUP_CODE used in step 6. Generate or manually enter exactly 12 decimal digits, then pair.

The SETUP_CODE is not the 12-digit control code or the 20-digit approval challenge. Never share SETUP_CODE with ChatGPT. When pairing succeeds, the app stores the 12-digit control code and a fresh 256-bit device token encrypted using Android Keystore. D1 stores a server-keyed HMAC digest of the control code, a SHA-256 digest of the device token and a limited handset profile (manufacturer/model, Android release/API level and app version). No serial, IMEI or Android ID is collected.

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
