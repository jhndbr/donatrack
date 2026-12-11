# DonaTrack — Documentación Técnica de Arquitectura y Funcionamiento Integral

> **Proyecto:** DonaTrack — Sistema de Gestión y Trazabilidad de Donaciones (TP Anual DDSI 2026, UTN.BA)  
> **Stack:** Java 21 · Spring Boot 3.2.5 · Spring Cloud 2023.0.1 · PostgreSQL 16 · MongoDB 7 · RabbitMQ 3.13 · Keycloak 24 · Thymeleaf · Docker Compose

Este documento detalla de forma exhaustiva el funcionamiento real del sistema, cada módulo, los contratos de eventos, el esquema de autenticación y autorización, la topología de RabbitMQ, las normalizaciones, los algoritmos de dominio, la persistencia políglota y todas las integraciones internas y externas.

---

## Índice

1. [Visión General y Arquitectura](#1-visión-general-y-arquitectura)
2. [Contratos Compartidos (`common-dtos`)](#2-contratos-compartidos-common-dtos)
3. [Autenticación, Autorización y Seguridad](#3-autenticación-autorización-y-seguridad)
4. [Normalizaciones y Reglas de Dominio Críticas](#4-normalizaciones-y-reglas-de-dominio-críticas)
5. [Mensajería Asíncrona y Topología RabbitMQ](#5-mensajería-asíncrona-y-topología-rabbitmq)
6. [Detalle Módulo por Módulo](#6-detalle-módulo-por-módulo)
   - [6.1 `api-gateway` (:8080)](#61-api-gateway-8080)
   - [6.2 `donaciones-service` (:8082)](#62-donaciones-service-8082)
   - [6.3 `logistica-service` (:8083)](#63-logistica-service-8083)
   - [6.4 `incentivos-service` (:8084)](#64-incentivos-service-8084)
   - [6.5 `notificaciones-service` (:8085)](#65-notificaciones-service-8085)
   - [6.6 `frontend-service` (:8086)](#66-frontend-service-8086)
7. [Matriz Completa de Integraciones](#7-matriz-completa-de-integraciones)
8. [Persistencia Políglota e Inicialización de Datos](#8-persistencia-políglota-e-inicialización-de-datos)
9. [Observabilidad, Despliegue y Scripts Operativos](#9-observabilidad-despliegue-y-scripts-operativos)

---

## 1. Visión General y Arquitectura

DonaTrack sigue una arquitectura de **microservicios desacoplados con base de datos por servicio** (*Database-per-Service*) y **comunicación híbrida**:
- **Síncrona (HTTP/REST y GraphQL):** Orquestada a través del `api-gateway` (`:8080`) para el cliente web `frontend-service` (`:8086`), más consultas puntuales síncronas entre `logistica-service` y `donaciones-service` para enriquecimiento y actualización de estados.
- **Asíncrona (Event-Driven sobre RabbitMQ):** Desacopla los efectos secundarios de dominio (incentivos, gamificación, notificaciones multicanal y sincronización de entregas) garantizando consistencia eventual mediante **Transactional Outbox** e **idempotencia por clave de evento**.

```mermaid
flowchart LR
    User["Usuario / Navegador"] --> Front["frontend-service :8086<br/>(Thymeleaf SSR)"]
    Front -->|OIDC Password Grant| KC["Keycloak 24 :8081<br/>(Realm: donatrack)"]
    Front -->|HTTP + Bearer JWT| GW["api-gateway :8080<br/>(JWT, RateLimit, TraceId)"]

    GW --> Don["donaciones-service :8082<br/>(REST + GraphQL)"]
    GW --> Log["logistica-service :8083"]
    GW --> Inc["incentivos-service :8084"]
    GW --> Not["notificaciones-service :8085"]

    Don --> PGDon[("PostgreSQL<br/>donaciones_db")]
    Inc --> PGInc[("PostgreSQL<br/>incentivos_db")]
    Not --> PGNot[("PostgreSQL<br/>notificaciones_db")]
    KC --> PGKC[("PostgreSQL<br/>keycloak_db")]
    Log --> Mongo[("MongoDB 7<br/>logistica_db")]

    Log -->|HTTP Sync| Don
    Don -->|Outbox Publisher| RMQ(("RabbitMQ :5672<br/>donatrack.events.exchange"))
    Log -->|Publish Events| RMQ
    Inc -->|Publish Events| RMQ

    RMQ -->|entregas| Don
    RMQ -->|donaciones / entregas| Inc
    RMQ -->|10 colas + DLQ| Not

    Don -->|Normalización| Geo["Georef AR / Nominatim"]
    Log -->|Lotes <= 100 + Callback| VRP["VRP Optimizer / Mock"]
    Inc -->|Webhook Insignias| N8N["n8n :5678"]
    Not -->|SMTP / SMS / WA| Canales["Mailpit :1025 · Twilio · Meta WA"]
```

---

## 2. Contratos Compartidos (`common-dtos`)

El módulo `common-dtos` (`com.donatrack.common`) centraliza los contratos inmutables que comparten los microservicios para evitar acoplamiento de entidades de dominio.

### Enums (`com.donatrack.common.enums`)
- **`EstadoDonacion`**: `EN_DEPOSITO`, `ASIGNACION_REALIZADA`, `LISTA_PARA_ENTREGAR`, `EN_TRASLADO`, `ENTREGADA`, `ENTREGA_FALLIDA`, `VENCIDA`.
- **`CategoriaDonante`**: `COLABORADOR(1)`, `SOSTENEDOR(2)`, `TRANSFORMADOR(3)`.
- **`CanalNotificacion`**: `EMAIL`, `SMS`, `WHATSAPP`, `NINGUNO` (`@JsonCreator fromString` normaliza `TELEFONO`/`PHONE`/`CELULAR` → `SMS`; `NINGUNO` envía solo al portal; fallback `EMAIL`).
- **`TipoNecesidad`**: `EXTRAORDINARIA`, `RECURRENTE`.
- **`PeriodoNecesidad`**: `DIARIA`, `SEMANAL`, `QUINCENAL`, `MENSUAL`, `BIMESTRAL`, `TRIMESTRAL`, `SEMESTRAL`, `ANUAL`.

### DTOs (`com.donatrack.common.dto`)
- **`NotificacionRequestDto`**: `destinatario`, `canal`, `asunto`, `cuerpo`.

### Eventos de Dominio (`com.donatrack.common.events`)
Todos implementan `Serializable` e incluyen `LocalDateTime timestamp`:

| Evento | Productor | Routing Key | Campos Principales |
| :--- | :--- | :--- | :--- |
| `DonacionRegistradaEvent` | `donaciones-service` | `donacion.registrada` | `idDonacion`, `idDonante`, `nombreDonante`, `emailDonante`, `canalPreferido`, `contactoPreferido`, `categoria`, `subcategoria`, `cantidad`, `unidadMedida` |
| `DonacionAsignadaEvent` | `donaciones-service` | `donacion.asignada` | `idDonacion`, `categoria`, `subcategoria`, `cantidad`, `unidadMedida`, `idEntidadBeneficiaria`, `nombreEntidad`, `emailEntidad`, `idDonante`, `emailDonante`, `nombreDonante`, `canalPreferidoDonante`, `contactoPreferidoDonante` |
| `DonanteRegistradoEvent` | `donaciones-service` | `donante.registrado` | `idDonante`, `nombreDonante`, `emailDonante`, `canalPreferido`, `contactoPreferido`, `usernameGenerado`, `passwordTemporal`, `origenRegistro` |
| `DonanteInactivoEvent` | `donaciones-service` | `donante.inactivo` | `idDonante`, `nombre`, `email`, `diasInactivo`, `canalPreferido`, `contactoPreferido` |
| `RutaIniciadaEvent` | `logistica-service` | `ruta.iniciada` | `idRuta`, `patenteCamion`, `idsDonaciones`, `emailsNotificar`, `linkSeguimiento` |
| `CamionEnPuertaEvent` | `logistica-service` | `camion.en-puerta` | `idEntrega`, `idDonacion`, `idEntidadBeneficiaria`, `nombreEntidad`, `emailEntidad`, `patenteCamion`, `observaciones`, `linkConfirmacion` |
| `EntregaConfirmadaEvent` | `logistica-service` | `entrega.confirmada` | `idEntrega`, `idDonacion`, `idDonante`, `idEntidadBeneficiaria`, `patenteCamion`, `comprobanteUrl`, `emailDonante`, `emailEntidad`, `canalPreferidoDonante`, `contactoPreferidoDonante` |
| `EntregaFallidaEvent` | `logistica-service` | `entrega.fallida` | `idEntrega`, `idDonacion`, `idDonante`, `idEntidadBeneficiaria`, `motivoFalla`, `replanificable`, `emailDonante`, `emailEntidad`, `canalPreferidoDonante`, `contactoPreferidoDonante` |
| `MisionCumplidaEvent` | `incentivos-service` | `mision.cumplida` | `idDonante`, `nombreDonante`, `emailDonante`, `tipoMision`, `nombreInsignia`, `descripcionInsignia`, `categoriaActual`, `canalPreferido`, `contactoPreferido` |
| `CategoriaAscendidaEvent` | `incentivos-service` | `categoria.ascendida` | `idDonante`, `nombreDonante`, `emailDonante`, `categoriaPrevia`, `nuevaCategoria`, `canalPreferido`, `contactoPreferido` |

---

## 3. Autenticación, Autorización y Seguridad

El modelo de seguridad combina **Keycloak 24 (OIDC/JWT)**, validación perimetral en **`api-gateway`** y control de sesiones/roles en **`frontend-service`**.

### 3.1 Identity Provider: Keycloak 24 (`docker/keycloak/realm-donatrack.json`)
- **Realm:** `donatrack` (*DonaTrack Solidario*, `registrationAllowed: true`, `bruteForceProtected: true`, persistido en `keycloak_db`).
- **Cliente OIDC:** `donatrack-client` (cliente público con `directAccessGrantsEnabled: true` y `standardFlowEnabled: true`, redirect URIs en `:8080`, `:8086`, `:3000`).
- **Roles de Realm:** `ROLE_ADMIN`, `ROLE_DONANTE`, `ROLE_BENEFICIARIA`, `ROLE_CHOFER`.
- **Usuarios preaprovisionados:**
  - `admin` (`admin@donatrack.org` / `admin123`) → `ROLE_ADMIN`
  - `juan.donante@example.com` (`donante123`) → `ROLE_DONANTE`
  - `esperanza@comedor.org` (`comedor123`) → `ROLE_BENEFICIARIA`
  - `chofer` (`chofer@donatrack.org` / `chofer123`) → `ROLE_CHOFER`

### 3.2 Flujo de Autenticación en `frontend-service` (`AuthService` + `AuthInterceptor`)
1. **Intento primario con Keycloak:** `AuthService` realiza un POST OIDC Direct Access Grant (`grant_type=password`) contra `{keycloakUrl}/realms/donatrack/protocol/openid-connect/token` con `client_id=donatrack-client`. Si obtiene un `access_token`, crea el objeto `UserSession` en `HttpSession` (`http-only: true`, `same-site: lax`) guardando el JWT.
2. **Respaldo con credenciales locales (`credenciales-locales.properties`):** Si Keycloak no está disponible o el usuario fue registrado dinámicamente desde el portal/CSV, `AuthService` valida contra un almacén en memoria sincronizado con `frontend-service/data/credenciales-locales.properties` usando **BCrypt** (`BCryptPasswordEncoder`, con migración automática de entradas en texto plano) y consulta `donaciones-service` para resolver `donanteId` o `entidadId`.
3. **Control de acceso por ruta (`WebMvcSecurityConfig` + `AuthInterceptor`):**
   - Rutas públicas sin sesión: `/`, `/login`, `/logout`, `/registro/**`, `/comprobantes/**`, `/privacidad`, `/api/direcciones/**`, `/uploads/**`, `/api/v1/donaciones/imagenes/**` y estáticos.
   - Rutas protegidas por rol: `/admin/**` (`ROLE_ADMIN`), `/donante/**` (`ROLE_DONANTE`), `/beneficiaria/**` (`ROLE_BENEFICIARIA`), `/chofer/**` (`ROLE_CHOFER`). `ROLE_ADMIN` tiene acceso transversal a todos los portales.
4. **Propagación de identidad (`ApiClientService`):** Cada request saliente hacia `api-gateway` incluye `Authorization: Bearer <accessToken>`, `X-User-Id`, `X-User-Roles`, `X-Correlation-Id` y `X-Trace-Id`.

### 3.3 Seguridad Perimetral en `api-gateway`
Tres filtros globales procesan todo el tráfico:
1. **`ObservabilityAndCorrelationGatewayFilter` (`HIGHEST_PRECEDENCE`):** Propaga o genera `X-Correlation-Id` (UUID) y `X-Trace-Id` en request y response; traduce errores de servicios downstream a JSON controlado (`504 Gateway Timeout` o `503 Service Unavailable`).
2. **`RateLimitingFilter` (`HIGHEST_PRECEDENCE`):** Implementa **Token Bucket en memoria por IP** (`ConcurrentHashMap`, tope `10.000` buckets con evicción automática). Límite por defecto: **120 req/min** (`donatrack.gateway.rate-limit.capacity`). Excluye `/actuator/**`, agrega headers `X-RateLimit-Limit` y `X-RateLimit-Remaining`, y responde `429 Too Many Requests` + `Retry-After: 60` al agotarse.
3. **`AuthenticationGatewayFilter` (`HIGHEST_PRECEDENCE + 10`):**
   - Elimina headers potencialmente falsificados (`X-Authenticated-User`, `X-Gateway-Verified`).
   - Valida el JWT en `Authorization: Bearer <token>`: rechaza `alg: none`, verifica firma criptográfica `HS256` en tiempo constante (`MessageDigest.isEqual`) o firma `RS256` contra las claves públicas **JWKS de Keycloak** (cacheadas 5 minutos), y comprueba `exp` y `nbf`.
   - Extrae `sub` (fallback `preferred_username`) y roles (`realm_access.roles` o `roles`), inyectando `X-Gateway-Verified: true`, `X-User-Id`, `X-Authenticated-User` y `X-User-Roles`.
   - Configurable mediante `donatrack.gateway.security.enforce-strict-jwt` (por defecto `false` para pruebas locales sin token; al activarse en `true`, exige JWT salvo en rutas públicas como `/api/v1/donaciones/publico/**`, `/api/v1/direcciones/**`, `/actuator/**` y registros `POST`).

---

## 4. Normalizaciones y Reglas de Dominio Críticas

### 4.1 Normalización de Direcciones (`NormalizacionDireccionService`)
Expuesta en `GET /api/v1/direcciones/normalizar?direccion=...` y utilizada automáticamente al registrar donantes y entidades beneficiarias. Opera con una cadena de 4 niveles de resiliencia:
1. **Nivel 1 — Georef AR (API oficial del Estado Argentino):** Consulta `https://apis.datos.gob.ar/georef/api/direcciones` (timeout `4000ms`), extrayendo dirección normalizada, provincia, localidad, `latitud` y `longitud`.
2. **Nivel 2 — OpenStreetMap Nominatim:** Fallback geográfico (`countrycodes=ar&format=json&limit=1`) si Georef no devuelve coincidencias o no responde.
3. **Nivel 3 — Heurística estructural:** Valida formato calle + altura descartando textos ficticios.
4. **Nivel 4 — Fallback permisivo:** Cuando `donatrack.georef.strict=false` (valor por defecto en desarrollo), permite operar sin bloquear el alta si las APIs externas están caídas.

### 4.2 Segmentación por Subcategoría (`DonacionService.registrarCargaSegmentada`)
La **`Subcategoria`** es la unidad mínima indivisible de asignación y trazabilidad. Al recibir una carga múltiple de bienes (`List<BienDonado>`), el sistema los agrupa automáticamente mediante la clave compuesta:
```text
subcategoria + "_" + unidadMedida + "_" + fechaVencimiento + "_" + (esUsado ? "USADO" : "NUEVO")
```
Cada grupo genera una entidad `Donacion` independiente con su propio ciclo de vida y su propio `DonacionRegistradaEvent` en el Outbox. Si se indicó una `entidadId` destino, se invoca inmediatamente `asignarDonacion`.

### 4.3 Motor de Matchmaking — Patrón Strategy (`com.donatrack.donaciones.matchmaking`)
`MatchmakingStrategyRegistry` autodescubre todas las implementaciones de `MatchmakingStrategy`. Al evaluar una donación (`GET /api/v1/donaciones/{id}/matchmaking`), `MatchmakingService` calcula dos rankings Top 10 y devuelve además su intersección (`coincidenciasDestacadas`):

1. **`CompatibilidadSemanticaStrategy`**:
   $$Score = a_1 \cdot \chi_1 + a_2 \cdot \chi_2 + a_3 \cdot \chi_3$$
   - **$\chi_1$ (Similitud textual — Distancia de Levenshtein):** $1 - \frac{\text{levenshtein}(\text{descBienes}, \text{descNecesidad})}{\max(\text{len}_1, \text{len}_2)}$, acotado a $[0, 1]$.
   - **$\chi_2$ (Ratio de volumen):** Sea $r = \frac{\text{cantidadDonada}}{\text{cantidadRequerida}}$; si $r \le 1 \Rightarrow \chi_2 = r$, si $r > 1 \Rightarrow \chi_2 = \frac{1}{r}$ ($0$ si $\text{cantidadRequerida} \le 0$).
   - **$\chi_3$ (Prioridad por tipo de necesidad):** $1.0$ para `EXTRAORDINARIA`, $0.5$ para `RECURRENTE`.
   - **Pesos persistidos en `ConfiguracionMatchmaking` (singleton `id=1`):** Por defecto $a_1 = 0.40$, $a_2 = 0.40$, $a_3 = 0.20$, validando invariante $|a_1 + a_2 + a_3 - 1.0| \le 0.001$ (modificables vía `PUT /api/v1/donaciones/matchmaking/config`).

2. **`PrioridadSubatendidosStrategy`**:
   $$S_{sub} = \frac{1}{1 + \alpha \cdot N}$$
   - **$\alpha$:** Factor de decaimiento configurable (por defecto `0.10`).
   - **$N$:** Cantidad dinámica de donaciones en estado `ENTREGADA` recibidas por la entidad beneficiaria en los **últimos 90 días** (`countEntregadasRecientesByEntidadId`).

### 4.4 Máquina de Estados de Donación (`Donacion`)
Protegida por **bloqueo optimista (`@Version`)** y auditada en cada transición mediante `HistorialEstadoDonacion` (`estadoAnterior`, `nuevoEstado`, `usuarioResponsable`, `justificacion`, `fechaHora`):

```mermaid
stateDiagram-v2
    [*] --> EN_DEPOSITO
    EN_DEPOSITO --> ASIGNACION_REALIZADA: asignarA()
    ASIGNACION_REALIZADA --> EN_DEPOSITO: desasignar() [revierte cobertura]
    ASIGNACION_REALIZADA --> LISTA_PARA_ENTREGAR: marcarListaParaEntregar() [lote VRP]
    LISTA_PARA_ENTREGAR --> EN_TRASLADO: iniciarTraslado() [ruta iniciada]
    EN_TRASLADO --> ENTREGADA: confirmarEntrega() [cierra necesidad si recibida >= solicitada]
    LISTA_PARA_ENTREGAR --> ENTREGADA: confirmarEntrega()
    EN_TRASLADO --> ENTREGA_FALLIDA: registrarEntregaFallida() [justificación obligatoria]
    LISTA_PARA_ENTREGAR --> ENTREGA_FALLIDA: registrarEntregaFallida()
    ENTREGA_FALLIDA --> EN_DEPOSITO: reingresarADeposito() [revierte cobertura]
    EN_DEPOSITO --> VENCIDA: marcarVencida()
    ASIGNACION_REALIZADA --> VENCIDA: marcarVencida()
    LISTA_PARA_ENTREGAR --> VENCIDA: marcarVencida()
    EN_TRASLADO --> VENCIDA: marcarVencida()
    ENTREGA_FALLIDA --> VENCIDA: marcarVencida()
    ENTREGADA --> [*]
    VENCIDA --> [*]
```

> **Regla crítica de cobertura vs. recepción (`NecesidadMaterial`):** Al asignar una donación se incrementa `cantidadCubierta`, pero la necesidad **no se cierra** hasta que se confirma la entrega física (`registrarRecepcion`, que incrementa `cantidadRecibida` y evalúa `cantidadRecibida >= cantidadSolicitada`).

### 4.5 Importación Masiva CSV en Streaming (`CsvDonanteImporterService`)
`POST /api/v1/donantes/importar-csv` procesa archivos CSV en streaming creando donantes (personas humanas o jurídicas) en lotes Hibernate (`jdbc.batch_size: 500`), evitando cargar todo el archivo en memoria y emitiendo `DonanteRegistradoEvent` por Outbox con credenciales temporales.

---

## 5. Mensajería Asíncrona y Topología RabbitMQ

### 5.1 Exchanges y Dead Letter Queue (DLQ)
- **Exchange principal:** `donatrack.events.exchange` (`TopicExchange`, serialización JSON con `Jackson2JsonMessageConverter`).
- **Dead Letter Exchange:** `donatrack.dlx` (`DirectExchange`) → colas `dlq.notificaciones` (routing key `notificaciones.dlq`) y `dlq.incentivos` (routing key `dlq.incentivos`). Las colas consumidoras declaran `x-dead-letter-exchange=donatrack.dlx` y ante errores no recuperables tras los reintentos AMQP (3x, 2s) lanzan `AmqpRejectAndDontRequeueException`.

### 5.2 Patrón Transactional Outbox (`donaciones-service`)
Para evitar inconsistencias entre PostgreSQL y RabbitMQ (problema de *dual-write*):
1. Dentro de la misma transacción JPA que modifica `Donacion` o `PersonaDonante`, se persiste un registro `OutboxEvent` (`status = PENDING`, `routingKey`, `payload` JSON) en la tabla `outbox_events`.
2. `OutboxPublisher` (`@Scheduled(fixedDelay = 2000)`) lee lotes de hasta `100` eventos `PENDING`, los publica en `donatrack.events.exchange` y los marca `PUBLISHED`. Si falla 3 veces (`retries >= 3`), el evento pasa a `FAILED` para intervención operativa.

### 5.3 Idempotencia de Consumidores
- **`incentivos-service`:** Tabla `registros_eventos_procesados` (índice único `idx_clave_evento`). Claves deterministas: `donacion-registrada-{idDonacion}-{idDonante}`, `donacion-asignada-{idDonacion}-{idDonante}`, `entrega-confirmada-{idEntrega}`.
- **`notificaciones-service`:** Tabla `registros_eventos_notificaciones` (`clave_evento` única). Si la clave ya existe, audita el intento como `DUPLICADO_IGNORADO`. Sólo persiste la clave si el despacho tuvo éxito (`ENVIADO`), permitiendo reintentos AMQP en caso de fallo transitorio.

### 5.4 Mapa Completo de Colas y Bindings

| Routing Key | Productor | Cola(s) Suscrita(s) | Servicio Consumidor | Acción Ejecutada |
| :--- | :--- | :--- | :--- | :--- |
| `donacion.registrada` | `donaciones` | `q.incentivos.donaciones-registradas`<br/>`q.notificaciones.donacion-registrada` | `incentivos`<br/>`notificaciones` | Actualiza racha, subcategorías y misiones.<br/>Confirma recepción al donante. |
| `donacion.asignada` | `donaciones` | `q.incentivos.donaciones`<br/>`q.notificaciones.donacion-asignada` | `incentivos`<br/>`notificaciones` | Registra organización ayudada.<br/>Avisa a donante (canal pref.) y beneficiaria (Email). |
| `donante.registrado` | `donaciones` | `q.notificaciones.donante-registrado` | `notificaciones` | Envía bienvenida y credenciales. |
| `donante.inactivo` | `donaciones` | `q.notificaciones.donante-inactivo` | `notificaciones` | Envía recordatorio (dedup mensual). |
| `ruta.iniciada` | `logistica` | `q.notificaciones.ruta-iniciada` | `notificaciones` | Envía link de seguimiento en vivo por Email. |
| `camion.en-puerta` | `logistica` | `q.notificaciones.camion-en-puerta` | `notificaciones` | Avisa a la beneficiaria con link de confirmación. |
| `entrega.confirmada` | `logistica` | `q.donaciones.entregas-confirmadas`<br/>`q.incentivos.entregas`<br/>`q.notificaciones.entrega-confirmada` | `donaciones`<br/>`incentivos`<br/>`notificaciones` | Sincroniza estado `ENTREGADA`.<br/>Avanza misión `DONACIONES_EXITOSAS`.<br/>Envía comprobante a donante y beneficiaria. |
| `entrega.fallida` | `logistica` | `q.donaciones.entregas-fallidas`<br/>`q.notificaciones.entrega-fallida` | `donaciones`<br/>`notificaciones` | Sincroniza estado `ENTREGA_FALLIDA`.<br/>Avisa a donante, beneficiaria y alerta al Admin. |
| `mision.cumplida` | `incentivos` | `q.notificaciones.mision-cumplida` | `notificaciones` | Felicita al donante por nueva insignia. |
| `categoria.ascendida` | `incentivos` | `q.notificaciones.categoria-ascendida` | `notificaciones` | Notifica ascenso de categoría solidaria. |

---

## 6. Detalle Módulo por Módulo

### 6.1 `api-gateway` (`:8080`)
- **Tecnología:** Spring Cloud Gateway (reactivo), buffer hasta `30MB`, timeouts `connect: 3s` / `response: 10s`, CORS global abierto (`GET, POST, PUT, PATCH, DELETE, OPTIONS`).
- **Tabla de Enrutamiento (`application.yml`):**
  - `/api/v1/donaciones/**`, `/api/v1/donantes/**`, `/api/v1/personas-donantes/**`, `/api/v1/entidades/**`, `/api/v1/necesidades/**`, `/api/v1/matchmaking/**`, `/api/v1/direcciones/**`, `/graphql/**`, `/graphiql/**` → `donaciones-service` (`:8082`).
  - `/api/v1/logistica/**`, `/api/v1/camiones/**`, `/api/v1/pendientes-lote/**` → `logistica-service` (`:8083`).
  - `/api/v1/incentivos/**` → `incentivos-service` (`:8084`).
  - `/api/v1/notificaciones/**` → `notificaciones-service` (`:8085`).

### 6.2 `donaciones-service` (`:8082`)
- **Persistencia:** PostgreSQL `donaciones_db`. Entidades: `PersonaDonante` (herencia `JOINED` → `PersonaHumana`, `PersonaJuridica`), `MedioContacto`, `EntidadBeneficiaria`, `NecesidadMaterial`, `Donacion`, `BienDonado`, `HistorialEstadoDonacion`, `ConfiguracionMatchmaking`, `OutboxEvent`.
- **API REST & GraphQL:**
  - `/api/v1/donaciones`: CRUD, `/paginado`, `/filtrar` (`DonacionSpecification`), `/publico/mapa`, `/asignadas-logistica`, `/carga-segmentada`, `/subir-imagen` + `/imagenes/{nombreArchivo}` (`FileStorageService` con validación anti path-traversal y whitelist de formatos), `/{id}/matchmaking`, `/matchmaking/config`, `/matchmaking/ejecutar-batch`, `/{id}/asignar`, `/{id}/desasignar`, `/{id}/estado`, `/bulk-estado`, `/inactivos/detectar`.
  - `/api/v1/donantes`: CRUD humanas/jurídicas, `/buscar`, `/contacto-preferido`, baja lógica/reactivación, `/importar-csv`.
  - `/api/v1/entidades`: CRUD entidades, baja lógica/reactivación, gestión de necesidades (`/{entidadId}/necesidades`, `/necesidades/pendientes`, `/necesidades/periodos`).
  - `/api/v1/direcciones/normalizar` (y alias `/api/v1/donaciones/direcciones/normalizar`).
  - **GraphQL (`/graphql`, `/graphiql`):** `Query.donaciones(estado, subcategoria)`, `Query.donacionPorId(id)`, `Query.saludo`.
- **Tareas Programadas (`DonacionesScheduler`):**
  - Matchmaking nocturno (`0 0 2 * * ?`) y barrido periódico (`fixedDelay: 300s`, con `auto-assign: false` por defecto).
  - Reinicio de necesidades recurrentes: semanales (lunes `00:00`) y mensuales (día 1 `00:00`).
  - Detección de donantes inactivos (>20 días sin actividad, `04:00` diario).
  - Control de vencimientos en depósito (`03:00` diario, pasa a `VENCIDA`).

### 6.3 `logistica-service` (`:8083`)
- **Persistencia:** MongoDB `logistica_db` (5 colecciones):
  - `camiones` (`Camion` con `patente` única y `CoordenadaGPS` embebida).
  - `rutas` (`Ruta` con `loteId` indexado y `List<Parada>` embebida).
  - `entregas` (`Entrega` con seguimiento operativo `etapaOperativa`, evidencias fotográficas y firma).
  - `telemetria_gps` (`UbicacionGPS` con índices compuestos `(idCamion, timestamp DESC)` y `(patente, timestamp DESC)`, más **índice TTL de 30 días** `expireAfterSeconds = 2592000`).
  - `donaciones_pendientes_lote` (`DonacionPendienteLote` para reintentar donaciones no ruteadas).
- **Planificación por Lotes ($\le 100$) y Callback VRP (`PlanificacionRutasServiceImpl`):**
  - `LogisticaScheduler` (cron por defecto cada 5 min) reincorpora `donaciones_pendientes_lote`, obtiene las donaciones en estado `ASIGNACION_REALIZADA` desde `donaciones-service`, y las particiona en bloques de **máximo 100 donaciones** (`TAMANIO_MAXIMO_LOTE = 100`).
  - `ResilientRutaOptimizerClient` invoca al optimizador externo `HttpVrpOptimizerClient` si `donatrack.vrp.http-enabled=true` (enviando `callbackUrl: /api/v1/logistica/rutas/callback`), con fallback automático a `MockVrpOptimizerClient`.
  - El webhook `POST /api/v1/logistica/rutas/callback` es idempotente por `loteId`, enriquece paradas y entregas consultando `donaciones-service`, persiste `Ruta` y `Entrega`, actualiza masivamente las donaciones a `LISTA_PARA_ENTREGAR` (`PUT /api/v1/donaciones/bulk-estado`) y guarda las no asignadas en `donaciones_pendientes_lote`.
- **Telemetría GPS y Regla "Camión en Puerta":**
  - `POST /api/v1/logistica/telemetria/posicion` persiste coordenadas descartando timestamps fuera de orden y actualiza `Camion.ubicacionActual`. `GET /flota-en-vivo` calcula estado (`EN_RECORRIDO`/`DISPONIBLE`) y antigüedad de señal.
  - Al llegar a destino, el chofer registra `POST /api/v1/logistica/entregas/donacion/{id}/arribo`: cambia `etapaOperativa` a `EN_PUERTA_SEDE`, actualiza GPS del camión a la sede y publica `CamionEnPuertaEvent`. **Regla de negocio:** la entidad beneficiaria sólo puede confirmar la entrega si `etapaOperativa == "EN_PUERTA_SEDE"` (caso contrario responde `409 Conflict`).

### 6.4 `incentivos-service` (`:8084`)
- **Persistencia:** PostgreSQL `incentivos_db`. Entidades: `PerfilDonanteIncentivo`, `Mision`, `ProgresoMision`, `Insignia`, `RankingMensual`, `RegistroEventoProcesado`.
- **Catálogo de Misiones Secuenciales (`IncentivosDataInitializer`):**
  - `COLABORADOR`: 1) *Primer Paso* (`RACHA`, obj `1`) → *Insignia Solidaridad Inicial*; 2) *Completitud Solidaria* (`COMPLETITUD`, obj `2` subcategorías distintas) → *Insignia Mano Abierta*; 3) *Hábil Donador* (`HABIL_DONADOR`, obj `20` bienes en una donación) → *Insignia Corazón Generoso*.
  - `SOSTENEDOR`: 1) *Racha Activa* (`RACHA`, obj `3` meses) → *Insignia Pilar Comunitario*; 2) *Entregas Concretadas* (`DONACIONES_EXITOSAS`, obj `5`) → *Insignia Impacto Directo*.
  - `TRANSFORMADOR`: 1) *Héroe de la Solidaridad* (`HABIL_DONADOR`, obj `100`) → *Insignia Héroe Comunitario*; 2) *Leyenda Viva* (`DONACIONES_EXITOSAS`, obj `10`) → *Insignia Leyenda Solidaria*.
- **Dinámica de Progreso y Difusión:**
  - Creación lazy thread-safe de perfiles (`ConcurrentHashMap` + `REQUIRES_NEW`).
  - Evaluación **estrictamente secuencial** dentro de la categoría actual. Al completar una misión, desbloquea `Insignia`, publica `MisionCumplidaEvent` y dispara un POST no bloqueante (timeout 2s/3s) al **webhook de n8n** (`N8N_WEBHOOK_URL`) para difusión en redes sociales.
  - Al completar todas las misiones de la categoría, asciende (`COLABORADOR` → `SOSTENEDOR` → `TRANSFORMADOR`), inicializa las nuevas misiones y publica `CategoriaAscendidaEvent`.
- **Schedulers (`IncentivosScheduler`):** Cálculo de ranking mensual (`donatrack.cron.ranking-mensual`, configurable para incluir el mes en curso en demos) y reseteo de rachas vencidas (>30 días sin donar).
- **API REST (`/api/v1/incentivos`):** `/misiones/activas`, `/donantes/{id}/metricas`, `/donantes/{id}/analitica` (evolución 6 meses + KPIs), `/donantes/{id}/misiones`, `/donantes/{id}/insignias`, `/rankings/mensual`, `POST /rankings/forzar-calculo`, `PATCH /insignias/{id}/visibilidad`, `POST /insignias/{id}/publicar-red-social`.

### 6.5 `notificaciones-service` (`:8085`)
- **Persistencia:** PostgreSQL `notificaciones_db`. Entidades: `AuditoriaNotificacion` (`ENVIADO`, `FALLIDO`, `DUPLICADO_IGNORADO`, estado `leida` + `fechaLectura`) y `RegistroEventoNotificacion`.
- **Despacho Multicanal (`NotificationDispatcher` — Patrón Strategy):**
  - **`EmailNotificationSender`:** `JavaMailSender` (HTML institucional vía `NotificationTemplateService` o texto plano). Por defecto apunta a **Mailpit (`:1025`)**; en producción admite cualquier SMTP (Gmail, SES, SendGrid).
  - **`SmsNotificationSender`:** Adaptador Twilio (`TWILIO_ACCOUNT_SID` / `TWILIO_AUTH_TOKEN`). Sin credenciales opera en **modo simulado** auditando el envío sin error.
  - **`WhatsAppNotificationSender`:** Adaptador Meta Graph/Cloud API (`WHATSAPP_API_TOKEN` / `WHATSAPP_PHONE_NUMBER_ID`). Sin credenciales opera en **modo simulado**.
  - **`SoloPortalNotificationSender`:** Maneja el canal `NINGUNO`, registrando la notificación únicamente en la bandeja del portal web sin disparo externo.
- **API REST (`/api/v1/notificaciones`):** `GET /historial`, `GET /no-leidas/count`, `POST /{id}/leer`, `POST /leer-todas`, `GET /estadisticas`, `POST /test`.

### 6.6 `frontend-service` (`:8086`)
- **Stack UI:** Spring Web MVC + Thymeleaf SSR, Bootstrap 5.3.3, Font Awesome 6.5.1, Leaflet 1.9.4 (mapas públicos y seguimiento GPS en vivo), Chart.js 4.4.1 (analítica de incentivos).
- **Portales y Controladores:**
  - `HomeController` (`/`): Landing con KPIs, mapa público Leaflet (`/api/v1/donaciones/publico/mapa`), comprobantes públicos (`/comprobantes`), login/logout y registro con validación Georef AJAX (`/api/direcciones/validar`).
  - `AdminWebController` (`/admin`): Dashboard, flota de camiones, matchmaking manual/batch, importación CSV, alta de donaciones/donantes, bajas lógicas, rankings, notificaciones y prueba SMTP hacia Mailpit.
  - `DonanteWebController` (`/donante`): Dashboard, nueva donación segmentada con carga de fotos, historial de estados, incentivos/insignias/visibilidad, tracking en mapa, catálogo de entidades y notificaciones.
  - `BeneficiariaWebController` (`/beneficiaria`): Dashboard, ABM de necesidades materiales, confirmación de entregas (con validación de camión en puerta), reporte de fallas, comprobantes y tracking.
  - `ChoferWebController` (`/chofer`): Panel de rutas asignadas, disparo de planificación, inicio/fin de recorrido, envío de telemetría GPS en vivo (`/telemetria/ajax`), registro de arribo a sede y reporte de entregas fallidas.
- **Componentes transversales:** `GlobalNotificationsAdvice` (inyecta contador de no leídas en todas las vistas), `ImageProxyController` (sirve imágenes de donaciones vía Gateway con fallback a disco y SVG placeholder), `TrackingApiController` + `TrackingVisibilityService` (filtra la flota visible en vivo según el rol autenticado) y `KeycloakAdminService` + `/oauth2/login` + `completar-sso.html` (soporte SSO con Keycloak y Google).

---

## 7. Matriz Completa de Integraciones

| Origen | Destino | Protocolo / Mecanismo | Propósito | Resiliencia / Fallback |
| :--- | :--- | :--- | :--- | :--- |
| `frontend-service` | `api-gateway` | HTTP REST (`RestTemplate`) | Todas las operaciones de negocio y consultas | Fallbacks defensivos (listas/mapas vacíos) |
| `frontend-service` | `keycloak` | OIDC Direct Access Grant | Autenticación y obtención de JWT | Fallback local BCrypt (`credenciales-locales.properties`) |
| `api-gateway` | 4 microservicios backend | HTTP Reactive Proxy | Enrutamiento, JWT, RateLimit, CorrelationId | Timeouts 3s/10s, errores JSON 503/504 |
| `logistica-service` | `donaciones-service` | HTTP REST (`RestTemplate`, 5s) | Consultar asignadas, detalles y actualizar estados | Propagación `X-Correlation-Id` + sync redundante vía AMQP |
| `donaciones` / `logistica` / `incentivos` | `notificaciones` / `incentivos` / `donaciones` | RabbitMQ AMQP (`TopicExchange`) | Desacoplamiento de eventos de dominio | Outbox (reintentos), Idempotencia en DB, DLQ (`dlq.notificaciones`) |
| `donaciones-service` | Georef AR / Nominatim | HTTP GET (`4s` timeout) | Normalización y geocodificación de direcciones | Georef → Nominatim → Heurística → Mock permisivo |
| `logistica-service` | VRP Route Optimizer | HTTP POST + Webhook Callback | Optimización de rutas por lotes $\le 100$ | `ResilientRutaOptimizerClient` → fallback `MockVrpOptimizerClient` |
| `incentivos-service` | `n8n` | HTTP POST Webhook (`2s`/`3s`) | Difusión automática de insignias en redes sociales | Fire-and-forget con log de advertencia (no bloquea el flujo) |
| `notificaciones-service` | Mailpit / SMTP · Twilio · Meta WA | SMTP / REST | Envío multicanal de notificaciones | Mailpit local; SMS/WhatsApp en modo simulado sin credenciales |
| `prometheus` | Los 6 microservicios | HTTP Scrape (`/actuator/prometheus`) | Recolección de métricas cada `15s` → Grafana | Perfiles Docker `full` / `observability` |

---

## 8. Persistencia Políglota e Inicialización de Datos

### Scripts SQL y Migraciones Flyway (`docker/init-scripts/` + `db/migration/`)
- **`01-init-databases.sql`:** Crea de forma idempotente las 4 bases PostgreSQL: `donaciones_db`, `incentivos_db`, `notificaciones_db`, `keycloak_db`.
- **`02-schema-updates.sql`:** Garantiza columnas de baja lógica y recepción física en `donaciones_db` (`activo`, `activa`, `cantidad_recibida`).
- **Flyway (`V1__baseline_schema.sql`):** Versionado automático de esquemas relacionales en `donaciones-service`, `incentivos-service` y `notificaciones-service`.

### Inicializadores Automáticos al Arrancar
- **`DataInitializer` (`donaciones-service`):** Si las tablas están vacías, carga a Juan Pérez (DNI `35123456`), Molinos Río de la Plata S.A. (CUIT `30-11223344-9`), Comedor Comunitario Esperanza (con 2 necesidades: `arroz` recurrente y `leche` extraordinaria) y 1 donación inicial de 30 kg de arroz.
- **`LogisticaDataInitializer` (`logistica-service`):** Si `camiones` está vacía, inserta 2 vehículos (`AF123CD` Mercedes-Benz Accelo 815 y `AE789XY` Iveco Daily 70C17) con coordenadas GPS iniciales.
- **`IncentivosDataInitializer` (`incentivos-service`):** Si `misiones` está vacía, carga las 7 misiones oficiales de las 3 categorías.
- **`scripts/seed-demo.sh`:** Script opcional e idempotente para poblar datos ampliados en todos los estados del ciclo de vida y forzar el cálculo del ranking mensual.

---

## 9. Observabilidad, Despliegue y Scripts Operativos

### Perfiles de Docker Compose (`docker/docker-compose.yml`)
- **Perfil por defecto (`docker compose up -d`):** Levanta únicamente infraestructura base (`postgres`, `mongo`, `rabbitmq`, `mailpit`, `keycloak`) para correr los microservicios desde Maven/IDE.
- **Perfiles `full` / `cloud` / `observability`:** Agregan `prometheus` (`:9090`), `grafana` (`:3000`), `n8n` (`:5678`) y los 6 microservicios contenedorizados con healthchecks sobre `/actuator/health`.

### Variables de Entorno Clave (`.env.example`)
- **Base de datos y RabbitMQ:** `SPRING_DATASOURCE_*`, `SPRING_RABBITMQ_*`.
- **Notificaciones y canales:** `SPRING_MAIL_*`, `DONATRACK_ADMIN_EMAIL`, `DONATRACK_FRONTEND_URL`, `TWILIO_*`, `WHATSAPP_*`.
- **Cron Jobs configurables:** `DONATRACK_CRON_RANKING_MENSUAL`, `DONATRACK_RANKING_INCLUIR_MES_ACTUAL`, `DONATRACK_CRON_CONTROL_RACHA`, `DONATRACK_CRON_PLANIFICACION_RUTAS`, `DONATRACK_CRON_MATCHMAKING`, `DONATRACK_CRON_RECURRENTES_SEMANAL`, `DONATRACK_CRON_RECURRENTES_MENSUAL`, `DONATRACK_CRON_INACTIVIDAD`, `DONATRACK_CRON_VENCIMIENTO`.

### Consola Interactiva y Scripts Disponibles (`donatrack.sh` / `donatrack.ps1` / `scripts/`)
En la raíz del proyecto se incluye la consola unificada `./donatrack.sh` (Linux/macOS) y `donatrack.bat` / `.\donatrack.ps1` (Windows) con menú interactivo y subcomandos (`status`, `up`, `docker`, `seed`, `down`, `clean`, `build`, `test`, `e2e`, `urls`), además de `.github/workflows/ci.yml` (GitHub Actions + `./mvnw verify` + JaCoCo).

| Linux (`.sh`) | Windows (`.ps1`) | Función |
| :--- | :--- | :--- |
| `dependencias.sh` | `instalar-dependencias.ps1` | Instala Java 21 y Docker/Docker Desktop |
| `build.sh` | `build.ps1` | Compila el proyecto multimódulo con Maven Wrapper |
| `infra-up.sh` / `infra-down.sh` | `infra-up.ps1` / `infra-down.ps1` | Levanta o detiene la infraestructura Docker y aplica SQL init |
| `infra-clean.sh` | `infra-clean.ps1` | Detiene infraestructura y elimina volúmenes persistentes |
| `services-up.sh` / `services-down.sh` | `services-up.ps1` / `services-down.ps1` | Inicia o detiene los 6 microservicios locales (PIDs en `.services.pid`, logs en `logs/`) |
| `docker-all.sh` | `docker-all.ps1` | Compila, construye imágenes Docker y levanta el stack `--profile full` |
| `configure-keycloak-google.sh` | `configure-keycloak-google.ps1` | Configura Google Identity Provider en Keycloak |
| `seed-demo.sh` | `seed-demo.ps1` | Carga escenario completo de demostración vía REST |
| `test-e2e.sh` | `test-e2e.ps1` | Suite automatizada de verificación de salud y flujo E2E |
