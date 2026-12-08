#!/usr/bin/env bash
set -e

# scripts/docker-all.sh
# Construye todas las imágenes Docker de los microservicios y levanta el stack completo
# en contenedores (Bases de datos, Mensajería, Observabilidad y Microservicios DonaTrack).

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DIR"

if [ -f "$DIR/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    source "$DIR/.env"
    set +a
fi

echo "=========================================================="
echo " Despliegue Integral Contenedorizado - DonaTrack"
echo "=========================================================="

echo "1. Verificando compilación de artefactos JAR..."
./mvnw clean package -DskipTests

echo ""
echo "2. Construyendo imágenes Docker de los microservicios..."
docker build -t donatrack/donaciones-service:latest donaciones-service/
docker build -t donatrack/logistica-service:latest logistica-service/
docker build -t donatrack/incentivos-service:latest incentivos-service/
docker build -t donatrack/notificaciones-service:latest notificaciones-service/
docker build -t donatrack/api-gateway:latest api-gateway/
docker build -t donatrack/frontend-service:latest frontend-service/

echo ""
echo "3. Iniciando ecosistema completo con Docker Compose (Profile: full)..."
docker compose -f docker/docker-compose.yml --profile full up -d --build

echo ""
echo "Esperando inicialización de bases de datos y servicios..."
sleep 4

for i in $(seq 1 20); do
    if docker exec donatrack-postgres pg_isready -U donatrack >/dev/null 2>&1; then
        docker exec -i donatrack-postgres psql -U donatrack -d postgres -q < docker/init-scripts/01-init-databases.sql >/dev/null \
            && docker exec -i donatrack-postgres psql -U donatrack -d donaciones_db -q < docker/init-scripts/02-schema-updates.sql >/dev/null \
            && echo "Bases de datos y esquemas verificados."
        break
    fi
    sleep 1
done

if docker ps --format '{{.Names}}' | grep -q "donatrack-n8n"; then
    for i in $(seq 1 15); do
        if curl -sf "http://localhost:5678/healthz" >/dev/null 2>&1; then
            if ! docker exec donatrack-n8n n8n list:workflow 2>/dev/null | grep -qi "Insignias"; then
                docker exec donatrack-n8n sh -c '
                    if [ -f /opt/donatrack-n8n/workflow-difusion-insignias.json ]; then
                        printf "["; cat /opt/donatrack-n8n/workflow-difusion-insignias.json; printf "]"
                    fi > /tmp/donatrack-wf.json && \
                    n8n import:workflow --input=/tmp/donatrack-wf.json >/dev/null 2>&1 && \
                    n8n update:workflow --all --active=true >/dev/null 2>&1
                ' && docker restart donatrack-n8n >/dev/null 2>&1 || true
            fi
            break
        fi
        sleep 1
    done
fi

if [ -n "${GOOGLE_CLIENT_ID:-}" ] && [ -n "${GOOGLE_CLIENT_SECRET:-}" ] && [ -x "$DIR/scripts/configure-keycloak-google.sh" ]; then
    "$DIR/scripts/configure-keycloak-google.sh" || true
fi

echo ""
docker compose -f docker/docker-compose.yml --profile full ps

echo ""
echo "=========================================================="
echo " Stack Completo DonaTrack Operativo en Docker:"
echo " - Portal Web:            http://localhost:8086"
echo " - API Gateway:           http://localhost:8080"
echo " - Prometheus:            http://localhost:9090/targets  |  http://localhost:9090/graph?g0.expr=up&g0.tab=1"
echo " - Grafana:               http://localhost:3000 (admin/admin)"
echo " - n8n Webhooks:          http://localhost:5678 (Workflow CU-55 activo en /webhook/insignias)"
echo " - RabbitMQ UI:           http://localhost:15672 (donatrack/donatrack_password)"
echo " - Mailpit Web:           http://localhost:8025"
echo " - Keycloak Admin:        http://localhost:8081 (admin/admin)"
echo ""
echo "Para detener el stack ejecute: ./scripts/infra-down.sh"
echo "=========================================================="
