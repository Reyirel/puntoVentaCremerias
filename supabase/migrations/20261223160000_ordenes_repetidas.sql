-- =====================================================================
-- Órdenes de reabasto repetidas por varias cajas de la misma sucursal
--
-- Cada caja revisa los mínimos al vender. Si dos computadoras de la
-- sucursal venden el mismo producto antes de verse (cada 10 s, o una sin
-- internet), las dos generan su orden. En cada caja solo cabe una orden
-- pendiente por producto (índice ux_orden_pendiente), así que la central
-- ve una sola y la otra se queda pendiente en la nube y en la caja que la
-- generó, que ya no vuelve a pedir ese producto.
--
-- Aquí la nube las mantiene juntas:
--   * Al atender una orden (aprobada o rechazada), las demás pendientes del
--     mismo producto y sucursal quedan igual (mismo surtido o motivo). Las
--     cajas lo bajan solas porque cambia su sincronizado_en.
--   * Si una orden repetida llega tarde (la caja estuvo sin internet) y la
--     necesidad ya se atendió después de que se generó, entra ya atendida.
-- =====================================================================

create function privado.atender_ordenes_repetidas()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
    if old.estado = 'PENDIENTE' and new.estado <> 'PENDIENTE' then
        update public.ordenes_reabastecimiento o
        set estado = new.estado,
            resuelto_por = new.resuelto_por,
            resuelto_en = new.resuelto_en,
            motivo_rechazo = new.motivo_rechazo,
            surtido_id = new.surtido_id
        where o.sucursal_id = new.sucursal_id
          and o.producto_id = new.producto_id
          and o.id <> new.id
          and o.estado = 'PENDIENTE';
    end if;
    return new;
end;
$$;

create trigger atender_ordenes_repetidas
    after update of estado on public.ordenes_reabastecimiento
    for each row execute function privado.atender_ordenes_repetidas();

create function privado.orden_repetida_atrasada()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_atendida public.ordenes_reabastecimiento%rowtype;
begin
    if new.estado = 'PENDIENTE' then
        select * into v_atendida
        from public.ordenes_reabastecimiento o
        where o.sucursal_id = new.sucursal_id
          and o.producto_id = new.producto_id
          and o.id <> new.id
          and o.estado <> 'PENDIENTE'
          and o.resuelto_en >= new.creado_en
        order by o.resuelto_en desc
        limit 1;
        if found then
            new.estado := v_atendida.estado;
            new.resuelto_por := v_atendida.resuelto_por;
            new.resuelto_en := v_atendida.resuelto_en;
            new.motivo_rechazo := v_atendida.motivo_rechazo;
            new.surtido_id := v_atendida.surtido_id;
        end if;
    end if;
    return new;
end;
$$;

create trigger orden_repetida_atrasada
    before insert on public.ordenes_reabastecimiento
    for each row execute function privado.orden_repetida_atrasada();
