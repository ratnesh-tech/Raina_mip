@echo off
REM ============================================================
REM  setup.bat  -  Project ki zaroori files download karta hai
REM  (JAR libraries + Apache Tomcat)
REM
REM  Kyunki hum Git me 15MB+ ke JARs commit NAHI karte, har nayi
REM  machine / naye clone par bas EK baar yeh chalana hai.
REM
REM  Usage:  scripts\setup.bat
REM ============================================================
setlocal
for %%i in ("%~dp0..") do set "PROJECT_ROOT=%%~fi"
set "LIB=%PROJECT_ROOT%\lib"
set "TOOLS=%PROJECT_ROOT%\tools"

if not exist "%LIB%"   mkdir "%LIB%"
if not exist "%TOOLS%" mkdir "%TOOLS%"

set "SERVLET_JAR=%LIB%\tomcat-servlet-api-10.1.63.jar"
set "SQLITE_JAR=%LIB%\sqlite-jdbc-3.55.0.0.jar"
set "TOMCAT_DIR=%TOOLS%\apache-tomcat-10.1.63"
set "TOMCAT_ZIP=%TOOLS%\apache-tomcat-10.1.63.zip"

if exist "%SERVLET_JAR%" if exist "%SQLITE_JAR%" if exist "%TOMCAT_DIR%\bin\catalina.bat" (
    echo [OK] Sab kuch pehle se maujood hai. Kuch download nahi hua.
    exit /b 0
)

echo ============================================================
echo  Downloading project dependencies - pehli baar lagbhag 27 MB
echo ============================================================

where curl >nul 2>nul
if errorlevel 1 (
    echo [ERROR] curl nahi mila. Windows 10/11 me built-in aata hai.
    exit /b 1
)

if not exist "%SERVLET_JAR%" (
    echo [1/3] servlet-api jar ...
    curl -L --fail -o "%SERVLET_JAR%" "https://repo1.maven.org/maven2/org/apache/tomcat/tomcat-servlet-api/10.1.63/tomcat-servlet-api-10.1.63.jar"
    if errorlevel 1 goto :fail
)

if not exist "%SQLITE_JAR%" (
    echo [2/3] sqlite-jdbc jar ...
    curl -L --fail -o "%SQLITE_JAR%" "https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/3.55.0.0/sqlite-jdbc-3.55.0.0.jar"
    if errorlevel 1 goto :fail
)

if not exist "%TOMCAT_DIR%\bin\catalina.bat" (
    echo [3/3] Apache Tomcat 10.1.63 ...
    if not exist "%TOMCAT_ZIP%" (
        curl -L --fail -o "%TOMCAT_ZIP%" "https://dlcdn.apache.org/tomcat/tomcat-10/v10.1.63/bin/apache-tomcat-10.1.63.zip"
        if errorlevel 1 goto :fail
    )
    echo       Extracting Tomcat - isme 1-2 minute lag sakte hain ...
    powershell -NoProfile -Command "Expand-Archive -Path '%TOMCAT_ZIP%' -DestinationPath '%TOOLS%' -Force"
    if errorlevel 1 goto :fail
)

echo.
echo ============================================================
echo  Setup complete!  Ab build karo:  scripts\build.bat
echo ============================================================
exit /b 0

:fail
echo.
echo [ERROR] Download failed. Internet connection check karo aur dobara try karo.
exit /b 1
