-- Minutos de tolerancia de cada empleado, días especiales (día libre, vacaciones, otro horario) y accesos que la
-- sede dijo que no. Son tablas nuevas a propósito: una caja sin actualizar no las pide y sigue trabajando igual.
-- En la nube es la migración 20261231090000.
CREATE TABLE tolerancias_horario (
    id              TEXT PRIMARY KEY REFERENCES usuarios (id), -- el mismo id del empleado
    minutos         INTEGER NOT NULL CHECK (minutos BETWEEN 0 AND 60),
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id), -- quién lo puso
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);

-- El id sale del empleado y la fecha: dos computadoras nunca lo repiten.
CREATE TABLE dias_especiales (
    id              TEXT PRIMARY KEY,
    empleado_id     TEXT NOT NULL REFERENCES usuarios (id),
    fecha           TEXT NOT NULL, -- AAAA-MM-DD
    labora          INTEGER NOT NULL CHECK (labora IN (0, 1)), -- 0: no trabaja ese día
    entrada         TEXT,
    salida          TEXT,
    descanso_inicio TEXT,
    descanso_fin    TEXT,
    motivo          TEXT NOT NULL,
    quitado_en      TEXT, -- vuelve a su horario de siempre
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);
CREATE INDEX idx_dias_especiales ON dias_especiales (empleado_id, fecha);

CREATE TABLE rechazos_acceso (
    id              TEXT PRIMARY KEY REFERENCES bloqueos_acceso (id), -- el mismo id del intento
    motivo          TEXT,
    rechazado_en    TEXT NOT NULL,
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);

CREATE TRIGGER trg_tolerancias_horario_ins AFTER INSERT ON tolerancias_horario
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('tolerancias_horario', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_tolerancias_horario_upd AFTER UPDATE ON tolerancias_horario
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'tolerancias_horario', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'tolerancias_horario' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE TRIGGER trg_dias_especiales_ins AFTER INSERT ON dias_especiales
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('dias_especiales', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_dias_especiales_upd AFTER UPDATE ON dias_especiales
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'dias_especiales', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'dias_especiales' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE TRIGGER trg_rechazos_acceso_ins AFTER INSERT ON rechazos_acceso
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('rechazos_acceso', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_rechazos_acceso_upd AFTER UPDATE ON rechazos_acceso
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'rechazos_acceso', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'rechazos_acceso' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

