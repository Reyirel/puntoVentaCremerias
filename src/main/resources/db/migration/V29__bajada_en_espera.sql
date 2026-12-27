-- Lo que llegó de la nube y todavía no cabe en esta caja: choca con un dato que aquí ya usa otro registro, o le falta
-- el registro del que depende. Se guarda aparte y se vuelve a intentar en cada vuelta, sin detener lo demás.
-- Es solo de esta computadora: no se sincroniza.
CREATE TABLE bajada_en_espera (
    tabla       TEXT NOT NULL,
    registro_id TEXT NOT NULL,
    fila        TEXT NOT NULL,
    motivo      TEXT,
    desde       TEXT NOT NULL,
    PRIMARY KEY (tabla, registro_id)
);

-- Antes, lo repetido se descartaba. Estas tablas se bajan otra vez completas para recuperar lo que se haya perdido.
DELETE FROM config_local WHERE clave IN (
    'nube.bajada.usuarios', 'nube.bajada.categorias', 'nube.bajada.proveedores', 'nube.bajada.productos',
    'nube.bajada.presentaciones', 'nube.bajada.limites_sucursal', 'nube.bajada.metas_sucursal',
    'nube.bajada.nomina_semanal', 'nube.bajada.horarios', 'nube.bajada.ordenes_reabastecimiento',
    'nube.bajada.recepciones_surtido');

-- Un cambio de producto cuya venta se deja en espera: aunque se cierre el sistema, sigue ligado a ella.
ALTER TABLE ventas_espera ADD COLUMN cambio_id TEXT;
