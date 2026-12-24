-- Las funciones Edge (vincular-caja, cuentas-app) escriben con el rol de servicio. Los disparadores
-- de usuarios y ruta_personal viven en el esquema privado, y sin permiso de uso ese rol no podía
-- guardar nada en esas tablas ("permission denied for schema privado").
--
-- El rol de servicio ya lee y escribe todas las tablas (se salta RLS); esto solo le deja correr
-- los disparadores. No cambia nada para las cajas, los teléfonos ni el panel web.
grant usage on schema privado to service_role;
grant execute on all functions in schema privado to service_role;
