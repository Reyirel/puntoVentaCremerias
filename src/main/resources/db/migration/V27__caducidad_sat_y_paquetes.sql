-- Caducidad de cada entrada, clave del SAT de cada producto y productos armados con varios componentes.
-- Son tablas nuevas a propósito: una caja sin actualizar no las pide y sigue sincronizando todo lo demás.
-- En la nube es la migración 20261226210000.
CREATE TABLE caducidades_lote (
    id              TEXT PRIMARY KEY REFERENCES lotes (id), -- el mismo id de la entrada: solo tiene una fecha
    caduca_el       TEXT, -- AAAA-MM-DD; nulo: se le quitó la fecha
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);
CREATE INDEX idx_caducidades_lote_fecha ON caducidades_lote (caduca_el);

CREATE TABLE claves_sat (
    id              TEXT PRIMARY KEY REFERENCES productos (id), -- el mismo id del producto
    clave           TEXT, -- clave de producto o servicio del SAT (8 dígitos); nulo: se le quitó
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);

-- Qué lleva cada paquete. El id sale del paquete y el componente: dos cajas nunca lo repiten.
CREATE TABLE componentes_paquete (
    id              TEXT PRIMARY KEY,
    paquete_id      TEXT NOT NULL REFERENCES productos (id),
    componente_id   TEXT NOT NULL REFERENCES productos (id),
    cantidad        REAL NOT NULL CHECK (cantidad > 0), -- en la unidad del componente, para un paquete
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    eliminado_en    TEXT,
    sincronizado_en TEXT
);
CREATE INDEX idx_componentes_paquete ON componentes_paquete (paquete_id);

CREATE TABLE paquetes_armados (
    id              TEXT PRIMARY KEY,
    folio           TEXT NOT NULL UNIQUE,
    paquete_id      TEXT NOT NULL REFERENCES productos (id),
    cantidad        INTEGER NOT NULL CHECK (cantidad > 0),
    costo_centavos  INTEGER NOT NULL CHECK (costo_centavos >= 0),
    lote_id         TEXT NOT NULL REFERENCES lotes (id),
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    fecha           TEXT NOT NULL,
    sincronizado_en TEXT
);

CREATE TRIGGER trg_caducidades_lote_ins AFTER INSERT ON caducidades_lote
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('caducidades_lote', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_caducidades_lote_upd AFTER UPDATE ON caducidades_lote
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'caducidades_lote', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'caducidades_lote' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE TRIGGER trg_claves_sat_ins AFTER INSERT ON claves_sat
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('claves_sat', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_claves_sat_upd AFTER UPDATE ON claves_sat
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'claves_sat', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'claves_sat' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE TRIGGER trg_componentes_paquete_ins AFTER INSERT ON componentes_paquete
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('componentes_paquete', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_componentes_paquete_upd AFTER UPDATE ON componentes_paquete
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'componentes_paquete', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'componentes_paquete' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE TRIGGER trg_paquetes_armados_ins AFTER INSERT ON paquetes_armados
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('paquetes_armados', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;
