# Secure Opinion Polling and Response Integrity Monitor

> A secure online opinion polling platform with duplicate-vote prevention,
> SHA-256 response integrity verification, full audit logging and suspicious
> activity detection.

![Java](https://img.shields.io/badge/Java-21-orange)
![Servlet](https://img.shields.io/badge/Java_Servlets-6.0-blue)
![SQLite](https://img.shields.io/badge/SQLite-3-003B57)
![Tomcat](https://img.shields.io/badge/Apache_Tomcat-10.1.63-red)
![License](https://img.shields.io/badge/Student_Project-BTech_CSE_AIML-green)

---

## 📌 Problem Statement

Online polls are easy to manipulate: one person can vote many times, results can
be tampered with inside the database, and there is often no record of *who* did
*what* and *when*. Existing tools rarely give administrators a way to **prove**
that the stored responses were not modified.

## 🎯 Objectives

1. Allow registered users to participate in polls — **one vote per user per poll**.
2. Prevent duplicate submissions at the **database level** (not just in Java).
3. Generate a **SHA-256 hash** for every response so tampering is detectable.
4. Record an **audit trail** of all important activities.
5. Detect and surface **suspicious activities** using configurable rules.
6. Give administrators a **monitoring dashboard** with live statistics.

## ✨ Features

### Normal User
- Register / Login / Logout (PBKDF2-hashed passwords)
- View active polls, questions and options
- Submit exactly **one response per poll**
- Confirmation message after submission
- View published results and own participation history

### Administrator
- Separate, role-protected admin login (no public registration)
- Create / update / open / close polls
- **Monitoring dashboard**: live counters (users, polls, responses, suspicious activity), integrity status and the 10 most recent audit logs
- View registered users and monitor submissions
- View results and statistics
- **Verify response integrity** (recompute & compare SHA-256 hashes)
- Review audit logs and suspicious activities

## 🛠 Technology Stack

| Layer | Technology |
|---|---|
| Presentation | HTML5, CSS3 |
| Controller | Java Servlets (Jakarta Servlet 6.0) |
| Service | Plain Java (OOP) |
| Data Access | JDBC (`PreparedStatement`) |
| Database | SQLite (single file) |
| Password hashing | PBKDF2-With-HMAC-SHA256 |
| Integrity | SHA-256 (`java.security.MessageDigest`) |
| Server | Apache Tomcat 10.1.63 |
| Build | `javac` + `scripts/build.bat` (no Maven) |
| VCS | Git + GitHub |

**Not used (per PRD):** Spring Boot, React, Node.js, MongoDB, PHP, MySQL, Angular.

## 🏗 Architecture

Classic three-layer MVC-style design, one request per servlet:

```
Browser (HTML + CSS, no JS frameworks)
   │  HTTP  (JSESSIONID cookie + per-form CSRF token)
   ▼
Filters ── AuthFilter (login required?) ── AdminFilter (role ADMIN?) ── CSRF check
   ▼
Controllers (servlets) ── parse input, validate, choose a view
   ▼
Services ── business rules: one-vote-per-poll, close/verify, audit,
            suspicious-activity flags, integrity status
   ▼
DAOs ── PreparedStatement only (no string-built SQL anywhere)
   ▼
SQLite (database/polling.db)  ←  single file, WAL journal
```

- **Templates:** servlets render `WEB-INF/pages/*.html` through `util/Template`,
  which **auto-escapes every variable** unless the key ends in `_html`
  (output-encoding is the XSS defence, not input filtering).
- **Integrity:** each response stores `response_hash = SHA-256(payload + salt)`;
  verification recomputes and compares every row (`IntegrityService`).
- **Duplicate votes:** three layers — Java check → SQL `NOT EXISTS` atomic
  insert → DB `UNIQUE (user_id, poll_id)`; a race can never double-insert.
- **Audit + suspicion:** every security-relevant event writes an audit row;
  `SuspiciousService` flags FR-09 conditions and mirrors each flag into the
  audit trail.

Request flow, layer responsibilities and the full class map:
**[`docs/architecture.md`](docs/architecture.md)**

## 📁 Folder Structure

```
Raina_mip/
├── src/main/java/com/polling/
│   ├── controller/    # Java Servlets — HTTP request handling
│   ├── service/       # Business logic + security rules
│   ├── dao/           # JDBC database operations
│   ├── model/         # Plain Java objects (User, Poll, Response…)
│   ├── util/          # HashUtil, PasswordUtil, Escaper, CSRF, DB
│   └── filter/        # AuthFilter, AdminFilter, CSRF filter
├── src/main/webapp/
│   ├── css/  js/  images/
│   └── WEB-INF/web.xml
├── database/          # schema.sql  (+ polling.db, git-ignored)
├── docs/              # PRD, architecture, DB design, milestones, guides,
│   └── screenshots/   #   + UI screenshots used in this README
├── tests/             # Test cases and test scripts
├── scripts/           # setup.bat, build.bat, start/stop-tomcat.bat
├── lib/               # Downloaded JARs (git-ignored, fetched by setup.bat)
├── tools/             # Apache Tomcat (git-ignored)
├── .gitignore
└── README.md
```

> **Why no `pom.xml`?** The PRD suggests it, but this project intentionally uses
> plain `javac` + a build script so that every build step is visible and
> understandable. See `docs/architecture.md`.

## 🗄 Database Design

Seven tables: `users`, `admins`, `polls`, `poll_options`, `responses`,
`audit_logs`, `suspicious_activities`.

Full DDL, ER diagram and relationship explanation:
**[`docs/database-design.md`](docs/database-design.md)**

Key constraint (the heart of duplicate-vote prevention):

```sql
CONSTRAINT uq_user_poll UNIQUE (user_id, poll_id)
```

## 🚀 Installation

```powershell
# 1. Clone
git clone https://github.com/ratnesh-tech/Raina_mip.git
cd Raina_mip

# 2. Download dependencies (Tomcat + JARs, ~27 MB, one time)
scripts\setup.bat

# 3. Build + deploy
scripts\build.bat

# 4. Run
scripts\start-tomcat.bat
#    → open http://localhost:8080/secure-polling/
# Stop with:
scripts\stop-tomcat.bat
```

**Prerequisites:** JDK 21+ and Git. Nothing else.

## ⚙️ Configuration

| Item | Where | Default |
|---|---|---|
| Port | `tools/apache-tomcat-10.1.63/conf/server.xml` | `8080` |
| Context path | `scripts/build.bat` → `WAR_NAME` | `/secure-polling` |
| DB file | `com.polling.util.DbConnection` | `database/polling.db` |
| PBKDF2 iterations | `com.polling.util.PasswordUtil` | `120000` |
| Suspicious-activity detection rules | `config/detection-rules.properties` | `enabled=true`, 5 failed logins in 15 min = `HIGH` flag, `/admin/*` probes by a logged-in user flagged. Edited **live** — the file's mtime is checked on every rule use, so changes apply without restarting Tomcat. |
| Admin account | `com.polling.util.AdminSeeder` | seeded on first start; password in `POLLING_ADMIN_PASSWORD` env var, or generated into `database/admin-credentials.txt` (**gitignored**) |

## ☁️ Deployment (Render)

The app runs inside a JVM (Java Servlets + Tomcat), so it needs a host
that can run Docker — **Vercel** (static/serverless only) can't run
servlets. This repo deploys to **[Render](https://render.com)**'s free
plan via a Blueprint:

```yaml
# render.yaml (repo root) - full file in the repo
services:
  - type: web
    name: secure-polling
    runtime: docker          # Dockerfile builds the WAR + Tomcat image
    plan: free
    healthCheckPath: /secure-polling/
    envVars:
      - key: POLLING_ADMIN_PASSWORD   # prompted on first setup
        sync: false
```

**Go live (one time, ~10 min):** Render Dashboard → **New + → Blueprint**
→ connect this repo → enter an admin password when prompted → Deploy.
App comes up at `https://secure-polling-mxqw.onrender.com/secure-polling/`
(login: `admin` + the password you set).

Full walkthrough, free-plan limits (idle sleep, ephemeral SQLite) and
troubleshooting: **[`docs/deploy-render.md`](docs/deploy-render.md)**

## 🌐 Frontend (Vercel)

Servlets and SQLite need the JVM above, so the **static entry point** ships
separately: [`frontend/`](frontend/) holds the landing page, stylesheet and a
styled 404 — every nav/CTA link points at the live Render app.

| | |
|---|---|
| Live site | **<https://secure-polling-frontend.vercel.app>** |
| Backend app | <https://secure-polling-mxqw.onrender.com/secure-polling/> |
| Source | `frontend/index.html`, `frontend/css/style.css`, `frontend/404.html` |

Deployed as a static project via the Vercel REST API (no build step); the
same files also work with a drag-and-drop upload or `vercel --prod`.

## 🧪 Testing

The project has **11 PowerShell test suites** (`tests/stageN-test.ps1`) covering
the PRD's test cases (TC-01 … TC-20) — **415 assertions** in total. Each suite
starts a fresh cookie jar, drives the real HTTP endpoints with `curl`, and
verifies both the response and the database.

```powershell
# Build first (suites test the deployed WAR)
scripts\build.bat

# Run one suite (example: security review, TC-19 + TC-20)
powershell -NoProfile -ExecutionPolicy Bypass -File tests\stage15-test.ps1

# Run the full regression
foreach ($t in 5..15) {
    powershell -NoProfile -ExecutionPolicy Bypass -File "tests\stage$t-test.ps1"
}
```

Output ends with `PASSED: n   FAILED: 0` — every check prints `PASS`/`FAIL`
with the reason inline.

| Area | Suites | Covers |
|---|---|---|
| Auth & registration | stage5, stage6 | TC-01…TC-05, TC-17, TC-18 (incl. PBKDF2, admin/user separation) |
| Poll lifecycle | stage7, stage8 | TC-06…TC-09, TC-11 (create/edit/close, role rules) |
| Voting & duplicates | stage9 | TC-10, TC-12 + 6-way parallel race on one poll |
| Integrity | stage10 | TC-13, TC-14 (tamper → detect, `TamperProbe`) |
| Audit & suspicious flags | stage11, stage12 | TC-15, TC-16 (FR-09 flags, live rule reload) |
| Results & dashboard | stage13, stage14 | 70/30 sample gate, all 8 FR-11 counters |
| Security review | stage15 | TC-19 SQL injection, TC-20 XSS, headers/cookies/storage |

Read-only DB probes for manual checks live beside them (`tests/QueryProbe.java`,
`SchemaProbe.java`, `TamperProbe.java`). Full case list with expected outputs:
**[`tests/TEST-CASES.md`](tests/TEST-CASES.md)**

## 🖼 Screenshots

Captured from the running app at `http://localhost:8080/secure-polling/`.

**Landing page**
![Landing page](docs/screenshots/01-landing.png)

**User login** (note: the identifier box reflects input escaped — Stage 15)
![Login](docs/screenshots/02-login.png)

**Administrator dashboard** — FR-11: 6 counters, SHA-256 integrity panel, red
state on suspicious activity
![Admin dashboard](docs/screenshots/03-dashboard.png)

**Poll results** — percentages and bar widths built from one string, so they
can never disagree (70% / 30% on a 10-vote sample)
![Poll results](docs/screenshots/04-results.png)

## 🔮 Future Improvements

- Rate limiting / CAPTCHA on login
- Hash stored in a separate write-protected store (true tamper-evidence)
- Poll categories, multi-choice polls, ranked voting
- Email verification and password reset
- Export results as CSV

## 👩‍💻 Developer

**Ratnesh** — BTech CSE AIML, 3rd Semester
Repository: <https://github.com/ratnesh-tech/Raina_mip>

---

*This is an academic project. SHA-256 here provides **integrity verification,
not encryption** — see `docs/security-risks.md` §8 for the honest limitations.*
