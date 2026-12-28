interface Env {
  DB: any;
  BROWSER: { quickAction(action: "content" | "markdown", options: Record<string, unknown>): Promise<Response> };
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

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), { status, headers: JSON_HEADERS });
}

function bytesToHex(bytes: ArrayBuffer): string {
  return Array.from(new Uint8Array(bytes), (b) => b.toString(16).padStart(2, "0")).join("");
}

async function sha256(value: string): Promise<string> {
  return bytesToHex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value)));
}

async function controlDigest(env: Env, value: string): Promise<string> {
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

function bearer(request: Request): string {
  const value = request.headers.get("Authorization") || "";
  return value.startsWith("Bearer ") ? value.slice(7).trim() : "";
}

function validControlCode(value: string): boolean {
  return /^\d{12}(?:\d{8})?$/.test(value);
}

function validRequestId(value: string): boolean {
  return /^[A-Za-z0-9_-]{12,80}$/.test(value);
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
      || host === "127.0.0.1" || host === "::1" || host === "0.0.0.0"
      || /^10\./.test(host) || /^192\.168\./.test(host)
      || /^172\.(1[6-9]|2\d|3[01])\./.test(host)
      || /^169\.254\./.test(host) || /^fc[0-9a-f]{2}:/i.test(host)
      || /^fe80:/i.test(host)) return null;
    return url;
  } catch {
    return null;
  }
}

async function failedAttempt(request: Request, env: Env): Promise<boolean> {
  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const ipHash = await sha256(env.SETUP_CODE + ":" + ip);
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

async function getConfig(env: Env): Promise<any> {
  return env.DB.prepare("SELECT control_hash, device_hash, last_seen FROM bridge_config WHERE id = 1").first();
}

async function authorizeControl(request: Request, env: Env, code: string): Promise<any | null> {
  const config = await getConfig(env);
  if (!config) return null;
  const supplied = await controlDigest(env, code);
  if (!constantTimeEqual(supplied, String(config.control_hash))) {
    if (await failedAttempt(request, env)) return { rateLimited: true };
    return null;
  }
  return config;
}

async function authorizeDevice(request: Request, env: Env): Promise<boolean> {
  const token = bearer(request);
  if (!/^[a-f0-9]{64}$/i.test(token)) return false;
  const config = await getConfig(env);
  if (!config) return false;
  return constantTimeEqual(await sha256(token), String(config.device_hash));
}

async function createJob(env: Env, command: string, requestId: string, payload: unknown, status = "queued"): Promise<any> {
  await env.DB.prepare(
    "INSERT OR IGNORE INTO jobs (job_id, request_id, command, payload_json, status, result_json, error_text, created_at, updated_at) " +
    "VALUES (?, ?, ?, ?, ?, NULL, NULL, ?, ?)"
  ).bind(crypto.randomUUID(), requestId, command, JSON.stringify(payload), status, Date.now(), Date.now()).run();
  return env.DB.prepare(
    "SELECT job_id, request_id, command, status, created_at, updated_at FROM jobs WHERE request_id = ?"
  ).bind(requestId).first();
}

async function runHeadless(env: Env, job: any, action: string, target: URL): Promise<void> {
  try {
    const response = await env.BROWSER.quickAction(action, {
      url: target.toString(),
      gotoOptions: { waitUntil: "networkidle2", timeout: 25000 },
      rejectRequestPattern: [
        "^https?://localhost([:/]|$)",
        "^https?://127\\.",
        "^https?://10\\.",
        "^https?://192\\.168\\.",
        "^https?://172\\.(1[6-9]|2[0-9]|3[01])\\.",
        "^https?://169\\.254\\.",
        "^https?://metadata\\.google\\.internal",
        "^https?://0\\.",
        "^https?://\\[(?:fc|fd|fe80|::1)",
        "^https?://\\[?::1\\]?"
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
    await env.DB.prepare(
      "UPDATE jobs SET status = ?, result_json = ?, error_text = NULL, updated_at = ? WHERE job_id = ?"
    ).bind(response.ok ? "completed" : "failed", JSON.stringify(result), Date.now(), job.job_id).run();
  } catch (error) {
    await env.DB.prepare(
      "UPDATE jobs SET status = 'failed', error_text = ?, updated_at = ? WHERE job_id = ?"
    ).bind(String(error).slice(0, 1000), Date.now(), job.job_id).run();
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;

    if (path === "/") return new Response("Not Found", {
      status: 404,
      headers: { "cache-control": "no-store", "x-robots-tag": "noindex, nofollow" }
    });

    if (path === "/api/pair" && request.method === "POST") {
      if (!env.SETUP_CODE) return json({ error: "Server pairing is not configured." }, 503);
      if (!constantTimeEqual(request.headers.get("X-Setup-Code") || "", env.SETUP_CODE)) {
        if (await failedAttempt(request, env)) return json({ error: "Too many failed pairing attempts. Try again later." }, 429);
        return json({ error: "Pairing rejected." }, 403);
      }
      let body: any;
      try { body = await request.json(); } catch { return json({ error: "Invalid JSON body." }, 400); }
      const controlCode = String(body?.control_code || "");
      const deviceToken = String(body?.device_token || "");
      if (!validControlCode(controlCode)) return json({ error: "Control code must contain exactly 12 or 20 digits." }, 400);
      if (!/^[a-f0-9]{64}$/i.test(deviceToken)) return json({ error: "Device token must be 32 random bytes encoded as hexadecimal." }, 400);
      const now = Date.now();
      await env.DB.prepare(
        "INSERT INTO bridge_config (id, control_hash, device_hash, created_at, last_seen) VALUES (1, ?, ?, ?, NULL) " +
        "ON CONFLICT(id) DO UPDATE SET control_hash = excluded.control_hash, device_hash = excluded.device_hash, created_at = excluded.created_at, last_seen = NULL"
      ).bind(await controlDigest(env, controlCode), await sha256(deviceToken), now).run();
      return json({ paired: true, control_digits: controlCode.length, device_token_saved: true });
    }

    if (path === "/api/device/next" && request.method === "GET") {
      if (!await authorizeDevice(request, env)) return json({ error: "Device authentication failed." }, 401);
      const heartbeatAt = Date.now();
      await env.DB.prepare("UPDATE bridge_config SET last_seen = ? WHERE id = 1").bind(heartbeatAt).run();
      await env.DB.prepare(
        "UPDATE jobs SET status = 'failed', error_text = 'Phone task expired. Reopen AgentDroid and submit a new request.', updated_at = ? " +
        "WHERE status = 'running' AND command IN ('crawl', 'inspect', 'audit', 'diagnostics', 'logs', 'html') AND updated_at < ?"
      ).bind(heartbeatAt, heartbeatAt - 600000).run();
      const job = await env.DB.prepare(
        "UPDATE jobs SET status = 'running', updated_at = ? " +
        "WHERE job_id = (SELECT job_id FROM jobs WHERE status = 'queued' ORDER BY created_at LIMIT 1) " +
        "AND status = 'queued' RETURNING job_id, command, payload_json, created_at"
      ).bind(Date.now()).first();
      if (!job) return new Response(null, { status: 204, headers: { "cache-control": "no-store" } });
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
      const outcome = await env.DB.prepare(
        "UPDATE jobs SET status = ?, result_json = ?, error_text = ?, updated_at = ? " +
        "WHERE job_id = ? AND status = 'running' RETURNING job_id"
      ).bind(status, resultJson, String(body?.error || "").slice(0, 1000) || null, Date.now(), jobId).first();
      if (!outcome) return json({ error: "Job not found or is no longer running." }, 404);
      return json({ saved: true, job_id: jobId });
    }

    const route = path.match(/^\/secret=(\d{12}(?:\d{8})?)(?:\/(.*))?\/?$/);
    if (!route || request.method !== "GET") return new Response("Not Found", { status: 404 });
    const code = route[1];
    const config = await authorizeControl(request, env, code);
    if (!config) return json({ error: "Not found." }, 404);
    if (config.rateLimited) return json({ error: "Too many failed attempts. Try again later." }, 429);

    const action = route[2] || "";
    const online = config.last_seen != null && Date.now() - Number(config.last_seen) < 30000;
    if (!action) return json({
      access: "granted",
      agent: { online, last_seen: config.last_seen ? new Date(Number(config.last_seen)).toISOString() : null },
      command: null,
      protocol: "AgentDroid Secret URL Protocol",
      available: ["crawl", "inspect", "audit", "diagnostics", "logs", "html", "headless_html", "headless_markdown"]
    });

    if (action.startsWith("get=")) {
      const requested = action.slice(4);
      const job = requested === "latest"
        ? await env.DB.prepare("SELECT * FROM jobs ORDER BY created_at DESC LIMIT 1").first()
        : await env.DB.prepare("SELECT * FROM jobs WHERE job_id = ?").bind(requested).first();
      if (!job) return json({ error: "Job not found." }, 404);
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
    if (!validRequestId(requestId)) return json({ error: "Add a unique request_id (at least 12 letters/numbers) to prevent duplicate commands." }, 400);

    if (PHONE_COMMANDS.has(command)) {
      const job = await createJob(env, command, requestId, { target: "current_tab" });
      return json({ accepted: true, command, job_id: job.job_id, status: job.status }, 202);
    }

    const browserAction = HEADLESS_COMMANDS[command];
    if (browserAction) {
      const target = safePublicUrl(url.searchParams.get("url") || "");
      if (!target) return json({ error: "Provide a valid public HTTP or HTTPS url. Local/private hosts and custom ports are not allowed." }, 400);
      const existing = await env.DB.prepare("SELECT * FROM jobs WHERE request_id = ?").bind(requestId).first();
      if (existing) return json({ accepted: true, command, job_id: existing.job_id, status: existing.status, duplicate: true }, 202);
      const job = await createJob(env, command, requestId, { url: target.toString() }, "running");
      await runHeadless(env, job, browserAction, target);
      const completed = await env.DB.prepare("SELECT status FROM jobs WHERE job_id = ?").bind(job.job_id).first();
      return json({ accepted: true, command, job_id: job.job_id, status: completed?.status || "running" }, 202);
    }

    return json({ error: "Unsupported command." }, 400);
  }
};
