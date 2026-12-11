# DonaTrack — Referencia de APIs (REST, GraphQL y Eventos AMQP)

> **Punto de entrada recomendado:** `http://localhost:8080` (`api-gateway`)  
> **Documentación interactiva OpenAPI / Swagger UI (por microservicio):**
> - Donaciones: `http://localhost:8082/swagger-ui.html` · GraphiQL: `http://localhost:8082/graphiql`
> - Logística: `http://localhost:8083/swagger-ui.html`
> - Incentivos: `http://localhost:8084/swagger-ui.html`
> - Notificaciones: `http://localhost:8085/swagger-ui.html`

---

## 1. Convenciones Transversales

### Headers HTTP
| Header | Dirección | Descripción |
| :--- | :---: | :--- |
| `Authorization` | Request | `Bearer <JWT>` emitido por Keycloak (`RS256` validado vía JWKS) o token `HS256` en entornos de prueba. |
| `X-Correlation-Id` | Request / Response | UUID de trazabilidad distribuida generado o propagado por `api-gateway` y registrado en MDC por cada servicio. |
| `X-Trace-Id` | Request / Response | Identificador de traza complementario propagado extremo a extremo. |
| `X-RateLimit-Limit` / `X-RateLimit-Remaining` | Response | Cuota de *Rate Limiting* en `api-gateway` (por defecto `120 req/min` por IP). Al agotarse responde `429 Too Many Requests` + `Retry-After: 60`. |
| `X-Gateway-Verified`, `X-User-Id`, `X-User-Roles` | Interno (Gateway → Servicios) | Inyectados exclusivamente por `AuthenticationGatewayFilter` tras depurar headers entrantes falsificables. |

### Formato Estándar de Errores (RFC 7807 `ProblemDetail`)
Los microservicios backend manejan excepciones centralizadas mediante `GlobalExceptionHandler` devolviendo respuestas JSON estructuradas (`type`, `title`, `status`, `detail`, `instance`, más `errors` en validaciones Jakarta Bean Validation):
- `400 Bad Request`: datos inválidos o violaciones de validación (`@Valid`).
- `401 Unauthorized` / `403 Forbidden`: token ausente/inválido o rol insuficiente.
- `404 Not Found`: recurso inexistente.
- `409 Conflict`: violación de regla de negocio (p. ej. transición de estado ilegal, conflicto optimista `@Version`, confirmación de entrega sin camión en puerta).
- `429 Too Many Requests`: límite de tasa excedido en Gateway.
- `503 Service Unavailable` / `504 Gateway Timeout`: servicio downstream caído o timeout (`connect: 3s`, `response: 10s`).

---

## 2. `donaciones-service` (`:8082` · vía Gateway `:8080`)

### 2.1 Donaciones y Matchmaking (`/api/v1/donaciones`)
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/donaciones` | Lista completa de donaciones. |
| `GET` | `/api/v1/donaciones/paginado` | Listado paginado (`page`, `size`, `sort`). |
| `GET` | `/api/v1/donaciones/filtrar` | Búsqueda dinámica (`DonacionSpecification`) por estado, subcategoría, donante, entidad y fechas. |
| `GET` | `/api/v1/donaciones/publico/mapa` | **Público.** Entregas verificadas y geocodificadas para el mapa de impacto. |
| `GET` | `/api/v1/donaciones/asignadas-logistica` | Donaciones en estado `ASIGNACION_REALIZADA` listas para ruteo logístico. |
| `GET` | `/api/v1/donaciones/{id}` | Detalle de una donación por ID. |
| `GET` | `/api/v1/donaciones/{id}/historial` | Historial auditable de transiciones de estado (`HistorialEstadoDonacion`). |
| `POST` | `/api/v1/donaciones/carga-segmentada` | Registra una carga múltiple segmentándola automáticamente por `(subcategoria, unidadMedida, fechaVencimiento, esUsado)`. |
| `POST` | `/api/v1/donaciones/carga-segmentada/dto` | Variante tipada DTO para carga segmentada. |
| `PUT` | `/api/v1/donaciones/{id}` | Actualiza datos editables de una donación. |
| `POST` | `/api/v1/donaciones/subir-imagen` | Carga `multipart/form-data` (máx. 25MB) con validación de formato y protección anti path-traversal. |
| `GET` | `/api/v1/donaciones/imagenes/{nombreArchivo}` | Sirve imagen almacenada de una donación. |
| `GET` | `/api/v1/donaciones/{id}/matchmaking` | Ejecuta las estrategias registradas (`CompatibilidadSemantica`, `PrioridadSubatendidos`) y devuelve Top 10 + `coincidenciasDestacadas`. |
| `GET` / `PUT` | `/api/v1/donaciones/matchmaking/config` | Consulta o actualiza pesos `a1`, `a2`, `a3` (suma `1.0`) y factor `alpha`. |
| `POST` / `GET` | `/api/v1/donaciones/matchmaking/ejecutar-batch` | Dispara ejecución batch de matchmaking. |
| `POST` | `/api/v1/donaciones/{id}/asignar` | Asigna la donación a una necesidad/entidad (`EN_DEPOSITO → ASIGNACION_REALIZADA`). |
| `POST` | `/api/v1/donaciones/{id}/desasignar` | Revierte asignación y cobertura (`ASIGNACION_REALIZADA → EN_DEPOSITO`). |
| `PATCH` / `POST` | `/api/v1/donaciones/{id}/estado` | Ejecuta transición válida de la máquina de estados con registro de auditoría. |
| `PUT` | `/api/v1/donaciones/bulk-estado` | Actualización masiva de estado invocada por `logistica-service` tras el callback VRP. |
| `POST` | `/api/v1/donaciones/inactivos/detectar` | Dispara manualmente la detección de donantes inactivos (>20 días). |

### 2.2 GraphQL (`/graphql` · `/graphiql`)
```graphql
type Query {
  saludo: String
  donaciones(estado: String, subcategoria: String): [Donacion]
  donacionPorId(id: ID!): Donacion
}
```

### 2.3 Donantes (`/api/v1/donantes`)
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/donantes` | Lista todos los donantes activos. |
| `GET` | `/api/v1/donantes/buscar` | Búsqueda por email, documento o nombre. |
| `GET` | `/api/v1/donantes/{id}` | Detalle de un donante. |
| `POST` | `/api/v1/donantes/humana` | Alta de Persona Humana (normaliza dirección vía Georef AR). |
| `POST` | `/api/v1/donantes/juridica` | Alta de Persona Jurídica (CUIT/razón social). |
| `PUT` | `/api/v1/donantes/humana/{id}` / `/juridica/{id}` | Actualización de datos del donante. |
| `PUT` | `/api/v1/donantes/{id}/contacto-preferido` | Cambia canal y contacto preferido de notificación (`EMAIL`, `SMS`, `WHATSAPP`, `NINGUNO`). |
| `DELETE` / `POST` | `/api/v1/donantes/{id}` / `/{id}/reactivar` | Baja lógica (`activo=false`) y reactivación. |
| `POST` | `/api/v1/donantes/importar-csv` | Importación masiva CSV en streaming con batch JDBC (`batch_size=500`). |

### 2.4 Entidades Beneficiarias y Necesidades (`/api/v1/entidades`)
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` / `GET /buscar` / `GET /{id}` | `/api/v1/entidades` | Listado, búsqueda y detalle de entidades beneficiarias. |
| `POST` / `PUT /{id}` | `/api/v1/entidades` | Alta y modificación (con normalización geográfica). |
| `PUT` | `/api/v1/entidades/{id}/contacto-preferido` | Actualiza canal preferido de notificaciones de la entidad. |
| `DELETE /{id}` / `POST /{id}/reactivar` | `/api/v1/entidades` | Baja lógica y reactivación. |
| `GET` / `POST` | `/api/v1/entidades/{entidadId}/necesidades` | Lista o crea necesidades materiales (`EXTRAORDINARIA` / `RECURRENTE`). |
| `PUT` / `DELETE` | `/api/v1/entidades/necesidades/{necesidadId}` | Actualiza o elimina necesidad (también disponible bajo `/{entidadId}/necesidades/{necesidadId}`). |
| `GET` | `/api/v1/entidades/necesidades/periodos` | Catálogo de valores de `PeriodoNecesidad`. |
| `GET` | `/api/v1/entidades/necesidades/pendientes` | Necesidades activas pendientes filtrables por `?subcategoria=...`. |

### 2.5 Normalización de Direcciones (`/api/v1/direcciones`)
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/direcciones/normalizar?direccion=...` | **Público.** Normaliza dirección y devuelve coordenadas (`latitud`, `longitud`, provincia, localidad) usando cadena Georef AR → Nominatim → Heurística → Fallback. |

---

## 3. `logistica-service` (`:8083` · vía Gateway `:8080`)

### 3.1 Flota de Camiones (`/api/v1/logistica/camiones` · alias `/api/v1/camiones`)
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/logistica/camiones` | Lista toda la flota de camiones en MongoDB. |
| `GET` | `/api/v1/logistica/camiones/posiciones` | Últimas posiciones GPS de la flota. |
| `GET` / `POST` / `PUT /{id}` / `DELETE /{id}` | `/api/v1/logistica/camiones` | CRUD completo de camiones (índice único en `patente`). |

### 3.2 Planificación y Recorrido de Rutas (`/api/v1/logistica/rutas`)
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` / `GET /{id}` | `/api/v1/logistica/rutas` | Lista rutas o consulta una ruta con sus paradas embebidas. |
| `POST` | `/api/v1/logistica/rutas/planificar-pendientes` | Toma donaciones `ASIGNACION_REALIZADA` + pendientes de lote y dispara ruteo en bloques $\le 100$ (alias `/planificaciones`). |
| `POST` | `/api/v1/logistica/rutas/planificar-lote` | Envía un lote explícito al optimizador VRP. |
| `POST` | `/api/v1/logistica/rutas/callback` | **Webhook asíncrono idempotente** por `loteId` invocado por el optimizador VRP al finalizar el cálculo. |
| `POST` | `/api/v1/logistica/rutas/{id}/iniciar` | Chofer inicia recorrido: pasa donaciones a `EN_TRASLADO` y emite `RutaIniciadaEvent`. |
| `POST` | `/api/v1/logistica/rutas/{id}/finalizar` | Finaliza la ruta y libera el camión. |

### 3.3 Entregas, Arribo y Comprobantes (`/api/v1/logistica/entregas`)
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/logistica/entregas` | Lista entregas (también filtrable por `/{id}`, `/donacion/{idDonacion}`, `/ruta/{idRuta}`). |
| `POST` | `/api/v1/logistica/entregas/donacion/{idDonacion}/arribo` | Chofer registra "Camión en Puerta" (`EN_PUERTA_SEDE`) y emite `CamionEnPuertaEvent` (también por `/{id}/arribo`). |
| `POST` | `/api/v1/logistica/entregas/donacion/{idDonacion}/confirmar` | Entidad confirma recepción física (**requiere `EN_PUERTA_SEDE`**, sino `409 Conflict`). Emite `EntregaConfirmadaEvent`. |
| `POST` | `/api/v1/logistica/entregas/donacion/{idDonacion}/fallida` | Registra entrega fallida con justificación obligatoria (alias `/no-recibida`). Emite `EntregaFallidaEvent`. |
| `POST` | `/api/v1/logistica/entregas/donacion/{idDonacion}/replanificar` | Reincorpora entrega fallida replanificable al siguiente lote. |
| `POST` | `/api/v1/logistica/entregas/donacion/{idDonacion}/evidencias` | Adjunta fotos y firma digital de entrega. |
| `GET` | `/api/v1/logistica/entregas/donacion/{idDonacion}/comprobante` | Devuelve comprobante digital verificable (también por `/{id}/comprobante`). |

### 3.4 Telemetría GPS (`/api/v1/logistica/telemetria`)
| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `POST` | `/api/v1/logistica/telemetria/posicion` | Ingesta posición GPS (descarta timestamps fuera de orden; colección con TTL 30 días). |
| `GET` | `/api/v1/logistica/telemetria/camion/{patente}/ultima` | Última coordenada reportada para una patente. |
| `GET` | `/api/v1/logistica/telemetria/flota-en-vivo` | Estado en tiempo real de toda la flota (`EN_RECORRIDO` / `DISPONIBLE`). |

---

## 4. `incentivos-service` (`:8084` · vía Gateway `:8080`)

| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/incentivos/misiones/activas` | Catálogo de las 7 misiones oficiales activas. |
| `GET` | `/api/v1/incentivos/donantes/{idDonante}/metricas` | Categoría actual, racha, conteo de donaciones e insignias del donante. |
| `GET` | `/api/v1/incentivos/donantes/{idDonante}/analitica` | Evolución mensual de los últimos 6 meses y KPIs para Chart.js. |
| `GET` | `/api/v1/incentivos/donantes/{idDonante}/misiones` | Progreso secuencial de misiones del donante. |
| `GET` | `/api/v1/incentivos/donantes/{idDonante}/insignias` | Insignias desbloqueadas y su estado de visibilidad pública. |
| `GET` | `/api/v1/incentivos/rankings/mensual` | Ranking mensual de donantes (`?anio=...&mes=...`). |
| `POST` | `/api/v1/incentivos/rankings/forzar-calculo` | Fuerza el recálculo inmediato del ranking mensual. |
| `POST` | `/api/v1/incentivos/donantes/{idDonante}/actividad` | Registra actividad directa de impacto para un donante. |
| `PATCH` | `/api/v1/incentivos/insignias/{id}/visibilidad` | Alterna visibilidad pública/privada de una insignia. |
| `POST` | `/api/v1/incentivos/insignias/{id}/publicar-red-social` | Dispara publicación manual de la insignia vía webhook n8n. |

---

## 5. `notificaciones-service` (`:8085` · vía Gateway `:8080`)

| Método | Ruta | Descripción |
| :--- | :--- | :--- |
| `GET` | `/api/v1/notificaciones/historial` | Historial auditable de notificaciones (filtrable por destinatario/estado). |
| `GET` | `/api/v1/notificaciones/no-leidas/count` | Cantidad de notificaciones no leídas para un destinatario (consumido por `GlobalNotificationsAdvice`). |
| `POST` | `/api/v1/notificaciones/{id}/leer` | Marca una notificación específica como leída con `fechaLectura`. |
| `POST` | `/api/v1/notificaciones/leer-todas` | Marca todas las notificaciones del destinatario como leídas. |
| `GET` | `/api/v1/notificaciones/estadisticas` | Métricas agregadas de envíos por estado (`ENVIADO`, `FALLIDO`, `DUPLICADO_IGNORADO`) y canal. |
| `POST` | `/api/v1/notificaciones/test` | Envía una notificación de prueba (útil para verificar Mailpit/SMTP). |

---

## 6. Contratos de Eventos Asíncronos (RabbitMQ)

- **Exchange principal:** `donatrack.events.exchange` (`TopicExchange`, durable, JSON)
- **Dead Letter Exchange:** `donatrack.dlx` (`DirectExchange`) → `dlq.notificaciones` (`notificaciones.dlq`) y `dlq.incentivos` (`dlq.incentivos`)

| # | Evento (`com.donatrack.common.events`) | Routing Key | Productor | Consumidores |
| :-: | :--- | :--- | :--- | :--- |
| 1 | `DonacionRegistradaEvent` | `donacion.registrada` | `donaciones` (Outbox) | `incentivos`, `notificaciones` |
| 2 | `DonacionAsignadaEvent` | `donacion.asignada` | `donaciones` (Outbox) | `incentivos`, `notificaciones` |
| 3 | `DonanteRegistradoEvent` | `donante.registrado` | `donaciones` (Outbox) | `notificaciones` |
| 4 | `DonanteInactivoEvent` | `donante.inactivo` | `donaciones` (Scheduler/Outbox) | `notificaciones` |
| 5 | `RutaIniciadaEvent` | `ruta.iniciada` | `logistica` | `notificaciones` |
| 6 | `CamionEnPuertaEvent` | `camion.en-puerta` | `logistica` | `notificaciones` |
| 7 | `EntregaConfirmadaEvent` | `entrega.confirmada` | `logistica` | `donaciones`, `incentivos`, `notificaciones` |
| 8 | `EntregaFallidaEvent` | `entrega.fallida` | `logistica` | `donaciones`, `notificaciones` |
| 9 | `MisionCumplidaEvent` | `mision.cumplida` | `incentivos` | `notificaciones` |
| 10 | `CategoriaAscendidaEvent` | `categoria.ascendida` | `incentivos` | `notificaciones` |
