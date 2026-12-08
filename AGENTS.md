# DonaTrack — Agent Guidelines

Proyecto: **DonaTrack** — Sistema de Gestión y Trazabilidad de Donaciones (TP Anual DDSI 2026, UTN.BA).

## Arquitectura y Stack
- **Build & Runtime:** Maven multimódulo, Java 21, Spring Boot 3.2.5, Spring Cloud 2023.0.1, Lombok.
- **Módulos:** `common-dtos`, `donaciones-service`, `logistica-service`, `incentivos-service`, `notificaciones-service`, `api-gateway`, `frontend-service`.
- **Persistencia políglota:**
  - Relacional (PostgreSQL + Spring Data JPA + Flyway) en `donaciones-service`, `incentivos-service` y `notificaciones-service`.
  - Documental NoSQL (MongoDB + Spring Data MongoDB) exclusivamente en `logistica-service`.
- **Mensajería:** RabbitMQ para eventos asíncronos entre `donaciones-service`, `logistica-service`, `incentivos-service` y `notificaciones-service` (con DLQ).
- **Frontend:** `frontend-service` desacoplado con Server-Side Rendering (SSR / MVC).

## Reglas de Dominio Críticas
1. **`Subcategoria`** es la unidad mínima de asignación; la carga múltiple se segmenta en donaciones separadas por subcategoría.
2. **Matchmaking (Patrón Strategy):** Compatibilidad semántica (Levenshtein `chi1`, ratio volumen `chi2`, tipo necesidad `chi3`) + prioridad a subatendidos (factor `alpha` y último trimestre).
3. **Máquina de estados de Donación:** `EN_DEPOSITO -> ASIGNACION_REALIZADA -> LISTA_PARA_ENTREGAR -> EN_TRASLADO -> ENTREGADA` (ramas `ENTREGA_FALLIDA`, `VENCIDA`).
4. **Logística:** Lotes máximos de 100 donaciones al ruteador externo y consumo asíncrono vía callback.
5. **Diagramas:** Los diagramas en `Documentacion/DIAGRAMAS.md` se mantienen en **Mermaid** nativo (o PlantUML cuando la cátedra requiera exportación `.puml`).

## Comandos de Verificación
- Compilar y correr tests: `./mvnw test` (o `./mvnw -pl <modulo> test` para iterar rápido).
- Verificación completa: `./mvnw verify`
- Entorno contenedorizado: `./mvnw-docker` y `docker compose` (ver carpeta `docker/`).

## Flujo de Trabajo y Skills
Este repositorio ya incluye skills especializados en `.agents/skills/` (prioridad sobre los globales) y hereda el plugin global `agent-skills` + skills de documentos.
- **Arquitectura y dominio:** activar `donatrack-architect`, `clean-architecture`, `domain-modeling`, `spring-boot-best-practices`, `effective-java`.
- **Nuevas features o refactors:** usar `spec-first-tdd` / `agent-skills:spec-driven-development` → `agent-skills:incremental-implementation` → `agent-skills:test-driven-development`.
- **Persistencia y Docker:** activar `postgres-expert`, `mongodb`, `docker-compose-patterns`, `streaming-and-messaging-systems`.
- **Bugs y revisión:** usar `agent-skills:debugging-and-error-recovery`, `agent-skills:code-review-and-quality` y `agent-skills:security-and-hardening` antes de cerrar cambios.
- **Entregables académicos / docs:** usar `doc-coauthoring`, `pdf`, `docx` o `pptx` según el formato requerido.
- **No dar por terminada una tarea sin evidencia:** ejecutar tests del módulo afectado y verificar compilación limpia.
