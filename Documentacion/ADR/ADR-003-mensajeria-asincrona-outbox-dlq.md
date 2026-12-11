# ADR-003: Mensajería asíncrona en RabbitMQ con Transactional Outbox, Idempotencia y DLQ

## Estado
Aceptado

## Fecha
2026-11-10

## Contexto
Cuando ocurre un hecho de dominio (ej. se registra o asigna una donación, o se confirma una entrega), múltiples servicios deben reaccionar (`incentivos-service`, `notificaciones-service`, `donaciones-service`). Invocarlos de forma síncrona acoplaría su disponibilidad, degradaría la latencia y expondría al sistema al problema de *dual-write* (commit exitoso en BD pero fallo al publicar en el broker).

## Decisión
Implementar comunicación orientada a eventos sobre **RabbitMQ 3.13** con tres garantías de confiabilidad:
1. **Topología Topic + DLQ:** Exchange principal `donatrack.events.exchange` (`TopicExchange`, JSON vía `Jackson2JsonMessageConverter`) y Dead Letter Exchange `donatrack.dlx` (`DirectExchange`) enrutando mensajes fallidos a `dlq.notificaciones` y `dlq.incentivos`.
2. **Transactional Outbox (`donaciones-service`):** Los eventos se insertan en `outbox_events` dentro de la misma transacción JPA que modifica la entidad. `OutboxPublisher` despacha lotes de 100 eventos cada 2s con reintentos (máx. 3) y purga diaria de eventos publicados >7 días.
3. **Consumidores Idempotentes:** `incentivos-service` (`registros_eventos_procesados`) y `notificaciones-service` (`registros_eventos_notificaciones`) validan claves deterministas únicas antes de aplicar efectos secundarios, descartando duplicados sin alterar el estado.

## Alternativas Consideradas

### Llamadas REST síncronas encadenadas
- **Pros:** Flujo lineal fácil de trazar.
- **Contras:** Fallo en cascada (si SMTP o incentivos cae, fallaría el registro de donación), alta latencia y fuerte acoplamiento temporal.
- **Descartada.**

### Apache Kafka
- **Pros:** Alto throughput y retención de log para event sourcing.
- **Contras:** Mayor consumo de RAM y complejidad operativa para un volumen solidario moderado donde el enrutamiento por topic y DLQ por cola de RabbitMQ resultan más directos.
- **Descartada.**

## Consecuencias
- **Positivas:** Entrega *at-least-once* combinada con idempotencia (*effectively-once*), tolerancia a caídas parciales de servicios y auditoría clara de mensajes muertos en DLQ.
- **Trade-offs:** Consistencia eventual (latencia típica de 2s por polling del Outbox) y mantenimiento de 10 contratos de eventos en `common-dtos`.
