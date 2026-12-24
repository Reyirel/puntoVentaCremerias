-- Índices para que las existencias y las ventas por sucursal se calculen rápido aunque haya
-- años de movimientos. No cambian ningún dato: solo cómo los busca la base.
--
-- Medido con 2 millones de movimientos (unos dos años de 22 sucursales):
--   existencias de una sucursal (caja, inventario, avisos)   442 ms  ->   9 ms
--   existencias de todos los lotes                          10.8 s   -> 0.2 s

-- Incluye la cantidad para que la suma salga del índice sin leer la tabla.
CREATE INDEX IF NOT EXISTS idx_mov_inv_existencia
    ON movimientos_inventario (sucursal_id, producto_id, cantidad);

CREATE INDEX IF NOT EXISTS idx_mov_inv_lote_existencia
    ON movimientos_inventario (lote_id, cantidad);

-- Lo más vendido, indicadores y productos sin venta filtran por sucursal y fecha.
CREATE INDEX IF NOT EXISTS idx_ventas_sucursal_fecha
    ON ventas (sucursal_id, fecha);
