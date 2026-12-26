-- Lo que falta saber de un surtido: quién lo preparó y quién lo llevó, lo que llegó de más o no venía, y sus fotos.
-- Son tablas nuevas a propósito: una caja sin actualizar no las pide y sigue sincronizando todo lo demás.
-- En la nube es la migración 20261226190000.
CREATE TABLE surtido_encargados (
    id              TEXT PRIMARY KEY REFERENCES surtidos (id), -- el mismo id del surtido: solo hay uno por surtido
    preparo         TEXT,
    llevo           TEXT,
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);

-- No entra a la existencia de la sucursal hasta que la sede decide.
CREATE TABLE sobrantes_surtido (
    id               TEXT PRIMARY KEY,
    surtido_id       TEXT NOT NULL REFERENCES surtidos (id),
    recepcion_id     TEXT NOT NULL REFERENCES recepciones_surtido (id),
    producto_id      TEXT NOT NULL REFERENCES productos (id),
    cantidad         REAL NOT NULL CHECK (cantidad > 0),
    no_venia         INTEGER NOT NULL CHECK (no_venia IN (0, 1)), -- 1: el producto no estaba en el surtido
    usuario_id       TEXT NOT NULL REFERENCES usuarios (id),
    fecha            TEXT NOT NULL,
    decision         TEXT CHECK (decision IN ('SE_QUEDA', 'REGRESA')), -- nulo: por aclarar
    surtido_nuevo_id TEXT REFERENCES surtidos (id), -- con el que entró a la sucursal, si se quedó
    nota             TEXT,
    resuelto_por     TEXT REFERENCES usuarios (id),
    resuelto_en      TEXT,
    actualizado_en   TEXT NOT NULL,
    sincronizado_en  TEXT
);
CREATE INDEX idx_sobrantes_surtido ON sobrantes_surtido (surtido_id);

-- JPEG chico en base64. Suben a la nube, pero no bajan a las demás cajas: se piden al abrirlas.
CREATE TABLE fotos_surtido (
    id              TEXT PRIMARY KEY,
    surtido_id      TEXT NOT NULL REFERENCES surtidos (id),
    imagen          TEXT NOT NULL,
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    fecha           TEXT NOT NULL,
    sincronizado_en TEXT
);
CREATE INDEX idx_fotos_surtido ON fotos_surtido (surtido_id);

CREATE TRIGGER trg_surtido_encargados_ins AFTER INSERT ON surtido_encargados
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('surtido_encargados', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_surtido_encargados_upd AFTER UPDATE ON surtido_encargados
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'surtido_encargados', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'surtido_encargados' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE TRIGGER trg_sobrantes_surtido_ins AFTER INSERT ON sobrantes_surtido
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('sobrantes_surtido', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_sobrantes_surtido_upd AFTER UPDATE ON sobrantes_surtido
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'sobrantes_surtido', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'sobrantes_surtido' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE TRIGGER trg_fotos_surtido_ins AFTER INSERT ON fotos_surtido
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('fotos_surtido', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;
