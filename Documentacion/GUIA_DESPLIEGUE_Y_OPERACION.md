# DonaTrack — Guía de Instalación, Despliegue y Operación

Esta guía cubre los requisitos, modos de ejecución local y contenedorizada, configuración de variables de entorno, SSO con Keycloak/Google, observabilidad y resolución de problemas frecuentes.

---

## 1. Prerrequisitos

| Herramienta | Versión Mínima | Notas |
| :--- | :--- | :--- |
| **Java JDK** | 21 (Eclipse Temurin recomendado) | El repo incluye Maven Wrapper (`./mvnw`, `mvnw.cmd`) y alternativa `./mvnw-docker`. |
| **Docker & Docker Compose** | Docker Engine 24+ / Compose v2 | Requerido para PostgreSQL, MongoDB, RabbitMQ, Keycloak, Mailpit y perfil `full`. |
| **Sistema Operativo** | Linux, macOS o Windows 10/11 | Scripts nativos para Bash (`.sh`) y PowerShell (`.ps1` / `.bat`). |

> En Linux o Windows sin herramientas preinstaladas, puede utilizar los instaladores incluidos: `./scripts/dependencias.sh` o `.\scripts\windows\instalar-dependencias.ps1`.

---

## 2. Consola Interactiva Unificada (Recomendado)

La forma más sencilla de operar el proyecto es mediante el gestor interactivo en la raíz del repositorio:

- **Linux / macOS:** `./donatrack.sh`
- **Windows:** `donatrack.bat` (o `.\donatrack.ps1`)

También acepta subcomandos directos no interactivos:
```bash
./donatrack.sh status   # Estado en vivo de contenedores, observabilidad y 6 microservicios
./donatrack.sh up       # Levanta infraestructura Docker + compila + inicia 6 microservicios locales
./donatrack.sh docker   # Compila, construye imágenes y levanta stack completo (--profile full)
./donatrack.sh seed     # Carga datos ampliados de demostración vía API REST
./donatrack.sh test     # Ejecuta ./mvnw test en todos los módulos
./donatrack.sh e2e      # Ejecuta suite de verificación E2E contra servicios levantados
./donatrack.sh down     # Detiene microservicios locales e infraestructura Docker
./donatrack.sh clean    # Detiene todo y elimina volúmenes persistentes (reset limpio)
./donatrack.sh urls     # Muestra URLs y credenciales de acceso rápido
```

---

## 3. Modos de Despliegue

### Modo A — Desarrollo Local (Infraestructura en Docker + Microservicios en JVM local)
Ideal para iteración rápida y debugging desde IDE:
```bash
./scripts/infra-up.sh               # PostgreSQL, MongoDB, RabbitMQ, Mailpit y Keycloak
./scripts/build.sh -DskipTests      # Compila los 7 módulos Maven
./scripts/services-up.sh            # Inicia los 6 JARs en segundo plano (PIDs en .services.pid, logs en ./logs/)
./scripts/seed-demo.sh              # (Opcional) Pobla escenario completo de demostración
```

### Modo B — Stack Completo Contenedorizado (`docker/docker-compose.yml`)
Levanta infraestructura + observabilidad (**Prometheus, Grafana, n8n**) + los 6 microservicios en contenedores Alpine (`eclipse-temurin:21-jre-alpine`, usuario no-root, `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0` y healthchecks en `/actuator/health`):
```bash
./scripts/docker-all.sh             # Linux / macOS
.\scripts\windows\docker-all.ps1    # Windows PowerShell
```

#### Perfiles de Docker Compose
| Perfil | Comando | Servicios Levantados |
| :--- | :--- | :--- |
| *(default)* | `docker compose -f docker/docker-compose.yml up -d` | PostgreSQL 16, MongoDB 7, RabbitMQ 3.13, Mailpit, Keycloak 24 |
| `observability` | `docker compose -f docker/docker-compose.yml --profile observability up -d` | Base + Prometheus (`:9090`), Grafana (`:3000`), n8n (`:5678`) |
| `full` / `cloud` | `docker compose -f docker/docker-compose.yml --profile full up -d` | Todo lo anterior + los 6 microservicios DonaTrack |

---

## 4. Variables de Entorno y Configuración (`.env`)

Copie `.env.example` a `.env` en la raíz del proyecto para personalizar integraciones:
- **Persistencia & Broker:** `SPRING_DATASOURCE_*`, `SPRING_DATA_MONGODB_URI`, `SPRING_RABBITMQ_*`.
- **Seguridad:** `KEYCLOAK_URL`, `DONATRACK_GATEWAY_ENFORCE_STRICT_JWT`, `DONATRACK_JWT_SECRET`.
- **Notificaciones:** `SPRING_MAIL_*` (default Mailpit `:1025`), `DONATRACK_ADMIN_EMAIL`, `TWILIO_ACCOUNT_SID`/`TWILIO_AUTH_TOKEN` (sin credenciales opera en modo simulado), `WHATSAPP_API_TOKEN`/`WHATSAPP_PHONE_NUMBER_ID` (modo simulado sin credenciales).
- **VRP & Georef:** `DONATRACK_VRP_HTTP_ENABLED` (`false` usa `MockVrpOptimizerClient` con fallback automático), `DONATRACK_GEOREF_STRICT`.
- **Automatización & Cron:** `N8N_WEBHOOK_URL`, `DONATRACK_CRON_*`, `DONATRACK_RANKING_INCLUIR_MES_ACTUAL`.

### Configuración opcional de Google SSO en Keycloak
Si desea habilitar "Iniciar sesión con Google" en el realm `donatrack`:
```bash
./scripts/configure-keycloak-google.sh       # Linux / macOS
.\scripts\windows\configure-keycloak-google.ps1  # Windows
```

---

## 5. Mapa de Puertos, URLs y Credenciales

| Servicio | URL | Credenciales / Acceso |
| :--- | :--- | :--- |
| **Portal Web DonaTrack** | `http://localhost:8086` | Ver tabla de usuarios demo abajo |
| **API Gateway** | `http://localhost:8080` | Enruta `/api/v1/**` y `/graphql` |
| **Swagger UI (Donaciones / Logística / Incentivos / Notif)** | `http://localhost:808{2,3,4,5}/swagger-ui.html` | Acceso directo por microservicio |
| **GraphiQL (`donaciones-service`)** | `http://localhost:8082/graphiql` | Consultas GraphQL interactivas |
| **Keycloak Admin Console** | `http://localhost:8081` | `admin` / `admin` (realm: `donatrack`) |
| **RabbitMQ Management** | `http://localhost:15672` | `donatrack` / `donatrack_password` |
| **Mailpit Web UI (Bandeja SMTP)** | `http://localhost:8025` | Sin login — captura todos los emails salientes |
| **Prometheus** *(perfil observability/full)* | `http://localhost:9090` | Scrape cada `15s` de `/actuator/prometheus` |
| **Grafana** *(perfil observability/full)* | `http://localhost:3000` | Dashboard preaprovisionado `donatrack-overview.json` |
| **n8n** *(perfil observability/full)* | `http://localhost:5678` | Workflow `docker/n8n/workflow-difusion-insignias.json` |

### Usuarios Preaprovisionados de Demostración
| Rol | Usuario / Email | Contraseña | Portal |
| :--- | :--- | :--- | :--- |
| `ROLE_ADMIN` | `admin` | `admin123` | `/admin` |
| `ROLE_DONANTE` (Humana) | `juan.donante@example.com` | `donante123` | `/donante` |
| `ROLE_DONANTE` (Jurídica) | `rse@molinos.com.ar` | `empresa123` | `/donante` |
| `ROLE_BENEFICIARIA` | `esperanza@comedor.org` | `comedor123` | `/beneficiaria` |
| `ROLE_CHOFER` | `chofer` | `chofer123` | `/chofer` |

---

## 6. Persistencia, Migraciones y Observabilidad

- **Flyway:** Al iniciar `donaciones-service`, `incentivos-service` y `notificaciones-service`, Flyway ejecuta `V1__baseline_schema.sql` asegurando el esquema base versionado sobre las bases creadas por `docker/init-scripts/01-init-databases.sql`.
- **MongoDB TTL:** La colección `telemetria_gps` en `logistica_db` posee un índice TTL (`expireAfterSeconds = 2592000`) que elimina automáticamente lecturas GPS mayores a 30 días.
- **Healthchecks y Métricas:** Cada microservicio expone `/actuator/health` y `/actuator/prometheus`. Grafana incluye datasource Prometheus y el tablero `DonaTrack Overview` aprovisionados automáticamente desde `docker/grafana/provisioning/`.

---

## 7. Troubleshooting Frecuente

| Síntoma | Causa Probable | Solución |
| :--- | :--- | :--- |
| Puerto ocupado (`8080`-`8086`, `5432`, `27017`) | Instancia previa corriendo en local o Docker | Ejecutar `./donatrack.sh down` y verificar procesos Java/Docker con `ss -tulpn` o `docker ps`. |
| Keycloak tarda en responder al primer arranque | Inicialización de `keycloak_db` e importación de `realm-donatrack.json` | Esperar 20–40s hasta que `http://localhost:8081/realms/donatrack` responda `200 OK`; en paralelo `AuthService` mantiene respaldo BCrypt. |
| No llegan correos al destinatario real | Configuración SMTP apunta a Mailpit por defecto | Inspeccionar `http://localhost:8025` para ver los correos capturados o configurar `SPRING_MAIL_*` en `.env`. |
| Error `409 Conflict` al confirmar entrega como Beneficiaria | El chofer aún no registró el arribo a la sede (`EN_PUERTA_SEDE`) | Desde `/chofer`, iniciar la ruta y pulsar **"Registrar Arribo en Puerta"** para esa donación. |
| Mensajes acumulados en `dlq.notificaciones` o `dlq.incentivos` | Error persistente tras 3 reintentos AMQP | Revisar logs del consumidor con `X-Correlation-Id` e inspeccionar payload en RabbitMQ Management (`:15672`). |
