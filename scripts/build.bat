@echo off
REM ============================================================
REM  build.bat  —  Poori web app compile karke WAR banata hai
REM  aur Tomcat me deploy karta hai.
REM
REM  Steps:
REM    1. Har .java file compile karo  -> build\classes\
REM    2. webapp files copy karo        -> build\war\
REM    3. WEB-INF\classes + WEB-INF\lib lagao
REM    4. ZIP ko .war banao
REM    5. WAR ko Tomcat\webapps\ me copy karo (auto-deploy)
REM
REM  Usage:  scripts\build.bat
REM ============================================================
setlocal
set "PROJECT_ROOT=%~dp0.."
cd /d "%PROJECT_ROOT%"

set "SERVLET_JAR=lib\tomcat-servlet-api-10.1.63.jar"
set "SQLITE_JAR=lib\sqlite-jdbc-3.55.0.0.jar"
set "WAR_NAME=secure-polling"
set "CATALINA_HOME=%PROJECT_ROOT%\tools\apache-tomcat-10.1.63"

if not exist "%SERVLET_JAR%" goto :needSetup
if not exist "%SQLITE_JAR%" goto :needSetup
if not exist "%CATALINA_HOME%\bin\catalina.bat" goto :needSetup

echo ============================================================
echo  [1/5] Cleaning old build output ...
echo ============================================================
if exist build rmdir /s /q build
mkdir build\classes
mkdir build\war\WEB-INF\classes
mkdir build\war\WEB-INF\lib

echo ============================================================
echo  [2/5] Collecting Java source files ...
echo ============================================================
dir /s /b src\main\java\*.java > build\sources.txt 2>nul
REM Default 0 - agar file hi nahi bani to matlab koi source nahi
set "SRC_SIZE=0"
for %%F in (build\sources.txt) do set "SRC_SIZE=%%~zF"
if "%SRC_SIZE%"=="0" (
    echo        [SKIP] Abhi koi .java file nahi hai - Stage 4 me add hongi.
    echo.
    echo ============================================================
    echo  SETUP VERIFIED - environment is ready.
    echo  No Java sources to compile yet.
    echo ============================================================
    exit /b 0
)
REM File count nikalne ka safe tareeqa.
REM PEHLE galat tha:  for /f ... ('type f ^| find /c /v ""')  -> cmd.exe
REM CRLF/crash (0xC0000409) deta tha kyunki andar ke quotes parse bigad dete hain.
set /a SRC_COUNT=0
for /f "delims=" %%L in (build\sources.txt) do set /a SRC_COUNT+=1
echo        Found %SRC_COUNT% .java files

echo ============================================================
echo  [3/5] Compiling with javac ...
echo ============================================================
javac -encoding UTF-8 -Xlint:all ^
      -cp "%SERVLET_JAR%;%SQLITE_JAR%" ^
      -d build\classes ^
      @build\sources.txt
if errorlevel 1 (
    echo.
    echo [BUILD FAILED] Upar wali error dekho aur fix karo.
    exit /b 1
)
echo        Compilation OK.

echo ============================================================
echo  [4/5] Packaging WAR ...
echo ============================================================
xcopy /s /e /q /y src\main\webapp\* build\war\ >nul
copy /y "%SQLITE_JAR%" build\war\WEB-INF\lib\ >nul
xcopy /s /e /q /y build\classes\* build\war\WEB-INF\classes\ >nul

REM .gitkeep markers sirf Git ke liye hain - WAR me nahi jaane chahiye.
REM (Tomcat inhe extract karte waqt error deta tha.)
del /s /q build\war\.gitkeep >nul 2>&1

REM ------------------------------------------------------------
REM  WAR banane ke liye JDK ka "jar" tool use karte hain,
REM  PowerShell ke Compress-Archive ki BAJAYE.
REM
REM  KYUN? Compress-Archive ZIP entries me Windows-style
REM  BACKSLASH lagata hai ("css\.gitkeep"). ZIP standard
REM  FORWARD SLASH maangta hai ("css/.gitkeep"). Tomcat ko
REM  backslash wali entry samajh nahi aati aur deployment
REM  FileNotFoundException se fail ho jaati thi.
REM  "jar" tool hamesha forward slash use karta hai.
REM ------------------------------------------------------------
jar --create --file "build\%WAR_NAME%.war" -C build\war .
if errorlevel 1 (
    echo [BUILD FAILED] WAR packaging failed.
    exit /b 1
)

echo ============================================================
echo  [5/5] Deploying to Tomcat ...
echo ============================================================
if not exist "%CATALINA_HOME%\webapps" mkdir "%CATALINA_HOME%\webapps"
REM Purana exploded folder hatao taaki Tomcat naya WAR extract kare
if exist "%CATALINA_HOME%\webapps\%WAR_NAME%" rmdir /s /q "%CATALINA_HOME%\webapps\%WAR_NAME%"
if exist "%CATALINA_HOME%\webapps\%WAR_NAME%.war" del /f /q "%CATALINA_HOME%\webapps\%WAR_NAME%.war"
copy /y "build\%WAR_NAME%.war" "%CATALINA_HOME%\webapps\" >nul

for %%F in ("build\%WAR_NAME%.war") do set "WAR_SIZE=%%~zF"
echo.
echo ============================================================
echo  BUILD SUCCESSFUL
echo  WAR      : build\%WAR_NAME%.war  (%WAR_SIZE% bytes)
echo  Deployed : %CATALINA_HOME%\webapps\%WAR_NAME%.war
echo  URL      : http://localhost:8080/%WAR_NAME%/
echo.
echo  Agar Tomcat chal raha hai to browser me URL kholo.
echo  Agar nahi chal raha:  scripts\start-tomcat.bat
echo ============================================================
exit /b 0

:needSetup
echo [ERROR] Dependencies missing. Pehle yeh chalao:
echo         scripts\setup.bat
exit /b 1
