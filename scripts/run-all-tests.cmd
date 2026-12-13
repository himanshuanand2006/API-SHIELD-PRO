@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0run-all-tests.ps1" %*
exit /b %errorlevel%
