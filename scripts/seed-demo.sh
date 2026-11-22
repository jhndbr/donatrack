#!/usr/bin/env bash
# ==============================================================================
# scripts/seed-demo.sh
# Seeder integral de DonaTrack respetando estrictamente el dominio del TP:
#   - Direcciones reales de CABA validadas y georreferenciadas (Georef AR)
#   - Personas Donantes Humanas y Jurídicas con medios de contacto
#   - Entidades Beneficiarias en distintos barrios de CABA con Necesidades
#     Recurrentes (semanales/mensuales) y Extraordinarias
#   - Donaciones cubriendo TODOS los estados de la máquina de estados:
#       EN_DEPOSITO, ASIGNACION_REALIZADA, LISTA_PARA_ENTREGAR,
#       EN_TRASLADO, ENTREGADA (con foto), ENTREGA_FALLIDA, VENCIDA
#   - Flota de camiones con choferes y telemetría GPS activa en CABA
#   - Cálculo inmediato del Ranking Mensual de Incentivos
# ==============================================================================
set -euo pipefail

DONACIONES_URL="${DONACIONES_URL:-http://localhost:8082}"
LOGISTICA_URL="${LOGISTICA_URL:-http://localhost:8083}"
INCENTIVOS_URL="${INCENTIVOS_URL:-http://localhost:8084}"

GREEN='\033[0;32m'
BLUE='\033[0;34m'
YELLOW='\033[1;33m'
NC='\033[0m'

echo -e "${BLUE}==========================================================${NC}"
echo -e "${BLUE} Seeder Integral de Datos de Dominio — DonaTrack 2026     ${NC}"
echo -e "${BLUE}==========================================================${NC}"

# Verificar que los servicios estén arriba
for url in "$DONACIONES_URL/actuator/health" "$LOGISTICA_URL/actuator/health" "$INCENTIVOS_URL/actuator/health"; do
    if ! curl -sf "$url" >/dev/null 2>&1; then
        echo "ERROR: El servicio $url no está disponible. Ejecutá ./scripts/services-up.sh primero."
        exit 1
    fi
done

extract_id() {
    echo "$1" | grep -o '"id":[0-9]*' | head -n1 | cut -d: -f2 || true
}

extract_str_id() {
    echo "$1" | grep -o '"id":"[^"]*"' | head -n1 | cut -d'"' -f4 || true
}

# Helper idempotente para crear o localizar donante humano por email
ensure_donante_humana() {
    local email="$1" payload="$2"
    local existing
    existing=$(curl -s "$DONACIONES_URL/api/v1/donantes/buscar?email=$email" || true)
    local id
    id=$(extract_id "$existing")
    if [ -n "$id" ]; then
        echo "$id"
        return 0
    fi
    local res
    res=$(curl -s -X POST "$DONACIONES_URL/api/v1/donantes/humana" \
        -H "Content-Type: application/json" \
        -d "$payload")
    extract_id "$res"
}

# Helper idempotente para crear o localizar donante jurídico por email
ensure_donante_juridica() {
    local email="$1" payload="$2"
    local existing
    existing=$(curl -s "$DONACIONES_URL/api/v1/donantes/buscar?email=$email" || true)
    local id
    id=$(extract_id "$existing")
    if [ -n "$id" ]; then
        echo "$id"
        return 0
    fi
    local res
    res=$(curl -s -X POST "$DONACIONES_URL/api/v1/donantes/juridica" \
        -H "Content-Type: application/json" \
        -d "$payload")
    extract_id "$res"
}

# Helper idempotente para crear o localizar entidad beneficiaria por razón social
ensure_entidad() {
    local razon="$1" payload="$2"
    local lista
    lista=$(curl -s "$DONACIONES_URL/api/v1/entidades")
    local id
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
    local res
    res=$(curl -s -X POST "$DONACIONES_URL/api/v1/entidades" \
        -H "Content-Type: application/json" \
        -d "$payload")
    extract_id "$res"
}

echo -e "\n${YELLOW}1. Sembrando Personas Donantes (Humanas y Jurídicas) con direcciones reales CABA...${NC}"

DON_MARIA=$(ensure_donante_humana "maria.fernandez@donatrack.org" \
  '{"nombre":"María","apellido":"Fernández","edad":32,"nroDocumento":"36987654","genero":"Femenino","direccion":"Av. Rivadavia 5200, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"maria.fernandez@donatrack.org","esPredeterminado":true},{"tipo":"WHATSAPP","valor":"+5491155551001","esPredeterminado":false}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Humana: María Fernández (ID=$DON_MARIA) — Av. Rivadavia 5200, CABA"

DON_LUCAS=$(ensure_donante_humana "lucas.martinez@donatrack.org" \
  '{"nombre":"Lucas","apellido":"Martínez","edad":41,"nroDocumento":"29456123","genero":"Masculino","direccion":"Av. Cabildo 2100, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"lucas.martinez@donatrack.org","esPredeterminado":true},{"tipo":"SMS","valor":"+5491155551002","esPredeterminado":false}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Humana: Lucas Martínez (ID=$DON_LUCAS) — Av. Cabildo 2100, CABA"

DON_SOFIA=$(ensure_donante_humana "sofia.lopez@donatrack.org" \
  '{"nombre":"Sofía","apellido":"López","edad":26,"nroDocumento":"40112233","genero":"Femenino","direccion":"Av. Santa Fe 3200, CABA","mediosContacto":[{"tipo":"EMAIL","valor":"sofia.lopez@donatrack.org","esPredeterminado":true}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Humana: Sofía López (ID=$DON_SOFIA) — Av. Santa Fe 3200, CABA"

DON_ARCOR=$(ensure_donante_juridica "rse@arcor-solidaria.com.ar" \
  '{"razonSocial":"Fundación Alimentos del Sur S.A.","cuit":"30-71122334-5","tipo":"Empresa","rubro":"Alimentos y Bebidas","direccion":"Av. San Juan 2500, CABA","representantes":["Laura Giménez","Diego Torres"],"mediosContacto":[{"tipo":"EMAIL","valor":"rse@arcor-solidaria.com.ar","esPredeterminado":true}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Jurídica: Fundación Alimentos del Sur S.A. (ID=$DON_ARCOR) — Av. San Juan 2500, CABA"

DON_TEXTIL=$(ensure_donante_juridica "contacto@textilportena.com.ar" \
  '{"razonSocial":"Cooperativa Textil Porteña Ltda.","cuit":"30-71998877-2","tipo":"Cooperativa","rubro":"Indumentaria","direccion":"Av. Boedo 850, CABA","representantes":["Esteban Ruiz"],"mediosContacto":[{"tipo":"EMAIL","valor":"contacto@textilportena.com.ar","esPredeterminado":true}]}')
echo -e "  ${GREEN}[OK]${NC} Persona Jurídica: Cooperativa Textil Porteña Ltda. (ID=$DON_TEXTIL) — Av. Boedo 850, CABA"

echo -e "\n${YELLOW}2. Sembrando Entidades Beneficiarias y Necesidades Materiales (Recurrentes y Extraordinarias)...${NC}"

ENT_SOL=$(ensure_entidad "Merendero Rayito de Sol" \
  '{"razonSocial":"Merendero Rayito de Sol","direccion":"Av. Patricios 1050, CABA","telefono":"+54 11 4301-2200","emailsRepresentantes":["rayitodesol@merendero.org"]}')
echo -e "  ${GREEN}[OK]${NC} Entidad: Merendero Rayito de Sol (ID=$ENT_SOL) — Av. Patricios 1050, CABA"

ENT_HOGAR=$(ensure_entidad "Hogar Nuestra Señora de Almagro" \
  '{"razonSocial":"Hogar Nuestra Señora de Almagro","direccion":"Av. Medrano 951, CABA","telefono":"+54 11 4862-1100","emailsRepresentantes":["hogar.almagro@ong.org"]}')
echo -e "  ${GREEN}[OK]${NC} Entidad: Hogar Nuestra Señora de Almagro (ID=$ENT_HOGAR) — Av. Medrano 951, CABA"

ENT_PUENTE=$(ensure_entidad "Comedor Comunitario Puente Solidario" \
  '{"razonSocial":"Comedor Comunitario Puente Solidario","direccion":"Av. Triunvirato 4100, CABA","telefono":"+54 11 4522-9900","emailsRepresentantes":["puentesolidario@comedor.org"]}')
echo -e "  ${GREEN}[OK]${NC} Entidad: Comedor Comunitario Puente Solidario (ID=$ENT_PUENTE) — Av. Triunvirato 4100, CABA"

# Necesidades variadas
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
echo -e "  ${GREEN}[OK]${NC} Necesidades creadas: leche(#$NEC_LECHE), fideos(#$NEC_FIDEOS), abrigos(#$NEC_ABRIGOS), arroz(#$NEC_ARROZ), utiles(#$NEC_UTILES)"

echo -e "\n${YELLOW}3. Sembrando Flota de Camiones con Choferes y Telemetría GPS en CABA...${NC}"

curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/camiones" -H "Content-Type: application/json" \
  -d '{"patente":"AG456KL","marcaModelo":"Renault Master L3H2","capacidadVolumenM3":15.5,"alturaM":2.8,"capacidadPesoKg":2200,"choferNombre":"Roberto Díaz","choferUsuario":"chofer.ag456kl@donatrack.org"}' >/dev/null || true

# Telemetría en vivo para los camiones de la flota
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/telemetria/posicion" -H "Content-Type: application/json" \
  -d '{"patente":"AF123CD","latitud":-34.6085,"longitud":-58.3735,"velocidadKmH":32.5,"direccion":"Av. de Mayo 800, CABA"}' >/dev/null || true
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/telemetria/posicion" -H "Content-Type: application/json" \
  -d '{"patente":"AE789XY","latitud":-34.5992,"longitud":-58.4198,"velocidadKmH":24.0,"direccion":"Av. Medrano 951, CABA"}' >/dev/null || true
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/telemetria/posicion" -H "Content-Type: application/json" \
  -d '{"patente":"AG456KL","latitud":-34.6240,"longitud":-58.3712,"velocidadKmH":18.5,"direccion":"Av. Patricios 1050, CABA"}' >/dev/null || true
echo -e "  ${GREEN}[OK]${NC} Camiones y telemetría GPS inicializados en CABA"

echo -e "\n${YELLOW}4. Sembrando Donaciones en TODOS los estados del ciclo de vida...${NC}"

# 4A. Donaciones EN_DEPOSITO (listas para probar Matchmaking en /admin/matchmaking)
DON_DEP_1=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_MARIA" \
  -H "Content-Type: application/json" \
  -d '[{"descripcion":"Pack de leche entera larga vida","categoria":"Alimentos","subcategoria":"leche","cantidad":60,"unidadMedida":"litros","esUsado":false,"fechaVencimiento":"2027-06-30"}]')")
DON_DEP_2=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_TEXTIL" \
  -H "Content-Type: application/json" \
  -d '[{"descripcion":"Camperas térmicas nuevas talle M y L","categoria":"Indumentaria","subcategoria":"abrigos","cantidad":35,"unidadMedida":"unidades","esUsado":false}]')")
echo -e "  ${GREEN}[OK]${NC} EN_DEPOSITO: Donaciones #$DON_DEP_1 (leche) y #$DON_DEP_2 (abrigos) — listas para Matchmaking"

# 4B. Donación ASIGNACION_REALIZADA (lista para planificar lote)
DON_ASIG=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_SOFIA" \
  -H "Content-Type: application/json" \
  -d '[{"descripcion":"Kits de cuadernos y lápices escolares","categoria":"Educación","subcategoria":"utiles escolares","cantidad":45,"unidadMedida":"unidades","esUsado":false}]')")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_ASIG/asignar?entidadId=$ENT_PUENTE&necesidadId=$NEC_UTILES" >/dev/null
echo -e "  ${GREEN}[OK]${NC} ASIGNACION_REALIZADA: Donación #$DON_ASIG (útiles escolares -> Puente Solidario)"

# 4C. Donación EN_TRASLADO (con ruta activa e iniciada para ver en /chofer y /tracking)
DON_TRAS=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_LUCAS" \
  -H "Content-Type: application/json" \
  -d '[{"descripcion":"Bolsas de fideos secos guiseros","categoria":"Alimentos","subcategoria":"fideos","cantidad":50,"unidadMedida":"kg","esUsado":false}]')")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_TRAS/asignar?entidadId=$ENT_SOL&necesidadId=$NEC_FIDEOS" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/planificar-lote" \
  -H "Content-Type: application/json" \
  -d "{\"idsDonaciones\": [$DON_TRAS], \"origen\": {\"latitud\": -34.6037, \"longitud\": -58.3816}, \"destino\": {\"latitud\": -34.6240, \"longitud\": -58.3712}}" >/dev/null
RUTA_ID=$(curl -s "$LOGISTICA_URL/api/v1/logistica/rutas" | python3 -c "
import json, sys
target = int(sys.argv[1])
for r in reversed(json.load(sys.stdin)):
    for e in r.get('entregas', []):
        if e.get('idDonacion') == target:
            print(r.get('id', ''))
            sys.exit(0)
" "$DON_TRAS")
if [ -n "$RUTA_ID" ]; then
    curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/$RUTA_ID/iniciar" >/dev/null || true
fi
echo -e "  ${GREEN}[OK]${NC} EN_TRASLADO: Donación #$DON_TRAS (fideos -> Rayito de Sol, Ruta=$RUTA_ID)"

# 4D. Donaciones ENTREGADAS con fotos comprobatorias (alimentan mapa público /, /comprobantes e Incentivos)
DON_ENT_1=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_ARCOR" \
  -H "Content-Type: application/json" \
  -d '[{"descripcion":"Bolsas de arroz doble carolina x 5kg","categoria":"Alimentos","subcategoria":"arroz","cantidad":100,"unidadMedida":"kg","esUsado":false}]')")
curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/$DON_ENT_1/asignar?entidadId=$ENT_PUENTE&necesidadId=$NEC_ARROZ" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/rutas/planificar-lote" \
  -H "Content-Type: application/json" \
  -d "{\"idsDonaciones\": [$DON_ENT_1], \"origen\": {\"latitud\": -34.6037, \"longitud\": -58.3816}, \"destino\": {\"latitud\": -34.5762, \"longitud\": -58.4810}}" >/dev/null
curl -s -X POST "$LOGISTICA_URL/api/v1/logistica/entregas/donacion/$DON_ENT_1/confirmar" \
  -H "Content-Type: application/json" \
  -d '{"fotos":["https://images.unsplash.com/photo-1593113598332-cd288d649433"],"urlFotoComprobante":"https://images.unsplash.com/photo-1593113598332-cd288d649433","receptorNombre":"Marta Silva","receptorDni":"27890123","comentarios":"Recepción conforme en Comedor Puente Solidario"}' >/dev/null
echo -e "  ${GREEN}[OK]${NC} ENTREGADA: Donación #$DON_ENT_1 (100 kg arroz -> Puente Solidario, con foto)"

# 4E. Donación ENTREGA_FALLIDA (para auditar y reingresar desde /admin)
DON_FALL=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_MARIA" \
  -H "Content-Type: application/json" \
  -d '[{"descripcion":"Frazadas de polar nuevas","categoria":"Indumentaria","subcategoria":"abrigos","cantidad":12,"unidadMedida":"unidades","esUsado":false}]')")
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
echo -e "  ${GREEN}[OK]${NC} ENTREGA_FALLIDA: Donación #$DON_FALL (abrigos -> Hogar Almagro, con justificación)"

# 4F. Donación VENCIDA (baja lógica en depósito)
DON_VENC=$(extract_id "$(curl -s -X POST "$DONACIONES_URL/api/v1/donaciones/carga-segmentada?donanteId=$DON_LUCAS" \
  -H "Content-Type: application/json" \
  -d '[{"descripcion":"Yogures bebibles próximos a vencer","categoria":"Alimentos","subcategoria":"leche","cantidad":10,"unidadMedida":"litros","esUsado":false,"fechaVencimiento":"2026-12-01"}]')")
curl -s -X PATCH "$DONACIONES_URL/api/v1/donaciones/$DON_VENC/estado" \
  -H "Content-Type: application/json" \
  -d '{"nuevoEstado":"VENCIDA","usuario":"admin","justificacion":"Producto perecedero vencido en depósito"}' >/dev/null
echo -e "  ${GREEN}[OK]${NC} VENCIDA: Donación #$DON_VENC (baja lógica en depósito)"

echo -e "\n${YELLOW}5. Esperando propagación Outbox -> RabbitMQ -> Incentivos y calculando Ranking Mensual...${NC}"
sleep 4
RANK_RES=$(curl -s -X POST "$INCENTIVOS_URL/api/v1/incentivos/rankings/forzar-calculo")
PARTICIPANTES=$(echo "$RANK_RES" | grep -o '"idDonante"' | wc -l | tr -d ' ')
echo -e "  ${GREEN}[OK]${NC} Ranking mensual calculado con $PARTICIPANTES donantes participantes."

echo -e "\n${BLUE}==========================================================${NC}"
echo -e "${GREEN} ¡Seeder completado con éxito!${NC}"
echo -e " Podés explorar los datos en: http://localhost:8086"
echo -e "   * Admin:        admin / admin123"
echo -e "   * Donante:      juan.donante@example.com / donante123"
echo -e "   * Beneficiaria: esperanza@comedor.org / comedor123"
echo -e "   * Chofer:       chofer / chofer123  (o chofer.ae789xy@donatrack.org / chofer123)"
echo -e "${BLUE}==========================================================${NC}"
