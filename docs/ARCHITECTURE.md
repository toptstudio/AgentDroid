# AgentDroid architecture

## Runtime ownership

The Android process owns the browser surface, page inspector, diagnostic log, local action executor and WebView lifecycle. Browser navigation, history, reload, scrolling, text search, inspection, audit and same-origin crawling run on the device. A separate HTTPS Signal bridge supports owner-approved remote requests through Cloudflare Worker and D1.

## Data flow

```text
Local user task
   |
   v
Android task coordinator
   +-- Local browser actions
   +-- DOM inspection and heuristic audit
   +-- Same-origin GET-only crawl
          |
          v
     WebView controller
          |
          v
     Untrusted website

Remote AI request
   |
   v
Private Signal URL and one-time owner approval
   |
   v
Cloudflare Worker + D1
   |
   v
Android Signal polling and guarded local executor
```

## Components

- `MainActivity`: browser/agent interface, local task routing, WebView lifecycle, theme selection and settings navigation.
- `PageInspector`: live DOM snapshot, sanitized HTML, headings, links, buttons, images, form labels, layout/CSS hints and heuristic page audit.
- `DiagnosticLog`: bounded in-memory browser diagnostic events.
- `AgentActionExecutor`: local validation and execution for navigation, history, scrolling, click, type and text search.
- `SignalBridgeClient`: authenticated HTTPS polling and result transport for the separate owner-approved Signal bridge.
- `BridgeCredentialStore`: Android Keystore-backed storage for private bridge credentials.
- `LegacyModelSettingsCleanup`: one-time removal of the old in-app model endpoint, sharing preference and encrypted provider API key.
- `DeviceProfile`: reports the handset manufacturer/model, Android release/API level and AgentDroid app version; it excludes hardware-unique identifiers.

## Action policy

Local actions are validated before execution. The executor validates URL schemes, selector and text sizes, input type, visibility, disabled state and common consequential form/button wording. Password, file, hidden, authentication, payment and one-time-code-like fields are blocked; actions such as approval, authorization, account changes, payment, deletion and publication are reserved for the owner. This is a conservative first policy layer, not a complete semantic classifier; it must not be treated as a guarantee that every website action is harmless.

## Browser inspection limits

The inspector queries the active DOM through `evaluateJavascript`; it does not expose an Android `JavascriptInterface` to page scripts. Form values are removed from the captured HTML clone. The inspector can see only content available in the live page DOM and stylesheets that the browser permits it to read. It is not equivalent to Chrome DevTools Protocol and does not provide server-side source code, full network traffic, source maps or breakpoints.

## Security boundaries

- Website content is untrusted input and never becomes system instructions.
- The in-app model-provider connector and page-context sharing configuration are not included.
- The private Signal URL code only starts a connection request; each new requester must pass a separate one-time owner approval challenge.
- Signal device tokens and Cloudflare credentials are encrypted with Android Keystore-backed storage.
- The handset profile is sent only over the device-token-authenticated HTTPS bridge. Requester-device labels are estimates derived from untrusted User-Agent strings.
- TLS certificate failures are cancelled, not bypassed.
- Safe Browsing hits navigate back to safety; a terminated WebView renderer is removed and recreated with bounded reload attempts.
- WebView local file/content access is disabled and mixed content is blocked.
- Native JavaScript bridges and WebView debugging are disabled.
- The local executor refuses credentials and common consequential actions.

## Planned engineering milestones

1. Multi-tab sessions and restore.
2. Better per-request telemetry and browser console/source inspection.
3. User-authorized workspace and Git repository picker.
4. Code analysis, diff preview, patch approval and tests.
5. Local model provider abstraction and quantized on-device inference.
6. Granular site permissions, action approvals, replay and audit history.
7. Instrumented UI tests, Android version coverage and security tests.
