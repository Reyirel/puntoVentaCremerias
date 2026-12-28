-- =====================================================================
-- V31: de cada registro compartido, la fecha de la versión que esta caja
-- ya le conoce a la nube.
--
-- Se manda junto con cada cambio: si mientras tanto alguien dio de baja a
-- ese empleado o producto en otra computadora, la nube lo sabe y no lo
-- revive. Es solo de esta computadora: no se sincroniza.
-- =====================================================================
CREATE TABLE version_en_nube (
    tabla          TEXT NOT NULL,
    registro_id    TEXT NOT NULL,
    actualizado_en TEXT NOT NULL,
    PRIMARY KEY (tabla, registro_id)
);

INSERT INTO version_en_nube
SELECT 'sucursales', id, actualizado_en FROM sucursales
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'sucursales' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'usuarios', id, actualizado_en FROM usuarios
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'usuarios' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'categorias', id, actualizado_en FROM categorias
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'categorias' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'productos', id, actualizado_en FROM productos
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'productos' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'presentaciones', id, actualizado_en FROM presentaciones
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'presentaciones' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'proveedores', id, actualizado_en FROM proveedores
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'proveedores' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'reglas_precio', id, actualizado_en FROM reglas_precio
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'reglas_precio' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'escalas_precio', id, actualizado_en FROM escalas_precio
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'escalas_precio' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'reglas_comision', id, actualizado_en FROM reglas_comision
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'reglas_comision' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
INSERT INTO version_en_nube
SELECT 'comisiones_ganancia', id, actualizado_en FROM comisiones_ganancia
WHERE actualizado_en IS NOT NULL
  AND id NOT IN (SELECT registro_id FROM sync_outbox WHERE tabla = 'comisiones_ganancia' AND (enviado_en IS NULL OR enviado_en = 'ENVIANDO'));
