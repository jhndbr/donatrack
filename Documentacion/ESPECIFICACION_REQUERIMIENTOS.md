# DonaTrack — Especificación de Requerimientos de Software (SRS)

> **Proyecto:** DonaTrack — Sistema de Gestión y Trazabilidad de Donaciones  
> **Contexto:** Trabajo Práctico Anual — Diseño de Sistemas de Información (DDSI 2026), UTN.BA  
> **Versión:** 1.0 · **Estado:** Implementado y verificado

---

## 1. Propósito y Alcance

**DonaTrack** es una plataforma distribuida diseñada para conectar **personas donantes** (humanas y jurídicas) con **entidades beneficiarias** (comedores, hogares, ONG), optimizando el ciclo completo de las donaciones solidarias:

1. Recepción y clasificación segmentada por subcategoría.
2. Asignación inteligente (*matchmaking*) basada en compatibilidad semántica y equidad territorial/histórica.
3. Planificación logística por lotes ($\le 100$ donaciones) con ruteo externo y seguimiento GPS en tiempo real.
4. Confirmación física auditable ("camión en puerta" + comprobante digital).
5. Gamificación e incentivos (misiones secuenciales, insignias, categorías y rankings mensuales).
6. Notificaciones multicanal (Email, SMS, WhatsApp y portal) con garantías de idempotencia y resiliencia.

---

## 2. Glosario de Dominio (Lenguaje Ubicuo)

| Término | Definición en el Dominio |
| :--- | :--- |
| **Persona Donante** | Actor que aporta bienes. Puede ser **Persona Humana** (DNI) o **Persona Jurídica** (CUIT/razón social). |
| **Entidad Beneficiaria** | Organización social registrada que declara necesidades materiales y recibe donaciones. |
| **Subcategoría** | **Unidad mínima indivisible** de asignación y trazabilidad. Una carga múltiple se segmenta automáticamente en una `Donacion` por cada combinación `(subcategoria, unidadMedida, fechaVencimiento, esUsado)`. |
| **Necesidad Material** | Demanda declarada por una entidad beneficiaria. Puede ser `EXTRAORDINARIA` (urgente) o `RECURRENTE` (con periodicidad `DIARIA` a `ANUAL`). Diferencia `cantidadCubierta` (asignada) de `cantidadRecibida` (entregada físicamente). |
| **Matchmaking** | Motor basado en el patrón *Strategy* que rankea necesidades candidatas para una donación mediante `CompatibilidadSemanticaStrategy` y `PrioridadSubatendidosStrategy`. |
| **Lote de Ruteo** | Conjunto de hasta **100 donaciones** en estado `ASIGNACION_REALIZADA` enviado de forma asíncrona al optimizador VRP externo, cuyo resultado retorna vía webhook `callback`. |
| **Camión en Puerta** | Estado operativo (`EN_PUERTA_SEDE`) registrado por el chofer al arribar a la sede beneficiaria; precondición obligatoria para que la entidad confirme la recepción. |
| **Transactional Outbox** | Patrón que persiste los eventos de dominio en la misma transacción SQL que modifica el agregado, publicándolos luego de forma confiable en RabbitMQ. |
| **Misión / Insignia** | Desafío secuencial por categoría (`COLABORADOR`, `SOSTENEDOR`, `TRANSFORMADOR`) que otorga un reconocimiento digital publicable en redes sociales vía n8n. |

---

## 3. Actores del Sistema

| Actor | Rol Técnico | Responsabilidades Principales |
| :--- | :--- | :--- |
| **Visitante Público** | Anónimo | Consultar landing, mapa público de impacto con entregas verificadas y comprobantes públicos. |
| **Persona Donante** | `ROLE_DONANTE` | Consultar sus donaciones e historial, seguir entregas en vivo, gestionar preferencias de notificación, visualizar misiones, insignias y analítica. |
| **Entidad Beneficiaria** | `ROLE_BENEFICIARIA` | Administrar necesidades materiales, seguir camiones asignados, confirmar recepciones (con camión en puerta) o reportar entregas fallidas. |
| **Chofer** | `ROLE_CHOFER` | Consultar rutas asignadas, iniciar/finalizar recorridos, emitir telemetría GPS, marcar arribo en puerta y reportar incidencias. |
| **Administrador** | `ROLE_ADMIN` | Gestionar flota y choferes, registrar donaciones/donantes, importar CSV masivo, configurar/ejecutar matchmaking, administrar vencimientos, bajas lógicas y rankings. |
| **Sistemas Externos** | Integraciones | Keycloak (OIDC/SSO), Georef AR / Nominatim, Optimizador VRP externo, Mailpit/SMTP, Twilio (SMS), Meta Cloud API (WhatsApp), n8n (difusión social). |

---

## 4. Requerimientos Funcionales (RF)

| ID | Módulo | Descripción del Requerimiento | Implementación Verificada |
| :--- | :--- | :--- | :--- |
| **RF-01** | Donaciones | Alta, modificación y baja lógica/reactivación de donantes (personas humanas y jurídicas) y entidades beneficiarias con normalización geográfica de direcciones. | `DonanteController`, `EntidadBeneficiariaController`, `NormalizacionDireccionService` (Georef AR → Nominatim → heurística). |
| **RF-02** | Donaciones | Importación masiva de donantes mediante archivo CSV en streaming sin agotar memoria (lotes JDBC de 500 registros). | `POST /api/v1/donantes/importar-csv`, `CsvDonanteImporterService`. |
| **RF-03** | Donaciones | Registro de donaciones con segmentación automática por subcategoría, carga de fotografías y almacenamiento seguro anti path-traversal. | `DonacionService.registrarCargaSegmentada()`, `FileStorageService`. |
| **RF-04** | Donaciones | Gestión de necesidades materiales (`EXTRAORDINARIA` / `RECURRENTE`) con reinicio automático programado de necesidades recurrentes. | `EntidadBeneficiariaController`, `DonacionesScheduler`. |
| **RF-05** | Donaciones | Motor de matchmaking con estrategias intercambiables (Compatibilidad Semántica con Levenshtein $\chi_1$, volumen $\chi_2$, urgencia $\chi_3$; y Prioridad a Subatendidos con factor $\alpha$ sobre últimos 90 días), configuración dinámica de pesos y cruce de Top 10. | `MatchmakingService`, `MatchmakingStrategyRegistry`, `CompatibilidadSemanticaStrategy`, `PrioridadSubatendidosStrategy`. |
| **RF-06** | Donaciones | Máquina de estados auditable de `Donacion` (`EN_DEPOSITO` → `ASIGNACION_REALIZADA` → `LISTA_PARA_ENTREGAR` → `EN_TRASLADO` → `ENTREGADA`, con ramas `ENTREGA_FALLIDA` y `VENCIDA`) y control diario de vencimientos. | `Donacion` (`@Version`), `HistorialEstadoDonacion`, `DonacionesScheduler`. |
| **RF-07** | Donaciones | Exposición de consultas flexibles vía GraphQL además de REST y filtros dinámicos (`Specification`) + paginación. | `DonacionGraphqlController` (`/graphql`), `DonacionSpecification`. |
| **RF-08** | Donaciones | Detección automática de donantes inactivos (>20 días sin actividad) para disparar recordatorios. | `DonacionesScheduler`, `DonanteInactivoEvent`. |
| **RF-09** | Logística | ABM de flota de camiones con ubicación GPS embebida en base de datos documental NoSQL (MongoDB). | `CamionController`, colección `camiones`. |
| **RF-10** | Logística | Planificación de rutas en lotes de hasta **100 donaciones** hacia ruteador VRP externo con consumo asíncrono vía callback idempotente y cola de pendientes no asignadas. | `PlanificacionRutasServiceImpl`, `ResilientRutaOptimizerClient`, `POST /api/v1/logistica/rutas/callback`. |
| **RF-11** | Logística | Seguimiento GPS en vivo con descarte de muestras fuera de orden y retención TTL de 30 días. | `TelemetriaController`, `UbicacionGPS` (`expireAfterSeconds = 2592000`). |
| **RF-12** | Logística | Flujo de entrega verificable: inicio de ruta, notificación de "camión en puerta", confirmación por entidad (bloqueada con `409 Conflict` si el camión no arribó), evidencias/comprobante digital y gestión de entregas fallidas replanificables. | `EntregaController`, `EntregaServiceImpl`, `CamionEnPuertaEvent`, `EntregaConfirmadaEvent`, `EntregaFallidaEvent`. |
| **RF-13** | Incentivos | Sistema de gamificación con 7 misiones secuenciales en 3 categorías (`COLABORADOR` → `SOSTENEDOR` → `TRANSFORMADOR`), rachas mensuales, insignias con visibilidad configurable y analítica de 6 meses. | `IncentivosService`, `IncentivosDataInitializer`, `IncentivosController`. |
| **RF-14** | Incentivos | Ranking mensual automático de donantes y difusión automática de insignias en redes sociales mediante webhook n8n. | `IncentivosScheduler`, `docker/n8n/workflow-difusion-insignias.json`. |
| **RF-15** | Notificaciones | Despacho multicanal desacoplado (`EMAIL`, `SMS`, `WHATSAPP`, `NINGUNO`) con plantillas HTML, auditoría de entregas, bandeja de no leídas y dedup de eventos. | `NotificationDispatcher`, 4 implementaciones de `NotificationSender`, `NotificacionesController`. |
| **RF-16** | Frontend | Portales web SSR diferenciados por rol (`Admin`, `Donante`, `Beneficiaria`, `Chofer`), mapa público Leaflet, tracking en vivo con visibilidad por rol y SSO con Keycloak/Google. | `frontend-service` (28 vistas Thymeleaf, `TrackingVisibilityService`, `KeycloakAdminService`). |

---

## 5. Requerimientos No Funcionales (RNF)

| ID | Atributo de Calidad | Especificación | Mecanismo Implementado |
| :--- | :--- | :--- | :--- |
| **RNF-01** | **Desacoplamiento y Escalabilidad** | Los servicios deben desplegarse y escalar de forma independiente sin compartir bases de datos. | Arquitectura de 6 microservicios + `common-dtos`, patrón *Database-per-Service*. |
| **RNF-02** | **Persistencia Políglota** | Datos transaccionales en RDBMS y datos geoespaciales/logísticos en NoSQL documental. | PostgreSQL 16 + Flyway (`donaciones`, `incentivos`, `notificaciones`, `keycloak`) y MongoDB 7 (`logistica`). |
| **RNF-03** | **Consistencia Eventual y Tolerancia a Fallos** | Sin pérdida de eventos ante caídas del broker ni procesamiento duplicado por reintentos. | *Transactional Outbox* (`OutboxPublisher`), reintentos AMQP (3x), DLQ (`donatrack.dlx` → `dlq.notificaciones`, `dlq.incentivos`) e idempotencia por clave única en DB. |
| **RNF-04** | **Concurrencia** | Prevenir condiciones de carrera al asignar o transicionar donaciones y necesidades. | Bloqueo optimista (`@Version`) en `Donacion`, `EntidadBeneficiaria`, `NecesidadMaterial` y `OutboxEvent`. |
| **RNF-05** | **Seguridad Perimetral e Identidad** | Autenticación centralizada, validación criptográfica de tokens y protección contra abuso. | Keycloak 24 (OIDC/JWT RS256 + JWKS cacheado + Google SSO), `AuthenticationGatewayFilter` (anti-spoofing de headers), `RateLimitingFilter` (120 req/min/IP, tope 10.000 buckets), BCrypt en respaldo local y cookies `HttpOnly` + `SameSite=Lax`. |
| **RNF-06** | **Resiliencia ante Terceros** | Caídas de Georef AR, VRP externo, SMTP/Twilio/WhatsApp o n8n no deben bloquear el negocio. | Cadena de 4 niveles en direcciones, `ResilientRutaOptimizerClient` → `MockVrpOptimizerClient`, modos simulados en SMS/WA, webhook n8n fire-and-forget con timeout 2s/3s. |
| **RNF-07** | **Observabilidad y Trazabilidad** | Correlación distribuida de requests y monitoreo de salud/métricas en tiempo real. | `X-Correlation-Id` y `X-Trace-Id` propagados desde Gateway a todos los servicios, Spring Actuator + Micrometer Prometheus + dashboard Grafana (`donatrack-overview.json`). |
| **RNF-08** | **Mantenibilidad y Calidad** | Suite automatizada de pruebas, contrato de errores estándar y CI reproducible. | 37 clases de test (287 `@Test`), `ProblemDetail` (RFC 7807), OpenAPI/Swagger, GitHub Actions (`./mvnw verify` + JaCoCo), Docker Compose multi-perfil. |

---

## 6. Restricciones Técnicas y de Cátedra

- **Stack obligatorio:** Java 21, Spring Boot 3.2.5, Spring Cloud 2023.0.1, Maven multimódulo.
- **NoSQL exclusivo en Logística:** MongoDB 7.0 reservado para `logistica-service`.
- **Frontend desacoplado SSR:** Renderizado del lado del servidor con Thymeleaf consumiendo exclusivamente el `api-gateway` (`:8080`).
- **Tope de lote VRP:** Máximo estricto de 100 donaciones por solicitud al optimizador de rutas.
- **Portabilidad:** Ejecución reproducible tanto en Linux/macOS (`donatrack.sh`) como en Windows (`donatrack.ps1` / `donatrack.bat`) y completamente contenedorizada (`docker compose --profile full`).
