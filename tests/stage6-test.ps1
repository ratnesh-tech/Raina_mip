# Stage 6 acceptance test - covers TC-05 (admin authentication) and
# TC-16 parts 1-2 (unauthorized access). Part 3's suspicious_activities
# flag is raised in Stage 12, so it is reported as DEFERRED below.
#
# ASCII ONLY on purpose: Windows PowerShell 5.1 reads .ps1 files using the
# system ANSI codepage unless there is a UTF-8 BOM, so non-ASCII characters
# in this file would be corrupted before it runs.
$ErrorActionPreference = 'SilentlyContinue'
$base = 'http://localhost:8080/secure-polling'
$root = 'C:\Raina_MIP'
$credsFile = Join-Path $root 'database\admin-credentials.txt'

$script:pass = 0; $script:fail = 0
function Check($name, $cond, $detail) {
    if ($cond) { Write-Host "  PASS  $name" -ForegroundColor Green;  $script:pass++ }
    else       { Write-Host "  FAIL  $name  ->  $detail" -ForegroundColor Red; $script:fail++ }
}
function Get-Csrf($jar, $path) {
    $html = curl.exe -s -b $jar -c $jar "$base$path"
    $m = [regex]::Match([string]$html, 'name="_csrf"\s+value="([^"]+)"')
    if ($m.Success) { return $m.Groups[1].Value }
    return $null
}
# GET -> "STATUS|REDIRECT_URL"
function Get-Meta($jar, $path) {
    return [string](curl.exe -s -o NUL -b $jar -c $jar -w '%{http_code}|%{redirect_url}' "$base$path")
}
# GET -> full body
function Get-Body($jar, $path) {
    return [string](curl.exe -s -b $jar -c $jar "$base$path")
}
# POST -> "STATUS|REDIRECT_URL|BODY"
function Invoke-Post($jar, $path, $fields) {
    $tmp = Join-Path $env:TEMP ("b-" + [guid]::NewGuid().ToString('N') + '.html')
    $args = @('-s','-b',$jar,'-c',$jar,'-o',$tmp,'-w','%{http_code}|%{redirect_url}',
              '-X','POST')
    foreach ($k in $fields.Keys) { $args += @('--data-urlencode', "$k=$($fields[$k])") }
    $meta = [string](& curl.exe @args "$base$path")
    $body = ''
    if (Test-Path $tmp) { $body = Get-Content $tmp -Raw; Remove-Item $tmp -Force }
    $i = $meta.IndexOf('|')
    if ($i -lt 0) { return "$meta||$body" }
    return ($meta.Substring(0,$i) + '|' + $meta.Substring($i+1) + '|' + $body)
}
function New-Jar($tag) {
    $jar = Join-Path $env:TEMP ("s6-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}

# ---------------------------------------------------------------
# Seeded admin credentials (written by AdminSeeder on first start)
# ---------------------------------------------------------------
Write-Host "`n=== Seeded admin credentials ===" -ForegroundColor Cyan
$adminUser = ''; $adminPass = ''
if (Test-Path $credsFile) {
    foreach ($line in (Get-Content $credsFile)) {
        if ($line -match '^username=(.+)$') { $adminUser = $Matches[1].Trim() }
        if ($line -match '^password=(.+)$') { $adminPass = $Matches[1].Trim() }
    }
}
Check "credentials file exists and parses" ($adminUser -ne '' -and $adminPass -ne '') "file=$credsFile"
Check "credentials file is gitignored" (
    ((git -C $root check-ignore database/admin-credentials.txt) -join '') -like '*admin-credentials*'
) "git does not ignore it - SECRETS COULD BE COMMITTED"

# ---------------------------------------------------------------
# TC-16 part 1: anonymous cannot reach protected pages
# ---------------------------------------------------------------
Write-Host "`n=== TC-16 part 1: anonymous access ===" -ForegroundColor Cyan
$jarA = New-Jar 'anon'
$m = Get-Meta $jarA '/polls'
Check "anonymous /polls -> 302 to /login" ($m.StartsWith('302') -and $m -like '*login*') "got=$m"
$m = Get-Meta $jarA '/admin'
Check "anonymous /admin -> 302 to /admin/login" ($m.StartsWith('302') -and $m -like '*admin/login*') "got=$m"
$m = Get-Meta $jarA '/admin/dashboard'
Check "anonymous /admin/dashboard -> 302 with next param" (
    $m.StartsWith('302') -and $m -like '*admin/login*' -and $m -like '*admin%2Fdashboard*'
) "got=$m"

# ---------------------------------------------------------------
# TC-05: admin authentication
# ---------------------------------------------------------------
Write-Host "`n=== TC-05: admin authentication ===" -ForegroundColor Cyan
$jarL = New-Jar 'login'
$csrf = Get-Csrf $jarL '/admin/login?next=%2Fadmin%2Fdashboard'
Check "admin login form renders with CSRF token" ($csrf -ne $null) "no token"

# Session fixation: capture the session id the FORM was issued with, then
# compare it with the id the server issues after a successful login. They
# must differ - otherwise an attacker could pre-set a session and inherit
# the admin's authenticated state.
function Read-Sid($jar) {
    $line = (Get-Content $jar -ErrorAction SilentlyContinue) | Where-Object { $_ -match 'JSESSIONID' }
    if ($line) { return ($line -split "`t")[-1] }
    return ''
}
$preSid = Read-Sid $jarL
Check "pre-login session id captured" ($preSid -ne '') "jar=$jarL"

$r = Invoke-Post $jarL '/admin/login' @{
    _csrf=$csrf; username=$adminUser; password=$adminPass; next='/admin/dashboard'
}
$code = ($r -split '\|')[0]; $loc = ($r -split '\|')[1]
Check "admin login -> 302 to /admin/dashboard" (
    $code -eq '302' -and $loc -like '*/admin/dashboard'
) "code=$code loc=$loc"

$postSid = Read-Sid $jarL
Check "session id rotated on admin login (fixation defence)" (
    $preSid -ne '' -and $postSid -ne '' -and $preSid -ne $postSid
) "pre=$preSid post=$postSid"

# Dashboard renders for the admin
$page = Get-Body $jarL '/admin/dashboard'
Check "dashboard renders (200, has heading)" (
    $page -like '*Administrator Dashboard*'
) "body missing heading; len=$($page.Length)"
Check "dashboard shows ADMIN role badge" ($page -like '*badge-role*ADMIN*') "no badge"
Check "dashboard has a logout form with CSRF" (
    $page -like '*logout*name="_csrf"*'
) "no logout form"

# Role-aware AuthFilter: admin may open the user-facing pages too
$m = Get-Meta $jarL '/polls'
Check "admin can open /polls (not bounced to login)" (-not $m.StartsWith('302')) "got=$m"

# Role-aware LoginServlet: logged-in admin visiting /login goes to /admin
$m = Get-Meta $jarL '/login'
Check "admin visiting /login -> 302 /admin" ($m.StartsWith('302') -and $m -like '*/admin*') "got=$m"

# ---------------------------------------------------------------
# Separate credential store: a USER password must not open /admin/login
# ---------------------------------------------------------------
Write-Host "`n=== Separate admin credential store ===" -ForegroundColor Cyan
$stamp = Get-Random
$uEmail = "s6user$stamp@example.com"
$uPw    = 'Passw0rd1'
$jarU = New-Jar 'user'
$csrfU = Get-Csrf $jarU '/register'
Invoke-Post $jarU '/register' @{
    _csrf=$csrfU; username="s6user$stamp"; email=$uEmail; password=$uPw; confirm=$uPw
} | Out-Null

# same user, but at the ADMIN login page
$jarUL = New-Jar 'useradminlogin'
$csrfUL = Get-Csrf $jarUL '/admin/login'
$rUL = Invoke-Post $jarUL '/admin/login' @{
    _csrf=$csrfUL; username=$uEmail; password=$uPw; next='/admin'
}
$codeUL = ($rUL -split '\|')[0]; $bodyUL = ($rUL -split '\|',3)[2]
Check "user credentials REJECTED at /admin/login" (
    $codeUL -eq '200' -and $bodyUL -match 'Invalid credentials'
) "code=$codeUL"

# Wrong admin password
$jarW = New-Jar 'badpw'
$csrfW = Get-Csrf $jarW '/admin/login'
$rW = Invoke-Post $jarW '/admin/login' @{
    _csrf=$csrfW; username=$adminUser; password='WrongPass99'; next='/admin'
}
$codeW = ($rW -split '\|')[0]; $bodyW = ($rW -split '\|',3)[2]
Check "wrong admin password -> 200 'Invalid credentials'" (
    $codeW -eq '200' -and $bodyW -match 'Invalid credentials'
) "code=$codeW"

# CSRF missing on admin login
$jarC = New-Jar 'csrf'
$rC = Invoke-Post $jarC '/admin/login' @{ username=$adminUser; password=$adminPass }
Check "admin login without _csrf -> 400" (($rC -split '\|')[0] -eq '400') "code=$(($rC -split '\|')[0])"

# SQL injection on admin login
$jarS = New-Jar 'sqli'
$csrfS = Get-Csrf $jarS '/admin/login'
$rS = Invoke-Post $jarS '/admin/login' @{
    _csrf=$csrfS; username="admin' OR '1'='1"; password='anything1'; next='/admin'
}
$codeS = ($rS -split '\|')[0]; $bodyS = ($rS -split '\|',3)[2]
Check "SQLi on admin login rejected, no stack trace" (
    $bodyS -match 'Invalid credentials' -and $bodyS -notmatch 'SQLException|sqlite'
) "code=$codeS"

# ---------------------------------------------------------------
# TC-16 part 2: a NORMAL USER must get 403 on admin pages
# ---------------------------------------------------------------
Write-Host "`n=== TC-16 part 2: normal user blocked from /admin ===" -ForegroundColor Cyan
# log the fresh user in (jarU already registered; log in explicitly)
$jarU2 = New-Jar 'userlogin'
$csrfU2 = Get-Csrf $jarU2 '/login'
Invoke-Post $jarU2 '/login' @{ _csrf=$csrfU2; username=$uEmail; password=$uPw; next='/polls' } | Out-Null
$st = [string](curl.exe -s -o NUL -b $jarU2 -c $jarU2 -w '%{http_code}' "$base/polls")
Check "normal user is logged in (/polls = 200)" ($st -eq '200') "got=$st"

$tmp = Join-Path $env:TEMP 's6-403.html'
$code403 = [string](curl.exe -s -o $tmp -b $jarU2 -c $jarU2 -w '%{http_code}' "$base/admin/dashboard")
$denied = ''
if (Test-Path $tmp) { $denied = Get-Content $tmp -Raw; Remove-Item $tmp -Force }
Check "normal user GET /admin/dashboard -> 403" ($code403 -eq '403') "got=$code403"
Check "403 body leaks no admin data" (
    $denied -notlike '*Administrator Dashboard*' -and $denied -notlike '*badge-role*'
) "admin content present in 403 page!"
Check "403 body is the friendly error page" ($denied -like '*Access Denied*') "unexpected body"

# /admin (short URL) must be blocked too
$code403b = [string](curl.exe -s -o NUL -b $jarU2 -c $jarU2 -w '%{http_code}' "$base/admin")
Check "normal user GET /admin -> 403" ($code403b -eq '403') "got=$code403b"

# ---------------------------------------------------------------
# TC-16 part 3 - flag raised since Stage 12 (FR-09)
# ---------------------------------------------------------------
Write-Host "`n=== TC-16 part 3: suspicious_activities flag ===" -ForegroundColor Cyan
$sql = "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='UNAUTHORIZED_ADMIN_ACCESS'"
# Do NOT wrap the probe output in [string] - that joins the lines with
# spaces ("COLS=... 7 ROWS=1") and the int cast then fails silently,
# leaving 0. Iterate the raw line array instead.
$probeOut = & java --class-path (Join-Path $root 'lib\sqlite-jdbc-3.55.0.0.jar') `
        (Join-Path $root 'tests\QueryProbe.java') $sql 2>&1
# QueryProbe prints: COLS=... / <value> / ROWS=n. ROWS is the number of
# RESULT rows (always 1 for COUNT), so take the value line instead.
$dataLines = @($probeOut | ForEach-Object { [string]$_ } | Where-Object {
    $_ -and $_ -notlike 'COLS=*' -and $_ -notlike 'ROWS=*'
})
$flagCount = 0
if ($dataLines.Count -gt 0) { $flagCount = [int]$dataLines[0] }
# The two 403s above must each have left a row behind (AdminFilter flags
# since Stage 12).
Check "UNAUTHORIZED_ADMIN_ACCESS flag raised (TC-16 part 3)" `
    ($flagCount -ge 1) "rows=$flagCount"

# ---------------------------------------------------------------
# Admin logout
# ---------------------------------------------------------------
Write-Host "`n=== Admin logout ===" -ForegroundColor Cyan
$csrfL = Get-Csrf $jarL '/admin/dashboard'
$rL = Invoke-Post $jarL '/logout' @{ _csrf=$csrfL }
$codeL = ($rL -split '\|')[0]
Check "admin logout POST -> 302" ($codeL -eq '302') "code=$codeL"
$m = Get-Meta $jarL '/admin/dashboard'
Check "after logout /admin/dashboard -> 302 login" ($m.StartsWith('302') -and $m -like '*admin/login*') "got=$m"

# ---------------------------------------------------------------
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
