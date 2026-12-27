-- =============================================================
--  database/schema.sql
--  Secure Opinion Polling - SQLite schema (7 tables)
--
--  Yeh file har application start par SchemaInitializer.java
--  dvara execute hoti hai. "IF NOT EXISTS" hone ki wajah se
--  dobara chalane par tables dobara nahi banti.
-- =============================================================

-- -------------------------------------------------------------
-- 1. USERS  -  registered normal users (FR-01)
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    username       TEXT    NOT NULL UNIQUE,
    email          TEXT    NOT NULL UNIQUE,
    password_hash  TEXT    NOT NULL,                 -- PBKDF2 derived key (hex)
    salt           TEXT    NOT NULL,                 -- random 16-byte salt (hex)
    status         TEXT    NOT NULL DEFAULT 'ACTIVE'
                             CHECK (status IN ('ACTIVE','SUSPENDED')),
    created_at     TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_users_email ON users(email);

-- -------------------------------------------------------------
-- 2. ADMINS  -  administrators
--    NOTE: yahan koi "CREATE admin" form nahi hai.
--    Admin accounts sirf seed script se bante hain (FR-03).
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS admins (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    username       TEXT    NOT NULL UNIQUE,
    password_hash  TEXT    NOT NULL,
    salt           TEXT    NOT NULL,
    full_name      TEXT,
    created_at     TEXT    NOT NULL DEFAULT (datetime('now'))
);

-- -------------------------------------------------------------
-- 3. POLLS  -  poll header (FR-04)
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS polls (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    title          TEXT    NOT NULL,
    description    TEXT,
    status         TEXT    NOT NULL DEFAULT 'DRAFT'
                             CHECK (status IN ('DRAFT','ACTIVE','CLOSED')),
    created_by     INTEGER NOT NULL REFERENCES admins(id),
    created_at     TEXT    NOT NULL DEFAULT (datetime('now')),
    updated_at     TEXT,
    opened_at      TEXT,
    closed_at      TEXT
);
CREATE INDEX IF NOT EXISTS idx_polls_status ON polls(status);

-- -------------------------------------------------------------
-- 4. POLL_OPTIONS  -  the selectable options of a poll (FR-04)
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS poll_options (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    poll_id        INTEGER NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
    option_text    TEXT    NOT NULL,
    display_order  INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_options_poll ON poll_options(poll_id);

-- -------------------------------------------------------------
-- 5. RESPONSES  -  one vote per user per poll (FR-05, FR-06, FR-07)
--
--    uq_user_poll  ->  DUPLICATE SUBMISSION ka database-level guard.
--    Agar ek user doosri baar same poll par vote kare to SQLite
--    khud error dega: "UNIQUE constraint failed: responses.user_id"
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS responses (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id        INTEGER NOT NULL REFERENCES users(id),
    poll_id        INTEGER NOT NULL REFERENCES polls(id),
    option_id      INTEGER NOT NULL REFERENCES poll_options(id),
    vote_choice    TEXT    NOT NULL,                 -- snapshot of chosen option
    user_agent     TEXT,
    ip_address     TEXT,
    response_hash  TEXT    NOT NULL,                 -- SHA-256 integrity hash
    integrity_ok   INTEGER NOT NULL DEFAULT 1,       -- 1=verified 0=mismatch
    created_at     TEXT    NOT NULL DEFAULT (datetime('now')),

    CONSTRAINT uq_user_poll UNIQUE (user_id, poll_id)
);
CREATE INDEX IF NOT EXISTS idx_responses_poll   ON responses(poll_id);
CREATE INDEX IF NOT EXISTS idx_responses_option ON responses(option_id);

-- -------------------------------------------------------------
-- 6. AUDIT_LOGS  -  who did what and when (FR-08)
--    actor_user_id  XOR  actor_admin_id  ->  dono nullable hain,
--    kyunki system bhi kuch kar sakta hai (no actor).
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_logs (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    actor_user_id  INTEGER REFERENCES users(id),
    actor_admin_id INTEGER REFERENCES admins(id),
    action         TEXT    NOT NULL,
    entity_type    TEXT,
    entity_id      INTEGER,
    details        TEXT,
    ip_address     TEXT,
    created_at     TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_audit_action ON audit_logs(action);
CREATE INDEX IF NOT EXISTS idx_audit_time   ON audit_logs(created_at);

-- -------------------------------------------------------------
-- 7. SUSPICIOUS_ACTIVITIES  -  detected anomalies (FR-09)
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS suspicious_activities (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    actor_user_id  INTEGER REFERENCES users(id),
    actor_admin_id INTEGER REFERENCES admins(id),
    activity_type  TEXT    NOT NULL,
    description    TEXT    NOT NULL,
    severity       TEXT    NOT NULL DEFAULT 'MEDIUM'
                             CHECK (severity IN ('LOW','MEDIUM','HIGH')),
    ip_address     TEXT,
    resolved       INTEGER NOT NULL DEFAULT 0,
    created_at     TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_sus_type ON suspicious_activities(activity_type);
