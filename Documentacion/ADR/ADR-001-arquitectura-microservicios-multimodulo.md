# ADR-001: Arquitectura de microservicios en monorepo Maven multimódulo

## Estado
Aceptado

## Fecha
2026-10-29

## Contexto
DonaTrack debe resolver dominios con ritmos de cambio, modelos de datos y cargas operativas muy diferentes: gestión transaccional de donaciones y matchmaking, ruteo logístico con telemetría GPS de alta frecuencia, gamificación/incentivos y despacho de notificaciones multicanal. Al mismo tiempo, se trata de un equipo académico que necesita compilar, testear y versionar contratos compartidos sin fricción operativa excesiva.

## Decisión
Adoptar una **arquitectura de 6 microservicios desacoplados más una librería de contratos (`common-dtos`)**, organizados dentro de un **monorepo Maven multimódulo** (`com.donatrack:donatrack-parent`, Java 21, Spring Boot 3.2.5, Spring Cloud 2023.0.1):
- `api-gateway` (`:8080`)
- `donaciones-service` (`:8082`)
- `logistica-service` (`:8083`)
- `incentivos-service` (`:8084`)
- `notificaciones-service` (`:8085`)
- `frontend-service` (`:8086`)
- `common-dtos` (JAR compartido de enums, DTOs y eventos)

## Alternativas Consideradas

### Monolito modular único
- **Pros:** Despliegue más simple, transacciones ACID locales entre todos los dominios.
- **Contras:** Acopla la carga de telemetría GPS y notificaciones al núcleo transaccional; no satisface el requerimiento de desacoplamiento de servicios e independencia de persistencia del TP Anual.
- **Descartada:** Incumple los requisitos arquitectónicos de la cátedra y dificulta escalar módulos de forma independiente.

### Múltiples repositorios Git (Polyrepo)
- **Pros:** Aislamiento total de pipelines por equipo.
- **Contras:** Alto costo de sincronización de `common-dtos`, complejidad innecesaria para ejecutar pruebas E2E locales y CI unificada.
- **Descartada:** El monorepo multimódulo permite `./mvnw verify` atómico y evolución coordinada de contratos.

## Consecuencias
- **Positivas:** Despliegue independiente por contenedor (`Dockerfile` por servicio), aislamiento de fallas, compilación y cobertura JaCoCo centralizadas en `.github/workflows/ci.yml`.
- **Trade-offs:** Requiere gestión explícita de consistencia eventual entre servicios (ver [ADR-003](ADR-003-mensajeria-asincrona-outbox-dlq.md)) y trazabilidad distribuida (`X-Correlation-Id`).
