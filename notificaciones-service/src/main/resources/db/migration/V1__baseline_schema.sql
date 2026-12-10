-- Baseline migration for notificaciones_db (idempotent with fresh and existing environments)
DO $$
BEGIN
    IF to_regclass('public.auditorias_notificaciones') IS NOT NULL THEN
        CREATE INDEX IF NOT EXISTS idx_auditoria_destinatario_ts ON auditorias_notificaciones (destinatario, timestamp DESC);
    END IF;
END $$;
