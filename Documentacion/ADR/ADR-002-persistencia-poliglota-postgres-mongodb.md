# ADR-002: Persistencia políglota (PostgreSQL 16 + MongoDB 7) con Flyway

## Estado
Aceptado

## Fecha
2026-10-29

## Contexto
Los dominios de DonaTrack presentan perfiles de datos heterogéneos:
- `donaciones-service`, `incentivos-service` y `notificaciones-service` requieren integridad referencial, transacciones ACID, herencia relacional (`PersonaDonante` → `PersonaHumana`/`PersonaJuridica`), bloqueo optimista (`@Version`) y reportes agregados.
- `logistica-service` maneja documentos anidados de longitud variable (`Ruta` con lista embebida de `Parada`), evidencias de entrega y series temporales de alta escritura (`telemetria_gps`) con expiración automática.

## Decisión
Aplicar **persistencia políglota** respetando el patrón *Database-per-Service*:
1. **PostgreSQL 16** (4 bases lógicas aisladas: `donaciones_db`, `incentivos_db`, `notificaciones_db`, `keycloak_db`) gestionadas con **Spring Data JPA** y migraciones versionadas **Flyway** (`V1__baseline_schema.sql`).
2. **MongoDB 7.0** (`logistica_db`) exclusivamente en `logistica-service` mediante **Spring Data MongoDB**, con colecciones `camiones`, `rutas`, `entregas`, `telemetria_gps` (con índice **TTL de 30 días**, `expireAfterSeconds = 2592000`) y `donaciones_pendientes_lote`.

## Alternativas Consideradas

### Todo en PostgreSQL (usando columnas JSONB para logística)
- **Pros:** Un único motor de base de datos para operar.
- **Contras:** No cumple la consigna de persistencia políglota NoSQL para logística y exige limpieza manual periódica de telemetría GPS en lugar de índices TTL nativos.
- **Descartada.**

### Todo en MongoDB
- **Pros:** Esquema flexible en todos los servicios.
- **Contras:** Pierde integridad referencial fuerte y transacciones multi-tabla naturales para donaciones, necesidades, outbox e incentivos.
- **Descartada.**

## Consecuencias
- **Positivas:** Cada microservicio usa el motor óptimo para su patrón de acceso; la telemetría histórica se purga automáticamente a los 30 días sin jobs adicionales; Flyway asegura reproducibilidad de esquemas relacionales.
- **Trade-offs:** Mayor superficie de infraestructura en Docker Compose (dos motores de BD) y ausencia de joins físicos entre `logistica_db` y `donaciones_db` (resuelto vía contratos de eventos y consultas HTTP acotadas).
