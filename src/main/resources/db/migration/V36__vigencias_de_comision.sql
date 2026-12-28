-- Desde y hasta cuándo vale cada comisión. Tabla nueva a propósito: una caja sin actualizar no la pide y sigue igual.
-- El id es el de la comisión, de reglas_comision o de comisiones_ganancia. En la nube es la migración 20270101090000.
CREATE TABLE vigencias_comision (
    id              TEXT PRIMARY KEY,
    desde           TEXT, -- AAAA-MM-DD; nulo: desde siempre
    hasta           TEXT, -- nulo: sin fecha final
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT,
    CHECK (desde IS NULL OR hasta IS NULL OR desde <= hasta)
);

CREATE TRIGGER trg_vigencias_comision_ins AFTER INSERT ON vigencias_comision
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('vigencias_comision', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_vigencias_comision_upd AFTER UPDATE ON vigencias_comision
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'vigencias_comision', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'vigencias_comision' AND registro_id = NEW.id AND enviado_en IS NULL);
END;
