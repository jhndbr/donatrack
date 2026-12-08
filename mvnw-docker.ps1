# ==============================================================================
# mvnw-docker.ps1 — Helper para compilar DonaTrack usando contenedor Docker JDK 21
# Evita necesitar instalar el JDK 21 completo en Windows.
# Uso: .\mvnw-docker.ps1 clean package -DskipTests
# ==============================================================================
$ErrorActionPreference = "Stop"

$m2Dir = Join-Path $env:USERPROFILE ".m2"
if (-not (Test-Path $m2Dir)) {
    New-Item -ItemType Directory -Path $m2Dir | Out-Null
}

$workDir = (Get-Location).Path

docker run --rm `
    -v "${workDir}:/app" `
    -v "${m2Dir}:/var/maven/.m2" `
    -e "MAVEN_CONFIG=/var/maven/.m2" `
    -e "HOME=/var/maven" `
    -w /app `
    maven:3.9.6-eclipse-temurin-21 mvn @args

exit $LASTEXITCODE
