-- Lo que ya se le pagó a cada quien: una semana de sueldo o un bono. Mientras está pagado, el sueldo de esa semana no se
-- cambia y el bono se queda en lo que se pagó, aunque después cambie la regla.
-- El id sale de a quién, qué y qué fechas: si dos computadoras marcan el mismo pago, en la nube es uno solo.
-- En la nube es la migración 20261228090000.
CREATE TABLE pagos_personal (
    id               TEXT PRIMARY KEY,
    tipo             TEXT NOT NULL CHECK (tipo IN ('SUELDO', 'BONO')),
    usuario_id       TEXT NOT NULL REFERENCES usuarios (id),
    sucursal_id      TEXT REFERENCES sucursales (id), -- solo en el sueldo
    regla_id         TEXT,                            -- solo en el bono; la regla puede ya no existir
    concepto         TEXT NOT NULL,
    condicion        TEXT,
    periodo          TEXT NOT NULL,
    periodo_inicio   TEXT NOT NULL,
    periodo_fin      TEXT NOT NULL,
    logrado          TEXT,
    importe_centavos INTEGER NOT NULL CHECK (importe_centavos > 0),
    pagado_en        TEXT NOT NULL,
    pagado_por       TEXT NOT NULL REFERENCES usuarios (id),
    creado_en        TEXT NOT NULL,
    actualizado_en   TEXT NOT NULL,
    eliminado_en     TEXT,
    sincronizado_en  TEXT
);

CREATE INDEX idx_pagos_personal_usuario ON pagos_personal (usuario_id, tipo, periodo_inicio);
CREATE INDEX idx_pagos_personal_fin ON pagos_personal (tipo, periodo_fin);

CREATE TRIGGER trg_pagos_personal_ins AFTER INSERT ON pagos_personal
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('pagos_personal', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_pagos_personal_upd AFTER UPDATE ON pagos_personal
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'pagos_personal', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'pagos_personal' AND registro_id = NEW.id AND enviado_en IS NULL);
END;
