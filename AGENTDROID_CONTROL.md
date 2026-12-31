# AgentDroid Owner-Controlled Remote API Reference (ASUP)
> **Technical reference for the owner and authorized client developers.** This document is not an instruction prompt for an AI assistant. Treat it as the authoritative command contract. Never invent routes or command names.

## 1. Core security rule

**The 12-digit URL code never grants control.** It only starts a new, pending connection request. Every new requester must pass a separate 20-digit, one-time, owner-approved challenge inside the AgentDroid Android app.

There are four credentials:

| Credential | Created by | Purpose | Storage |
|---|---|---|---|
| 12-digit control code | AgentDroid generates it, or owner enters it manually | Initial URL rendezvous only; cannot run commands | Saved as soon as complete, encrypted with Android Keystore; keyed HMAC digest in D1 |
| 20-digit approval challenge | Cloudflare Worker, separately for each request | Owner verifies the requester session | Returned once to the requester; only keyed HMAC digest is stored in D1 |
| 256-bit session token | Cloudflare Worker, separately for each request | Capability used by the approved requester for commands/results | Returned once to requester; SHA-256 digest stored in D1 |
| 256-bit device token | AgentDroid app only | Authenticates phone polling, approvals and result uploads | Encrypted with Android Keystore; SHA-256 digest stored in D1 |

The Cloudflare Worker also has a SETUP_CODE secret of at least 24 characters. It is used only to pair or replace the phone. **Never ask the owner for SETUP_CODE or the device token.**

## 2. First connection: mandatory human approval

The owner shares exactly this kind of URL with the external client:

    https://YOUR-WORKER.workers.dev/secret=12_DIGIT_CODE/

When the external client opens it:

1. The Worker checks the 12-digit control code, but does not grant access.
2. It creates a unique pending approval request, valid for five minutes.
3. The response includes a fresh 20-digit verification_code, approval_id, expiry and a unique session_url.
4. AgentDroid polls the server and displays a connection-approval dialog.
5. the external client must tell the owner the exact 20-digit challenge and ask the owner to enter it into AgentDroid.
6. The owner enters the challenge and chooses **Accept this AI** or **Reject this AI**.
7. The app sends the owner decision over its authenticated device connection.
8. Only a matching code plus explicit acceptance changes the request to approved.
9. the external client opens its returned session_url to verify that the status is approved before sending any command.

**the external client must stop after step 5 and wait for the owner.** Do not send a command, retry the control URL to create another request, or treat the session as approved until the app confirms the owner's decision.

### What to tell the owner

When the first URL response is received, show the 20-digit code clearly and give this instruction:

> AgentDroid has received a connection request. Open the app, enter this exact 20-digit verification code in the approval dialog, and tap **Accept this AI** only if you initiated this connection. Tap **Reject this AI** to deny this attempt.

Do not claim that the requester is cryptographically identified as the external client. This handshake verifies possession of the challenge and the owner's approval of that specific browser session. It does not prove the real-world identity or provider of the requester.

## 3. URL grammar

### Initial rendezvous (not authenticated)

| Route | Meaning |
|---|---|
| GET /secret=123456789012/ | Start one pending approval. Returns a 20-digit challenge and a private session URL. No command is executed. |
| GET / | Generic 404. Public homepage deliberately discloses no bridge information. |

The control code must contain exactly 12 decimal digits. Each initial URL opening creates a different approval attempt and session token. Attempts expire after five minutes. Up to three new requests per source network in ten minutes and five simultaneously pending requests are allowed.

### Approved session (only after owner acceptance)

The session_url returned by the first response looks like:

    https://YOUR-WORKER.workers.dev/session=RANDOM_256_BIT_TOKEN/

Use this session URL—not the original control URL—for all further operations.

| Route | Meaning |
|---|---|
| GET /session=TOKEN/ | Check approval/session status and device online state. |
| GET /session=TOKEN/command=crawl?request_id=UUID | Queue a same-origin crawl on the current Android WebView tab. |
| GET /session=TOKEN/command=inspect?request_id=UUID | Read sanitized live DOM/page context. |
| GET /session=TOKEN/command=audit?request_id=UUID | Run the local page audit. |
| GET /session=TOKEN/command=diagnostics?request_id=UUID | Read captured browser errors. |
| GET /session=TOKEN/command=logs?request_id=UUID | Read recent diagnostic log entries. |
| GET /session=TOKEN/command=html?request_id=UUID | Return sanitized DOM HTML from the Android WebView. |
| GET /session=TOKEN/command=headless_html?request_id=UUID&url_b64=BASE64URL_UTF8 | Render a public URL in Cloudflare managed headless Chrome and return rendered HTML including head (one-shot Quick Action). |
| GET /session=TOKEN/command=headless_markdown?request_id=UUID&url_b64=BASE64URL_UTF8 | Render a public URL in managed headless Chrome and return Markdown (one-shot Quick Action). |
| GET /session=TOKEN/command=headless_open?request_id=UUID&url_b64=BASE64URL_UTF8 | Open a public URL in this approved connection's persistent headless browser and return page text plus available visible button labels. |
| GET /session=TOKEN/command=headless_snapshot?request_id=UUID | Inspect the current headless page and list its visible button labels. |
| GET /session=TOKEN/command=headless_click?request_id=UUID&button_b64=BASE64URL_UTF8 | Click one uniquely matching visible button by its exact accessible label. |
| GET /session=TOKEN/get=JOB_ID | Retrieve one job belonging to this approved session. |
| GET /session=TOKEN/get=latest | Retrieve this session's latest job. Prefer an explicit job ID. |

Every command requires a **new unique** request ID (UUID recommended). Use a different request ID for every new command. Reopening the same command URL with the same request ID returns the same job rather than creating a duplicate.

Phone commands are asynchronous. A 202 response with accepted=true means only that the Worker queued the job. The client must retain job_id and poll /get=JOB_ID (typically every 2 seconds, with cache disabled) until status is completed or failed. Do not create a second command while the first is queued or running. AgentDroid sends an authenticated active-job heartbeat every ten seconds during remote work, persists each result before upload, and retries upload until Cloudflare confirms saved=true. The Worker treats an identical repeated result as an idempotent retry. A running phone job times out after ten minutes without an active-job heartbeat.

### Device-only endpoints

These routes require the device-token Authorization header and are used only by the paired Android app:

- POST /api/device/heartbeat — updates the phone's last_seen timestamp; include job_id while a phone command is running to refresh that job's execution timeout.
- POST /api/device/publish — publishes a completed local same-origin crawl into the specific active owner-approved session selected by the owner from device connection history. This does not create or approve a session and accepts crawl results only.
- POST /api/device/result — records a remote job's completed/failed result. Repeating an identical result after a lost acknowledgement returns saved=true.

### Headless button sequence

1. Call `headless_open` once with the target page URL encoded in `url_b64`.
2. Call `headless_snapshot` to receive the page title, visible text and available buttons.
3. Choose one exact visible button label from that snapshot. UTF-8 encode it as unpadded Base64URL and send it in `button_b64` using `headless_click`.
4. Read the returned post-click snapshot. Call `headless_snapshot` again when the next action needs a fresh button list.

Encode both target URLs and button labels as Base64URL (UTF-8, URL-safe alphabet, no `=` padding). Use this encoder:

    function toBase64Url(value) {
      const bytes = new TextEncoder().encode(value);
      let binary = "";
      for (const byte of bytes) binary += String.fromCharCode(byte);
      return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
    }

For a page at https://example.com/search?q=hello world, use `url_b64=` plus `toBase64Url("https://example.com/search?q=hello world")`. For a button labelled Continue, use `button_b64=` plus `toBase64Url("Continue")`. Base64URL is encoding, not encryption; do not put credentials, cookies or tokens in these parameters.

## 4. External-client privacy and safety requirements

This is an owner-authorized remote API, not an instruction prompt for an AI assistant. The owner is responsible for reviewing the privacy terms and data-handling practices of any third-party client before sharing a control URL or approving a request.

- Never place the Worker SETUP_CODE, device token, control URL or session URL in public material, source code, issue comments or untrusted prompts.
- A session URL is a bearer credential. Share it only with a client the owner has intentionally selected, and keep it out of logs and public reports.
- Page HTML, page text, diagnostics and logs can contain private information from the phone's current browser tab. Request only the minimum data needed, and do not access sensitive pages unless the owner explicitly authorizes that specific access.
- Do not send passwords, payment information, cookies, authentication headers, private URLs or other secrets to the hosted headless browser.
- The challenge confirms that the requester received the matching value; it does not prove the requester's identity, product, provider or policy compliance.
- The owner must approve each request only after verifying that they initiated it and understand what information or actions the client will access.
- Stop immediately after rejection, expiry, an unexpected hostname, an unfamiliar requester or any result that suggests an unapproved action.

## 5. Approval and rejection semantics

- Verification challenge: exactly 20 decimal digits, generated with a cryptographically secure random generator.
- Challenge lifetime: five minutes.
- Wrong-code allowance: five attempts; the request is then permanently rejected.
- **Accept this AI**: requires the exact 20-digit challenge. Grants that single session for 12 hours.
- **Reject this AI**: immediately marks that specific request as rejected. A rejected session token receives zero access, even if the requester has the original 12-digit URL.
- Rejected/expired tokens cannot be revived. A new URL opening is a new request and requires a new owner decision.
- Re-pairing the Android app with SETUP_CODE invalidates all old pending/approved sessions and queued/running jobs.
- There is no bypass or fallback from a failed approval.

The app's approval dialog shows the source IP, raw browser User-Agent and a best-effort reported requester-device label. The label is inferred from the User-Agent and may be absent, masked or spoofed; it is not identity proof and exact Android/iPhone models are not always exposed. The Signal settings screen links to **Connection history & blocked IPs**. It shows up to 100 recent requests with source IP, reported device, browser User-Agent, time and decision status. Separately, the paired AgentDroid handset reports its manufacturer, brand, model, device/product code, Android release/API level and app version to the Worker using the authenticated device token. That handset profile is shown in local history and approved-session status. AgentDroid does not collect a serial number, IMEI, MAC address or Android ID. The Blocked IPs tab lists owner-blocked addresses; each entry can be unblocked. Blocking an IP rejects its pending/approved sessions and prevents new requests from that IP. This is network-level filtering, not a person identity system; shared IPs, VPNs and carrier NAT can affect multiple users. An HTTP User-Agent is not identity proof. The owner must only accept when they intentionally initiated the matching connection.

## 6. Commands and safety boundaries

### Android phone commands
- crawl
- inspect
- audit
- diagnostics
- logs
- html

### Cloud headless commands
- headless_html (one-shot Quick Action)
- headless_markdown (one-shot Quick Action)
- headless_open
- headless_snapshot
- headless_click

No arbitrary shell, arbitrary JavaScript, native JavaScript bridge, password entry, payments, purchases, deletions, publishing, form submission, file access or unrestricted device control is exposed by ASUP.

Phone-side model automation is bounded to seven sequential browser-action steps per task. Each OpenAI Responses API reply is limited to two built-in tool calls and a bounded output budget. These limits reduce runaway work; the Android app still validates every action locally and can stop a task at any time.

The Android crawler is read-only: same-origin GET requests, at most five HTML pages and one link depth. It excludes external origins, forms, script/style content, hidden fields and common secret-bearing URL parameters.

## 7. HTML collection modes

- **html**: sanitized live DOM from the Android WebView currently open on the phone. It may reflect the phone's current logged-in browser session, so do not request sensitive page content unless the owner explicitly authorized it.
- **headless_html**: Cloudflare Browser Run managed Chrome renders the supplied public URL and captures the rendered document, including the head section after JavaScript execution. It has a clean anonymous context and does not use Android cookies.
- **headless_markdown**: managed Chrome renders the public URL and extracts Markdown.
- **headless_open / headless_snapshot / headless_click**: use a Puppeteer-controlled Browser Run session scoped to one approved ASUP connection. The browser stays available for up to 15 minutes of inactivity; the ASUP approval itself still expires after 12 hours. `headless_open` creates the page and lists buttons; `headless_snapshot` lists the current page's buttons; `headless_click` requires one exact, unique, visible button label encoded as Base64URL. Opening a different hostname creates a new guarded browser session and discards the previous site's page state. Browser Run hostname guardrails limit requests to that site's host/subdomains and common CDN hostnames.

The interactive command refuses ambiguous or hidden labels, disabled buttons, form buttons, submission controls and labels associated with consequential operations such as payment, purchase, delete, send, publish, authorization, approval, acceptance, rejection, cancellation, unsubscribe, password reset, verification, sign-out or account disconnection. It does not execute caller-supplied JavaScript or fill credentials. A normal-looking button can still have unexpected website behavior; inspect the page state and exercise owner judgment.

These modes do not retrieve server-side source files, provide complete Chrome DevTools Protocol network captures, expose source maps, or act as an authenticated browser session.

Worker headless results are limited to roughly 90 KB of rendered content and total stored job results to 250 KB. Android WebView HTML is truncated at about 30,000 characters. Always inspect the returned truncated flag.

Only request headless rendering for public HTTP/HTTPS destinations. Never send private URLs, intranet endpoints, cloud metadata addresses, credentials, cookies or authorization headers to the hosted headless service.

## 8. Pairing and deployment (owner only)

The HTTPS API server runs on Cloudflare Workers + D1. The Android app uses a reusable Java OkHttp 5.5.1 HTTPS client with strict DNS-hostname validation (no IP-literal hosts): it negotiates HTTP/2 (h2) with ALPN when the edge supports it and falls back to HTTP/1.1 when required. Android does not expose an inbound phone port; it makes authenticated outbound HTTPS requests only. The Worker is the server and exposes the documented ASUP routes; do not invent extra routes or create a local listening service. The Worker uses Cloudflare Browser Run with `@cloudflare/puppeteer` 2.0.0 and Node.js compatibility for persistent headless page sessions.

From bridge/cloudflare/:

1. Install tools: npm install.
2. Authenticate Wrangler: npx wrangler login.
3. Create database: npx wrangler d1 create agentdroid-signal.
4. Copy the returned database ID into wrangler.jsonc, replacing REPLACE_WITH_D1_DATABASE_ID.
5. Apply migrations: npx wrangler d1 migrations apply agentdroid-signal --remote.
6. Set a long random pairing secret: npx wrangler secret put SETUP_CODE. Use at least 24 characters. This value is not the 12-digit control code or 20-digit challenge.
7. Deploy: npx wrangler deploy.
8. Copy the HTTPS Worker base URL.
9. In AgentDroid > **Signal**, enter the Worker URL and SETUP_CODE.
10. Generate or manually enter exactly 12 decimal digits for the control code.
11. The 12-digit code is saved immediately when the owner generates or enters a valid code, before pairing, encrypted with Android Keystore-backed AES-GCM. The separate Worker SETUP_CODE is never stored by the app. Tap **Pair and activate private URL**; the app generates a fresh 256-bit device token and stores it encrypted with the same Android Keystore-backed storage. D1 stores a keyed HMAC digest of the control code and a SHA-256 digest of the device token. The authenticated app then publishes a limited handset profile (manufacturer/model, Android version and app version); it does not send a hardware-unique identifier. The code survives normal app closes and relaunches, but cannot survive uninstall, app-data clearing, device reset or loss of the Android Keystore key. Keep a recovery copy in a secure password manager.
12. Copy the generated /secret=12_DIGITS/ URL only when the owner intends to authorize a vetted external client. Treat the URL as a credential.
13. Keep AgentDroid open in the foreground while approving and running phone-side jobs.

Apply all D1 migrations in order: 0001_initial.sql, 0002_connection_approval.sql, 0003_request_history_blocklist.sql, 0004_device_profile.sql and 0005_headless_browser_sessions.sql. The Worker root is intentionally a generic 404. The Wrangler configuration enables the `nodejs_compat` compatibility flag required by the Puppeteer session workflow.

## 9. Browser JavaScript consent

- WebView JavaScript and DOM storage are disabled by default on every site.
- To use page inspection, the local agent, crawl or phone-side Signal page commands, the owner must tap the browser's **JS OFF** control and approve JavaScript for that exact HTTPS origin.
- Consent is held only for the current in-memory browser session and origin. Navigating to a different origin (or HTTP) disables JavaScript and DOM storage. The owner must approve the new origin separately.
- File access, content-provider access, file-URL cross-origin access, JavaScript-created windows, mixed content, third-party cookies, debugging and native JavaScript bridges remain disabled.
- Never enable JavaScript on a site you do not trust. Enabling site JavaScript lets the website run code with that origin's normal browser privileges; the default-off policy reduces exposure but does not make malicious pages safe.
- Remote phone-side page commands are rejected while page JavaScript is disabled; diagnostics and log commands do not require page access.

## 10. Android polling and hosting limits

AgentDroid polls while its MainActivity is foregrounded, approximately every six seconds. Polling is stopped when the Activity is paused. Bring the app to the foreground for approval dialogs and phone-side commands. Android may delay or suspend periodic background jobs; do not assume the phone can be controlled continuously while the app is killed or backgrounded.

Cloudflare Browser Run runs in Cloudflare's hosted Chrome, independently from the Android WebView. It is subject to the account's current usage limits. It is suitable for rendering public pages, not private authenticated pages.

## 10. Security details and failure handling

- The 12-digit code is a 40-bit decimal rendezvous code, not the command credential. Server-side keyed HMAC, per-IP throttling and owner approval are mandatory.
- The 20-digit approval code is challenge-bound to one request ID and expires quickly.
- The approved session token has 256 bits of randomness and is only accepted while its D1 record is approved and not expired.
- Device polling and result upload require a separate 256-bit device token.
- D1 stores credential digests, approval metadata, jobs, bounded result payloads and a limited Android handset profile—not plaintext control/device credentials or hardware-unique IDs.
- Worker responses include no-store and no-referrer headers. Avoid copying secret/session URLs into third-party pages.
- The headless renderer must never receive credentials or sensitive browser context.
- Do not mistake a challenge for proof of provider identity. Owner approval is the final authorization decision.

| Symptom | Meaning / action |
|---|---|
| Public root is 404 | Expected. Use the private control URL. |
| Control URL returns 404 | Wrong code or app has not been paired. Recheck the URL and pair the app. |
| Control URL returns awaiting_owner_approval | Normal first step. Tell the owner the 20-digit code and wait. |
| Session URL returns 202 | The owner has not approved yet. Do not send commands. |
| Session URL returns 403 / rejected | Owner denied this request. Stop; never reuse the token. |
| Session URL returns 410 | Challenge/session expired. A new connection attempt and approval are required. |
| App shows no approval dialog | Bring AgentDroid to foreground and check Worker URL/network/pairing. |
| Phone job remains queued | Device is not polling or not online. Open AgentDroid. |
| Headless job fails | Check Cloudflare Browser Run availability, public URL and usage limits. |
| Result is truncated | Request a narrower extraction. Never present it as complete. |

**Protocol identity:** AgentDroid Secret URL Protocol (ASUP), version 2 — mandatory per-session owner approval, connection history and IP blocklist.
