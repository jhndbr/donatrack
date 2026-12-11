# DonaTrack — Estrategia de Pruebas, Calidad y CI/CD

Este documento describe la pirámide de testing implementada en **DonaTrack**, el inventario verificable de pruebas por módulo, la suite E2E y el pipeline de Integración Continua (CI/CD).

---

## 1. Estrategia y Pirámide de Testing

DonaTrack aplica pruebas automatizadas en **cuatro niveles complementarios** para asegurar integridad de dominio, contratos de mensajería, seguridad perimetral y flujos completos extremo a extremo:

1. **Pruebas de Contrato (`common-dtos`):** Verifican serialización/deserialización JSON de eventos RabbitMQ, normalización de `CanalNotificacion` (`@JsonCreator`) e inmutabilidad de contratos compartidos.
2. **Pruebas Unitarias de Dominio y Servicios (JUnit 5 + Mockito):** Cubren la máquina de estados de `Donacion`, fórmulas matemáticas del motor de matchmaking (Levenshtein, ratio de volumen, prioridad subatendidos), importación CSV en streaming, normalización Georef AR con fallbacks, patrón Transactional Outbox, particionado en lotes $\le 100$ del VRP, telemetría GPS fuera de orden, gamificación secuencial e idempotencia de consumidores AMQP.
3. **Pruebas de Capa Web, Seguridad y Contexto (`@WebMvcTest` / `@SpringBootTest` + MockMvc + H2):** Validan controladores REST, serialización de errores, filtros del `api-gateway` (validación JWT RS256/HS256, rechazo de `alg: none`, anti-spoofing de headers, Rate Limiting Token Bucket), seguridad BCrypt/RBAC y las 28 vistas Thymeleaf de `frontend-service`.
4. **Pruebas End-to-End (E2E) Automatizadas:** Scripts `scripts/test-e2e.sh` (Linux/macOS) y `scripts/windows/test-e2e.ps1` (Windows) que verifican salud de todos los servicios y ejecutan el ciclo completo real contra PostgreSQL, MongoDB, RabbitMQ y Mailpit.

---

## 2. Inventario de Pruebas Automatizadas (37 Clases · 287 Métodos `@Test`)

| Módulo | Clases | Métodos `@Test` | Foco Principal de Cobertura |
| :--- | :---: | :---: | :--- |
| **`donaciones-service`** | 14 | 78 | `DonacionStateTest`, `Fase1DominioTest`, `MatchmakingStrategyTest`, `Fase3MatchmakingTest`, `MatchmakingServiceTest`, `DonacionServiceTest`, `Fase2ServiciosTest`, `CsvDonanteImporterTest`, `NormalizacionDireccionTest`, `OutboxPublisherTest`, `DonacionesSchedulerTest`, `LogisticaEventConsumerTest`, `DonacionControllerTest` (`@WebMvcTest`), `Fase4DtoYMapaTest`. |
| **`logistica-service`** | 9 | 74 | `LogisticaBatchRutaTest` (lotes $\le 100$), `PlanificacionRutasServiceTest`, `FlotaServiceTest`, `TelemetriaServiceTest`, `EntregaServiceTest`, `FlujoIntegralDonacionLogisticaTest`, `FlujoLlegadaRecepcionEntregaTest`, `EntregaControllerTest` (`@WebMvcTest`), `RutaControllerTest` (`@WebMvcTest`). |
| **`frontend-service`** | 2 | 61 | `FrontendControllersTest` (`@SpringBootTest`, 59 tests cubriendo portales Admin, Donante, Beneficiaria, Chofer, público y tracking) y `AuthServiceSecurityTest` (BCrypt, sesiones y RBAC). |
| **`notificaciones-service`** | 5 | 31 | `NotificacionesConsumersTest` (10 colas + DLQ), `NotificationDispatcherTest`, `NotificationSendersTest` (Email/SMS/WA/SoloPortal), `NotificacionesServiceTest` (idempotencia/lectura), `NotificacionesControllerTest` (`@WebMvcTest`). |
| **`incentivos-service`** | 4 | 24 | `IncentivosProgresoTest` (misiones secuenciales, insignias y ascensos), `DonacionEventConsumerTest` (idempotencia AMQP), `IncentivosSchedulerTest` (ranking mensual y rachas), `IncentivosControllerTest` (`@WebMvcTest`). |
| **`api-gateway`** | 2 | 13 | `GatewayFiltersTest` (validación JWT, rechazo `alg: none`, depuración de headers, Rate Limiting `429`, `X-Correlation-Id`) y `ApiGatewayApplicationTest` (`@SpringBootTest`). |
| **`common-dtos`** | 1 | 6 | `CommonDtosContractTest` (contratos JSON de eventos y enums compartidos). |
| **Total** | **37** | **287** | **Cobertura integral sobre los 7 módulos Maven.** |

---

## 3. Comandos de Ejecución

```bash
# Ejecutar toda la suite unitaria y de integración de los 7 módulos
./mvnw test

# Verificación completa multimódulo con generación de reportes JaCoCo
./mvnw verify

# Iteración rápida en un módulo puntual
./mvnw -pl donaciones-service test
./mvnw -pl logistica-service test

# Prueba E2E contra stack levantado (infraestructura + 6 microservicios)
./scripts/test-e2e.sh
```

Los reportes de cobertura de código **JaCoCo (`0.8.12`)** se generan en:
`<modulo>/target/site/jacoco/index.html`

---

## 4. Pipeline de Integración Continua (GitHub Actions)

Configurado en [`.github/workflows/ci.yml`](../.github/workflows/ci.yml):
- **Disparadores:** `push` y `pull_request` sobre ramas `main` y `develop`.
- **Entorno:** `ubuntu-latest` con **JDK 21 (Eclipse Temurin)** y caché de dependencias Maven.
- **Compuerta de calidad:** Ejecuta `./mvnw verify --no-transfer-progress` compilando los 7 módulos y corriendo los 287 tests automatizados.
- **Artefactos:** Publica los reportes de cobertura JaCoCo (`*/target/site/jacoco/**`) en cada ejecución (`if: always()`).

---

## 5. Criterios de Calidad y Buenas Prácticas Aplicadas

- **Manejo uniforme de excepciones:** `GlobalExceptionHandler` basado en `ProblemDetail` (RFC 7807) en todos los microservicios backend.
- **Seguridad defensiva:** Validación Jakarta Bean Validation (`@Valid`) en endpoints, prevención de *path traversal* en carga de imágenes (`FileStorageService`), hashing BCrypt y validación criptográfica de tokens en Gateway.
- **Aislamiento de tests:** Los tests relacionales utilizan base en memoria H2 + Mockito sin requerir Docker activo, lo que permite correr `./mvnw verify` en cualquier máquina o runner CI en menos de un minuto.
