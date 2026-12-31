import puppeteer, { type BrowserWorker } from "@cloudflare/puppeteer";

interface Env {
  DB: any;
  BROWSER: BrowserWorker & { quickAction(action: "content" | "markdown", options: Record<string, unknown>): Promise<Response> };
  SETUP_CODE: string;
}

const JSON_HEADERS = {
  "content-type": "application/json; charset=utf-8",
  "cache-control": "no-store, no-cache, must-revalidate",
  "pragma": "no-cache",
  "referrer-policy": "no-referrer",
  "x-content-type-options": "nosniff",
  "x-robots-tag": "noindex, nofollow, noarchive"
};

const PHONE_COMMANDS = new Set(["crawl", "inspect", "audit", "diagnostics", "logs", "html"]);
const HEADLESS_COMMANDS: Record<string, "content" | "markdown"> = {
  headless_html: "content",
  headless_markdown: "markdown"
};
const MAX_RESULT_BYTES = 250_000;
const APPROVAL_TTL_MS = 5 * 60 * 1000;
const SESSION_TTL_MS = 12 * 60 * 60 * 1000;
const HEADLESS_IDLE_MS = 15 * 60 * 1000;
const HEADLESS_LOCK_MS = 90 * 1000;
const HEADLESS_SESSION_COMMANDS = new Set(["headless_open", "headless_snapshot", "headless_click"]);

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), { status, headers: JSON_HEADERS });
}

function noContent(): Response {
  return new Response(null, { status: 204, headers: { "cache-control": "no-store" } });
}

function bytesToHex(bytes: ArrayBuffer): string {
  return Array.from(new Uint8Array(bytes), (b) => b.toString(16).padStart(2, "0")).join("");
}

async function sha256(value: string): Promise<string> {
  return bytesToHex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value)));
}

async function hmac(env: Env, value: string): Promise<string> {
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(env.SETUP_CODE),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  return bytesToHex(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(value)));
}

function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

function validControlCode(value: string): boolean {
  return /^\d{12}$/.test(value);
}

function validRequestId(value: string): boolean {
  return /^[A-Za-z0-9_-]{12,80}$/.test(value);
}

function randomDigits(length: number): string {
  let result = "";
  const bytes = new Uint8Array(64);
  while (result.length < length) {
    crypto.getRandomValues(bytes);
    for (const value of bytes) {
      if (value >= 250) continue;
      result += String(value % 10);
      if (result.length === length) break;
    }
  }
  return result;
}

function randomSessionToken(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  let binary = "";
  for (const value of bytes) binary += String.fromCharCode(value);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function bearer(request: Request): string {
  const value = request.headers.get("Authorization") || "";
  return value.startsWith("Bearer ") ? value.slice(7).trim() : "";
}

function clipUtf8(value: string, maxBytes: number): string {
  const encoder = new TextEncoder();
  let output = "";
  let used = 0;
  for (const character of value) {
    const size = encoder.encode(character).length;
    if (used + size > maxBytes) break;
    output += character;
    used += size;
  }
  return output;
}

function profileText(value: unknown, maxLength = 80): string {
  return String(value ?? "").replace(/[\r\n\t]/g, " ").trim().slice(0, maxLength);
}

function cleanDeviceProfile(value: any): Record<string, string | number> {
  const sdk = Number(value?.android_sdk);
  const versionCode = Number(value?.app_version_code);
  return {
    manufacturer: profileText(value?.manufacturer),
    brand: profileText(value?.brand),
    model: profileText(value?.model),
    device: profileText(value?.device),
    product: profileText(value?.product),
    android_release: profileText(value?.android_release, 32),
    android_sdk: Number.isFinite(sdk) ? Math.max(0, Math.min(999, Math.trunc(sdk))) : 0,
    app_version: profileText(value?.app_version, 32),
    app_version_code: Number.isFinite(versionCode) ? Math.max(0, Math.trunc(versionCode)) : 0
  };
}

function storedDeviceProfile(value: unknown): Record<string, string | number> {
  try { return cleanDeviceProfile(JSON.parse(String(value || "{}"))); }
  catch { return cleanDeviceProfile({}); }
}

function identifyRequesterDevice(userAgent: string): string {
  const ua = String(userAgent || "");
  if (/\bAndroid\b/i.test(ua)) {
    const match = /Android\s+[^;)]+;\s*([^;)]+)/i.exec(ua);
    const model = match ? match[1].replace(/\s+Build\/.*$/i, "").replace(/[^A-Za-z0-9 ._()+-]/g, "").trim() : "";
    if (model && !/^(k|wv|mobile|unknown|linux)$/i.test(model)) return "Android · " + model.slice(0, 60);
    return "Android device (model not exposed by browser)";
  }
  if (/\biPad\b/i.test(ua)) return "iPad (exact model not exposed)";
  if (/\biPhone\b/i.test(ua)) return "iPhone (exact model not exposed)";
  if (/\bWindows NT\b/i.test(ua)) return "Windows device";
  if (/\bCrOS\b/i.test(ua)) return "ChromeOS device";
  if (/\bMacintosh\b|\bMac OS X\b/i.test(ua)) return "Mac";
  if (/\bLinux\b/i.test(ua)) return "Linux device";
  if (/bot|crawler|spider/i.test(ua)) return "Automated client (reported User-Agent)";
  return "Unknown device";
}

function safePublicUrl(value: string): URL | null {
  try {
    const url = new URL(value);
    if (url.protocol !== "https:" && url.protocol !== "http:") return null;
    if (url.username || url.password || !url.hostname) return null;
    if (url.port && url.port !== "80" && url.port !== "443") return null;
    const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, "");
    if (host.includes(":") || !host.includes(".") || /^[0-9.]+$/.test(host) || /^0x[0-9a-f]+$/i.test(host)) return null;
    if (host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local")
      || host === "metadata.google.internal" || host === "169.254.169.254"
      || host === "127.0.0.1" || host === "0.0.0.0"
      || /^10\./.test(host) || /^192\.168\./.test(host)
      || /^172\.(1[6-9]|2\d|3[01])\./.test(host)
      || /^169\.254\./.test(host)) return null;
    return url;
  } catch {
    return null;
  }
}

async function failedAttempt(request: Request, env: Env): Promise<boolean> {
  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const ipHash = await hmac(env, "ip:" + ip);
  const now = Date.now();
  const row = await env.DB.prepare(
    "INSERT INTO auth_limits (ip_hash, window_started, attempts) VALUES (?, ?, 1) " +
    "ON CONFLICT(ip_hash) DO UPDATE SET " +
    "attempts = CASE WHEN ? - window_started >= 300000 THEN 1 ELSE attempts + 1 END, " +
    "window_started = CASE WHEN ? - window_started >= 300000 THEN ? ELSE window_started END " +
    "RETURNING attempts"
  ).bind(ipHash, now, now, now, now).first();
  return Number(row?.attempts || 0) > 10;
}

async function authorizeControl(request: Request, env: Env, code: string): Promise<any | null> {
  if (!env.SETUP_CODE || env.SETUP_CODE.length < 24) return { configurationError: true };
  const config = await env.DB.prepare(
    "SELECT control_hash, device_hash, last_seen FROM bridge_config WHERE id = 1"
  ).first();
  if (!config) return null;
  const supplied = await hmac(env, "control:" + code);
  if (!constantTimeEqual(supplied, String(config.control_hash))) {
    if (await failedAttempt(request, env)) return { rateLimited: true };
    return null;
  }
  return config;
}

async function authorizeDevice(request: Request, env: Env): Promise<boolean> {
  const token = bearer(request);
  if (!/^[a-f0-9]{64}$/i.test(token)) return false;
  const config = await env.DB.prepare(
    "SELECT device_hash FROM bridge_config WHERE id = 1"
  ).first();
  if (!config) return false;
  return constantTimeEqual(await sha256(token), String(config.device_hash));
}

async function createApproval(request: Request, env: Env): Promise<Response> {
  const now = Date.now();
  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const ipHash = await hmac(env, "ip:" + ip);
  const recent = await env.DB.prepare(
    "SELECT COUNT(*) AS total FROM approval_requests WHERE requester_ip_hash = ? AND created_at > ?"
  ).bind(ipHash, now - 10 * 60 * 1000).first();
  if (Number(recent?.total || 0) >= 10) return json({ error: "Too many connection attempts from this network. Try again later." }, 429);

  const pending = await env.DB.prepare(
    "SELECT COUNT(*) AS total FROM approval_requests " +
    "WHERE status = 'pending' AND expires_at > ? AND requester_ip_hash != ?"
  ).bind(now, ipHash).first();
  if (Number(pending?.total || 0) >= 5) return json({ error: "There are already several pending connection approvals. Review them in AgentDroid first." }, 429);

  const approvalId = crypto.randomUUID();
  const challenge = randomDigits(20);
  const sessionToken = randomSessionToken();
  const challengeHash = await hmac(env, "challenge:" + approvalId + ":" + challenge);
  const sessionHash = await sha256(sessionToken);
  const userAgent = (request.headers.get("User-Agent") || "Unknown browser").slice(0, 140);
  const blocked = await env.DB.prepare("SELECT ip_hash FROM blocked_requesters WHERE ip_hash = ?").bind(ipHash).first();
  if (blocked) return json({ error: "This requester network is blocked by the device owner." }, 403);
  const expireOlderSameIp = env.DB.prepare(
    "UPDATE approval_requests SET status = 'expired', decision_at = ? " +
    "WHERE requester_ip_hash = ? AND status = 'pending' AND expires_at > ?"
  ).bind(now, ipHash, now);
  const insertLatest = env.DB.prepare(
    "INSERT INTO approval_requests " +
    "(approval_id, challenge_hash, session_hash, status, created_at, expires_at, session_expires_at, decision_at, attempts, requester_ip_hash, requester_agent, requester_ip) " +
    "VALUES (?, ?, ?, 'pending', ?, ?, NULL, NULL, 0, ?, ?, ?)"
  ).bind(approvalId, challengeHash, sessionHash, now, now + APPROVAL_TTL_MS, ipHash, userAgent, ip);
  await env.DB.batch([expireOlderSameIp, insertLatest]);

  return json({
    status: "awaiting_owner_approval",
    access: false,
    approval_id: approvalId,
    verification_code: challenge,
    expires_at: new Date(now + APPROVAL_TTL_MS).toISOString(),
    expires_in_seconds: Math.floor(APPROVAL_TTL_MS / 1000),
    session_url: new URL("/session=" + sessionToken + "/", request.url).toString(),
    requester_device: identifyRequesterDevice(userAgent),
    instructions: "Enter the exact 20-digit verification_code in AgentDroid's pending connection dialog, then choose Accept this AI. Reject this AI to permanently deny this request. The 12-digit control code alone grants no access."
  });
}

async function findApprovedSession(env: Env, token: string): Promise<any | null> {
  if (!/^[A-Za-z0-9_-]{43}$/.test(token)) return null;
  const sessionHash = await sha256(token);
  return env.DB.prepare(
    "SELECT approval_id, status, expires_at, session_expires_at " +
    "FROM approval_requests WHERE session_hash = ?"
  ).bind(sessionHash).first();
}

async function sessionStatus(env: Env, token: string): Promise<{ row: any | null; response: Response | null }> {
  const row = await findApprovedSession(env, token);
  if (!row) return { row: null, response: json({ error: "Unknown session." }, 404) };
  const now = Date.now();
  if (row.status === "pending" && Number(row.expires_at) <= now) {
    await env.DB.prepare(
      "UPDATE approval_requests SET status = 'expired' WHERE approval_id = ? AND status = 'pending'"
    ).bind(row.approval_id).run();
    await closeHeadlessSession(env, String(row.approval_id));
    return { row, response: json({ access: false, status: "expired" }, 410) };
  }
  if (row.status === "rejected") {
    await closeHeadlessSession(env, String(row.approval_id));
    return { row, response: json({ access: false, status: "rejected" }, 403) };
  }
  if (row.status === "expired") {
    await closeHeadlessSession(env, String(row.approval_id));
    return { row, response: json({ access: false, status: "expired" }, 410) };
  }
  if (row.status === "pending") {
    return { row, response: json({ access: false, status: "awaiting_owner_approval", approval_id: row.approval_id }, 202) };
  }
  if (row.status !== "approved" || !row.session_expires_at || Number(row.session_expires_at) <= now) {
    if (row.status === "approved") {
      await env.DB.prepare(
        "UPDATE approval_requests SET status = 'expired' WHERE approval_id = ? AND status = 'approved'"
      ).bind(row.approval_id).run();
      await closeHeadlessSession(env, String(row.approval_id));
    }
    return { row, response: json({ access: false, status: "session_expired" }, 410) };
  }
  return { row, response: null };
}

async function createPhoneJob(env: Env, approvalId: string, command: string, requestId: string): Promise<any> {
  await env.DB.prepare(
    "INSERT OR IGNORE INTO jobs " +
    "(job_id, approval_id, request_id, command, payload_json, status, result_json, error_text, created_at, updated_at) " +
    "VALUES (?, ?, ?, ?, ?, 'queued', NULL, NULL, ?, ?)"
  ).bind(crypto.randomUUID(), approvalId, requestId, command, JSON.stringify({ target: "current_tab" }), Date.now(), Date.now()).run();
  return env.DB.prepare(
    "SELECT job_id, request_id, command, status, created_at, updated_at FROM jobs WHERE request_id = ? AND approval_id = ?"
  ).bind(requestId, approvalId).first();
}

function decodeBase64UrlUtf8(value: string, maxBytes = 160): string | null {
  if (!value || value.length > Math.ceil(maxBytes * 4 / 3) + 8) return null;
  let base64 = "";
  for (let i = 0; i < value.length; i++) {
    const ch = value.charAt(i);
    if ((ch >= "A" && ch <= "Z") || (ch >= "a" && ch <= "z")
      || (ch >= "0" && ch <= "9")) {
      base64 += ch;
    } else if (ch === "-") {
      base64 += "+";
    } else if (ch === "_") {
      base64 += "/";
    } else {
      return null;
    }
  }
  if (base64.length % 4 === 1) return null;
  while (base64.length % 4 !== 0) base64 += "=";
  try {
    const binary = atob(base64);
    if (binary.length === 0 || binary.length > maxBytes) return null;
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
    const decoded = new TextDecoder("utf-8", { fatal: true }).decode(bytes).trim();
    if (!decoded || decoded.length > maxBytes) return null;
    for (let i = 0; i < decoded.length; i++) {
      if (decoded.charCodeAt(i) < 32 || decoded.charCodeAt(i) === 127) return null;
    }
    return decoded;
  } catch {
    return null;
  }
}

function decodeHeadlessUrl(searchParams: URLSearchParams): URL | null {
  const encoded = searchParams.get("url_b64") || "";
  const decoded = decodeBase64UrlUtf8(encoded, 2048);
  if (!decoded) return null;
  return safePublicUrl(decoded);
}

function hasBlockedButtonIntent(label: string): boolean {
  const blocked = new Set([
    "pay", "purchase", "buy", "order", "delete", "remove", "send", "submit",
    "transfer", "checkout", "publish", "post", "unsubscribe", "revoke",
    "authorize", "approve", "accept", "reject", "confirm", "payment",
    "withdraw", "upgrade", "subscribe", "sign", "logout", "disconnect",
    "cancel", "reset", "verify", "block", "unblock"
  ]);
  let token = "";
  const normalized = label.toLowerCase();
  for (let i = 0; i <= normalized.length; i++) {
    const ch = i === normalized.length ? " " : normalized.charAt(i);
    const isWord = (ch >= "a" && ch <= "z") || (ch >= "0" && ch <= "9");
    if (isWord) {
      token += ch;
    } else if (token) {
      if (blocked.has(token)) return true;
      token = "";
    }
  }
  return false;
}

async function acquireHeadlessLock(env: Env, approvalId: string): Promise<any | null> {
  const now = Date.now();
  await env.DB.prepare(
    "INSERT OR IGNORE INTO headless_browser_sessions " +
    "(approval_id, browser_session_id, current_url, last_used_at, expires_at, lock_until) " +
    "VALUES (?, NULL, '', ?, ?, 0)"
  ).bind(approvalId, now, now + HEADLESS_IDLE_MS).run();
  return env.DB.prepare(
    "UPDATE headless_browser_sessions SET lock_until = ?, last_used_at = ? " +
    "WHERE approval_id = ? AND lock_until <= ? " +
    "RETURNING browser_session_id, current_url"
  ).bind(now + HEADLESS_LOCK_MS, now, approvalId, now).first();
}

async function releaseHeadlessLock(
  env: Env,
  approvalId: string,
  browserSessionId: string | null,
  currentUrl: string
): Promise<void> {
  const now = Date.now();
  await env.DB.prepare(
    "UPDATE headless_browser_sessions SET browser_session_id = ?, current_url = ?, " +
    "last_used_at = ?, expires_at = ?, lock_until = 0 WHERE approval_id = ?"
  ).bind(browserSessionId, currentUrl.slice(0, 2048), now, now + HEADLESS_IDLE_MS, approvalId).run();
}

async function openHeadlessBrowser(
  env: Env,
  storedSessionId: string | null,
  storedUrl: string,
  target: URL | null
): Promise<any> {
  if (storedSessionId && target) {
    let storedHost = "";
    try { storedHost = new URL(storedUrl).hostname.toLowerCase(); } catch { }
    if (storedHost && storedHost !== target.hostname.toLowerCase()) {
      try {
        const previous = await puppeteer.connect(env.BROWSER, storedSessionId);
        await previous.close();
      } catch {
      }
      storedSessionId = null;
    }
  }
  if (storedSessionId) {
    try {
      return await puppeteer.connect(env.BROWSER, storedSessionId);
    } catch {
      if (!target) {
        throw new Error("The headless browser session expired. Reopen the page with headless_open.");
      }
    }
  }
  if (!target) {
    throw new Error("No headless browser session exists. Call headless_open with a Base64URL-encoded public URL first.");
  }
  const host = target.hostname.toLowerCase();
  const guardrails = {
    allowedDomains: [host, "*." + host],
    allowedDomainSets: ["common-cdns"]
  };
  return puppeteer.launch(env.BROWSER, {
    keep_alive: HEADLESS_IDLE_MS,
    guardrails
  });
}

async function attachPublicRequestGuard(page: any): Promise<void> {
  page.on("request", (request: any) => {
    const destination = safePublicUrl(request.url());
    const operation = destination ? request.continue() : request.abort();
    void operation.catch(() => undefined);
  });
  await page.setRequestInterception(true);
  page.setDefaultNavigationTimeout(25_000);
  page.setDefaultTimeout(12_000);
}

async function readHeadlessState(page: any): Promise<any> {
  const encoded = await page.evaluate(() => JSON.stringify({
    title: document.title || "",
    url: location.href,
    text: (document.body?.innerText || "").slice(0, 12_000),
    buttons: Array.from(document.querySelectorAll("button, [role='button'], input[type='button'], input[type='submit']"))
      .slice(0, 80)
      .map((element: any) => {
        const style = window.getComputedStyle(element);
        const rect = element.getBoundingClientRect();
        return {
          label: String(element.getAttribute("aria-label") || element.innerText
            || element.textContent || element.value || element.getAttribute("title") || "")
            .split(/\s+/).filter(Boolean).join(" ").slice(0, 160),
          disabled: Boolean(element.disabled) || element.getAttribute("aria-disabled") === "true",
          visible: Boolean(rect.width && rect.height) && style.display !== "none"
            && style.visibility !== "hidden" && Number(style.opacity || "1") > 0,
          in_form: Boolean(element.closest("form")),
          type: String(element.getAttribute("type") || "").toLowerCase(),
          tag: String(element.tagName || "").toLowerCase()
        };
      })
  }));
  return JSON.parse(String(encoded || "{}"));
}

async function closeHeadlessSession(env: Env, approvalId: string): Promise<void> {
  const row = await env.DB.prepare(
    "SELECT browser_session_id FROM headless_browser_sessions WHERE approval_id = ?"
  ).bind(approvalId).first();
  await env.DB.prepare("DELETE FROM headless_browser_sessions WHERE approval_id = ?").bind(approvalId).run();
  const sessionId = row?.browser_session_id ? String(row.browser_session_id) : "";
  if (!sessionId) return;
  try {
    const browser = await puppeteer.connect(env.BROWSER, sessionId);
    await browser.close();
  } catch {
  }
}

async function closeAllHeadlessSessions(env: Env): Promise<void> {
  const rows = await env.DB.prepare(
    "SELECT approval_id FROM headless_browser_sessions"
  ).all();
  for (const row of rows.results || []) {
    await closeHeadlessSession(env, String(row.approval_id));
  }
}

async function runHeadlessSession(
  env: Env,
  approvalId: string,
  job: any,
  command: string,
  target: URL | null,
  buttonLabel: string | null
): Promise<void> {
  let browser: any = null;
  let browserSessionId: string | null = null;
  let currentUrl = "";
  try {
    const lock = await acquireHeadlessLock(env, approvalId);
    if (!lock) throw new Error("A headless browser action is already running for this approved connection. Retry with a new request ID.");
    browserSessionId = lock.browser_session_id ? String(lock.browser_session_id) : null;
    try {
      currentUrl = String(lock.current_url || "");
      browser = await openHeadlessBrowser(env, browserSessionId, currentUrl, target);
      browserSessionId = String(browser.sessionId());
      const retained = await env.DB.prepare(
        "UPDATE headless_browser_sessions SET browser_session_id = ?, last_used_at = ? " +
        "WHERE approval_id = ? AND lock_until > ? RETURNING approval_id"
      ).bind(browserSessionId, Date.now(), approvalId, Date.now()).first();
      if (!retained) {
        await browser.close();
        browser = null;
        browserSessionId = null;
        throw new Error("This approved browser session was revoked while starting. Open a new approved connection.");
      }
      const pages = await browser.pages();
      const page = pages.length ? pages[0] : await browser.newPage();
      await attachPublicRequestGuard(page);

      if (command === "headless_open") {
        if (!target) throw new Error("headless_open requires a valid public HTTP or HTTPS URL.");
        await page.goto(target.toString(), { waitUntil: "domcontentloaded", timeout: 25_000 });
      } else if (command === "headless_snapshot") {
        if (!browserSessionId || page.url() === "about:blank") {
          throw new Error("No headless page is open. Call headless_open with a public URL first.");
        }
      } else if (command === "headless_click") {
        if (!buttonLabel) throw new Error("Provide button_b64 as Base64URL-encoded UTF-8 button text.");
        if (!browserSessionId || page.url() === "about:blank") {
          throw new Error("No headless page is open. Call headless_open with a public URL first.");
        }
        const elements = await page.$("button, [role='button'], input[type='button'], input[type='submit']");
        const matches: Array<{ element: any; meta: any }> = [];
        for (const element of elements) {
          const raw = await element.evaluate((node: any) => JSON.stringify({
            label: String(node.getAttribute("aria-label") || node.innerText
              || node.textContent || node.value || node.getAttribute("title") || "")
              .split(/\s+/).filter(Boolean).join(" ").slice(0, 160),
            disabled: Boolean(node.disabled) || node.getAttribute("aria-disabled") === "true",
            visible: (() => {
              const style = window.getComputedStyle(node);
              const rect = node.getBoundingClientRect();
              return Boolean(rect.width && rect.height) && style.display !== "none"
                && style.visibility !== "hidden" && Number(style.opacity || "1") > 0;
            })(),
            in_form: Boolean(node.closest("form")),
            type: String(node.getAttribute("type") || "").toLowerCase()
          }));
          let meta: any = null;
          try { meta = JSON.parse(String(raw || "{}")); } catch { meta = null; }
          if (meta && meta.label === buttonLabel && meta.visible) matches.push({ element, meta });
        }
        if (matches.length === 0) throw new Error("No visible button has that exact label. Run headless_snapshot and use one of its button labels.");
        if (matches.length > 1) throw new Error("More than one visible button has that label. Use a more specific button name or CSS selector in a later version.");
        const match = matches[0];
        if (match.meta.disabled) throw new Error("That button is disabled.");
        if (match.meta.in_form || match.meta.type === "submit" || match.meta.type === "image" || match.meta.type === "reset") {
          throw new Error("Form and submission buttons cannot be clicked by the headless agent.");
        }
        if (hasBlockedButtonIntent(buttonLabel)) {
          throw new Error("That button label suggests a consequential action and requires the owner to use the website directly.");
        }
        const navigation = page.waitForNavigation({ waitUntil: "domcontentloaded", timeout: 8_000 }).catch(() => null);
        await match.element.click({ timeout: 8_000 });
        await Promise.race([navigation, new Promise((resolve) => setTimeout(resolve, 900))]);
      }

      currentUrl = page.url();
      const snapshot = await readHeadlessState(page);
      const result = {
        mode: "cloud-headless-browser-session",
        command,
        action: command === "headless_click" ? "button_clicked" : command === "headless_open" ? "page_opened" : "snapshot",
        url: currentUrl,
        title: String(snapshot.title || "").slice(0, 300),
        text: clipUtf8(String(snapshot.text || ""), 12_000),
        buttons: Array.isArray(snapshot.buttons) ? snapshot.buttons.slice(0, 80) : [],
        button_clicked: command === "headless_click" ? buttonLabel : null,
        session_idle_expires_in_seconds: Math.floor(HEADLESS_IDLE_MS / 1000)
      };
      const bytes = new TextEncoder().encode(JSON.stringify(result)).length;
      if (bytes > MAX_RESULT_BYTES) throw new Error("Headless browser result exceeds the bridge storage limit.");
      await env.DB.prepare(
        "UPDATE jobs SET status = 'completed', result_json = ?, error_text = NULL, updated_at = ? " +
        "WHERE job_id = ? AND status = 'running'"
      ).bind(JSON.stringify(result), Date.now(), job.job_id).run();
    } finally {
      if (browser) {
        try { browserSessionId = String(browser.sessionId()); } catch { }
        try { await browser.disconnect(); } catch { }
      }
      await releaseHeadlessLock(env, approvalId, browserSessionId, currentUrl);
    }
  } catch (error) {
    await env.DB.prepare(
      "UPDATE jobs SET status = 'failed', error_text = ?, updated_at = ? " +
      "WHERE job_id = ? AND status = 'running'"
    ).bind(String(error).slice(0, 1000), Date.now(), job.job_id).run();
  }
}

async function runHeadless(env: Env, job: any, action: "content" | "markdown", target: URL): Promise<void> {
  try {
    const response = await env.BROWSER.quickAction(action, {
      url: target.toString(),
      goToOptions: { waitUntil: "networkidle2", timeout: 25000 },
      rejectRequestPattern: [
        "^https?://localhost([:/]|$)",
        "^https?://127\\.",
        "^https?://0\\.",
        "^https?://10\\.",
        "^https?://192\\.168\\.",
        "^https?://172\\.(1[6-9]|2[0-9]|3[01])\\.",
        "^https?://169\\.254\\.",
        "^https?://metadata\\.google\\.internal",
        "^https?://\\[(?:fc|fd|fe80|::1)"
      ]
    });
    const body = await response.text();
    const limited = clipUtf8(body, 90000);
    const result = {
      mode: "cloud-headless-chrome",
      action,
      url: target.toString(),
      http_status: response.status,
      content_type: response.headers.get("content-type") || "",
      truncated: limited.length < body.length,
      content: limited
    };
    const bytes = new TextEncoder().encode(JSON.stringify(result)).length;
    if (bytes > MAX_RESULT_BYTES) throw new Error("Rendered result exceeds the bridge storage limit.");
    await env.DB.prepare(
      "UPDATE jobs SET status = ?, result_json = ?, error_text = NULL, updated_at = ? WHERE job_id = ? AND status = 'running'"
    ).bind(response.ok ? "completed" : "failed", JSON.stringify(result), Date.now(), job.job_id).run();
  } catch (error) {
    await env.DB.prepare(
      "UPDATE jobs SET status = 'failed', error_text = ?, updated_at = ? WHERE job_id = ? AND status = 'running'"
    ).bind(String(error).slice(0, 1000), Date.now(), job.job_id).run();
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;

    if (path === "/" && request.method === "GET") {
      return Response.redirect(new URL("/api/health", url), 302);
    }

    if (path === "/") {
      return new Response("Not Found", {
        status: 404,
        headers: { "cache-control": "no-store", "x-robots-tag": "noindex, nofollow" }
      });
    }

    if (path === "/api/health" && request.method === "GET") {
      const pairingSecretConfigured = typeof env.SETUP_CODE === "string" && env.SETUP_CODE.length >= 24;
      try {
        const tables = await env.DB.prepare(
          "SELECT name FROM sqlite_master WHERE type = 'table'"
        ).all();
        const availableTables = new Set(
          (tables.results || []).map((row: any) => String(row.name || ""))
        );
        const requiredTables = [
          "bridge_config",
          "jobs",
          "auth_limits",
          "approval_requests",
          "blocked_requesters",
          "headless_browser_sessions"
        ];
        const missingTables = requiredTables.filter((name) => !availableTables.has(name));
        const schemaReady = missingTables.length === 0;
        return json({
          service: "agentdroid-signal",
          status: !schemaReady ? "needs_migrations" : (pairingSecretConfigured ? "ready" : "needs_setup"),
          database: "ready",
          schema: schemaReady ? "ready" : "incomplete",
          missing_tables: missingTables,
          pairing_secret: pairingSecretConfigured ? "configured" : "missing"
        });
      } catch {
        return json({
          service: "agentdroid-signal",
          status: "degraded",
          database: "unavailable",
          schema: "unknown",
          pairing_secret: pairingSecretConfigured ? "configured" : "missing"
        }, 503);
      }
    }

    if (path === "/api/pair" && request.method === "POST") {
      if (!env.SETUP_CODE || env.SETUP_CODE.length < 24) return json({ error: "Server pairing secret is not configured securely." }, 503);
      if (!constantTimeEqual(request.headers.get("X-Setup-Code") || "", env.SETUP_CODE)) {
        if (await failedAttempt(request, env)) return json({ error: "Too many failed pairing attempts." }, 429);
        return json({ error: "Pairing rejected." }, 403);
      }
      let body: any;
      try { body = await request.json(); } catch { return json({ error: "Invalid JSON body." }, 400); }
      const controlCode = String(body?.control_code || "");
      const deviceToken = String(body?.device_token || "");
      if (!validControlCode(controlCode)) return json({ error: "Control code must contain exactly 12 decimal digits." }, 400);
      if (!/^[a-f0-9]{64}$/i.test(deviceToken)) return json({ error: "Device token must be 32 random bytes encoded as hexadecimal." }, 400);
      const now = Date.now();
      await env.DB.prepare(
        "INSERT INTO bridge_config (id, control_hash, device_hash, created_at, last_seen) VALUES (1, ?, ?, ?, NULL) " +
        "ON CONFLICT(id) DO UPDATE SET control_hash = excluded.control_hash, device_hash = excluded.device_hash, created_at = excluded.created_at, last_seen = NULL"
      ).bind(await hmac(env, "control:" + controlCode), await sha256(deviceToken), now).run();
      await env.DB.prepare(
        "UPDATE approval_requests SET status = 'expired', decision_at = ? WHERE status IN ('pending', 'approved')"
      ).bind(now).run();
      await env.DB.prepare(
        "UPDATE jobs SET status = 'failed', error_text = 'Device was re-paired; previous session was revoked.', updated_at = ? WHERE status IN ('queued', 'running')"
      ).bind(now).run();
      await closeAllHeadlessSessions(env);
      return json({ paired: true, control_digits: 12, device_token_saved: true, previous_sessions_revoked: true });
    }

    if (path === "/api/device/profile" && request.method === "POST") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      let body: any;
      try { body = await request.json(); } catch { return json({ error: "Invalid JSON body." }, 400); }
      const profile = cleanDeviceProfile(body?.profile);
      if (!profile.model) return json({ error: "An Android device model is required." }, 400);
      await env.DB.prepare("UPDATE bridge_config SET device_info_json = ? WHERE id = 1")
        .bind(JSON.stringify(profile)).run();
      return json({ saved: true, device_profile: profile });
    }

    if (path === "/api/device/heartbeat" && request.method === "POST") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      let body: any;
      try { body = await request.json(); } catch { return json({ error: "Invalid JSON body." }, 400); }
      const jobId = String(body?.job_id || "");
      if (jobId && !/^[a-f0-9-]{36}$/i.test(jobId)) return json({ error: "Invalid active job id." }, 400);
      const now = Date.now();
      await env.DB.prepare("UPDATE bridge_config SET last_seen = ? WHERE id = 1").bind(now).run();
      let activeJob = null;
      if (jobId) {
        activeJob = await env.DB.prepare(
          "UPDATE jobs SET updated_at = ? WHERE job_id = ? AND status = 'running' AND approval_id IN " +
          "(SELECT approval_id FROM approval_requests WHERE status = 'approved' AND session_expires_at > ?) RETURNING job_id"
        ).bind(now, jobId, now).first();
      }
      return json({
        online: true,
        last_seen: new Date(now).toISOString(),
        active_job: Boolean(activeJob)
      });
    }

    if (path === "/api/device/publish" && request.method === "POST") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      let body: any;
      try { body = await request.json(); } catch { return json({ error: "Invalid JSON body." }, 400); }
      if (String(body?.command || "") !== "crawl") {
        return json({ error: "Only local crawl results can be published through this endpoint." }, 400);
      }
      const requestId = String(body?.request_id || "");
      if (!validRequestId(requestId)) return json({ error: "A unique request_id is required." }, 400);
      const resultJson = JSON.stringify(body?.result ?? null);
      if (new TextEncoder().encode(resultJson).length > MAX_RESULT_BYTES) {
        return json({ error: "Crawl result exceeds the 250 KB storage limit." }, 413);
      }
      const approvalId = String(body?.approval_id || "");
      if (!/^[a-f0-9-]{36}$/i.test(approvalId)) return json({ error: "Select an approved AI session from device history." }, 400);
      const now = Date.now();
      const approved = await env.DB.prepare(
        "SELECT approval_id FROM approval_requests WHERE approval_id = ? AND status = 'approved' AND session_expires_at > ?"
      ).bind(approvalId, now).first();
      if (!approved) return json({ error: "The selected AI session is no longer approved or has expired." }, 409);
      const existing = await env.DB.prepare(
        "SELECT job_id, status FROM jobs WHERE request_id = ? AND approval_id = ?"
      ).bind(requestId, approvalId).first();
      if (existing) {
        return json({ published: true, duplicate: true, command: "crawl", job_id: existing.job_id, status: existing.status });
      }
      const jobId = crypto.randomUUID();
      await env.DB.prepare(
        "INSERT OR IGNORE INTO jobs " +
        "(job_id, approval_id, request_id, command, payload_json, status, result_json, error_text, created_at, updated_at) " +
        "VALUES (?, ?, ?, 'crawl', ?, 'completed', ?, NULL, ?, ?)"
      ).bind(jobId, approvalId, requestId, JSON.stringify({ source: "local_crawl" }), resultJson, now, now).run();
      const published = await env.DB.prepare(
        "SELECT job_id, status FROM jobs WHERE request_id = ? AND approval_id = ?"
      ).bind(requestId, approvalId).first();
      if (!published) return json({ error: "The crawl could not be published to the approved session." }, 409);
      return json({
        published: true,
        duplicate: false,
        command: "crawl",
        job_id: published.job_id,
        status: published.status,
        approval_id: approvalId,
        retrieval: "get=" + published.job_id
      }, 201);
    }

    if (path === "/api/device/history" && request.method === "GET") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      const rows = await env.DB.prepare(
        "SELECT approval_id, status, created_at, expires_at, decision_at, session_expires_at, requester_ip, requester_agent FROM approval_requests ORDER BY created_at DESC LIMIT 100"
      ).all();
      const config = await env.DB.prepare("SELECT device_info_json FROM bridge_config WHERE id = 1").first();
      const requests = (rows.results || []).map((row: any) => ({
        ...row,
        requester_device: identifyRequesterDevice(String(row.requester_agent || ""))
      }));
      return json({ requests, device_profile: storedDeviceProfile(config?.device_info_json) });
    }

    if (path === "/api/device/blocklist" && request.method === "GET") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      const rows = await env.DB.prepare(
        "SELECT display_ip, blocked_at, note FROM blocked_requesters ORDER BY blocked_at DESC LIMIT 100"
      ).all();
      return json({ blocked: rows.results || [] });
    }

    if (path === "/api/device/block" && request.method === "POST") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      let body: any;
      try { body = await request.json(); } catch { return json({ error: "Invalid JSON body." }, 400); }
      const ip = String(body?.ip || "").trim();
      const action = String(body?.action || "");
      if (!ip || ip.length > 64 || !/^[0-9a-fA-F:.]+$/.test(ip)) return json({ error: "Invalid IP address." }, 400);
      const ipHash = await hmac(env, "ip:" + ip);
      if (action === "block") {
        await env.DB.prepare(
          "INSERT INTO blocked_requesters (ip_hash, display_ip, blocked_at, note) VALUES (?, ?, ?, ?) ON CONFLICT(ip_hash) DO UPDATE SET display_ip = excluded.display_ip, blocked_at = excluded.blocked_at, note = excluded.note"
        ).bind(ipHash, ip, Date.now(), String(body?.note || "Blocked by device owner").slice(0, 160)).run();
        const affected = await env.DB.prepare(
          "SELECT approval_id FROM approval_requests WHERE requester_ip_hash = ? AND status IN ('pending', 'approved')"
        ).bind(ipHash).all();
        await env.DB.prepare(
          "UPDATE approval_requests SET status = 'rejected', decision_at = ? WHERE requester_ip_hash = ? AND status IN ('pending', 'approved')"
        ).bind(Date.now(), ipHash).run();
        for (const item of affected.results || []) {
          await closeHeadlessSession(env, String(item.approval_id));
        }
        return json({ blocked: true, ip });
      }
      if (action === "unblock") {
        await env.DB.prepare("DELETE FROM blocked_requesters WHERE ip_hash = ?").bind(ipHash).run();
        return json({ blocked: false, ip });
      }
      return json({ error: "Action must be block or unblock." }, 400);
    }

    if (path === "/api/device/approvals" && request.method === "GET") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      const now = Date.now();
      await env.DB.prepare(
        "UPDATE approval_requests SET status = 'expired' WHERE status = 'pending' AND expires_at <= ?"
      ).bind(now).run();
      const rows = await env.DB.prepare(
        "SELECT approval_id, created_at, expires_at, requester_agent, requester_ip " +
        "FROM approval_requests WHERE status = 'pending' AND expires_at > ? ORDER BY created_at ASC LIMIT 5"
      ).bind(now).all();
      const requests = (rows.results || []).map((row: any) => ({
        ...row,
        requester_device: identifyRequesterDevice(String(row.requester_agent || ""))
      }));
      return json({ requests });
    }

    if (path === "/api/device/approval" && request.method === "POST") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      let body: any;
      try { body = await request.json(); } catch { return json({ error: "Invalid JSON body." }, 400); }
      const approvalId = String(body?.approval_id || "");
      const decision = String(body?.decision || "");
      const suppliedCode = String(body?.verification_code || "");
      if (!/^[a-f0-9-]{36}$/i.test(approvalId)) return json({ error: "Invalid approval request." }, 400);
      const record = await env.DB.prepare(
        "SELECT approval_id, challenge_hash, status, expires_at, attempts FROM approval_requests WHERE approval_id = ?"
      ).bind(approvalId).first();
      if (!record || record.status !== "pending" || Number(record.expires_at) <= Date.now()) {
        return json({ error: "This approval request is no longer pending." }, 410);
      }
      if (decision === "reject") {
        await env.DB.prepare(
          "UPDATE approval_requests SET status = 'rejected', decision_at = ? WHERE approval_id = ? AND status = 'pending'"
        ).bind(Date.now(), approvalId).run();
        await closeHeadlessSession(env, approvalId);
        return json({ decision: "rejected", access: false });
      }
      if (decision !== "accept") return json({ error: "Decision must be accept or reject." }, 400);
      if (!/^\d{20}$/.test(suppliedCode)) return json({ error: "Enter the exact 20-digit verification code." }, 400);
      const suppliedHash = await hmac(env, "challenge:" + approvalId + ":" + suppliedCode);
      if (!constantTimeEqual(suppliedHash, String(record.challenge_hash))) {
        const attempts = Number(record.attempts || 0) + 1;
        await env.DB.prepare(
          "UPDATE approval_requests SET attempts = ?, status = ?, decision_at = ? WHERE approval_id = ? AND status = 'pending'"
        ).bind(attempts, attempts >= 5 ? "rejected" : "pending", attempts >= 5 ? Date.now() : null, approvalId).run();
        return json({ error: attempts >= 5 ? "Too many incorrect codes. This connection attempt has been rejected." : "Verification code did not match." }, 403);
      }
      const now = Date.now();
      await env.DB.prepare(
        "UPDATE approval_requests SET status = 'approved', decision_at = ?, session_expires_at = ? " +
        "WHERE approval_id = ? AND status = 'pending' AND expires_at > ?"
      ).bind(now, now + SESSION_TTL_MS, approvalId, now).run();
      return json({ decision: "accepted", access: true, session_expires_at: new Date(now + SESSION_TTL_MS).toISOString() });
    }

    if (path === "/api/device/next" && request.method === "GET") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      const now = Date.now();
      await env.DB.prepare("UPDATE bridge_config SET last_seen = ? WHERE id = 1").bind(now).run();
      await env.DB.prepare(
        "UPDATE jobs SET status = 'failed', error_text = 'Phone task timed out. Reopen AgentDroid and send a new request.', updated_at = ? " +
        "WHERE status = 'running' AND updated_at < ?"
      ).bind(now, now - 10 * 60 * 1000).run();
      const candidate = await env.DB.prepare(
        "SELECT j.job_id FROM jobs j JOIN approval_requests a ON a.approval_id = j.approval_id " +
        "WHERE j.status = 'queued' AND a.status = 'approved' AND a.session_expires_at > ? " +
        "ORDER BY j.created_at LIMIT 1"
      ).bind(now).first();
      if (!candidate) return noContent();
      const job = await env.DB.prepare(
        "UPDATE jobs SET status = 'running', updated_at = ? WHERE job_id = ? AND status = 'queued' " +
        "RETURNING job_id, command, payload_json, created_at"
      ).bind(now, candidate.job_id).first();
      if (!job) return noContent();
      let payload = {};
      try { payload = JSON.parse(String(job.payload_json || "{}")); } catch { }
      return json({ job_id: job.job_id, command: job.command, payload });
    }

    if (path === "/api/device/result" && request.method === "POST") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      let body: any;
      try { body = await request.json(); } catch { return json({ error: "Invalid JSON body." }, 400); }
      const jobId = String(body?.job_id || "");
      const status = body?.status === "failed" ? "failed" : "completed";
      const resultJson = JSON.stringify(body?.result ?? null);
      if (!/^[a-f0-9-]{36}$/i.test(jobId)) return json({ error: "Invalid job id." }, 400);
      if (new TextEncoder().encode(resultJson).length > MAX_RESULT_BYTES) return json({ error: "Result exceeds the 250 KB limit." }, 413);
      const errorText = String(body?.error || "").slice(0, 1000) || null;
      const now = Date.now();
      const current = await env.DB.prepare(
        "SELECT j.status, j.result_json, j.error_text FROM jobs j " +
        "JOIN approval_requests a ON a.approval_id = j.approval_id " +
        "WHERE j.job_id = ? AND a.status = 'approved' AND a.session_expires_at > ?"
      ).bind(jobId, now).first();
      if (!current) return json({ error: "Job not found or approved session expired." }, 404);
      if (current.status === status && String(current.result_json || "") === resultJson
        && (current.error_text || null) === errorText) {
        return json({ saved: true, duplicate: true, job_id: jobId, status });
      }
      if (current.status !== "running") {
        return json({ error: "Job already has a different terminal result.", status: current.status }, 409);
      }
      const outcome = await env.DB.prepare(
        "UPDATE jobs SET status = ?, result_json = ?, error_text = ?, updated_at = ? " +
        "WHERE job_id = ? AND status = 'running' RETURNING job_id"
      ).bind(status, resultJson, errorText, now, jobId).first();
      if (!outcome) return json({ error: "Job state changed before the result could be saved." }, 409);
      return json({ saved: true, duplicate: false, job_id: jobId, status });
    }

    const initial = path.match(/^\/secret=(\d{12})\/?$/);
    if (initial && request.method === "GET") {
      const config = await authorizeControl(request, env, initial[1]);
      if (!config) return json({ error: "Not found." }, 404);
      if (config.configurationError) return json({ error: "Server pairing secret is not configured securely." }, 503);
      if (config.rateLimited) return json({ error: "Too many failed attempts. Try again later." }, 429);
      return createApproval(request, env);
    }

    const sessionRoute = path.match(/^\/session=([A-Za-z0-9_-]{43})(?:\/(.*))?\/?$/);
    if (!sessionRoute || request.method !== "GET") return new Response("Not Found", { status: 404 });
    const sessionToken = sessionRoute[1];
    const action = sessionRoute[2] || "";
    const session = await sessionStatus(env, sessionToken);
    if (session.response) return session.response;
    const approvalId = String(session.row.approval_id);

    if (!action) {
      const config = await env.DB.prepare("SELECT last_seen, device_info_json FROM bridge_config WHERE id = 1").first();
      const online = config?.last_seen != null && Date.now() - Number(config.last_seen) < 30000;
      return json({
        access: true,
        status: "approved",
        agent: {
          online,
          last_seen: config?.last_seen ? new Date(Number(config.last_seen)).toISOString() : null,
          device_profile: storedDeviceProfile(config?.device_info_json)
        },
        session_expires_at: new Date(Number(session.row.session_expires_at)).toISOString(),
        available: ["crawl", "inspect", "audit", "diagnostics", "logs", "html", "headless_html", "headless_markdown",
          "headless_open", "headless_snapshot", "headless_click"]
      });
    }

    if (action.startsWith("get=")) {
      const requested = action.slice(4);
      const job = requested === "latest"
        ? await env.DB.prepare("SELECT * FROM jobs WHERE approval_id = ? ORDER BY created_at DESC LIMIT 1").bind(approvalId).first()
        : await env.DB.prepare("SELECT * FROM jobs WHERE job_id = ? AND approval_id = ?").bind(requested, approvalId).first();
      if (!job) return json({ error: "Job not found for this approved connection." }, 404);
      let result = null;
      try { result = job.result_json ? JSON.parse(String(job.result_json)) : null; } catch { result = job.result_json; }
      return json({
        job_id: job.job_id,
        command: job.command,
        status: job.status,
        created_at: job.created_at,
        updated_at: job.updated_at,
        error: job.error_text,
        result
      });
    }

    if (!action.startsWith("command=")) return json({ error: "Unknown route." }, 404);
    const command = action.slice("command=".length);
    const requestId = url.searchParams.get("request_id") || "";
    if (!validRequestId(requestId)) return json({ error: "Add a unique request_id (UUID recommended) to prevent duplicate commands." }, 400);

    if (PHONE_COMMANDS.has(command)) {
      const job = await createPhoneJob(env, approvalId, command, requestId);
      return json({ accepted: true, command, job_id: job.job_id, status: job.status }, 202);
    }

    if (HEADLESS_SESSION_COMMANDS.has(command)) {
      const existing = await env.DB.prepare(
        "SELECT * FROM jobs WHERE request_id = ? AND approval_id = ?"
      ).bind(requestId, approvalId).first();
      if (existing) return json({ accepted: true, command, job_id: existing.job_id, status: existing.status, duplicate: true }, 202);

      const target = command === "headless_open" ? decodeHeadlessUrl(url.searchParams) : null;
      if (command === "headless_open" && !target) {
        return json({ error: "Provide url_b64 containing a Base64URL-encoded public HTTP or HTTPS URL. Private hosts, credentials and custom ports are not allowed." }, 400);
      }
      const buttonLabel = command === "headless_click"
        ? decodeBase64UrlUtf8(url.searchParams.get("button_b64") || "")
        : null;
      if (command === "headless_click" && !buttonLabel) {
        return json({ error: "Provide button_b64 containing Base64URL-encoded UTF-8 button text (maximum 160 bytes)." }, 400);
      }

      const job = await createPhoneJob(env, approvalId, command, requestId);
      await env.DB.prepare(
        "UPDATE jobs SET status = 'running', payload_json = ? WHERE job_id = ?"
      ).bind(JSON.stringify({ url: target?.toString() || null, button_b64: url.searchParams.get("button_b64") || null }), job.job_id).run();
      await runHeadlessSession(env, approvalId, job, command, target, buttonLabel);
      const completed = await env.DB.prepare(
        "SELECT status FROM jobs WHERE job_id = ? AND approval_id = ?"
      ).bind(job.job_id, approvalId).first();
      return json({ accepted: true, command, job_id: job.job_id, status: completed?.status || "running" }, 202);
    }

    const browserAction = HEADLESS_COMMANDS[command];
    if (browserAction) {
      const target = decodeHeadlessUrl(url.searchParams);
      if (!target) return json({ error: "Provide url_b64 containing a Base64URL-encoded public HTTP or HTTPS URL. Local/private hosts, credentials and custom ports are not allowed." }, 400);
      const existing = await env.DB.prepare(
        "SELECT * FROM jobs WHERE request_id = ? AND approval_id = ?"
      ).bind(requestId, approvalId).first();
      if (existing) return json({ accepted: true, command, job_id: existing.job_id, status: existing.status, duplicate: true }, 202);
      const job = await createPhoneJob(env, approvalId, command, requestId);
      await env.DB.prepare("UPDATE jobs SET status = 'running', payload_json = ? WHERE job_id = ?")
        .bind(JSON.stringify({ url: target.toString() }), job.job_id).run();
      await runHeadless(env, job, browserAction, target);
      const completed = await env.DB.prepare("SELECT status FROM jobs WHERE job_id = ? AND approval_id = ?").bind(job.job_id, approvalId).first();
      return json({ accepted: true, command, job_id: job.job_id, status: completed?.status || "running" }, 202);
    }

    return json({ error: "Unsupported command." }, 400);
  }
};
