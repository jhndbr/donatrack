# ==============================================================================
# scripts/windows/docker-all.ps1
# Construye todas las imágenes Docker de los microservicios y levanta el stack
# completo en contenedores (Profile: full) en Windows.
# ==============================================================================
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\common.ps1"
$RootDir = Get-DonaTrackRoot $PSScriptRoot
Set-Location $RootDir

$null = Import-DotEnv $RootDir

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Despliegue Integral Contenedorizado - DonaTrack" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

Write-Host "1. Verificando compilación de artefactos JAR..." -ForegroundColor Yellow
& .\mvnw.cmd clean package -DskipTests
if ($LASTEXITCODE -ne 0) {
    Write-Host "Error compilando artefactos JAR (código $LASTEXITCODE)." -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host "`n2. Construyendo imágenes Docker de los microservicios..." -ForegroundColor Yellow
$images = @(
    @{ Tag = "donatrack/donaciones-service:latest";     Dir = "donaciones-service/" },
    @{ Tag = "donatrack/logistica-service:latest";      Dir = "logistica-service/" },
    @{ Tag = "donatrack/incentivos-service:latest";     Dir = "incentivos-service/" },
    @{ Tag = "donatrack/notificaciones-service:latest"; Dir = "notificaciones-service/" },
    @{ Tag = "donatrack/api-gateway:latest";            Dir = "api-gateway/" },
    @{ Tag = "donatrack/frontend-service:latest";       Dir = "frontend-service/" }
)
foreach ($img in $images) {
    docker build -t $img.Tag $img.Dir
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Error construyendo imagen $($img.Tag) (código $LASTEXITCODE)." -ForegroundColor Red
        exit $LASTEXITCODE
    }
}

Write-Host "`n3. Iniciando ecosistema completo con Docker Compose (Profile: full)..." -ForegroundColor Yellow
docker compose -f docker/docker-compose.yml --profile full up -d --build
if ($LASTEXITCODE -ne 0) {
    Write-Host "Error levantando Docker Compose (código $LASTEXITCODE)." -ForegroundColor Red
    exit $LASTEXITCODE
}

Write-Host "`nEsperando inicialización de bases de datos y servicios..." -ForegroundColor Yellow
Start-Sleep -Seconds 4

$null = Invoke-PostgresInitScripts $RootDir
Invoke-N8nProvisionWorkflow

if (-not [string]::IsNullOrWhiteSpace($env:GOOGLE_CLIENT_ID) -and -not [string]::IsNullOrWhiteSpace($env:GOOGLE_CLIENT_SECRET)) {
    $kcScript = Join-Path $PSScriptRoot "configure-keycloak-google.ps1"
    if (Test-Path $kcScript) {
        try { & $kcScript } catch {}
    }
}

Write-Host ""
docker compose -f docker/docker-compose.yml --profile full ps

Write-Host "`n==========================================================" -ForegroundColor Cyan
Write-Host " Stack Completo DonaTrack Operativo en Docker:" -ForegroundColor Green
Write-Host " - Portal Web:            http://localhost:8086"
Write-Host " - API Gateway:           http://localhost:8080"
Write-Host " - Prometheus:            http://localhost:9090/targets  |  http://localhost:9090/graph?g0.expr=up&g0.tab=1"
Write-Host " - Grafana:               http://localhost:3000 (admin/admin)"
Write-Host " - n8n Webhooks:          http://localhost:5678 (Workflow CU-55 activo en /webhook/insignias)"
Write-Host " - RabbitMQ UI:           http://localhost:15672 (donatrack/donatrack_password)"
Write-Host " - Mailpit Web:           http://localhost:8025"
Write-Host " - Keycloak Admin:        http://localhost:8081 (admin/admin)"
Write-Host ""
Write-Host "Para detener el stack ejecute: .\scripts\windows\infra-down.ps1" -ForegroundColor Yellow
Write-Host "==========================================================" -ForegroundColor Cyan
