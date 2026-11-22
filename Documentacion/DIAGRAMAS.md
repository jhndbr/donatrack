# DonaTrack — Diagramas de Arquitectura, Dominio, Datos y Flujos

Todos los diagramas están escritos en **Mermaid** nativo para visualizarse directamente en GitHub, GitLab, VS Code y cualquier visor Markdown sin herramientas externas.

## Índice
1. [Arquitectura Física y Lógica de Microservicios](#1-arquitectura-física-y-lógica-de-microservicios)
2. [Modelo de Dominio y Contratos](#2-modelo-de-dominio-y-contratos)
3. [DER Físico Políglota por Microservicio](#3-der-físico-políglota-por-microservicio)
4. [Flujo de Matchmaking, Asignación y Transactional Outbox](#4-flujo-de-matchmaking-asignación-y-transactional-outbox)
5. [Flujo de Logística: Lotes ≤ 100, Callback VRP, GPS y Camión en Puerta](#5-flujo-de-logística-lotes--100-callback-vrp-gps-y-camión-en-puerta)
6. [Máquina de Estados de la Donación](#6-máquina-de-estados-de-la-donación)

---

## 1. Arquitectura Física y Lógica de Microservicios

```mermaid
flowchart TB
    subgraph Actores["Actores del Sistema"]
        WebUser["Donante (Humano / Empresa)"]
        BenefUser["Entidad Beneficiaria"]
        ChoferUser["Chofer / Flota"]
        AdminUser["Administrador"]
    end

    subgraph Perimetro["Presentación SSR y Seguridad Perimetral"]
        Front["frontend-service (:8086) - Spring MVC + Thymeleaf + Leaflet + Chart.js"]
        GW["api-gateway (:8080) - Spring Cloud Gateway (RateLimit + JWT + TraceId)"]
        KC["Keycloak 24 (:8081) - OIDC / JWT Realm donatrack"]
    end

    subgraph Microservicios["Microservicios de Dominio (Java 21 / Spring Boot 3.2.5)"]
        Don["donaciones-service (:8082) - REST, GraphQL, Matchmaking, Georef, CSV, Outbox"]
        Log["logistica-service (:8083) - Flota, Lotes <= 100, VRP Callback, GPS, Entregas"]
        Inc["incentivos-service (:8084) - Misiones, Insignias, Categorías, Rankings"]
        Not["notificaciones-service (:8085) - Consumidor AMQP Idempotente Multi-Canal"]
    end

    subgraph Mensajeria["Broker Asíncrono (RabbitMQ :5672 / UI :15672)"]
        EX(("donatrack.events.exchange (Topic)"))
        DLQ[("donatrack.dlx -> dlq.notificaciones")]
    end

    subgraph Persistencia["Persistencia Políglota (Database-per-Service)"]
        PGDon[("PostgreSQL 16 - donaciones_db")]
        MongoLog[("MongoDB 7.0 - logistica_db")]
        PGInc[("PostgreSQL 16 - incentivos_db")]
        PGNot[("PostgreSQL 16 - notificaciones_db")]
        PGKC[("PostgreSQL 16 - keycloak_db")]
    end

    subgraph Externos["Servicios Externos y Observabilidad"]
        Georef["Georef AR / OSM Nominatim"]
        VRP["VRP Optimizer Externo / Mock"]
        N8N["n8n Webhook (:5678)"]
        Mailpit["Mailpit SMTP (:1025/:8025) + Twilio + Meta WA"]
        Prom["Prometheus (:9090) -> Grafana (:3000)"]
    end

    WebUser & BenefUser & ChoferUser & AdminUser --> Front
    Front -->|OIDC Password Grant| KC
    Front -->|HTTP + Bearer JWT| GW
    GW -.->|Valida Claims JWT| KC
    KC --> PGKC

    GW -->|/api/v1/donaciones, donantes, entidades, direcciones, graphql| Don
    GW -->|/api/v1/logistica, camiones, pendientes-lote| Log
    GW -->|/api/v1/incentivos| Inc
    GW -->|/api/v1/notificaciones| Not

    Don --> PGDon
    Log --> MongoLog
    Inc --> PGInc
    Not --> PGNot

    Log -->|HTTP Sync estados y detalles| Don
    Don -->|Normalización direcciones| Georef
    Log -->|POST lotes <= 100 / Webhook Callback| VRP

    Don -->|Outbox Publisher| EX
    Log -->|ruta.iniciada, camion.en-puerta, entrega.*| EX
    Inc -->|mision.cumplida, categoria.ascendida| EX

    EX -->|entrega.confirmada / fallida| Don
    EX -->|donacion.* / entrega.confirmada| Inc
    EX -->|10 colas durables| Not
    Not -.->|Rechazos| DLQ

    Inc -.->|Difusión Insignias| N8N
    Not --> Mailpit
    Prom -.->|Scrape /actuator/prometheus| GW & Don & Log & Inc & Not & Front
```

---

## 2. Modelo de Dominio y Contratos

### 2.1 Núcleo de Donaciones y Matchmaking (`donaciones-service`)

```mermaid
classDiagram
    class PersonaDonante {
        <<abstract>>
        -Long id
        -LocalDateTime fechaRegistro
        -LocalDateTime ultimaActividad
        -boolean activo
        +registrarActividad()
        +darDeBaja(motivo)
        +getMedioContactoPredeterminado()
    }
    class PersonaHumana {
        -String nombre
        -String apellido
        -String nroDocumento
        -String direccion
        -Double latitud
        -Double longitud
    }
    class PersonaJuridica {
        -String razonSocial
        -String cuit
        -String rubro
        -List~String~ representantes
    }
    class MedioContacto {
        -CanalNotificacion tipo
        -String valor
        -boolean esPredeterminado
    }
    class EntidadBeneficiaria {
        -Long id
        -String razonSocial
        -String direccion
        -Double latitud
        -Double longitud
        -int donacionesRecibidasTrimestre
        -boolean activo
    }
    class NecesidadMaterial {
        -Long id
        -String subcategoria
        -String descripcion
        -TipoNecesidad tipo
        -double cantidadSolicitada
        -double cantidadCubierta
        -double cantidadRecibida
        -String periodo
        -boolean activa
        +estaSatisfecha() boolean
    }
    class Donacion {
        -Long id
        -Long version
        -String subcategoria
        -double cantidad
        -String unidadMedida
        -boolean esUsado
        -LocalDate fechaVencimiento
        -EstadoDonacion estado
        +asignarA(entidad, necesidad, usuario)
        +confirmarEntrega(usuario)
        +registrarEntregaFallida(motivo, usuario)
    }
    class BienDonado {
        -String descripcion
        -String categoria
        -String subcategoria
        -double cantidad
        -String fotoUrl
    }
    class HistorialEstadoDonacion {
        -LocalDateTime fechaHora
        -EstadoDonacion estadoAnterior
        -EstadoDonacion nuevoEstado
        -String usuarioResponsable
        -String justificacion
    }
    class MatchmakingStrategy {
        <<interface>>
        +ordenarCandidatos(donacion, necesidades)
    }
    class CompatibilidadSemanticaStrategy {
        -double a1
        -double a2
        -double a3
    }
    class PrioridadSubatendidosStrategy {
        -double alpha
    }

    PersonaDonante <|-- PersonaHumana
    PersonaDonante <|-- PersonaJuridica
    PersonaDonante "1" *-- "1..*" MedioContacto
    PersonaDonante "1" o-- "0..*" Donacion : efectúa
    EntidadBeneficiaria "1" *-- "0..*" NecesidadMaterial
    EntidadBeneficiaria "0..1" o-- "0..*" Donacion : recibe
    NecesidadMaterial "0..1" o-- "0..*" Donacion : cubre
    Donacion "1" *-- "1..*" BienDonado
    Donacion "1" *-- "1..*" HistorialEstadoDonacion
    MatchmakingStrategy <|.. CompatibilidadSemanticaStrategy
    MatchmakingStrategy <|.. PrioridadSubatendidosStrategy
```

### 2.2 Logística, Incentivos y Notificaciones

```mermaid
classDiagram
    class Camion {
        <<Document>>
        -String id
        -String patente
        -String marcaModelo
        -double capacidadVolumenM3
        -double capacidadPesoKg
        -boolean activo
    }
    class CoordenadaGPS {
        <<ValueObject>>
        -double latitud
        -double longitud
        -double velocidadKmH
        -LocalDateTime timestamp
    }
    class Ruta {
        <<Document>>
        -String id
        -String loteId
        -String patenteCamion
        -EstadoRuta estado
        -Double distanciaKmTotal
    }
    class Parada {
        <<Embedded>>
        -int orden
        -Long idDonacion
        -Long idEntidadBeneficiaria
        -String estadoParada
        -boolean completada
    }
    class Entrega {
        <<Document>>
        -String id
        -String idRuta
        -Long idDonacion
        -EstadoEntrega estado
        -String etapaOperativa
        -String receptorNombre
        -String motivoFalla
    }
    class PerfilDonanteIncentivo {
        -Long idDonante
        -CategoriaDonante categoria
        -int totalDonaciones
        -int rachaMesesConsecutivos
        -int organizacionesAyudadas
    }
    class Mision {
        -String nombre
        -TipoMision tipoMision
        -CategoriaDonante categoriaRequerida
        -double objetivo
        -int ordenSecuencia
    }
    class ProgresoMision {
        -Long idDonante
        -double progresoActual
        -boolean completada
    }
    class Insignia {
        -String nombre
        -LocalDateTime fechaObtencion
        -boolean esPublica
    }
    class AuditoriaNotificacion {
        -String claveEvento
        -String destinatario
        -CanalNotificacion canal
        -EstadoNotificacion estado
        -boolean leida
    }

    Camion "1" *-- "0..1" CoordenadaGPS
    Ruta "1" *-- "1..*" Parada
    Ruta "1" ..> "1..*" Entrega
    PerfilDonanteIncentivo "1" *-- "0..*" Insignia
    ProgresoMision --> Mision
```

---

## 3. DER Físico Políglota por Microservicio

### 3.1 `donaciones_db` (PostgreSQL 16)

```mermaid
erDiagram
    personas_donantes {
        BIGSERIAL id PK
        TIMESTAMP fecha_registro
        TIMESTAMP ultima_actividad
        TIMESTAMP ultima_alerta_inactividad
        BOOLEAN activo
        TIMESTAMP fecha_baja
        VARCHAR motivo_baja
    }
    personas_humanas {
        BIGINT id PK, FK
        VARCHAR nombre
        VARCHAR apellido
        VARCHAR nro_documento UK
        VARCHAR direccion
        DOUBLE latitud
        DOUBLE longitud
    }
    personas_juridicas {
        BIGINT id PK, FK
        VARCHAR razon_social
        VARCHAR cuit UK
        VARCHAR rubro
        VARCHAR direccion
    }
    medios_contacto {
        BIGSERIAL id PK
        BIGINT donante_id FK
        VARCHAR tipo
        VARCHAR valor
        BOOLEAN es_predeterminado
    }
    entidades_beneficiarias {
        BIGSERIAL id PK
        VARCHAR razon_social
        VARCHAR direccion
        DOUBLE latitud
        DOUBLE longitud
        INT donaciones_recibidas_trimestre
        BOOLEAN activo
    }
    necesidades_materiales {
        BIGSERIAL id PK
        BIGINT entidad_id FK
        VARCHAR subcategoria
        VARCHAR tipo_necesidad
        DOUBLE cantidad_solicitada
        DOUBLE cantidad_cubierta
        DOUBLE cantidad_recibida
        VARCHAR periodo
        BOOLEAN activa
    }
    donaciones {
        BIGSERIAL id PK
        BIGINT version
        BIGINT donante_id FK
        BIGINT entidad_asignada_id FK
        BIGINT necesidad_asignada_id FK
        VARCHAR subcategoria
        DOUBLE cantidad
        VARCHAR unidad_medida
        BOOLEAN es_usado
        DATE fecha_vencimiento
        VARCHAR estado
    }
    bienes_donados {
        BIGSERIAL id PK
        BIGINT donacion_id FK
        VARCHAR descripcion
        VARCHAR categoria
        VARCHAR subcategoria
        DOUBLE cantidad
        VARCHAR foto_url
    }
    historial_estados_donacion {
        BIGSERIAL id PK
        BIGINT donacion_id FK
        TIMESTAMP fecha_hora
        VARCHAR estado_anterior
        VARCHAR nuevo_estado
        VARCHAR usuario_responsable
        VARCHAR justificacion
    }
    configuracion_matchmaking {
        BIGINT id PK
        DOUBLE a1
        DOUBLE a2
        DOUBLE a3
        DOUBLE alpha
    }
    outbox_events {
        BIGSERIAL id PK
        VARCHAR aggregate_type
        VARCHAR aggregate_id
        VARCHAR event_type
        VARCHAR routing_key
        TEXT payload
        VARCHAR status
        INT retries
    }

    personas_donantes ||--o| personas_humanas : "JOINED"
    personas_donantes ||--o| personas_juridicas : "JOINED"
    personas_donantes ||--o{ medios_contacto : "tiene"
    personas_donantes ||--o{ donaciones : "efectúa"
    entidades_beneficiarias ||--o{ necesidades_materiales : "declara"
    entidades_beneficiarias ||--o{ donaciones : "asignada"
    necesidades_materiales ||--o{ donaciones : "cubre"
    donaciones ||--|{ bienes_donados : "contiene"
    donaciones ||--|{ historial_estados_donacion : "audita"
```

### 3.2 `incentivos_db` y `notificaciones_db` (PostgreSQL 16)

```mermaid
erDiagram
    perfiles_donantes_incentivo {
        BIGSERIAL id PK
        BIGINT id_donante UK
        VARCHAR nombre
        VARCHAR email
        VARCHAR canal_preferido
        VARCHAR categoria
        INT total_donaciones
        DOUBLE total_bienes_donados
        INT organizaciones_ayudadas
        INT racha_meses_consecutivos
    }
    misiones {
        BIGSERIAL id PK
        VARCHAR nombre
        VARCHAR tipo_mision
        VARCHAR categoria_requerida
        DOUBLE objetivo
        INT orden_secuencia
        VARCHAR nombre_insignia
    }
    progresos_mision {
        BIGSERIAL id PK
        BIGINT id_donante
        BIGINT mision_id FK
        DOUBLE progreso_actual
        BOOLEAN completada
        TIMESTAMP fecha_completada
    }
    insignias {
        BIGSERIAL id PK
        BIGINT perfil_donante_id FK
        VARCHAR nombre
        TIMESTAMP fecha_obtencion
        BOOLEAN es_publica
    }
    rankings_mensuales {
        BIGSERIAL id PK
        INT anio
        INT mes
        INT posicion
        BIGINT id_donante
        INT misiones_completadas_mes
    }
    registros_eventos_procesados {
        BIGSERIAL id PK
        VARCHAR clave_evento UK
        VARCHAR tipo_evento
        TIMESTAMP fecha_procesamiento
    }
    auditorias_notificaciones {
        BIGSERIAL id PK
        VARCHAR clave_evento
        VARCHAR destinatario
        VARCHAR canal
        VARCHAR asunto
        VARCHAR estado
        BOOLEAN leida
        TIMESTAMP timestamp
    }
    registros_eventos_notificaciones {
        BIGSERIAL id PK
        VARCHAR clave_evento UK
        VARCHAR tipo_evento
        TIMESTAMP fecha_procesado
    }

    perfiles_donantes_incentivo ||--o{ insignias : "posee"
    misiones ||--o{ progresos_mision : "instancia"
    registros_eventos_notificaciones ||--o{ auditorias_notificaciones : "clave_evento"
```

### 3.3 `logistica_db` (MongoDB 7.0 — Documental)

```mermaid
erDiagram
    camiones {
        ObjectId _id PK
        String patente UK
        String marcaModelo
        Double capacidadVolumenM3
        Double capacidadPesoKg
        Boolean activo
        Object ubicacionActual_embedded
    }
    rutas {
        ObjectId _id PK
        String loteId
        String idCamion
        String patenteCamion
        String estado
        Double distanciaKmTotal
        Array paradas_embedded
    }
    entregas {
        ObjectId _id PK
        String idRuta
        Long idDonacion
        Long idEntidadBeneficiaria
        Long idDonante
        String estado
        String etapaOperativa
        String receptorNombre
        Array fotosConfirmacionUrls
    }
    telemetria_gps {
        ObjectId _id PK
        String idCamion
        String patente
        Double latitud
        Double longitud
        Double velocidadKmH
        ISODate timestamp
    }
    donaciones_pendientes_lote {
        ObjectId _id PK
        String loteId
        Long idDonacion
        String motivoNoAsignacion
        Boolean procesado
    }

    camiones ||--o{ rutas : "idCamion"
    rutas ||--o{ entregas : "idRuta"
    camiones ||--o{ telemetria_gps : "idCamion"
```

---

## 4. Flujo de Matchmaking, Asignación y Transactional Outbox

```mermaid
sequenceDiagram
    autonumber
    actor User as Operador / Donante
    participant GW as api-gateway (:8080)
    participant Don as donaciones-service (:8082)
    participant DB as PostgreSQL (donaciones_db)
    participant Outbox as OutboxPublisher (2s)
    participant RMQ as RabbitMQ (donatrack.events.exchange)
    participant Notif as notificaciones-service (:8085)
    participant Inc as incentivos-service (:8084)
    participant Mail as Mailpit SMTP (:1025)

    Note over User,Don: 1. Carga Segmentada por Subcategoría
    User->>GW: POST /api/v1/donaciones/carga-segmentada
    GW->>Don: Forward + X-Correlation-Id
    Don->>Don: Agrupar por subcategoria_unidad_vencimiento_usado
    Don->>DB: INSERT donaciones [EN_DEPOSITO], bienes_donados y outbox_events (donacion.registrada)
    Don-->>User: 201 Created

    Note over User,Don: 2. Evaluación de Matchmaking (Patrón Strategy)
    User->>GW: GET /api/v1/donaciones/{id}/matchmaking
    GW->>Don: Forward
    Don->>DB: SELECT necesidades activas y conteo entregas 90 días
    Don->>Don: CompatibilidadSemantica (a1*chi1 + a2*chi2 + a3*chi3) + PrioridadSubatendidos (1 / (1 + alpha*N))
    Don-->>User: 200 OK (Top 10 Semántico, Top 10 Subatendidos, Coincidencias)

    Note over User,DB: 3. Confirmación de Asignación (@Transactional)
    User->>GW: POST /api/v1/donaciones/{id}/asignar?entidadId=X
    GW->>Don: Forward
    Don->>DB: UPDATE donaciones SET estado='ASIGNACION_REALIZADA'
    Don->>DB: UPDATE necesidades_materiales SET cantidad_cubierta += cant
    Don->>DB: INSERT outbox_events (status='PENDING', routingKey='donacion.asignada')
    Don-->>User: 200 OK

    Note over Outbox,Mail: 4. Despacho Asíncrono y Consumo Idempotente
    loop Cada 2000 ms (lotes de 100)
        Outbox->>DB: SELECT * FROM outbox_events WHERE status='PENDING'
        Outbox->>RMQ: publish(routingKey='donacion.asignada', DonacionAsignadaEvent)
        Outbox->>DB: UPDATE outbox_events SET status='PUBLISHED'
    end

    par Notificaciones
        RMQ->>Notif: q.notificaciones.donacion-asignada
        Notif->>Mail: Enviar HTML a donante y entidad beneficiaria
    and Incentivos
        RMQ->>Inc: q.incentivos.donaciones
        Inc->>Inc: Registrar organización ayudada en PerfilDonanteIncentivo
    end
```

---

## 5. Flujo de Logística: Lotes ≤ 100, Callback VRP, GPS y Camión en Puerta

```mermaid
sequenceDiagram
    autonumber
    participant Log as logistica-service (:8083)
    participant Don as donaciones-service (:8082)
    participant VRP as Optimizador VRP / Mock
    participant Mongo as MongoDB (logistica_db)
    actor Chofer as Chofer / Móvil
    actor Benef as Entidad Beneficiaria
    participant RMQ as RabbitMQ
    participant Notif as notificaciones-service (:8085)

    Note over Log,VRP: 1. Planificación por Lotes (MAX <= 100)
    Log->>Don: GET /api/v1/donaciones/asignadas-logistica
    Don-->>Log: Donaciones en ASIGNACION_REALIZADA
    Log->>Log: Particionar en bloques <= 100 + pendientes previos
    Log->>VRP: POST /api/v1/vrp/optimize (loteId, callbackUrl)

    Note over VRP,Don: 2. Callback Asíncrono Idempotente
    VRP->>Log: POST /api/v1/logistica/rutas/callback (loteId, rutas, sinAsignar)
    Log->>Mongo: INSERT Ruta [PLANIFICADA], Entregas [PENDIENTE], PendientesLote
    Log->>Don: PUT /api/v1/donaciones/bulk-estado (LISTA_PARA_ENTREGAR)

    Note over Chofer,Notif: 3. Inicio de Ruta y Telemetría GPS
    Chofer->>Log: POST /api/v1/logistica/rutas/{id}/iniciar
    Log->>Mongo: UPDATE Ruta [EN_CURSO]
    Log->>Don: PUT /api/v1/donaciones/bulk-estado (EN_TRASLADO)
    Log->>RMQ: publish(ruta.iniciada)
    RMQ->>Notif: Enviar link de seguimiento en vivo

    loop En viaje
        Chofer->>Log: POST /api/v1/logistica/telemetria/posicion (lat, lon, vel)
        Log->>Mongo: INSERT telemetria_gps + UPDATE camiones.ubicacionActual
    end

    Note over Chofer,Notif: 4. Arribo en Puerta y Cierre de Entrega
    Chofer->>Log: POST /api/v1/logistica/entregas/donacion/{id}/arribo
    Log->>Mongo: UPDATE entrega.etapaOperativa = 'EN_PUERTA_SEDE'
    Log->>RMQ: publish(camion.en-puerta)
    RMQ->>Notif: Avisar a Beneficiaria con link de confirmación

    alt Entrega Confirmada (requiere EN_PUERTA_SEDE)
        Benef->>Log: POST /api/v1/logistica/entregas/donacion/{id}/confirmar
        Log->>Mongo: UPDATE entrega [ENTREGADA]
        Log->>Don: POST /api/v1/donaciones/{id}/estado (ENTREGADA)
        Log->>RMQ: publish(entrega.confirmada)
        RMQ->>Notif: Enviar comprobante a donante y beneficiaria
    else Entrega Fallida (justificación obligatoria)
        Chofer->>Log: POST /api/v1/logistica/entregas/donacion/{id}/fallida
        Log->>Mongo: UPDATE entrega [NO_RECIBIDA]
        Log->>Don: POST /api/v1/donaciones/{id}/estado (ENTREGA_FALLIDA)
        Log->>RMQ: publish(entrega.fallida)
        RMQ->>Notif: Avisar a donante, beneficiaria y alerta al Admin
    end
```

---

## 6. Máquina de Estados de la Donación

```mermaid
stateDiagram-v2
    [*] --> EN_DEPOSITO: Carga Segmentada por Subcategoría

    EN_DEPOSITO --> ASIGNACION_REALIZADA: Matchmaking / Asignación manual (Outbox donacion.asignada)
    ASIGNACION_REALIZADA --> EN_DEPOSITO: Desasignar (revierte cantidadCubierta)
    ASIGNACION_REALIZADA --> LISTA_PARA_ENTREGAR: Callback VRP en lote <= 100
    LISTA_PARA_ENTREGAR --> EN_TRASLADO: Chofer inicia ruta (AMQP ruta.iniciada)

    EN_TRASLADO --> ENTREGADA: Confirmación en destino (cierra necesidad si recibida >= solicitada)
    LISTA_PARA_ENTREGAR --> ENTREGADA: Confirmación directa

    EN_TRASLADO --> ENTREGA_FALLIDA: Incidencia con justificación obligatoria (AMQP entrega.fallida)
    LISTA_PARA_ENTREGAR --> ENTREGA_FALLIDA: Incidencia con justificación obligatoria
    ENTREGA_FALLIDA --> EN_DEPOSITO: Reingreso a depósito (revierte cobertura)

    EN_DEPOSITO --> VENCIDA: Scheduler diario de caducidad
    ASIGNACION_REALIZADA --> VENCIDA: Vencimiento antes de entrega
    LISTA_PARA_ENTREGAR --> VENCIDA: Vencimiento antes de entrega
    EN_TRASLADO --> VENCIDA: Vencimiento en traslado
    ENTREGA_FALLIDA --> VENCIDA: Vencimiento tras falla

    ENTREGADA --> [*]
    VENCIDA --> [*]
```
