# Stage 12 acceptance test - FR-09 suspicious activity detection.
#
# Gates (TEST-CASES.md stage mapping):
#   - TC-10 part: duplicate submission leaves a suspicious_activities row
#   - TC-16 part 3: UNAUTHORIZED_ADMIN_ACCESS flag raised on a normal
#     user's /admin/* probe
# Plus the rest of FR-09's list: invalid poll id, repeated failed logins
# (with configurable thresholds) and the configurable-rules file itself.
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
$cfgPath = Join-Path $root 'config\detection-rules.properties'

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
    $jar = Join-Path $env:TEMP ("s12-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# Returns "STATUS|REDIRECT_URL|BODY"
function Post-Pairs($jar, $path, $pairs) {
    $tmp = Join-Path $env:TEMP ("b12-" + [guid]::NewGuid().ToString('N') + '.html')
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
# How many suspicious rows of a type (optionally matching a description)?
function SusCount([string]$type, [string]$like) {
    $sql = "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='$type'"
    if ($like) { $sql += " AND description LIKE '$like'" }
    return [int](Q $sql)[0]
}
# Failed login attempt with a fresh CSRF each time; returns HTTP status.
function Fail-Login($jar, $email) {
    $csrf = Get-Csrf $jar '/login'
    $r = Post-Map $jar '/login' @{ _csrf=$csrf; username=$email; password='WrongPass9'; next='/polls' }
    return ($r -split '\|',3)[0]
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

$stamp = Get-Random
$user  = "s12$stamp"
$email = "s12$stamp@example.com"
$jarU = New-Jar 'user'
Post-Map $jarU '/register' @{
    _csrf=(Get-Csrf $jarU '/register'); username=$user; email=$email
    password='Passw0rd1'; confirm='Passw0rd1'
} | Out-Null
$jarU = New-Jar 'user2'
Post-Map $jarU '/login' @{ _csrf=(Get-Csrf $jarU '/login'); username=$email; password='Passw0rd1'; next='/polls' } | Out-Null
$userId = (Q "SELECT id FROM users WHERE username = '$user'")[0]
Check "user registered + logged in" ($userId -ne $null -and $userId -ne '') "id=$userId"

Check "detection rules file present" (Test-Path $cfgPath) $cfgPath

# ===============================================================
# TC-16 part 3 - UNAUTHORIZED_ADMIN_ACCESS flag
# ===============================================================
Write-Host "`n=== TC-16 part 3: unauthorized admin access flag ===" -ForegroundColor Cyan

$unauthBefore = SusCount 'UNAUTHORIZED_ADMIN_ACCESS' $null
$auditBefore  = [int](Q "SELECT COUNT(*) FROM audit_logs WHERE action='SUSPICIOUS_DETECTED' AND details LIKE '%type=UNAUTHORIZED_ADMIN_ACCESS%'")[0]

$code403 = [string](curl.exe -s -o (Join-Path $env:TEMP 's12-403.html') -b $jarU -c $jarU -w '%{http_code}' "$base/admin/dashboard")
$denied  = Get-Content (Join-Path $env:TEMP 's12-403.html') -Raw
Check "normal user GET /admin/dashboard -> 403" ($code403 -eq '403') "got=$code403"
Check "403 body leaks no admin data" (
    $denied -notlike '*Administrator Dashboard*' -and $denied -notlike '*badge-role*'
) "admin content present"
Check "403 body is the friendly error page" ($denied -like '*Access Denied*') "unexpected body"

$unauthAfter = SusCount 'UNAUTHORIZED_ADMIN_ACCESS' $null
Check "suspicious_activities gained UNAUTHORIZED_ADMIN_ACCESS (TC-16 part 3)" `
    ($unauthAfter -ge $unauthBefore + 1) "before=$unauthBefore after=$unauthAfter"

$lastFlag = Q "SELECT actor_user_id, severity, description, ip_address, resolved FROM suspicious_activities WHERE activity_type='UNAUTHORIZED_ADMIN_ACCESS' ORDER BY id DESC LIMIT 1"
Check "flag row exists" ($lastFlag.Count -ge 1) "rows=$($lastFlag.Count)"
if ($lastFlag.Count -ge 1) {
    $f = $lastFlag[0] -split '\|', 5
    Check "flag names the user who probed" ($f[0] -eq $userId) "actor=$($f[0]) want=$userId"
    Check "flag severity is MEDIUM" ($f[1] -eq 'MEDIUM') "sev=$($f[1])"
    Check "flag description carries the path" ($f[2] -like '*path=/admin/dashboard*') "desc=$($f[2])"
    Check "flag has an IP" ($f[3] -ne $null -and $f[3] -ne '' -and $f[3] -ne '<null>') "ip=$($f[3])"
    Check "flag starts unresolved (admin review pending)" ($f[4] -eq '0') "resolved=$($f[4])"
}

$auditAfter = [int](Q "SELECT COUNT(*) FROM audit_logs WHERE action='SUSPICIOUS_DETECTED' AND details LIKE '%type=UNAUTHORIZED_ADMIN_ACCESS%'")[0]
Check "audit twin SUSPICIOUS_DETECTED written (FR-08)" `
    ($auditAfter -ge $auditBefore + 1) "before=$auditBefore after=$auditAfter"

# ===============================================================
# TC-10 gate - duplicate submission leaves a suspicious row
# ===============================================================
Write-Host "`n=== TC-10: duplicate submission suspicious row ===" -ForegroundColor Cyan

$dupBefore = SusCount 'DUPLICATE_SUBMISSION' "userId=$userId%"

$pairs = @( ,@('_csrf', (Get-Csrf $jarA '/admin/polls/new'))
            ,@('title', "Stage12 Poll $stamp")
            ,@('description', 'Stage 12 fixture') )
$pairs += ,@('option', 'Yes')
$pairs += ,@('option', 'No')
Post-Pairs $jarA '/admin/polls/new' $pairs | Out-Null
$pollId = (Q "SELECT id FROM polls WHERE title = 'Stage12 Poll $stamp' ORDER BY id DESC LIMIT 1")[0]
Check "fixture poll created" ($pollId -ne $null -and $pollId -ne '') "pollId=$pollId"
Post-Map $jarA '/admin/polls/status' @{ _csrf=(Get-Csrf $jarA '/admin/polls'); id=$pollId; action='activate' } | Out-Null
$optId = (Q "SELECT id FROM poll_options WHERE poll_id=$pollId ORDER BY display_order LIMIT 1")[0]

$votePairs1 = @( ,@('_csrf', (Get-Csrf $jarU '/polls'))
               ,@('pollId', $pollId)
               ,@('optionId', $optId) )
$r1 = Post-Pairs $jarU '/vote' $votePairs1
Check "first vote -> 302" (($r1 -split '\|',3)[0] -eq '302') "code=$(($r1 -split '\|',3)[0])"

$votePairs2 = @( ,@('_csrf', (Get-Csrf $jarU '/polls'))
               ,@('pollId', $pollId)
               ,@('optionId', $optId) )
$r2 = Post-Pairs $jarU '/vote' $votePairs2
Check "second vote -> 409 already voted" (($r2 -split '\|',3)[0] -eq '409') "code=$(($r2 -split '\|',3)[0])"

$dupAfter = SusCount 'DUPLICATE_SUBMISSION' "userId=$userId%"
Check "suspicious_activities gained DUPLICATE_SUBMISSION (TC-10)" `
    ($dupAfter -ge $dupBefore + 1) "before=$dupBefore after=$dupAfter"

# FR-09 list item: invalid poll id
$pollBefore = SusCount 'INVALID_POLL' $null
$votePairs3 = @( ,@('_csrf', (Get-Csrf $jarU '/polls'))
               ,@('pollId', '999999999')
               ,@('optionId', $optId) )
$r3 = Post-Pairs $jarU '/vote' $votePairs3
Check "bogus poll id -> 404" (($r3 -split '\|',3)[0] -eq '404') "code=$(($r3 -split '\|',3)[0])"
$pollAfter = SusCount 'INVALID_POLL' $null
Check "suspicious_activities gained INVALID_POLL (FR-09)" `
    ($pollAfter -ge $pollBefore + 1) "before=$pollBefore after=$pollAfter"

# ===============================================================
# FR-09: repeated failed login attempts
# ===============================================================
Write-Host "`n=== Repeated failed logins (default rules: 5 in 15 min) ===" -ForegroundColor Cyan

$idA = "s12a$stamp@example.com"
$flagA = "identifier=$idA%"

# 1 failure - a forgotten password is NORMAL. No flag yet.
$jarFA = New-Jar 'failA'
$codeA1 = Fail-Login $jarFA $idA
Check "failed login shows the usual 200 form" ($codeA1 -eq '200') "code=$codeA1"
Check "ONE failed login raises no flag (PRD: not every oddity is fraud)" `
    ((SusCount 'REPEATED_FAILED_LOGIN' $flagA) -eq 0) "flag appeared early"

# Keep failing up to the threshold.
for ($i = 2; $i -le 5; $i++) { Fail-Login $jarFA $idA | Out-Null }
Check "threshold reached -> REPEATED_FAILED_LOGIN flag" `
    ((SusCount 'REPEATED_FAILED_LOGIN' $flagA) -eq 1) `
    ("flags=" + (SusCount 'REPEATED_FAILED_LOGIN' $flagA))

$repRow = Q "SELECT severity, actor_user_id, description FROM suspicious_activities WHERE activity_type='REPEATED_FAILED_LOGIN' AND description LIKE '$flagA' ORDER BY id DESC LIMIT 1"
if ($repRow.Count -ge 1) {
    $p = $repRow[0] -split '\|', 3
    Check "repeated-failure flag is HIGH severity" ($p[0] -eq 'HIGH') "sev=$($p[0])"
    Check "actor is NULL (we do not know who)" ($p[1] -eq '<null>' -or $p[1] -eq '') "actor=$($p[1])"
    Check "description carries attempts + window" ($p[2] -like '*attempts=5*' -and $p[2] -like '*within 15m*') "desc=$($p[2])"
    Check "description never contains the tried password" ($p[2] -notlike '*WrongPass9*') "password leaked"
} else {
    Check "repeated-failure flag row readable" $false "missing"
}

# 6th failure in the same window: still ONE flag, not a flood.
Fail-Login $jarFA $idA | Out-Null
Check "one flag per window (6th failure does not add another)" `
    ((SusCount 'REPEATED_FAILED_LOGIN' $flagA) -eq 1) `
    ("flags=" + (SusCount 'REPEATED_FAILED_LOGIN' $flagA))

# ===============================================================
# Configurable detection rules - live reload, no restart
# ===============================================================
Write-Host "`n=== Configurable rules (config/detection-rules.properties) ===" -ForegroundColor Cyan

$orig = [System.IO.File]::ReadAllText($cfgPath)

function Set-Cfg([string]$text) {
    # Byte-identical round trip; ASCII file so UTF-8 no-BOM == original.
    [System.IO.File]::WriteAllText($cfgPath, $text)
    # DetectionRules re-reads on the next request after an mtime change.
    Start-Sleep -Milliseconds 700
}

try {
    # --- threshold lowered to 2, file edited while the app is running ---
    Set-Cfg ($orig -replace 'failed\.logins\.threshold=\d+', 'failed.logins.threshold=2')
    Check "rules file now asks for threshold=2" `
        ([System.IO.File]::ReadAllText($cfgPath) -like '*failed.logins.threshold=2*') "edit failed"

    $idB = "s12b$stamp@example.com"
    $jarFB = New-Jar 'failB'
    Fail-Login $jarFB $idB | Out-Null
    Check "at threshold=2: ONE failure still raises no flag" `
        ((SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idB%") -eq 0) "flag early"
    Fail-Login $jarFB $idB | Out-Null
    Check "at threshold=2: SECOND failure raises a flag (live reload, no restart)" `
        ((SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idB%") -eq 1) `
        ("flags=" + (SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idB%"))

    # --- master switch off ---
    Set-Cfg ($orig -replace 'detection\.enabled=true', 'detection.enabled=false')
    $idD = "s12d$stamp@example.com"
    $jarFD = New-Jar 'failD'
    for ($i = 1; $i -le 5; $i++) { Fail-Login $jarFD $idD | Out-Null }
    Check "detection.enabled=false: 5 failures raise NO flag" `
        ((SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idD%") -eq 0) `
        ("flags=" + (SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idD%"))
} finally {
    # Whatever happened above, leave the tracked config file EXACTLY as
    # found - it is committed to git.
    [System.IO.File]::WriteAllText($cfgPath, $orig)
    Start-Sleep -Milliseconds 700
}
Check "config file restored byte-for-byte" `
    ([System.IO.File]::ReadAllText($cfgPath) -ceq $orig) "content differs"
Check "git sees no config modification" `
    ([string](& git -C $root status --porcelain -- config/detection-rules.properties) -notlike '*M*') `
    ("status=" + [string](& git -C $root status --porcelain -- config/detection-rules.properties))

# --- back to default rules (enabled, threshold 5): a fresh identifier
#     must reach 5 before flagging, proving the restore really re-armed
#     detection ---
$idE = "s12e$stamp@example.com"
$jarFE = New-Jar 'failE'
for ($i = 1; $i -le 4; $i++) { Fail-Login $jarFE $idE | Out-Null }
Check "defaults restored: 4 failures, still no flag" `
    ((SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idE%") -eq 0) `
    ("flags=" + (SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idE%"))
Fail-Login $jarFE $idE | Out-Null
Check "defaults restored: 5th failure flags again" `
    ((SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idE%") -eq 1) `
    ("flags=" + (SusCount 'REPEATED_FAILED_LOGIN' "identifier=$idE%"))

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
