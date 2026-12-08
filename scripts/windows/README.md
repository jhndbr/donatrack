# Scripts de DonaTrack para Windows (PowerShell / CMD)

Todos los scripts están escritos en **PowerShell (`.ps1`)** nativo (compatibles con **Windows PowerShell 5.1** y **PowerShell 7+**) y utilizan herramientas oficiales (`mvnw.cmd`, `docker compose`, `winget`, `Invoke-RestMethod`), sin requerir WSL, Git Bash, `curl` ni `python3`.

---

### 1. Consola Interactiva Unificada (Recomendado)

Desde la raíz del proyecto puedes abrir el menú interactivo completo (equivalente a `./donatrack.sh`):

- **Doble clic o desde CMD / PowerShell (sin problemas de ExecutionPolicy):**
  ```cmd
  .\donatrack.bat
  ```
- **Directamente en PowerShell:**
  ```powershell
  .\donatrack.ps1
  ```
- **Modo directo por subcomando:**
  ```powershell
  .\donatrack.bat status   # Estado en vivo de infraestructura, observabilidad y microservicios
  .\donatrack.bat up       # Infra + Observabilidad + Compilación + Microservicios + Seeder
  .\donatrack.bat docker   # Compila y levanta TODO el ecosistema en Docker (Profile: full) + Seeder
  .\donatrack.bat seed     # Ejecuta el seeder limpio con productos y fotos reales
  .\donatrack.bat build    # Compila e instala todos los módulos Maven
  .\donatrack.bat test     # Ejecuta la suite de tests Maven completa
  .\donatrack.bat e2e      # Ejecuta las pruebas E2E en vivo
  .\donatrack.bat down     # Detiene microservicios locales y contenedores Docker
  .\donatrack.bat clean    # Elimina contenedores y volúmenes (reinicio de BD)
  .\donatrack.bat urls     # Muestra enlaces de acceso y credenciales demo
  .\donatrack.bat help     # Muestra la ayuda
  ```

---

### 2. Gestión de Dependencias del Sistema

> **Nota:** Estos dos scripts deben ejecutarse abriendo **PowerShell como Administrador** (o desde la opción `18` de `donatrack.bat`, que solicita elevación automáticamente).

- **`.\scripts\windows\instalar-dependencias.ps1`**: Instala **Git**, **Eclipse Temurin OpenJDK 21** y **Docker Desktop** mediante `winget`.
- **`.\scripts\windows\desinstalar-dependencias.ps1`**: Desinstala de forma interactiva Docker Desktop y/o Java 21.

---

### 3. Scripts Individuales (`scripts/windows/`)

Todos cargan automáticamente el archivo `.env` de la raíz del proyecto si existe:

- **Compilar microservicios:**
  ```powershell
  .\scripts\windows\build.ps1
  ```
- **Compilar usando Docker (sin instalar JDK 21 localmente):**
  ```powershell
  .\mvnw-docker.cmd clean package -DskipTests
  # o
  .\mvnw-docker.ps1 clean package -DskipTests
  ```
- **Levantar infraestructura Docker (PostgreSQL, MongoDB, RabbitMQ, Mailpit, Keycloak):**
  ```powershell
  .\scripts\windows\infra-up.ps1
  # Con Observabilidad (Prometheus, Grafana, n8n):
  .\scripts\windows\infra-up.ps1 --profile observability
  # Con todo el stack en contenedores:
  .\scripts\windows\infra-up.ps1 --profile full
  ```
- **Detener / Limpiar infraestructura Docker:**
  ```powershell
  .\scripts\windows\infra-down.ps1
  .\scripts\windows\infra-clean.ps1
  ```
- **Levantar / Detener microservicios locales (logs en `logs\<servicio>.log` y `.err.log`):**
  ```powershell
  .\scripts\windows\services-up.ps1
  .\scripts\windows\services-down.ps1
  ```
- **Despliegue integral en Docker (Infraestructura + Observabilidad + Microservicios):**
  ```powershell
  .\scripts\windows\docker-all.ps1
  ```
- **Seeder de datos reales (limpia BD operativas y carga datos + fotos reales):**
  ```powershell
  .\scripts\windows\seed-demo.ps1
  # Para agregar datos sin limpiar la BD actual:
  .\scripts\windows\seed-demo.ps1 --no-reset
  ```
- **Pruebas E2E en vivo:**
  ```powershell
  .\scripts\windows\test-e2e.ps1
  ```
- **Configurar Google SSO en Keycloak (se ejecuta automáticamente si `.env` define `GOOGLE_CLIENT_ID` y `GOOGLE_CLIENT_SECRET`):**
  ```powershell
  .\scripts\windows\configure-keycloak-google.ps1
  ```
