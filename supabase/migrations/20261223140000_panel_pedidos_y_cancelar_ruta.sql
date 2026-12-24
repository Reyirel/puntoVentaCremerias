-- =====================================================================
-- Panel: pedidos a sucursales y cancelar ventas de ruta desde la oficina
--
--   * El chofer ya no cancela ventas en el teléfono: si hubo un error lo
--     corrige la oficina. ruta_cancelar_venta usa la misma lógica que la
--     cancelación del teléfono (la mercancía regresa a los mismos lotes del
--     camión) y queda a nombre del administrador que la hizo.
--   * ruta_pedidos_panel: los surtidos a tiendas que esperan recepción, con
--     qué camión los lleva y si la sucursal ya los recibió.
-- =====================================================================

create function public.ruta_cancelar_venta(p_venta_id uuid, p_motivo text)
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_venta public.ruta_ventas;
    v_admin uuid := privado.usuario_actual();
begin
    if not privado.es_admin() or v_admin is null then
        raise exception 'Solo un administrador puede cancelar una venta de ruta' using errcode = '42501';
    end if;
    if nullif(btrim(p_motivo), '') is null then
        raise exception 'Escribe por qué se cancela' using errcode = '22023';
    end if;
    select * into v_venta from public.ruta_ventas where id = p_venta_id;
    if v_venta.id is null then
        raise exception 'No existe esa venta' using errcode = 'P0002';
    end if;
    if v_venta.estado = 'CANCELADA' then
        return 'YA_CANCELADA';
    end if;
    perform privado.ruta_cancelacion(v_venta.sucursal_id, null,
        jsonb_build_object('venta_id', v_venta.id, 'motivo', btrim(p_motivo), 'autorizada_por', v_admin, 'fecha', now()));
    return 'CANCELADA';
end;
$$;

create function public.ruta_pedidos_panel(p_dias integer default 7)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if not privado.es_admin() then
        raise exception 'Solo el administrador ve los pedidos de todas las sucursales' using errcode = '42501';
    end if;
    return coalesce((
        select jsonb_agg(jsonb_build_object(
                   'id', s.id, 'folio', s.folio, 'fecha', s.fecha, 'notas', s.notas,
                   'sucursal', d.nombre,
                   'productos', (select count(*) from public.surtido_detalle sd where sd.surtido_id = s.id),
                   'ruta', r.nombre, 'tomado_en', t.tomado_en,
                   'recibido_en', rec.fecha, 'con_diferencia', rec.con_diferencia
               ) order by (rec.id is not null), s.fecha desc)
        from public.surtidos s
        join public.sucursales d on d.id = s.sucursal_id
        left join public.ruta_pedidos_tomados t on t.surtido_id = s.id and t.ruta_id is not null
        left join public.sucursales r on r.id = t.ruta_id
        left join lateral (select x.id, x.fecha, x.con_diferencia from public.recepciones_surtido x
                           where x.surtido_id = s.id order by x.fecha limit 1) rec on true
        where s.requiere_recepcion and d.tipo = 'TIENDA' and not d.es_almacen
          and s.fecha > now() - make_interval(days => greatest(1, least(coalesce(p_dias, 7), 60)))
    ), '[]');
end;
$$;

revoke all on function public.ruta_cancelar_venta(uuid, text), public.ruta_pedidos_panel(integer) from public, anon;
grant execute on function public.ruta_cancelar_venta(uuid, text), public.ruta_pedidos_panel(integer) to authenticated;
