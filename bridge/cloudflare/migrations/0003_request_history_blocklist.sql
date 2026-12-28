ALTER TABLE approval_requests ADD COLUMN requester_ip TEXT NOT NULL DEFAULT 'Unavailable';
CREATE TABLE IF NOT EXISTS blocked_requesters (
  ip_hash TEXT PRIMARY KEY,
  display_ip TEXT NOT NULL,
  blocked_at INTEGER NOT NULL,
  note TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_approval_history ON approval_requests(created_at DESC);
