# Stage 15 acceptance test - security review.
#
# Gate (TEST-CASES.md stage mapping): "TC-19, TC-20 + full regression
# of the above".
#   TC-19: SQL injection attempt  - login fails, no error page, no
#          stack trace, no data returned (plus injection tried on
#          vote/status/title/registration inputs).
#   TC-20: XSS attempt            - shown as literal text, view
#          source shows &lt;...&gt;, never a raw tag.
# Plus a storage/header review: security headers, HttpOnly cookie,
# no plaintext password, DB/WEB-INF/credentials not web-reachable.
#
# Full regression = the stage5..stage14 suites, run separately.
#
# ASCII ONLY: Windows PowerShell 5.1 reads .ps1 files with the system ANSI
# codepage unless there is a UTF-8 BOM, so non-ASCII here would be
# corrupted before the script runs.
$ErrorActionPreference = 'SilentlyContinue'
$base = 'http://localhost:8080/secure-polling'
$root = 'C:\Raina_MIP'
Set-Location $root
$credsFile = Join-Path $root 'database\admin-credentials.txt'
$jarFile = Join-Path $root 'lib\sqlite-jdbc-3.55.0.0.jar'
$probe   = Join-Path $root 'tests\QueryProbe.java'

$script:pass = 0; $script:fail = 0
function Check($name, $cond, $detail) {
    if ($cond) { Write-Host "  PASS  $name" -ForegroundColor Green;  $script:pass++ }
    else       { Write-Host "  FAIL  $name  ->  $detail" -ForegroundColor Red; $script:fail++ }
}
function Get-Csrf($jar, $path) {
    $html = [string](curl.exe -s -b $jar -c $jar "$base$path")
    $m = [regex]::Match($html, 'name="_csrf"\s+value="([^"]+)"')
    if ($m.Success) { return $m.Groups[1].Value }
    return $null
}
function Get-Body($jar, $path) { return [string](curl.exe -s -b $jar -c $jar "$base$path") }
function Get-Code($jar, $path) {
    return [string](curl.exe -s -o NUL -b $jar -c $jar -w '%{http_code}' "$base$path")
}
function Get-Headers($jar, $path) {
    return [string](curl.exe -s -D - -o NUL -b $jar -c $jar "$base$path")
}
function New-Jar($tag) {
    $jar = Join-Path $env:TEMP ("s15-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# Returns "STATUS|REDIRECT_URL|BODY"
function Post-Pairs($jar, $path, $pairs) {
    $tmp = Join-Path $env:TEMP ("b15-" + [guid]::NewGuid().ToString('N') + '.html')
    $a = @('-s','-b',$jar,'-c',$jar,'-o',$tmp,'-w','%{http_code}|%{redirect_url}','-X','POST')
    foreach ($p in $pairs) { $a += @('--data-urlencode', "$($p[0])=$($p[1])") }
    $meta = [string](& curl.exe @a "$base$path")
    $body = ''
    if (Test-Path $tmp) { $body = Get-Content $tmp -Raw; Remove-Item $tmp -Force }
    $i = $meta.IndexOf('|')
    if ($i -lt 0) { return "$meta||$body" }
    return ($meta.Substring(0,$i) + '|' + $meta.Substring($i+1) + '|' + $body)
}
function Post-Map($jar, $path, $map) {
    $pairs = @()
    foreach ($k in $map.Keys) { $pairs += ,@($k, $map[$k]) }
    return Post-Pairs $jar $path $pairs
}
# Read-only SQL; returns data lines only (no COLS=/ROWS=).
function Q($sql) {
    $out = & java --class-path $jarFile $probe $sql 2>&1
    $data = @()
    foreach ($line in $out) {
        $l = [string]$line
        if ($l -and $l -notlike 'COLS=*' -and $l -notlike 'ROWS=*') { $data += $l }
    }
    return ,$data
}

# ===============================================================
# Setup: admin + one normal viewer
# ===============================================================
Write-Host "`n=== Setup ===" -ForegroundColor Cyan

$adminUser = ''; $adminPass = ''
foreach ($line in (Get-Content $credsFile)) {
    if ($line -match '^username=(.+)$') { $adminUser = $Matches[1].Trim() }
    if ($line -match '^password=(.+)$') { $adminPass = $Matches[1].Trim() }
}
$jarA = New-Jar 'admin'
Post-Map $jarA '/admin/login' @{
    _csrf=(Get-Csrf $jarA '/admin/login'); username=$adminUser; password=$adminPass; next='/admin'
} | Out-Null
Check "admin logged in" ((Get-Body $jarA '/admin/dashboard') -like '*Administrator Dashboard*') "no dashboard"

$stamp = Get-Random
$jarV = New-Jar 'viewer'
Post-Map $jarV '/register' @{
    _csrf=(Get-Csrf $jarV '/register'); username="s15user$stamp"
    email="s15user$stamp@example.com"; password='Passw0rd1'; confirm='Passw0rd1'
} | Out-Null
Post-Map $jarV '/login' @{
    _csrf=(Get-Csrf $jarV '/login'); username="s15user$stamp@example.com"
    password='Passw0rd1'; next='/polls'
} | Out-Null
Check "viewer logged in" ((Get-Body $jarV '/polls') -like '*Active Polls*') "no /polls"

$usersBefore  = [int](Q "SELECT COUNT(*) FROM users")[0]
$respBefore   = [int](Q "SELECT COUNT(*) FROM responses")[0]
$pollsBefore  = [int](Q "SELECT COUNT(*) FROM polls")[0]

# ===============================================================
# TC-19 - SQL injection attempt
# ===============================================================
Write-Host "`n=== TC-19: SQL injection ===" -ForegroundColor Cyan

# The PRD payload, plus the usual variants, all in the login email
# field. Every one must fail as a normal bad login: 200 + form error,
# never a stack trace, never a session.
$payloads = @("x' OR '1'='1", "' OR '1'='1' --", "admin'--", "' OR ''='")
$n = 0
foreach ($p in $payloads) {
    $n++
    $j = New-Jar ("sqli$n")
    $r = Post-Map $j '/login' @{
        _csrf=(Get-Csrf $j '/login'); username=$p; password='whatever1'; next='/polls'
    }
    $code = ($r -split '\|',3)[0]
    $body = ($r -split '\|',3)[2]

    Check "payload $n fails as a normal login" ($code -eq '200' -and $body -like '*Invalid credentials*') "code=$code"
    Check "payload ${n}: no stack trace, no SQL error, no user data" (
        ($body -notlike '*Exception*') -and ($body -notlike '*SQLITE*') -and
        ($body -notlike '*org.sqlite*') -and ($body -notlike '*java.sql*') -and
        ($body -notlike '*password_hash*') -and
        # NB: NOT '*@example.com*' - the login page's own
        # placeholder="you@example.com" would match that. Check a REAL
        # registered address instead (user data must never appear).
        ($body -notlike ('*' + "s15user$stamp@example.com" + '*'))
    ) "leak"
    $c2 = Get-Code $j '/polls'
    Check "payload $n granted no session" ($c2 -eq '302') "code=$c2"
}

# The identifier is re-rendered into the form - it must come back
# ESCAPED, quotes and all (Template auto-escapes non-_html keys).
# Fresh jar: a logged-in session gets bounced off /login, so the form
# (and its CSRF token) would never be fetched.
$jarX = New-Jar 'reflect'
$r = Post-Map $jarX '/login' @{
    _csrf=(Get-Csrf $jarX '/login'); username="x' OR '1'='1"; password='whatever1'; next='/polls'
}
$code = ($r -split '\|',3)[0]; $refBody = ($r -split '\|',3)[2]
Check "payload re-rendered escaped (no quote breakout)" (
    ($code -eq '200') -and
    ($refBody -like '*x&#39; OR &#39;1&#39;=&#39;1*') -and
    ($refBody -notlike '*value="x''*')
) "code=$code not escaped"

# A REAL account with an injection password must still fail - the
# password is checked against a PBKDF2 hash, never interpolated SQL.
$jarR = New-Jar 'realacct'
$r = Post-Map $jarR '/login' @{
    _csrf=(Get-Csrf $jarR '/login'); username="s15user$stamp@example.com"
    password="' OR '1'='1'"; next='/polls'
}
$code = ($r -split '\|',3)[0]; $body = ($r -split '\|',3)[2]
Check "real account + injection password still fails" ($code -eq '200' -and $body -like '*Invalid credentials*') "code=$code"
Check "that attempt granted no session" ((Get-Code $jarR '/polls') -eq '302') "logged in!"

# Injection through other numeric inputs: parseId() turns garbage
# into -1, so the service answers "not found", not SQL.
$vp = @( ,@('_csrf', (Get-Csrf $jarV '/polls'))
        ,@('pollId', '1 OR 1=1')
        ,@('optionId', '2 OR 2=2') )
$r = Post-Pairs $jarV '/vote' $vp
$code = ($r -split '\|',3)[0]
Check "vote pollId='1 OR 1=1' -> 404 (rejected before SQL)" ($code -eq '404') "code=$code"
Check "no response row appeared" (([int](Q "SELECT COUNT(*) FROM responses")[0]) -eq $respBefore) "rows changed"

$r = Post-Map $jarA '/admin/polls/status' @{
    _csrf=(Get-Csrf $jarA '/admin/polls'); id='1; DROP TABLE polls;--'; action='close'
}
$code = ($r -split '\|',3)[0]
Check "status id injection handled as a normal error" ($code -eq '302') "code=$code"
Check "polls table still exists" ((Q "SELECT name FROM sqlite_master WHERE name='polls'")[0] -eq 'polls') "TABLE DROPPED"
Check "no poll status changed" (([int](Q "SELECT COUNT(*) FROM polls")[0]) -eq $pollsBefore) "polls changed"

# Registration username with a classic payload - blocked by the
# username rule (letters/numbers/underscore only) BEFORE any SQL.
# Fresh jar: /register bounces an already-logged-in session, which
# would leave us without a CSRF token (400, not a validation error).
$jarS = New-Jar 'sqlireg'
$r = Post-Map $jarS '/register' @{
    _csrf=(Get-Csrf $jarS '/register'); username="' OR '1'='1'"
    email="sqli$stamp@example.com"; password='Passw0rd1'; confirm='Passw0rd1'
}
$code = ($r -split '\|',3)[0]; $body = ($r -split '\|',3)[2]
Check "SQLi username rejected by validation" ($code -eq '200' -and $body -like '*Username must be 3-30 characters*') "code=$code"
Check "no such user row was created" ((Q "SELECT COUNT(*) FROM users WHERE username = ''' OR ''1''=''1'''")[0] -eq '0') "user created"

# A title full of SQL is just TEXT when PreparedStatement is used:
# the poll is created normally and nothing else is affected.
$sqlTitle = "Stage15 SQLi ' OR '1'='1' --"
$pairs = @( ,@('_csrf', (Get-Csrf $jarA '/admin/polls/new'))
           ,@('title', $sqlTitle)
           ,@('description', 'TC-19 fixture') )
$pairs += ,@('option', 'Yes')
$pairs += ,@('option', 'No')
Post-Pairs $jarA '/admin/polls/new' $pairs | Out-Null
Check "poll with SQLi title stored literally" (
    ([int](Q "SELECT COUNT(*) FROM polls")[0]) -eq ($pollsBefore + 1)
) "not created"
Check "its title survived verbatim in the DB" (
    ((Q "SELECT title FROM polls ORDER BY id DESC LIMIT 1")[0]) -eq $sqlTitle
) "title mangled"
Check "users table untouched by all injection attempts" (
    ([int](Q "SELECT COUNT(*) FROM users")[0]) -eq $usersBefore
) "users changed"

# ===============================================================
# TC-20 - XSS attempt
# ===============================================================
Write-Host "`n=== TC-20: XSS ===" -ForegroundColor Cyan

# 1) Registration-level attempts (validation rejects both). Fresh
# jars - see the note in TC-19 about /register bouncing sessions.
$jarX1 = New-Jar 'xssreg1'
$r = Post-Map $jarX1 '/register' @{
    _csrf=(Get-Csrf $jarX1 '/register'); username='<script>alert(1)</script>'
    email="xss1$stamp@example.com"; password='Passw0rd1'; confirm='Passw0rd1'
}
$code = ($r -split '\|',3)[0]; $body = ($r -split '\|',3)[2]
Check "script username rejected by validation" ($code -eq '200' -and $body -like '*Username must be 3-30 characters*') "code=$code"
Check "raw script tag never echoed back" ($body -notlike '*<script>alert(1)</script>*') "RAW TAG"
Check "no such user in DB" ((Q "SELECT COUNT(*) FROM users WHERE username = '<script>alert(1)</script>'")[0] -eq '0') "user created"

$jarX2 = New-Jar 'xssreg2'
$r = Post-Map $jarX2 '/register' @{
    _csrf=(Get-Csrf $jarX2 '/register'); username="xssmail$stamp"
    email='<img src=x onerror=alert(1)>@evil.com'; password='Passw0rd1'; confirm='Passw0rd1'
}
$code = ($r -split '\|',3)[0]; $body = ($r -split '\|',3)[2]
Check "img-tag email rejected by validation" ($code -eq '200' -and $body -like '*Please enter a valid email address*') "code=$code"
Check "raw img tag never echoed back" ($body -notlike '*<img src=x*') "RAW TAG"

# 2) Stored XSS: the poll form takes arbitrary text (that is its job),
# so escaping on OUTPUT is the defence under test.
$xssTitle = '<img src=x onerror=alert(1)>'
$xssDesc  = '</div><script>alert(2)</script>'
$xssOpt   = '<svg onload=alert(3)>'
$pairs = @( ,@('_csrf', (Get-Csrf $jarA '/admin/polls/new'))
           ,@('title', $xssTitle)
           ,@('description', $xssDesc) )
$pairs += ,@('option', $xssOpt)
$pairs += ,@('option', 'Plain Option')
Post-Pairs $jarA '/admin/polls/new' $pairs | Out-Null
$xssId = (Q "SELECT id FROM polls ORDER BY id DESC LIMIT 1")[0]
Check "XSS fixture poll created" ($xssId -ne $null -and $xssId -ne '') "id=$xssId"
Post-Map $jarA '/admin/polls/status' @{
    _csrf=(Get-Csrf $jarA '/admin/polls'); id=$xssId; action='activate'
} | Out-Null

$escapedTitle = '&lt;img src=x onerror=alert(1)&gt;'

# Admin poll list.
$b = Get-Body $jarA '/admin/polls'
Check "admin list shows the title as literal text" ($b -like "*$escapedTitle*") "not shown"
Check "admin list has no raw tag" ($b -notlike '*<img src=x*') "RAW TAG"

# User polls page (active poll + option text).
$b = Get-Body $jarV '/polls'
Check "user polls page shows literal text" ($b -like "*$escapedTitle*") "not shown"
Check "user polls page has no raw tag" ($b -notlike '*<img src=x*') "RAW TAG"
Check "option text escaped too" ($b -like '*&lt;svg onload=alert(3)&gt;*' -and $b -notlike '*<svg onload*') "RAW TAG"

# The title also flows into audit details (dashboard, Stage 14).
$b = Get-Body $jarA '/admin/dashboard'
Check "audit details show the escaped title" ($b -like "*title=$escapedTitle*") "not escaped"
Check "audit table has no raw tag" ($b -notlike '*<img src=x*') "RAW TAG"

# Close it - results pages are a second rendering path.
Post-Map $jarA '/admin/polls/status' @{
    _csrf=(Get-Csrf $jarA '/admin/polls'); id=$xssId; action='close'
} | Out-Null

$b = Get-Body $jarV '/results'
Check "results list shows literal text" ($b -like "*$escapedTitle*") "not shown"
Check "results list has no raw tag" ($b -notlike '*<img src=x*') "RAW TAG"

$b = Get-Body $jarV "/results?id=$xssId"
Check "results detail shows literal text" ($b -like "*$escapedTitle*") "not shown"
Check "description escaped (slashes too)" (
    $b -like '*&lt;&#47;div&gt;&lt;script&gt;alert(2)&lt;&#47;script&gt;*'
) "not escaped"
Check "results detail has no raw script" ($b -notlike '*<script>alert(2)*') "RAW TAG"

# 3) Reflected XSS: a failed login echoes the identifier back.
# Fresh jar (logged out) so /login actually renders the form.
$jarRef = New-Jar 'xssreflect'
$r = Post-Map $jarRef '/login' @{
    _csrf=(Get-Csrf $jarRef '/login'); username='<img src=x onerror=alert(4)>'
    password='whatever1'; next='/polls'
}
$code = ($r -split '\|',3)[0]; $body = ($r -split '\|',3)[2]
Check "reflected payload shown as literal text" ($code -eq '200' -and $body -like '*&lt;img src=x onerror=alert(4)&gt;*') "not escaped"
Check "reflected payload never a raw tag" ($body -notlike '*<img src=x onerror=alert(4)>*') "RAW TAG"

# 4) Script inside a URL path -> constant 404 page, no reflection.
$jar404 = New-Jar 'nf'
$code = [string](curl.exe -s -o NUL -b $jar404 -c $jar404 -w '%{http_code}' "$base/no-such-page%3Cscript%3Ealert(1)%3C/script%3E")
$nfBody = Get-Body $jar404 '/no-such-page'
Check "script in URL path -> 404" ($code -eq '404') "code=$code"
Check "404 page reflects nothing" ((Get-Body $jar404 '/no-such-page%3Cscript%3Ealert(1)%3C/script%3E') -notlike '*<script>alert(1)*') "RAW TAG"

# ===============================================================
# Security review (headers, cookie, storage, reachability)
# ===============================================================
Write-Host "`n=== Security review ===" -ForegroundColor Cyan

$hdrJar = New-Jar 'hdr'
$h = Get-Headers $hdrJar '/login'
Check "Content-Security-Policy header set" ($h -like '*Content-Security-Policy*default-src*') "missing"
Check "X-Frame-Options DENY" ($h -like '*X-Frame-Options: DENY*') "missing"
Check "X-Content-Type-Options nosniff" ($h -like '*X-Content-Type-Options: nosniff*') "missing"
Check "Referrer-Policy set" ($h -like '*Referrer-Policy*') "missing"
Check "JSESSIONID is HttpOnly" ($h -like '*Set-Cookie: JSESSIONID=*HttpOnly*') "missing"

Check "no plaintext password stored" (
    ((Q "SELECT COUNT(*) FROM users WHERE password_hash LIKE '%Passw0rd1%' OR salt LIKE '%Passw0rd1%'")[0]) -eq '0'
) "PLAINTEXT"
Check "password hashes are long hex (PBKDF2)" (
    ((Q "SELECT COUNT(*) FROM users WHERE length(password_hash) < 32 OR password_hash GLOB '*[^0-9a-f]*'")[0]) -eq '0'
) "weak hash"
Check "every user has a salt" (
    ((Q "SELECT COUNT(*) FROM users WHERE salt IS NULL OR length(salt) < 16")[0]) -eq '0'
) "missing salt"

Check "WEB-INF/web.xml not reachable" ((Get-Code (New-Jar 'w') '/WEB-INF/web.xml') -eq '404') "reachable!"
Check "database/admin-credentials.txt not reachable" ((Get-Code (New-Jar 'c') '/database/admin-credentials.txt') -eq '404') "reachable!"
Check "database/polling.db not reachable" ((Get-Code (New-Jar 'd') '/database/polling.db') -eq '404') "reachable!"

$b = Get-Body $jarV '/polls'
Check "normal pages carry no stack traces" (
    ($b -notlike '*org.apache.catalina*') -and ($b -notlike '*java.lang.*') -and ($b -notlike '*SQLException*')
) "leak"

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
