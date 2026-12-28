-- Lo que venden los choferes. Se captura en su teléfono y vive en la nube: aquí solo baja, para que cuente en los
-- reportes. No lleva disparadores de sincronización porque nunca se sube desde la caja.
CREATE TABLE ruta_ventas (
    id              TEXT PRIMARY KEY,
    folio           TEXT NOT NULL,
    sucursal_id     TEXT NOT NULL REFERENCES sucursales (id),
    fecha           TEXT NOT NULL,
    total_centavos  INTEGER NOT NULL,
    estado          TEXT NOT NULL,
    sincronizado_en TEXT
);

CREATE INDEX idx_ruta_ventas_sucursal_fecha ON ruta_ventas (sucursal_id, fecha);

CREATE TABLE ruta_venta_detalle (
    id               TEXT PRIMARY KEY,
    venta_id         TEXT NOT NULL REFERENCES ruta_ventas (id),
    producto_id      TEXT NOT NULL REFERENCES productos (id),
    cantidad         REAL NOT NULL,
    cantidad_base    REAL NOT NULL,
    importe_centavos INTEGER NOT NULL,
    sincronizado_en  TEXT
);

CREATE INDEX idx_ruta_venta_detalle_venta ON ruta_venta_detalle (venta_id);

-- Las ventas de las cajas y las de los choferes juntas, para los reportes. El detalle ya trae los datos de su venta:
-- unir después las dos vistas recorre todo y tarda.
CREATE VIEW v_ventas AS
SELECT id, sucursal_id, fecha, total_centavos, estado FROM ventas
UNION ALL
SELECT id, sucursal_id, fecha, total_centavos, estado FROM ruta_ventas;

CREATE VIEW v_venta_detalle AS
SELECT d.id, d.producto_id, d.cantidad, d.cantidad_base, d.gramos_netos, v.sucursal_id, v.fecha, v.estado
FROM venta_detalle d JOIN ventas v ON v.id = d.venta_id
UNION ALL
SELECT d.id, d.producto_id, d.cantidad, d.cantidad_base, NULL, v.sucursal_id, v.fecha, v.estado
FROM ruta_venta_detalle d JOIN ruta_ventas v ON v.id = d.venta_id;
