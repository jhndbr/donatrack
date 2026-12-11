# DonaTrack — Manual de Usuario por Rol

Esta guía explica cómo operar la plataforma web de **DonaTrack** (`http://localhost:8086`) desde cada uno de los cinco perfiles de usuario, incluyendo el recorrido completo de una donación de punta a punta.

---

## 1. Visitante Público (Sin Iniciar Sesión)

Al ingresar a `http://localhost:8086`:
- **Landing & KPIs de Impacto:** Muestra estadísticas en vivo de donaciones gestionadas, entidades beneficiarias y entregas concretadas.
- **Mapa Público Interactivo (Leaflet):** Permite explorar las entregas verificadas geolocalizadas con sus fotografías y detalle de bienes.
- **Comprobantes Públicos (`/comprobantes`):** Consulta de comprobantes digitales de entregas verificadas (`/comprobantes/donacion/{id}`).
- **Registro y Login (`/registro`, `/login`):**
  - Alta guiada para **Persona Humana**, **Persona Jurídica** o **Entidad Beneficiaria** con autocompletado y normalización automática de direcciones (Georef AR).
  - Inicio de sesión tradicional con usuario/contraseña o vía **Keycloak / Google SSO** (`/oauth2/login`, completando perfil en `/registro/completar-sso` en el primer ingreso).

---

## 2. Portal del Donante (`ROLE_DONANTE` → `/donante`)

> **Acceso demo:** `juan.donante@example.com` / `donante123` (Persona Humana) o `rse@molinos.com.ar` / `empresa123` (Persona Jurídica).

- **Dashboard (`/donante`):** Resumen de donaciones activas, entregas concretadas, categoría solidaria actual y accesos rápidos.
- **Mis Donaciones (`/donante/donaciones`):** Listado de todas las donaciones realizadas con filtro por estado y acceso a la **línea de tiempo auditable** (`/donante/donaciones/{id}/historial`) mostrando cada cambio de estado, fecha y responsable.
- **Seguimiento en Vivo (`/donante/tracking`):** Mapa Leaflet en tiempo real con la ubicación de los camiones que transportan exclusivamente sus donaciones asignadas (filtrado por `TrackingVisibilityService`).
- **Incentivos y Gamificación (`/donante/incentivos`):**
  - Visualización de categoría actual (`COLABORADOR` → `SOSTENEDOR` → `TRANSFORMADOR`), racha mensual y progreso de las **7 misiones secuenciales**.
  - Gráficos interactivos (Chart.js) de evolución de los últimos 6 meses.
  - Gestión de **insignias**: alternar visibilidad pública/privada y botón **"Publicar en Red Social"** (dispara webhook a n8n).
- **Entidades Beneficiarias (`/donante/entidades`):** Catálogo de organizaciones sociales y sus necesidades vigentes.
- **Notificaciones (`/donante/notificaciones`):** Bandeja de avisos (confirmación de carga, asignación, ruta iniciada, entrega confirmada, misiones/ascensos), marcado de lectura y selector de **canal preferido** (`EMAIL`, `SMS`, `WHATSAPP` o `NINGUNO` solo portal).

---

## 3. Portal de Entidad Beneficiaria (`ROLE_BENEFICIARIA` → `/beneficiaria`)

> **Acceso demo:** `esperanza@comedor.org` / `comedor123` (Comedor Comunitario Esperanza).

- **Dashboard (`/beneficiaria`):** Estado de necesidades cubiertas/pendientes y donaciones entrantes.
- **Gestión de Necesidades (`/beneficiaria/necesidades`):** Alta, edición y eliminación de necesidades materiales especificando subcategoría, cantidad, descripción, tipo (`EXTRAORDINARIA` urgente o `RECURRENTE` con periodicidad).
- **Seguimiento de Camiones (`/beneficiaria/tracking`):** Mapa en vivo de los vehículos en camino hacia su sede.
- **Confirmación o Reporte de Entregas:**
  - Cuando el chofer arriba a la sede y registra **"Camión en Puerta"**, la entidad recibe notificación inmediata y se habilita el botón **Confirmar Recepción** (adjuntando observaciones/firma), lo que cierra la entrega y genera el **Comprobante Digital** (`/beneficiaria/comprobante/donacion/{id}`).
  - Si existió un inconveniente, puede registrar **Entrega Fallida** con justificación obligatoria.
- **Notificaciones (`/beneficiaria/notificaciones`):** Historial de avisos y preferencia de canal.

---

## 4. Portal del Chofer (`ROLE_CHOFER` → `/chofer`)

> **Acceso demo:** `chofer` / `chofer123`.

- **Panel de Ruta (`/chofer`):** Visualiza las rutas planificadas asignadas a su camión y las paradas ordenadas por el optimizador VRP.
- **Disparo de Planificación:** Permite solicitar la planificación de donaciones pendientes si aún no se ejecutó el cron automático.
- **Ciclo Operativo del Recorrido:**
  1. **Iniciar Recorrido:** Cambia las donaciones de la ruta a `EN_TRASLADO` y notifica a donantes y beneficiarias con link de seguimiento.
  2. **Telemetría GPS en Vivo:** Envío automático/manual de coordenadas (`/chofer/telemetria/ajax`) que actualiza el mapa en tiempo real.
  3. **Registrar Arribo en Puerta:** Al llegar a cada sede beneficiaria, marca `EN_PUERTA_SEDE` disparando `CamionEnPuertaEvent` para habilitar la confirmación de la entidad.
  4. **Reportar Entrega Fallida:** Si la sede está cerrada o rechaza la carga, registra el motivo para replanificación o reingreso a depósito.
  5. **Finalizar Recorrido:** Cierra la ruta y deja el camión disponible.

---

## 5. Portal de Administración (`ROLE_ADMIN` → `/admin`)

> **Acceso demo:** `admin` / `admin123`. *(Tiene además acceso transversal de supervisión a todos los portales).*

- **Dashboard Integral (`/admin`):** Métricas globales del sistema, estado de donaciones, bajas lógicas y acciones de vencimiento/reingreso a depósito.
- **Alta de Donaciones y Donantes (`/admin/donaciones/nueva`):** Registro presencial/administrativo con **segmentación automática por subcategoría** y carga de fotos.
- **Motor de Matchmaking (`/admin/matchmaking`):**
  - Ajuste en vivo de los pesos `a1` (Levenshtein), `a2` (volumen), `a3` (urgencia) y `alpha` (subatendidos).
  - Evaluación de sugerencias Top 10 por estrategia con resaltado de **coincidencias destacadas**, asignación manual, desasignación o ejecución batch.
- **Flota y Choferes (`/admin/camiones`):** ABM de camiones (MongoDB), mapa de flota en vivo y gestión de cuentas/contraseñas de choferes.
- **Importación Masiva CSV (`/admin/importar-csv`):** Carga en streaming de miles de donantes con generación de credenciales y notificaciones de bienvenida.
- **Rankings Mensuales (`/admin/rankings`):** Consulta y recálculo manual del ranking solidario mensual.
- **Notificaciones y Auditoría (`/admin/notificaciones`):** Monitoreo de envíos, prueba de correo SMTP hacia Mailpit (`:8025`) y disparo manual de detección de donantes inactivos.

---

## 6. Flujo Completo de Punta a Punta (Guía de Demostración)

1. **Carga (Admin):** Registrar una donación múltiple en `/admin/donaciones/nueva` → se segmenta automáticamente en estado `EN_DEPOSITO` y el donante suma progreso de misión.
2. **Asignación (Admin):** En `/admin/matchmaking`, evaluar sugerencias y asignar a una necesidad del *Comedor Comunitario Esperanza* → pasa a `ASIGNACION_REALIZADA` y llegan avisos a Mailpit (`:8025`).
3. **Planificación y Traslado (Chofer):** En `/chofer`, planificar lote ($\le 100$ donaciones) → callback VRP pasa la donación a `LISTA_PARA_ENTREGAR` → pulsar **Iniciar Recorrido** (`EN_TRASLADO`) y enviar telemetría GPS.
4. **Arribo y Recepción (Chofer + Beneficiaria):** El chofer marca **Arribo en Puerta** → en `/beneficiaria`, la entidad confirma recepción → pasa a `ENTREGADA`, cierra la necesidad si se cubrió el total, genera el comprobante público, avanza misiones/insignias en `incentivos-service` y aparece en el mapa público (`/`).
