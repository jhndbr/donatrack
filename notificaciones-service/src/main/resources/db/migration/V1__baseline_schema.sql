-- Baseline migration for notificaciones_db (idempotent)
CREATE INDEX IF NOT EXISTS idx_auditoria_destinatario_ts ON auditorias_notificaciones (destinatario, timestamp DESC);
