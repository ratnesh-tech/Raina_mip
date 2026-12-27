# Testing Requirements — Test Cases (PRD Section 11)

> **Rule:** *Do not proceed to the next stage until the current stage passes
> its tests.* Every case below lists the **steps**, **expected output** and
> the **stage** that introduces it.

---

## How to run the app for testing

```powershell
scripts\build.bat
scripts\start-tomcat.bat
# open http://localhost:8080/secure-polling/
```

Server log (check for errors here, never in the browser):
`tools/apache-tomcat-10.1.63/logs/catalina.<date>.log`

---

## TC-01 — Valid registration  *(Stage 5)*

| | |
|---|---|
| **Steps** | Open `/register` → username `testuser1`, email `t1@example.com`, password `Passw0rd1`, confirm same → Register |
| **Expected** | 302 redirect to `/login?registered=1`. Green message *"Account created successfully."* New row in `users`. |
| **DB check** | `SELECT username,email FROM users;` → row present. **No plain-text password anywhere**: `SELECT password_hash FROM users;` → 64 hex chars, `salt` → 32 hex chars. |

## TC-02 — Duplicate registration *(Stage 5)*

| | |
|---|---|
| **Steps** | Register again with the same email (`t1@example.com`) |
| **Expected** | Form re-rendered with red error *"That email is already registered. Try logging in."* **No** new row. |

## TC-03 — Valid login *(Stage 5)*

| | |
|---|---|
| **Steps** | `/login` → `t1@example.com` / `Passw0rd1` |
| **Expected** | 302 → `/polls`. Session cookie `JSESSIONID` changes value (session fixation defence). |

## TC-04 — Invalid login *(Stage 5)*

| | |
|---|---|
| **Steps** | Login with wrong password |
| **Expected** | Red message *"Invalid credentials. Please try again."* Stays on login page. **Same message** as a non-existent email (no account enumeration). |

## TC-05 — Admin authentication *(Stage 6)*

| | |
|---|---|
| **Steps** | Go to `/admin/login`, log in with seeded admin credentials |
| **Expected** | Redirect to `/admin/dashboard`, session role = `ADMIN`. |

## TC-06 — Poll creation *(Stage 7)*

| | |
|---|---|
| **Steps** | Admin → New Poll → title + 2+ options → Save |
| **Expected** | Poll row created with `status='DRAFT'`, `created_by` = admin id, `created_at` set. |

## TC-07 — Poll modification *(Stage 7)*

| | |
|---|---|
| **Steps** | Edit an existing poll's title |
| **Expected** | `updated_at` changes; `created_at` unchanged; `audit_logs` gets `POLL_UPDATED`. |

## TC-08 — Poll closure *(Stage 7)*

| | |
|---|---|
| **Steps** | Close an ACTIVE poll, then try to vote on it |
| **Expected** | Poll shows `CLOSED`; voting is rejected with *"This poll is closed."*; `closed_at` set. |

## TC-09 — Valid response submission *(Stage 8)*

| | |
|---|---|
| **Steps** | Logged-in user opens an ACTIVE poll, picks an option, submits |
| **Expected** | Green *"Response submitted successfully."* Row in `responses` with `response_hash` = 64 hex chars. |

## TC-10 — Duplicate response submission *(Stage 9)* ⭐

| | |
|---|---|
| **Steps** | Same user, same poll — submit a second time (normal UI, and again by replaying the POST with curl) |
| **Expected** | **UI:** friendly *"You have already voted in this poll."*<br>**Raw POST:** HTTP 409/400, **no second row**.<br>`SELECT COUNT(*) FROM responses WHERE user_id=? AND poll_id=?` → **1**.<br>`suspicious_activities` gains a `DUPLICATE_SUBMISSION` row. |

## TC-11 — Invalid option submission *(Stage 8/9)*

| | |
|---|---|
| **Steps** | Submit `optionId=99999` (does not exist) for a real poll |
| **Expected** | Rejected. **No** row inserted. `suspicious_activities` gains `INVALID_OPTION`. |

## TC-12 — Submission after poll closure *(Stage 8/9)*

| | |
|---|---|
| **Steps** | POST a vote for a `CLOSED` poll |
| **Expected** | Rejected with *"This poll is closed."*; no row; `suspicious_activities` gains `VOTE_AFTER_CLOSE`. |

## TC-13 — SHA-256 verification *(Stage 10)*

| | |
|---|---|
| **Steps** | Admin → Verify Integrity |
| **Expected** | All rows re-hashed. Status: **"All N responses verified — no tampering detected."** `integrity_ok = 1` everywhere. |

## TC-14 — Modified response detection *(Stage 10)* ⭐ |

| | |
|---|---|
| **Steps** | Stop Tomcat. Edit `database/polling.db` with DB Browser: change one row's `option_id`. Restart → Verify Integrity |
| **Expected** | That row flagged **FAILED**, `integrity_ok = 0`, a `HIGH` severity `suspicious_activities` row appears, dashboard counter turns red. |

## TC-15 — Audit log generation *(Stage 11)*

| | |
|---|---|
| **Steps** | Register, log in, log out, log in (fail), admin creates a poll, user votes |
| **Expected** | `audit_logs` contains in order: `USER_REGISTER`, `LOGIN_SUCCESS`, `LOGOUT`, `LOGIN_FAILED`, `POLL_CREATED`, `VOTE_SUBMITTED` — each with `created_at` and the correct actor id. |

## TC-16 — Unauthorized access *(Stage 6/15)*

| | |
|---|---|
| **Steps** | 1. Logged-out user opens `/polls`<br>2. Normal user opens `/admin/dashboard`<br>3. Normal user opens `/admin/*` directly |
| **Expected** | 1. 302 → `/login?next=%2Fpolls`<br>2. **403 Forbidden**, no admin data in the HTML<br>3. `suspicious_activities` gains `UNAUTHORIZED_ADMIN_ACCESS` **(flag raised in Stage 12)** |

> Parts 1-2 are the Stage 6 gate. Part 3 needs `suspicious_activities`,
> which is Stage 12's feature — the Stage 12 gate covers it.

## TC-17 — Session logout *(Stage 5)*

| | |
|---|---|
| **Steps** | Log in, click Log Out, then press browser Back |
| **Expected** | Redirect to home. Back button shows the **login page**, not the protected page. Old `JSESSIONID` no longer works. |

## TC-18 — CSRF protection *(Stage 5/15)*

| | |
|---|---|
| **Steps** | POST to `/register` or `/vote` **without** the `_csrf` field (or with a stale token) |
| **Expected** | HTTP 400 *"Your form session expired..."* and **no** database change. |

## TC-19 — SQL injection attempt *(Stage 15)*

| | |
|---|---|
| **Steps** | Login email field: `x' OR '1'='1` |
| **Expected** | Login fails. No error page, no stack trace, no data returned. |

## TC-20 — XSS attempt *(Stage 15)*

| | |
|---|---|
| **Steps** | Register username `<script>alert(1)</script>` (if validation allows) or set a poll title to `<img src=x onerror=alert(1)>` |
| **Expected** | Shown as **literal text**, alert never fires. View-source shows `&lt;script&gt;`. |

---

## Stage → Test mapping (which gate blocks which stage)

| Stage | Must pass before moving on |
|---|---|
| 4 | App boots; `polling.db` exists with **7 tables** |
| 5 | TC-01, TC-02, TC-03, TC-04, TC-17, TC-18 |
| 6 | TC-05, TC-16 parts 1-2 (part 3's flag is raised in Stage 12) |
| 7 | TC-06, TC-07, TC-08 |
| 8 | TC-09, TC-11 |
| 9 | TC-10, TC-12 |
| 10 | TC-13, TC-14 |
| 11 | TC-15 |
| 12 | TC-10 (suspicious row), TC-16 (flag raised) |
| 13 | Percentages correct for a known 10-vote sample |
| 14 | All 8 dashboard counters correct |
| 15 | TC-19, TC-20 + full regression of the above |
| 16 | Repo clean, README complete, no secrets committed |
