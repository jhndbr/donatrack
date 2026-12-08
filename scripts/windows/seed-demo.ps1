# ==============================================================================
# scripts/windows/seed-demo.ps1
# Seeder integral de DonaTrack para Windows respetando estrictamente el dominio:
#   - Por defecto (--reset) LIMPIA las tablas operativas de PostgreSQL
#     (donaciones_db, incentivos_db, notificaciones_db) y MongoDB (logistica_db)
#     conservando Flyway, catálogo de misiones, configuración de matchmaking y
#     Keycloak, para evitar duplicados o imágenes rotas de pruebas previas.
#   - Pasá --no-reset (o -NoReset) si querés agregar datos sin limpiar la base actual.
#   - Funciona tanto con servicios locales (:8082/:8083/:8084) como vía
#     API Gateway (:8080, ej. despliegue full Docker).
#   - Direcciones reales de CABA validadas (Georef AR) + FOTOS REALES de productos
#   - Cubre TODOS los estados de la máquina de estados y las cuentas demo base.
# ==============================================================================
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\common.ps1"

$DoReset = $true
foreach ($arg in $args) {
    if ($arg -eq "--reset" -or $arg -eq "-Reset") { $DoReset = $true }
    if ($arg -eq "--no-reset" -or $arg -eq "-NoReset") { $DoReset = $false }
}

$GatewayUrl = if ($env:API_GATEWAY_URL) { $env:API_GATEWAY_URL } else { "http://localhost:8080" }

# Auto-detectar si los servicios responden directo (local) o a través de API Gateway (Docker full)
if ($env:DONACIONES_URL) {
    $DonacionesUrl = $env:DONACIONES_URL
} elseif (Test-HttpOk "http://localhost:8082/actuator/health" 2) {
    $DonacionesUrl = "http://localhost:8082"
} else {
    $DonacionesUrl = $GatewayUrl
}

if ($env:LOGISTICA_URL) {
    $LogisticaUrl = $env:LOGISTICA_URL
} elseif (Test-HttpOk "http://localhost:8083/actuator/health" 2) {
    $LogisticaUrl = "http://localhost:8083"
} else {
    $LogisticaUrl = $GatewayUrl
}

if ($env:INCENTIVOS_URL) {
    $IncentivosUrl = $env:INCENTIVOS_URL
} elseif (Test-HttpOk "http://localhost:8084/actuator/health" 2) {
    $IncentivosUrl = "http://localhost:8084"
} else {
    $IncentivosUrl = $GatewayUrl
}

# Fotografías reales verificadas (Unsplash, HTTP 200) específicas por producto y entregas
$IMG_ARROZ     = "https://images.unsplash.com/photo-1586201375761-83865001e31c?auto=format&fit=crop&w=800&q=80"
$IMG_FIDEOS    = "https://images.unsplash.com/photo-1551462147-ff29053bfc14?auto=format&fit=crop&w=800&q=80"
$IMG_LECHE     = "https://images.unsplash.com/photo-1563636619-e9143da7973b?auto=format&fit=crop&w=800&q=80"
$IMG_ACEITE    = "https://images.unsplash.com/photo-1474979266404-7eaacbcd87c5?auto=format&fit=crop&w=800&q=80"
$IMG_CAMPERAS  = "https://images.unsplash.com/photo-1544441893-675973e31985?auto=format&fit=crop&w=800&q=80"
$IMG_FRAZADAS  = "https://images.unsplash.com/photo-1580301762395-21ce84d00bc6?auto=format&fit=crop&w=800&q=80"
$IMG_UTILES    = "https://images.unsplash.com/photo-1456735190827-d1262f71b8a3?auto=format&fit=crop&w=800&q=80"
$IMG_SILLAS    = "https://images.unsplash.com/photo-1503602642458-232111445657?auto=format&fit=crop&w=800&q=80"
$IMG_HIGIENE   = "https://images.unsplash.com/photo-1584305574647-0cc949a2bb9f?auto=format&fit=crop&w=800&q=80"
$IMG_ENTREGA_1 = "https://images.unsplash.com/photo-1593113598332-cd288d649433?auto=format&fit=crop&w=800&q=80"
$IMG_ENTREGA_2 = "https://images.unsplash.com/photo-1488521787991-ed7bbaae773c?auto=format&fit=crop&w=800&q=80"
$IMG_ENTREGA_3 = "https://images.unsplash.com/photo-1532629345422-7515f3d16bb6?auto=format&fit=crop&w=800&q=80"

Write-Host "==========================================================" -ForegroundColor Blue
Write-Host " Seeder Integral de Datos Reales — DonaTrack 2026         " -ForegroundColor Blue
Write-Host "==========================================================" -ForegroundColor Blue
Write-Host "  Donaciones: $DonacionesUrl"
Write-Host "  Logística:  $LogisticaUrl"
Write-Host "  Incentivos: $IncentivosUrl"

# Verificar disponibilidad de microservicios
if (-not (Test-HttpOk "$DonacionesUrl/api/v1/entidades" 5)) {
    Write-Host "ERROR: Donaciones no responde en $DonacionesUrl. Levantá el stack primero." -ForegroundColor Red
    exit 1
}
if (-not (Test-HttpOk "$LogisticaUrl/api/v1/logistica/camiones" 5)) {
    Write-Host "ERROR: Logística no responde en $LogisticaUrl. Levantá el stack primero." -ForegroundColor Red
    exit 1
}

# ------------------------------------------------------------------------------
# 0. Limpieza controlada de bases de datos (PostgreSQL + MongoDB)
# ------------------------------------------------------------------------------
if ($DoReset) {
    Write-Host "`n0. Limpiando datos previos en PostgreSQL y MongoDB (conservando esquemas, misiones y Keycloak)..." -ForegroundColor Yellow
    if (Test-DockerContainerRunning "donatrack-postgres") {
        docker exec donatrack-postgres psql -U donatrack -d donaciones_db -q -c "TRUNCATE TABLE outbox_events, historial_estados_donacion, bienes_donados, donaciones, necesidades_materiales, emails_representantes_beneficiaria, entidades_beneficiarias, medios_contacto, representantes_juridica, personas_humanas, personas_juridicas, personas_donantes RESTART IDENTITY CASCADE;"
        docker exec donatrack-postgres psql -U donatrack -d incentivos_db -q -c "TRUNCATE TABLE insignias, perfil_organizaciones_ayudadas, perfil_subcategorias_donadas, perfiles_donantes_incentivo, progresos_mision, rankings_mensuales, registros_eventos_procesados RESTART IDENTITY CASCADE;"
        docker exec donatrack-postgres psql -U donatrack -d notificaciones_db -q -c "TRUNCATE TABLE auditorias_notificaciones, registros_eventos_notificaciones RESTART IDENTITY CASCADE;"
        Write-Host "  [OK] PostgreSQL limpiado (donaciones_db, incentivos_db, notificaciones_db)" -ForegroundColor Green
    } else {
        Write-Host "  [WARN] Contenedor donatrack-postgres no encontrado; omitiendo limpieza SQL." -ForegroundColor Yellow
    }

    if (Test-DockerContainerRunning "donatrack-mongo") {
        docker exec donatrack-mongo mongosh logistica_db --quiet --eval "db.telemetria_gps.deleteMany({}); db.entregas.deleteMany({}); db.donaciones_pendientes_lote.deleteMany({}); db.rutas.deleteMany({}); db.camiones.deleteMany({});" | Out-Null
        Write-Host "  [OK] MongoDB limpiado (logistica_db: camiones, rutas, entregas, telemetria_gps)" -ForegroundColor Green
    } else {
        Write-Host "  [WARN] Contenedor donatrack-mongo no encontrado; omitiendo limpieza MongoDB." -ForegroundColor Yellow
    }
}

function Get-FirstId {
    param($Obj)
    if ($null -eq $Obj) { return $null }
    if ($Obj -is [System.Array]) {
        if ($Obj.Count -gt 0 -and $null -ne $Obj[0].id) { return $Obj[0].id }
        return $null
    }
    if ($null -ne $Obj.id) { return $Obj.id }
    return $null
}

function Find-RutaForDonacion {
    param([long]$DonId)
    try {
        $rutas = Invoke-RestMethod -Method GET -Uri "$LogisticaUrl/api/v1/logistica/rutas" -ErrorAction Stop
        if ($null -eq $rutas) { return $null }
        $lista = @($rutas)
        [array]::Reverse($lista)
        foreach ($r in $lista) {
            if ($null -ne $r.paradas) {
                foreach ($p in $r.paradas) {
                    if ($p.idDonacion -eq $DonId) {
                        return $r.id
                    }
                }
            }
        }
    } catch {}
    return $null
}

function Ensure-DonanteHumana {
    param([string]$Email, [string]$Payload)
    try {
        $existing = Invoke-RestMethod -Method GET -Uri "$DonacionesUrl/api/v1/donantes/buscar?email=$([uri]::EscapeDataString($Email))" -ErrorAction Stop
        $id = Get-FirstId $existing
        if ($null -ne $id) { return $id }
    } catch {}
    $res = Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donantes/humana" -JsonBody $Payload
    return (Get-FirstId $res)
}

function Ensure-DonanteJuridica {
    param([string]$Email, [string]$Cuit, [string]$Payload)
    try {
        $existing = Invoke-RestMethod -Method GET -Uri "$DonacionesUrl/api/v1/donantes/buscar?email=$([uri]::EscapeDataString($Email))" -ErrorAction Stop
        $id = Get-FirstId $existing
        if ($null -ne $id) { return $id }
    } catch {}

    if (-not [string]::IsNullOrWhiteSpace($Cuit)) {
        try {
            $lista = Invoke-RestMethod -Method GET -Uri "$DonacionesUrl/api/v1/donantes" -ErrorAction Stop
            foreach ($d in @($lista)) {
                $dCuit = if ($d.cuit) { $d.cuit.ToLower() } else { "" }
                $dMail = if ($d.emailPrincipal) { $d.emailPrincipal.ToLower() } else { "" }
                if ($dCuit -eq $Cuit.ToLower() -or $dMail -eq $Email.ToLower()) {
                    return $d.id
                }
            }
        } catch {}
    }

    $res = Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donantes/juridica" -JsonBody $Payload
    return (Get-FirstId $res)
}

function Ensure-Entidad {
    param([string]$RazonSocial, [string]$Payload)
    try {
        $lista = Invoke-RestMethod -Method GET -Uri "$DonacionesUrl/api/v1/entidades" -ErrorAction Stop
        foreach ($e in @($lista)) {
            if ($e.razonSocial -and $e.razonSocial.ToLower() -eq $RazonSocial.ToLower()) {
                return $e.id
            }
        }
    } catch {}
    $res = Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades" -JsonBody $Payload
    return (Get-FirstId $res)
}

Write-Host "`n1. Sembrando Personas Donantes (cuentas demo + donantes CABA)..." -ForegroundColor Yellow

$DON_JUAN = Ensure-DonanteHumana "juan.donante@example.com" `
    '{"nombre":"Juan","apellido":"Pérez","edad":28,"nroDocumento":"35123456","genero":"Masculino","direccion":"Av. Medrano 951, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"juan.donante@example.com","esPredeterminado":true},{"tipo":"WHATSAPP","valor":"+5491144440001","esPredeterminado":false}]}'
Write-Host "  [OK] Donante Demo Humana: Juan Pérez (ID=$DON_JUAN) — juan.donante@example.com" -ForegroundColor Green

$DON_MOLINOS = Ensure-DonanteJuridica "rse@molinos.com.ar" "30-11223344-9" `
    '{"razonSocial":"Molinos Río de la Plata S.A.","cuit":"30-11223344-9","tipo":"Empresa","rubro":"Alimentos","direccion":"Bouchard 680, CABA","representantes":["Carla Méndez"],"mediosContacto":[{"tipo":"EMAIL","valor":"rse@molinos.com.ar","esPredeterminado":true}]}'
Write-Host "  [OK] Donante Demo Empresa: Molinos Río de la Plata S.A. (ID=$DON_MOLINOS) — rse@molinos.com.ar" -ForegroundColor Green

$DON_MARIA = Ensure-DonanteHumana "maria.fernandez@donatrack.org" `
    '{"nombre":"María","apellido":"Fernández","edad":32,"nroDocumento":"36987654","genero":"Femenino","direccion":"Av. Rivadavia 5200, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"maria.fernandez@donatrack.org","esPredeterminado":true},{"tipo":"WHATSAPP","valor":"+5491155551001","esPredeterminado":false}]}'
Write-Host "  [OK] Persona Humana: María Fernández (ID=$DON_MARIA) — Av. Rivadavia 5200, CABA" -ForegroundColor Green

$DON_LUCAS = Ensure-DonanteHumana "lucas.martinez@donatrack.org" `
    '{"nombre":"Lucas","apellido":"Martínez","edad":41,"nroDocumento":"29456123","genero":"Masculino","direccion":"Av. Cabildo 2100, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"lucas.martinez@donatrack.org","esPredeterminado":true},{"tipo":"SMS","valor":"+5491155551002","esPredeterminado":false}]}'
Write-Host "  [OK] Persona Humana: Lucas Martínez (ID=$DON_LUCAS) — Av. Cabildo 2100, CABA" -ForegroundColor Green

$DON_SOFIA = Ensure-DonanteHumana "sofia.lopez@donatrack.org" `
    '{"nombre":"Sofía","apellido":"López","edad":26,"nroDocumento":"40112233","genero":"Femenino","direccion":"Av. Maipú 1500, Vicente López, Buenos Aires","mediosContacto":[{"tipo":"EMAIL","valor":"sofia.lopez@donatrack.org","esPredeterminado":true}]}'
Write-Host "  [OK] Persona Humana: Sofía López (ID=$DON_SOFIA) — Av. Maipú 1500, Vicente López (AMBA)" -ForegroundColor Green

$DON_ARCOR = Ensure-DonanteJuridica "rse@arcor-solidaria.com.ar" "30-71122334-5" `
    '{"razonSocial":"Fundación Alimentos del Sur S.A.","cuit":"30-71122334-5","tipo":"Empresa","rubro":"Alimentos y Bebidas","direccion":"Av. Bartolomé Mitre 750, Avellaneda, Buenos Aires","representantes":["Laura Giménez","Diego Torres"],"mediosContacto":[{"tipo":"EMAIL","valor":"rse@arcor-solidaria.com.ar","esPredeterminado":true}]}'
Write-Host "  [OK] Persona Jurídica: Fundación Alimentos del Sur S.A. (ID=$DON_ARCOR) — Avellaneda (AMBA)" -ForegroundColor Green

$DON_TEXTIL = Ensure-DonanteJuridica "contacto@textilportena.com.ar" "30-71998877-2" `
    '{"razonSocial":"Cooperativa Textil Porteña Ltda.","cuit":"30-71998877-2","tipo":"ONG","rubro":"Indumentaria","direccion":"Av. Boedo 850, CABA","representantes":["Esteban Ruiz"],"mediosContacto":[{"tipo":"EMAIL","valor":"contacto@textilportena.com.ar","esPredeterminado":true}]}'
Write-Host "  [OK] Persona Jurídica: Cooperativa Textil Porteña Ltda. (ID=$DON_TEXTIL)" -ForegroundColor Green

Write-Host "`n2. Sembrando Entidades Beneficiarias (CABA / AMBA) y Necesidades Materiales..." -ForegroundColor Yellow

$ENT_ESPERANZA = Ensure-Entidad "Comedor Comunitario Esperanza" `
    '{"razonSocial":"Comedor Comunitario Esperanza","direccion":"Av. Corrientes 4500, CABA","telefono":"+54 11 4444-5555","emailsRepresentantes":["esperanza@comedor.org","contacto@esperanza.org"]}'
Write-Host "  [OK] Entidad Demo: Comedor Comunitario Esperanza (ID=$ENT_ESPERANZA) — Av. Corrientes 4500, CABA" -ForegroundColor Green

$ENT_SOL = Ensure-Entidad "Merendero Rayito de Sol" `
    '{"razonSocial":"Merendero Rayito de Sol","direccion":"Av. Regimiento de Patricios 1050, CABA","telefono":"+54 11 4301-2200","emailsRepresentantes":["rayitodesol@merendero.org"]}'
Write-Host "  [OK] Entidad: Merendero Rayito de Sol (ID=$ENT_SOL) — Av. Regimiento de Patricios 1050, CABA" -ForegroundColor Green

$ENT_HOGAR = Ensure-Entidad "Hogar Nuestra Señora de Almagro" `
    '{"razonSocial":"Hogar Nuestra Señora de Almagro","direccion":"Av. Medrano 951, CABA","telefono":"+54 11 4862-1100","emailsRepresentantes":["hogar.almagro@ong.org"]}'
Write-Host "  [OK] Entidad: Hogar Nuestra Señora de Almagro (ID=$ENT_HOGAR) — Av. Medrano 951, CABA" -ForegroundColor Green

$ENT_PUENTE = Ensure-Entidad "Comedor Comunitario Puente Solidario" `
    '{"razonSocial":"Comedor Comunitario Puente Solidario","direccion":"Av. Triunvirato 4100, CABA","telefono":"+54 11 4522-9900","emailsRepresentantes":["puentesolidario@comedor.org"]}'
Write-Host "  [OK] Entidad: Comedor Comunitario Puente Solidario (ID=$ENT_PUENTE) — Av. Triunvirato 4100, CABA" -ForegroundColor Green

$NEC_ESP_ARROZ  = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_ESPERANZA/necesidades" -JsonBody '{"subcategoria":"arroz","descripcion":"Arroz largo fino para viandas diarias","tipo":"RECURRENTE","cantidadSolicitada":100,"unidadMedida":"kg","periodo":"Mensual"}')
$NEC_ESP_ACEITE = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_ESPERANZA/necesidades" -JsonBody '{"subcategoria":"aceite","descripcion":"Aceite de girasol para cocina comunitaria","tipo":"RECURRENTE","cantidadSolicitada":40,"unidadMedida":"litros","periodo":"Mensual"}')
$NEC_LECHE      = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_SOL/necesidades"       -JsonBody '{"subcategoria":"leche","descripcion":"Leche entera larga vida para desayunos escolares","tipo":"RECURRENTE","cantidadSolicitada":120,"unidadMedida":"litros","periodo":"Semanal"}')
$NEC_FIDEOS     = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_SOL/necesidades"       -JsonBody '{"subcategoria":"fideos","descripcion":"Fideos secos guiseros para almuerzos comunitarios","tipo":"EXTRAORDINARIA","cantidadSolicitada":80,"unidadMedida":"kg"}')
$NEC_ABRIGOS    = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_HOGAR/necesidades"     -JsonBody '{"subcategoria":"abrigos","descripcion":"Camperas y frazadas de invierno para adultos mayores","tipo":"EXTRAORDINARIA","cantidadSolicitada":40,"unidadMedida":"unidades"}')
$NEC_ARROZ      = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_PUENTE/necesidades"    -JsonBody '{"subcategoria":"arroz","descripcion":"Arroz doble carolina para viandas nocturnas","tipo":"RECURRENTE","cantidadSolicitada":150,"unidadMedida":"kg","periodo":"Mensual"}')
$NEC_UTILES     = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_PUENTE/necesidades"    -JsonBody '{"subcategoria":"utiles escolares","descripcion":"Cuadernos, lápices y mochilas para nivel primario","tipo":"EXTRAORDINARIA","cantidadSolicitada":60,"unidadMedida":"unidades"}')
$NEC_SILLAS     = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_HOGAR/necesidades"     -JsonBody '{"subcategoria":"mobiliario","descripcion":"Sillas de comedor reforzadas para salón comunitario","tipo":"EXTRAORDINARIA","cantidadSolicitada":20,"unidadMedida":"unidades"}')
$NEC_HIGIENE    = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/entidades/$ENT_SOL/necesidades"       -JsonBody '{"subcategoria":"articulos_higiene","descripcion":"Kits de jabón, alcohol y elementos de higiene personal","tipo":"RECURRENTE","cantidadSolicitada":50,"unidadMedida":"unidades","periodo":"Mensual"}')
Write-Host "  [OK] 9 Necesidades creadas (arroz, aceite, leche, fideos, abrigos, útiles, sillas, higiene)" -ForegroundColor Green

Write-Host "`n3. Sembrando Flota de Camiones con Choferes y Telemetría GPS en CABA..." -ForegroundColor Yellow

try { $null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/camiones" -JsonBody '{"patente":"AF123CD","marcaModelo":"Mercedes-Benz Accelo 815","capacidadVolumenM3":18.5,"alturaM":3.2,"capacidadPesoKg":3500,"choferNombre":"Carlos Gómez","choferUsuario":"chofer@donatrack.org"}' } catch {}
try { $null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/camiones" -JsonBody '{"patente":"AE789XY","marcaModelo":"Iveco Daily 70C17","capacidadVolumenM3":14.0,"alturaM":2.9,"capacidadPesoKg":2500,"choferNombre":"Martín Rodríguez","choferUsuario":"chofer.ae789xy@donatrack.org"}' } catch {}
try { $null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/camiones" -JsonBody '{"patente":"AG456KL","marcaModelo":"Renault Master L3H2","capacidadVolumenM3":15.5,"alturaM":2.8,"capacidadPesoKg":2200,"choferNombre":"Roberto Díaz","choferUsuario":"chofer.ag456kl@donatrack.org"}' } catch {}

try { $null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/telemetria/posicion" -JsonBody '{"patente":"AF123CD","latitud":-34.6085,"longitud":-58.3735,"velocidadKmH":32.5,"direccion":"Av. de Mayo 800, CABA"}' } catch {}
try { $null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/telemetria/posicion" -JsonBody '{"patente":"AE789XY","latitud":-34.5992,"longitud":-58.4198,"velocidadKmH":24.0,"direccion":"Av. Medrano 951, CABA"}' } catch {}
try { $null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/telemetria/posicion" -JsonBody '{"patente":"AG456KL","latitud":-34.6396,"longitud":-58.3693,"velocidadKmH":18.5,"direccion":"Av. Regimiento de Patricios 1050, CABA"}' } catch {}
Write-Host "  [OK] Flota (AF123CD, AE789XY, AG456KL) con choferes y telemetría GPS activa" -ForegroundColor Green

Write-Host "`n4. Sembrando Donaciones con FOTOS REALES de productos en TODOS los estados..." -ForegroundColor Yellow

# 4A. Donaciones EN_DEPOSITO
$DON_DEP_1 = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_MARIA"  -JsonBody "[{`"descripcion`":`"Pack de leche entera larga vida 1L`",`"categoria`":`"Alimentos`",`"subcategoria`":`"leche`",`"cantidad`":60,`"unidadMedida`":`"litros`",`"esUsado`":false,`"fechaVencimiento`":`"2027-06-30`",`"fotoUrl`":`"$IMG_LECHE`"}]")
$DON_DEP_2 = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_TEXTIL" -JsonBody "[{`"descripcion`":`"Camperas térmicas impermeables nuevas (talles M y L)`",`"categoria`":`"Vestimenta`",`"subcategoria`":`"abrigos`",`"cantidad`":35,`"unidadMedida`":`"unidades`",`"esUsado`":false,`"fotoUrl`":`"$IMG_CAMPERAS`"}]")
$DON_DEP_3 = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_MOLINOS" -JsonBody "[{`"descripcion`":`"Bidones de aceite de girasol puro x 1.5L`",`"categoria`":`"Alimentos`",`"subcategoria`":`"aceite`",`"cantidad`":40,`"unidadMedida`":`"litros`",`"esUsado`":false,`"fechaVencimiento`":`"2027-09-15`",`"fotoUrl`":`"$IMG_ACEITE`"}]")
Write-Host "  [OK] EN_DEPOSITO: #$DON_DEP_1 (leche), #$DON_DEP_2 (camperas), #$DON_DEP_3 (aceite)" -ForegroundColor Green

# 4B. Donación ASIGNACION_REALIZADA
$DON_ASIG = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_SOFIA" -JsonBody "[{`"descripcion`":`"Kits escolares de cuadernos, lápices y reglas`",`"categoria`":`"Útiles Escolares`",`"subcategoria`":`"utiles escolares`",`"cantidad`":45,`"unidadMedida`":`"unidades`",`"esUsado`":false,`"fotoUrl`":`"$IMG_UTILES`"}]")
$null = Invoke-RestMethod -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/$DON_ASIG/asignar?entidadId=$ENT_PUENTE&necesidadId=$NEC_UTILES"
Write-Host "  [OK] ASIGNACION_REALIZADA: #$DON_ASIG (útiles escolares -> Puente Solidario)" -ForegroundColor Green

# 4C. Donación LISTA_PARA_ENTREGAR
$DON_LISTA = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_LUCAS" -JsonBody "[{`"descripcion`":`"Sillas de madera reforzadas en excelente estado`",`"categoria`":`"Mobiliario`",`"subcategoria`":`"mobiliario`",`"cantidad`":12,`"unidadMedida`":`"unidades`",`"esUsado`":true,`"fotoUrl`":`"$IMG_SILLAS`"}]")
$null = Invoke-RestMethod -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/$DON_LISTA/asignar?entidadId=$ENT_HOGAR&necesidadId=$NEC_SILLAS"
$null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/rutas/planificar-lote" -JsonBody "{`"idsDonaciones`": [$DON_LISTA], `"origen`": {`"latitud`": -34.5985, `"longitud`": -58.4201}, `"destino`": {`"latitud`": -34.5985, `"longitud`": -58.4201}}"
Write-Host "  [OK] LISTA_PARA_ENTREGAR: #$DON_LISTA (sillas -> Hogar Almagro, hoja de ruta PLANIFICADA)" -ForegroundColor Green

# 4D. Donación EN_TRASLADO
$DON_TRAS = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_JUAN" -JsonBody "[{`"descripcion`":`"Paquetes de fideos secos guiseros x 500g`",`"categoria`":`"Alimentos`",`"subcategoria`":`"fideos`",`"cantidad`":50,`"unidadMedida`":`"kg`",`"esUsado`":false,`"fechaVencimiento`":`"2027-08-01`",`"fotoUrl`":`"$IMG_FIDEOS`"}]")
$null = Invoke-RestMethod -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/$DON_TRAS/asignar?entidadId=$ENT_ESPERANZA"
$null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/rutas/planificar-lote" -JsonBody "{`"idsDonaciones`": [$DON_TRAS], `"origen`": {`"latitud`": -34.5985, `"longitud`": -58.4201}, `"destino`": {`"latitud`": -34.6037, `"longitud`": -58.4260}}"
$RUTA_ID = Find-RutaForDonacion $DON_TRAS
if ($null -ne $RUTA_ID -and -not [string]::IsNullOrWhiteSpace("$RUTA_ID")) {
    try { $null = Invoke-RestMethod -Method POST -Uri "$LogisticaUrl/api/v1/logistica/rutas/$RUTA_ID/iniciar" } catch {}
}
Write-Host "  [OK] EN_TRASLADO: #$DON_TRAS (fideos de Juan -> Comedor Esperanza, Ruta=$RUTA_ID)" -ForegroundColor Green

# 4E. Tres Donaciones ENTREGADAS
$DON_ENT_1 = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_JUAN" -JsonBody "[{`"descripcion`":`"Bolsas de arroz doble carolina x 5kg`",`"categoria`":`"Alimentos`",`"subcategoria`":`"arroz`",`"cantidad`":100,`"unidadMedida`":`"kg`",`"esUsado`":false,`"fotoUrl`":`"$IMG_ARROZ`"}]")
$null = Invoke-RestMethod -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/$DON_ENT_1/asignar?entidadId=$ENT_PUENTE&necesidadId=$NEC_ARROZ"
$null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/rutas/planificar-lote" -JsonBody "{`"idsDonaciones`": [$DON_ENT_1], `"origen`": {`"latitud`": -34.5985, `"longitud`": -58.4201}, `"destino`": {`"latitud`": -34.5762, `"longitud`": -58.4810}}"
$null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/entregas/donacion/$DON_ENT_1/confirmar" -JsonBody "{`"fotos`":[`"$IMG_ARROZ`",`"$IMG_ENTREGA_1`"],`"urlFotoComprobante`":`"$IMG_ARROZ`",`"receptorNombre`":`"Marta Silva`",`"receptorDni`":`"27890123`",`"comentarios`":`"Recepción conforme de 100 kg de arroz en Comedor Puente Solidario`"}"
Write-Host "  [OK] ENTREGADA: #$DON_ENT_1 (100 kg arroz -> Puente Solidario, foto real)" -ForegroundColor Green

$DON_ENT_2 = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_MARIA" -JsonBody "[{`"descripcion`":`"Kits completos de higiene y limpieza personal`",`"categoria`":`"Salud e Higiene`",`"subcategoria`":`"articulos_higiene`",`"cantidad`":30,`"unidadMedida`":`"unidades`",`"esUsado`":false,`"fotoUrl`":`"$IMG_HIGIENE`"}]")
$null = Invoke-RestMethod -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/$DON_ENT_2/asignar?entidadId=$ENT_SOL&necesidadId=$NEC_HIGIENE"
$null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/rutas/planificar-lote" -JsonBody "{`"idsDonaciones`": [$DON_ENT_2], `"origen`": {`"latitud`": -34.5985, `"longitud`": -58.4201}, `"destino`": {`"latitud`": -34.6396, `"longitud`": -58.3693}}"
$null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/entregas/donacion/$DON_ENT_2/confirmar" -JsonBody "{`"fotos`":[`"$IMG_HIGIENE`",`"$IMG_ENTREGA_2`"],`"urlFotoComprobante`":`"$IMG_HIGIENE`",`"receptorNombre`":`"Valeria Gómez`",`"receptorDni`":`"31456789`",`"comentarios`":`"Entrega verificada en Merendero Rayito de Sol`"}"
Write-Host "  [OK] ENTREGADA: #$DON_ENT_2 (30 kits higiene -> Rayito de Sol, foto real)" -ForegroundColor Green

$DON_ENT_3 = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_ARCOR" -JsonBody "[{`"descripcion`":`"Cajas de útiles escolares (cuadernos, lápices y cartucheras)`",`"categoria`":`"Útiles Escolares`",`"subcategoria`":`"utiles escolares`",`"cantidad`":25,`"unidadMedida`":`"unidades`",`"esUsado`":false,`"fotoUrl`":`"$IMG_UTILES`"}]")
$null = Invoke-RestMethod -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/$DON_ENT_3/asignar?entidadId=$ENT_ESPERANZA"
$null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/rutas/planificar-lote" -JsonBody "{`"idsDonaciones`": [$DON_ENT_3], `"origen`": {`"latitud`": -34.5985, `"longitud`": -58.4201}, `"destino`": {`"latitud`": -34.6037, `"longitud`": -58.4260}}"
$null = Invoke-DonaTrackJsonRequest -Method POST -Uri "$LogisticaUrl/api/v1/logistica/entregas/donacion/$DON_ENT_3/confirmar" -JsonBody "{`"fotos`":[`"$IMG_UTILES`",`"$IMG_ENTREGA_3`"],`"urlFotoComprobante`":`"$IMG_UTILES`",`"receptorNombre`":`"Carlos Peralta`",`"receptorDni`":`"24678901`",`"comentarios`":`"Recepción conforme en Comedor Comunitario Esperanza`"}"
Write-Host "  [OK] ENTREGADA: #$DON_ENT_3 (25 kits escolares -> Comedor Esperanza, foto real)" -ForegroundColor Green

# 4F. Donación ENTREGA_FALLIDA
$DON_FALL = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_MARIA" -JsonBody "[{`"descripcion`":`"Frazadas de polar abrigo invierno nuevas`",`"categoria`":`"Vestimenta`",`"subcategoria`":`"abrigos`",`"cantidad`":12,`"unidadMedida`":`"unidades`",`"esUsado`":false,`"fotoUrl`":`"$IMG_FRAZADAS`"}]")
$null = Invoke-RestMethod -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/$DON_FALL/asignar?entidadId=$ENT_HOGAR&necesidadId=$NEC_ABRIGOS"
$null = Invoke-DonaTrackJsonRequest -Method PATCH -Uri "$DonacionesUrl/api/v1/donaciones/$DON_FALL/estado" -JsonBody '{"nuevoEstado":"LISTA_PARA_ENTREGAR","usuario":"logistica-service","justificacion":"Incluida en hoja de ruta"}'
$null = Invoke-DonaTrackJsonRequest -Method PATCH -Uri "$DonacionesUrl/api/v1/donaciones/$DON_FALL/estado" -JsonBody '{"nuevoEstado":"EN_TRASLADO","usuario":"chofer@donatrack.org","justificacion":"En camino a sede"}'
$null = Invoke-DonaTrackJsonRequest -Method PATCH -Uri "$DonacionesUrl/api/v1/donaciones/$DON_FALL/estado" -JsonBody '{"nuevoEstado":"ENTREGA_FALLIDA","usuario":"chofer@donatrack.org","justificacion":"Sede cerrada al momento del arribo"}'
Write-Host "  [OK] ENTREGA_FALLIDA: #$DON_FALL (frazadas -> Hogar Almagro, foto real)" -ForegroundColor Green

# 4G. Donación VENCIDA
$DON_VENC = Get-FirstId (Invoke-DonaTrackJsonRequest -Method POST -Uri "$DonacionesUrl/api/v1/donaciones/carga-segmentada?donanteId=$DON_LUCAS" -JsonBody "[{`"descripcion`":`"Leche fresca próxima a vencimiento`",`"categoria`":`"Alimentos`",`"subcategoria`":`"leche`",`"cantidad`":10,`"unidadMedida`":`"litros`",`"esUsado`":false,`"fechaVencimiento`":`"2027-01-15`",`"fotoUrl`":`"$IMG_LECHE`"}]")
$null = Invoke-DonaTrackJsonRequest -Method PATCH -Uri "$DonacionesUrl/api/v1/donaciones/$DON_VENC/estado" -JsonBody '{"nuevoEstado":"VENCIDA","usuario":"admin","justificacion":"Producto perecedero vencido en depósito"}'
Write-Host "  [OK] VENCIDA: #$DON_VENC (baja lógica en depósito)" -ForegroundColor Green

Write-Host "`n5. Esperando propagación Outbox -> RabbitMQ -> Incentivos y calculando Ranking Mensual..." -ForegroundColor Yellow
Start-Sleep -Seconds 4
$participantes = 0
try {
    $rankRes = Invoke-RestMethod -Method POST -Uri "$IncentivosUrl/api/v1/incentivos/rankings/forzar-calculo" -ErrorAction Stop
    if ($null -ne $rankRes) {
        $jsonRank = ($rankRes | ConvertTo-Json -Depth 10 -Compress)
        $participantes = ([regex]::Matches($jsonRank, '"idDonante"')).Count
    }
} catch {}
Write-Host "  [OK] Ranking mensual calculado con $participantes donantes participantes." -ForegroundColor Green

Write-Host "`n==========================================================" -ForegroundColor Blue
Write-Host " ¡Seeder limpio con productos e imágenes reales listo!" -ForegroundColor Green
Write-Host " Explorá el sistema en: http://localhost:8086"
Write-Host "   * Admin:        admin / admin123"
Write-Host "   * Donante:      juan.donante@example.com / donante123"
Write-Host "   * Empresa:      rse@molinos.com.ar / empresa123"
Write-Host "   * Beneficiaria: esperanza@comedor.org / comedor123"
Write-Host "   * Chofer:       chofer / chofer123 (o chofer.ae789xy@donatrack.org)"
Write-Host "==========================================================" -ForegroundColor Blue
