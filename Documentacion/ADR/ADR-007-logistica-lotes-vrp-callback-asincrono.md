# ADR-007: Planificación logística por lotes (≤ 100) con VRP resiliente y callback asíncrono

## Estado
Aceptado

## Fecha
2026-11-15

## Contexto
El optimizador externo de rutas (VRP — *Vehicle Routing Problem*) impone dos restricciones operativas críticas:
1. Acepta como máximo **100 donaciones por solicitud**.
2. El cálculo de rutas óptimas es computacionalmente costoso y se resuelve de manera **asíncrona**, devolviendo el resultado a un endpoint de *callback*.

Adicionalmente, en entornos de desarrollo o demostración, el servicio VRP externo puede no estar disponible.

## Decisión
Implementar en `logistica-service` (`:8083`):
1. **Particionado estricto de lotes (`TAMANIO_MAXIMO_LOTE = 100`)** en `PlanificacionRutasServiceImpl`, reincorporando primero las donaciones que quedaron sin asignar en corridas anteriores (`donaciones_pendientes_lote`).
2. **Cliente resiliente con fallback (`ResilientRutaOptimizerClient`, `@Primary`)**: delega en `HttpVrpOptimizerClient` cuando `donatrack.vrp.http-enabled=true` enviando `callbackUrl` (`/api/v1/logistica/rutas/callback`), y cae automáticamente en `MockVrpOptimizerClient` ante indisponibilidad o modo local.
3. **Webhook callback idempotente (`POST /api/v1/logistica/rutas/callback`)**: deduplica por `loteId`, enriquece paradas vía `donaciones-service`, persiste documentos `Ruta` y `Entrega` en MongoDB, actualiza masivamente las donaciones a `LISTA_PARA_ENTREGAR` (`PUT /api/v1/donaciones/bulk-estado`) y registra las no ruteadas en `donaciones_pendientes_lote`.
4. **Regla de entrega verificada ("Camión en Puerta")**: la confirmación por parte de la entidad beneficiaria se bloquea con `409 Conflict` hasta que el chofer registre `POST /api/v1/logistica/entregas/donacion/{id}/arribo` (`etapaOperativa = EN_PUERTA_SEDE`).

## Alternativas Consideradas

### Invocación síncrona esperando respuesta del VRP
- **Pros:** Flujo secuencial simple.
- **Contras:** Excede timeouts HTTP (`10s` en Gateway), bloquea hilos del servidor y viola la consigna explícita de callback asíncrono.
- **Descartada.**

### Enviar todas las donaciones pendientes en una sola llamada
- **Pros:** Menor cantidad de lotes.
- **Contras:** Viola la restricción máxima de 100 donaciones por solicitud del optimizador externo.
- **Descartada.**

## Consecuencias
- **Positivas:** Cumplimiento estricto del tope de 100 donaciones, resiliencia ante caídas del optimizador externo, idempotencia frente a reintentos del webhook y garantía de trazabilidad física en entregas.
- **Trade-offs:** Las donaciones recién asignadas permanecen en `ASIGNACION_REALIZADA` hasta la siguiente corrida del scheduler (o disparo manual del chofer/admin) y la llegada del callback.
