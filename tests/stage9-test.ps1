# Stage 9 acceptance test - TC-10 (duplicate submission prevention) and
# TC-12 (submission after poll closure), plus a live proof of FR-06's last
# bullet: "Handle simultaneous submission attempts safely using database
# transactions."
#
# ASCII ONLY: Windows PowerShell 5.1 reads .ps1 files with the system ANSI
# codepage unless there is a UTF-8 BOM, so non-ASCII here would be
# corrupted before the script runs.
$ErrorActionPreference = 'SilentlyContinue'
$base = 'http://localhost:8080/secure-polling'
$root = 'C:\Raina_MIP'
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
function Get-Body($jar, $path) {
    return [string](curl.exe -s -b $jar -c $jar "$base$path")
}
function Get-Meta($jar, $path) {
    return [string](curl.exe -s -o NUL -b $jar -c $jar -w '%{http_code}|%{redirect_url}' "$base$path")
}
function New-Jar($tag) {
    $jar = Join-Path $env:TEMP ("s9-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# Returns "STATUS|REDIRECT_URL|BODY"
function Post-Pairs($jar, $path, $pairs) {
    $tmp = Join-Path $env:TEMP ("b9-" + [guid]::NewGuid().ToString('N') + '.html')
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
# Run a read-only SQL statement; returns data lines (no COLS=/ROWS=).
function Q($sql) {
    $out = & java --class-path $jarFile $probe $sql 2>&1
    $data = @()
    foreach ($line in $out) {
        $l = [string]$line
        if ($l -and $l -notlike 'COLS=*' -and $l -notlike 'ROWS=*') { $data += $l }
    }
    return ,$data
}
# A normal user account, logged in and ready to vote.
function New-Voter($tag) {
    $stamp = Get-Random
    $j = New-Jar $tag
    $c = Get-Csrf $j '/register'
    Post-Map $j '/register' @{
        _csrf=$c; username="s9$tag$stamp"; email="s9$tag$stamp@example.com"
        password='Passw0rd1'; confirm='Passw0rd1'
    } | Out-Null
    $j = New-Jar ($tag + '2')
    $c = Get-Csrf $j '/login'
    Post-Map $j '/login' @{ _csrf=$c; username="s9$tag$stamp@example.com"; password='Passw0rd1'; next='/polls' } | Out-Null
    $uid = (Q "SELECT id FROM users WHERE username='s9$tag$stamp'")[0]
    return @{ Jar = $j; Id = $uid }
}

# ===============================================================
# Setup: admin creates the polls this stage needs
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
Check "admin logged in" ((Get-Meta $jarA '/admin/dashboard').Split('|')[0] -eq '200') (Get-Meta $jarA '/admin/dashboard')

function New-Poll([string]$title, [string[]]$opts, [string]$jar) {
    $pairs = @( ,@('_csrf', (Get-Csrf $jar '/admin/polls/new'))
               ,@('title', $title)
               ,@('description', 'Stage 9 fixture') )
    foreach ($o in $opts) { $pairs += ,@('option', $o) }
    Post-Pairs $jar '/admin/polls/new' $pairs | Out-Null
    return (Q "SELECT id FROM polls WHERE title = '$title' ORDER BY id DESC LIMIT 1")[0]
}
function Set-Status([string]$pollId, [string]$action, [string]$jar) {
    Post-Map $jar '/admin/polls/status' @{ _csrf=(Get-Csrf $jar '/admin/polls'); id=$pollId; action=$action } | Out-Null
}

$pollDup = New-Poll 'Stage9 Duplicate Poll' @('Yes','No','Maybe') $jarA
Set-Status $pollDup 'activate' $jarA
$pollClosed = New-Poll 'Stage9 Closed Poll' @('Left','Right') $jarA
Set-Status $pollClosed 'activate' $jarA
Set-Status $pollClosed 'close' $jarA
$pollRace = New-Poll 'Stage9 Race Poll' @('Red','Green','Blue') $jarA
Set-Status $pollRace 'activate' $jarA

Check "dup fixture is ACTIVE" ((Q "SELECT status FROM polls WHERE id=$pollDup")[0] -eq 'ACTIVE') $pollDup
Check "closed fixture is CLOSED" ((Q "SELECT status FROM polls WHERE id=$pollClosed")[0] -eq 'CLOSED') $pollClosed
Check "race fixture is ACTIVE" ((Q "SELECT status FROM polls WHERE id=$pollRace")[0] -eq 'ACTIVE') $pollRace

$optDup = (Q "SELECT id FROM poll_options WHERE poll_id=$pollDup ORDER BY display_order LIMIT 1")[0]
$optClosed = (Q "SELECT id FROM poll_options WHERE poll_id=$pollClosed ORDER BY display_order LIMIT 1")[0]
$optRace = (Q "SELECT id FROM poll_options WHERE poll_id=$pollRace ORDER BY display_order LIMIT 1")[0]

$voter = New-Voter 'dup'
$vJar = $voter.Jar; $vId = $voter.Id
Check "voter exists" ($vId -ne '') "id=$vId"

# ===============================================================
# TC-10 - same user, same poll, submitted twice
# ===============================================================
Write-Host "`n=== TC-10: duplicate submission ===" -ForegroundColor Cyan

# (1) first submission is accepted
$r1 = Post-Pairs $vJar '/vote' @(
    ,@('_csrf', (Get-Csrf $vJar '/polls'))
    ,@('pollId', $pollDup)
    ,@('optionId', $optDup)
)
$c1 = ($r1 -split '\|',3)[0]
Check "first vote -> 302 (PRG)" ($c1 -eq '302') "code=$c1"
Check "one row after first vote" ((Q "SELECT COUNT(*) FROM responses WHERE user_id=$vId AND poll_id=$pollDup")[0] -eq '1') "count mismatch"

# (2) UI: friendly message, no form left
$ui = Get-Body $vJar '/polls'
Check "UI shows 'You have already voted in this poll.'" ($ui -like '*You have already voted in this poll.*') "missing"
Check "UI hides the vote form for that poll" ($ui -notlike "*poll$pollDup-opt*") "form still there"
Check "UI still offers other polls" ($ui -like '*Stage9 Race Poll*') "other polls vanished"

# (3) replay the SAME POST with curl (TC-10's raw replay)
$r2 = Post-Pairs $vJar '/vote' @(
    ,@('_csrf', (Get-Csrf $vJar '/polls'))
    ,@('pollId', $pollDup)
    ,@('optionId', $optDup)
)
$c2 = ($r2 -split '\|',3)[0]; $b2 = ($r2 -split '\|',3)[2]
Check "replayed POST -> 409 (or 400)" ($c2 -eq '409' -or $c2 -eq '400') "code=$c2"
Check "rejection message is friendly" ($b2 -like '*You have already voted in this poll.*') "body missing message"
Check "no stack trace leaked" ($b2 -notlike '*Exception*' -and $b2 -notlike '*at com.polling*') "leak"
Check "still exactly one row" ((Q "SELECT COUNT(*) FROM responses WHERE user_id=$vId AND poll_id=$pollDup")[0] -eq '1') "row appeared"
Check "no second audit entry" ((Q "SELECT COUNT(*) FROM audit_logs WHERE action='RESPONSE_SUBMITTED' AND actor_user_id=$vId")[0] -eq '1') "extra audit"

# (4) the attempt itself is recorded (FR-09)
$susDup = Q "SELECT description FROM suspicious_activities WHERE activity_type='DUPLICATE_SUBMISSION' AND actor_user_id=$vId"
Check "suspicious_activities gained DUPLICATE_SUBMISSION" ($susDup.Count -ge 1) "rows=$($susDup.Count)"
$audDup = Q "SELECT id FROM audit_logs WHERE action='DUPLICATE_SUBMISSION' AND actor_user_id=$vId"
Check "audit_logs records the duplicate attempt (FR-08)" ($audDup.Count -ge 1) "rows=$($audDup.Count)"

# ===============================================================
# TC-12 - POST a vote for a CLOSED poll
# ===============================================================
Write-Host "`n=== TC-12: submission after poll closure ===" -ForegroundColor Cyan

$susCloseBefore = (Q "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='VOTE_AFTER_CLOSE'")[0]

$r3 = Post-Pairs $vJar '/vote' @(
    ,@('_csrf', (Get-Csrf $vJar '/polls'))
    ,@('pollId', $pollClosed)
    ,@('optionId', $optClosed)
)
$c3 = ($r3 -split '\|',3)[0]; $b3 = ($r3 -split '\|',3)[2]
Check "closed poll POST -> 409" ($c3 -eq '409') "code=$c3"
Check "message is exactly 'This poll is closed.'" ($b3 -like '*This poll is closed.*') "body=$b3"
Check "no row inserted" ((Q "SELECT COUNT(*) FROM responses WHERE poll_id=$pollClosed")[0] -eq '0') "row appeared"
Check "no RESPONSE_SUBMITTED audit" ((Q "SELECT COUNT(*) FROM audit_logs WHERE action='RESPONSE_SUBMITTED' AND entity_id=$pollClosed")[0] -eq '0') "audit appeared"
Check "VOTE_REJECTED audit written (FR-08)" ((Q "SELECT COUNT(*) FROM audit_logs WHERE action='VOTE_REJECTED' AND actor_user_id=$vId")[0] -ge 1) "missing"

$susCloseAfter = (Q "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='VOTE_AFTER_CLOSE'")[0]
Check "suspicious_activities gained VOTE_AFTER_CLOSE (FR-09)" `
    ([int]$susCloseAfter -ge [int]$susCloseBefore + 1) "before=$susCloseBefore after=$susCloseAfter"

# A closed poll must not even be listed to voters.
$closedPage = Get-Body $vJar '/polls'
Check "closed poll is not listed on /polls" ($closedPage -notlike '*Stage9 Closed Poll*') "leaked"

# ===============================================================
# FR-06 last bullet - simultaneous submissions
# ===============================================================
Write-Host "`n=== FR-06: simultaneous submissions (transaction safety) ===" -ForegroundColor Cyan

$racer = New-Voter 'race'
$rJar = $racer.Jar; $rId = $racer.Id
Check "racer exists" ($rId -ne '') "id=$rId"

$token = Get-Csrf $rJar '/polls'
Check "racer got a CSRF token" ($token -ne $null) "null"

# Fire N genuinely parallel requests.
#
# Why HttpClient and not curl.exe: we need the RAW status code (302/409),
# and curl follows redirects by default, which would hide it. Doing it
# async in-process also means all 6 requests are actually in flight at
# the same time - spawning processes serialises the launch and makes the
# race far less likely to overlap.
$N = 6

# Pull JSESSIONID out of the Netscape-format cookie jar (tab separated:
# domain, flag, path, secure, expiry, name, value).
#
# curl prefixes HttpOnly cookies with "#HttpOnly_" instead of "#", and
# Tomcat marks JSESSIONID HttpOnly by default - so a naive '^#' filter
# silently drops the only cookie we need.
$sessionCookie = $null
foreach ($line in Get-Content $rJar) {
    $l = [string]$line
    if ($l.StartsWith('#HttpOnly_')) {
        $l = $l.Substring('#HttpOnly_'.Length)
    } elseif ($l.StartsWith('#') -or $l.Trim() -eq '') {
        continue
    }
    $f = $l -split "`t"
    if ($f.Count -ge 7 -and $f[5] -eq 'JSESSIONID') { $sessionCookie = "$($f[5])=$($f[6])" }
}
Check "session cookie found in jar" ($sessionCookie -ne $null) "no JSESSIONID"

Add-Type -AssemblyName System.Net.Http

$handler = New-Object System.Net.Http.HttpClientHandler
$handler.AllowAutoRedirect = $false          # keep the raw 302
# CRITICAL: with UseCookies = $true (the default) the handler manages
# cookies itself and silently DROPS a manually set Cookie header. Every
# request then arrives unauthenticated, AuthFilter 302s to /login, and
# the test sees "6 winners, 0 rows". Turn it off and send our own.
$handler.UseCookies = $false
$client = New-Object System.Net.Http.HttpClient($handler)
$client.DefaultRequestHeaders.Add('Cookie', $sessionCookie)
$client.Timeout = [TimeSpan]::FromSeconds(30)

$form = "pollId=$pollRace&optionId=$optRace&_csrf=" + [uri]::EscapeDataString($token)
$content = New-Object System.Net.Http.StringContent(
    $form, [System.Text.Encoding]::UTF8, 'application/x-www-form-urlencoded')

$tasks = @()
for ($i = 0; $i -lt $N; $i++) {
    $tasks += ,@($client, $client.PostAsync("$base/vote", $content))
}
# Nothing is awaited until all N are queued - that is what makes them
# overlap instead of running one after another.
foreach ($t in $tasks) { $t[1].Wait() }

$codes = @()
$locs = @()
foreach ($t in $tasks) {
    try {
        $r = $t[1].Result
        $codes += [string][int]$r.StatusCode
        $locs += [string]$r.Headers.Location
        $null = $r.Content.ReadAsStringAsync().Result   # drain
    } catch {
        $codes += 'ERR'
        $locs += 'ERR'
    }
}
$client.Dispose()
Write-Host ("    codes:     " + ($codes -join ', ')) -ForegroundColor DarkGray
Write-Host ("    locations: " + ($locs -join ', ')) -ForegroundColor DarkGray

$raceCount = (Q "SELECT COUNT(*) FROM responses WHERE user_id=$rId AND poll_id=$pollRace")[0]
Check "exactly ONE row from $N parallel posts" ($raceCount -eq '1') "rows=$raceCount"
Check "no 500 / no dropped request" (@($codes | Where-Object { $_ -notin @('302','409') }).Count -eq 0) ("bad codes: " + ($codes -join ','))
Check "exactly one winner (302)" (@($codes | Where-Object { $_ -eq '302' }).Count -eq 1) ("302s=" + (@($codes | Where-Object { $_ -eq '302' }).Count))
Check "winner redirected to /polls (not /login)" (@($locs | Where-Object { $_ -like '*/login*' }).Count -eq 0) ("locs: " + ($locs -join ','))
Check "losers were told 409, not 500" (@($codes | Where-Object { $_ -eq '409' }).Count -ge 1) ("409s=" + (@($codes | Where-Object { $_ -eq '409' }).Count))
Check "one RESPONSE_SUBMITTED audit only" ((Q "SELECT COUNT(*) FROM audit_logs WHERE action='RESPONSE_SUBMITTED' AND actor_user_id=$rId")[0] -eq '1') "count mismatch"
Check "each loser left a DUPLICATE_SUBMISSION flag" `
    ((Q "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='DUPLICATE_SUBMISSION' AND actor_user_id=$rId")[0] -ge ($N - 1)) `
    ("flags=" + (Q "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='DUPLICATE_SUBMISSION' AND actor_user_id=$rId")[0])

# And the winner's row is intact - hash included.
$raceRow = Q "SELECT response_hash, integrity_ok FROM responses WHERE user_id=$rId AND poll_id=$pollRace"
Check "winner row has a 64-hex hash" ((($raceRow[0] -split '\|')[0]) -match '^[0-9a-f]{64}$') "got=$($raceRow[0])"

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
