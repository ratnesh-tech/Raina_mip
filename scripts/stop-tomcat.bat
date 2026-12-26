@echo off
REM ============================================================
REM  stop-tomcat.bat  -  Apache Tomcat ko gracefully stop karta
REM  hai. Pehle "Server shutdown" signal bhejta hai.
REM ============================================================
setlocal

set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot"
REM %~dp0 = is batch file ka folder. ".." se ek upar = project root.
REM for-loop path ko normalize karta hai (taaki "scripts\.." logs me na aaye)
for %%i in ("%~dp0..") do set "PROJECT_ROOT=%%~fi"
set "CATALINA_HOME=%PROJECT_ROOT%\tools\apache-tomcat-10.1.63"

echo Stopping Tomcat ...
REM "call" zaroori hai — warna batch control transfer kar deta hai
REM aur aakhri "echo Done." kabhi print hi nahi hota.
call "%CATALINA_HOME%\bin\catalina.bat" stop
echo Done.
endlocal
