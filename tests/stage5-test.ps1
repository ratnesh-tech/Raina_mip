# Stage 5 acceptance test (v2) - uses curl.exe for exact status codes.
# Covers TC-01, TC-02, TC-03, TC-04, TC-16, TC-17, TC-18, TC-19.
$ErrorActionPreference = 'SilentlyContinue'
$base = 'http://localhost:8080/secure-polling'
$ck   = Join-Path $env:TEMP 'stage5-cookies.txt'
Remove-Item $ck -Force -ErrorAction SilentlyContinue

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
# Returns "STATUS|REDIRECT_URL|BODY"  (body goes to a temp file so that
# the -w output is never mixed with HTML that may itself contain "|")
function Invoke-Post($jar, $path, $fields) {
    $tmp = Join-Path $env:TEMP ("body-" + [guid]::NewGuid().ToString('N') + '.html')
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

$stamp = Get-Random
$un    = "user$stamp"
$email = "user$stamp@example.com"
$pw    = 'Passw0rd1'

Write-Host "`n=== TC-01 valid registration ===" -ForegroundColor Cyan
$jar = "$env:TEMP\tc01.txt"; Remove-Item $jar -Force -EA SilentlyContinue
$csrf = Get-Csrf $jar '/register'
Check "form renders with CSRF token" ($csrf -ne $null) "no token"
$r = Invoke-Post $jar '/register' @{ _csrf=$csrf; username=$un; email=$email; password=$pw; confirm=$pw }
$code = ($r -split '\|')[0]; $loc = ($r -split '\|')[1]
Check "302 -> /login?registered=1" ($code -eq '302' -and $loc -like '*registered=1*') "code=$code loc=$loc"

Write-Host "`n=== TC-02 duplicate registration ===" -ForegroundColor Cyan
$jar2 = "$env:TEMP\tc02.txt"; Remove-Item $jar2 -Force -EA SilentlyContinue
$csrf2 = Get-Csrf $jar2 '/register'
$r2 = Invoke-Post $jar2 '/register' @{ _csrf=$csrf2; username="dup$stamp"; email=$email; password=$pw; confirm=$pw }
$body2 = ($r2 -split '\|',3)[2]
Check "duplicate email re-renders form with error" (($r2 -split '\|')[0] -eq '200' -and $body2 -match 'already registered') "code=$(($r2 -split '\|')[0]) body=$($body2.Substring(0,[Math]::Min(100,$body2.Length)))"

Write-Host "`n=== TC-18 CSRF missing ===" -ForegroundColor Cyan
$jar3 = "$env:TEMP\tc18.txt"; Remove-Item $jar3 -Force -EA SilentlyContinue
$r3 = Invoke-Post $jar3 '/register' @{ username="no$stamp"; email="no$stamp@x.com"; password=$pw; confirm=$pw }
Check "POST without _csrf -> 400" (($r3 -split '\|')[0] -eq '400') "code=$(($r3 -split '\|')[0])"

Write-Host "`n=== TC-04 invalid login ===" -ForegroundColor Cyan
$jar4 = "$env:TEMP\tc04.txt"; Remove-Item $jar4 -Force -EA SilentlyContinue
$csrf4 = Get-Csrf $jar4 '/login'
$r4 = Invoke-Post $jar4 '/login' @{ _csrf=$csrf4; username=$email; password='WrongPass99' }
$body4 = ($r4 -split '\|',3)[2]
Check "wrong password -> 200 with 'Invalid credentials'" ((($r4 -split '\|')[0] -eq '200') -and $body4 -match 'Invalid credentials') "code=$(($r4 -split '\|')[0])"

Write-Host "`n=== TC-19 SQL injection ===" -ForegroundColor Cyan
$jar5 = "$env:TEMP\tc19.txt"; Remove-Item $jar5 -Force -EA SilentlyContinue
$csrf5 = Get-Csrf $jar5 '/login'
$r5 = Invoke-Post $jar5 '/login' @{ _csrf=$csrf5; username="x' OR '1'='1"; password='anything1' }
$body5 = ($r5 -split '\|',3)[2]
Check "SQLi rejected, no SQLException leaked" (($body5 -match 'Invalid credentials') -and ($body5 -notmatch 'SQLException|sqlite')) "leak/wrong"

Write-Host "`n=== TC-03 valid login ===" -ForegroundColor Cyan
$jar6 = "$env:TEMP\tc03.txt"; Remove-Item $jar6 -Force -EA SilentlyContinue
$csrf6 = Get-Csrf $jar6 '/login'
$r6 = Invoke-Post $jar6 '/login' @{ _csrf=$csrf6; username=$email; password=$pw; next='/polls' }
$code6 = ($r6 -split '\|')[0]; $loc6 = ($r6 -split '\|')[1]
Check "login -> 302 /polls" ($code6 -eq '302' -and $loc6 -like '*/polls*') "code=$code6 loc=$loc6"

Write-Host "`n=== TC-16 AuthFilter ===" -ForegroundColor Cyan
# anonymous
$jarA = "$env:TEMP\tc16a.txt"; Remove-Item $jarA -Force -EA SilentlyContinue
$stA = curl.exe -s -o NUL -b $jarA -c $jarA -w '%{http_code}|%{redirect_url}' "$base/polls"
$stA = [string]$stA
Check "anonymous /polls -> 302 to login" ($stA.StartsWith('302') -and $stA -like '*login*') "got=$stA"
# logged in (jar6)
$stB = curl.exe -s -o NUL -b $jar6 -c $jar6 -w '%{http_code}|%{redirect_url}' "$base/polls"
$stB = [string]$stB
Check "logged-in /polls NOT redirected to login" (-not $stB.StartsWith('302')) "got=$stB (404=OK: filter passed, no servlet yet)"

Write-Host "`n=== TC-17 logout ===" -ForegroundColor Cyan
# The CSRF token comes from /polls, which renders the logout form.
$csrfL = Get-Csrf $jar6 '/polls'
$rL = Invoke-Post $jar6 '/logout' @{ _csrf=$csrfL }
$codeL = ($rL -split '\|')[0]
Check "logout POST -> 302 home" ($codeL -eq '302') "code=$codeL"
$stC = curl.exe -s -o NUL -b $jar6 -c $jar6 -w '%{http_code}|%{redirect_url}' "$base/polls"
$stC = [string]$stC
Check "after logout /polls -> 302 login again" ($stC.StartsWith('302')) "got=$stC"

Write-Host "`n================================" -ForegroundColor Cyan
Write-Host "PASSED: $script:pass   FAILED: $script:fail" -ForegroundColor ($(if ($script:fail -eq 0) {'Green'} else {'Red'}))
Write-Host "================================`n"
if ($script:fail -gt 0) { exit 1 } else { exit 0 }
