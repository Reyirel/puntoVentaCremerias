-- Las sucursales pueden ser tiendas (con caja de escritorio) o rutas (camiones
-- que venden con la app del teléfono). El tipo lo decide la nube: baja con las
-- sucursales y la caja nunca lo sube.
--
-- En escritorio sirve para:
--   * no dejar entrar a una caja con un usuario de ruta;
--   * no mostrar las rutas en indicadores y avisos de venta (sus ventas viven
--     en la nube, en ruta_ventas, y se ven en el panel web).
-- El almacén sí sigue viendo las rutas para surtirlas.
ALTER TABLE sucursales ADD COLUMN tipo TEXT NOT NULL DEFAULT 'TIENDA' CHECK (tipo IN ('TIENDA', 'RUTA'));

-- Vuelve a bajar todas las sucursales para que las rutas que ya estaban en esta
-- caja traigan su tipo.
DELETE FROM config_local WHERE clave = 'nube.bajada.sucursales';
