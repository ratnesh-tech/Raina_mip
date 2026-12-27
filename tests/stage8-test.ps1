# Stage 8 acceptance test - TC-09 (valid response submission) and
# TC-11 (invalid option submission).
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
    $html = curl.exe -s -b $jar -c $jar "$base$path"
    $m = [regex]::Match([string]$html, 'name="_csrf"\s+value="([^"]+)"')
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
    $jar = Join-Path $env:TEMP ("s8-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# POST with REPEATED fields (option=A&option=B) - a hashtable cannot
# hold duplicate keys, so pairs are arrays of 2.
# Returns "STATUS|REDIRECT_URL|BODY"
function Post-Pairs($jar, $path, $pairs) {
    $tmp = Join-Path $env:TEMP ("b-" + [guid]::NewGuid().ToString('N') + '.html')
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

# ===============================================================
# Setup: admin creates 2 ACTIVE polls + 1 DRAFT poll; user logs in
# ===============================================================
Write-Host "`n=== Setup ===" -ForegroundColor Cyan

$adminUser = ''; $adminPass = ''
foreach ($line in (Get-Content $credsFile)) {
    if ($line -match '^username=(.+)$') { $adminUser = $Matches[1].Trim() }
    if ($line -match '^password=(.+)$') { $adminPass = $Matches[1].Trim() }
}
$jarA = New-Jar 'admin'
$csrfA = Get-Csrf $jarA '/admin/login'
$rA = Post-Map $jarA '/admin/login' @{ _csrf=$csrfA; username=$adminUser; password=$adminPass; next='/admin' }
Check "admin logged in" (($rA -split '\|',3)[0] -eq '302') "code=$(($rA -split '\|',3)[0])"

function New-Poll([string]$title, [string[]]$opts, [string]$jar, [string]$csrf) {
    $pairs = @(
        ,@('_csrf', $csrf)
        ,@('title', $title)
        ,@('description', 'Stage 8 fixture')
    )
    foreach ($o in $opts) { $pairs += ,@('option', $o) }
    Post-Pairs $jar '/admin/polls/new' $pairs | Out-Null
    $rows = Q "SELECT id FROM polls WHERE title = '$title' ORDER BY id DESC LIMIT 1"
    return $rows[0]
}
function Set-Status([string]$pollId, [string]$action, [string]$jar, [string]$csrf) {
    Post-Map $jar '/admin/polls/status' @{ _csrf=$csrf; id=$pollId; action=$action } | Out-Null
}

$pollA = New-Poll 'Stage8 Active Poll A' @('Alpha','Beta','Gamma') $jarA (Get-Csrf $jarA '/admin/polls/new')
Set-Status $pollA 'activate' $jarA (Get-Csrf $jarA '/admin/polls')
$pollB = New-Poll 'Stage8 Active Poll B' @('One','Two') $jarA (Get-Csrf $jarA '/admin/polls/new')
Set-Status $pollB 'activate' $jarA (Get-Csrf $jarA '/admin/polls')
$pollC = New-Poll 'Stage8 Draft Poll C' @('Red','Blue') $jarA (Get-Csrf $jarA '/admin/polls/new')
# pollC stays DRAFT on purpose

Check "fixture poll A is ACTIVE" ((Q "SELECT status FROM polls WHERE id=$pollA")[0] -eq 'ACTIVE') $pollA
Check "fixture poll B is ACTIVE" ((Q "SELECT status FROM polls WHERE id=$pollB")[0] -eq 'ACTIVE') $pollB
Check "fixture poll C is DRAFT"  ((Q "SELECT status FROM polls WHERE id=$pollC")[0] -eq 'DRAFT')  $pollC

$optA1 = (Q "SELECT id FROM poll_options WHERE poll_id=$pollA ORDER BY display_order LIMIT 1")[0]
$optA2 = (Q "SELECT id FROM poll_options WHERE poll_id=$pollA ORDER BY display_order LIMIT 1 OFFSET 1")[0]
$optB1 = (Q "SELECT id FROM poll_options WHERE poll_id=$pollB ORDER BY display_order LIMIT 1")[0]
$optC1 = (Q "SELECT id FROM poll_options WHERE poll_id=$pollC ORDER BY display_order LIMIT 1")[0]
Check "option ids resolved" ($optA1 -and $optB1 -and $optC1) "A=$optA1 B=$optB1 C=$optC1"

$stamp = Get-Random
$jarU = New-Jar 'user'
$csrfU = Get-Csrf $jarU '/register'
Post-Map $jarU '/register' @{
    _csrf=$csrfU; username="s8user$stamp"; email="s8$stamp@example.com"
    password='Passw0rd1'; confirm='Passw0rd1'
} | Out-Null
$jarU = New-Jar 'user2'
$csrfU = Get-Csrf $jarU '/login'
Post-Map $jarU '/login' @{ _csrf=$csrfU; username="s8$stamp@example.com"; password='Passw0rd1'; next='/polls' } | Out-Null

$uidRows = Q "SELECT id FROM users WHERE username='s8user$stamp'"
$userId = $uidRows[0]
Check "test user exists" ($userId -ne '') "id=$userId"

# ===============================================================
# TC-09 - valid response submission
# ===============================================================
Write-Host "`n=== TC-09: valid response submission ===" -ForegroundColor Cyan

$respBefore = (Q "SELECT COUNT(*) FROM responses")[0]

$pollsPage = Get-Body $jarU '/polls'
Check "/polls returns 200" ((Get-Meta $jarU '/polls').Split('|')[0] -eq '200') (Get-Meta $jarU '/polls')
Check "active poll A is listed" ($pollsPage -like '*Stage8 Active Poll A*') "not listed"
Check "draft poll C is NOT listed" ($pollsPage -notlike '*Stage8 Draft Poll C*') "draft leaked"
Check "vote form has CSRF" ($pollsPage -like '*name="_csrf"*') "no csrf"
Check "vote form posts to /vote" ($pollsPage -like '*action="*/vote"*') "no /vote action"
Check "radio options rendered" ($pollsPage -like '*name="optionId"*') "no radios"

# Submit a vote for poll A, option 1
$rVote = Post-Pairs $jarU '/vote' @(
    ,@('_csrf', (Get-Csrf $jarU '/polls'))
    ,@('pollId', $pollA)
    ,@('optionId', $optA1)
)
$vCode = ($rVote -split '\|',3)[0]; $vLoc = ($rVote -split '\|',3)[1]
Check "vote POST -> 302 to /polls (PRG)" ($vCode -eq '302' -and $vLoc -like '*/polls') "code=$vCode loc=$vLoc"

$respAfter = (Q "SELECT COUNT(*) FROM responses")[0]
Check "exactly one new response row" ([int]$respAfter -eq [int]$respBefore + 1) "before=$respBefore after=$respAfter"

$row = (Q "SELECT user_id, poll_id, option_id, vote_choice, response_hash, integrity_ok, created_at FROM responses WHERE user_id=$userId AND poll_id=$pollA")
Check "response row exists for (user, poll)" ($row.Count -eq 1) "rows=$($row.Count)"
if ($row.Count -eq 1) {
    $c = $row[0] -split '\|'
    Check "user_id correct"      ($c[0] -eq $userId)          "got=$($c[0])"
    Check "poll_id correct"      ($c[1] -eq $pollA)           "got=$($c[1])"
    Check "option_id correct"    ($c[2] -eq $optA1)           "got=$($c[2])"
    Check "vote_choice is option text (snapshot)" ($c[3] -eq 'Alpha') "got=$($c[3])"
    Check "response_hash is 64 lowercase hex" ($c[4] -match '^[0-9a-f]{64}$') "got=$($c[4])"
    Check "integrity_ok defaults to 1" ($c[5] -eq '1') "got=$($c[5])"
    Check "created_at set" ($c[6] -ne '<null>' -and $c[6] -ne '') "got=$($c[6])"
    $storedHash = $c[4]
}

# The hash must be reproducible from the stored row (FR-07 step 3).
# Re-hashing the same fields with the same separator has to give the
# same value, otherwise Stage 10 verification would false-positive.
$javaCheck = @'
import com.polling.util.HashUtil;
public class HashProbe {
    public static void main(String[] a) {
        long userId = Long.parseLong(a[0]);
        long pollId = Long.parseLong(a[1]);
        long optionId = Long.parseLong(a[2]);
        String choice = a[3];
        String createdAt = a[4];
        System.out.println("HASH=" + HashUtil.responseHash(userId, pollId, optionId, choice, createdAt));
    }
}
'@
$hashProbe = Join-Path $env:TEMP 'HashProbe.java'
Set-Content -Path $hashProbe -Value $javaCheck -Encoding ASCII
if ($row.Count -eq 1) {
    $c = $row[0] -split '\|'
    $recomputed = [string](& java --class-path (Join-Path $root 'build\classes') $hashProbe $userId $pollA $optA1 $c[3] $c[6] 2>&1)
    $recomputed = ($recomputed -replace '^HASH=','').Trim()
    Check "hash recomputes to the stored value (FR-07)" ($recomputed -eq $storedHash) `
        "stored=$storedHash recomputed=$recomputed"
}
Remove-Item $hashProbe -Force -ErrorAction SilentlyContinue

# Success message shown on the next page load (PRG + flash)
$afterPage = Get-Body $jarU '/polls'
Check "green success message shown" ($afterPage -like '*Response submitted successfully*') "no flash"
Check "already-voted state replaces the form" ($afterPage -like '*You have already voted in this poll*') "no already-voted"
Check "vote form for poll A is gone" ($afterPage -notlike "*poll$pollA-opt*") "form still rendered"
Check "own choice is echoed back" ($afterPage -like '*Alpha*') "choice not shown"

# Audit (FR-08: "Response submissions")
$aud = Q "SELECT actor_user_id, entity_id, details FROM audit_logs WHERE action='RESPONSE_SUBMITTED' AND actor_user_id=$userId"
Check "audit_logs has RESPONSE_SUBMITTED" ($aud.Count -eq 1) "rows=$($aud.Count)"
if ($aud.Count -eq 1) {
    $ac = $aud[0] -split '\|'
    Check "audit entity_id = poll id" ($ac[1] -eq $pollA) "got=$($ac[1])"
}

# --- method / CSRF negatives ---
$mGet = [string](curl.exe -s -o NUL -b $jarU -c $jarU -w '%{http_code}' "$base/vote?pollId=$pollA&optionId=$optA2")
Check "GET /vote -> 400" ($mGet -eq '400') "got=$mGet"

$rNoCsrf = Post-Pairs $jarU '/vote' @(
    ,@('pollId', $pollA), @('optionId', $optA2)
)
Check "vote without _csrf -> 400" (($rNoCsrf -split '\|',3)[0] -eq '400') "code=$(($rNoCsrf -split '\|',3)[0])"
Check "no csrf attempt inserted nothing" ((Q "SELECT COUNT(*) FROM responses")[0] -eq $respAfter) "row appeared"

$anon = [string](curl.exe -s -o NUL -w '%{http_code}|%{redirect_url}' "$base/vote")
Check "anonymous /vote -> 302 login" ($anon.StartsWith('302')) "got=$anon"

# ===============================================================
# TC-11 - invalid option submission
# ===============================================================
Write-Host "`n=== TC-11: invalid option submission ===" -ForegroundColor Cyan

$susBefore = (Q "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='INVALID_OPTION'")[0]

# (a) option id that does not exist at all
$rMiss = Post-Pairs $jarU '/vote' @(
    ,@('_csrf', (Get-Csrf $jarU '/polls'))
    ,@('pollId', $pollA)
    ,@('optionId', '99999')
)
$mCode = ($rMiss -split '\|',3)[0]; $mBody = ($rMiss -split '\|',3)[2]
Check "missing option -> 400 rejected" ($mCode -eq '400') "code=$mCode"
Check "rejection explains itself" ($mBody -like '*Invalid option selected*') "no message"
Check "missing option inserted nothing" ((Q "SELECT COUNT(*) FROM responses")[0] -eq $respAfter) "row appeared"

# (b) an option that EXISTS but belongs to a DIFFERENT poll
$rCross = Post-Pairs $jarU '/vote' @(
    ,@('_csrf', (Get-Csrf $jarU '/polls'))
    ,@('pollId', $pollA)
    ,@('optionId', $optB1)
)
$xCode = ($rCross -split '\|',3)[0]
Check "cross-poll option -> 400 rejected" ($xCode -eq '400') "code=$xCode"
Check "cross-poll option inserted nothing" ((Q "SELECT COUNT(*) FROM responses")[0] -eq $respAfter) "row appeared"

$susAfter = (Q "SELECT COUNT(*) FROM suspicious_activities WHERE activity_type='INVALID_OPTION'")[0]
Check "suspicious_activities gained INVALID_OPTION rows (FR-09)" `
    ([int]$susAfter -ge [int]$susBefore + 2) "before=$susBefore after=$susAfter"

# Both rejection kinds write an INVALID_OPTION row, so look for the one
# that mentions the bogus id instead of assuming the newest row is it.
$flagRows = Q "SELECT description FROM suspicious_activities WHERE activity_type='INVALID_OPTION'"
$hit = @($flagRows | Where-Object { $_ -like '*99999*' })
Check "a flag description names the bad option id" ($hit.Count -ge 1) `
    "no row among $($flagRows.Count) INVALID_OPTION rows"

$rejAudit = Q "SELECT actor_user_id FROM audit_logs WHERE action='VOTE_REJECTED' AND actor_user_id=$userId"
Check "audit_logs has VOTE_REJECTED (FR-08)" ($rejAudit.Count -ge 1) "rows=$($rejAudit.Count)"

# --- extra: a DRAFT poll is not open for voting ---
$rDraft = Post-Pairs $jarU '/vote' @(
    ,@('_csrf', (Get-Csrf $jarU '/polls'))
    ,@('pollId', $pollC)
    ,@('optionId', $optC1)
)
$dCode = ($rDraft -split '\|',3)[0]; $dBody = ($rDraft -split '\|',3)[2]
Check "DRAFT poll -> 409 not open" ($dCode -eq '409') "code=$dCode"
Check "DRAFT rejection message" ($dBody -like '*not open for voting*') "no message"
Check "DRAFT vote inserted nothing" ((Q "SELECT COUNT(*) FROM responses")[0] -eq $respAfter) "row appeared"

# --- extra: closed poll (TC-12 territory, checked here as a smoke test) ---
Set-Status $pollB 'close' $jarA (Get-Csrf $jarA '/admin/polls')
$rClosed = Post-Pairs $jarU '/vote' @(
    ,@('_csrf', (Get-Csrf $jarU '/polls'))
    ,@('pollId', $pollB)
    ,@('optionId', $optB1)
)
$clCode = ($rClosed -split '\|',3)[0]; $clBody = ($rClosed -split '\|',3)[2]
Check "CLOSED poll -> 409 (TC-12 smoke)" ($clCode -eq '409') "code=$clCode"
Check "CLOSED message exact (TC-12)" ($clBody -like '*This poll is closed.*') "no message"
Check "closed vote inserted nothing" ((Q "SELECT COUNT(*) FROM responses")[0] -eq $respAfter) "row appeared"

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
