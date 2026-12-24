-- Al recibir un surtido, cada renglón con diferencia dice por qué: no llegó o
-- llegó dañado en el traslado. En los dos casos sale de la existencia de la
-- sucursal y la central decide qué pasó; el motivo le ayuda a decidir (lo
-- dañado normalmente es pérdida en el traslado). Nulo cuando llegó completo o
-- en recepciones de antes de este cambio (se tratan como «no llegó»).
ALTER TABLE recepcion_surtido_detalle ADD COLUMN motivo TEXT CHECK (motivo IN ('NO_LLEGO', 'DANADO'));
