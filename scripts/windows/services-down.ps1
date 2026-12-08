# ==============================================================================
# scripts/windows/services-down.ps1
# Detiene todos los microservicios de DonaTrack en ejecución en Windows
# ==============================================================================
$ErrorActionPreference = "SilentlyContinue"

. "$PSScriptRoot\common.ps1"
$RootDir = Get-DonaTrackRoot $PSScriptRoot
Set-Location $RootDir

$PidFile = Join-Path $RootDir ".services.pid"

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Deteniendo Microservicios DonaTrack..." -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

if (Test-Path $PidFile) {
    $lines = Get-Content $PidFile
    foreach ($line in $lines) {
        if ($line -match '^(\d+)\s+(.+)$') {
            $pidToKill = [int]$matches[1]
            $svcName = $matches[2]
            $proc = Get-Process -Id $pidToKill -ErrorAction SilentlyContinue
            if ($null -ne $proc) {
                Write-Host " - Deteniendo $svcName (PID $pidToKill)..." -ForegroundColor Yellow
                Stop-Process -Id $pidToKill -Force -ErrorAction SilentlyContinue
            }
        }
    }
    Remove-Item -Path $PidFile -Force -ErrorAction SilentlyContinue
}

# Detener cualquier proceso java residual con los jars de DonaTrack
$pattern = "(donaciones-service|logistica-service|incentivos-service|notificaciones-service|api-gateway|frontend-service).*\.jar"
Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" | Where-Object {
    $_.CommandLine -match $pattern
} | ForEach-Object {
    Write-Host " - Terminando proceso java residual (PID $($_.ProcessId))..." -ForegroundColor Yellow
    Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue
}

# Esperar brevemente a que liberen los puertos
for ($i = 1; $i -le 10; $i++) {
    $remaining = Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" | Where-Object { $_.CommandLine -match $pattern }
    if (-not $remaining) { break }
    Start-Sleep -Milliseconds 500
}

Write-Host "`nTodos los microservicios han sido detenidos correctamente." -ForegroundColor Green
Write-Host "==========================================================" -ForegroundColor Cyan
