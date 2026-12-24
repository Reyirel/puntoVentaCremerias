-- Motivo de cada diferencia al recibir un surtido: no llegó o llegó dañado en
-- el traslado (lo captura la sucursal; la central lo ve al aclarar). Las cajas
-- que aún no lo mandan siguen funcionando: subir_cambios ignora las columnas
-- que no vienen en la fila.
alter table public.recepcion_surtido_detalle
    add column if not exists motivo text check (motivo in ('NO_LLEGO', 'DANADO'));
