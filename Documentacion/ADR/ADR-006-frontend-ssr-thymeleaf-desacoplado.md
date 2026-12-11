# ADR-006: Frontend web desacoplado con Server-Side Rendering (Thymeleaf + Bootstrap + Leaflet)

## Estado
Aceptado

## Fecha
2026-11-05

## Contexto
La cátedra requiere un cliente web desacoplado de los microservicios de negocio con renderizado del lado del servidor (SSR / MVC), capaz de ofrecer:
- Una página pública con mapa interactivo de entregas verificadas y comprobantes (SEO y carga inicial rápida).
- Cuatro portales privados diferenciados por rol (`Admin`, `Donante`, `Beneficiaria`, `Chofer`).
- Seguimiento GPS en vivo en mapa y gráficos analíticos de incentivos.

## Decisión
Implementar **`frontend-service` (`:8086`)** como un microservicio Spring Web MVC independiente con **Thymeleaf SSR**, **Bootstrap 5.3.3**, **Leaflet 1.9.4** (mapas y telemetría en vivo) y **Chart.js 4.4.1** (analítica de donaciones). Toda la lógica de negocio reside en los microservicios backend, consumidos exclusivamente a través de `api-gateway` (`:8080`) mediante `ApiClientService` propagando el Bearer JWT y `X-Correlation-Id`.

## Alternativas Consideradas

### SPA separada en React / Next.js
- **Pros:** Interactividad rica del lado cliente y ecosistema moderno de componentes.
- **Contras:** Introduce un segundo stack de build/runtime (Node.js) en producción, requiere gestionar tokens en el navegador (mayor superficie XSS) y se aleja de la preferencia de la cátedra por SSR/MVC en Java.
- **Descartada.**

### Vistas embebidas dentro de `donaciones-service`
- **Pros:** Menos saltos HTTP.
- **Contras:** Viola el desacoplamiento entre capa de presentación y microservicios de negocio.
- **Descartada.**

## Consecuencias
- **Positivas:** Los JWT permanecen en `HttpSession` del servidor (cookie `HttpOnly`, `SameSite=Lax`) sin exponerse a `localStorage`; las 28 vistas comparten un único `layout.html` con sistema de diseño institucional (`#0F766E` teal / `#0284C7` azul); `TrackingVisibilityService` filtra en servidor qué camiones puede ver cada rol; testeable integralmente con MockMvc (`FrontendControllersTest`, 59 tests).
- **Trade-offs:** Las interacciones dinámicas puntuales (tracking en vivo `/api/tracking/flota-en-vivo`, telemetría AJAX del chofer, validación Georef) requieren pequeños endpoints JSON proxy en `frontend-service` y JavaScript ligero.
