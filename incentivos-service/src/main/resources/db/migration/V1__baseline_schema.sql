-- Baseline migration for incentivos_db (idempotent)
CREATE INDEX IF NOT EXISTS idx_ranking_anio_mes ON rankings_mensuales (anio, mes, posicion);
