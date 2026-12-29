# Deploy on Render — Live Demo Guide

> **Kyun Render?** Ye project Java Servlets + Apache Tomcat + SQLite hai —
> ek JVM process ke andar chalta hai. **Vercel** static files aur
> Node/Python serverless functions host kar sakta hai, Java/Tomcat nahi.
> **Render** Docker images chala sakta hai, aur free plan par bhi — isliye
> yahan deploy karte hain.

## Kya deploy hota hai

```
GitHub repo (main branch)
   │  har push par auto-deploy
   ▼
Render Docker build:
  Stage 1: eclipse-temurin:21-jdk  → javac + jar → secure-polling.war
  Stage 2: tomcat:10.1-jre21       → WAR deploy, entrypoint.sh start
   ▼
https://secure-polling.onrender.com/secure-polling/
```

Files jo is deploy ko define karti hain (sab repo root par):

| File | Kaam |
|---|---|
| `Dockerfile` | Multi-stage build: JDK me WAR, Tomcat me run |
| `docker/entrypoint.sh` | `$PORT` par Tomcat port set karke `catalina.sh run` |
| `render.yaml` | Blueprint: service, free plan, health check, env vars |
| `.dockerignore` | `tools/`, `lib/`, DB files context se exclude |
| `.gitattributes` | `*.sh` hamesha LF (Windows CRLF shebang todti hai) |

## Step-by-step (pehli baar, ~10 minute)

1. **GitHub account + repo** ready hona chahiye
   (`ratnesh-tech/Raina_mip`, main branch par latest code).
2. **<https://render.com>** par GitHub se sign up karo (free plan).
3. Dashboard me: **New + → Blueprint**.
4. **Connect a repository** → `ratnesh-tech/Raina_mip` select karo
   (Render ko repo access permission deni hogi).
5. Render `render.yaml` detect karega. Prompt aayega:

   > **POLLING_ADMIN_PASSWORD** — ek strong password daalo aur
   > **kahin save kar lo** (password manager / notepad).

   Username fixed hai: **`admin`**.
6. **Apply Blueprint / Deploy** par click karo.
   Build ~3–5 minute leta hai (Tomcat image pull + 2 JAR download +
   javac compile). Logs tab me `BUILD SUCCESSFUL` aur Tomcat boot
   dikhna chahiye.
7. Deploy ke baad service URL milta hai:
   `https://secure-polling.onrender.com/secure-polling/`
   → landing page 200 aaye = kaam kar raha hai.
8. **`/admin/login`** par jao → username `admin`, wo password jo
   step 5 me daala tha → Administrator Dashboard.

## Free plan ke limits (honest list)

| Limit | Kya matlab | Koi dikkat?
|---|---|---|
| **15 min idle → sleep** | Site chup rehti hai to instance band. Pehla request **30–90 sec** slow (Tomcat cold start), phir normal. | Normal hai; demo ke liye theek. |
| **SQLite DB ephemeral** | Container restart/redeploy par `polling.db` **fresh** ban jaata hai (schema + admin wapas). Users/polls/responses reset. | Demo ke liye theek — data chahiye to paid plan + persistent disk (`disk:` yaml) lagta hai. |
| **0.1 CPU / 512 MB** | Boot thoda slow, app halka hai — kaafi. | Nahi. |
| **Auto-deploy on push** | `main` par har push = automatic rebuild + deploy. | Feature hai, limit nahi. |

> **DB reset hone par bhi admin login kaam karega** — password
> `POLLING_ADMIN_PASSWORD` env var se aata hai (database file me nahi),
> har naye container me wahi value rehti hai.

## Local Docker test (optional — agar machine par Docker ho)

```powershell
docker build -t secure-polling .
docker run -p 8080:8080 -e POLLING_ADMIN_PASSWORD=admin123 secure-polling
# -> http://localhost:8080/secure-polling/
```

Windows/local Tomcat setup (`scripts\*.bat`) bilkul same code chalata hai —
Docker sirf packaging ka doosra tareeqa hai, koi code change nahi.

## Troubleshooting

| Symptom | Kahan dekho / kya karo |
|---|---|
| Build fail | Render → service → **Logs** → build logs. Aam: Maven Central download fail (retry), javac error (wahi error local `scripts\build.bat` par bhi aayegi). |
| Deploy "unhealthy" | Logs me `[entrypoint] Tomcat listening on port ...` dhoondho. Agar `WARNING: port ... not found` aaye to server.xml pattern badla hai — Dockerfile/entrypoint check karo. |
| Site slow pehli baar | Free plan sleep + cold start — normal. Refresh karo. |
| Admin login fail | Environment section me `POLLING_ADMIN_PASSWORD` set hai? Nahi to manually add karo aur **Restart** karo (password pehle se set ho to AdminSeeder change nahi karta — pehli startup wala value hi chalega; naya password chahiye to env badal ke DB reset karna hoga). |
| Kuch aur | Render → **Logs** tab: saara Tomcat + app output (`java.util.logging`) yahin aata hai. |

## Production me kya alag hoga (aage ka roadmap)

- **Persistent disk** (paid plan): `render.yaml` me `disk:` block add karo —
  DB restarts me survive karegi.
- **Custom domain** + HTTPS (Render automatically `onrender.com` par
  TLS deta hai; custom domain `domains:` se).
- **PostgreSQL** nahi — PRD stack SQLite maangta hai, aur SQLite
  single-user demo ke liye sahi hai. `security-risks.md` §8 me honest
  limitations likhi hain.
