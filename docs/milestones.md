# Stage 1 — Development Milestones (16 Stages)

> **Rule (PRD Section 11):** Agla stage tabhi shuru karo jab pichhla stage apne
> test pass kar le. Har stage ke baad GitHub par push hota hai.

| Stage | Name | Deliverable | Test gate |
|---|---|---|---|
| **1** | Project planning & architecture | `docs/architecture.md`, `database-design.md`, `milestones.md`, `security-risks.md` | Docs reviewed & approved |
| **2** | Environment setup & initialization | Folder structure, `.gitignore`, `scripts/setup.bat`, `build.bat`, Tomcat + JARs installed | `scripts\build.bat` runs without error |
| **3** | Git & GitHub initialization | `git init`, remote connected, first push, `docs/git-guide.md` | `git status` clean, repo shows files on GitHub |
| **4** | SQLite DB + JDBC connection | `database/schema.sql`, `DbConnection`, `SchemaInitializer`, first table created | App boots, `polling.db` + 7 tables exist |
| **5** | User registration & authentication | Register/Login/Logout, PBKDF2 hashing, `AuthFilter` | TC-01, TC-02, TC-03, TC-04 pass |
| **6** | Admin authentication & authorization | Separate admin login, `AdminFilter`, seeded admin | TC-05, TC-16 pass; user blocked from `/admin/*` |
| **7** | Poll creation & management | Admin CRUD polls, open/close, options | TC-06, TC-07, TC-08 pass |
| **8** | Poll viewing & response submission | Active poll list, vote form, `VoteServlet` | TC-09 pass |
| **9** | Duplicate submission prevention | `UNIQUE(user_id,poll_id)` + transaction handling | TC-10 pass (DB + Java level) |
| **10** | SHA-256 integrity verification | `HashUtil`, hash stored, `IntegrityService.verifyAll()` | TC-12, TC-13 pass (tampered row detected) |
| **11** | Audit logging | `audit_logs` table + `AuditService` wired into all actions | TC-14 pass — rows appear for register/login/vote |
| **12** | Suspicious activity detection | `SuspiciousService` + configurable rules | TC-11, TC-16 pass — dup-vote & bad login flagged |
| **13** | Poll results & statistics | Results page, counts, percentages, CSS bars | Results correct for known sample data |
| **14** | Admin monitoring dashboard | FR-11 counters, integrity status, recent logs | All 8 dashboard widgets show correct data |
| **15** | Testing, debugging & security review | `tests/` test cases executed, SQLi/XSS/CSRF checks | Full checklist green |
| **16** | Documentation & final repo prep | Complete README, screenshots, final push | Repo is clean and demo-ready |

---

## How each stage maps to PRD sections

```
Stage 1  →  Section 8 (architecture), Section 7 (DB design)
Stage 2  →  Section 9 (folder structure)
Stage 3  →  Section 12 (Git & GitHub)
Stage 4  →  Section 7 (database)
Stage 5  →  FR-01, FR-02
Stage 6  →  FR-03
Stage 7  →  FR-04
Stage 8  →  FR-05
Stage 9  →  FR-06
Stage 10 →  FR-07
Stage 11 →  FR-08
Stage 12 →  FR-09
Stage 13 →  FR-10
Stage 14 →  FR-11
Stage 15 →  Section 11 (testing)
Stage 16 →  Section 13 (README), Section 15 (final expectations)
```

---

## Git push policy

- **After every stage:** exactly one `git commit` + one `git push`.
- **Commit message format:** `Stage-NN: <what was added>` (meaningful, never "update").
- **Never pushed:** passwords, API keys, `polling.db`, `tools/` (Tomcat), personal data.
