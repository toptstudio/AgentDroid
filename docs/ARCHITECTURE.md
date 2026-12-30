# AgentDroid architecture

## Runtime ownership

The Android process owns the browser surface, page inspector, diagnostic log, action executor, optional model connector and encrypted provider credentials. The model proposes one bounded action at a time. Android validates that action, executes it locally, then obtains a fresh page snapshot before requesting another step.

## Data flow

```text
User task
   |
   v
Android task coordinator
   +-- Local page inspection and heuristics
   +-- Optional model request (only after explicit consent)
   +-- Action allowlist and policy checks
          |
          v
     WebView controller
          |
          v
     Untrusted website
          |
          +-- Sanitized page snapshot and browser diagnostics
                  |
                  v
             Android agent coordinator
```

## Components

- `MainActivity`: browser/agent interface, WebView lifecycle (including renderer recovery and Safe Browsing handling), settings and task orchestration.
- `PageInspector`: live DOM snapshot, sanitized HTML, headings, links, buttons, images, form labels, layout/CSS hints and heuristic page audit.
- `DiagnosticLog`: bounded in-memory browser diagnostic events.
- `AgentActionExecutor`: local validation and execution for navigation, history, scrolling, click, type and text search.
- `CloudModelClient`: optional OpenAI Responses API with bounded web-search tool calls and output, explicit incomplete/refusal handling, plus Chat Completions compatibility, timeouts, bounded response bodies and HTTPS enforcement for remote endpoints.
- `SecretStore`: API-key storage using an Android Keystore key and AES-GCM authenticated encryption.
- `DeviceProfile`: reports the handset manufacturer/model, Android release/API level and AgentDroid app version; it excludes hardware-unique identifiers.

## Action policy

Supported model actions are `navigate`, `back`, `forward`, `reload`, `scroll_down`, `scroll_up`, `click`, `type`, `find_text`, `inspect`, `done` and `ask_user`.

The local executor validates URL schemes, selector and text sizes, input type, visibility, disabled state and common consequential form/button wording. Password, file, hidden, authentication, payment and one-time-code-like fields are blocked; actions such as approval, authorization, account changes, payment, deletion and publication are reserved for the owner. This is a conservative first policy layer, not a complete semantic classifier; it must not be treated as a guarantee that every website action is harmless.

## Browser inspection limits

The inspector queries the active DOM through `evaluateJavascript`; it does not expose an Android `JavascriptInterface` to page scripts. Form values are removed from the captured HTML clone. The resulting snapshot is bounded before any optional cloud-model request.

The inspector can see only content available in the live page DOM and stylesheets that the browser permits it to read. It is not equivalent to Chrome DevTools Protocol and does not provide server-side source code, full network traffic, source maps or breakpoints.

## Security boundaries

- Website content is untrusted input and never becomes system instructions.
- Page context is shared with a cloud model only after the user explicitly enables the setting, confirms its warning and saves it; `MainActivity` checks the preference before every model step.
- The Android handset profile is sent only over the device-token-authenticated HTTPS bridge. Remote requester device labels are derived from untrusted User-Agent strings and are shown as estimates.
- Provider credentials are encrypted with Android Keystore AES-GCM.
- Remote model endpoints must use HTTPS; plain HTTP is restricted to a loopback endpoint with no API key.
- TLS certificate failures are cancelled, not bypassed.
- Safe Browsing hits navigate back to safety; a terminated WebView renderer is removed and recreated with bounded reload attempts.
- WebView local file/content access is disabled and mixed content is blocked.
- Native JavaScript bridges and WebView debugging are disabled.
- The initial executor refuses credentials and common consequential actions.

## Planned engineering milestones

1. Multi-tab sessions and restore.
2. Better per-request telemetry and browser console/source inspection.
3. User-authorized workspace and Git repository picker.
4. Code analysis, diff preview, patch approval and tests.
5. Local model provider abstraction and quantized on-device inference.
6. Granular site permissions, action approvals, replay and audit history.
7. Instrumented UI tests, Android version coverage and security tests.
