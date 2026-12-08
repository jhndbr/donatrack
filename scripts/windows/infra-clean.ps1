# ==============================================================================
# scripts/windows/infra-clean.ps1
# Detiene contenedores Docker y elimina volúmenes para reiniciar bases de datos
# ==============================================================================
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\common.ps1"
$RootDir = Get-DonaTrackRoot $PSScriptRoot
Set-Location $RootDir

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Limpiando Infraestructura y Volúmenes de Datos..." -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

docker compose -f docker/docker-compose.yml --profile full down -v @args
if ($LASTEXITCODE -ne 0) {
    Write-Host "Error limpiando contenedores y volúmenes (código $LASTEXITCODE)." -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host "`nInfraestructura y volúmenes persistentes eliminados." -ForegroundColor Green
Write-Host "==========================================================" -ForegroundColor Cyan
