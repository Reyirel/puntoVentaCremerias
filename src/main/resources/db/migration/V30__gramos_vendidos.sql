-- =====================================================================
-- V30: cuántos gramos se vendieron queda guardado en cada venta.
--
-- Se calculaban con el gramaje que el producto tiene hoy: al corregirlo
-- cambiaban los kilos y los bonos de ventas que ya habían pasado.
-- gramos_netos = gramaje - merma, por unidad base, en el momento de vender.
-- Lo ya vendido se llena con el gramaje de ahora (el de antes no se sabe).
-- =====================================================================

ALTER TABLE venta_detalle ADD COLUMN gramos_netos REAL;

UPDATE venta_detalle
SET gramos_netos = (SELECT MAX(0, COALESCE(p.gramaje_gramos, CASE p.unidad WHEN 'KG' THEN 1000 ELSE 0 END) - p.merma_gramos)
                    FROM productos p WHERE p.id = venta_detalle.producto_id);
