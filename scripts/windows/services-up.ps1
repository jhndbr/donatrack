# ==============================================================================
# scripts/windows/services-up.ps1
# Inicia todos los microservicios de DonaTrack en background y monitorea su inicio
# ==============================================================================
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\common.ps1"
$RootDir = Get-DonaTrackRoot $PSScriptRoot
Set-Location $RootDir

if (Import-DotEnv $RootDir) {
    Write-Host "Cargando variables de entorno desde .env..." -ForegroundColor Gray
}

if (-not (Test-Path "logs")) {
    New-Item -ItemType Directory -Path "logs" | Out-Null
}

$PidFile = Join-Path $RootDir ".services.pid"

if (Test-Path $PidFile) {
    Write-Host "Ya existen microservicios iniciados (registrados en .services.pid)." -ForegroundColor Yellow
    Write-Host "Ejecute .\scripts\windows\services-down.ps1 primero si desea reiniciarlos." -ForegroundColor Yellow
    exit 1
}

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " Iniciando Microservicios DonaTrack en Windows" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

$services = @(
    @{ Name = "donaciones-service";     Port = 8082; Jar = "donaciones-service\target\donaciones-service-1.0.0-SNAPSHOT.jar" },
    @{ Name = "logistica-service";      Port = 8083; Jar = "logistica-service\target\logistica-service-1.0.0-SNAPSHOT.jar" },
    @{ Name = "incentivos-service";     Port = 8084; Jar = "incentivos-service\target\incentivos-service-1.0.0-SNAPSHOT.jar" },
    @{ Name = "notificaciones-service"; Port = 8085; Jar = "notificaciones-service\target\notificaciones-service-1.0.0-SNAPSHOT.jar" },
    @{ Name = "api-gateway";            Port = 8080; Jar = "api-gateway\target\api-gateway-1.0.0-SNAPSHOT.jar" },
    @{ Name = "frontend-service";       Port = 8086; Jar = "frontend-service\target\frontend-service-1.0.0-SNAPSHOT.jar" }
)

# 0. Verificar existencia de JARs compilados
$faltanJars = $false
foreach ($svc in $services) {
    if (-not (Test-Path $svc.Jar)) {
        Write-Host "Falta compilar: $($svc.Jar)" -ForegroundColor Yellow
        $faltanJars = $true
    }
}

if ($faltanJars) {
    Write-Host "`nCompilando microservicios con .\mvnw.cmd package -DskipTests..." -ForegroundColor Yellow
    & .\mvnw.cmd package -DskipTests
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Error compilando microservicios (código $LASTEXITCODE)." -ForegroundColor Red
        exit $LASTEXITCODE
    }
}

$javaOpts = "-Xms64m -Xmx256m"

foreach ($svc in $services) {
    Write-Host " -> Levantando $($svc.Name) en puerto $($svc.Port)..." -ForegroundColor Cyan
    $outLog = Join-Path $RootDir "logs\$($svc.Name).log"
    $errLog = Join-Path $RootDir "logs\$($svc.Name).err.log"

    # En Windows PowerShell, StandardOutput y StandardError NO pueden apuntar al mismo archivo
    $proc = Start-Process -FilePath "java" `
        -ArgumentList "$javaOpts -jar $($svc.Jar)" `
        -WorkingDirectory $RootDir `
        -RedirectStandardOutput $outLog `
        -RedirectStandardError $errLog `
        -WindowStyle Hidden `
        -PassThru

    "$($proc.Id) $($svc.Name)" | Out-File -FilePath $PidFile -Append -Encoding ascii
}

Write-Host "`nEsperando que los 6 microservicios completen su arranque..." -ForegroundColor Yellow
$ready = $false
for ($i = 1; $i -le 90; $i++) {
    if ((Test-HttpOk "http://localhost:8080/actuator/health" 2) -and
        (Test-HttpOk "http://localhost:8082/api/v1/donaciones/saludo" 2) -and
        (Test-HttpOk "http://localhost:8083/actuator/health" 2) -and
        (Test-HttpOk "http://localhost:8084/api/v1/incentivos/rankings/mensual" 2) -and
        (Test-HttpOk "http://localhost:8085/api/v1/notificaciones/estadisticas" 2) -and
        (Test-HttpOk "http://localhost:8086/" 2)) {
        $ready = $true
        break
    }
    Start-Sleep -Seconds 1
    Write-Host "." -NoNewline
}
Write-Host ""

if ($ready) {
    Write-Host "¡Todos los microservicios respondieron exitosamente!" -ForegroundColor Green
} else {
    Write-Host "Aviso: Algunos servicios aún están inicializando o tardando más de lo esperado. Verifique logs\." -ForegroundColor Yellow
}

Write-Host "`n==========================================================" -ForegroundColor Cyan
Write-Host " Enlaces de Acceso y Portales de DonaTrack:" -ForegroundColor Green
Write-Host " - Portal Web Principal:  http://localhost:8086"
Write-Host "   * Cuentas Demo Disponibles:"
Write-Host "     - Donante Particular: juan.donante@example.com / donante123"
Write-Host "     - Empresa Donante:    rse@molinos.com.ar / empresa123"
Write-Host "     - Entidad / Comedor:  esperanza@comedor.org / comedor123"
Write-Host "     - Administrador:      admin / admin123"
Write-Host "     - Chofer Flota:       chofer / chofer123"
Write-Host " - API Gateway:           http://localhost:8080"
Write-Host " - Donaciones Service:    http://localhost:8082"
Write-Host " - GraphQL / GraphiQL:    http://localhost:8082/graphiql"
Write-Host " - Logística Service:     http://localhost:8083"
Write-Host " - Incentivos Service:    http://localhost:8084"
Write-Host " - Notificaciones:        http://localhost:8085"
Write-Host " - Mailpit (Buzón Correo):http://localhost:8025"
Write-Host " - RabbitMQ UI:           http://localhost:15672 (donatrack/donatrack_password)"
Write-Host " - Keycloak Admin:        http://localhost:8081 (admin/admin)"
Write-Host ""
Write-Host "Logs disponibles en la carpeta logs\ (.log y .err.log)" -ForegroundColor Gray
Write-Host "Para verificar el estado completo ejecute: .\scripts\windows\test-e2e.ps1" -ForegroundColor Yellow
Write-Host "Para detener todos los servicios ejecute:   .\scripts\windows\services-down.ps1" -ForegroundColor Yellow
Write-Host "==========================================================" -ForegroundColor Cyan
