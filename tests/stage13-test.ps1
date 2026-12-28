# Stage 13 acceptance test - FR-10 poll results.
#
# Gate (TEST-CASES.md stage mapping): "Percentages correct for a known
# 10-vote sample" - 10 users vote on one poll (7 Alpha / 3 Beta), the
# results page must show 70% / 30% and a total of 10.
#
# Also covers FR-10's other bullets: total valid responses displayed,
# HTML/CSS bars, and "prevent unauthorized access to unpublished
# results" (ACTIVE -> 403 for users, DRAFT -> 404, admin always 200).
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
    $jar = Join-Path $env:TEMP ("s13-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# Returns "STATUS|REDIRECT_URL|BODY"
function Post-Pairs($jar, $path, $pairs) {
    $tmp = Join-Path $env:TEMP ("b13-" + [guid]::NewGuid().ToString('N') + '.html')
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
# GET with status code only (curl -w), for negative cases.
function Get-Code($jar, $path) {
    return [string](curl.exe -s -o NUL -b $jar -c $jar -w '%{http_code}' "$base$path")
}

# ===============================================================
# Setup: admin + four fixture polls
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

function New-Poll($title, $opt1, $opt2) {
    $pairs = @( ,@('_csrf', (Get-Csrf $script:jarA '/admin/polls/new'))
               ,@('title', $title)
               ,@('description', 'Stage 13 fixture') )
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

# P1: the known 10-vote sample (stays ACTIVE until the gate section).
$p1 = New-Poll "Stage13 Sample $stamp" 'Alpha' 'Beta'
Check "sample poll created" ($p1 -ne $null -and $p1 -ne '') "id=$p1"
Set-Status $p1 'activate'
$optA = (Q "SELECT id FROM poll_options WHERE poll_id=$p1 ORDER BY display_order LIMIT 1")[0]
$optB = (Q "SELECT id FROM poll_options WHERE poll_id=$p1 ORDER BY display_order DESC LIMIT 1")[0]
Check "both options found" ($optA -ne $null -and $optB -ne $null -and $optA -ne $optB) "a=$optA b=$optB"

# P2: ACTIVE poll, no votes - must stay hidden from normal users.
$p2 = New-Poll "Stage13 Open $stamp" 'Yes' 'No'
Set-Status $p2 'activate'

# P3: DRAFT poll - admin only (404 for users, existence hidden).
$p3 = New-Poll "Stage13 Draft $stamp" 'X' 'Y'

# P4: XSS title, closed with zero votes - escaping check on the results
# page (stored XSS).
$xssTitle = '<img src=x onerror=alert(1)>'
$p4 = New-Poll $xssTitle 'A' 'B'
Set-Status $p4 'activate'
Set-Status $p4 'close'
Check "xss-title poll created + closed" ($p4 -ne $null -and $p4 -ne '') "id=$p4"

# ===============================================================
# The known 10-vote sample: 7 x Alpha, 3 x Beta
# ===============================================================
Write-Host "`n=== 10-vote sample (7 Alpha / 3 Beta) ===" -ForegroundColor Cyan

$voteCodes = @()
for ($i = 0; $i -lt 10; $i++) {
    $u  = "s13$stamp$i"
    $em = "s13$stamp$i@example.com"
    $ju = New-Jar "v$i"

    Post-Map $ju '/register' @{
        _csrf=(Get-Csrf $ju '/register'); username=$u; email=$em
        password='Passw0rd1'; confirm='Passw0rd1'
    } | Out-Null
    Post-Map $ju '/login' @{
        _csrf=(Get-Csrf $ju '/login'); username=$em; password='Passw0rd1'; next='/polls'
    } | Out-Null

    $opt = if ($i -lt 7) { $optA } else { $optB }
    $vp = @( ,@('_csrf', (Get-Csrf $ju '/polls'))
            ,@('pollId', $p1)
            ,@('optionId', $opt) )
    $r = Post-Pairs $ju '/vote' $vp
    $voteCodes += ($r -split '\|',3)[0]
}

$badVotes = @($voteCodes | Where-Object { $_ -ne '302' })
Check "all 10 votes accepted (302)" ($badVotes.Count -eq 0) ("codes=" + ($voteCodes -join ','))

# Ground truth straight from the database.
$dbTotal = [int](Q "SELECT COUNT(*) FROM responses WHERE poll_id=$p1")[0]
$dbA     = [int](Q "SELECT COUNT(*) FROM responses WHERE poll_id=$p1 AND option_id=$optA")[0]
$dbB     = [int](Q "SELECT COUNT(*) FROM responses WHERE poll_id=$p1 AND option_id=$optB")[0]
Check "DB: 10 total responses" ($dbTotal -eq 10) "total=$dbTotal"
Check "DB: Alpha has 7" ($dbA -eq 7) "alpha=$dbA"
Check "DB: Beta has 3" ($dbB -eq 3) "beta=$dbB"

# ===============================================================
# Unpublished results (FR-10 last bullet) - while poll is ACTIVE
# ===============================================================
Write-Host "`n=== Unpublished results: ACTIVE poll ===" -ForegroundColor Cyan

# Anonymous users never reach the servlet at all (AuthFilter).
$anon = [string](curl.exe -s -o NUL -w '%{http_code}|%{redirect_url}' "$base/results")
$anonCode = ($anon -split '\|',2)[0]; $anonLoc = ($anon -split '\|',2)[1]
Check "anonymous /results -> 302 to login" ($anonCode -eq '302' -and $anonLoc -like '*/login?next=%2Fresults') "code=$anonCode loc=$anonLoc"

$jarU = New-Jar 'user'
Post-Map $jarU '/register' @{
    _csrf=(Get-Csrf $jarU '/register'); username="s13viewer$stamp"
    email="s13viewer$stamp@example.com"; password='Passw0rd1'; confirm='Passw0rd1'
} | Out-Null
$jarU = New-Jar 'user2'
Post-Map $jarU '/login' @{
    _csrf=(Get-Csrf $jarU '/login'); username="s13viewer$stamp@example.com"
    password='Passw0rd1'; next='/polls'
} | Out-Null
Check "viewer user logged in" ((Get-Body $jarU '/polls') -like '*Active Polls*') "no /polls"

# GET-only page: a logged-in user's POST must be a clean 400 (an
# anonymous POST would be intercepted by AuthFilter's 302 first).
$postCode = [string](curl.exe -s -o NUL -b $jarU -c $jarU -X POST -w '%{http_code}' "$base/results")
Check "POST /results -> 400 (GET only)" ($postCode -eq '400') "code=$postCode"

$codeU = Get-Code $jarU "/results?id=$p1"
$detailU = Get-Body $jarU "/results?id=$p1"
Check "user sees ACTIVE poll results -> 403" ($codeU -eq '403') "code=$codeU"
Check "403 says results are not published" ($detailU -like '*Results not published*') "no message"
Check "403 leaks no counts" ($detailU -notlike '*class="pct"*' -and $detailU -notlike '*Total valid responses*') "counts visible!"

# Admin CAN see live counts (moderation).
$detailA = Get-Body $jarA "/results?id=$p1"
Check "admin sees live counts while ACTIVE" ($detailA -like '*class="pct">70%*' -and $detailA -like '*class="pct">30%*') "no live percentages"
Check "admin page marks the poll LIVE" ($detailA -like '*LIVE*') "no LIVE marker"

# DRAFT poll: existence hidden from users (404), admin sees it.
Check "user + DRAFT poll -> 404 (existence hidden)" ((Get-Code $jarU "/results?id=$p3") -eq '404') "got=$(Get-Code $jarU "/results?id=$p3")"
Check "admin + DRAFT poll -> 200" ((Get-Code $jarA "/results?id=$p3") -eq '200') "got=$(Get-Code $jarA "/results?id=$p3")"
Check "nonexistent poll id -> 404" ((Get-Code $jarU "/results?id=999999999") -eq '404') "got=$(Get-Code $jarU "/results?id=999999999")"
Check "garbage id -> 404 (no stack trace)" ((Get-Code $jarU "/results?id=abc") -eq '404') "got=$(Get-Code $jarU "/results?id=abc")"

# ===============================================================
# THE GATE: close the poll, then percentages for the 10-vote sample
# ===============================================================
Write-Host "`n=== GATE: published results, 10-vote sample ===" -ForegroundColor Cyan

Set-Status $p1 'close'
Check "poll is CLOSED" ((Q "SELECT status FROM polls WHERE id=$p1")[0] -eq 'CLOSED') "status=$(Q "SELECT status FROM polls WHERE id=$p1")"

$body = Get-Body $jarU "/results?id=$p1"
$code = Get-Code $jarU "/results?id=$p1"
Check "user sees CLOSED poll results -> 200" ($code -eq '200') "code=$code"

# FR-10: total valid responses.
Check "total valid responses shown as 10" ($body -like '*Total valid responses: <strong>10</strong>*') "no total"

# FR-10: votes per option.
Check "Alpha shows 7 votes" ($body -like '*Alpha*(*7 votes)*') "no alpha count"
Check "Beta shows 3 votes" ($body -like '*Beta*(*3 votes)*') "no beta count"

# FR-10: percentages - THE gate assertion.
Check "Alpha percentage is 70%" ($body -like '*class="pct">70%<*') "no 70%"
Check "Beta percentage is 30%" ($body -like '*class="pct">30%<*') "no 30%"

# FR-10: HTML/CSS bars use the same numbers as the labels.
Check "Alpha bar width matches its label" ($body -like '*width:70%*') "no bar"
Check "Beta bar width matches its label" ($body -like '*width:30%*') "no bar"

# No leaked internals.
Check "no stack trace on results page" ($body -notlike '*Exception*' -and $body -notlike '*org.apache.catalina*') "leak"

# ===============================================================
# Results list page
# ===============================================================
Write-Host "`n=== Results list ===" -ForegroundColor Cyan

$listU = Get-Body $jarU '/results'
Check "user list -> 200" ((Get-Code $jarU '/results') -eq '200') "code"
Check "closed sample poll is listed with a link" ($listU -like "*results?id=$p1*") "no link"
Check "sample poll title on the list" ($listU -like "*Stage13 Sample $stamp*") "no title"
Check "ACTIVE poll NOT listed for a user" ($listU -notlike "*Stage13 Open $stamp*") "active poll leaked"
Check "DRAFT poll NOT listed for a user" ($listU -notlike "*Stage13 Draft $stamp*") "draft leaked"
Check "XSS title listed as literal text" ($listU -like '*&lt;img src=x onerror=alert(1)&gt;*') "not escaped"
Check "XSS title never rendered as a tag" ($listU -notlike '*<img src=x*') "RAW TAG PRESENT"

$listA = Get-Body $jarA '/results'
Check "admin list shows the ACTIVE poll (live link)" ($listA -like "*Stage13 Open $stamp*") "missing"
Check "admin list shows the DRAFT poll" ($listA -like "*Stage13 Draft $stamp*") "missing"
Check "admin list links live counts" ($listA -like '*View live counts*') "no link"

# Detail page escaping too (user can open the closed XSS poll).
$detail4 = Get-Body $jarU "/results?id=$p4"
Check "detail page escapes the XSS title" ($detail4 -like '*&lt;img src=x onerror=alert(1)&gt;*') "not escaped"
Check "detail page has no raw tag" ($detail4 -notlike '*<img src=x*') "RAW TAG PRESENT"
Check "zero-vote poll still renders (no divide-by-zero)" ($detail4 -like '*No votes yet*' -and $detail4 -like '*Total valid responses: <strong>0</strong>*') "broke on 0 votes"

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
