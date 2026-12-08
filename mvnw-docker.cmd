@echo off
REM ==============================================================================
REM mvnw-docker.cmd — Wrapper CMD para compilar DonaTrack en contenedor Docker JDK 21
REM ==============================================================================
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0mvnw-docker.ps1" %*
exit /b %ERRORLEVEL%
