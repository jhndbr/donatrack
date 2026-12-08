#!/usr/bin/env bash
# ==============================================================================
# donatrack.sh — Consola interactiva unificada para gestionar DonaTrack
# Ubicación: raíz del proyecto (./donatrack.sh)
#
# Uso interactivo:
#   ./donatrack.sh
#
# Uso directo por subcomando (opcional):
#   ./donatrack.sh status | up | docker | seed | down | clean | build | test | e2e | urls | help
# ==============================================================================

set -uo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR"

# Colores ANSI (desactivados automáticamente si no es TTY)
if [ -t 1 ]; then
    BOLD='\033[1m'
    DIM='\033[2m'
    RED='\033[0;31m'
    GREEN='\033[0;32m'
    YELLOW='\033[1;33m'
    BLUE='\033[0;34m'
    CYAN='\033[0;36m'
    NC='\033[0m'
else
    BOLD='' DIM='' RED='' GREEN='' YELLOW='' BLUE='' CYAN='' NC=''
fi

# ------------------------------------------------------------------------------
# Helpers de estado y UI
# ------------------------------------------------------------------------------
check_http() {
    curl -sf --max-time 3 "$1" >/dev/null 2>&1
}

check_container() {
    docker ps --format '{{.Names}}' 2>/dev/null | grep -qx "$1"
}

badge_up_down() {
    if [ "$1" -eq 0 ]; then
        printf "${GREEN}● UP  ${NC}"
    else
        printf "${RED}○ DOWN${NC}"
    fi
}

print_status_panel() {
    local st_pg st_mg st_rmq st_kc st_mp st_prom st_graf st_n8n
    local st_gw st_don st_log st_inc st_not st_fe

    check_container "donatrack-postgres"; st_pg=$?
    check_container "donatrack-mongo"; st_mg=$?
    check_container "donatrack-rabbitmq"; st_rmq=$?
    check_container "donatrack-keycloak"; st_kc=$?
    check_container "donatrack-mailpit"; st_mp=$?
    check_container "donatrack-prometheus"; st_prom=$?
    check_container "donatrack-grafana"; st_graf=$?
    check_container "donatrack-n8n"; st_n8n=$?

    check_http "http://localhost:8080/actuator/health"; st_gw=$?
    check_http "http://localhost:8086/login"; st_fe=$?
    if check_http "http://localhost:8082/actuator/health" || check_container "donatrack-donaciones-service"; then st_don=0; else st_don=1; fi
    if check_http "http://localhost:8083/actuator/health" || check_container "donatrack-logistica-service"; then st_log=0; else st_log=1; fi
    if check_http "http://localhost:8084/actuator/health" || check_container "donatrack-incentivos-service"; then st_inc=0; else st_inc=1; fi
    if check_http "http://localhost:8085/actuator/health" || check_container "donatrack-notificaciones-service"; then st_not=0; else st_not=1; fi

    echo -e "${BOLD}${CYAN}════════════════════════════════════════════════════════════════════${NC}"
    echo -e "${BOLD}${CYAN}  DonaTrack — Gestor Interactivo de Proyecto (TP Anual DDSI 2026)   ${NC}"
    echo -e "${BOLD}${CYAN}════════════════════════════════════════════════════════════════════${NC}"
    printf "  ${BOLD}Infraestructura:${NC}  PG %b  Mongo %b  Rabbit %b  Keycloak %b  Mailpit %b\n" \
        "$(badge_up_down $st_pg)" "$(badge_up_down $st_mg)" "$(badge_up_down $st_rmq)" "$(badge_up_down $st_kc)" "$(badge_up_down $st_mp)"
    printf "  ${BOLD}Observabilidad: ${NC}  Prometheus %b  Grafana %b  n8n %b\n" \
        "$(badge_up_down $st_prom)" "$(badge_up_down $st_graf)" "$(badge_up_down $st_n8n)"
    printf "  ${BOLD}Microservicios: ${NC}  GW %b  Don %b  Log %b  Inc %b  Notif %b  Web %b\n" \
        "$(badge_up_down $st_gw)" "$(badge_up_down $st_don)" "$(badge_up_down $st_log)" "$(badge_up_down $st_inc)" "$(badge_up_down $st_not)" "$(badge_up_down $st_fe)"
    echo -e "${DIM}────────────────────────────────────────────────────────────────────${NC}"
}

pause() {
    echo ""
    read -r -p "Presioná Enter para volver al menú..." _
}

run_step() {
    local label="$1"
    shift
    echo -e "\n${BLUE}▶ ${label}${NC}"
    if "$@"; then
        echo -e "${GREEN}✔ Completado: ${label}${NC}"
        return 0
    else
        local rc=$?
        echo -e "${RED}✘ Error (código ${rc}) ejecutando: ${label}${NC}"
        return "$rc"
    fi
}

wait_for_gateway() {
    echo -e "${YELLOW}Esperando a que API Gateway (:8080) y Portal Web (:8086) estén listos...${NC}"
    for i in $(seq 1 90); do
        if check_http "http://localhost:8080/actuator/health" && check_http "http://localhost:8086/login"; then
            echo -e "\n${GREEN}✔ Servicios listos.${NC}"
            return 0
        fi
        printf "."
        sleep 1
    done
    echo -e "\n${YELLOW}⚠ Tiempo de espera agotado; revisá logs o docker compose ps.${NC}"
    return 1
}

# ------------------------------------------------------------------------------
# Acciones principales
# ------------------------------------------------------------------------------
action_urls() {
    echo -e "\n${BOLD}${CYAN}URLs de Acceso del Ecosistema DonaTrack${NC}"
    echo -e "  ${BOLD}Portal Web (SSR):${NC}       http://localhost:8086"
    echo -e "  ${BOLD}API Gateway:${NC}            http://localhost:8080"
    echo -e "  ${BOLD}GraphiQL (GraphQL):${NC}     http://localhost:8082/graphiql  (o vía Gateway /graphql)"
    echo -e "  ${BOLD}Grafana Dashboards:${NC}     http://localhost:3000           (admin / admin)"
    echo -e "  ${BOLD}Prometheus Targets:${NC}     http://localhost:9090/targets   (o /graph?g0.expr=up&g0.tab=1)"
    echo -e "  ${BOLD}RabbitMQ Management:${NC}    http://localhost:15672          (donatrack / donatrack_password)"
    echo -e "  ${BOLD}Mailpit (Correos):${NC}      http://localhost:8025"
    echo -e "  ${BOLD}Keycloak (SSO/OIDC):${NC}    http://localhost:8081           (admin / admin)"
    echo -e "  ${BOLD}n8n (Automatización):${NC}   http://localhost:5678           (Webhook CU-55: /webhook/insignias)"
    echo ""
    echo -e "${BOLD}${CYAN}Cuentas Demo (Login en http://localhost:8086/login)${NC}"
    echo -e "  • ${BOLD}Administrador:${NC}        admin / admin123"
    echo -e "  • ${BOLD}Donante (Humana):${NC}     juan.donante@example.com / donante123"
    echo -e "  • ${BOLD}Donante (Seeder):${NC}     maria.fernandez@donatrack.org / donante123"
    echo -e "  • ${BOLD}Donante (Empresa):${NC}    rse@molinos.com.ar / empresa123"
    echo -e "  • ${BOLD}Entidad Beneficiaria:${NC} esperanza@comedor.org / comedor123"
    echo -e "  • ${BOLD}Chofer Flota:${NC}         chofer / chofer123"
}

action_hybrid_full_up() {
    run_step "Levantando Infraestructura + Observabilidad (Prometheus, Grafana, n8n)" \
        bash scripts/infra-up.sh --profile observability || return 1

    if [ -f "$ROOT_DIR/.services.pid" ]; then
        echo -e "${YELLOW}Deteniendo microservicios locales previos para reiniciar limpio...${NC}"
        bash scripts/services-down.sh || true
    fi

    run_step "Compilando microservicios (sin tests para arranque rápido)" \
        ./mvnw package -DskipTests || return 1

    run_step "Iniciando los 6 microservicios locales" \
        bash scripts/services-up.sh || return 1

    run_step "Ejecutando Seeder con productos e imágenes reales" \
        bash scripts/seed-demo.sh || return 1

    action_urls
}

action_docker_full_up() {
    echo -e "${YELLOW}Deteniendo posibles procesos Java locales para evitar conflicto de puertos...${NC}"
    bash scripts/services-down.sh >/dev/null 2>&1 || true

    run_step "Compilando y levantando TODO el ecosistema en Docker (Profile: full)" \
        bash scripts/docker-all.sh || return 1

    if wait_for_gateway; then
        run_step "Ejecutando Seeder con productos e imágenes reales" \
            bash scripts/seed-demo.sh || return 1
    fi

    action_urls
}

action_clean_reset() {
    echo -e "\n${RED}${BOLD}ATENCIÓN:${NC} Esto detendrá todos los servicios y ${RED}ELIMINARÁ todos los datos${NC} de PostgreSQL y MongoDB."
    read -r -p "¿Confirmás reinicio limpio desde cero? [s/N]: " confirm
    if [[ ! "$confirm" =~ ^[sSyY]$ ]]; then
        echo "Operación cancelada."
        return 0
    fi
    bash scripts/services-down.sh >/dev/null 2>&1 || true
    run_step "Limpiando contenedores y volúmenes" bash scripts/infra-clean.sh || return 1

    echo ""
    echo "¿Cómo querés volver a levantar el sistema?"
    echo "  1) Modo Híbrido + Observabilidad + Seeder (más rápido)"
    echo "  2) Todo en Docker Full + Observabilidad + Seeder"
    echo "  3) Dejar apagado y limpio"
    read -r -p "Elegí una opción [1-3]: " mode
    case "$mode" in
        1) action_hybrid_full_up ;;
        2) action_docker_full_up ;;
        *) echo -e "${GREEN}Entorno limpio y detenido.${NC}" ;;
    esac
}

action_restart_services() {
    run_step "Deteniendo microservicios locales" bash scripts/services-down.sh || true
    read -r -p "¿Recompilar JARs antes de iniciar? [s/N]: " recompile
    if [[ "$recompile" =~ ^[sSyY]$ ]]; then
        run_step "Compilando artefactos JAR" ./mvnw package -DskipTests || return 1
    fi
    run_step "Iniciando microservicios locales" bash scripts/services-up.sh
}

action_maven_tests() {
    echo ""
    echo "  1) Todos los módulos (./mvnw test)"
    echo "  2) donaciones-service"
    echo "  3) logistica-service"
    echo "  4) incentivos-service"
    echo "  5) notificaciones-service"
    echo "  6) api-gateway"
    echo "  7) frontend-service"
    read -r -p "Elegí qué tests ejecutar [1-7]: " mod
    case "$mod" in
        1) run_step "Tests completos del proyecto" ./mvnw test ;;
        2) run_step "Tests donaciones-service" ./mvnw -pl donaciones-service test ;;
        3) run_step "Tests logistica-service" ./mvnw -pl logistica-service test ;;
        4) run_step "Tests incentivos-service" ./mvnw -pl incentivos-service test ;;
        5) run_step "Tests notificaciones-service" ./mvnw -pl notificaciones-service test ;;
        6) run_step "Tests api-gateway" ./mvnw -pl api-gateway test ;;
        7) run_step "Tests frontend-service" ./mvnw -pl frontend-service test ;;
        *) echo "Opción cancelada." ;;
    esac
}

action_view_logs() {
    echo ""
    echo "  Logs locales (carpeta logs/):"
    echo "    1) frontend-service      4) incentivos-service"
    echo "    2) donaciones-service    5) notificaciones-service"
    echo "    3) logistica-service     6) api-gateway"
    echo "  Logs Docker:"
    echo "    7) Todos los contenedores Docker (compose logs -f)"
    echo "    8) Prometheus / Grafana"
    read -r -p "Elegí log a seguir (Ctrl+C para volver al menú) [1-8]: " lg
    local trap_cmd='echo -e "\nVolviendo al menú..."'
    trap "$trap_cmd" INT
    case "$lg" in
        1) tail -n 80 -f logs/frontend-service.log ;;
        2) tail -n 80 -f logs/donaciones-service.log ;;
        3) tail -n 80 -f logs/logistica-service.log ;;
        4) tail -n 80 -f logs/incentivos-service.log ;;
        5) tail -n 80 -f logs/notificaciones-service.log ;;
        6) tail -n 80 -f logs/api-gateway.log ;;
        7) docker compose -f docker/docker-compose.yml --profile full logs -f --tail=50 ;;
        8) docker compose -f docker/docker-compose.yml --profile observability logs -f --tail=50 prometheus grafana ;;
        *) echo "Opción cancelada." ;;
    esac
    trap - INT
}

action_down_all() {
    run_step "Deteniendo microservicios locales" bash scripts/services-down.sh || true
    run_step "Deteniendo infraestructura y contenedores Docker" bash scripts/infra-down.sh || true
}

print_help() {
    cat <<EOF
Uso: ./donatrack.sh [comando]

Sin argumentos abre el menú interactivo completo.

Comandos directos:
  status   Muestra el estado en vivo de infraestructura, observabilidad y microservicios
  up       Levanta Infra + Observabilidad (Docker) + Microservicios locales + Seeder
  docker   Compila y levanta TODO el ecosistema en Docker Full + Seeder
  seed     Ejecuta el seeder con datos y fotografías reales de productos
  build    Compila e instala todos los módulos Maven
  test     Ejecuta la suite de tests Maven completa
  e2e      Ejecuta las pruebas E2E en vivo (scripts/test-e2e.sh)
  down     Detiene microservicios locales y todos los contenedores Docker
  clean    Elimina contenedores y volúmenes (reinicio de bases de datos)
  urls     Muestra enlaces de acceso y credenciales demo
  help     Muestra esta ayuda
EOF
}

# ------------------------------------------------------------------------------
# Modo directo (si se pasa argumento por CLI)
# ------------------------------------------------------------------------------
if [ $# -gt 0 ]; then
    case "$1" in
        status) print_status_panel ;;
        up)     action_hybrid_full_up ;;
        docker) action_docker_full_up ;;
        seed)   run_step "Ejecutando Seeder" bash scripts/seed-demo.sh ;;
        build)  run_step "Compilando proyecto" bash scripts/build.sh ;;
        test)   run_step "Ejecutando ./mvnw test" ./mvnw test ;;
        e2e)    run_step "Ejecutando tests E2E" bash scripts/test-e2e.sh ;;
        down)   action_down_all ;;
        clean)  action_clean_reset ;;
        urls)   action_urls ;;
        help|-h|--help) print_help ;;
        *)
            echo -e "${RED}Comando desconocido: $1${NC}"
            print_help
            exit 1
            ;;
    esac
    exit $?
fi

# ------------------------------------------------------------------------------
# Bucle del menú interactivo
# ------------------------------------------------------------------------------
while true; do
    clear 2>/dev/null || true
    print_status_panel
    echo ""
    echo -e "  ${BOLD}${GREEN}ARRANQUE RÁPIDO (TODO EN UNO)${NC}"
    echo -e "    ${BOLD}1)${NC} Levantar TODO Híbrido + Observabilidad + Seeder  ${DIM}(Recomendado dev)${NC}"
    echo -e "    ${BOLD}2)${NC} Levantar TODO en Docker Full + Observabilidad + Seeder"
    echo -e "    ${BOLD}3)${NC} Reinicio limpio desde cero (borrar BD + levantar + seeder)"
    echo ""
    echo -e "  ${BOLD}${BLUE}INFRAESTRUCTURA Y OBSERVABILIDAD (Docker)${NC}"
    echo -e "    ${BOLD}4)${NC} Levantar Infra base (Postgres, Mongo, RabbitMQ, Keycloak, Mailpit)"
    echo -e "    ${BOLD}5)${NC} Levantar Infra + Observabilidad (+ Prometheus, Grafana, n8n)"
    echo -e "    ${BOLD}6)${NC} Detener contenedores Docker          ${BOLD}7)${NC} Limpiar volúmenes (reset BD)"
    echo ""
    echo -e "  ${BOLD}${YELLOW}MICROSERVICIOS LOCALES Y COMPILACIÓN${NC}"
    echo -e "    ${BOLD}8)${NC} Compilar todo (scripts/build.sh)     ${BOLD}9)${NC} Levantar microservicios"
    echo -e "   ${BOLD}10)${NC} Detener microservicios              ${BOLD}11)${NC} Reiniciar microservicios"
    echo ""
    echo -e "  ${BOLD}${CYAN}DATOS, PRUEBAS Y DIAGNÓSTICO${NC}"
    echo -e "   ${BOLD}12)${NC} Seeder limpio (limpia BD + fotos)    ${BOLD}13)${NC} Pruebas E2E en vivo"
    echo -e "   ${BOLD}14)${NC} Tests unitarios Maven (por módulo)   ${BOLD}15)${NC} Ver logs en vivo"
    echo -e "   ${BOLD}16)${NC} Ver URLs y credenciales demo         ${BOLD}17)${NC} Detener TODO (local + Docker)"
    echo -e "   ${BOLD}18)${NC} Instalar dependencias Debian (sudo)"
    echo ""
    echo -e "    ${BOLD}0)${NC} Salir"
    echo -e "${DIM}────────────────────────────────────────────────────────────────────${NC}"

    read -r -p "Elegí una opción: " opt
    case "$opt" in
        1)  action_hybrid_full_up; pause ;;
        2)  action_docker_full_up; pause ;;
        3)  action_clean_reset; pause ;;
        4)  run_step "Levantando Infra base" bash scripts/infra-up.sh; pause ;;
        5)  run_step "Levantando Infra + Observabilidad" bash scripts/infra-up.sh --profile observability; pause ;;
        6)  run_step "Deteniendo infraestructura Docker" bash scripts/infra-down.sh; pause ;;
        7)  run_step "Limpiando volúmenes Docker" bash scripts/infra-clean.sh; pause ;;
        8)  run_step "Compilando proyecto" bash scripts/build.sh; pause ;;
        9)  run_step "Levantando microservicios locales" bash scripts/services-up.sh; pause ;;
        10) run_step "Deteniendo microservicios locales" bash scripts/services-down.sh; pause ;;
        11) action_restart_services; pause ;;
        12) run_step "Ejecutando Seeder con datos reales" bash scripts/seed-demo.sh; pause ;;
        13) run_step "Ejecutando tests E2E" bash scripts/test-e2e.sh; pause ;;
        14) action_maven_tests; pause ;;
        15) action_view_logs ;;
        16) action_urls; pause ;;
        17) action_down_all; pause ;;
        18) run_step "Instalando dependencias de sistema" sudo bash scripts/dependencias.sh; pause ;;
        0|q|Q)
            echo -e "${CYAN}¡Hasta luego!${NC}"
            exit 0
            ;;
        *)
            echo -e "${RED}Opción inválida: $opt${NC}"
            sleep 1
            ;;
    esac
done
