# ==============================================================================
# scripts/windows/build.ps1
# Compila e instala todos los micromódulos de DonaTrack en Windows
# ==============================================================================
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\common.ps1"
$RootDir = Get-DonaTrackRoot $PSScriptRoot
Set-Location $RootDir

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Compilando e Instalando Microservicios DonaTrack" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

& .\mvnw.cmd clean install @args
if ($LASTEXITCODE -ne 0) {
    Write-Host "Error durante la compilación Maven (código $LASTEXITCODE)." -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host "`nCompilación exitosa. JARs generados y listos para ejecutar:" -ForegroundColor Green
Get-ChildItem -Path "$RootDir\*\target\*.jar" -ErrorAction SilentlyContinue | ForEach-Object {
    $mb = [math]::Round($_.Length / 1MB, 2)
    Write-Host ("  - {0} ({1} MB)" -f $_.Name, $mb)
}
Write-Host "==========================================================" -ForegroundColor Cyan
