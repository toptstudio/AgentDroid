CREATE TABLE IF NOT EXISTS approval_requests (
  approval_id TEXT PRIMARY KEY,
  challenge_hash TEXT NOT NULL,
  session_hash TEXT NOT NULL UNIQUE,
  status TEXT NOT NULL CHECK (status IN ('pending', 'approved', 'rejected', 'expired')),
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  session_expires_at INTEGER,
  decision_at INTEGER,
  attempts INTEGER NOT NULL DEFAULT 0,
  requester_ip_hash TEXT NOT NULL,
  requester_agent TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_approval_pending ON approval_requests(status, expires_at, created_at);
CREATE INDEX IF NOT EXISTS idx_approval_ip ON approval_requests(requester_ip_hash, created_at);

ALTER TABLE jobs ADD COLUMN approval_id TEXT;
CREATE INDEX IF NOT EXISTS idx_jobs_approval ON jobs(approval_id, created_at);
