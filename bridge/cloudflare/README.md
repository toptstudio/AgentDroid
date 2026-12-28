# AgentDroid Signal Worker

This folder contains the HTTPS signal server used by AgentDroid's Android app. It is hosted on Cloudflare Workers, not inside Android. The phone only makes outbound HTTPS calls, which works better across carrier NAT and mobile networks.

## Deploy

Prerequisites: Cloudflare account, Node.js/npm and Wrangler.

1. In this directory, run `npm install`.
2. Authenticate: `npx wrangler login`.
3. Create D1: `npx wrangler d1 create agentdroid-signal`.
4. Copy the database ID printed by Wrangler into `wrangler.jsonc`, replacing `REPLACE_WITH_D1_DATABASE_ID`.
5. Apply the D1 migration: `npx wrangler d1 migrations apply agentdroid-signal --remote`.
6. Set the pairing secret: `npx wrangler secret put SETUP_CODE`. Use a long random phrase, at least 12 characters. This is not the 12/20-digit URL control code.
7. Deploy: `npx wrangler deploy`.
8. Copy the HTTPS Worker URL printed by Wrangler.
9. In AgentDroid, open **Signal**, enter the Worker URL and SETUP_CODE, choose a 12- or 20-digit code (or enter one manually), and pair.

When pairing succeeds, the app stores the code and a fresh 256-bit device token encrypted with Android Keystore. The server stores only SHA-256 hashes of those values. The device token is never displayed or copied.

Pairing with SETUP_CODE again replaces the previous control and device credentials. Keep SETUP_CODE private; do not paste it into ChatGPT.

## Routes

See the repository-root [AGENTDROID_CONTROL.md](../../AGENTDROID_CONTROL.md). That file is the authoritative ChatGPT command contract.

- `GET /`: generic 404.
- `GET /secret=CODE/`: authenticated JSON access/device status.
- `GET /secret=CODE/command=NAME?request_id=UUID`: queue an allowlisted phone command.
- `GET /secret=CODE/get=JOB_ID`: read job status and result.
- `POST /api/pair`: app pairing; requires `X-Setup-Code`.
- `GET /api/device/next`: authenticated phone polling.
- `POST /api/device/result`: authenticated phone result upload.

Every command requires a unique request ID so duplicate clicks/link previews do not intentionally enqueue multiple jobs. Commands are read-only and allowlisted.

## Headless Chrome

The Worker has a Cloudflare Browser Run binding named `BROWSER`. It supports:

- `headless_html`: calls the Browser Run `content` Quick Action to return rendered HTML, including `<head>` after JavaScript execution.
- `headless_markdown`: calls the `markdown` Quick Action.

The headless browser runs in Cloudflare, not on the phone. It uses a clean browser context without the Android WebView cookies. Results are limited to 90 KB of rendered content. The Cloudflare Workers Free plan currently includes 10 browser minutes/day and up to three concurrent browser sessions; check Cloudflare's current usage page before running larger workloads.

## Android polling

AgentDroid polls every six seconds while its main screen is foregrounded. Android may pause polling when the app is backgrounded, the screen/process is stopped, or battery restrictions apply. Open AgentDroid and keep it active for phone-side commands. Cloud headless commands do not require the phone to be online.

## Security

- Control code: exactly 12 or 20 digits; use the 20-digit mode where practical.
- Device token: 32 cryptographically random bytes, stored encrypted locally and hashed by the Worker.
- Setup secret: server-side secret used to pair/replace the phone.
- Worker results: no-store, no-referrer and bounded by a 250 KB JSON limit.
- Failed control-code and setup-code attempts are rate-limited using a hash of the request IP.
- Headless target URLs must be public HTTP/HTTPS URLs on standard ports; credentials, local/private IPs and local hostnames are rejected.
- Never send credentials or login cookies to the headless service.
