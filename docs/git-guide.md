# Stage 3 — Git & GitHub Guide (beginner level)

> PRD Section 12: "I am a Git beginner. Teach me..." — yeh file wahi hai.

---

## 1. What is Git?

**Git = ek time-machine for your project.**

Jab aap koi file change karte ho, Git yaad rakhta hai ki *pehle kya tha* aur
*ab kya hai*. Aap kisi bhi purane point par wapas ja sakte ho.

- Git ek **Version Control System (VCS)** hai.
- Yeh **local** hai — aapki apni machine par kaam karta hai, internet nahi chahiye.

### Hinglish analogy
> Git ek **photocopy wala** hai jo har change ki photo kheench ke rakhta hai.
> "Bhai pichhli wali photo dikha" → `git log` / `git diff`.

---

## 2. What is GitHub?

**GitHub = Git ka online ghar.**

Aapke local Git repo ko internet par upload karne ki jagah. Isse:
- Aapka code **backup** rehta hai
- **Dekhne/clone** karne wale log access kar sakte hain
- **Collaboration** possible hota hai

```
   YOUR LAPTOP                      GITHUB.COM
┌─────────────────┐               ┌─────────────────┐
│  C:\Raina_MIP   │   git push    │  Raina_mip.git  │
│  (working copy) │ ────────────► │  (remote copy)  │
│                 │  git pull ◄── │                 │
└─────────────────┘               └─────────────────┘
     local repo                       remote repo
```

**Analogy:** Google Drive aapke files ka online backup hai — GitHub exactly
wahi karta hai, lekin *har change ka history* rakhta hai.

---

## 3. What is a Repository (repo)?

**Repo = project folder + uska poora history.**

Ek folder jisme `.git` naam ka hidden folder ho. Wahi `.git` folder saara
history store karta hai.

```powershell
# Repo banana (ek baar)
git init

# Repo me kya status hai — dikhata hai
git status
```

Humara repo: <https://github.com/ratnesh-tech/Raina_mip>

---

## 4. What is a Commit?

**Commit = ek snapshot + uska label (message).**

```
file change  ──►  git add  ──►  git commit
  (working)        (staging)       (history)
```

| Term | Kya karta hai | Hinglish |
|---|---|---|
| **Working directory** | Aapki asli files | "Jo abhi likh raha hoon" |
| **Staging area (index)** | Kaunsi changes agli baar save hon | "Photograph ke liye select kiya" |
| **Commit** | Snapshot save + message | "Photo khinch li, naam likh diya" |

```powershell
git add README.md          # ek file stage karo
git add .                  # sab kuch stage karo
git status                 # dekho kaunsi file kahan hai
git commit -m "Stage-1: added project docs"   # save karo
git log --oneline          # purane commits dikhao
```

### ⚠️ Commit message kaisa hona chahiye
```
✅ Stage-1: Project blueprint - architecture and ER diagram
✅ fix: duplicate vote check failed on closed poll
❌ update
❌ asdfasdf
❌ final final2
```
**Kyun?** 6 mahine baad jab aap log dekhoge, tab pata chalega *kya hua tha*.

---

## 5. What are Branches?

**Branch = parallel version of your project, without breaking the main one.**

```
main ─────●─────●─────●─────●─────►   (stable, deployable)
                \
feature-x        ●─────●─────►        (nayi feature pe kaam)
                         \
                         (merge back)
```

```powershell
git branch feature-polling    # naya branch banao
git checkout feature-polling  # us par chalo  (ya: git switch feature-polling)
git checkout main             # wapas main par
git merge feature-polling     # main me daal do
```

**Hum is project me simple rahenge:** ek hi `main` branch, har stage par ek
commit. (Branches tab zaroori hain jab 2 log saath me kaam karein.)

---

## 6. The Exact Commands Used in This Project

### One-time setup
```powershell
# Kya Git installed hai?
git --version

# Kiske naam se commit hoga? (ek baar set hota hai)
git config --global user.name  "ratnesh-tech"
git config --global user.email "rainasingh913115@gmail.com"

# Folder ko Git repo banao (-b main = default branch ka naam)
cd C:\Raina_MIP
git init -b main

# GitHub wale remote se jodo (naam: origin)
git remote add origin https://github.com/ratnesh-tech/Raina_mip.git

# Pehli baar credentials yaad rakhne ke liye
git config --global credential.helper manager
```

### Har stage ke baad (repeat hota hai)
```powershell
# 1. Dekho kaunsi files badli hain
git status

# 2. Stage karo (ya phir 1 me hi git add -A)
git add .

# 3. Commit karo meaningful message ke saath
git commit -m "Stage-4: SQLite schema and JDBC connection"

# 4. GitHub par bhejo
git push origin main
```

---

## 7. Command-by-Command Explanation

| Command | Kya karta hai (simple English) |
|---|---|
| `git init -b main` | Current folder ko Git repo banata hai, default branch `main` |
| `git remote add origin <url>` | "origin" naam se GitHub ka address save karta hai |
| `git status` | Batata hai: kaunsi files modified / staged / untracked hain |
| `git add .` | Saare changes ko "next commit me include" list me daalta hai |
| `git commit -m "..."` | Snapshot save karta hai history me, message ke saath |
| `git push origin main` | Local `main` branch GitHub par bhejta hai |
| `git pull origin main` | GitHub se naye changes local me laata hai |
| `git log --oneline` | Commit history chhoti form me dikhata hai |
| `git diff` | "Exactly kya badla" dikhata hai, line by line |
| `git clone <url>` | Poora repo internet se copy karta hai |

---

## 8. What NEVER goes into Git (PRD Section 12)

```powershell
# Humne .gitignore me ye sab block kiya hai:
build/          # har baar dobara banta hai
tools/          # Apache Tomcat - 50MB+
lib/*.jar       # libraries - setup.bat se aa jaate hain
database/*.db   # REAL user data + runtime file
*.log           # logs
.env, *.key     # secrets
```

**Kyun?**
- `tools/` aur `lib/*.jar` → repo 100MB+ ho jayega, clone karna mushkil
- `database/*.db` → isme **real usernames, passwords (hashed), votes** hain.
  PRD: *"Never upload real voter or polling data."*
- `.env` / keys → GitHub par permanently leak ho jaate hain

> **Rule of thumb:** Agar file **dobara ban sakti hai** ya **secret hai** →
> commit mat karo.

---

## 9. Common Errors & Fixes

| Error | Cause | Fix |
|---|---|---|
| `fatal: not a git repository` | `git init` nahi chalaya, ya galat folder me ho | `cd` sahi folder → `git init` |
| `remote origin already exists` | remote pehle se add hai | `git remote set-url origin <url>` |
| `rejected - non-fast-forward` | GitHub par local se alag commits hain | `git pull origin main --rebase` phir push |
| `Please commit your changes or stash them` | Uncommitted changes hain | `git add . && git commit -m "..."` |
| `Permission denied` / auth hang | GitHub credentials nahi mili | Sign-in window complete karo, ya PAT use karo |
| `LF will be replaced by CRLF` (warning) | Windows vs Unix line endings | **Warning hai, error nahi** — ignore safe hai |
| Push blocked by secret scanning | Accidentally committed a password | `git rm --cached <file>`, commit, **aur password rotate karo** |

---

## 10. Everyday Workflow Diagram

```
   ┌──────────────┐
   │ Edit files   │  ← aap yahan kaam karte ho
   └──────┬───────┘
          ▼
   ┌──────────────┐
   │ git status   │  ← "kya badla?"
   └──────┬───────┘
          ▼
   ┌──────────────┐
   │ git add .    │  ← "ye changes agli baar save karo"
   └──────┬───────┘
          ▼
   ┌──────────────────────────┐
   │ git commit -m "Stage-N"  │  ← "save permanently + label"
   └──────┬───────────────────┘
          ▼
   ┌──────────────┐
   │ git push     │  ← "GitHub par upload"
   └──────┬───────┘
          ▼
   ┌──────────────┐
   │ GitHub       │  ← backup + dikhne ke liye
   └──────────────┘
```

---

## 11. Viva Questions (Git)

**Q. Difference between Git and GitHub?**
> Git = version control tool, *local* hai. GitHub = uska *online hosting service*.

**Q. What does `git add` do?**
> Changes ko staging area me le jaata hai — matlab agli commit me include honge.

**Q. What is a commit hash?**
> Har commit ka unique 40-character SHA-1 ID. Jaise `646db09`. Isse ek commit
> ko duniya me koi aur copy nahi kar sakta — koi bhi change hash badal deta hai.

**Q. Why `.gitignore`?**
> Taaki build output, secrets aur badi files repo me na jaayein.

**Q. What happens if you `git push` without `git commit`?**
> Kuch nahi — push sirf *committed* snapshots bhejta hai. Uncommitted changes
> local hi rehte hain.
