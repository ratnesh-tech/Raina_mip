# Stage 11 acceptance test - TC-15 (audit log generation).
#
# TC-15: Register, log in, log out, log in (fail), admin creates a poll,
# user votes -> audit_logs must contain, IN ORDER:
#   USER_REGISTER, LOGIN_SUCCESS, LOGOUT, LOGIN_FAILED,
#   POLL_CREATED, VOTE_SUBMITTED
# each with created_at and the correct actor id.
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
function New-Jar($tag) {
    $jar = Join-Path $env:TEMP ("s11-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# Returns "STATUS|REDIRECT_URL|BODY"
function Post-Pairs($jar, $path, $pairs) {
    $tmp = Join-Path $env:TEMP ("b11-" + [guid]::NewGuid().ToString('N') + '.html')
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
# Setup
# ===============================================================
Write-Host "`n=== Setup ===" -ForegroundColor Cyan

$adminUser = ''; $adminPass = ''
foreach ($line in (Get-Content $credsFile)) {
    if ($line -match '^username=(.+)$') { $adminUser = $Matches[1].Trim() }
    if ($line -match '^password=(.+)$') { $adminPass = $Matches[1].Trim() }
}
$adminId = (Q "SELECT id FROM admins WHERE username = '$adminUser'")[0]
Check "admin account found" ($adminId -ne $null -and $adminId -ne '') "id=$adminId"

$jarA = New-Jar 'admin'
Post-Map $jarA '/admin/login' @{
    _csrf=(Get-Csrf $jarA '/admin/login'); username=$adminUser; password=$adminPass; next='/admin'
} | Out-Null
Check "admin logged in" ((Get-Body $jarA '/admin/dashboard') -like '*Administrator Dashboard*') "no dashboard"

# Everything this test asserts on must be NEW - take a high-water mark.
$marker = (Q "SELECT COALESCE(MAX(id),0) FROM audit_logs")[0]
Check "audit high-water mark taken" ($marker -ne $null) "marker=$marker"
Write-Host "    audit_logs max id before run: $marker" -ForegroundColor DarkGray

$stamp = Get-Random
$user  = "s11$stamp"
$email = "s11$stamp@example.com"
$goodPass = 'Passw0rd1'
$badPass  = 'WrongPass9'

# ===============================================================
# The TC-15 sequence
# ===============================================================
Write-Host "`n=== TC-15: audit log generation ===" -ForegroundColor Cyan

# --- 1. Register -------------------------------------------------
$jarU = New-Jar 'user'
$r1 = Post-Map $jarU '/register' @{
    _csrf=(Get-Csrf $jarU '/register'); username=$user; email=$email
    password=$goodPass; confirm=$goodPass
}
Check "register -> 302 to /login" (($r1 -split '\|',3)[0] -eq '302') "code=$(($r1 -split '\|',3)[0])"
$userId = (Q "SELECT id FROM users WHERE username = '$user'")[0]
Check "user row created" ($userId -ne $null -and $userId -ne '') "id=$userId"

# --- 2. Log in ---------------------------------------------------
$jarU = New-Jar 'user2'
$r2 = Post-Map $jarU '/login' @{ _csrf=(Get-Csrf $jarU '/login'); username=$email; password=$goodPass; next='/polls' }
Check "login -> 302" (($r2 -split '\|',3)[0] -eq '302') "code=$(($r2 -split '\|',3)[0])"

# --- 3. Log out --------------------------------------------------
$r3 = Post-Map $jarU '/logout' @{ _csrf=(Get-Csrf $jarU '/polls') }
Check "logout -> 302" (($r3 -split '\|',3)[0] -eq '302') "code=$(($r3 -split '\|',3)[0])"

# --- 4. Log in with the WRONG password ---------------------------
$jarF = New-Jar 'fail'
$r4 = Post-Map $jarF '/login' @{ _csrf=(Get-Csrf $jarF '/login'); username=$email; password=$badPass; next='/polls' }
Check "failed login stays on the form (200)" (($r4 -split '\|',3)[0] -eq '200') "code=$(($r4 -split '\|',3)[0])"
Check "failed login shows Invalid credentials" (($r4 -split '\|',3)[2] -like '*Invalid credentials*') "no message"

# --- 5. Admin creates a poll -------------------------------------
$pairs = @( ,@('_csrf', (Get-Csrf $jarA '/admin/polls/new'))
            ,@('title', "Stage11 Audit Poll $stamp")
            ,@('description', 'Stage 11 fixture') )
$pairs += ,@('option', 'Yes')
$pairs += ,@('option', 'No')
Post-Pairs $jarA '/admin/polls/new' $pairs | Out-Null
$pollId = (Q "SELECT id FROM polls WHERE title = 'Stage11 Audit Poll $stamp' ORDER BY id DESC LIMIT 1")[0]
Check "poll created" ($pollId -ne $null -and $pollId -ne '') "pollId=$pollId"
Post-Map $jarA '/admin/polls/status' @{ _csrf=(Get-Csrf $jarA '/admin/polls'); id=$pollId; action='activate' } | Out-Null

# --- 6. User votes (needs a fresh login after the logout) --------
$jarU = New-Jar 'user3'
Post-Map $jarU '/login' @{ _csrf=(Get-Csrf $jarU '/login'); username=$email; password=$goodPass; next='/polls' } | Out-Null
$optId = (Q "SELECT id FROM poll_options WHERE poll_id=$pollId ORDER BY display_order LIMIT 1")[0]
$r6 = Post-Pairs $jarU '/vote' @(
    ,@('_csrf', (Get-Csrf $jarU '/polls'))
    ,@('pollId', $pollId)
    ,@('optionId', $optId)
)
Check "vote -> 302" (($r6 -split '\|',3)[0] -eq '302') "code=$(($r6 -split '\|',3)[0])"

# ===============================================================
# Assertions: order, actor, timestamp
# ===============================================================
Write-Host "`n=== Audit entries written during this run ===" -ForegroundColor Cyan

$sqlRows = 'SELECT id, action, actor_user_id, actor_admin_id, created_at, details FROM audit_logs WHERE id > ' + $marker + ' ORDER BY id'
$rows = Q $sqlRows
Check "audit rows were written" ($rows.Count -ge 6) "rows=$($rows.Count)"

$parsed = @()
foreach ($r in $rows) {
    $f = $r -split '\|', 6
    $parsed += ,@($f[0], $f[1], $f[2], $f[3], $f[4], $f[5])
}
Write-Host ("    " + (($parsed | ForEach-Object { $_[1] }) -join ' -> ')) -ForegroundColor DarkGray

# TC-15's exact expected order, as a SUBSEQUENCE: other legitimate
# entries (POLL_ACTIVATED, the second LOGIN_SUCCESS) may sit between
# them and must not break the assertion.
$expected = @('USER_REGISTER','LOGIN_SUCCESS','LOGOUT','LOGIN_FAILED',
              'POLL_CREATED','VOTE_SUBMITTED')
$actions = @($parsed | ForEach-Object { $_[1] })

$cursor = -1
$missing = @()
$positions = @()
foreach ($e in $expected) {
    $at = -1
    for ($k = $cursor + 1; $k -lt $actions.Count; $k++) {
        if ($actions[$k] -eq $e) { $at = $k; break }
    }
    if ($at -lt 0) { $missing += $e } else { $cursor = $at; $positions += $at }
}
Check "all six expected actions present" ($missing.Count -eq 0) ("missing: " + ($missing -join ','))
Check "they appear in the TC-15 order" ($missing.Count -eq 0 -and $positions.Count -eq 6) ("positions: " + ($positions -join ','))

# --- actor + timestamp for each ----------------------------------
function RowFor([string]$action) {
    foreach ($p in $script:parsed) { if ($p[1] -eq $action) { return $p } }
    return $null
}

$checks = @(
    @{ A='USER_REGISTER';  U=$userId;  Ad='' },
    @{ A='LOGIN_SUCCESS';  U=$userId;  Ad='' },
    @{ A='LOGOUT';         U=$userId;  Ad='' },
    @{ A='LOGIN_FAILED';   U='';       Ad='' },
    @{ A='POLL_CREATED';   U='';       Ad=$adminId },
    @{ A='VOTE_SUBMITTED'; U=$userId;  Ad='' }
)
foreach ($c in $checks) {
    $row = RowFor $c.A
    if (-not $row) {
        Check "$($c.A) row exists" $false "not found"
        continue
    }
    Check "$($c.A) has created_at" ($row[4] -ne $null -and $row[4] -ne '' -and $row[4] -ne '<null>') "got=$($row[4])"

    if ($c.U -ne '') {
        Check "$($c.A) actor_user_id matches" ($row[2] -eq $c.U) "got=$($row[2]) want=$($c.U)"
    } else {
        Check "$($c.A) has no user actor" ($row[2] -eq '<null>' -or $row[2] -eq '') "got=$($row[2])"
    }

    if ($c.Ad -ne '') {
        Check "$($c.A) actor_admin_id = admin" ($row[3] -eq $c.Ad) "got=$($row[3])"
    } else {
        Check "$($c.A) has no admin actor" ($row[3] -eq '<null>' -or $row[3] -eq '') "got=$($row[3])"
    }
}

# --- security: never log a password ------------------------------
$allDetails = ($parsed | ForEach-Object { $_[5] }) -join ' ||| '
Check "no password ever reaches the audit log" `
    ($allDetails -notlike "*$goodPass*" -and $allDetails -notlike "*$badPass*") "password leaked"

$failRow = RowFor 'LOGIN_FAILED'
if ($failRow) {
    Check "failed login records the identifier tried" ($failRow[5] -like '*identifier=*') "got=$($failRow[5])"
    Check "failed login has no actor (we do not know who)" `
        ($failRow[2] -eq '<null>' -or $failRow[2] -eq '') "got=$($failRow[2])"
}

# --- a failed login for an account that does not exist ------------
$jarX = New-Jar 'ghost'
Post-Map $jarX '/login' @{ _csrf=(Get-Csrf $jarX '/login'); username="ghost$stamp@example.com"; password=$badPass; next='/polls' } | Out-Null
$ghost = Q "SELECT actor_user_id, details FROM audit_logs WHERE id > $marker AND action='LOGIN_FAILED' ORDER BY id DESC LIMIT 1"
Check "unknown-account attempt also logged as LOGIN_FAILED" ($ghost.Count -ge 1) "rows=$($ghost.Count)"

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
