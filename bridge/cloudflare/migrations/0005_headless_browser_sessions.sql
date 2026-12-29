CREATE TABLE IF NOT EXISTS headless_browser_sessions (
  approval_id TEXT PRIMARY KEY,
  browser_session_id TEXT,
  current_url TEXT NOT NULL DEFAULT '',
  last_used_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  lock_until INTEGER NOT NULL DEFAULT 0,
  FOREIGN KEY (approval_id) REFERENCES approval_requests(approval_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_headless_browser_session_expiry
  ON headless_browser_sessions(expires_at);
