-- Cargas de combustible de cada camión. Los camiones viven en la nube, así que aquí se guarda su identificador y su
-- número para mostrarlo sin conexión. En la nube es la migración 20261226230000.
CREATE TABLE cargas_combustible (
    id               TEXT PRIMARY KEY,
    folio            TEXT NOT NULL,
    fecha            TEXT NOT NULL,
    vehiculo_id      TEXT NOT NULL,
    vehiculo         TEXT NOT NULL,
    kilometraje      INTEGER NOT NULL CHECK (kilometraje >= 0),
    litros           REAL NOT NULL CHECK (litros > 0),
    importe_centavos INTEGER NOT NULL CHECK (importe_centavos > 0),
    responsable      TEXT NOT NULL,
    usuario_id       TEXT NOT NULL REFERENCES usuarios (id),
    creado_en        TEXT NOT NULL,
    actualizado_en   TEXT NOT NULL,
    eliminado_en     TEXT,
    sincronizado_en  TEXT
);

CREATE INDEX idx_cargas_combustible_vehiculo ON cargas_combustible (vehiculo_id, fecha);

CREATE TRIGGER trg_cargas_combustible_ins AFTER INSERT ON cargas_combustible
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('cargas_combustible', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_cargas_combustible_upd AFTER UPDATE ON cargas_combustible
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'cargas_combustible', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'cargas_combustible' AND registro_id = NEW.id AND enviado_en IS NULL);
END;
