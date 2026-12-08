#!/usr/bin/env bash
# ==============================================================================
# scripts/seed-demo.sh
# Seeder integral de DonaTrack respetando estrictamente el dominio del TP:
#   - Por defecto (--reset) LIMPIA las tablas operativas de PostgreSQL
#     (donaciones_db, incentivos_db, notificaciones_db) y MongoDB (logistica_db)
#     conservando Flyway, catálogo de misiones, configuración de matchmaking y
#     Keycloak, para evitar duplicados o imágenes rotas de pruebas previas.
#   - Pasá --no-reset si querés agregar datos sin limpiar la base actual.
#   - Funciona tanto con servicios locales (:8082/:8083/:8084) como vía
#     API Gateway (:8080, ej. despliegue full Docker).
#   - Direcciones reales de CABA validadas (Georef AR) + FOTOS REALES de productos
#   - Cubre TODOS los estados de la máquina de estados y las cuentas demo base.
# ==============================================================================
set -euo pipefail

DO_RESET=1
for arg in "$@"; do
    case "$arg" in
        --reset) DO_RESET=1 ;;
        --no-reset) DO_RESET=0 ;;
    esac
done

GATEWAY_URL="${API_GATEWAY_URL:-http://localhost:8080}"

# Auto-detectar si los servicios responden directo (local) o a través de API Gateway (Docker full)
if [ -z "${DONACIONES_URL:-}" ]; then
    if curl -sf "http://localhost:8082/actuator/health" >/dev/null 2>&1; then
        DONACIONES_URL="http://localhost:8082"
    else
        DONACIONES_URL="$GATEWAY_URL"
    fi
fi
if [ -z "${LOGISTICA_URL:-}" ]; then
    if curl -sf "http://localhost:8083/actuator/health" >/dev/null 2>&1; then
        LOGISTICA_URL="http://localhost:8083"
    else
        LOGISTICA_URL="$GATEWAY_URL"
    fi
fi
if [ -z "${INCENTIVOS_URL:-}" ]; then
    if curl -sf "http://localhost:8084/actuator/health" >/dev/null 2>&1; then
        INCENTIVOS_URL="http://localhost:8084"
    else
        INCENTIVOS_URL="$GATEWAY_URL"
    fi
fi

GREEN='\033[0;32m'
BLUE='\033[0;34m'
YELLOW='\033[1;33m'
NC='\033[0m'

# Fotografías reales verificadas (Unsplash, HTTP 200) específicas por producto y entregas
IMG_ARROZ="https://images.unsplash.com/photo-1586201375761-83865001e31c?auto=format&fit=crop&w=800&q=80"
IMG_FIDEOS="https://images.unsplash.com/photo-1551462147-ff29053bfc14?auto=format&fit=crop&w=800&q=80"
IMG_LECHE="https://images.unsplash.com/photo-1563636619-e9143da7973b?auto=format&fit=crop&w=800&q=80"
IMG_ACEITE="https://images.unsplash.com/photo-1474979266404-7eaacbcd87c5?auto=format&fit=crop&w=800&q=80"
IMG_CAMPERAS="https://images.unsplash.com/photo-1544441893-675973e31985?auto=format&fit=crop&w=800&q=80"
IMG_FRAZADAS="https://images.unsplash.com/photo-1580301762395-21ce84d00bc6?auto=format&fit=crop&w=800&q=80"
IMG_UTILES="https://images.unsplash.com/photo-1456735190827-d1262f71b8a3?auto=format&fit=crop&w=800&q=80"
IMG_SILLAS="https://images.unsplash.com/photo-1503602642458-232111445657?auto=format&fit=crop&w=800&q=80"
IMG_HIGIENE="https://images.unsplash.com/photo-1584305574647-0cc949a2bb9f?auto=format&fit=crop&w=800&q=80"
IMG_ENTREGA_1="https://images.unsplash.com/photo-1593113598332-cd288d649433?auto=format&fit=crop&w=800&q=80"
IMG_ENTREGA_2="https://images.unsplash.com/photo-1488521787991-ed7bbaae773c?auto=format&fit=crop&w=800&q=80"
IMG_ENTREGA_3="https://images.unsplash.com/photo-1532629345422-7515f3d16bb6?auto=format&fit=crop&w=800&q=80"

echo -e "${BLUE}==========================================================${NC}"
echo -e "${BLUE} Seeder Integral de Datos Reales — DonaTrack 2026         ${NC}"
echo -e "${BLUE}==========================================================${NC}"
echo "  Donaciones: $DONACIONES_URL"
echo "  Logística:  $LOGISTICA_URL"
echo "  Incentivos: $INCENTIVOS_URL"

# Verificar disponibilidad de microservicios
if ! curl -sf "$DONACIONES_URL/api/v1/entidades" >/dev/null 2>&1; then
    echo "ERROR: Donaciones no responde en $DONACIONES_URL. Levantá el stack primero."
    exit 1
fi
if ! curl -sf "$LOGISTICA_URL/api/v1/logistica/camiones" >/dev/null 2>&1; then
    echo "ERROR: Logística no responde en $LOGISTICA_URL. Levantá el stack primero."
    exit 1
fi

# ------------------------------------------------------------------------------
# 0. Limpieza controlada de bases de datos (PostgreSQL + MongoDB)
# ------------------------------------------------------------------------------
if [ "$DO_RESET" -eq 1 ]; then
    echo -e "\n${YELLOW}0. Limpiando datos previos en PostgreSQL y MongoDB (conservando esquemas, misiones y Keycloak)...${NC}"
    if docker ps --format '{{.Names}}' 2>/dev/null | grep -qx "donatrack-postgres"; then
        docker exec donatrack-postgres psql -U donatrack -d donaciones_db -q -c \
            "TRUNCATE TABLE outbox_events, historial_estados_donacion, bienes_donados, donaciones, necesidades_materiales, emails_representantes_beneficiaria, entidades_beneficiarias, medios_contacto, representantes_juridica, personas_humanas, personas_juridicas, personas_donantes RESTART IDENTITY CASCADE;"
        docker exec donatrack-postgres psql -U donatrack -d incentivos_db -q -c \
            "TRUNCATE TABLE insignias, perfil_organizaciones_ayudadas, perfil_subcategorias_donadas, perfiles_donantes_incentivo, progresos_mision, rankings_mensuales, registros_eventos_procesados RESTART IDENTITY CASCADE;"
        docker exec donatrack-postgres psql -U donatrack -d notificaciones_db -q -c \
            "TRUNCATE TABLE auditorias_notificaciones, registros_eventos_notificaciones RESTART IDENTITY CASCADE;"
        echo -e "  ${GREEN}[OK]${NC} PostgreSQL limpiado (donaciones_db, incentivos_db, notificaciones_db)"
    else
        echo "  [WARN] Contenedor donatrack-postgres no encontrado; omitiendo limpieza SQL."
    fi

    if docker ps --format '{{.Names}}' 2>/dev/null | grep -qx "donatrack-mongo"; then
        docker exec donatrack-mongo mongosh logistica_db --quiet --eval \
            "db.telemetria_gps.deleteMany({}); db.entregas.deleteMany({}); db.donaciones_pendientes_lote.deleteMany({}); db.rutas.deleteMany({}); db.camiones.deleteMany({});" >/dev/null
        echo -e "  ${GREEN}[OK]${NC} MongoDB limpiado (logistica_db: camiones, rutas, entregas, telemetria_gps)"
    else
        echo "  [WARN] Contenedor donatrack-mongo no encontrado; omitiendo limpieza MongoDB."
    fi
fi

extract_id() {
    echo "$1" | grep -o '"id":[0-9]*' | head -n1 | cut -d: -f2 || true
}

find_ruta_for_donacion() {
    local don_id="$1"
    curl -s "$LOGISTICA_URL/api/v1/logistica/rutas" | python3 -c "
import json, sys
target = int(sys.argv[1])
rutas = json.loads(sys.stdin.read() or '[]')
for r in reversed(rutas):
    for p in (r.get('paradas') or []):
        if p.get('idDonacion') == target:
            print(r.get('id', ''))
            sys.exit(0)
" "$don_id"
}

ensure_donante_humana() {
    local email="$1" payload="$2"
    local existing id res
    existing=$(curl -s "$DONACIONES_URL/api/v1/donantes/buscar?email=$email" || true)
    id=$(extract_id "$existing")
    if [ -n "$id" ]; then
        echo "$id"
        return 0
    fi
    res=$(curl -s -X POST "$DONACIONES_URL/api/v1/donantes/humana" \
        -H "Content-Type: application/json" \
        -d "$payload")
    extract_id "$res"
}

ensure_donante_juridica() {
    local email="$1" payload="$2"
    local existing id res cuit lista
    existing=$(curl -s "$DONACIONES_URL/api/v1/donantes/buscar?email=$email" || true)
    id=$(extract_id "$existing")
    if [ -n "$id" ]; then
        echo "$id"
        return 0
    fi
    cuit=$(echo "$payload" | grep -o '"cuit":"[^"]*"' | head -n1 | cut -d'"' -f4 || true)
    if [ -n "$cuit" ]; then
        lista=$(curl -s "$DONACIONES_URL/api/v1/donantes" || true)
        id=$(python3 -c '
import json, sys
cuit, email = sys.argv[1].lower(), sys.argv[2].lower()
for d in json.loads(sys.stdin.read() or "[]"):
    if (d.get("cuit") or "").lower() == cuit or (d.get("emailPrincipal") or "").lower() == email:
        print(d.get("id", ""))
        break
' "$cuit" "$email" <<< "$lista")
        if [ -n "$id" ]; then
            echo "$id"
            return 0
        fi
    fi
    res=$(curl -s -X POST "$DONACIONES_URL/api/v1/donantes/juridica" \
        -H "Content-Type: application/json" \
        -d "$payload")
    extract_id "$res"
}

ensure_entidad() {
    local razon="$1" payload="$2"
    local lista id res
    lista=$(curl -s "$DONACIONES_URL/api/v1/entidades")
    id=$(python3 -c '
import json, sys
razon = sys.argv[1].lower()
data = json.loads(sys.stdin.read() or "[]")
for e in data:
    if (e.get("razonSocial") or "").lower() == razon:
        print(e.get("id", ""))
        break
' "$razon" <<< "$lista")
    if [ -n "$id" ]; then
        echo "$id"
        return 0
    fi
    res=$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades" \
        -H "Content-Type: application/json" \
        -d "$payload")
    extract_id "$res"
}

echo -e "\n${YELLOW}1. Sembrando Personas Donantes (cuentas demo + donantes CABA)...${NC}"

DON_JUAN=$(ensure_donante_humana "juan.donante@example.com" \
  '{"nombre":"Juan","apellido":"Pérez","edad":28,"nroDocumento":"35123456","genero":"Masculino","direccion":"Av. Medrano 951, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"juan.donante@example.com","esPredeterminado":true},{"tipo":"WHATSAPP","valor":"+5491144440001","esPredeterminado":false}]}')
echo -e "  ${GREEN}[OK]${NC} Donante Demo Humana: Juan Pérez (ID=$DON_JUAN) — juan.donante@example.com"

DON_MOLINOS=$(ensure_donante_juridica "rse@molinos.com.ar" \
  '{"razonSocial":"Molinos Río de la Plata S.A.","cuit":"30-11223344-9","tipo":"Empresa","rubro":"Alimentos","direccion":"Bouchard 680, CABA","representantes":["Carla Méndez"],"mediosContacto":[{"tipo":"EMAIL","valor":"rse@molinos.com.ar","esPredeterminado":true}]}')
echo -e "  ${GREEN}[OK]${NC} Donante Demo Empresa: Molinos Río de la Plata S.A. (ID=$DON_MOLINOS) — rse@molinos.com.ar"

DON_MARIA=$(ensure_donante_humana "maria.fernandez@donatrack.org" \
  '{"nombre":"María","apellido":"Fernández","edad":32,"nroDocumento":"36987654","genero":"Femenino","direccion":"Av. Rivadavia 5200, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"maria.fernandez@donatrack.org","esPredeterminado":true},{"tipo":"WHATSAPP","valor":"+5491155551001","esPredeterminado":false}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Humana: María Fernández (ID=$DON_MARIA) — Av. Rivadavia 5200, CABA"

DON_LUCAS=$(ensure_donante_humana "lucas.martinez@donatrack.org" \
  '{"nombre":"Lucas","apellido":"Martínez","edad":41,"nroDocumento":"29456123","genero":"Masculino","direccion":"Av. Cabildo 2100, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"lucas.martinez@donatrack.org","esPredeterminado":true},{"tipo":"SMS","valor":"+5491155551002","esPredeterminado":false}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Humana: Lucas Martínez (ID=$DON_LUCAS) — Av. Cabildo 2100, CABA"

DON_SOFIA=$(ensure_donante_humana "sofia.lopez@donatrack.org" \
  '{"nombre":"Sofía","apellido":"López","edad":26,"nroDocumento":"40112233","genero":"Femenino","direccion":"Av. Maipú 1500, Vicente López, Buenos Aires","mediosContacto":[{"tipo":"EMAIL","valor":"sofia.lopez@donatrack.org","esPredeterminado":true}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Humana: Sofía López (ID=$DON_SOFIA) — Av. Maipú 1500, Vicente López (AMBA)"

DON_ARCOR=$(ensure_donante_juridica "rse@arcor-solidaria.com.ar" \
  '{"razonSocial":"Fundación Alimentos del Sur S.A.","cuit":"30-71122334-5","tipo":"Empresa","rubro":"Alimentos y Bebidas","direccion":"Av. Bartolomé Mitre 750, Avellaneda, Buenos Aires","representantes":["Laura Giménez","Diego Torres"],"mediosContacto":[{"tipo":"EMAIL","valor":"rse@arcor-solidaria.com.ar","esPredeterminado":true}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Jurídica: Fundación Alimentos del Sur S.A. (ID=$DON_ARCOR) — Avellaneda (AMBA)"

DON_TEXTIL=$(ensure_donante_juridica "contacto@textilportena.com.ar" \
  '{"razonSocial":"Cooperativa Textil Porteña Ltda.","cuit":"30-71998877-2","tipo":"ONG","rubro":"Indumentaria","direccion":"Av. Boedo 850, CABA","representantes":["Esteban Ruiz"],"mediosContacto":[{"tipo":"EMAIL","valor":"contacto@textilportena.com.ar","esPredeterminado":true}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Jurídica: Cooperativa Textil Porteña Ltda. (ID=$DON_TEXTIL)"

echo -e "\n${YELLOW}2. Sembrando Entidades Beneficiarias (CABA / AMBA) y Necesidades Materiales...${NC}"

ENT_ESPERANZA=$(ensure_entidad "Comedor Comunitario Esperanza" \
  '{"razonSocial":"Comedor Comunitario Esperanza","direccion":"Av. Corrientes 4500, CABA","telefono":"+54 11 4444-5555","emailsRepresentantes":["esperanza@comedor.org","contacto@esperanza.org"]}')
echo -e "  ${GREEN}[OK]${NC} Entidad Demo: Comedor Comunitario Esperanza (ID=$ENT_ESPERANZA) — Av. Corrientes 4500, CABA"

ENT_SOL=$(ensure_entidad "Merendero Rayito de Sol" \
  '{"razonSocial":"Merendero Rayito de Sol","direccion":"Av. Regimiento de Patricios 1050, CABA","telefono":"+54 11 4301-2200","emailsRepresentantes":["rayitodesol@merendero.org"]}')
echo -e "  ${GREEN}[OK]${NC} Entidad: Merendero Rayito de Sol (ID=$ENT_SOL) — Av. Regimiento de Patricios 1050, CABA"

ENT_HOGAR=$(ensure_entidad "Hogar Nuestra Señora de Almagro" \
  '{"razonSocial":"Hogar Nuestra Señora de Almagro","direccion":"Av. Medrano 951, CABA","telefono":"+54 11 4862-1100","emailsRepresentantes":["hogar.almagro@ong.org"]}')
echo -e "  ${GREEN}[OK]${NC} Entidad: Hogar Nuestra Señora de Almagro (ID=$ENT_HOGAR) — Av. Medrano 951, CABA"

ENT_PUENTE=$(ensure_entidad "Comedor Comunitario Puente Solidario" \
  '{"razonSocial":"Comedor Comunitario Puente Solidario","direccion":"Av. Triunvirato 4100, CABA","telefono":"+54 11 4522-9900","emailsRepresentantes":["puentesolidario@comedor.org"]}')
echo -e "  ${GREEN}[OK]${NC} Entidad: Comedor Comunitario Puente Solidario (ID=$ENT_PUENTE) — Av. Triunvirato 4100, CABA"

NEC_ESP_ARROZ=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_ESPERANZA/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"arroz","descripcion":"Arroz largo fino para viandas diarias","tipo":"RECURRENTE","cantidadSolicitada":100,"unidadMedida":"kg","periodo":"Mensual"}')")
NEC_ESP_ACEITE=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_ESPERANZA/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"aceite","descripcion":"Aceite de girasol para cocina comunitaria","tipo":"RECURRENTE","cantidadSolicitada":40,"unidadMedida":"litros","periodo":"Mensual"}')")
NEC_LECHE=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_SOL/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"leche","descripcion":"Leche entera larga vida para desayunos escolares","tipo":"RECURRENTE","cantidadSolicitada":120,"unidadMedida":"litros","periodo":"Semanal"}')")
NEC_FIDEOS=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_SOL/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"fideos","descripcion":"Fideos secos guiseros para almuerzos comunitarios","tipo":"EXTRAORDINARIA","cantidadSolicitada":80,"unidadMedida":"kg"}')")
NEC_ABRIGOS=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_HOGAR/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"abrigos","descripcion":"Camperas y frazadas de invierno para adultos mayores","tipo":"EXTRAORDINARIA","cantidadSolicitada":40,"unidadMedida":"unidades"}')")
NEC_ARROZ=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_PUENTE/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"arroz","descripcion":"Arroz doble carolina para viandas nocturnas","tipo":"RECURRENTE","cantidadSolicitada":150,"unidadMedida":"kg","periodo":"Mensual"}')")
NEC_UTILES=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_PUENTE/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"utiles escolares","descripcion":"Cuadernos, lápices y mochilas para nivel primario","tipo":"EXTRAORDINARIA","cantidadSolicitada":60,"unidadMedida":"unidades"}')")
NEC_SILLAS=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_HOGAR/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"mobiliario","descripcion":"Sillas de comedor reforzadas para salón comunitario","tipo":"EXTRAORDINARIA","cantidadSolicitada":20,"unidadMedida":"unidades"}')")
NEC_HIGIENE=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades/$ENT_SOL/necesidades" -H "Content-Type: application/json" \
  -d '{"subcategoria":"articulos_higiene","descripcion":"Kits de jabón, alcohol y elementos de higiene personal","tipo":"RECURRENTE","cantidadSolicitada":50,"unidadMedida":"unidades","periodo":"Mensual"}')")
echo -e "  ${GREEN}[OK]${NC} 9 Necesidades creadas (arroz, aceite, leche, fideos, abrigos, útiles, sillas, higiene)"

echo -e "\n${YELLOW}3. Sembrando Flota de Camiones con Choferes y Telemetría GPS en CABA...${NC}"

curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/camiones" -H "Content-Type: application/json" \
  -d '{"patente":"AF123CD","marcaModelo":"Mercedes-Benz Accelo 815","capacidadVolumenM3":18.5,"alturaM":3.2,"capacidadPesoKg":3500,"choferNombre":"Carlos Gómez","choferUsuario":"chofer@donatrack.org"}' >/dev/null || true
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/camiones" -H "Content-Type: application/json" \
  -d '{"patente":"AE789XY","marcaModelo":"Iveco Daily 70C17","capacidadVolumenM3":14.0,"alturaM":2.9,"capacidadPesoKg":2500,"choferNombre":"Martín Rodríguez","choferUsuario":"chofer.ae789xy@donatrack.org"}' >/dev/null || true
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/camiones" -H "Content-Type: application/json" \
  -d '{"patente":"AG456KL","marcaModelo":"Renault Master L3H2","capacidadVolumenM3":15.5,"alturaM":2.8,"capacidadPesoKg":2200,"choferNombre":"Roberto Díaz","choferUsuario":"chofer.ag456kl@donatrack.org"}' >/dev/null || true

# Telemetría en vivo para los 3 camiones en CABA
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/telemetria/posicion" -H "Content-Type: application/json" \
  -d '{"patente":"AF123CD","latitud":-34.6085,"longitud":-58.3735,"velocidadKmH":32.5,"direccion":"Av. de Mayo 800, CABA"}' >/dev/null || true
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/telemetria/posicion" -H "Content-Type: application/json" \
  -d '{"patente":"AE789XY","latitud":-34.5992,"longitud":-58.4198,"velocidadKmH":24.0,"direccion":"Av. Medrano 951, CABA"}' >/dev/null || true
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/telemetria/posicion" -H "Content-Type: application/json" \
  -d '{"patente":"AG456KL","latitud":-34.6396,"longitud":-58.3693,"velocidadKmH":18.5,"direccion":"Av. Regimiento de Patricios 1050, CABA"}' >/dev/null || true
echo -e "  ${GREEN}[OK]${NC} Flota (AF123CD, AE789XY, AG456KL) con choferes y telemetría GPS activa"

echo -e "\n${YELLOW}4. Sembrando Donaciones con FOTOS REALES de productos en TODOS los estados...${NC}"

# 4A. Donaciones EN_DEPOSITO (listas para Matchmaking en /admin/matchmaking)
DON_DEP_1=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_MARIA" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Pack de leche entera larga vida 1L\",\"categoria\":\"Alimentos\",\"subcategoria\":\"leche\",\"cantidad\":60,\"unidadMedida\":\"litros\",\"esUsado\":false,\"fechaVencimiento\":\"2027-06-30\",\"fotoUrl\":\"$IMG_LECHE\"}]")")
DON_DEP_2=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_TEXTIL" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Camperas térmicas impermeables nuevas (talles M y L)\",\"categoria\":\"Vestimenta\",\"subcategoria\":\"abrigos\",\"cantidad\":35,\"unidadMedida\":\"unidades\",\"esUsado\":false,\"fotoUrl\":\"$IMG_CAMPERAS\"}]")")
DON_DEP_3=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_MOLINOS" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Bidones de aceite de girasol puro x 1.5L\",\"categoria\":\"Alimentos\",\"subcategoria\":\"aceite\",\"cantidad\":40,\"unidadMedida\":\"litros\",\"esUsado\":false,\"fechaVencimiento\":\"2027-09-15\",\"fotoUrl\":\"$IMG_ACEITE\"}]")")
echo -e "  ${GREEN}[OK]${NC} EN_DEPOSITO: #$DON_DEP_1 (leche), #$DON_DEP_2 (camperas), #$DON_DEP_3 (aceite)"

# 4B. Donación ASIGNACION_REALIZADA (lista para planificar lote)
DON_ASIG=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_SOFIA" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Kits escolares de cuadernos, lápices y reglas\",\"categoria\":\"Útiles Escolares\",\"subcategoria\":\"utiles escolares\",\"cantidad\":45,\"unidadMedida\":\"unidades\",\"esUsado\":false,\"fotoUrl\":\"$IMG_UTILES\"}]")")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_ASIG/asignar?entidadId=$ENT_PUENTE&necesidadId=$NEC_UTILES" >/dev/null
echo -e "  ${GREEN}[OK]${NC} ASIGNACION_REALIZADA: #$DON_ASIG (útiles escolares -> Puente Solidario)"

# 4C. Donación LISTA_PARA_ENTREGAR (hoja de ruta PLANIFICADA lista para retirar en Depósito en /chofer)
DON_LISTA=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_LUCAS" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Sillas de madera reforzadas en excelente estado\",\"categoria\":\"Mobiliario\",\"subcategoria\":\"mobiliario\",\"cantidad\":12,\"unidadMedida\":\"unidades\",\"esUsado\":true,\"fotoUrl\":\"$IMG_SILLAS\"}]")")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_LISTA/asignar?entidadId=$ENT_HOGAR&necesidadId=$NEC_SILLAS" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/planificar-lote" \
  -H "Content-Type: application/json" \
  -d "{\"idsDonaciones\": [$DON_LISTA], \"origen\": {\"latitud\": -34.5985, \"longitud\": -58.4201}, \"destino\": {\"latitud\": -34.5985, \"longitud\": -58.4201}}" >/dev/null
echo -e "  ${GREEN}[OK]${NC} LISTA_PARA_ENTREGAR: #$DON_LISTA (sillas -> Hogar Almagro, hoja de ruta PLANIFICADA)"

# 4D. Donación EN_TRASLADO (de Juan Pérez -> Comedor Esperanza, para ver en /chofer, /donante/tracking y /beneficiaria/tracking)
DON_TRAS=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_JUAN" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Paquetes de fideos secos guiseros x 500g\",\"categoria\":\"Alimentos\",\"subcategoria\":\"fideos\",\"cantidad\":50,\"unidadMedida\":\"kg\",\"esUsado\":false,\"fechaVencimiento\":\"2027-08-01\",\"fotoUrl\":\"$IMG_FIDEOS\"}]")")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_TRAS/asignar?entidadId=$ENT_ESPERANZA" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/planificar-lote" \
  -H "Content-Type: application/json" \
  -d "{\"idsDonaciones\": [$DON_TRAS], \"origen\": {\"latitud\": -34.5985, \"longitud\": -58.4201}, \"destino\": {\"latitud\": -34.6037, \"longitud\": -58.4260}}" >/dev/null
RUTA_ID=$(find_ruta_for_donacion "$DON_TRAS")
if [ -n "$RUTA_ID" ]; then
    curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/$RUTA_ID/iniciar" >/dev/null || true
fi
echo -e "  ${GREEN}[OK]${NC} EN_TRASLADO: #$DON_TRAS (fideos de Juan -> Comedor Esperanza, Ruta=$RUTA_ID)"

# 4E. Tres Donaciones ENTREGADAS con fotos reales de producto + comprobante de recepción
DON_ENT_1=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_JUAN" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Bolsas de arroz doble carolina x 5kg\",\"categoria\":\"Alimentos\",\"subcategoria\":\"arroz\",\"cantidad\":100,\"unidadMedida\":\"kg\",\"esUsado\":false,\"fotoUrl\":\"$IMG_ARROZ\"}]")")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_ENT_1/asignar?entidadId=$ENT_PUENTE&necesidadId=$NEC_ARROZ" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/planificar-lote" \
  -H "Content-Type: application/json" \
  -d "{\"idsDonaciones\": [$DON_ENT_1], \"origen\": {\"latitud\": -34.5985, \"longitud\": -58.4201}, \"destino\": {\"latitud\": -34.5762, \"longitud\": -58.4810}}" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/entregas/donacion/$DON_ENT_1/confirmar" \
  -H "Content-Type: application/json" \
  -d "{\"fotos\":[\"$IMG_ARROZ\",\"$IMG_ENTREGA_1\"],\"urlFotoComprobante\":\"$IMG_ARROZ\",\"receptorNombre\":\"Marta Silva\",\"receptorDni\":\"27890123\",\"comentarios\":\"Recepción conforme de 100 kg de arroz en Comedor Puente Solidario\"}" >/dev/null
echo -e "  ${GREEN}[OK]${NC} ENTREGADA: #$DON_ENT_1 (100 kg arroz -> Puente Solidario, foto real)"

DON_ENT_2=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_MARIA" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Kits completos de higiene y limpieza personal\",\"categoria\":\"Salud e Higiene\",\"subcategoria\":\"articulos_higiene\",\"cantidad\":30,\"unidadMedida\":\"unidades\",\"esUsado\":false,\"fotoUrl\":\"$IMG_HIGIENE\"}]")")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_ENT_2/asignar?entidadId=$ENT_SOL&necesidadId=$NEC_HIGIENE" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/planificar-lote" \
  -H "Content-Type: application/json" \
  -d "{\"idsDonaciones\": [$DON_ENT_2], \"origen\": {\"latitud\": -34.5985, \"longitud\": -58.4201}, \"destino\": {\"latitud\": -34.6396, \"longitud\": -58.3693}}" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/entregas/donacion/$DON_ENT_2/confirmar" \
  -H "Content-Type: application/json" \
  -d "{\"fotos\":[\"$IMG_HIGIENE\",\"$IMG_ENTREGA_2\"],\"urlFotoComprobante\":\"$IMG_HIGIENE\",\"receptorNombre\":\"Valeria Gómez\",\"receptorDni\":\"31456789\",\"comentarios\":\"Entrega verificada en Merendero Rayito de Sol\"}" >/dev/null
echo -e "  ${GREEN}[OK]${NC} ENTREGADA: #$DON_ENT_2 (30 kits higiene -> Rayito de Sol, foto real)"

DON_ENT_3=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_ARCOR" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Cajas de útiles escolares (cuadernos, lápices y cartucheras)\",\"categoria\":\"Útiles Escolares\",\"subcategoria\":\"utiles escolares\",\"cantidad\":25,\"unidadMedida\":\"unidades\",\"esUsado\":false,\"fotoUrl\":\"$IMG_UTILES\"}]")")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_ENT_3/asignar?entidadId=$ENT_ESPERANZA" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/planificar-lote" \
  -H "Content-Type: application/json" \
  -d "{\"idsDonaciones\": [$DON_ENT_3], \"origen\": {\"latitud\": -34.5985, \"longitud\": -58.4201}, \"destino\": {\"latitud\": -34.6037, \"longitud\": -58.4260}}" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/entregas/donacion/$DON_ENT_3/confirmar" \
  -H "Content-Type: application/json" \
  -d "{\"fotos\":[\"$IMG_UTILES\",\"$IMG_ENTREGA_3\"],\"urlFotoComprobante\":\"$IMG_UTILES\",\"receptorNombre\":\"Carlos Peralta\",\"receptorDni\":\"24678901\",\"comentarios\":\"Recepción conforme en Comedor Comunitario Esperanza\"}" >/dev/null
echo -e "  ${GREEN}[OK]${NC} ENTREGADA: #$DON_ENT_3 (25 kits escolares -> Comedor Esperanza, foto real)"

# 4F. Donación ENTREGA_FALLIDA (para auditar y reingresar desde /admin)
DON_FALL=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_MARIA" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Frazadas de polar abrigo invierno nuevas\",\"categoria\":\"Vestimenta\",\"subcategoria\":\"abrigos\",\"cantidad\":12,\"unidadMedida\":\"unidades\",\"esUsado\":false,\"fotoUrl\":\"$IMG_FRAZADAS\"}]")")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_FALL/asignar?entidadId=$ENT_HOGAR&necesidadId=$NEC_ABRIGOS" >/dev/null
curl -s -X PATCH "$DONACIONES_URL/api/v1/donaciones/$DON_FALL/estado" \
  -H "Content-Type: application/json" \
  -d '{"nuevoEstado":"LISTA_PARA_ENTREGAR","usuario":"logistica-service","justificacion":"Incluida en hoja de ruta"}' >/dev/null
curl -s -X PATCH "$DONACIONES_URL/api/v1/donaciones/$DON_FALL/estado" \
  -H "Content-Type: application/json" \
  -d '{"nuevoEstado":"EN_TRASLADO","usuario":"chofer@donatrack.org","justificacion":"En camino a sede"}' >/dev/null
curl -s -X PATCH "$DONACIONES_URL/api/v1/donaciones/$DON_FALL/estado" \
  -H "Content-Type: application/json" \
  -d '{"nuevoEstado":"ENTREGA_FALLIDA","usuario":"chofer@donatrack.org","justificacion":"Sede cerrada al momento del arribo"}' >/dev/null
echo -e "  ${GREEN}[OK]${NC} ENTREGA_FALLIDA: #$DON_FALL (frazadas -> Hogar Almagro, foto real)"

# 4G. Donación VENCIDA (baja lógica en depósito)
DON_VENC=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_LUCAS" \
  -H "Content-Type: application/json" \
  -d "[{\"descripcion\":\"Leche fresca próxima a vencimiento\",\"categoria\":\"Alimentos\",\"subcategoria\":\"leche\",\"cantidad\":10,\"unidadMedida\":\"litros\",\"esUsado\":false,\"fechaVencimiento\":\"2027-01-15\",\"fotoUrl\":\"$IMG_LECHE\"}]")")
curl -s -X PATCH "$DONACIONES_URL/api/v1/donaciones/$DON_VENC/estado" \
  -H "Content-Type: application/json" \
  -d '{"nuevoEstado":"VENCIDA","usuario":"admin","justificacion":"Producto perecedero vencido en depósito"}' >/dev/null
echo -e "  ${GREEN}[OK]${NC} VENCIDA: #$DON_VENC (baja lógica en depósito)"

echo -e "\n${YELLOW}5. Esperando propagación Outbox -> RabbitMQ -> Incentivos y calculando Ranking Mensual...${NC}"
sleep 4
RANK_RES=$(curl -s -X POST "$INCENTIVOS_URL/api/v1/incentivos/rankings/forzar-calculo" || true)
PARTICIPANTES=$(echo "$RANK_RES" | grep -o '"idDonante"' | wc -l | tr -d ' ')
echo -e "  ${GREEN}[OK]${NC} Ranking mensual calculado con $PARTICIPANTES donantes participantes."

echo -e "\n${BLUE}==========================================================${NC}"
echo -e "${GREEN} ¡Seeder limpio con productos e imágenes reales listo!${NC}"
echo -e " Explorá el sistema en: http://localhost:8086"
echo -e "   * Admin:        admin / admin123"
echo -e "   * Donante:      juan.donante@example.com / donante123"
echo -e "   * Empresa:      rse@molinos.com.ar / empresa123"
echo -e "   * Beneficiaria: esperanza@comedor.org / comedor123"
echo -e "   * Chofer:       chofer / chofer123 (o chofer.ae789xy@donatrack.org)"
echo -e "${BLUE}==========================================================${NC}"
