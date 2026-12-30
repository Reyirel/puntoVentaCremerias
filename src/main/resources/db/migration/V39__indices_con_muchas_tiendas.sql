-- Con decenas de tiendas y camiones, la sede tiene cientos de miles de entradas y millones de movimientos.
--  * Lo de una tienda se buscaba repasando las entradas de todas.
--  * Una columna calculada (milesimas) no se puede leer directo del índice: por cada movimiento se iba también a la
--    tabla. Con la cantidad en el índice basta con él, y sumar todo tarda la séptima parte. Por eso las consultas
--    suman CAST(ROUND(cantidad * 1000) AS INTEGER), que es lo mismo que milesimas.
-- No cambia ningún dato, solo cómo se encuentra.

CREATE INDEX idx_lotes_sucursal ON lotes (sucursal_id);

DROP VIEW v_existencias;
DROP VIEW v_existencias_lote;

DROP INDEX IF EXISTS idx_mov_inv_existencia;
DROP INDEX IF EXISTS idx_mov_inv_lote_existencia;
DROP INDEX IF EXISTS idx_mov_inv_lote;

CREATE INDEX idx_mov_inv_existencia ON movimientos_inventario (sucursal_id, producto_id, cantidad);
CREATE INDEX idx_mov_inv_lote_existencia ON movimientos_inventario (lote_id, cantidad);

CREATE VIEW v_existencias AS
SELECT producto_id, sucursal_id, SUM(CAST(ROUND(cantidad * 1000) AS INTEGER)) / 1000.0 AS existencia
FROM movimientos_inventario
GROUP BY producto_id, sucursal_id;

CREATE VIEW v_existencias_lote AS
SELECT lote_id, SUM(CAST(ROUND(cantidad * 1000) AS INTEGER)) / 1000.0 AS existencia
FROM movimientos_inventario
WHERE lote_id IS NOT NULL
GROUP BY lote_id;
