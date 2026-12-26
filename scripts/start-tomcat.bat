@echo off
REM ============================================================
REM  start-tomcat.bat  -  Apache Tomcat ko background me start
REM  karta hai. Isko double-click karo ya terminal me chalao.
REM  URL: http://localhost:8080
REM ============================================================
setlocal

set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot"
REM %~dp0 = is batch file ka folder. ".." se ek upar = project root.
REM for-loop path ko normalize karta hai (taaki "scripts\.." logs me na aaye)
for %%i in ("%~dp0..") do set "PROJECT_ROOT=%%~fi"
set "CATALINA_HOME=%PROJECT_ROOT%\tools\apache-tomcat-10.1.63"

if not exist "%JAVA_HOME%\bin\java.exe" (
    echo [ERROR] JAVA_HOME not found: %JAVA_HOME%
    exit /b 1
)
if not exist "%CATALINA_HOME%\bin\catalina.bat" (
    echo [ERROR] Tomcat not found at: %CATALINA_HOME%
    exit /b 1
)

echo Starting Tomcat at http://localhost:8080 ...
REM catalina.bat "start" khud ko nayi window/process me detach kar deta hai,
REM isliye yahan alag "start" command ki zaroorat nahi.
call "%CATALINA_HOME%\bin\catalina.bat" start
echo Done. Open http://localhost:8080 in your browser.
endlocal
