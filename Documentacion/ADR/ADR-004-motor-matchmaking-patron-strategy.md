# ADR-004: Motor de Matchmaking extensible mediante patrón Strategy + Registry

## Estado
Aceptado

## Fecha
2026-11-12

## Contexto
El negocio exige sugerir asignaciones óptimas entre donaciones en depósito y necesidades activas de la misma `Subcategoria` aplicando distintos criterios matemáticos: compatibilidad semántica/volumétrica/urgencia y equidad histórica hacia entidades subatendidas. Además, los parámetros de ponderación deben poder ajustarse en caliente sin redesplegar el servicio, y debe ser sencillo incorporar nuevos criterios de priorización (por ejemplo, cercanía geográfica) respetando el principio Open/Closed (OCP).

## Decisión
Modelar el motor de matchmaking en `donaciones-service` mediante el **patrón Strategy** (`MatchmakingStrategy`) combinado con un **Registro autodescubierto por Spring** (`MatchmakingStrategyRegistry`):
1. **`CompatibilidadSemanticaStrategy`**:
   $$S_{sem} = a_1 \cdot \chi_1 + a_2 \cdot \chi_2 + a_3 \cdot \chi_3$$
   - $\chi_1$: similitud textual por distancia de Levenshtein normalizada a $[0, 1]$.
   - $\chi_2$: ratio de volumen ($r = \text{donado}/\text{pendiente}$ si $r \le 1$, o $1/r$ si $r > 1$, penalizando sobreasignación).
   - $\chi_3$: urgencia (`1.0` para `EXTRAORDINARIA`, `0.5` para `RECURRENTE`).
   - Invariante de pesos persistida en `configuracion_matchmaking`: $|a_1 + a_2 + a_3 - 1.0| \le 0.001$ (defaults: `0.40 / 0.40 / 0.20`).
2. **`PrioridadSubatendidosStrategy`**:
   $$S_{sub} = \frac{1}{1 + \alpha \cdot N}$$
   - $\alpha$ configurable (default `0.10`) y $N$ calculado dinámicamente como entregas confirmadas (`ENTREGADA`) en los últimos 90 días.
3. **`MatchmakingService`**: calcula el Top 10 de cada estrategia y expone explícitamente `coincidenciasDestacadas` (intersección de ambos Top 10) para asistir la decisión humana o batch.

## Alternativas Consideradas

### Lógica condicional monolítica (`if/else` en `MatchmakingService`)
- **Pros:** Menor cantidad de clases iniciales.
- **Contras:** Viola OCP y SRP; dificulta el testing aislado de cada fórmula y la incorporación de futuras estrategias.
- **Descartada.**

### Motor de reglas externo (Drools / servicio ML en Python)
- **Pros:** Reglas declarativas complejas.
- **Contras:** Sobreingeniería para fórmulas matemáticas deterministas bien acotadas; agrega un runtime adicional.
- **Descartada.**

## Consecuencias
- **Positivas:** Agregar una nueva estrategia solo requiere implementar `MatchmakingStrategy` y anotarla como `@Component`; cada estrategia se testea de forma pura y unitaria (`MatchmakingStrategyTest`, `Fase3MatchmakingTest`); pesos modificables vía `PUT /api/v1/donaciones/matchmaking/config`.
- **Trade-offs:** Requiere garantizar la existencia del registro singleton `configuracion_matchmaking (id=1)` al iniciar.
