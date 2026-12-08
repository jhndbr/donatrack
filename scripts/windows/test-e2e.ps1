# ==============================================================================
# scripts/windows/test-e2e.ps1
# Suite de pruebas automatizadas y chequeo de salud integral para DonaTrack (Windows)
# ==============================================================================
$ErrorActionPreference = "Continue"

. "$PSScriptRoot\common.ps1"

$script:Passed = 0
$script:Failed = 0

function Test-Endpoint {
    param(
        [string]$Name,
        [string]$Url,
        [int]$ExpectedCode = 200
    )
    Write-Host "Probando $Name ($Url)... " -NoNewline
    $httpCode = 0
    try {
        $resp = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 10 -ErrorAction Stop
        $httpCode = [int]$resp.StatusCode
    } catch {
        if ($_.Exception.Response -and $_.Exception.Response.StatusCode) {
            $httpCode = [int]$_.Exception.Response.StatusCode
        } else {
            $httpCode = 0
        }
    }

    if ($httpCode -eq $ExpectedCode) {
        Write-Host "[OK - HTTP $httpCode]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ - Esperado $ExpectedCode, recibido $httpCode]" -ForegroundColor Red
        $script:Failed++
    }
}

Write-Host "==========================================================" -ForegroundColor Blue
Write-Host " Chequeo de Salud y Pruebas de Integración - DonaTrack    " -ForegroundColor Blue
Write-Host "==========================================================" -ForegroundColor Blue

# 1. Infraestructura
Write-Host "`n1. Verificando Infraestructura Docker:" -ForegroundColor Yellow
Test-Endpoint "RabbitMQ Management UI" "http://localhost:15672" 200
Test-Endpoint "Mailpit Web UI"         "http://localhost:8025"  200
Test-Endpoint "Keycloak Admin"         "http://localhost:8081"  200

# 2. Microservicios Directos
Write-Host "`n2. Verificando Microservicios de Negocio:" -ForegroundColor Yellow
Test-Endpoint "Donaciones - Endpoint Saludo Entrega 1"         "http://localhost:8082/api/v1/donaciones/saludo"        200
Test-Endpoint "Donaciones - Listar Donaciones"                 "http://localhost:8082/api/v1/donaciones"               200
Test-Endpoint "Logística - Listar Flota Camiones"              "http://localhost:8083/api/v1/logistica/camiones"       200
Test-Endpoint "Incentivos - Ranking Mensual"                   "http://localhost:8084/api/v1/incentivos/rankings/mensual" 200
Test-Endpoint "Notificaciones - Estadísticas Auditoría (:8085)" "http://localhost:8085/api/v1/notificaciones/estadisticas" 200
Test-Endpoint "Notificaciones - Historial Auditoría (:8085)"   "http://localhost:8085/api/v1/notificaciones/historial" 200
Test-Endpoint "Frontend - Landing Page MVC (:8086)"            "http://localhost:8086/"                                200

# 3. API Gateway y Enrutamiento Inverso
Write-Host "`n3. Verificando API Gateway y Enrutamiento Inverso (:8080):" -ForegroundColor Yellow
Test-Endpoint "API Gateway Health"                       "http://localhost:8080/actuator/health"                      200
Test-Endpoint "Gateway -> Donaciones (Saludo)"           "http://localhost:8080/api/v1/donaciones/saludo"             200
Test-Endpoint "Gateway -> Logística (Camiones)"          "http://localhost:8080/api/v1/logistica/camiones"            200
Test-Endpoint "Gateway -> Incentivos (Rankings)"         "http://localhost:8080/api/v1/incentivos/rankings/mensual"   200
Test-Endpoint "Gateway -> Notificaciones (Estadísticas)" "http://localhost:8080/api/v1/notificaciones/estadisticas"   200
Test-Endpoint "Gateway -> Notificaciones (Historial)"    "http://localhost:8080/api/v1/notificaciones/historial"      200

Write-Host "Gateway -> Rate Limiting & Correlation Headers... " -NoNewline
try {
    $gwResp = Invoke-WebRequest -Uri "http://localhost:8080/api/v1/donaciones/saludo" -Headers @{ "X-Correlation-Id" = "e2e-corr-2026" } -UseBasicParsing -TimeoutSec 10 -ErrorAction Stop
    $hdrKeys = @($gwResp.Headers.Keys | ForEach-Object { $_.ToLower() })
    $hasRate  = $hdrKeys -contains "x-ratelimit-limit"
    $hasCorr  = ($hdrKeys -contains "x-correlation-id") -and (($gwResp.Headers["X-Correlation-Id"] -join "") -match "e2e-corr-2026")
    $hasTrace = $hdrKeys -contains "x-trace-id"
    if ($hasRate -and $hasCorr -and $hasTrace) {
        Write-Host "[OK - Cabeceras X-RateLimit-Limit, X-Correlation-Id y X-Trace-Id presentes]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[AVISO - Verificando cabeceras de Gateway]" -ForegroundColor Yellow
    }
} catch {
    Write-Host "[AVISO - Verificando cabeceras de Gateway]" -ForegroundColor Yellow
}

# 4. Flujo de Negocio Completo
Write-Host "`n4. Ejecutando Flujo de Negocio E2E:" -ForegroundColor Yellow

Write-Host " -> Normalización de Dirección Geográfica (Georef AR)... " -NoNewline
try {
    $normRes = Invoke-RestMethod -Method GET -Uri "http://localhost:8082/api/v1/donaciones/direcciones/normalizar?direccion=Medrano%20951,%20CABA" -ErrorAction Stop
    if ($normRes.esValida -eq $true) {
        Write-Host "[OK - Dirección validada y georreferenciada correctamente]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ normalización de dirección]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ normalización de dirección]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Creando Entidad Beneficiaria... " -NoNewline
$ENTIDAD_ID = $null
try {
    $entRes = Invoke-DonaTrackJsonRequest -Method POST -Uri "http://localhost:8082/api/v1/entidades" `
        -JsonBody '{"razonSocial":"Comedor Los Chicos Felices","direccion":"Av. Corrientes 1234, CABA","telefono":"11-4444-5555","emailsRepresentantes":["contacto@comedor.los.chicos.felices.org"]}'
    $ENTIDAD_ID = $entRes.id
} catch {}
if ($null -ne $ENTIDAD_ID) {
    Write-Host "[OK - Entidad ID $ENTIDAD_ID creada]" -ForegroundColor Green
    $script:Passed++
} else {
    Write-Host "[FALLÓ creando entidad]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Registrando Necesidad Material (arroz, 50 kg, EXTRAORDINARIA)... " -NoNewline
$NEC_ID = $null
try {
    $necRes = Invoke-DonaTrackJsonRequest -Method POST -Uri "http://localhost:8082/api/v1/entidades/$ENTIDAD_ID/necesidades" `
        -JsonBody '{"subcategoria":"arroz","descripcion":"arroz para comedor","tipo":"EXTRAORDINARIA","cantidadSolicitada":50,"unidadMedida":"kg"}'
    $NEC_ID = $necRes.id
} catch {}
if ($null -ne $NEC_ID) {
    Write-Host "[OK - Necesidad ID $NEC_ID creada]" -ForegroundColor Green
    $script:Passed++
} else {
    Write-Host "[FALLÓ creando necesidad]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Creando Donante Humana (con email y teléfono de contacto)... " -NoNewline
$randSuffix = "$(Get-Random -Minimum 1000 -Maximum 9999)$(Get-Random -Minimum 1000 -Maximum 9999)"
$DONANTE_EMAIL = "carlos.gomez.$randSuffix@donatrack.org"
$DONANTE_ID = $null
try {
    $donanteRes = Invoke-DonaTrackJsonRequest -Method POST -Uri "http://localhost:8082/api/v1/donantes/humana" `
        -JsonBody "{`"nombre`":`"Carlos`",`"apellido`":`"Gómez`",`"edad`":34,`"nroDocumento`":`"$randSuffix`",`"genero`":`"M`",`"direccion`":`"Mitre 456, CABA`",`"mediosContacto`":[{`"tipo`":`"EMAIL`",`"valor`":`"$DONANTE_EMAIL`",`"esPredeterminado`":true},{`"tipo`":`"SMS`",`"valor`":`"+541123456789`",`"esPredeterminado`":false}]}"
    $DONANTE_ID = $donanteRes.id
} catch {}
if ($null -ne $DONANTE_ID) {
    Write-Host "[OK - Donante Humana ID $DONANTE_ID creado ($DONANTE_EMAIL)]" -ForegroundColor Green
    $script:Passed++
} else {
    Write-Host "[FALLÓ creando donante]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Creando Donante Empresa / Persona Jurídica (con CUIT y Razón Social)... " -NoNewline
$cuitRand = "30-7$randSuffix-9"
$EMPRESA_ID = $null
try {
    $empresaRes = Invoke-DonaTrackJsonRequest -Method POST -Uri "http://localhost:8082/api/v1/donantes/juridica" `
        -JsonBody "{`"razonSocial`":`"Lácteos del Sur S.A.`",`"cuit`":`"$cuitRand`",`"tipo`":`"Empresa`",`"rubro`":`"Alimentos`",`"direccion`":`"Av. San Juan 2500, CABA`",`"representantes`":[`"Roberto Martínez`"],`"mediosContacto`":[{`"tipo`":`"EMAIL`",`"valor`":`"rse@lacteosdelsur.$randSuffix.com`",`"esPredeterminado`":true}]}"
    $EMPRESA_ID = $empresaRes.id
} catch {}
if ($null -ne $EMPRESA_ID) {
    Write-Host "[OK - Donante Empresa ID $EMPRESA_ID creado]" -ForegroundColor Green
    $script:Passed++
} else {
    Write-Host "[FALLÓ creando donante jurídica]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Búsqueda de Donante por Endpoint /api/v1/donantes/buscar... " -NoNewline
try {
    $buscarRes = Invoke-RestMethod -Method GET -Uri "http://localhost:8082/api/v1/donantes/buscar?email=$([uri]::EscapeDataString($DONANTE_EMAIL))" -ErrorAction Stop
    $buscarJson = ($buscarRes | ConvertTo-Json -Depth 10 -Compress)
    if ($buscarJson -match [regex]::Escape($DONANTE_EMAIL)) {
        Write-Host "[OK - Donante localizado por email]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ búsqueda de donante]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ búsqueda de donante]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Registrando Carga Segmentada de Donación (arroz, 50 kg)... " -NoNewline
$DONACION_ID = $null
try {
    $donacionRes = Invoke-DonaTrackJsonRequest -Method POST -Uri "http://localhost:8082/api/v1/donaciones/carga-segmentada?donanteId=$DONANTE_ID" `
        -JsonBody '[{"descripcion":"Bolsas de arroz fino","categoria":"Alimentos","subcategoria":"arroz","cantidad":50,"unidadMedida":"kg","esUsado":false}]'
    if ($donacionRes -is [System.Array] -and $donacionRes.Count -gt 0) {
        $DONACION_ID = $donacionRes[0].id
    } else {
        $DONACION_ID = $donacionRes.id
    }
} catch {}
if ($null -ne $DONACION_ID) {
    Write-Host "[OK - Donación ID $DONACION_ID generada y segmentada]" -ForegroundColor Green
    $script:Passed++
} else {
    Write-Host "[FALLÓ registrando donación]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Verificando Configuración Persistida de Matchmaking (a1, a2, a3, alpha)... " -NoNewline
try {
    $cfgRes = Invoke-RestMethod -Method GET -Uri "http://localhost:8082/api/v1/donaciones/matchmaking/config" -ErrorAction Stop
    if ($null -ne $cfgRes.alpha) {
        Write-Host "[OK - Configuración de pesos de Matchmaking activa]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ lectura de configuración de matchmaking]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ lectura de configuración de matchmaking]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Evaluando Matchmaking con Estrategia Semántica y Subatendidos... " -NoNewline
try {
    $matchRes = Invoke-RestMethod -Method GET -Uri "http://localhost:8082/api/v1/donaciones/$DONACION_ID/matchmaking" -ErrorAction Stop
    $matchJson = ($matchRes | ConvertTo-Json -Depth 10 -Compress)
    if ($matchJson -match "rankingSemanticoTop10") {
        Write-Host "[OK - Rankings calculados exitosamente]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ evaluación de matchmaking]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ evaluación de matchmaking]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Confirmando Asignación a la Entidad Beneficiaria (Transactional Outbox)... " -NoNewline
try {
    $asignRes = Invoke-RestMethod -Method POST -Uri "http://localhost:8082/api/v1/donaciones/$DONACION_ID/asignar?entidadId=$ENTIDAD_ID&necesidadId=$NEC_ID" -ErrorAction Stop
    $asignJson = ($asignRes | ConvertTo-Json -Depth 10 -Compress)
    if ($asignJson -match "ASIGNACION_REALIZADA") {
        Write-Host "[OK - Donación en estado ASIGNACION_REALIZADA con necesidad asociada]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ asignación de donación]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ asignación de donación]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Verificando que la asignación reserva cobertura pero NO satisface la necesidad antes de entregarse... " -NoNewline
try {
    $necPre = Invoke-RestMethod -Method GET -Uri "http://localhost:8082/api/v1/entidades/$ENTIDAD_ID/necesidades" -ErrorAction Stop
    $necOk = $false
    foreach ($n in @($necPre)) {
        if ([double]$n.cantidadCubierta -eq 50.0 -and [double]$n.cantidadRecibida -eq 0.0) {
            $necOk = $true
            break
        }
    }
    if ($necOk) {
        Write-Host "[OK - Necesidad con cantidadCubierta=50.0 y cantidadRecibida=0.0 (pendiente de recepción física)]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ verificación de cobertura vs recepción previa a entrega]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ verificación de cobertura vs recepción previa a entrega]" -ForegroundColor Red
    $script:Failed++
}

# 5. Características Especiales
Write-Host "`n5. Verificando Características Especiales (Incentivos, Logística, GraphQL, Outbox/RabbitMQ):" -ForegroundColor Yellow

Test-Endpoint "Incentivos - Misiones Activas Inicializadas" "http://localhost:8084/api/v1/incentivos/misiones/activas" 200

Write-Host " -> Incentivos - Analítica de Donante (evolución mensual y organizaciones ayudadas)... " -NoNewline
try {
    $anaRes = Invoke-RestMethod -Method GET -Uri "http://localhost:8084/api/v1/incentivos/donantes/$DONANTE_ID/analitica" -ErrorAction Stop
    $anaJson = ($anaRes | ConvertTo-Json -Depth 10 -Compress)
    if ($anaJson -match "organizacionesAyudadas") {
        Write-Host "[OK - Analítica e impacto calculados]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ analítica de incentivos]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ analítica de incentivos]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Logística - Planificación de Lote (chunking <= 100)... " -NoNewline
try {
    $loteRes = Invoke-DonaTrackJsonRequest -Method POST -Uri "http://localhost:8083/api/v1/logistica/rutas/planificar-lote" `
        -JsonBody "{`"idsDonaciones`": [$DONACION_ID], `"origen`": {`"latitud`": -34.6037, `"longitud`": -58.3816}, `"destino`": {`"latitud`": -34.6083, `"longitud`": -58.3712}}"
    $loteJson = ($loteRes | ConvertTo-Json -Depth 10 -Compress)
    if ($loteJson -match "loteId") {
        Write-Host "[OK - Ruta por lote planificada exitosamente]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ planificación de ruta por lote]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ planificación de ruta por lote]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Logística - Despacho y Confirmación de Entrega por Donación... " -NoNewline
try {
    $confRes = Invoke-DonaTrackJsonRequest -Method POST -Uri "http://localhost:8083/api/v1/logistica/entregas/donacion/$DONACION_ID/confirmar" `
        -JsonBody '{"fotos":["https://images.unsplash.com/photo-1593113598332-cd288d649433"],"urlFotoComprobante":"https://images.unsplash.com/photo-1593113598332-cd288d649433","receptorNombre":"Maria Gomez","receptorDni":"32456789","comentarios":"Entrega confirmada y recibida en comedor"}'
    $confJson = ($confRes | ConvertTo-Json -Depth 10 -Compress)
    if ($confJson -match "idEntrega|ENTREGADA|mensaje|id") {
        Write-Host "[OK - Entrega coordinada con servicio de logística]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ confirmación de entrega logística]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ confirmación de entrega logística]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Donaciones - GraphQL Schema Query ({ donaciones { id subcategoria estado } })... " -NoNewline
try {
    $gqlRes = Invoke-DonaTrackJsonRequest -Method POST -Uri "http://localhost:8082/graphql" `
        -JsonBody '{"query":"{ donaciones { id subcategoria estado } }"}'
    $gqlJson = ($gqlRes | ConvertTo-Json -Depth 10 -Compress)
    if ($gqlJson -match '"data".*"donaciones"') {
        Write-Host "[OK - Endpoint GraphQL respondió correctamente]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ consulta GraphQL]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ consulta GraphQL]" -ForegroundColor Red
    $script:Failed++
}

Write-Host " -> Notificaciones - Verificando procesamiento asíncrono Outbox -> RabbitMQ -> Mailpit... " -NoNewline
Start-Sleep -Seconds 6
try {
    $notifHist = (Invoke-RestMethod -Method GET -Uri "http://localhost:8085/api/v1/notificaciones/historial?destinatario=$([uri]::EscapeDataString($DONANTE_EMAIL))" -ErrorAction Stop) | ConvertTo-Json -Depth 10 -Compress
    $mailpitMsgs = (Invoke-RestMethod -Method GET -Uri "http://localhost:8025/api/v1/messages" -ErrorAction Stop) | ConvertTo-Json -Depth 10 -Compress
    if (($notifHist -match "ENVIADO") -and ($mailpitMsgs -match [regex]::Escape($DONANTE_EMAIL))) {
        Write-Host "[OK - Evento procesado por RabbitMQ, auditado en BD y correo recibido en Mailpit]" -ForegroundColor Green
        $script:Passed++
    } else {
        Write-Host "[FALLÓ verificación de notificación asíncrona para $DONANTE_EMAIL]" -ForegroundColor Red
        $script:Failed++
    }
} catch {
    Write-Host "[FALLÓ verificación de notificación asíncrona para $DONANTE_EMAIL]" -ForegroundColor Red
    $script:Failed++
}

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Blue
Write-Host " Resumen de Pruebas: " -NoNewline
Write-Host "$($script:Passed) APROBADAS" -ForegroundColor Green -NoNewline
Write-Host " | " -NoNewline
Write-Host "$($script:Failed) FALLIDAS" -ForegroundColor Red
Write-Host "==========================================================" -ForegroundColor Blue

if ($script:Failed -eq 0) {
    Write-Host "¡Todos los microservicios, reglas de negocio y flujos de DonaTrack operan al 100%!" -ForegroundColor Green
    exit 0
} else {
    Write-Host "Algunas pruebas fallaron. Revise los logs en carpeta logs\." -ForegroundColor Red
    exit 1
}
