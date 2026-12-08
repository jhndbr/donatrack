#!/usr/bin/env bash
# ==============================================================================
# scripts/configure-keycloak-google.sh
# Configura automáticamente el Identity Provider "google" en el realm "donatrack"
# de Keycloak leyendo GOOGLE_CLIENT_ID y GOOGLE_CLIENT_SECRET desde .env o entorno.
# Además crea/asigna un flujo "first-broker-google-direct" sin la pantalla
# "Review Profile" de Keycloak, para que el onboarding lo maneje DonaTrack con
# su propio diseño (/registro/completar-sso).
# ==============================================================================
set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [ -f "$DIR/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    source "$DIR/.env"
    set +a
fi

KEYCLOAK_URL="${KEYCLOAK_PUBLIC_URL:-http://localhost:8081}"
REALM="${KEYCLOAK_REALM:-donatrack}"
ADMIN_USER="${KEYCLOAK_ADMIN_USER:-admin}"
ADMIN_PASS="${KEYCLOAK_ADMIN_PASSWORD:-admin}"
GOOGLE_CID="${GOOGLE_CLIENT_ID:-}"
GOOGLE_SECRET="${GOOGLE_CLIENT_SECRET:-}"
FLOW_ALIAS="first-broker-google-direct"

if [ -z "$GOOGLE_CID" ] || [ -z "$GOOGLE_SECRET" ]; then
    echo "[Keycloak Google SSO] GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET no definidos en .env — omitiendo configuración automática de Google IdP."
    exit 0
fi

# Esperar a que Keycloak responda
for i in $(seq 1 30); do
    if curl -sf "$KEYCLOAK_URL/realms/$REALM" >/dev/null 2>&1; then
        break
    fi
    sleep 1
done

ADMIN_TOKEN=$(curl -sf -X POST "$KEYCLOAK_URL/realms/master/protocol/openid-connect/token" \
    -H "Content-Type: application/x-www-form-urlencoded" \
    -d "client_id=admin-cli" \
    -d "grant_type=password" \
    -d "username=$ADMIN_USER" \
    -d "password=$ADMIN_PASS" | python3 -c "import json,sys; print(json.loads(sys.stdin.read()).get('access_token',''))" 2>/dev/null || true)

if [ -z "$ADMIN_TOKEN" ]; then
    echo "[Keycloak Google SSO] No se pudo obtener token admin de Keycloak en $KEYCLOAK_URL."
    exit 1
fi

# 1. Crear flujo sin "Review Profile" (copia de "first broker login") para saltar el formulario gris de Keycloak
FLOW_EXISTS=$(curl -s -H "Authorization: Bearer $ADMIN_TOKEN" \
    "$KEYCLOAK_URL/admin/realms/$REALM/authentication/flows" \
    | python3 -c "import json,sys; flows=json.loads(sys.stdin.read() or '[]'); print('YES' if any(f.get('alias')==sys.argv[1] for f in flows) else 'NO')" "$FLOW_ALIAS" 2>/dev/null || echo "NO")

if [ "$FLOW_EXISTS" != "YES" ]; then
    curl -sf -X POST "$KEYCLOAK_URL/admin/realms/$REALM/authentication/flows/first%20broker%20login/copy" \
        -H "Authorization: Bearer $ADMIN_TOKEN" \
        -H "Content-Type: application/json" \
        -d "{\"newName\":\"$FLOW_ALIAS\"}" >/dev/null || true
fi

# Deshabilitar "Review Profile" (idp-review-profile) en nuestro flujo
EXECUTIONS_JSON=$(curl -sf -H "Authorization: Bearer $ADMIN_TOKEN" \
    "$KEYCLOAK_URL/admin/realms/$REALM/authentication/flows/$FLOW_ALIAS/executions" 2>/dev/null || echo "[]")

REVIEW_PAYLOAD=$(python3 -c '
import json, sys
execs = json.loads(sys.stdin.read() or "[]")
for ex in execs:
    if ex.get("providerId") == "idp-review-profile":
        ex["requirement"] = "DISABLED"
        print(json.dumps(ex))
        break
' <<< "$EXECUTIONS_JSON")

if [ -n "$REVIEW_PAYLOAD" ]; then
    curl -sf -X PUT "$KEYCLOAK_URL/admin/realms/$REALM/authentication/flows/$FLOW_ALIAS/executions" \
        -H "Authorization: Bearer $ADMIN_TOKEN" \
        -H "Content-Type: application/json" \
        -d "$REVIEW_PAYLOAD" >/dev/null || true
    echo "[Keycloak Google SSO] Paso 'Review Profile' desactivado en flujo '$FLOW_ALIAS' (onboarding nativo en DonaTrack)."
fi

# 2. Crear o actualizar Identity Provider 'google' apuntando al flujo directo sin Review Profile
PAYLOAD=$(python3 -c '
import json, sys
print(json.dumps({
    "alias": "google",
    "displayName": "Google",
    "providerId": "google",
    "enabled": True,
    "trustEmail": True,
    "storeToken": False,
    "addReadTokenRoleOnCreate": False,
    "firstBrokerLoginFlowAlias": sys.argv[3],
    "config": {
        "clientId": sys.argv[1],
        "clientSecret": sys.argv[2],
        "defaultScope": "openid profile email",
        "syncMode": "IMPORT",
        "prompt": "select_account"
    }
}))
' "$GOOGLE_CID" "$GOOGLE_SECRET" "$FLOW_ALIAS")

HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" \
    -H "Authorization: Bearer $ADMIN_TOKEN" \
    "$KEYCLOAK_URL/admin/realms/$REALM/identity-provider/instances/google")

if [ "$HTTP_CODE" = "200" ]; then
    curl -sf -X PUT "$KEYCLOAK_URL/admin/realms/$REALM/identity-provider/instances/google" \
        -H "Authorization: Bearer $ADMIN_TOKEN" \
        -H "Content-Type: application/json" \
        -d "$PAYLOAD" >/dev/null
    echo "[Keycloak Google SSO] Identity Provider 'google' actualizado en realm '$REALM' (flujo directo + selector de cuenta Google)."
else
    curl -sf -X POST "$KEYCLOAK_URL/admin/realms/$REALM/identity-provider/instances" \
        -H "Authorization: Bearer $ADMIN_TOKEN" \
        -H "Content-Type: application/json" \
        -d "$PAYLOAD" >/dev/null
    echo "[Keycloak Google SSO] Identity Provider 'google' creado y habilitado en realm '$REALM' (flujo directo + selector de cuenta Google)."
fi

# 3. Habilitar post_logout_redirect_uri en donatrack-client para Single Logout OIDC limpio
CLIENT_JSON=$(curl -sf -H "Authorization: Bearer $ADMIN_TOKEN" \
    "$KEYCLOAK_URL/admin/realms/$REALM/clients?clientId=donatrack-client" 2>/dev/null || echo "[]")

UPDATED_CLIENT=$(python3 -c '
import json, sys
clients = json.loads(sys.stdin.read() or "[]")
if clients:
    c = clients[0]
    attrs = c.get("attributes") or {}
    attrs["post.logout.redirect.uris"] = "+"
    c["attributes"] = attrs
    print(c["id"] + "|" + json.dumps(c))
' <<< "$CLIENT_JSON")

if [ -n "$UPDATED_CLIENT" ]; then
    CID="${UPDATED_CLIENT%%|*}"
    CBODY="${UPDATED_CLIENT#*|}"
    curl -sf -X PUT "$KEYCLOAK_URL/admin/realms/$REALM/clients/$CID" \
        -H "Authorization: Bearer $ADMIN_TOKEN" \
        -H "Content-Type: application/json" \
        -d "$CBODY" >/dev/null || true
    echo "[Keycloak Google SSO] Single Logout (post.logout.redirect.uris) habilitado en donatrack-client."
fi
