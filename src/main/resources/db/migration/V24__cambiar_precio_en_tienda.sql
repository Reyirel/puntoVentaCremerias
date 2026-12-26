-- Cuándo se cambió a mano el precio de lo que ya está en la tienda. Nulo: es el precio del surtido.
-- En la nube es la migración 20261226090000: gana el cambio más nuevo.
ALTER TABLE lote_precios ADD COLUMN cambiado_en TEXT;
