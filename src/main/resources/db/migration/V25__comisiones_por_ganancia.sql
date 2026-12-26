-- Comisiones que son un porcentaje de lo ganado (precio menos costo), de todo o de una categoría.
-- Van aparte de reglas_comision a propósito: una caja sin actualizar no acepta un tipo que no conoce y dejaría de
-- bajar todo lo demás; una tabla nueva ni la pide. En la nube es la migración 20261226170000.
CREATE TABLE comisiones_ganancia (
    id              TEXT PRIMARY KEY,
    folio           TEXT NOT NULL,
    nombre          TEXT NOT NULL,
    porcentaje      REAL NOT NULL CHECK (porcentaje > 0 AND porcentaje <= 100),
    categoria_id    TEXT REFERENCES categorias (id), -- nulo: todos los productos
    periodo         TEXT NOT NULL CHECK (periodo IN ('DIARIO', 'SEMANAL', 'MENSUAL')),
    usuario_id      TEXT REFERENCES usuarios (id),
    sucursal_id     TEXT REFERENCES sucursales (id),
    activo          INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0, 1)),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    eliminado_en    TEXT,
    sincronizado_en TEXT
);

CREATE TRIGGER trg_comisiones_ganancia_ins AFTER INSERT ON comisiones_ganancia
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('comisiones_ganancia', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_comisiones_ganancia_upd AFTER UPDATE ON comisiones_ganancia
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'comisiones_ganancia', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'comisiones_ganancia' AND registro_id = NEW.id AND enviado_en IS NULL);
END;
