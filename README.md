# DonaTrack — Sistema de Gestión y Trazabilidad de Donaciones

> **Trabajo Práctico Anual — Diseño de Sistemas de Información (DDSI 2026) · UTN.BA**

**DonaTrack** es una plataforma distribuida de microservicios para la recepción, clasificación, asignación inteligente (*matchmaking*), distribución logística con seguimiento GPS en tiempo real, gamificación de donantes y notificaciones multicanal de donaciones solidarias.

---

## Arquitectura General

El sistema implementa una arquitectura **multimódulo desacoplada en Java 21 + Spring Boot 3.2.5** con persistencia políglota (PostgreSQL + MongoDB), mensajería asíncrona orientada a eventos (RabbitMQ + Transactional Outbox), seguridad centralizada (Keycloak 24 + API Gateway) y observabilidad (Actuator + Prometheus + Grafana).

| Módulo | Puerto | Base de Datos | Responsabilidad Principal |
| :--- | :---: | :--- | :--- |
| **`frontend-service`** | `8086` | — (SSR + Sesión) | Interfaz web MVC (Thymeleaf + Bootstrap 5 + Leaflet + Chart.js). Portales de Donante, Beneficiaria, Chofer, Admin y Mapa Público. |
| **`api-gateway`** | `8080` | — | Punto único de entrada (Spring Cloud Gateway). Enrutamiento, validación JWT, Rate Limiting (120 req/min/IP), CORS y trazabilidad (`X-Correlation-Id`). |
| **`donaciones-service`** | `8082` | PostgreSQL (`donaciones_db`) | Núcleo transaccional: donantes, entidades beneficiarias, necesidades, carga segmentada por subcategoría, normalización Georef AR, motor de matchmaking (Strategy), máquina de estados, GraphQL y Transactional Outbox. |
| **`logistica-service`** | `8083` | MongoDB (`logistica_db`) | Flota de camiones, planificación de rutas por lotes ($\le 100$ donaciones) con optimizador VRP + callback asíncrono, telemetría GPS en vivo, arribo en puerta y comprobantes de entrega. |
| **`incentivos-service`** | `8084` | PostgreSQL (`incentivos_db`) | Gamificación: perfiles de impacto, rachas mensuales, misiones secuenciales, insignias digitales, categorías (`COLABORADOR` → `SOSTENEDOR` → `TRANSFORMADOR`), rankings mensuales y difusión social vía webhook n8n. |
| **`notificaciones-service`** | `8085` | PostgreSQL (`notificaciones_db`) | Consumidor asíncrono puro (10 colas RabbitMQ + DLQ). Despacho multicanal idempotente vía Email (SMTP/Mailpit), SMS (Twilio) y WhatsApp (Meta Cloud API) con historial auditable. |
| **`common-dtos`** | — | — | Librería compartida de contratos: 10 eventos de dominio, enums y DTOs. |

### Infraestructura de Soporte (`docker/docker-compose.yml`)

| Servicio | Puerto(s) | Uso |
| :--- | :---: | :--- |
| **PostgreSQL 16** | `5432` | Bases aisladas: `donaciones_db`, `incentivos_db`, `notificaciones_db`, `keycloak_db` |
| **MongoDB 7.0** | `27017` | Base documental exclusiva para `logistica_db` |
| **RabbitMQ 3.13** | `5672` / `15672` | Broker AMQP y panel de gestión (`donatrack` / `donatrack_password`) |
| **Keycloak 24** | `8081` | Identity Provider OIDC/JWT con realm `donatrack` preconfigurado (`admin` / `admin`) |
| **Mailpit** | `1025` / `8025` | Servidor SMTP de desarrollo y bandeja web para visualizar correos |
| **Prometheus / Grafana / n8n** | `9090` / `3000` / `5678` | Perfil `full` / `observability`: métricas, dashboards y automatización de webhooks |

---

## Inicio Rápido

### Prerrequisitos
- **Java 21 (JDK)** y **Docker + Docker Compose** (el repositorio incluye `./mvnw` / `mvnw.cmd`).
- Opcional: copiar `.env.example` a `.env` si se desea personalizar SMTP, Twilio, WhatsApp o frecuencias cron.

### Opción A — Desarrollo Local (Infraestructura en Docker + Microservicios nativos)

**Linux / macOS:**
```bash
./scripts/infra-up.sh        # Levanta Postgres, Mongo, RabbitMQ, Mailpit y Keycloak
./scripts/build.sh -DskipTests
./scripts/services-up.sh     # Inicia los 6 microservicios en segundo plano (logs en ./logs/)
./scripts/seed-demo.sh       # (Opcional) Carga datos adicionales de demostración
./scripts/test-e2e.sh        # (Opcional) Verifica salud y flujo E2E completo
```
Para detener todo: `./scripts/services-down.sh && ./scripts/infra-down.sh`

**Windows (PowerShell):**
```powershell
.\scripts\windows\infra-up.ps1
.\scripts\windows\build.ps1 -DskipTests
.\scripts\windows\services-up.ps1
```
Ver detalle de scripts de Windows en [`scripts/windows/README.md`](scripts/windows/README.md).

### Opción B — Despliegue Completo Contenedorizado (Perfil `full`)

```bash
./scripts/docker-all.sh      # Linux/macOS (o .\scripts\windows\docker-all.ps1 en Windows)
```
Compila todos los JARs, construye las imágenes Docker y levanta infraestructura + observabilidad (Prometheus, Grafana, n8n) + los 6 microservicios.

---

## Accesos y Credenciales de Demostración

- **Portal Web DonaTrack:** `http://localhost:8086`
- **API Gateway:** `http://localhost:8080`
- **Mailpit (Correos salientes):** `http://localhost:8025`
- **RabbitMQ Management:** `http://localhost:15672` (`donatrack` / `donatrack_password`)
- **Keycloak Admin:** `http://localhost:8081` (`admin` / `admin`, realm `donatrack`)

| Rol | Usuario / Email | Contraseña | Portal |
| :--- | :--- | :--- | :--- |
| `ROLE_ADMIN` | `admin` | `admin123` | `/admin` |
| `ROLE_DONANTE` | `juan.donante@example.com` | `donante123` | `/donante` |
| `ROLE_DONANTE` (Empresa) | `rse@molinos.com.ar` | `empresa123` | `/donante` |
| `ROLE_BENEFICIARIA` | `esperanza@comedor.org` | `comedor123` | `/beneficiaria` |
| `ROLE_CHOFER` | `chofer` | `chofer123` | `/chofer` |

---

## Compilación y Tests

```bash
./mvnw test                  # Ejecuta la suite de tests en todos los módulos
./mvnw verify                # Verificación completa multimódulo
./mvnw -pl donaciones-service test  # Tests de un módulo específico
```

---

## Estructura del Repositorio

```text
donatrack/
├── api-gateway/               # Spring Cloud Gateway (:8080)
├── common-dtos/               # Contratos compartidos: eventos, enums y DTOs
├── donaciones-service/        # Núcleo de donaciones, matchmaking y outbox (:8082)
├── logistica-service/         # Flota, rutas VRP, GPS y entregas en MongoDB (:8083)
├── incentivos-service/        # Gamificación, misiones, insignias y rankings (:8084)
├── notificaciones-service/    # Despacho multicanal asíncrono + DLQ (:8085)
├── frontend-service/          # Cliente web SSR con Thymeleaf (:8086)
├── docker/                    # docker-compose.yml, init-scripts SQL, Keycloak realm y Prometheus
├── scripts/                   # Automatización Linux (.sh) y Windows (.ps1)
├── Documentacion/             # Documentación técnica, diagramas Mermaid, casos de uso y enunciado
│   ├── ARQUITECTURA_Y_FUNCIONAMIENTO.md
│   ├── DIAGRAMAS.md           # Arquitectura, Dominio, DER físico, Matchmaking, Logística y Estados (Mermaid)
│   └── CasosDeUsos.md
├── .env.example               # Plantilla de variables de entorno
└── pom.xml                    # POM padre multimódulo (Maven + Java 21)
```

---

## Documentación

- **[Arquitectura y Funcionamiento Integral](Documentacion/ARQUITECTURA_Y_FUNCIONAMIENTO.md):** Documento técnico completo con el detalle de cada módulo, autenticación/autorización, topología RabbitMQ, normalizaciones, motor de matchmaking, máquina de estados, integraciones externas, persistencia y despliegue.
- **[Diagramas del Sistema (Mermaid)](Documentacion/DIAGRAMAS.md):** Arquitectura física/lógica, modelo de dominio, DER políglota (PostgreSQL + MongoDB), secuencia de matchmaking + Outbox, secuencia de logística/GPS/camión en puerta y máquina de estados de la donación.
- **[Casos de Uso](Documentacion/CasosDeUsos.md):** Catálogo de casos de uso y flujos del sistema.
