# ==============================================================================
# scripts/windows/configure-keycloak-google.ps1
# Configura automáticamente el Identity Provider "google" en el realm "donatrack"
# de Keycloak leyendo GOOGLE_CLIENT_ID y GOOGLE_CLIENT_SECRET desde .env o entorno.
# Además crea/asigna un flujo "first-broker-google-direct" sin la pantalla
# "Review Profile" de Keycloak, para que el onboarding lo maneje DonaTrack con
# su propio diseño (/registro/completar-sso).
# ==============================================================================
$ErrorActionPreference = "Stop"

. "$PSScriptRoot\common.ps1"
$RootDir = Get-DonaTrackRoot $PSScriptRoot
$null = Import-DotEnv $RootDir

$KeycloakUrl  = if ($env:KEYCLOAK_PUBLIC_URL)   { $env:KEYCLOAK_PUBLIC_URL }   else { "http://localhost:8081" }
$Realm        = if ($env:KEYCLOAK_REALM)        { $env:KEYCLOAK_REALM }        else { "donatrack" }
$AdminUser    = if ($env:KEYCLOAK_ADMIN_USER)   { $env:KEYCLOAK_ADMIN_USER }   else { "admin" }
$AdminPass    = if ($env:KEYCLOAK_ADMIN_PASSWORD) { $env:KEYCLOAK_ADMIN_PASSWORD } else { "admin" }
$GoogleCid    = $env:GOOGLE_CLIENT_ID
$GoogleSecret = $env:GOOGLE_CLIENT_SECRET
$FlowAlias    = "first-broker-google-direct"

if ([string]::IsNullOrWhiteSpace($GoogleCid) -or [string]::IsNullOrWhiteSpace($GoogleSecret)) {
    Write-Host "[Keycloak Google SSO] GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET no definidos en .env — omitiendo configuración automática de Google IdP."
    exit 0
}

# Esperar a que Keycloak responda
for ($i = 1; $i -le 30; $i++) {
    if (Test-HttpOk "$KeycloakUrl/realms/$Realm" 2) {
        break
    }
    Start-Sleep -Seconds 1
}

# Obtener token admin
$adminToken = $null
try {
    $tokenResp = Invoke-RestMethod -Method POST `
        -Uri "$KeycloakUrl/realms/master/protocol/openid-connect/token" `
        -ContentType "application/x-www-form-urlencoded" `
        -Body @{
            client_id  = "admin-cli"
            grant_type = "password"
            username   = $AdminUser
            password   = $AdminPass
        } -ErrorAction Stop
    $adminToken = $tokenResp.access_token
} catch {
    $adminToken = $null
}

if ([string]::IsNullOrWhiteSpace($adminToken)) {
    Write-Host "[Keycloak Google SSO] No se pudo obtener token admin de Keycloak en $KeycloakUrl." -ForegroundColor Red
    exit 1
}

$authHeaders = @{ Authorization = "Bearer $adminToken" }

# 1. Crear flujo sin "Review Profile" (copia de "first broker login")
$flowExists = $false
try {
    $flows = Invoke-RestMethod -Method GET -Uri "$KeycloakUrl/admin/realms/$Realm/authentication/flows" -Headers $authHeaders -ErrorAction Stop
    foreach ($f in $flows) {
        if ($f.alias -eq $FlowAlias) {
            $flowExists = $true
            break
        }
    }
} catch {}

if (-not $flowExists) {
    try {
        $copyBody = (@{ newName = $FlowAlias } | ConvertTo-Json -Compress)
        $null = Invoke-DonaTrackJsonRequest -Method POST `
            -Uri "$KeycloakUrl/admin/realms/$Realm/authentication/flows/first%20broker%20login/copy" `
            -Headers $authHeaders `
            -JsonBody $copyBody
    } catch {}
}

# Deshabilitar "Review Profile" (idp-review-profile) en nuestro flujo
try {
    $executions = Invoke-RestMethod -Method GET -Uri "$KeycloakUrl/admin/realms/$Realm/authentication/flows/$FlowAlias/executions" -Headers $authHeaders -ErrorAction Stop
    foreach ($ex in $executions) {
        if ($ex.providerId -eq "idp-review-profile") {
            $ex.requirement = "DISABLED"
            $reviewBody = ($ex | ConvertTo-Json -Depth 10 -Compress)
            $null = Invoke-DonaTrackJsonRequest -Method PUT `
                -Uri "$KeycloakUrl/admin/realms/$Realm/authentication/flows/$FlowAlias/executions" `
                -Headers $authHeaders `
                -JsonBody $reviewBody
            Write-Host "[Keycloak Google SSO] Paso 'Review Profile' desactivado en flujo '$FlowAlias' (onboarding nativo en DonaTrack)."
            break
        }
    }
} catch {}

# 2. Crear o actualizar Identity Provider 'google'
$idpPayload = @{
    alias                     = "google"
    displayName               = "Google"
    providerId                = "google"
    enabled                   = $true
    trustEmail                = $true
    storeToken                = $false
    addReadTokenRoleOnCreate  = $false
    firstBrokerLoginFlowAlias = $FlowAlias
    config                    = @{
        clientId     = $GoogleCid
        clientSecret = $GoogleSecret
        defaultScope = "openid profile email"
        syncMode     = "IMPORT"
        prompt       = "select_account"
    }
} | ConvertTo-Json -Depth 10 -Compress

$idpExists = $false
try {
    $null = Invoke-RestMethod -Method GET -Uri "$KeycloakUrl/admin/realms/$Realm/identity-provider/instances/google" -Headers $authHeaders -ErrorAction Stop
    $idpExists = $true
} catch {
    $idpExists = $false
}

if ($idpExists) {
    $null = Invoke-DonaTrackJsonRequest -Method PUT `
        -Uri "$KeycloakUrl/admin/realms/$Realm/identity-provider/instances/google" `
        -Headers $authHeaders `
        -JsonBody $idpPayload
    Write-Host "[Keycloak Google SSO] Identity Provider 'google' actualizado en realm '$Realm' (flujo directo + selector de cuenta Google)."
} else {
    $null = Invoke-DonaTrackJsonRequest -Method POST `
        -Uri "$KeycloakUrl/admin/realms/$Realm/identity-provider/instances" `
        -Headers $authHeaders `
        -JsonBody $idpPayload
    Write-Host "[Keycloak Google SSO] Identity Provider 'google' creado y habilitado en realm '$Realm' (flujo directo + selector de cuenta Google)."
}

# 3. Habilitar post_logout_redirect_uri en donatrack-client para Single Logout OIDC limpio
try {
    $clients = Invoke-RestMethod -Method GET -Uri "$KeycloakUrl/admin/realms/$Realm/clients?clientId=donatrack-client" -Headers $authHeaders -ErrorAction Stop
    if ($clients -and $clients.Count -gt 0) {
        $c = $clients[0]
        if ($null -eq $c.attributes) {
            $c | Add-Member -NotePropertyName "attributes" -NotePropertyValue (New-Object PSObject) -Force
        }
        $c.attributes | Add-Member -NotePropertyName "post.logout.redirect.uris" -NotePropertyValue "+" -Force
        $clientBody = ($c | ConvertTo-Json -Depth 10 -Compress)
        $null = Invoke-DonaTrackJsonRequest -Method PUT `
            -Uri "$KeycloakUrl/admin/realms/$Realm/clients/$($c.id)" `
            -Headers $authHeaders `
            -JsonBody $clientBody
        Write-Host "[Keycloak Google SSO] Single Logout (post.logout.redirect.uris) habilitado en donatrack-client."
    }
} catch {}
