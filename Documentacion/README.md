# Documentación del Proyecto — DonaTrack

> **Sistema de Gestión y Trazabilidad de Donaciones**  
> **Trabajo Práctico Anual — Diseño de Sistemas de Información (DDSI 2026) · UTN.BA**

Esta carpeta concentra la documentación técnica, funcional, arquitectónica, operativa y de exposición del proyecto **DonaTrack**, sincronizada con la implementación real en Java 21 + Spring Boot 3.2.5.

---

## Mapa de Documentación

### 1. Especificación y Requisitos
| Documento | Contenido | Audiencia Principal |
| :--- | :--- | :--- |
| **[ESPECIFICACION_REQUERIMIENTOS.md](ESPECIFICACION_REQUERIMIENTOS.md)** | Propósito, glosario ubicuo de dominio, actores, matriz de Requerimientos Funcionales (RF-01..RF-16) y No Funcionales (RNF-01..RNF-08) trazados al código. | Cátedra, Analistas, Arquitectos |
| **[CasosDeUsos.md](CasosDeUsos.md)** | Catálogo completo de casos de uso con actores, flujos principales, alternativos y de excepción. | Cátedra, QA, Analistas |
| **[Cátedra Diseño de Sistemas de Información - TP Anual 2026 (L, M, M) .pdf](Cátedra%20Diseño%20de%20Sistemas%20de%20Información%20-%20TP%20Anual%202026%20(L,%20M,%20M)%20.pdf)** | Enunciado oficial de la cátedra DDSI 2026. | Referencia Académica |

### 2. Arquitectura, Diseño y Decisiones Técnicas
| Documento | Contenido | Audiencia Principal |
| :--- | :--- | :--- |
| **[ARQUITECTURA_Y_FUNCIONAMIENTO.md](ARQUITECTURA_Y_FUNCIONAMIENTO.md)** | Arquitectura distribuida de los 7 módulos, seguridad Keycloak/Gateway, motor de matchmaking, máquina de estados, topología RabbitMQ + Outbox, persistencia políglota e integraciones. | Arquitectos, Desarrolladores, Cátedra |
| **[DIAGRAMAS.md](DIAGRAMAS.md)** | Diagramas Mermaid nativos: arquitectura física/lógica, modelo de dominio, DER políglota (PostgreSQL + MongoDB), secuencias de matchmaking/logística/GPS y máquina de estados. | Arquitectos, Desarrolladores, Cátedra |
| **[ADR/README.md](ADR/README.md)** | **7 Architecture Decision Records (ADR-001 a ADR-007)** justificando microservicios multimódulo, persistencia políglota, RabbitMQ + Outbox/DLQ, Strategy en matchmaking, Keycloak/JWKS, Thymeleaf SSR y lotes VRP $\le 100$. | Cátedra, Defensa Oral, Arquitectos |
| **[API_REFERENCE.md](API_REFERENCE.md)** | Catálogo completo de endpoints REST por servicio, queries GraphQL, headers de seguridad/trazabilidad, formato de errores RFC 7807 y los 10 contratos de eventos AMQP. | Desarrolladores, Integradores, QA |

### 3. Operación, Calidad y Uso
| Documento | Contenido | Audiencia Principal |
| :--- | :--- | :--- |
| **[GUIA_DESPLIEGUE_Y_OPERACION.md](GUIA_DESPLIEGUE_Y_OPERACION.md)** | Instalación, consola interactiva (`donatrack.sh`/`donatrack.ps1`), perfiles Docker Compose, variables `.env`, Google SSO, Flyway, observabilidad (Prometheus/Grafana/Mailpit/n8n) y troubleshooting. | DevOps, Desarrolladores, Evaluadores |
| **[ESTRATEGIA_DE_PRUEBAS_Y_CALIDAD.md](ESTRATEGIA_DE_PRUEBAS_Y_CALIDAD.md)** | Pirámide de pruebas, detalle de las **37 clases de test y 287 métodos `@Test`** por módulo, pruebas E2E y pipeline CI/CD en GitHub Actions con JaCoCo. | QA, Cátedra, Desarrolladores |
| **[MANUAL_DE_USUARIO.md](MANUAL_DE_USUARIO.md)** | Manual paso a paso por rol (Visitante, Donante, Beneficiaria, Chofer y Administrador) + guion de demostración end-to-end. | Usuarios Finales, Demostración |

### 4. Presentación para Exposición
| Archivo | Contenido | Audiencia Principal |
| :--- | :--- | :--- |
| **[Presentacion_DonaTrack.pptx](Presentacion_DonaTrack.pptx)** | Presentación ejecutiva y técnica de **14 diapositivas** (formato 16:9) con gráficos nativos, diagramas de arquitectura, métricas reales y **notas del orador** preparadas para la defensa/exposición oral. | Exposición / Defensa Oral |
