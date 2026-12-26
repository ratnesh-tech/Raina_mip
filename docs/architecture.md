# Stage 1 — System Architecture

## 1. What is Architecture?

Architecture matlab: **project ke kitne hisse hain, aur wo hisse aapas me kaise baat karte hain.**

Instead of writing one giant 2000-line Java file, we split the work into **5 layers**.
Each layer has **one job only** (Single Responsibility Principle — a core OOP concept).

---

## 2. The 5 Layers (Layered Architecture)

```
┌─────────────────────────────────────────────────────────┐
│  1. PRESENTATION LAYER   — HTML + CSS                   │
│     (User ko dikhta hai: forms, buttons, results)       │
└───────────────────────────┬─────────────────────────────┘
                            │  HTTP request (GET / POST)
                            ▼
┌─────────────────────────────────────────────────────────┐
│  2. CONTROLLER LAYER    — Java Servlets                 │
│     (Request padhta hai, session check karta hai,      │
│      sahi Service ko call karta hai, response bhejta)   │
└───────────────────────────┬─────────────────────────────┘
                            │  Java method call
                            ▼
┌─────────────────────────────────────────────────────────┐
│  3. SERVICE LAYER       — Business logic + security     │
│     (Rules: "ek user ek poll par ek vote",              │
│      password hash karna, duplicate check,             │
│      SHA-256 generate karna)                           │
└───────────────────────────┬─────────────────────────────┘
                            │  Java method call
                            ▼
┌─────────────────────────────────────────────────────────┐
│  4. DAO LAYER           — JDBC (PreparedStatement)      │
│     (Sirf SQL queries: INSERT / SELECT / UPDATE)       │
│     Business logic YAHAN NAHI hoti                     │
└───────────────────────────┬─────────────────────────────┘
                            │  JDBC API
                            ▼
┌─────────────────────────────────────────────────────────┐
│  5. DATABASE LAYER      — SQLite file (polling.db)      │
└─────────────────────────────────────────────────────────┘
```

### Golden Rule
> **Servlet ke andar SQL query nahi likhi jaati. Servlet ke andar business rule nahi hota.**
> Servlet = *traffic police* (direction deta hai), Service = *judge* (rule lagata hai),
> DAO = *clerk* (kaagaz par entry karta hai).

---

## 3. Request–Response Flow (step by step)

Example: User votes in a poll.

```
Step 1  BROWSER    → HTML form submit karta hai  →  POST /vote
Step 2  CONTROLLER → VoteServlet.service()       →  session check (logged in?)
Step 3  CONTROLLER → VoteService.submitVote()    →  call karta hai
Step 4  SERVICE    → validate: poll open hai? option valid hai? pehle vote to nahi?
Step 5  SERVICE    → SHA-256 hash generate karta hai response data ka
Step 6  DAO        → ResponseDao.insert()        →  PreparedStatement se INSERT
Step 7  DAO        → UNIQUE(user_id, poll_id) constraint duplicate rokta hai
Step 8  DAO        → transaction commit karta hai
Step 9  SERVICE    → AuditLogDao.write("VOTE_SUBMITTED")  +  hash return
Step 10 CONTROLLER → 302 redirect → success page (confirmation message)
Step 11 BROWSER    → "✅ Response submitted successfully" dikhata hai
```

**Hinglish summary:** Browser form bhejta hai → Servlet padhta hai → Service rule check
karta hai → DAO database me likhta hai → Servlet wapas page bhejta hai.

---

## 4. Why not one big file?

| Approach | Problem |
|---|---|
| One `Main.java` with everything | Ek bug fix karne par poora file todta hai. Testing impossible. |
| **Layered (our choice)** | Ek layer badlo to baaki safe. Test alag alag. Samajhna easy. |

---

## 5. Technology Stack (fixed by PRD — do not change)

| Layer | Technology | Why |
|---|---|---|
| Presentation | HTML + CSS | Simple, no framework allowed |
| Controller | Java Servlets | Handles HTTP |
| Service | Plain Java (OOP) | Business rules |
| DAO | JDBC | Standard Java DB connectivity |
| Database | SQLite | Single file, zero setup, perfect for college project |
| Hashing | `java.security.MessageDigest` (SHA-256) | Built into Java |
| Password hashing | `javax.crypto.SecretKeyFactory` PBKDF2 | Built into Java |
| Server | Apache Tomcat 10.1 | Servlet container |
| VCS | Git + GitHub | Version control |

**Explicitly NOT used (as per PRD):** Spring Boot, React, Node, MongoDB, PHP, MySQL, Angular.

---

## 6. Security Architecture Summary

```
Password        → PBKDF2-With-HMAC-SHA256, 120k iterations, 16-byte random salt
Session         → Server-side HttpSession, cookie is container-managed (HttpOnly)
Auth            → Filter chain: AuthFilter (user), AdminFilter (admin)
CSRF            → Per-session token stored in HttpSession, validated on every POST
SQL Injection   → PreparedStatement only, never string concatenation
XSS             → All output HTML-escaped with a custom Escaper util
Integrity       → SHA-256 hash stored beside each response row
Audit           → Every state-changing action writes to audit_logs
```

---

## 7. Diagram: Component / Deployment

```
                    ┌──────────────────────┐
                    │  Browser (Client)    │
                    └──────────┬───────────┘
                               │ HTTP :8080
                    ┌──────────▼───────────┐
                    │  Apache Tomcat 10.1  │
                    │  webapps/secure-     │
                    │  polling.war         │
                    │  ┌────────────────┐  │
                    │  │ Filters        │  │
                    │  │ Servlets       │  │
                    │  │ Services       │  │
                    │  │ DAOs           │  │
                    │  └───────┬────────┘  │
                    └──────────┼───────────┘
                               │ JDBC (sqlite-jdbc)
                    ┌──────────▼───────────┐
                    │ database/polling.db  │  ← single SQLite file
                    └──────────────────────┘
```

---

## Next
Read `database-design.md` for the full schema + ER diagram, then `milestones.md`.
