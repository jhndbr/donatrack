# ADR-005: Seguridad centralizada con Keycloak 24 (OIDC/JWKS) y perímetro en API Gateway

## Estado
Aceptado

## Fecha
2026-11-18

## Contexto
DonaTrack expone 4 microservicios de negocio y un portal web con 4 roles diferenciados (`ROLE_ADMIN`, `ROLE_DONANTE`, `ROLE_BENEFICIARIA`, `ROLE_CHOFER`), además de requerir soporte para inicio de sesión social (Google SSO) y protección contra abuso de endpoints. Duplicar lógica de emisión/validación de credenciales en cada microservicio incrementaría el riesgo de vulnerabilidades e inconsistencias.

## Decisión
Adoptar un esquema de **seguridad centralizada en dos capas**:
1. **Identity Provider — Keycloak 24.0.5** (realm `donatrack` preconfigurado en `docker/keycloak/realm-donatrack.json`, persistido en `keycloak_db`): gestiona usuarios, roles, protección contra fuerza bruta, OAuth2/OIDC y opcionalmente Google Identity Provider (`scripts/configure-keycloak-google.sh` / `.ps1`). `KeycloakAdminService` en `frontend-service` permite aprovisionamiento dinámico.
2. **Perímetro en `api-gateway` (`:8080`)**:
   - `AuthenticationGatewayFilter`: elimina headers internos falsificables (`X-Authenticated-User`, `X-Gateway-Verified`, `X-User-Id`, `X-User-Roles`), rechaza `alg: none`, valida criptográficamente JWT **RS256** contra las claves públicas **JWKS de Keycloak** (cacheadas 5 minutos) y **HS256** en tiempo constante, verifica `exp`/`nbf` e inyecta identidad verificada hacia los servicios downstream.
   - `RateLimitingFilter`: Token Bucket reactivo por IP (`120 req/min`, límite de `10.000` buckets con evicción para prevenir OOM).
   - `ObservabilityAndCorrelationGatewayFilter`: genera/propaga `X-Correlation-Id` y `X-Trace-Id`.
3. **Respaldo controlado en desarrollo (`AuthService`)**: almacén local con hashing **BCrypt** para garantizar operabilidad en entornos locales sin Keycloak, con cookies de sesión `HttpOnly` y `SameSite=Lax`.

## Alternativas Consideradas

### JWT emitido manualmente por un microservicio propio de Auth
- **Pros:** Menor consumo de memoria en Docker.
- **Contras:** Obliga a implementar y mantener rotación de claves, brute-force protection, flujos OAuth2/Google SSO y gestión de sesiones/refresh tokens desde cero.
- **Descartada:** Keycloak resuelve estándares OIDC/OAuth2 de forma madura y auditable.

### Validar JWT en cada microservicio sin Gateway
- **Pros:** Defensa en profundidad nativa por servicio.
- **Contras:** Expone puertos internos al cliente y multiplica configuración de CORS, rate limiting y JWKS.
- **Descartada como perímetro principal** (manteniendo igual `X-Gateway-Verified` y aislamiento de red en Docker).

## Consecuencias
- **Positivas:** Un único punto de entrada auditable, validación criptográfica real (RS256/JWKS + HS256), soporte nativo para Google SSO y protección uniforme contra DoS básico.
- **Trade-offs:** Dependencia operativa de Keycloak en el perfil completo (mitigada por el respaldo BCrypt en desarrollo local).
