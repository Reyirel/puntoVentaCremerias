-- Lo que se le agrega a una comisión: en equipo, por presentación, con tope o que no se junte con otras.
-- Tabla nueva a propósito: una caja sin actualizar no la pide y sigue igual. Sin renglón, la comisión es de cada quien y
-- sin tope. El id es el de la comisión. En la nube es la migración 20270104090000.
CREATE TABLE condiciones_comision (
    id              TEXT PRIMARY KEY,
    presentacion_id TEXT REFERENCES presentaciones (id), -- nulo: cualquier presentación
    reparto         TEXT CHECK (reparto IN ('IGUAL', 'SEGUN_VENTA')), -- nulo: cada quien gana lo suyo
    tope_centavos   INTEGER CHECK (tope_centavos > 0), -- por persona y periodo; nulo: sin tope
    solo_la_mejor   INTEGER NOT NULL DEFAULT 0 CHECK (solo_la_mejor IN (0, 1)),
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);

CREATE TRIGGER trg_condiciones_comision_ins AFTER INSERT ON condiciones_comision
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('condiciones_comision', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_condiciones_comision_upd AFTER UPDATE ON condiciones_comision
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'condiciones_comision', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'condiciones_comision' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

-- Avisos del Inicio que se apagaron. La fecha es vieja para que lo que ya haya en la nube le gane.
INSERT OR IGNORE INTO configuracion_general (clave, valor, actualizado_en)
VALUES ('avisos.apagados', '', '2000-01-01T00:00:00.000Z');
