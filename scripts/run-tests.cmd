@echo off
setlocal
set ROOT=%~dp0..
set OUT=%ROOT%\local-runtime\out
if not exist "%OUT%" mkdir "%OUT%"

set SRCLIST=%OUT%\sources.txt
dir /s /b "%ROOT%\local-runtime\src\*.java" > "%SRCLIST%"
dir /s /b "%ROOT%\local-runtime\test\*.java" >> "%SRCLIST%"

"C:\Program Files\Java\jdk-27\bin\javac.exe" -J-XX:-UsePerfData -encoding UTF-8 -d "%OUT%" @"%SRCLIST%"
if errorlevel 1 exit /b %errorlevel%

"C:\Program Files\Java\jdk-27\bin\java.exe" -XX:-UsePerfData -cp "%OUT%" com.apishield.local.LocalTestSuite
