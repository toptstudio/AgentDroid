#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"

if grep -RIn --include='*.java' 'addJavascriptInterface' "$ROOT/src"; then
    echo 'A native JavaScript interface must not be exposed to untrusted browser pages.' >&2
    exit 1
fi
if grep -RIn --include='*.java' 'setWebContentsDebuggingEnabled(true)' "$ROOT/src"; then
    echo 'WebView debugging must remain disabled in production builds.' >&2
    exit 1
fi
if grep -RIn --include='*.java' 'setJavaScriptEnabled(true)' "$ROOT/src"; then
    echo 'WebView JavaScript must not be enabled unconditionally.' >&2
    exit 1
fi
if grep -RIn --include='*.java' -E 'loadDataWithBaseURL[(]|document[.]write[(]|innerHTML[[:space:]]*=' "$ROOT/src"; then
    echo 'Untrusted content must not be written into an HTML execution context.' >&2
    exit 1
fi
if grep -RIn --include='*.java' 'handler\.proceed()' "$ROOT/src"; then
    echo 'TLS certificate errors must never be bypassed.' >&2
    exit 1
fi
if grep -RIn --include='*.java' -E 'AES/(CBC|ECB)/|DES/|MD5|SHA-1' "$ROOT/src"; then
    echo 'A weak cryptographic primitive was found.' >&2
    exit 1
fi

bash "$ROOT/scripts/check-version-consistency.sh"

printf 'Source policy checks passed.\n'
