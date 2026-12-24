-- UniNexus Chronos Cloud D1 Schema (0001_init.sql)

CREATE TABLE IF NOT EXISTS sync_records (
    entity_type TEXT NOT NULL,
    remote_uuid TEXT NOT NULL,
    updated_at INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    payload_json TEXT NOT NULL,
    PRIMARY KEY (entity_type, remote_uuid)
);

CREATE INDEX IF NOT EXISTS idx_sync_records_updated_at
    ON sync_records (entity_type, updated_at);

CREATE TABLE IF NOT EXISTS mcp_proposals (
    batch_id TEXT PRIMARY KEY,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL,
    status TEXT NOT NULL DEFAULT 'pending',
    summary TEXT NOT NULL,
    items_json TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_mcp_proposals_status
    ON mcp_proposals (status, created_at);

CREATE TABLE IF NOT EXISTS parent_pairing_codes (
    code TEXT PRIMARY KEY,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL,
    consumed INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS parent_sessions (
    token_hash TEXT PRIMARY KEY,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS oauth_codes (
    code TEXT PRIMARY KEY,
    code_challenge TEXT NOT NULL,
    redirect_uri TEXT NOT NULL,
    scope TEXT NOT NULL,
    expires_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS oauth_tokens (
    token_hash TEXT PRIMARY KEY,
    scope TEXT NOT NULL,
    expires_at INTEGER NOT NULL
);
