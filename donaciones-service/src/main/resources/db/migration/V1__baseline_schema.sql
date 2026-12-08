-- Baseline migration for donaciones_db (idempotent with existing environments)
ALTER TABLE IF EXISTS entidades_beneficiarias
    ADD COLUMN IF NOT EXISTS canal_notificacion_preferido VARCHAR(20) DEFAULT 'EMAIL',
    ADD COLUMN IF NOT EXISTS contacto_preferido VARCHAR(255),
    ADD COLUMN IF NOT EXISTS version BIGINT DEFAULT 0;

ALTER TABLE IF EXISTS outbox_events
    ADD COLUMN IF NOT EXISTS version BIGINT DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_outbox_status_created ON outbox_events (status, created_at);
