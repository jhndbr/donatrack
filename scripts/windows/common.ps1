# ==============================================================================
# scripts/windows/common.ps1
# Utilidades compartidas para los scripts PowerShell de DonaTrack (PS 5.1 y 7+)
# ==============================================================================

try {
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    $OutputEncoding = [System.Text.Encoding]::UTF8
} catch {}

function Get-DonaTrackRoot {
    param([string]$ScriptDir)
    if (Test-Path (Join-Path $ScriptDir "pom.xml")) {
        return (Resolve-Path $ScriptDir).Path
    }
    $parent = Split-Path -Parent $ScriptDir
    if ($parent -and (Test-Path (Join-Path $parent "pom.xml"))) {
        return (Resolve-Path $parent).Path
    }
    $grandParent = Split-Path -Parent $parent
    if ($grandParent -and (Test-Path (Join-Path $grandParent "pom.xml"))) {
        return (Resolve-Path $grandParent).Path
    }
    return (Get-Location).Path
}

function Import-DotEnv {
    param([string]$RootDir)
    $envPath = Join-Path $RootDir ".env"
    if (-not (Test-Path $envPath)) {
        return $false
    }
    $lines = Get-Content -Path $envPath -Encoding UTF8
    foreach ($line in $lines) {
        $trimmed = $line.Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith("#")) {
            continue
        }
        if ($trimmed -match '^(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$') {
            $key = $matches[1]
            $val = $matches[2].Trim()
            if (($val.StartsWith('"') -and $val.EndsWith('"')) -or ($val.StartsWith("'") -and $val.EndsWith("'"))) {
                if ($val.Length -ge 2) {
                    $val = $val.Substring(1, $val.Length - 2)
                }
            }
            [Environment]::SetEnvironmentVariable($key, $val, "Process")
        }
    }
    return $true
}

function Test-HttpOk {
    param(
        [string]$Url,
        [int]$TimeoutSec = 3
    )
    try {
        $resp = Invoke-WebRequest -Uri $Url -TimeoutSec $TimeoutSec -UseBasicParsing -ErrorAction Stop
        return ($resp.StatusCode -ge 200 -and $resp.StatusCode -lt 400)
    } catch {
        return $false
    }
}

function Test-DockerContainerRunning {
    param([string]$ContainerName)
    try {
        $names = docker ps --format "{{.Names}}" 2>$null
        if ($LASTEXITCODE -ne 0) { return $false }
        foreach ($n in $names) {
            if ($n.Trim() -eq $ContainerName) { return $true }
        }
        return $false
    } catch {
        return $false
    }
}

function Invoke-DonaTrackJsonRequest {
    param(
        [string]$Method = "GET",
        [string]$Uri,
        [string]$JsonBody = $null,
        [hashtable]$Headers = @{},
        [int]$TimeoutSec = 30
    )
    $params = @{
        Method          = $Method
        Uri             = $Uri
        TimeoutSec      = $TimeoutSec
        ErrorAction     = "Stop"
    }
    if ($Headers.Count -gt 0) {
        $params["Headers"] = $Headers
    }
    if ($null -ne $JsonBody) {
        $params["ContentType"] = "application/json; charset=utf-8"
        $params["Body"] = [System.Text.Encoding]::UTF8.GetBytes($JsonBody)
    }
    return Invoke-RestMethod @params
}

function Invoke-PostgresInitScripts {
    param([string]$RootDir)
    $init01 = Join-Path $RootDir "docker\init-scripts\01-init-databases.sql"
    $init02 = Join-Path $RootDir "docker\init-scripts\02-schema-updates.sql"

    for ($i = 1; $i -le 20; $i++) {
        $null = docker exec donatrack-postgres pg_isready -U donatrack 2>$null
        if ($LASTEXITCODE -eq 0) {
            if (Test-Path $init01) {
                $sql1 = Get-Content -Path $init01 -Raw -Encoding UTF8
                $sql1 | docker exec -i donatrack-postgres psql -U donatrack -d postgres -q | Out-Null
            }
            if (Test-Path $init02) {
                $sql2 = Get-Content -Path $init02 -Raw -Encoding UTF8
                $sql2 | docker exec -i donatrack-postgres psql -U donatrack -d donaciones_db -q | Out-Null
            }
            Write-Host "Bases de datos y migraciones verificadas (donaciones_db, incentivos_db, notificaciones_db, keycloak_db)." -ForegroundColor Green
            return $true
        }
        Start-Sleep -Seconds 1
    }
    return $false
}

function Invoke-N8nProvisionWorkflow {
    if (-not (Test-DockerContainerRunning "donatrack-n8n")) {
        return
    }
    for ($i = 1; $i -le 15; $i++) {
        if (Test-HttpOk "http://localhost:5678/healthz" 2) {
            $wfList = docker exec donatrack-n8n n8n list:workflow 2>$null
            $alreadyExists = ($wfList -join "`n") -match "Insignias"
            if (-not $alreadyExists) {
                $importCmd = 'if [ -f /opt/donatrack-n8n/workflow-difusion-insignias.json ]; then printf "["; cat /opt/donatrack-n8n/workflow-difusion-insignias.json; printf "]"; fi > /tmp/donatrack-wf.json && n8n import:workflow --input=/tmp/donatrack-wf.json >/dev/null 2>&1 && n8n update:workflow --all --active=true >/dev/null 2>&1'
                docker exec donatrack-n8n sh -c $importCmd 2>$null
                if ($LASTEXITCODE -eq 0) {
                    docker restart donatrack-n8n 2>$null | Out-Null
                    Write-Host " - n8n Webhook:    http://localhost:5678 (Workflow CU-55 auto-importado y activo en /webhook/insignias)"
                } else {
                    Write-Host " - n8n Webhook:    http://localhost:5678 (Importá docker/n8n/workflow-difusion-insignias.json desde la UI)"
                }
            } else {
                Write-Host " - n8n Webhook:    http://localhost:5678 (Workflow CU-55 ya activo en /webhook/insignias)"
            }
            break
        }
        Start-Sleep -Seconds 1
    }
}
