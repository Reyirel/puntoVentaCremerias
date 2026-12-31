-- «Lo que se mandó» cuenta los productos de cada surtido y dice de qué pedido salió. Sin estos índices repasaba los
-- renglones de todos los surtidos por cada uno de la lista: con decenas de tiendas tardaba segundos, y cada mes más.
-- No cambia ningún dato, solo cómo se encuentra.
CREATE INDEX idx_surtido_detalle_surtido ON surtido_detalle (surtido_id, producto_id);
CREATE INDEX idx_ordenes_surtido ON ordenes_reabastecimiento (surtido_id) WHERE surtido_id IS NOT NULL;
