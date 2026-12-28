-- Productos que no entran sin fecha de caducidad, productos que una tienda dejó de vender y costo exacto de cada entrada.
-- Son tablas nuevas a propósito: una caja sin actualizar no las pide y sigue sincronizando todo lo demás.
-- En la nube es la migración 20261230090000.
CREATE TABLE productos_con_caducidad (
    id              TEXT PRIMARY KEY REFERENCES productos (id), -- el mismo id del producto
    pide_desde      TEXT, -- nulo: ya no se pide
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);

-- El id sale de la tienda y el producto: dos computadoras nunca lo repiten.
CREATE TABLE suspensiones_sucursal (
    id              TEXT PRIMARY KEY,
    sucursal_id     TEXT NOT NULL REFERENCES sucursales (id),
    producto_id     TEXT NOT NULL REFERENCES productos (id),
    suspendido_en   TEXT, -- nulo: se volvió a vender
    usuario_id      TEXT NOT NULL REFERENCES usuarios (id),
    creado_en       TEXT NOT NULL,
    actualizado_en  TEXT NOT NULL,
    sincronizado_en TEXT
);
CREATE INDEX idx_suspensiones_sucursal ON suspensiones_sucursal (sucursal_id, producto_id);

CREATE TRIGGER trg_productos_con_caducidad_ins AFTER INSERT ON productos_con_caducidad
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('productos_con_caducidad', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_productos_con_caducidad_upd AFTER UPDATE ON productos_con_caducidad
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'productos_con_caducidad', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'productos_con_caducidad' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE TRIGGER trg_suspensiones_sucursal_ins AFTER INSERT ON suspensiones_sucursal
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    VALUES ('suspensiones_sucursal', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now'));
END;

CREATE TRIGGER trg_suspensiones_sucursal_upd AFTER UPDATE ON suspensiones_sucursal
WHEN NEW.sincronizado_en IS OLD.sincronizado_en
BEGIN
    INSERT INTO sync_outbox (tabla, registro_id, operacion, creado_en)
    SELECT 'suspensiones_sucursal', NEW.id, 'UPSERT', strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE NOT EXISTS (SELECT 1 FROM sync_outbox
                      WHERE tabla = 'suspensiones_sucursal' AND registro_id = NEW.id AND enviado_en IS NULL);
END;

CREATE INDEX IF NOT EXISTS idx_compra_detalle_lote ON compra_detalle (lote_id);
CREATE INDEX IF NOT EXISTS idx_surtido_detalle_lote ON surtido_detalle (lote_destino_id);
CREATE INDEX IF NOT EXISTS idx_transformaciones_lote ON transformaciones (lote_destino_id);
CREATE INDEX IF NOT EXISTS idx_devolucion_sucursal_lote ON devolucion_sucursal_detalle (lote_destino_id);
CREATE INDEX IF NOT EXISTS idx_paquetes_armados_lote ON paquetes_armados (lote_id);

-- Cada entrada con su costo sin redondear: 12 piezas de una compra de $1,000 cuestan $83.3333, no $83.33, y al acabarse
-- suman $1,000 exactos. Sale del documento que la creó. Si no dice lo mismo que el lote (lleva envío), vale el del lote.
CREATE VIEW v_lotes AS
SELECT l.*, COALESCE(
    (SELECT d.importe_centavos * 1.0 / d.cantidad_recibida_base FROM compra_detalle d WHERE d.lote_id = l.id
        AND ROUND(d.importe_centavos * 1.0 / d.cantidad_recibida_base) = l.costo_unitario_centavos LIMIT 1),
    (SELECT d.costo_total_centavos * 1.0 / d.cantidad FROM surtido_detalle d WHERE d.lote_destino_id = l.id
        AND ROUND(d.costo_total_centavos * 1.0 / d.cantidad) = l.costo_unitario_centavos LIMIT 1),
    (SELECT t.costo_origen_centavos * 1.0 / t.cantidad_destino FROM transformaciones t WHERE t.lote_destino_id = l.id
        AND ROUND(t.costo_origen_centavos * 1.0 / t.cantidad_destino) = l.costo_unitario_centavos LIMIT 1),
    (SELECT d.costo_centavos * 1.0 / d.cantidad FROM devolucion_sucursal_detalle d WHERE d.lote_destino_id = l.id
        AND ROUND(d.costo_centavos * 1.0 / d.cantidad) = l.costo_unitario_centavos LIMIT 1),
    (SELECT k.costo_centavos * 1.0 / k.cantidad FROM paquetes_armados k WHERE k.lote_id = l.id
        AND ROUND(k.costo_centavos * 1.0 / k.cantidad) = l.costo_unitario_centavos LIMIT 1),
    (SELECT s.costo_total_centavos * 1.0 / s.cantidad FROM aclaraciones_surtido a
        JOIN recepcion_surtido_detalle r ON r.id = a.recepcion_detalle_id
        JOIN surtido_detalle s ON s.lote_destino_id = r.lote_id WHERE a.id = l.referencia_id
        AND ROUND(s.costo_total_centavos * 1.0 / s.cantidad) = l.costo_unitario_centavos LIMIT 1),
    l.costo_unitario_centavos) AS costo_exacto
FROM lotes l;
