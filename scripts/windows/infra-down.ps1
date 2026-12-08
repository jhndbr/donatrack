# ==============================================================================
# scripts/windows/infra-down.ps1
# Detiene los contenedores de infraestructura Docker en Windows
# ==============================================================================
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\common.ps1"
$RootDir = Get-DonaTrackRoot $PSScriptRoot
Set-Location $RootDir

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Deteniendo Infraestructura Docker..." -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

docker compose -f docker/docker-compose.yml --profile full down @args
if ($LASTEXITCODE -ne 0) {
    Write-Host "Error deteniendo contenedores Docker (código $LASTEXITCODE)." -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host "`nContenedores detenidos correctamente." -ForegroundColor Green
Write-Host "==========================================================" -ForegroundColor Cyan
