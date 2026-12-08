-- 02-schema-updates.sql
-- Garantiza columnas de borrado logico activo / activa con valor por defecto true

\c donaciones_db;

ALTER TABLE IF EXISTS personas_donantes ADD COLUMN IF NOT EXISTS activo boolean NOT NULL DEFAULT true;
ALTER TABLE IF EXISTS entidades_beneficiarias ADD COLUMN IF NOT EXISTS activo boolean NOT NULL DEFAULT true;
ALTER TABLE IF EXISTS necesidades_materiales ADD COLUMN IF NOT EXISTS activa boolean NOT NULL DEFAULT true;
ALTER TABLE IF EXISTS necesidades_materiales ADD COLUMN IF NOT EXISTS cantidad_recibida double precision NOT NULL DEFAULT 0.0;
ALTER TABLE IF EXISTS medios_contacto DROP CONSTRAINT IF EXISTS medios_contacto_tipo_check;
ALTER TABLE IF EXISTS entidades_beneficiarias DROP CONSTRAINT IF EXISTS entidades_beneficiarias_canal_notificacion_preferido_check;

\c notificaciones_db;
ALTER TABLE IF EXISTS auditorias_notificaciones DROP CONSTRAINT IF EXISTS auditorias_notificaciones_canal_check;
