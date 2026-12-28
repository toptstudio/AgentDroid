# Architecture

## Runtime ownership

The Android process owns the browser surface, page inspector, local diagnostic event log, action executor, model connector and encrypted provider credentials. The model proposes a bounded action; Android validates and executes the supported operation, then gathers a fresh page snapshot before requesting another step.

## Data flow

```text
User task
   │
   ▼
Android agent coordinator
   ├── Local page inspection and heuristics
   ├── Optional model request (only after explicit context-sharing consent)
   └── Action validation and policy checks
          │
          ▼
     WebView controller
          │
          ▼
     Untrusted web page
          │
          └── sanitized snapshot + browser diagnostics ──► agent coordinator
```

## Supported model actions

`navigate`, `back`, `forward`, `reload`, `scroll_down`, `scroll_up`, `click`, `type`, `find_text`, `inspect`, `done` and `ask_user`.

The executor checks URL schemes, bounds selector/text sizes, refuses password/file-like inputs and blocks controls whose labels or attributes suggest consequential actions. This is a conservative first pass, not a complete semantic security classifier.

## Browser inspector

The inspector uses `evaluateJavascript` to query the active DOM and returns a JSON snapshot. Before capturing markup, it clones the document and removes value attributes and textarea contents from form fields. No `JavascriptInterface` object is exposed to page scripts. The snapshot is capped to bound request size.

Browser diagnostics are collected from WebView navigation callbacks and JavaScript console messages. They are not equivalent to the full Chrome DevTools Protocol and do not expose all request/response bodies, timing data, source maps or breakpoints.

## Security boundaries

- Website content is untrusted input and is never treated as system instructions.
- The model endpoint receives page context only after the user explicitly enables sharing.
- Provider credentials are encrypted with Android Keystore-backed AES-GCM.
- TLS errors are cancelled, not bypassed.
- The initial executor refuses sensitive fields and high-impact actions.
- CI runs CodeQL with `security-extended` queries and source policy checks.

## Next engineering milestones

1. Multi-tab browser sessions and session restore.
2. Better request telemetry and console/source inspection.
3. Workspace picker for user-authorized source folders and Git repositories.
4. Java-based code analysis, diff preview, patch application and test runner.
5. On-device model provider abstraction and quantized local model support.
6. Permission ledger, per-site controls, approval queue, action replay and audit history.
7. Instrumented UI, device compatibility and security testing.
