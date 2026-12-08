# ==============================================================================
# donatrack.ps1 — Consola interactiva unificada para gestionar DonaTrack en Windows
# Ubicación: raíz del proyecto (.\donatrack.ps1 o .\donatrack.bat)
#
# Uso interactivo:
#   .\donatrack.ps1
#   .\donatrack.bat
#
# Uso directo por subcomando (opcional):
#   .\donatrack.ps1 status | up | docker | seed | down | clean | build | test | e2e | urls | help
# ==============================================================================

param(
    [Parameter(Position = 0)]
    [string]$Command = ""
)

$ErrorActionPreference = "Continue"

$RootDir = (Resolve-Path $PSScriptRoot).Path
Set-Location $RootDir

. "$RootDir\scripts\windows\common.ps1"

# ------------------------------------------------------------------------------
# Helpers de estado y UI
# ------------------------------------------------------------------------------
function Write-BadgeUpDown {
    param([bool]$IsUp)
    if ($IsUp) {
        Write-Host "● UP  " -ForegroundColor Green -NoNewline
    } else {
        Write-Host "○ DOWN" -ForegroundColor Red -NoNewline
    }
}

function Show-StatusPanel {
    $stPg   = Test-DockerContainerRunning "donatrack-postgres"
    $stMg   = Test-DockerContainerRunning "donatrack-mongo"
    $stRmq  = Test-DockerContainerRunning "donatrack-rabbitmq"
    $stKc   = Test-DockerContainerRunning "donatrack-keycloak"
    $stMp   = Test-DockerContainerRunning "donatrack-mailpit"
    $stProm = Test-DockerContainerRunning "donatrack-prometheus"
    $stGraf = Test-DockerContainerRunning "donatrack-grafana"
    $stN8n  = Test-DockerContainerRunning "donatrack-n8n"

    $stGw  = Test-HttpOk "http://localhost:8080/actuator/health"
    $stFe  = Test-HttpOk "http://localhost:8086/login"
    $stDon = (Test-HttpOk "http://localhost:8082/actuator/health") -or (Test-DockerContainerRunning "donatrack-donaciones-service")
    $stLog = (Test-HttpOk "http://localhost:8083/actuator/health") -or (Test-DockerContainerRunning "donatrack-logistica-service")
    $stInc = (Test-HttpOk "http://localhost:8084/actuator/health") -or (Test-DockerContainerRunning "donatrack-incentivos-service")
    $stNot = (Test-HttpOk "http://localhost:8085/actuator/health") -or (Test-DockerContainerRunning "donatrack-notificaciones-service")

    Write-Host "════════════════════════════════════════════════════════════════════" -ForegroundColor Cyan
    Write-Host "  DonaTrack — Gestor Interactivo de Proyecto (TP Anual DDSI 2026)   " -ForegroundColor Cyan
    Write-Host "════════════════════════════════════════════════════════════════════" -ForegroundColor Cyan

    Write-Host "  Infraestructura:  " -ForegroundColor White -NoNewline
    Write-Host "PG " -NoNewline; Write-BadgeUpDown $stPg
    Write-Host "  Mongo " -NoNewline; Write-BadgeUpDown $stMg
    Write-Host "  Rabbit " -NoNewline; Write-BadgeUpDown $stRmq
    Write-Host "  Keycloak " -NoNewline; Write-BadgeUpDown $stKc
    Write-Host "  Mailpit " -NoNewline; Write-BadgeUpDown $stMp
    Write-Host ""

    Write-Host "  Observabilidad:   " -ForegroundColor White -NoNewline
    Write-Host "Prometheus " -NoNewline; Write-BadgeUpDown $stProm
    Write-Host "  Grafana " -NoNewline; Write-BadgeUpDown $stGraf
    Write-Host "  n8n " -NoNewline; Write-BadgeUpDown $stN8n
    Write-Host ""

    Write-Host "  Microservicios:   " -ForegroundColor White -NoNewline
    Write-Host "GW " -NoNewline; Write-BadgeUpDown $stGw
    Write-Host "  Don " -NoNewline; Write-BadgeUpDown $stDon
    Write-Host "  Log " -NoNewline; Write-BadgeUpDown $stLog
    Write-Host "  Inc " -NoNewline; Write-BadgeUpDown $stInc
    Write-Host "  Notif " -NoNewline; Write-BadgeUpDown $stNot
    Write-Host "  Web " -NoNewline; Write-BadgeUpDown $stFe
    Write-Host ""

    Write-Host "────────────────────────────────────────────────────────────────────" -ForegroundColor DarkGray
}

function Wait-ForEnter {
    Write-Host ""
    $null = Read-Host "Presioná Enter para volver al menú..."
}

function Invoke-Step {
    param(
        [string]$Label,
        [scriptblock]$Action
    )
    Write-Host "`n▶ $Label" -ForegroundColor Blue
    $global:LASTEXITCODE = 0
    try {
        & $Action
        $rc = $LASTEXITCODE
        if ($null -eq $rc -or $rc -eq 0) {
            Write-Host "✔ Completado: $Label" -ForegroundColor Green
            return $true
        } else {
            Write-Host "✘ Error (código $rc) ejecutando: $Label" -ForegroundColor Red
            return $false
        }
    } catch {
        Write-Host "✘ Error ejecutando: $Label — $($_.Exception.Message)" -ForegroundColor Red
        return $false
    }
}

function Wait-ForGateway {
    Write-Host "Esperando a que API Gateway (:8080) y Portal Web (:8086) estén listos..." -ForegroundColor Yellow
    for ($i = 1; $i -le 90; $i++) {
        if ((Test-HttpOk "http://localhost:8080/actuator/health" 2) -and (Test-HttpOk "http://localhost:8086/login" 2)) {
            Write-Host "`n✔ Servicios listos." -ForegroundColor Green
            return $true
        }
        Write-Host "." -NoNewline
        Start-Sleep -Seconds 1
    }
    Write-Host "`n⚠ Tiempo de espera agotado; revisá logs o docker compose ps." -ForegroundColor Yellow
    return $false
}

# ------------------------------------------------------------------------------
# Acciones principales
# ------------------------------------------------------------------------------
function Show-Urls {
    Write-Host "`nURLs de Acceso del Ecosistema DonaTrack" -ForegroundColor Cyan
    Write-Host "  Portal Web (SSR):       http://localhost:8086"
    Write-Host "  API Gateway:            http://localhost:8080"
    Write-Host "  GraphiQL (GraphQL):     http://localhost:8082/graphiql  (o vía Gateway /graphql)"
    Write-Host "  Grafana Dashboards:     http://localhost:3000           (admin / admin)"
    Write-Host "  Prometheus Targets:     http://localhost:9090/targets   (o /graph?g0.expr=up&g0.tab=1)"
    Write-Host "  RabbitMQ Management:    http://localhost:15672          (donatrack / donatrack_password)"
    Write-Host "  Mailpit (Correos):      http://localhost:8025"
    Write-Host "  Keycloak (SSO/OIDC):    http://localhost:8081           (admin / admin)"
    Write-Host "  n8n (Automatización):   http://localhost:5678           (Webhook CU-55: /webhook/insignias)"
    Write-Host ""
    Write-Host "Cuentas Demo (Login en http://localhost:8086/login)" -ForegroundColor Cyan
    Write-Host "  • Administrador:        admin / admin123"
    Write-Host "  • Donante (Humana):     juan.donante@example.com / donante123"
    Write-Host "  • Donante (Seeder):     maria.fernandez@donatrack.org / donante123"
    Write-Host "  • Donante (Empresa):    rse@molinos.com.ar / empresa123"
    Write-Host "  • Entidad Beneficiaria: esperanza@comedor.org / comedor123"
    Write-Host "  • Chofer Flota:         chofer / chofer123"
}

function Invoke-HybridFullUp {
    $ok = Invoke-Step "Levantando Infraestructura + Observabilidad (Prometheus, Grafana, n8n)" {
        & "$RootDir\scripts\windows\infra-up.ps1" --profile observability
    }
    if (-not $ok) { return $false }

    if (Test-Path (Join-Path $RootDir ".services.pid")) {
        Write-Host "Deteniendo microservicios locales previos para reiniciar limpio..." -ForegroundColor Yellow
        & "$RootDir\scripts\windows\services-down.ps1"
    }

    $ok = Invoke-Step "Compilando microservicios (sin tests para arranque rápido)" {
        & "$RootDir\mvnw.cmd" package -DskipTests
    }
    if (-not $ok) { return $false }

    $ok = Invoke-Step "Iniciando los 6 microservicios locales" {
        & "$RootDir\scripts\windows\services-up.ps1"
    }
    if (-not $ok) { return $false }

    $ok = Invoke-Step "Ejecutando Seeder con productos e imágenes reales" {
        & "$RootDir\scripts\windows\seed-demo.ps1"
    }
    if (-not $ok) { return $false }

    Show-Urls
    return $true
}

function Invoke-DockerFullUp {
    Write-Host "Deteniendo posibles procesos Java locales para evitar conflicto de puertos..." -ForegroundColor Yellow
    & "$RootDir\scripts\windows\services-down.ps1" | Out-Null

    $ok = Invoke-Step "Compilando y levantando TODO el ecosistema en Docker (Profile: full)" {
        & "$RootDir\scripts\windows\docker-all.ps1"
    }
    if (-not $ok) { return $false }

    if (Wait-ForGateway) {
        $ok = Invoke-Step "Ejecutando Seeder con productos e imágenes reales" {
            & "$RootDir\scripts\windows\seed-demo.ps1"
        }
        if (-not $ok) { return $false }
    }

    Show-Urls
    return $true
}

function Invoke-CleanReset {
    Write-Host "`nATENCIÓN: Esto detendrá todos los servicios y ELIMINARÁ todos los datos de PostgreSQL y MongoDB." -ForegroundColor Red
    $confirm = Read-Host "¿Confirmás reinicio limpio desde cero? [s/N]"
    if ($confirm -notmatch '^[sSyY]$') {
        Write-Host "Operación cancelada."
        return $true
    }

    & "$RootDir\scripts\windows\services-down.ps1" | Out-Null
    $ok = Invoke-Step "Limpiando contenedores y volúmenes" {
        & "$RootDir\scripts\windows\infra-clean.ps1"
    }
    if (-not $ok) { return $false }

    Write-Host ""
    Write-Host "¿Cómo querés volver a levantar el sistema?"
    Write-Host "  1) Modo Híbrido + Observabilidad + Seeder (más rápido)"
    Write-Host "  2) Todo en Docker Full + Observabilidad + Seeder"
    Write-Host "  3) Dejar apagado y limpio"
    $mode = Read-Host "Elegí una opción [1-3]"
    switch ($mode) {
        "1" { return (Invoke-HybridFullUp) }
        "2" { return (Invoke-DockerFullUp) }
        default {
            Write-Host "Entorno limpio y detenido." -ForegroundColor Green
            return $true
        }
    }
}

function Invoke-RestartServices {
    $null = Invoke-Step "Deteniendo microservicios locales" {
        & "$RootDir\scripts\windows\services-down.ps1"
    }
    $recompile = Read-Host "¿Recompilar JARs antes de iniciar? [s/N]"
    if ($recompile -match '^[sSyY]$') {
        $ok = Invoke-Step "Compilando artefactos JAR" {
            & "$RootDir\mvnw.cmd" package -DskipTests
        }
        if (-not $ok) { return $false }
    }
    return (Invoke-Step "Iniciando microservicios locales" {
        & "$RootDir\scripts\windows\services-up.ps1"
    })
}

function Invoke-MavenTests {
    Write-Host ""
    Write-Host "  1) Todos los módulos (.\mvnw.cmd test)"
    Write-Host "  2) donaciones-service"
    Write-Host "  3) logistica-service"
    Write-Host "  4) incentivos-service"
    Write-Host "  5) notificaciones-service"
    Write-Host "  6) api-gateway"
    Write-Host "  7) frontend-service"
    $mod = Read-Host "Elegí qué tests ejecutar [1-7]"
    switch ($mod) {
        "1" { Invoke-Step "Tests completos del proyecto"       { & "$RootDir\mvnw.cmd" test } | Out-Null }
        "2" { Invoke-Step "Tests donaciones-service"           { & "$RootDir\mvnw.cmd" -pl donaciones-service test } | Out-Null }
        "3" { Invoke-Step "Tests logistica-service"            { & "$RootDir\mvnw.cmd" -pl logistica-service test } | Out-Null }
        "4" { Invoke-Step "Tests incentivos-service"           { & "$RootDir\mvnw.cmd" -pl incentivos-service test } | Out-Null }
        "5" { Invoke-Step "Tests notificaciones-service"       { & "$RootDir\mvnw.cmd" -pl notificaciones-service test } | Out-Null }
        "6" { Invoke-Step "Tests api-gateway"                  { & "$RootDir\mvnw.cmd" -pl api-gateway test } | Out-Null }
        "7" { Invoke-Step "Tests frontend-service"             { & "$RootDir\mvnw.cmd" -pl frontend-service test } | Out-Null }
        default { Write-Host "Opción cancelada." }
    }
}

function Show-Logs {
    Write-Host ""
    Write-Host "  Logs locales (carpeta logs\):"
    Write-Host "    1) frontend-service      4) incentivos-service"
    Write-Host "    2) donaciones-service    5) notificaciones-service"
    Write-Host "    3) logistica-service     6) api-gateway"
    Write-Host "  Logs Docker:"
    Write-Host "    7) Todos los contenedores Docker (compose logs -f)"
    Write-Host "    8) Prometheus / Grafana"
    $lg = Read-Host "Elegí log a seguir (Ctrl+C para volver al menú) [1-8]"

    $logMap = @{
        "1" = "logs\frontend-service.log"
        "2" = "logs\donaciones-service.log"
        "3" = "logs\logistica-service.log"
        "4" = "logs\incentivos-service.log"
        "5" = "logs\notificaciones-service.log"
        "6" = "logs\api-gateway.log"
    }

    try {
        if ($logMap.ContainsKey($lg)) {
            $logPath = Join-Path $RootDir $logMap[$lg]
            if (-not (Test-Path $logPath)) {
                Write-Host "No existe el archivo de log: $logPath" -ForegroundColor Yellow
                Wait-ForEnter
                return
            }
            Write-Host "Mostrando $logPath (Ctrl+C para salir)..." -ForegroundColor Cyan
            Get-Content -Path $logPath -Tail 80 -Wait
        } elseif ($lg -eq "7") {
            docker compose -f docker/docker-compose.yml --profile full logs -f --tail=50
        } elseif ($lg -eq "8") {
            docker compose -f docker/docker-compose.yml --profile observability logs -f --tail=50 prometheus grafana
        } else {
            Write-Host "Opción cancelada."
        }
    } catch {
        Write-Host "`nVolviendo al menú..." -ForegroundColor Yellow
    }
}

function Invoke-DownAll {
    $null = Invoke-Step "Deteniendo microservicios locales" {
        & "$RootDir\scripts\windows\services-down.ps1"
    }
    $null = Invoke-Step "Deteniendo infraestructura y contenedores Docker" {
        & "$RootDir\scripts\windows\infra-down.ps1"
    }
    return $true
}

function Invoke-InstallDependencies {
    $isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    $scriptPath = Join-Path $RootDir "scripts\windows\instalar-dependencias.ps1"
    if ($isAdmin) {
        Invoke-Step "Instalando dependencias de sistema (Windows)" {
            & $scriptPath
        } | Out-Null
    } else {
        Write-Host "Se requieren permisos de Administrador. Abriendo ventana elevada de PowerShell..." -ForegroundColor Yellow
        Start-Process -FilePath "powershell.exe" -Verb RunAs -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$scriptPath`"" -Wait
    }
}

function Show-Help {
    Write-Host @"
Uso: .\donatrack.ps1 [comando]   (o .\donatrack.bat [comando])

Sin argumentos abre el menú interactivo completo.

Comandos directos:
  status   Muestra el estado en vivo de infraestructura, observabilidad y microservicios
  up       Levanta Infra + Observabilidad (Docker) + Microservicios locales + Seeder
  docker   Compila y levanta TODO el ecosistema en Docker Full + Seeder
  seed     Ejecuta el seeder con datos y fotografías reales de productos
  build    Compila e instala todos los módulos Maven
  test     Ejecuta la suite de tests Maven completa
  e2e      Ejecuta las pruebas E2E en vivo (scripts\windows\test-e2e.ps1)
  down     Detiene microservicios locales y todos los contenedores Docker
  clean    Elimina contenedores y volúmenes (reinicio de bases de datos)
  urls     Muestra enlaces de acceso y credenciales demo
  help     Muestra esta ayuda
"@
}

# ------------------------------------------------------------------------------
# Modo directo (si se pasa argumento por CLI)
# ------------------------------------------------------------------------------
if (-not [string]::IsNullOrWhiteSpace($Command)) {
    $exitOk = $true
    switch ($Command.ToLower()) {
        "status" { Show-StatusPanel }
        "up"     { $exitOk = Invoke-HybridFullUp }
        "docker" { $exitOk = Invoke-DockerFullUp }
        "seed"   { $exitOk = Invoke-Step "Ejecutando Seeder" { & "$RootDir\scripts\windows\seed-demo.ps1" } }
        "build"  { $exitOk = Invoke-Step "Compilando proyecto" { & "$RootDir\scripts\windows\build.ps1" } }
        "test"   { $exitOk = Invoke-Step "Ejecutando .\mvnw.cmd test" { & "$RootDir\mvnw.cmd" test } }
        "e2e"    { $exitOk = Invoke-Step "Ejecutando tests E2E" { & "$RootDir\scripts\windows\test-e2e.ps1" } }
        "down"   { $exitOk = Invoke-DownAll }
        "clean"  { $exitOk = Invoke-CleanReset }
        "urls"   { Show-Urls }
        "help"   { Show-Help }
        "-h"     { Show-Help }
        "--help" { Show-Help }
        default {
            Write-Host "Comando desconocido: $Command" -ForegroundColor Red
            Show-Help
            exit 1
        }
    }
    if ($exitOk) { exit 0 } else { exit 1 }
}

# ------------------------------------------------------------------------------
# Bucle del menú interactivo
# ------------------------------------------------------------------------------
while ($true) {
    Clear-Host
    Show-StatusPanel
    Write-Host ""
    Write-Host "  ARRANQUE RÁPIDO (TODO EN UNO)" -ForegroundColor Green
    Write-Host "    1) Levantar TODO Híbrido + Observabilidad + Seeder  (Recomendado dev)"
    Write-Host "    2) Levantar TODO en Docker Full + Observabilidad + Seeder"
    Write-Host "    3) Reinicio limpio desde cero (borrar BD + levantar + seeder)"
    Write-Host ""
    Write-Host "  INFRAESTRUCTURA Y OBSERVABILIDAD (Docker)" -ForegroundColor Blue
    Write-Host "    4) Levantar Infra base (Postgres, Mongo, RabbitMQ, Keycloak, Mailpit)"
    Write-Host "    5) Levantar Infra + Observabilidad (+ Prometheus, Grafana, n8n)"
    Write-Host "    6) Detener contenedores Docker          7) Limpiar volúmenes (reset BD)"
    Write-Host ""
    Write-Host "  MICROSERVICIOS LOCALES Y COMPILACIÓN" -ForegroundColor Yellow
    Write-Host "    8) Compilar todo (build.ps1)            9) Levantar microservicios"
    Write-Host "   10) Detener microservicios              11) Reiniciar microservicios"
    Write-Host ""
    Write-Host "  DATOS, PRUEBAS Y DIAGNÓSTICO" -ForegroundColor Cyan
    Write-Host "   12) Seeder limpio (limpia BD + fotos)   13) Pruebas E2E en vivo"
    Write-Host "   14) Tests unitarios Maven (por módulo)  15) Ver logs en vivo"
    Write-Host "   16) Ver URLs y credenciales demo        17) Detener TODO (local + Docker)"
    Write-Host "   18) Instalar dependencias Windows (winget / Admin)"
    Write-Host ""
    Write-Host "    0) Salir"
    Write-Host "────────────────────────────────────────────────────────────────────" -ForegroundColor DarkGray

    $opt = Read-Host "Elegí una opción"
    switch ($opt) {
        "1"  { $null = Invoke-HybridFullUp; Wait-ForEnter }
        "2"  { $null = Invoke-DockerFullUp; Wait-ForEnter }
        "3"  { $null = Invoke-CleanReset; Wait-ForEnter }
        "4"  { $null = Invoke-Step "Levantando Infra base" { & "$RootDir\scripts\windows\infra-up.ps1" }; Wait-ForEnter }
        "5"  { $null = Invoke-Step "Levantando Infra + Observabilidad" { & "$RootDir\scripts\windows\infra-up.ps1" --profile observability }; Wait-ForEnter }
        "6"  { $null = Invoke-Step "Deteniendo infraestructura Docker" { & "$RootDir\scripts\windows\infra-down.ps1" }; Wait-ForEnter }
        "7"  { $null = Invoke-Step "Limpiando volúmenes Docker" { & "$RootDir\scripts\windows\infra-clean.ps1" }; Wait-ForEnter }
        "8"  { $null = Invoke-Step "Compilando proyecto" { & "$RootDir\scripts\windows\build.ps1" }; Wait-ForEnter }
        "9"  { $null = Invoke-Step "Levantando microservicios locales" { & "$RootDir\scripts\windows\services-up.ps1" }; Wait-ForEnter }
        "10" { $null = Invoke-Step "Deteniendo microservicios locales" { & "$RootDir\scripts\windows\services-down.ps1" }; Wait-ForEnter }
        "11" { $null = Invoke-RestartServices; Wait-ForEnter }
        "12" { $null = Invoke-Step "Ejecutando Seeder con datos reales" { & "$RootDir\scripts\windows\seed-demo.ps1" }; Wait-ForEnter }
        "13" { $null = Invoke-Step "Ejecutando tests E2E" { & "$RootDir\scripts\windows\test-e2e.ps1" }; Wait-ForEnter }
        "14" { Invoke-MavenTests; Wait-ForEnter }
        "15" { Show-Logs }
        "16" { Show-Urls; Wait-ForEnter }
        "17" { $null = Invoke-DownAll; Wait-ForEnter }
        "18" { Invoke-InstallDependencies; Wait-ForEnter }
        { $_ -in @("0", "q", "Q") } {
            Write-Host "¡Hasta luego!" -ForegroundColor Cyan
            exit 0
        }
        default {
            Write-Host "Opción inválida: $opt" -ForegroundColor Red
            Start-Sleep -Seconds 1
        }
    }
}
