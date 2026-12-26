# Stage 1 — Database Design & ER Diagram

Database: **SQLite** (a single file `database/polling.db`), accessed through **JDBC**.

---

## 1. Tables Overview (7 tables as required by PRD)

| # | Table | Purpose |
|---|---|---|
| 1 | `users` | Registered normal users |
| 2 | `admins` | Administrators (seeded, **not** publicly registrable) |
| 3 | `polls` | Poll header: title, description, status, timestamps |
| 4 | `poll_options` | The selectable options of a poll |
| 5 | `responses` | One vote = one row, with its SHA-256 integrity hash |
| 6 | `audit_logs` | Who did what, and when |
| 7 | `suspicious_activities` | Detected rule violations / anomalies |

---

## 2. ER Diagram

```
                          ┌────────────────────┐
                          │       admins       │
                          ├────────────────────┤
                          │ PK id              │
                          │ UQ username        │
                          │    password_hash   │
                          │    salt            │
                          │    created_at      │
                          └─────────┬──────────┘
                                    │
                    (writes)        │        (writes)
                          ┌─────────┴──────────┐        ┌──────────────────────┐
                          │                    │        │ suspicious_activities│
                          │                    │        ├──────────────────────┤
                          │                    │        │ PK id                │
                          │                    │        │ FK actor_user_id  →users.id│
                          │                    │        │ FK actor_admin_id →admins.id│
                          │                    │        │    activity_type     │
                          │                    │        │    description       │
                          │                    │        │    severity          │
                          │                    │        │    ip_address        │
                          │                    │        │    created_at        │
                          │                    │        └──────────────────────┘
                          │                    │
┌──────────────┐  1    N  ┌┴───────────┐  N   1 ┌┴──────────────┐   N    1  ┌──────────────┐
│    users     │──────────┤  responses │────────│ poll_options  │───────────│    polls     │
├──────────────┤          ├────────────┤        ├──────────────┤           ├──────────────┤
│ PK id        │          │ PK id      │        │ PK id        │           │ PK id        │
│ UQ username  │          │ FK user_id │   ┌────│ FK poll_id   │      ┌────│ UQ slug? no  │
│ UQ email     │          │ FK poll_id │   │    │    option_text│     │    │    title     │
│    password_hash│       │ FK option_id│  │    │    display_order│   │    │    description│
│    salt      │          │     vote_choice│ │    └──────────────┘   │    │    status     │
│    status    │          │    user_agent │ │                       │    │ FK created_by│
│    created_at│          │    ip_address│ │                       │    │    created_at│
└──────────────┘          │ UQ(user,poll)│ │                       │    │    updated_at│
       │                  │    response_hash│                      │    │    opened_at │
       │                  │    integrity_ok │                      │    │    closed_at │
       │                  │    created_at   │                      │    └──────────────┘
       │                  └────────────────┘                      │
       │                                                        │
       └────────────────────────────────────────────────────────┘
                     (each response belongs to one user, one poll,
                      and one option of that poll)

                          ┌────────────────────┐
                          │    audit_logs      │
                          ├────────────────────┤
                          │ PK id              │
                          │ FK actor_user_id   │──┐
                          │ FK actor_admin_id  │──┤   (both nullable:
                          │    action          │──┤    a user OR an admin
                          │    entity_type     │──┤     or neither = system)
                          │    entity_id       │──┤
                          │    details         │──┘
                          │    ip_address      │
                          │    created_at      │
                          └────────────────────┘
```

### Cardinality in plain English
- **1 user → N responses** (user bahut poll me vote kar sakta hai)
- **1 poll → N options**
- **1 poll → N responses**
- **1 option → N responses**
- **1 user + 1 poll → AT MOST 1 response** ← enforced by `UNIQUE(user_id, poll_id)`
- **1 admin → N polls** (created_by)

---

## 3. Full DDL (this becomes `database/schema.sql`)

```sql
-- ============ USERS ============
CREATE TABLE IF NOT EXISTS users (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    username       TEXT    NOT NULL UNIQUE,
    email          TEXT    NOT NULL UNIQUE,
    password_hash  TEXT    NOT NULL,          -- PBKDF2 derived key (hex)
    salt           TEXT    NOT NULL,          -- random salt (hex)
    status         TEXT    NOT NULL DEFAULT 'ACTIVE'
                             CHECK (status IN ('ACTIVE','SUSPENDED')),
    created_at     TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_users_email ON users(email);

-- ============ ADMINS ============
CREATE TABLE IF NOT EXISTS admins (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    username       TEXT    NOT NULL UNIQUE,
    password_hash  TEXT    NOT NULL,
    salt           TEXT    NOT NULL,
    full_name      TEXT,
    created_at     TEXT    NOT NULL DEFAULT (datetime('now'))
);

-- ============ POLLS ============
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

-- ============ POLL OPTIONS ============
CREATE TABLE IF NOT EXISTS poll_options (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    poll_id        INTEGER NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
    option_text    TEXT    NOT NULL,
    display_order  INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_options_poll ON poll_options(poll_id);

-- ============ RESPONSES ============
CREATE TABLE IF NOT EXISTS responses (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id        INTEGER NOT NULL REFERENCES users(id),
    poll_id        INTEGER NOT NULL REFERENCES polls(id),
    option_id      INTEGER NOT NULL REFERENCES poll_options(id),
    vote_choice    TEXT    NOT NULL,           -- snapshot of chosen option text
    user_agent     TEXT,
    ip_address     TEXT,
    response_hash  TEXT    NOT NULL,           -- SHA-256 integrity hash
    integrity_ok   INTEGER NOT NULL DEFAULT 1, -- 1 = verified, 0 = mismatch
    created_at     TEXT    NOT NULL DEFAULT (datetime('now')),

    -- ★ FR-06: THE duplicate-submission guard
    CONSTRAINT uq_user_poll UNIQUE (user_id, poll_id)
);
CREATE INDEX IF NOT EXISTS idx_responses_poll   ON responses(poll_id);
CREATE INDEX IF NOT EXISTS idx_responses_option ON responses(option_id);

-- ============ AUDIT LOGS ============
CREATE TABLE IF NOT EXISTS audit_logs (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    actor_user_id  INTEGER REFERENCES users(id),
    actor_admin_id INTEGER REFERENCES admins(id),
    action         TEXT    NOT NULL,           -- e.g. USER_REGISTER, VOTE_SUBMITTED
    entity_type    TEXT,                       -- e.g. POLL, RESPONSE, SESSION
    entity_id      INTEGER,
    details        TEXT,
    ip_address     TEXT,
    created_at     TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_audit_action ON audit_logs(action);
CREATE INDEX IF NOT EXISTS idx_audit_time   ON audit_logs(created_at);

-- ============ SUSPICIOUS ACTIVITIES ============
CREATE TABLE IF NOT EXISTS suspicious_activities (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    actor_user_id  INTEGER REFERENCES users(id),
    actor_admin_id INTEGER REFERENCES admins(id),
    activity_type  TEXT    NOT NULL,           -- e.g. DUPLICATE_SUBMISSION
    description    TEXT    NOT NULL,
    severity       TEXT    NOT NULL DEFAULT 'MEDIUM'
                             CHECK (severity IN ('LOW','MEDIUM','HIGH')),
    ip_address     TEXT,
    resolved       INTEGER NOT NULL DEFAULT 0,
    created_at     TEXT    NOT NULL DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_sus_type ON suspicious_activities(activity_type);
```

---

## 4. Important SQL Explained (viva question material)

### `CONSTRAINT uq_user_poll UNIQUE (user_id, poll_id)`
```sql
-- This single line is the heart of FR-06 (duplicate prevention).
-- If the same user tries to insert a second row for the same poll,
-- SQLite throws: UNIQUE constraint failed: responses.user_id, responses.poll_id
INSERT INTO responses (user_id, poll_id, option_id, vote_choice, response_hash)
VALUES (7, 3, 12, 'Yes', 'a3f9...');
```
**Why DB-level?** Java-level check hata to *race condition* ho sakta hai — do request
ek saath aayein, dono Java check pass kar lein, dono insert ho jaayein.
Database ek hi waqt me sirf ek allow karta hai. Yehi **transaction safety** hai.

### Foreign key with `ON DELETE CASCADE`
```sql
poll_id INTEGER NOT NULL REFERENCES polls(id) ON DELETE CASCADE
-- Poll delete karo → uske saare options apne aap delete.
-- Varna "orphan rows" ban jaatein (options jinke poll hi nahi).
```

### `CHECK` constraint
```sql
status TEXT NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','ACTIVE','CLOSED'))
-- Galat value (jaise 'OPEN') DB ruk jaati hai. Data corruption impossible.
```

### Why `DEFAULT (datetime('now'))`?
Har table me timestamp khud banta hai — Java code me har jagah time set karna
bhoolne ka khatra nahi. Timezone = UTC.

### Why indexes?
```sql
CREATE INDEX idx_responses_poll ON responses(poll_id);
-- Bina index: "poll_id = 3" ke liye POORI table scan hoti hai (O(n)).
-- With index: B-tree lookup, turant (O(log n)).
-- Results page har poll ke votes count karta hai → isliye zaroori.
```

---

## 5. Integrity Hash — What exactly goes into it?

`response_hash = SHA-256( canonicalString )` where

```
canonicalString = userId + "|" + pollId + "|" + optionId + "|" + createdAt
e.g.            = "7|3|12|2026-12-26 10:45:00"
```

**Why these 4 fields?** Kyunki agar koi database editor se bhi `option_id` badal de
(vote change kar de), to hash mismatch ho jayega aur integrity check `FAILED` dikha dega.

### ⚠️ Honest limitation (PRD FR-07 requires stating this)
> **SHA-256 = integrity check, NOT encryption.**
> Hash se aap ye jaan sakte ho ki data **badla to nahi** — lekin hash khud
> **padha nahi ja sakta** (one-way), aur na hi data **chhupa** (encrypted) hai.
> Also: agar attacker ke paas DB access hai, to wo **naya hash bhi bana sakta hai**
> (hash bhi same DB me stored hai). Isliye hum **audit logs + access control**
> add kar rahe hain, aur production me hash ko **alag system** me rakhna chahiye.
> For a college project this is a well-understood, honest trade-off.

---

## 6. Sample Seed Data

- **1 admin**: `admin` / `Admin@12345` (created by a seed script, *not* via public form)
- **3 sample polls** with options, so the app is demo-ready on first run.
