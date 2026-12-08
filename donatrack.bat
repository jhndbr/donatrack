@echo off
REM ==============================================================================
REM donatrack.bat — Lanzador Windows para la consola interactiva DonaTrack
REM Ejecuta donatrack.ps1 con ExecutionPolicy Bypass para evitar bloqueos en Windows.
REM Uso: donatrack.bat [status|up|docker|seed|build|test|e2e|down|clean|urls|help]
REM ==============================================================================
chcp 65001 >nul 2>&1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0donatrack.ps1" %*
exit /b %ERRORLEVEL%
