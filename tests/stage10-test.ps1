# Stage 10 acceptance test - TC-13 (SHA-256 verification) and
# TC-14 (modified response detection).
#
# ASCII ONLY: Windows PowerShell 5.1 reads .ps1 files with the system ANSI
# codepage unless there is a UTF-8 BOM, so non-ASCII here would be
# corrupted before the script runs. The app's own status line contains an
# em dash, so assertions match the ASCII fragments around it.
$ErrorActionPreference = 'SilentlyContinue'
$base = 'http://localhost:8080/secure-polling'
$root = 'C:\Raina_MIP'
Set-Location $root
$credsFile = Join-Path $root 'database\admin-credentials.txt'
$jarFile = Join-Path $root 'lib\sqlite-jdbc-3.55.0.0.jar'
$probe   = Join-Path $root 'tests\QueryProbe.java'
$classes = Join-Path $root 'build\classes'
$tamper  = Join-Path $root 'tests\TamperProbe.java'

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
function Get-Body($jar, $path) {
    return [string](curl.exe -s -b $jar -c $jar "$base$path")
}
function New-Jar($tag) {
    $jar = Join-Path $env:TEMP ("s10-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# Returns "STATUS|REDIRECT_URL|BODY"
function Post-Pairs($jar, $path, $pairs) {
    $tmp = Join-Path $env:TEMP ("b10-" + [guid]::NewGuid().ToString('N') + '.html')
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
# Deliberate write: tamper / restore / repair (see tests\TamperProbe.java).
function Tamper($mode, $a, $b) {
    $cp = "$jarFile;$classes"
    # 'repair' takes no other argument; passing $null would reach java as
    # an empty string and make it treat "" as the database path.
    if ($mode -eq 'repair') { return [string](& java --class-path $cp $tamper 'repair' 2>&1) }
    return [string](& java --class-path $cp $tamper $mode $a $b 2>&1)
}

# ===============================================================
# Setup
# ===============================================================
Write-Host "`n=== Setup ===" -ForegroundColor Cyan

# A previous run that crashed mid-tamper would leave a row whose hash no
# longer matches its columns. Re-baseline first so TC-13 can pass for
# the right reason.
$rep = Tamper 'repair' $null
Write-Host "    $rep" -ForegroundColor DarkGray

$adminUser = ''; $adminPass = ''
foreach ($line in (Get-Content $credsFile)) {
    if ($line -match '^username=(.+)$') { $adminUser = $Matches[1].Trim() }
    if ($line -match '^password=(.+)$') { $adminPass = $Matches[1].Trim() }
}
$jarA = New-Jar 'admin'
Post-Map $jarA '/admin/login' @{
    _csrf=(Get-Csrf $jarA '/admin/login'); username=$adminUser; password=$adminPass; next='/admin'
} | Out-Null
$dash = Get-Body $jarA '/admin/dashboard'
Check "admin logged in" ($dash -like '*Administrator Dashboard*') "no dashboard"

# Make sure at least one response exists to verify.
$stamp = Get-Random
$jarU = New-Jar 'user'
Post-Map $jarU '/register' @{
    _csrf=(Get-Csrf $jarU '/register'); username="s10$stamp"
    email="s10$stamp@example.com"; password='Passw0rd1'; confirm='Passw0rd1'
} | Out-Null
$jarU = New-Jar 'user2'
Post-Map $jarU '/login' @{
    _csrf=(Get-Csrf $jarU '/login'); username="s10$stamp@example.com"
    password='Passw0rd1'; next='/polls'
} | Out-Null

$pairs = @( ,@('_csrf', (Get-Csrf $jarA '/admin/polls/new'))
            ,@('title', "Stage10 Poll $stamp")
            ,@('description', 'Stage 10 fixture') )
# Options added one at a time: an inline ", ,@('option', ...)" inside the
# array literal does not parse into a nested pair the way it looks like.
$pairs += ,@('option', 'Alpha')
$pairs += ,@('option', 'Beta')
Post-Pairs $jarA '/admin/polls/new' $pairs | Out-Null
$pollId = (Q "SELECT id FROM polls WHERE title = 'Stage10 Poll $stamp' ORDER BY id DESC LIMIT 1")[0]
Check "fixture poll created" ($pollId -ne $null -and $pollId -ne '') "pollId=$pollId"
Post-Map $jarA '/admin/polls/status' @{ _csrf=(Get-Csrf $jarA '/admin/polls'); id=$pollId; action='activate' } | Out-Null
$optId = (Q "SELECT id FROM poll_options WHERE poll_id=$pollId ORDER BY display_order LIMIT 1")[0]
Post-Pairs $jarU '/vote' @(
    ,@('_csrf', (Get-Csrf $jarU '/polls'))
    ,@('pollId', $pollId)
    ,@('optionId', $optId)
) | Out-Null

$voteCnt = (Q "SELECT COUNT(*) FROM responses WHERE poll_id=$pollId")[0]
Check "fixture vote was recorded on that poll" ($voteCnt -eq '1') "count=$voteCnt"
Check "fixture poll is ACTIVE" ((Q "SELECT status FROM polls WHERE id=$pollId")[0] -eq 'ACTIVE') "pollId=$pollId"

# ===============================================================
# TC-13 - SHA-256 verification
# ===============================================================
Write-Host "`n=== TC-13: SHA-256 verification ===" -ForegroundColor Cyan

$dash = Get-Body $jarA '/admin/dashboard'
Check "dashboard shows the integrity panel" ($dash -like '*Response Integrity (SHA-256)*') "no panel"
Check "dashboard shows a Verify Integrity button" ($dash -like '*Verify Integrity*') "no button"
Check "dashboard states the not-encryption caveat" ($dash -like '*not encryption*') "no disclaimer"

# --- method / CSRF / RBAC negatives, before the real run ---
$get = [string](curl.exe -s -o NUL -b $jarA -c $jarA -w '%{http_code}' "$base/admin/integrity/verify")
Check "GET /admin/integrity/verify -> 400" ($get -eq '400') "got=$get"

$noCsrf = Post-Map $jarA '/admin/integrity/verify' @{ dummy='1' }
Check "POST without _csrf -> 400" (($noCsrf -split '\|',3)[0] -eq '400') "code=$(($noCsrf -split '\|',3)[0])"

$userAdminGet = [string](curl.exe -s -o NUL -b $jarU -c $jarU -w '%{http_code}' "$base/admin/integrity/verify")
Check "normal user is refused (AdminFilter 403)" ($userAdminGet -eq '403') "got=$userAdminGet"

# --- the real run ---
$r = Post-Map $jarA '/admin/integrity/verify' @{ _csrf=(Get-Csrf $jarA '/admin/dashboard') }
$code = ($r -split '\|',3)[0]; $loc = ($r -split '\|',3)[1]
Check "verify POST -> 302 back to dashboard (PRG)" ($code -eq '302' -and $loc -like '*/admin/dashboard') "code=$code loc=$loc"

$after = Get-Body $jarA '/admin/dashboard'
Check "clean status shown: 'responses verified'" ($after -like '*responses verified*') "missing"
Check "clean status shown: 'no tampering detected'" ($after -like '*no tampering detected*') "missing"
# Since Stage 14 the page also has a red "Suspicious Activity" counter
# (red on purpose when any flag exists), so these checks look at the
# FAILED integrity counter's own box instead of any is-danger on the
# page. The box markup is contiguous: <div class="...">value...Failed.
Check "no red (is-danger) counter on a clean run" `
    ($after -like '*<div class="stat is-success"><span class="value">0</span><span class="label">Failed</span></div>*') "counter red"

$total = (Q "SELECT COUNT(*) FROM responses")[0]
$okCnt = (Q "SELECT COUNT(*) FROM responses WHERE integrity_ok = 1")[0]
$badCnt = (Q "SELECT COUNT(*) FROM responses WHERE integrity_ok = 0")[0]
Check "integrity_ok = 1 everywhere" ($okCnt -eq $total) "ok=$okCnt total=$total"
Check "integrity_ok = 0 nowhere" ($badCnt -eq '0') "bad=$badCnt"
Check "the summary's N matches the real row count" ($after -like "*All $total responses verified*") "total=$total"

$aud = Q "SELECT details FROM audit_logs WHERE action='INTEGRITY_VERIFIED' ORDER BY id DESC LIMIT 1"
Check "audit_logs records INTEGRITY_VERIFIED (FR-08)" ($aud.Count -ge 1) "rows=$($aud.Count)"
if ($aud.Count -ge 1) {
    Check "audit details carry the summary" ($aud[0] -like '*responses verified*') "got=$($aud[0])"
}

# ===============================================================
# TC-14 - modified response detection
# ===============================================================
Write-Host "`n=== TC-14: modified response detection ===" -ForegroundColor Cyan

$susBefore = (Q "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='INTEGRITY_MISMATCH'")[0]
Write-Host "    integrity mismatches before: $susBefore" -ForegroundColor DarkGray

# Pick a row and change its option_id, leaving response_hash untouched -
# exactly what a hand edit in a database browser does.
$row = Q "SELECT id, poll_id, option_id FROM responses ORDER BY id LIMIT 1"
Check "found a response to tamper with" ($row.Count -ge 1) "no responses"
$c = $row[0] -split '\|'
$rid = $c[0]; $rpoll = $c[1]; $ropt = $c[2]

# Prefer a real option id belonging to a DIFFERENT poll (a plausible,
# subtle edit) and fall back to a neighbouring id if there is no other poll.
$newOpt = (Q "SELECT id FROM poll_options WHERE poll_id <> $rpoll ORDER BY id LIMIT 1")[0]
if (-not $newOpt) { $newOpt = [string]([int]$ropt + 1) }

$tp = Tamper 'tamper' $rid $newOpt
Check "tamper probe reported 1 changed row" ($tp -like '*TAMPERED=1*') "out=$tp"
Check "option_id really changed" ((Q "SELECT option_id FROM responses WHERE id=$rid")[0] -eq $newOpt) "still $ropt"
Check "response_hash was NOT rewritten" ((Q "SELECT response_hash FROM responses WHERE id=$rid")[0] -match '^[0-9a-f]{64}$') "hash missing"

# Dashboard still believes the old (clean) result until we re-verify.
# The Failed box must still be green (verify has not re-run yet) even
# though the tamper already happened - the dashboard only knows what
# the last verify told it.
$preDash = Get-Body $jarA '/admin/dashboard'
Check "dashboard not yet aware of the tamper" `
    ($preDash -like '*<div class="stat is-success"><span class="value">0</span><span class="label">Failed</span></div>*') "already red"

$r2 = Post-Map $jarA '/admin/integrity/verify' @{ _csrf=(Get-Csrf $jarA '/admin/dashboard') }
$code2 = ($r2 -split '\|',3)[0]
Check "verify POST after tamper -> 302" ($code2 -eq '302') "code=$code2"

$after2 = Get-Body $jarA '/admin/dashboard'
Check "FAILED status shown" ($after2 -like '*Verification FAILED*') "missing"
Check "FAILED status names the problem" ($after2 -like '*modified or corrupted*') "missing"
Check "failed counter turns RED on the dashboard" `
    ($after2 -like '*<div class="stat is-danger"><span class="value">1</span><span class="label">Failed</span></div>*') "not red"

$badNow = (Q "SELECT COUNT(*) FROM responses WHERE integrity_ok = 0")[0]
Check "exactly the tampered row is flagged" ($badNow -eq '1') "flagged=$badNow"
Check "the tampered row specifically has integrity_ok=0" `
    ((Q "SELECT integrity_ok FROM responses WHERE id=$rid")[0] -eq '0') "not flagged"
Check "every other row stayed integrity_ok=1" `
    ((Q "SELECT COUNT(*) FROM responses WHERE integrity_ok = 1")[0] -eq ([int]$total - 1)) "mismatch"

$susAfter = (Q "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='INTEGRITY_MISMATCH'")[0]
Check "suspicious_activities gained INTEGRITY_MISMATCH" `
    ([int]$susAfter -ge [int]$susBefore + 1) "before=$susBefore after=$susAfter"

$sev = Q "SELECT severity FROM suspicious_activities WHERE activity_type='INTEGRITY_MISMATCH' ORDER BY id DESC LIMIT 1"
Check "that flag is HIGH severity" ($sev.Count -ge 1 -and $sev[0] -eq 'HIGH') "got=$($sev[0])"

$flagDesc = Q "SELECT description FROM suspicious_activities WHERE activity_type='INTEGRITY_MISMATCH' ORDER BY id DESC LIMIT 1"
Check "flag description names the response id" ($flagDesc[0] -like "*responseId=$rid*") "got=$($flagDesc[0])"

$failAud = Q "SELECT details FROM audit_logs WHERE action='INTEGRITY_FAILED' ORDER BY id DESC LIMIT 1"
Check "audit_logs records INTEGRITY_FAILED (FR-08)" ($failAud.Count -ge 1) "rows=$($failAud.Count)"
if ($failAud.Count -ge 1) {
    Check "failed audit names the bad row" ($failAud[0] -like "*$rid*") "got=$($failAud[0])"
}

# The stored hash must NOT have been "repaired" to match the tampered
# data - that would erase the evidence FR-07 exists to keep.
$hashAfter = (Q "SELECT response_hash FROM responses WHERE id=$rid")[0]
Check "stored hash still refuses to match the tampered row" `
    ((Q "SELECT COUNT(*) FROM responses WHERE integrity_ok = 0")[0] -eq '1') "evidence gone"

# ===============================================================
# Cleanup - leave the database exactly as we found it
# ===============================================================
Write-Host "`n=== Cleanup ===" -ForegroundColor Cyan

$rs = Tamper 'restore' $rid $ropt
Check "restore put option_id back" ($rs -like '*RESTORED=1*') "out=$rs"
Check "option_id restored" ((Q "SELECT option_id FROM responses WHERE id=$rid")[0] -eq $ropt) "wrong"

$r3 = Post-Map $jarA '/admin/integrity/verify' @{ _csrf=(Get-Csrf $jarA '/admin/dashboard') }
Check "post-restore verify -> 302" (($r3 -split '\|',3)[0] -eq '302') "code=$(($r3 -split '\|',3)[0])"

$finalBad = (Q "SELECT COUNT(*) FROM responses WHERE integrity_ok = 0")[0]
Check "database left clean (no integrity_ok=0 rows)" ($finalBad -eq '0') "bad=$finalBad"
Check "dashboard back to green" `
    ((Get-Body $jarA '/admin/dashboard') -like '*<div class="stat is-success"><span class="value">0</span><span class="label">Failed</span></div>*') "still red"

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
