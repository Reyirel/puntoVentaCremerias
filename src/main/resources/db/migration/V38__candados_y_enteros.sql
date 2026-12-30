-- =====================================================================
-- V38: lo guardado ya no se puede cambiar, y la mercancía se suma en enteros
--
-- 1. Candados. Hasta ahora solo el programa cuidaba que nadie cambiara una
--    venta o un corte: con una falla del programa, o abriendo el archivo con
--    otro, sí se podía. Ahora la base lo rechaza. Se corrige como siempre:
--    cancelando, devolviendo o registrando otro movimiento.
--      * Lo que sí cambia después: cancelar una venta, ligar un cambio a su
--        venta nueva, y a qué producto o persona apunta cuando se une lo que
--        se dio de alta dos veces (ver Repetidos).
--      * Un corte que baja de la nube (trae otro «sincronizado_en») sí entra:
--        si se cerró en dos computadoras, todas quedan con el mismo.
--      * Al conectar una caja nueva se cambia todo lo que tenía por lo de la
--        nube: CajaNueva abre los candados con la clave «candados.abiertos» y
--        los cierra en la misma transacción.
-- 2. Enteros. Sumar miles de decimales junta errores muy pequeños que había
--    que redondear. «milesimas» es la cantidad en enteros (gramos en lo que va
--    por kilo; una pieza son 1000): con ella se suman las existencias, exactas.
--    La cantidad de siempre se queda igual, que es la que conoce la nube.
-- =====================================================================

CREATE TRIGGER candado_ventas_upd BEFORE UPDATE ON ventas
WHEN (NEW.folio IS NOT OLD.folio
        OR NEW.turno_id IS NOT OLD.turno_id
        OR NEW.sucursal_id IS NOT OLD.sucursal_id
        OR NEW.dispositivo_id IS NOT OLD.dispositivo_id
        OR substr(NEW.fecha, 1, 19) IS NOT substr(OLD.fecha, 1, 19)
        OR ROUND(NEW.articulos, 3) IS NOT ROUND(OLD.articulos, 3)
        OR NEW.total_centavos IS NOT OLD.total_centavos
        OR NEW.pagado_centavos IS NOT OLD.pagado_centavos
        OR NEW.cambio_centavos IS NOT OLD.cambio_centavos
        OR (OLD.estado = 'CANCELADA' AND NEW.estado <> 'CANCELADA'))
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La venta ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_ventas_del BEFORE DELETE ON ventas
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La venta ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_venta_detalle_upd BEFORE UPDATE ON venta_detalle
WHEN (NEW.venta_id IS NOT OLD.venta_id
        OR NEW.renglon IS NOT OLD.renglon
        OR NEW.descripcion IS NOT OLD.descripcion
        OR ROUND(NEW.cantidad, 3) IS NOT ROUND(OLD.cantidad, 3)
        OR ROUND(NEW.cantidad_base, 3) IS NOT ROUND(OLD.cantidad_base, 3)
        OR NEW.precio_unitario_centavos IS NOT OLD.precio_unitario_centavos
        OR NEW.importe_centavos IS NOT OLD.importe_centavos)
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La venta ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_venta_detalle_del BEFORE DELETE ON venta_detalle
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La venta ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_venta_pagos_upd BEFORE UPDATE ON venta_pagos
WHEN (NEW.venta_id IS NOT OLD.venta_id
        OR NEW.metodo IS NOT OLD.metodo
        OR NEW.monto_centavos IS NOT OLD.monto_centavos
        OR NEW.recibido_centavos IS NOT OLD.recibido_centavos)
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La venta ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_venta_pagos_del BEFORE DELETE ON venta_pagos
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La venta ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_movimientos_inventario_upd BEFORE UPDATE ON movimientos_inventario
WHEN (NEW.sucursal_id IS NOT OLD.sucursal_id
        OR NEW.tipo IS NOT OLD.tipo
        OR ROUND(NEW.cantidad, 3) IS NOT ROUND(OLD.cantidad, 3)
        OR NEW.referencia_id IS NOT OLD.referencia_id
        OR substr(NEW.fecha, 1, 19) IS NOT substr(OLD.fecha, 1, 19))
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Un movimiento de mercancía no se cambia ni se borra: se registra otro que lo corrija.');
END;

CREATE TRIGGER candado_movimientos_inventario_del BEFORE DELETE ON movimientos_inventario
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Un movimiento de mercancía no se cambia ni se borra: se registra otro que lo corrija.');
END;

CREATE TRIGGER candado_movimientos_caja_upd BEFORE UPDATE ON movimientos_caja
WHEN (NEW.turno_id IS NOT OLD.turno_id
        OR NEW.tipo IS NOT OLD.tipo
        OR NEW.monto_centavos IS NOT OLD.monto_centavos
        OR NEW.concepto IS NOT OLD.concepto
        OR substr(NEW.fecha, 1, 19) IS NOT substr(OLD.fecha, 1, 19))
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Un movimiento de la caja no se cambia ni se borra: se registra otro que lo corrija.');
END;

CREATE TRIGGER candado_movimientos_caja_del BEFORE DELETE ON movimientos_caja
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Un movimiento de la caja no se cambia ni se borra: se registra otro que lo corrija.');
END;

CREATE TRIGGER candado_movimientos_credito_upd BEFORE UPDATE ON movimientos_credito
WHEN (NEW.folio IS NOT OLD.folio
        OR NEW.sucursal_id IS NOT OLD.sucursal_id
        OR NEW.tipo IS NOT OLD.tipo
        OR NEW.monto_centavos IS NOT OLD.monto_centavos
        OR substr(NEW.fecha, 1, 19) IS NOT substr(OLD.fecha, 1, 19))
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Un movimiento de la cuenta no se cambia ni se borra: se registra otro que lo corrija.');
END;

CREATE TRIGGER candado_movimientos_credito_del BEFORE DELETE ON movimientos_credito
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Un movimiento de la cuenta no se cambia ni se borra: se registra otro que lo corrija.');
END;

CREATE TRIGGER candado_mermas_upd BEFORE UPDATE ON mermas
WHEN (NEW.folio IS NOT OLD.folio
        OR NEW.sucursal_id IS NOT OLD.sucursal_id
        OR ROUND(NEW.cantidad, 3) IS NOT ROUND(OLD.cantidad, 3)
        OR NEW.costo_centavos IS NOT OLD.costo_centavos
        OR substr(NEW.fecha, 1, 19) IS NOT substr(OLD.fecha, 1, 19))
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Una merma no se cambia ni se borra: se registra otro movimiento que la corrija.');
END;

CREATE TRIGGER candado_mermas_del BEFORE DELETE ON mermas
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Una merma no se cambia ni se borra: se registra otro movimiento que la corrija.');
END;

CREATE TRIGGER candado_devoluciones_venta_upd BEFORE UPDATE ON devoluciones_venta
WHEN (NEW.folio IS NOT OLD.folio
        OR NEW.venta_id IS NOT OLD.venta_id
        OR NEW.sucursal_id IS NOT OLD.sucursal_id
        OR NEW.turno_id IS NOT OLD.turno_id
        OR NEW.tipo IS NOT OLD.tipo
        OR NEW.metodo_reembolso IS NOT OLD.metodo_reembolso
        OR NEW.reembolso_centavos IS NOT OLD.reembolso_centavos
        OR substr(NEW.fecha, 1, 19) IS NOT substr(OLD.fecha, 1, 19))
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La devolución ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_devoluciones_venta_del BEFORE DELETE ON devoluciones_venta
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La devolución ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_devolucion_venta_detalle_upd BEFORE UPDATE ON devolucion_venta_detalle
WHEN (NEW.devolucion_id IS NOT OLD.devolucion_id
        OR NEW.venta_detalle_id IS NOT OLD.venta_detalle_id
        OR ROUND(NEW.cantidad, 3) IS NOT ROUND(OLD.cantidad, 3)
        OR ROUND(NEW.cantidad_base, 3) IS NOT ROUND(OLD.cantidad_base, 3)
        OR NEW.importe_centavos IS NOT OLD.importe_centavos
        OR NEW.estado_producto IS NOT OLD.estado_producto
        OR NEW.costo_centavos IS NOT OLD.costo_centavos)
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La devolución ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_devolucion_venta_detalle_del BEFORE DELETE ON devolucion_venta_detalle
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'La devolución ya está guardada: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_bitacora_upd BEFORE UPDATE ON bitacora
WHEN (NEW.folio IS NOT OLD.folio
        OR substr(NEW.fecha, 1, 19) IS NOT substr(OLD.fecha, 1, 19)
        OR NEW.accion IS NOT OLD.accion
        OR NEW.descripcion IS NOT OLD.descripcion)
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'El historial no se cambia ni se borra.');
END;

CREATE TRIGGER candado_bitacora_del BEFORE DELETE ON bitacora
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'El historial no se cambia ni se borra.');
END;

CREATE TRIGGER candado_turnos_caja_upd BEFORE UPDATE ON turnos_caja
WHEN OLD.estado = 'CERRADO' AND NEW.sincronizado_en IS OLD.sincronizado_en
    AND (NEW.estado IS NOT OLD.estado
        OR NEW.sucursal_id IS NOT OLD.sucursal_id
        OR NEW.dispositivo_id IS NOT OLD.dispositivo_id
        OR substr(NEW.abierto_en, 1, 19) IS NOT substr(OLD.abierto_en, 1, 19)
        OR substr(NEW.cerrado_en, 1, 19) IS NOT substr(OLD.cerrado_en, 1, 19)
        OR NEW.fondo_inicial_centavos IS NOT OLD.fondo_inicial_centavos
        OR NEW.efectivo_esperado_centavos IS NOT OLD.efectivo_esperado_centavos
        OR NEW.efectivo_contado_centavos IS NOT OLD.efectivo_contado_centavos
        OR NEW.diferencia_centavos IS NOT OLD.diferencia_centavos
        OR NEW.notas_cierre IS NOT OLD.notas_cierre)
    AND NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'El corte ya está hecho: no se puede cambiar ni borrar.');
END;

CREATE TRIGGER candado_turnos_caja_del BEFORE DELETE ON turnos_caja
WHEN NOT EXISTS (SELECT 1 FROM config_local WHERE clave = 'candados.abiertos')
BEGIN
    SELECT RAISE(ABORT, 'Un turno de caja no se borra.');
END;

-- ---------------------------------------------------------------------
-- Existencias en enteros
-- ---------------------------------------------------------------------

DROP VIEW v_existencias;
DROP VIEW v_existencias_lote;

ALTER TABLE movimientos_inventario
    ADD COLUMN milesimas INTEGER GENERATED ALWAYS AS (CAST(ROUND(cantidad * 1000) AS INTEGER)) VIRTUAL;

DROP INDEX idx_mov_inv_existencia;
DROP INDEX idx_mov_inv_lote_existencia;

CREATE INDEX idx_mov_inv_existencia ON movimientos_inventario (sucursal_id, producto_id, milesimas);
CREATE INDEX idx_mov_inv_lote_existencia ON movimientos_inventario (lote_id, milesimas);

CREATE VIEW v_existencias AS
SELECT producto_id, sucursal_id, SUM(milesimas) / 1000.0 AS existencia
FROM movimientos_inventario
GROUP BY producto_id, sucursal_id;

CREATE VIEW v_existencias_lote AS
SELECT lote_id, SUM(milesimas) / 1000.0 AS existencia
FROM movimientos_inventario
WHERE lote_id IS NOT NULL
GROUP BY lote_id;
