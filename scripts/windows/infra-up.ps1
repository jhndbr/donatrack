# ==============================================================================
# scripts/windows/infra-up.ps1
# Levanta la infraestructura de soporte de DonaTrack en Windows
# Soporta perfiles: .\scripts\windows\infra-up.ps1 --profile observability | full
# ==============================================================================
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\common.ps1"
$RootDir = Get-DonaTrackRoot $PSScriptRoot
Set-Location $RootDir

$null = Import-DotEnv $RootDir

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Levantar Infraestructura Docker - DonaTrack" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

# Permite pasar --profile <perfil> antes de "up -d" y cualquier otro flag después
$composeGlobalArgs = @()
$composeUpArgs = @()
$i = 0
while ($i -lt $args.Count) {
    $current = "$($args[$i])"
    if ($current -eq "--profile" -and ($i + 1) -lt $args.Count) {
        $composeGlobalArgs += "--profile"
        $composeGlobalArgs += "$($args[$i + 1])"
        $i += 2
    } elseif ($current -like "--profile=*") {
        $composeGlobalArgs += $current
        $i += 1
    } else {
        $composeUpArgs += $current
        $i += 1
    }
}

$composeCmdArgs = @("compose", "-f", "docker/docker-compose.yml") + $composeGlobalArgs + @("up", "-d") + $composeUpArgs
& docker @composeCmdArgs
if ($LASTEXITCODE -ne 0) {
    Write-Host "Error levantando Docker Compose (código $LASTEXITCODE)." -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host "`nEsperando que los servicios alcancen estado saludable..." -ForegroundColor Yellow
Start-Sleep -Seconds 3

$null = Invoke-PostgresInitScripts $RootDir

Write-Host ""
docker compose -f docker/docker-compose.yml ps

Write-Host "`nInfraestructura iniciada correctamente:" -ForegroundColor Cyan
Write-Host " - PostgreSQL:     localhost:5432 (donaciones_db, incentivos_db, notificaciones_db, keycloak_db)"
Write-Host " - MongoDB:        localhost:27017 (logistica_db)"
Write-Host " - RabbitMQ:       localhost:5672 (AMQP) | UI: http://localhost:15672 (donatrack/donatrack_password)"
Write-Host " - Mailpit Web:    http://localhost:8025 (SMTP :1025)"
Write-Host " - Keycloak Admin: http://localhost:8081 (admin/admin)"

if (-not [string]::IsNullOrWhiteSpace($env:GOOGLE_CLIENT_ID) -and -not [string]::IsNullOrWhiteSpace($env:GOOGLE_CLIENT_SECRET)) {
    $kcScript = Join-Path $PSScriptRoot "configure-keycloak-google.ps1"
    if (Test-Path $kcScript) {
        try { & $kcScript } catch {}
    }
}

if (Test-DockerContainerRunning "donatrack-prometheus") {
    Write-Host " - Prometheus:     http://localhost:9090/targets  |  Gráfica rápida: http://localhost:9090/graph?g0.expr=up&g0.tab=1"
}
if (Test-DockerContainerRunning "donatrack-grafana") {
    Write-Host " - Grafana:        http://localhost:3000 (admin/admin -> Dashboard 'DonaTrack — Observabilidad de Microservicios')"
}
Invoke-N8nProvisionWorkflow

Write-Host ""
Write-Host "Tip: Para levantar con Observabilidad y Automatización completas:" -ForegroundColor Gray
Write-Host "     .\scripts\windows\infra-up.ps1 --profile observability" -ForegroundColor Gray
Write-Host "Tip: Para levantar todo el ecosistema (microservicios en contenedores):" -ForegroundColor Gray
Write-Host "     .\scripts\windows\infra-up.ps1 --profile full" -ForegroundColor Gray
Write-Host "==========================================================" -ForegroundColor Cyan
