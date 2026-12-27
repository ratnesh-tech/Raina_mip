# Stage 7 acceptance test - TC-06 (poll creation), TC-07 (poll
# modification), TC-08 (poll closure).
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
function Get-Meta($jar, $path) {
    return [string](curl.exe -s -o NUL -b $jar -c $jar -w '%{http_code}|%{redirect_url}' "$base$path")
}
function Get-Body($jar, $path) {
    return [string](curl.exe -s -b $jar -c $jar "$base$path")
}
function New-Jar($tag) {
    $jar = Join-Path $env:TEMP ("s7-" + $tag + ".txt")
    Remove-Item $jar -Force -ErrorAction SilentlyContinue
    return $jar
}
# POST with REPEATED fields (option=Alpha&option=Beta) - a hashtable
# cannot hold duplicate keys, so pairs are passed as arrays of 2.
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
# 0. Admin login
# ===============================================================
Write-Host "`n=== Setup: admin login ===" -ForegroundColor Cyan
$adminUser = ''; $adminPass = ''
foreach ($line in (Get-Content $credsFile)) {
    if ($line -match '^username=(.+)$') { $adminUser = $Matches[1].Trim() }
    if ($line -match '^password=(.+)$') { $adminPass = $Matches[1].Trim() }
}
$jarA = New-Jar 'admin'
$csrfA = Get-Csrf $jarA '/admin/login'
$rA = Post-Map $jarA '/admin/login' @{ _csrf=$csrfA; username=$adminUser; password=$adminPass; next='/admin' }
Check "admin logged in" (($rA -split '\|')[0] -eq '302') "code=$(($rA -split '\|')[0])"

$adminId = ''
$a = Q "SELECT id FROM admins ORDER BY id DESC LIMIT 1"
if ($a.Count -gt 0) { $adminId = $a[0] }
Check "admin id read from DB" ($adminId -ne '') "got=$adminId"

# ===============================================================
# TC-06 - poll creation
# ===============================================================
Write-Host "`n=== TC-06: poll creation ===" -ForegroundColor Cyan
$pollCountBefore = (Q "SELECT COUNT(*) FROM polls")[0]

# Title deliberately contains HTML so we can prove output escaping too.
$title1 = 'Best <b>backend</b> & framework?'
$desc1 = 'Pick the one you would ship to production.'
$pairs1 = @(
    ,@('_csrf', (Get-Csrf $jarA '/admin/polls/new'))
    ,@('title', $title1)
    ,@('description', $desc1)
    ,@('option', 'Node.js')
    ,@('option', 'Java')
    ,@('option', 'Python')
)
$r1 = Post-Pairs $jarA '/admin/polls/new' $pairs1
Check "create POST -> 302 to poll list (PRG)" (
    ($r1 -split '\|')[0] -eq '302' -and ($r1 -split '\|')[1] -like '*/admin/polls'
) "code=$(($r1 -split '\|')[0]) loc=$(($r1 -split '\|')[1])"

$idRows = Q "SELECT id FROM polls WHERE title = '$title1' ORDER BY id DESC LIMIT 1"
$pollId = ''
if ($idRows.Count -gt 0) { $pollId = $idRows[0] }
Check "poll row exists" ($pollId -ne '') "id=$pollId"

$pollCountAfter = (Q "SELECT COUNT(*) FROM polls")[0]
Check "exactly one new poll row" ([int]$pollCountAfter -eq [int]$pollCountBefore + 1) `
    "before=$pollCountBefore after=$pollCountAfter"

if ($pollId -ne '') {
    $cols = (Q "SELECT status, created_by, created_at, updated_at, opened_at, closed_at FROM polls WHERE id=$pollId")[0] -split '\|'
    $status = $cols[0]; $createdBy = $cols[1]; $createdAt = $cols[2]; $updatedAt = $cols[3]
    Check "status starts as DRAFT" ($status -eq 'DRAFT') "got=$status"
    Check "created_by = admin id" ($createdBy -eq $adminId) "created_by=$createdBy adminId=$adminId"
    Check "created_at is set" ($createdAt -ne '' -and $createdAt -ne '<null>') "got=$createdAt"
    Check "updated_at starts NULL" ($updatedAt -eq '<null>') "got=$updatedAt"
    $created_at_before = $createdAt

    $optCount = (Q "SELECT COUNT(*) FROM poll_options WHERE poll_id=$pollId")[0]
    Check "3 options stored" ($optCount -eq '3') "got=$optCount"
    $optOrder = (Q "SELECT option_text FROM poll_options WHERE poll_id=$pollId ORDER BY display_order")[0]
    Check "options keep submission order (first = Node.js)" ($optOrder -eq 'Node.js') "got=$optOrder"

    $ac = Q "SELECT actor_admin_id, entity_id FROM audit_logs WHERE action='POLL_CREATED' AND entity_id=$pollId"
    Check "audit_logs has POLL_CREATED" ($ac.Count -eq 1) "rows=$($ac.Count)"
    if ($ac.Count -eq 1) {
        $acols = $ac[0] -split '\|'
        Check "POLL_CREATED actor = admin id" ($acols[0] -eq $adminId) "actor=$($acols[0])"
    }

    # Stored-XSS guard: the title must be escaped on the list page.
    # Escaper.html turns "/" into &#47; as well, so "</b>" renders as
    # &lt;&#47;b&gt; - that is expected, not a bug.
    $listHtml = Get-Body $jarA '/admin/polls'
    Check "list escapes the title (no raw <b> tag)" (
        $listHtml -like '*&lt;b&gt;backend&lt;&#47;b&gt;*' -and $listHtml -notlike '*<b>backend</b>*'
    ) "escaping missing"
}

# ===============================================================
# Validation: only one option must be rejected
# ===============================================================
Write-Host "`n=== Validation ===" -ForegroundColor Cyan
$pairsBad = @(
    ,@('_csrf', (Get-Csrf $jarA '/admin/polls/new'))
    ,@('title', 'Poll with a single option')
    ,@('option', 'Only one')
)
$rBad = Post-Pairs $jarA '/admin/polls/new' $pairsBad
$codeBad = ($rBad -split '\|')[0]; $bodyBad = ($rBad -split '\|',3)[2]
Check "single-option poll rejected (form re-rendered)" (
    $codeBad -eq '200' -and $bodyBad -match 'at least two'
) "code=$codeBad"
$pollCountStill = (Q "SELECT COUNT(*) FROM polls")[0]
Check "rejected create inserted nothing" ([int]$pollCountStill -eq [int]$pollCountAfter) `
    "count=$pollCountStill (expected $pollCountAfter)"

# CSRF missing
$pairsNoCsrf = @(@('title', 'No CSRF here'), @('option', 'A'), @('option', 'B'))
$rNoCsrf = Post-Pairs $jarA '/admin/polls/new' $pairsNoCsrf
Check "create without _csrf -> 400" (($rNoCsrf -split '\|')[0] -eq '400') "code=$(($rNoCsrf -split '\|')[0])"

# ===============================================================
# TC-07 - poll modification
# ===============================================================
Write-Host "`n=== TC-07: poll modification ===" -ForegroundColor Cyan
if ($pollId -ne '') {
    $editForm = Get-Body $jarA "/admin/polls/edit?id=$pollId"
    Check "edit form pre-filled with current title" (
        $editForm -like '*Best &lt;b&gt;backend&lt;&#47;b&gt; &amp; framework?*'
    ) "title not in form"

    $title2 = 'Best backend framework (final)'
    $pairs2 = @(
        ,@('_csrf', (Get-Csrf $jarA "/admin/polls/edit?id=$pollId"))
        ,@('id', $pollId)
        ,@('title', $title2)
        ,@('description', $desc1)
        ,@('option', 'Node.js')
        ,@('option', 'Java (Spring)')
        ,@('option', 'Python')
    )
    $r2 = Post-Pairs $jarA '/admin/polls/edit' $pairs2
    Check "update POST -> 302 (PRG)" (($r2 -split '\|')[0] -eq '302') "code=$(($r2 -split '\|')[0])"

    $cols2 = (Q "SELECT title, created_at, updated_at FROM polls WHERE id=$pollId")[0] -split '\|'
    Check "title changed" ($cols2[0] -eq $title2) "got=$($cols2[0])"
    Check "created_at UNCHANGED (TC-07)" ($cols2[1] -eq $created_at_before) `
        "before=$created_at_before after=$($cols2[1])"
    Check "updated_at now set (TC-07)" (
        $cols2[2] -ne '<null>' -and $cols2[2] -ne ''
    ) "got=$($cols2[2])"
    # Note: SQLite datetime('now') has 1-second resolution, so updated_at
    # may EQUAL created_at when both happen in the same second. The
    # meaningful assertion is NULL -> non-NULL, which is what TC-07 asks.

    $au = Q "SELECT actor_admin_id, entity_id FROM audit_logs WHERE action='POLL_UPDATED' AND entity_id=$pollId"
    Check "audit_logs has POLL_UPDATED (TC-07)" ($au.Count -eq 1) "rows=$($au.Count)"
    if ($au.Count -eq 1) {
        $aucols = $au[0] -split '\|'
        Check "POLL_UPDATED actor = admin id" ($aucols[0] -eq $adminId) "actor=$($aucols[0])"
    }

    $optCount2 = (Q "SELECT COUNT(*) FROM poll_options WHERE poll_id=$pollId")[0]
    Check "options replaced on edit" ($optCount2 -eq '3') "got=$optCount2"
    $spring = Q "SELECT COUNT(*) FROM poll_options WHERE poll_id=$pollId AND option_text='Java (Spring)'"
    Check "edited option text persisted" ($spring[0] -eq '1') "got=$($spring[0])"
}

# ===============================================================
# TC-08 - activation, option lock, closure
# ===============================================================
Write-Host "`n=== TC-08: poll closure ===" -ForegroundColor Cyan
if ($pollId -ne '') {
    # --- activate ---
    $csrfAct = Get-Csrf $jarA '/admin/polls'
    $rAct = Post-Map $jarA '/admin/polls/status' @{ _csrf=$csrfAct; id=$pollId; action='activate' }
    Check "activate POST -> 302" (($rAct -split '\|')[0] -eq '302') "code=$(($rAct -split '\|')[0])"
    $colsA = (Q "SELECT status, opened_at, closed_at FROM polls WHERE id=$pollId")[0] -split '\|'
    Check "status = ACTIVE" ($colsA[0] -eq 'ACTIVE') "got=$($colsA[0])"
    Check "opened_at set on activate" ($colsA[1] -ne '<null>' -and $colsA[1] -ne '') "got=$($colsA[1])"
    $flashA = Get-Body $jarA '/admin/polls'
    Check "list shows activation flash" ($flashA -like '*Poll activated*') "no flash"
    $aa = Q "SELECT actor_admin_id FROM audit_logs WHERE action='POLL_ACTIVATED' AND entity_id=$pollId"
    Check "audit_logs has POLL_ACTIVATED" ($aa.Count -eq 1) "rows=$($aa.Count)"

    # --- options frozen while ACTIVE ---
    $editActive = Get-Body $jarA "/admin/polls/edit?id=$pollId"
    Check "options are readonly while ACTIVE" ($editActive -like '*name="option"*readonly*') "not locked"
    Check "lock explained to the admin" ($editActive -like '*Options are locked*') "no explanation"

    # --- close ---
    $csrfCl = Get-Csrf $jarA '/admin/polls'
    $rCl = Post-Map $jarA '/admin/polls/status' @{ _csrf=$csrfCl; id=$pollId; action='close' }
    Check "close POST -> 302" (($rCl -split '\|')[0] -eq '302') "code=$(($rCl -split '\|')[0])"
    $colsC = (Q "SELECT status, closed_at FROM polls WHERE id=$pollId")[0] -split '\|'
    Check "status = CLOSED (TC-08)" ($colsC[0] -eq 'CLOSED') "got=$($colsC[0])"
    Check "closed_at set (TC-08)" ($colsC[1] -ne '<null>' -and $colsC[1] -ne '') "got=$($colsC[1])"
    $flashC = Get-Body $jarA '/admin/polls'
    Check "list shows closure flash" ($flashC -like '*Poll closed*') "no flash"
    $acl = Q "SELECT actor_admin_id FROM audit_logs WHERE action='POLL_CLOSED' AND entity_id=$pollId"
    Check "audit_logs has POLL_CLOSED" ($acl.Count -eq 1) "rows=$($acl.Count)"

    # --- CLOSED is terminal: edit must be refused ---
    $titleBefore = (Q "SELECT title FROM polls WHERE id=$pollId")[0]
    $csrfE = Get-Csrf $jarA "/admin/polls/edit?id=$pollId"
    # Post-Pairs (not a hashtable): "option" appears twice, and a
    # PowerShell hashtable literal rejects duplicate keys.
    $rE = Post-Pairs $jarA '/admin/polls/edit' @(
        ,@('_csrf', $csrfE)
        ,@('id', $pollId)
        ,@('title', 'Sneaky edit after close')
        ,@('description', $desc1)
        ,@('option', 'A')
        ,@('option', 'B')
    )
    # A refused edit re-renders the form with an inline error (200), it
    # does NOT redirect - the admin should see WHY it failed on the page
    # they submitted. The flash+302 path is only for success.
    $codeE = ($rE -split '\|',3)[0]
    $bodyE = ($rE -split '\|',3)[2]
    Check "editing a CLOSED poll is refused" (
        $codeE -eq '200' -and $bodyE -like '*closed and can no longer be edited*'
    ) "code=$codeE hasError=$($bodyE -like '*can no longer be edited*')"
    $titleAfter = (Q "SELECT title FROM polls WHERE id=$pollId")[0]
    Check "closed poll title unchanged" ($titleAfter -eq $titleBefore) `
        "before=$titleBefore after=$titleAfter"

    # --- closed poll cannot be re-opened ---
    $csrfRe = Get-Csrf $jarA '/admin/polls'
    $rRe = Post-Map $jarA '/admin/polls/status' @{ _csrf=$csrfRe; id=$pollId; action='activate' }
    $flashRe = Get-Body $jarA '/admin/polls'
    Check "closed poll cannot be re-activated" ($flashRe -like '*cannot be re-opened*') "no refusal"
    $statusRe = (Q "SELECT status FROM polls WHERE id=$pollId")[0]
    Check "status still CLOSED" ($statusRe -eq 'CLOSED') "got=$statusRe"

    # --- status endpoint must not accept GET ---
    $mStatus = [string](curl.exe -s -o NUL -b $jarA -c $jarA -w '%{http_code}' `
        "$base/admin/polls/status?id=$pollId&action=close")
    Check "GET /admin/polls/status -> 400" ($mStatus -eq '400') "got=$mStatus"
}

# ===============================================================
# Authorization: normal user cannot reach admin poll pages
# ===============================================================
Write-Host "`n=== Authorization ===" -ForegroundColor Cyan
$stamp = Get-Random
$jarU = New-Jar 'user'
$csrfU = Get-Csrf $jarU '/register'
Post-Map $jarU '/register' @{
    _csrf=$csrfU; username="s7user$stamp"; email="s7$stamp@example.com"
    password='Passw0rd1'; confirm='Passw0rd1'
} | Out-Null
$jarU2 = New-Jar 'user2'
$csrfU2 = Get-Csrf $jarU2 '/login'
Post-Map $jarU2 '/login' @{ _csrf=$csrfU2; username="s7$stamp@example.com"; password='Passw0rd1'; next='/polls' } | Out-Null

foreach ($p in @('/admin/polls', '/admin/polls/new')) {
    $c = [string](curl.exe -s -o NUL -b $jarU2 -c $jarU2 -w '%{http_code}' "$base$p")
    Check "normal user GET $p -> 403" ($c -eq '403') "got=$c"
}
$anon = [string](curl.exe -s -o NUL -w '%{http_code}|%{redirect_url}' "$base/admin/polls")
Check "anonymous /admin/polls -> 302 admin login" ($anon.StartsWith('302')) "got=$anon"

# ===============================================================
Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
