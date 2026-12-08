#!/usr/bin/env bash
set -e

# scripts/infra-up.sh
# Levanta la infraestructura de soporte de DonaTrack (PostgreSQL, MongoDB, RabbitMQ, Mailpit, Keycloak)
# Opcional: soporta perfiles de observabilidad y nube (--profile full o --profile observability)

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DIR"

if [ -f "$DIR/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    source "$DIR/.env"
    set +a
fi

echo "=========================================================="
echo " Levantar Infraestructura Docker - DonaTrack"
echo "=========================================================="

# Permite pasar --profile <perfil> antes de "up -d" y cualquier otro flag después
COMPOSE_GLOBAL_ARGS=()
COMPOSE_UP_ARGS=()
while [ $# -gt 0 ]; do
    case "$1" in
        --profile)
            COMPOSE_GLOBAL_ARGS+=("$1" "${2:-}")
            shift 2 || shift
            ;;
        --profile=*)
            COMPOSE_GLOBAL_ARGS+=("$1")
            shift
            ;;
        *)
            COMPOSE_UP_ARGS+=("$1")
            shift
            ;;
    esac
done

docker compose -f docker/docker-compose.yml "${COMPOSE_GLOBAL_ARGS[@]}" up -d "${COMPOSE_UP_ARGS[@]}"

echo ""
echo "Esperando que los servicios alcancen estado saludable..."
sleep 3

# El init-script de Postgres solo corre al crear el volumen por primera vez.
# Se re-aplica aquí (es idempotente) para crear bases nuevas en volúmenes existentes.
for i in $(seq 1 20); do
    if docker exec donatrack-postgres pg_isready -U donatrack >/dev/null 2>&1; then
        docker exec -i donatrack-postgres psql -U donatrack -d postgres -q < docker/init-scripts/01-init-databases.sql >/dev/null \
            && docker exec -i donatrack-postgres psql -U donatrack -d donaciones_db -q < docker/init-scripts/02-schema-updates.sql >/dev/null \
            && echo "Bases de datos y migraciones verificadas (donaciones_db, incentivos_db, notificaciones_db, keycloak_db)."
        break
    fi
    sleep 1
done

echo ""
docker compose -f docker/docker-compose.yml ps

echo ""
echo "Infraestructura iniciada correctamente:"
echo " - PostgreSQL:     localhost:5432 (donaciones_db, incentivos_db, notificaciones_db, keycloak_db)"
echo " - MongoDB:        localhost:27017 (logistica_db)"
echo " - RabbitMQ:       localhost:5672 (AMQP) | UI: http://localhost:15672 (donatrack/donatrack_password)"
echo " - Mailpit Web:    http://localhost:8025 (SMTP :1025)"
echo " - Keycloak Admin: http://localhost:8081 (admin/admin)"

if [ -n "${GOOGLE_CLIENT_ID:-}" ] && [ -n "${GOOGLE_CLIENT_SECRET:-}" ] && [ -x "$DIR/scripts/configure-keycloak-google.sh" ]; then
    "$DIR/scripts/configure-keycloak-google.sh" || true
fi

if docker ps --format '{{.Names}}' | grep -q "donatrack-prometheus"; then
    echo " - Prometheus:     http://localhost:9090/targets  |  Gráfica rápida: http://localhost:9090/graph?g0.expr=up&g0.tab=1"
fi
if docker ps --format '{{.Names}}' | grep -q "donatrack-grafana"; then
    echo " - Grafana:        http://localhost:3000 (admin/admin -> Dashboard 'DonaTrack — Observabilidad de Microservicios')"
fi
if docker ps --format '{{.Names}}' | grep -q "donatrack-n8n"; then
    # Auto-provisionar el workflow CU-55 de difusión de insignias si todavía no existe en n8n
    for i in $(seq 1 15); do
        if curl -sf "http://localhost:5678/healthz" >/dev/null 2>&1; then
            if ! docker exec donatrack-n8n n8n list:workflow 2>/dev/null | grep -qi "Insignias"; then
                docker exec donatrack-n8n sh -c '
                    if [ -f /opt/donatrack-n8n/workflow-difusion-insignias.json ]; then
                        printf "["; cat /opt/donatrack-n8n/workflow-difusion-insignias.json; printf "]"
                    fi > /tmp/donatrack-wf.json && \
                    n8n import:workflow --input=/tmp/donatrack-wf.json >/dev/null 2>&1 && \
                    n8n update:workflow --all --active=true >/dev/null 2>&1
                ' && docker restart donatrack-n8n >/dev/null 2>&1 \
                  && echo " - n8n Webhook:    http://localhost:5678 (Workflow CU-55 auto-importado y activo en /webhook/insignias)" \
                  || echo " - n8n Webhook:    http://localhost:5678 (Importá docker/n8n/workflow-difusion-insignias.json desde la UI)"
            else
                echo " - n8n Webhook:    http://localhost:5678 (Workflow CU-55 ya activo en /webhook/insignias)"
            fi
            break
        fi
        sleep 1
    done
fi

echo ""
echo "Tip: Para levantar con Observabilidad y Automatización completas:"
echo "     ./scripts/infra-up.sh --profile observability"
echo "Tip: Para levantar todo el ecosistema (microservicios en contenedores):"
echo "     ./scripts/infra-up.sh --profile full"
echo "=========================================================="
