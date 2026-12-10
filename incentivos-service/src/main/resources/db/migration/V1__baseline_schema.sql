-- Baseline migration for incentivos_db (idempotent with fresh and existing environments)
DO $$
BEGIN
    IF to_regclass('public.rankings_mensuales') IS NOT NULL THEN
        CREATE INDEX IF NOT EXISTS idx_ranking_anio_mes ON rankings_mensuales (anio, mes, posicion);
    END IF;
END $$;
