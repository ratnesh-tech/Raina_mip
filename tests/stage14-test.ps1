# Stage 14 acceptance test - FR-11 admin monitoring dashboard.
#
# Gate (TEST-CASES.md stage mapping): "all 8 dashboard counters" -
# FR-11 lists 8 display items and all of them must be on /admin:
#   1. Total registered users      5. Total responses
#   2. Total polls                 6. Suspicious activity count
#   3. Active polls                7. Integrity verification status
#   4. Closed polls                8. Recent audit logs
# Every number is compared against a fresh DB snapshot (ground truth),
# and one check proves the counters are LIVE (a new poll shows up on
# the next load without a restart).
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
    $jar = Join-Path $env:TEMP ("s14-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# Returns "STATUS|REDIRECT_URL|BODY"
function Post-Pairs($jar, $path, $pairs) {
    $tmp = Join-Path $env:TEMP ("b14-" + [guid]::NewGuid().ToString('N') + '.html')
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
function Get-Code($jar, $path) {
    return [string](curl.exe -s -o NUL -b $jar -c $jar -w '%{http_code}' "$base$path")
}

# ===============================================================
# Setup: admin + fixture data so every counter is non-trivial
# ===============================================================
Write-Host "`n=== Setup: fixture data ===" -ForegroundColor Cyan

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

function New-Poll($title, $opt1, $opt2) {
    $pairs = @( ,@('_csrf', (Get-Csrf $script:jarA '/admin/polls/new'))
               ,@('title', $title)
               ,@('description', 'Stage 14 fixture') )
    $pairs += ,@('option', $opt1)
    $pairs += ,@('option', $opt2)
    Post-Pairs $script:jarA '/admin/polls/new' $pairs | Out-Null
    return (Q "SELECT id FROM polls WHERE title = '$title' ORDER BY id DESC LIMIT 1")[0]
}
function Set-Status($pollId, $action) {
    Post-Map $jarA '/admin/polls/status' @{
        _csrf=(Get-Csrf $jarA '/admin/polls'); id=$pollId; action=$action
    } | Out-Null
}
function New-User($name) {
    $j = New-Jar $name
    Post-Map $j '/register' @{
        _csrf=(Get-Csrf $j '/register'); username=$name; email="$name@example.com"
        password='Passw0rd1'; confirm='Passw0rd1'
    } | Out-Null
    Post-Map $j '/login' @{
        _csrf=(Get-Csrf $j '/login'); username="$name@example.com"
        password='Passw0rd1'; next='/polls'
    } | Out-Null
    return $j
}

# 3 fixture polls: 1 active, 1 closed, 1 draft (so all three poll
# counters differ from each other).
$pClosed = New-Poll "Stage14 Closed $stamp" 'A' 'B'
Set-Status $pClosed 'activate'
Set-Status $pClosed 'close'
$pActive = New-Poll "Stage14 Active $stamp" 'X' 'Y'
Set-Status $pActive 'activate'
$pDraft = New-Poll "Stage14 Draft $stamp" 'M' 'N'
Check "3 fixture polls (closed/active/draft)" (
    $pClosed -and $pActive -and $pDraft -and ($pClosed -ne $pActive)
) "c=$pClosed a=$pActive d=$pDraft"

# 2 voters -> 2 responses.
$opt1 = (Q "SELECT id FROM poll_options WHERE poll_id=$pActive ORDER BY display_order LIMIT 1")[0]
$opt2 = (Q "SELECT id FROM poll_options WHERE poll_id=$pActive ORDER BY display_order DESC LIMIT 1")[0]
$jarV1 = New-User "s14voter1$stamp"
$jarV2 = New-User "s14voter2$stamp"
foreach ($v in @(@($jarV1, $opt1), @($jarV2, $opt2))) {
    $vp = @( ,@('_csrf', (Get-Csrf $v[0] '/polls'))
            ,@('pollId', $pActive)
            ,@('optionId', $v[1]) )
    Post-Pairs $v[0] '/vote' $vp | Out-Null
}
Check "2 votes recorded" (([int](Q "SELECT COUNT(*) FROM responses WHERE poll_id=$pActive")[0]) -eq 2) "votes=$(Q "SELECT COUNT(*) FROM responses WHERE poll_id=$pActive")"

# One more suspicious row: logged-in normal user probing /admin.
$jarProbe = New-User "s14probe$stamp"
$probeCode = Get-Code $jarProbe '/admin/dashboard'
Check "probe user gets 403 (data for the suspicious counter)" ($probeCode -eq '403') "code=$probeCode"

# ===============================================================
# Snapshot the ground truth, then load the dashboard
# ===============================================================
Write-Host "`n=== FR-11: 8 dashboard items ===" -ForegroundColor Cyan

# A brand-new poll AFTER the snapshot: if the dashboard shows it on
# the next load, the counters are live, not cached.
$pLive = New-Poll "Stage14 Live $stamp" 'P' 'Q'
$beforeTotal = [int](Q "SELECT COUNT(*) FROM polls")[0]

$dbUsers      = [int](Q "SELECT COUNT(*) FROM users")[0]
$dbPolls      = [int](Q "SELECT COUNT(*) FROM polls")[0]
$dbActive     = [int](Q "SELECT COUNT(*) FROM polls WHERE status='ACTIVE'")[0]
$dbClosed     = [int](Q "SELECT COUNT(*) FROM polls WHERE status='CLOSED'")[0]
$dbResponses  = [int](Q "SELECT COUNT(*) FROM responses")[0]
$dbSuspicious = [int](Q "SELECT COUNT(*) FROM suspicious_activities")[0]
$dbVerified   = [int](Q "SELECT COUNT(*) FROM responses WHERE integrity_ok=1")[0]
$dbFailed     = [int](Q "SELECT COUNT(*) FROM responses WHERE integrity_ok=0")[0]

$body = Get-Body $jarA '/admin/dashboard'
Check "dashboard loads" ($body -like '*Administrator Dashboard*') "no dashboard"
Check "Stage 14 placeholder is gone" ($body -notlike '*arrive in Stage 14*') "placeholder still there"

# --- FR-11 items 1-6: value + label rendered as ONE pair ---
Check "1. total registered users shown" ($body -like ('*<span class="value">' + $dbUsers + '</span><span class="label">Registered Users</span>*')) ("want $dbUsers")
Check "2. total polls shown" ($body -like ('*<span class="value">' + $dbPolls + '</span><span class="label">Total Polls</span>*')) ("want $dbPolls")
Check "3. active polls shown" ($body -like ('*<span class="value">' + $dbActive + '</span><span class="label">Active Polls</span>*')) ("want $dbActive")
Check "4. closed polls shown" ($body -like ('*<span class="value">' + $dbClosed + '</span><span class="label">Closed Polls</span>*')) ("want $dbClosed")
Check "5. total responses shown" ($body -like ('*<span class="value">' + $dbResponses + '</span><span class="label">Total Responses</span>*')) ("want $dbResponses")
Check "6. suspicious activity count shown" ($body -like ('*<span class="value">' + $dbSuspicious + '</span><span class="label">Suspicious Activity</span>*')) ("want $dbSuspicious")
Check "6b. the three poll counters differ (not one number copied)" (($dbActive -ne $dbClosed) -and ($dbPolls -eq ($dbActive + $dbClosed + [int](Q "SELECT COUNT(*) FROM polls WHERE status='DRAFT'")[0]))) "active=$dbActive closed=$dbClosed total=$dbPolls"
Check "6c. suspicious counter turns RED when > 0" (
    ($dbSuspicious -eq 0) -or
    ($body -like ('*<div class="stat is-danger"><span class="value">' + $dbSuspicious + '</span><span class="label">Suspicious Activity</span></div>*'))
) "no red counter (count=$dbSuspicious)"

# --- FR-11 item 7: integrity verification status ---
Check "7a. integrity section present" ($body -like '*Response Integrity (SHA-256)*') "no section"
Check "7b. verified counter matches DB" ($body -like ('*<span class="value">' + $dbVerified + '</span><span class="label">Verified</span>*')) ("want $dbVerified")
Check "7c. failed counter matches DB" ($body -like ('*<span class="value">' + $dbFailed + '</span><span class="label">Failed</span>*')) ("want $dbFailed")
Check "7d. last-verified status shown" (($body -like '*Last verified at*') -or ($body -like '*Never - press Verify*')) "no last-verified text"
Check "7e. Verify Integrity button present" ($body -like '*Verify Integrity*') "no button"

# --- FR-11 item 8: recent audit logs ---
Check "8a. recent audit logs section present" ($body -like '*Recent Audit Logs*') "no section"
Check "8b. audit table rendered" ($body -like '*<table class="data">*') "no table"
Check "8c. newest entry is this admin's POLL_CREATED (actor joined)" (
    $body -like ('*<td>' + $adminUser + '</td><td><span class="badge">POLL_CREATED</span></td>*')
) "no admin POLL_CREATED row"
Check "8d. SUSPICIOUS_DETECTED twin visible" ($body -like '*<span class="badge">SUSPICIOUS_DETECTED</span>*') "no row"
Check "8e. VOTE_SUBMITTED visible" ($body -like '*<span class="badge">VOTE_SUBMITTED</span>*') "no row"
Check "8f. USER_REGISTER visible" ($body -like '*<span class="badge">USER_REGISTER</span>*') "no row"
Check "8g. row limit is documented on the page" ($body -like '*most recent activities*') "no limit hint"
Check "8h. no password anywhere on the dashboard" ($body -notlike '*Passw0rd1*') "PASSWORD LEAKED"
Check "8i. no password hash / salt on the dashboard" (($body -notlike '*password_hash*') -and ($body -notlike '*pbkdf2*')) "hash leaked"

# ===============================================================
# Live counters: create one more poll, reload, number moves
# ===============================================================
Write-Host "`n=== Live counters (no restart) ===" -ForegroundColor Cyan

$pAfter = New-Poll "Stage14 After $stamp" 'R' 'S'
$afterTotal = [int](Q "SELECT COUNT(*) FROM polls")[0]
Check "new poll created after snapshot" ($afterTotal -eq ($beforeTotal + 1)) "before=$beforeTotal after=$afterTotal"

$body2 = Get-Body $jarA '/admin/dashboard'
Check "Total Polls counter moved on reload" ($body2 -like ('*<span class="value">' + $afterTotal + '</span><span class="label">Total Polls</span>*')) ("want $afterTotal")
Check "old value is gone" ($body2 -notlike ('*<span class="value">' + $beforeTotal + '</span><span class="label">Total Polls</span>*')) "stale counter"

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
