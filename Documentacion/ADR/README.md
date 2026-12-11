# Registro de Decisiones de Arquitectura (ADRs) — DonaTrack

Este directorio documenta las **decisiones arquitectónicas significativas** tomadas durante el diseño e implementación de **DonaTrack** (TP Anual DDSI 2026 — UTN.BA), incluyendo el contexto, las alternativas evaluadas y las consecuencias aceptadas.

## Índice de ADRs

| ID | Título | Estado | Fecha |
| :--- | :--- | :---: | :---: |
| [ADR-001](ADR-001-arquitectura-microservicios-multimodulo.md) | Arquitectura de microservicios en monorepo Maven multimódulo | Aceptado | 2026-10 |
| [ADR-002](ADR-002-persistencia-poliglota-postgres-mongodb.md) | Persistencia políglota (PostgreSQL 16 + MongoDB 7) con Flyway | Aceptado | 2026-10 |
| [ADR-003](ADR-003-mensajeria-asincrona-outbox-dlq.md) | Mensajería asíncrona en RabbitMQ con Transactional Outbox, Idempotencia y DLQ | Aceptado | 2026-11 |
| [ADR-004](ADR-004-motor-matchmaking-patron-strategy.md) | Motor de Matchmaking extensible mediante patrón Strategy + Registry | Aceptado | 2026-11 |
| [ADR-005](ADR-005-seguridad-keycloak-jwt-api-gateway.md) | Seguridad centralizada con Keycloak 24 (OIDC/JWKS) y perímetro en API Gateway | Aceptado | 2026-11 |
| [ADR-006](ADR-006-frontend-ssr-thymeleaf-desacoplado.md) | Frontend web desacoplado con Server-Side Rendering (Thymeleaf + Bootstrap + Leaflet) | Aceptado | 2026-11 |
| [ADR-007](ADR-007-logistica-lotes-vrp-callback-asincrono.md) | Planificación logística por lotes (≤ 100) con VRP resiliente y callback asíncrono | Aceptado | 2026-11 |
