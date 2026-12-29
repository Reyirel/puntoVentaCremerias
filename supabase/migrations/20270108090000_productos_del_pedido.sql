-- El panel decía «28 productos» de un pedido de 25: los que salen de dos entradas del almacén llevan dos
-- renglones y se contaban dos veces. Solo cambia esa cuenta; lo demás es igual a 20270102090000.

create or replace function public.ruta_pedidos_panel(p_dias integer default 7)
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
                   'sucursal', d.nombre, 'para_vender', d.tipo = 'RUTA',
                   'productos', (select count(distinct sd.producto_id) from public.surtido_detalle sd where sd.surtido_id = s.id),
                   'ruta', case when d.tipo = 'RUTA' then d.nombre else r.nombre end, 'tomado_en', t.tomado_en,
                   'carga', (select jsonb_build_object('id', k.id, 'estado', k.estado, 'revisada_en', k.revisada_en,
                                                       'chofer', u.nombre_completo, 'nota', k.nota,
                                                       'diferencias', (select coalesce(jsonb_agg(x), '[]') from jsonb_array_elements(k.renglones) x
                                                                       where (x ->> 'cargada')::numeric < (x ->> 'pedida')::numeric
                                                                          or (x ->> 'caducado')::boolean))
                             from public.ruta_cargas k join public.usuarios u on u.id = k.chofer_id
                             where k.surtido_id = s.id and k.estado <> 'REEMPLAZADA'),
                   'fallo', (select jsonb_build_object('motivo', e.motivo, 'fecha', e.fecha)
                             from public.ruta_entregas_fallidas e
                             where e.surtido_id = s.id order by e.fecha desc limit 1),
                   'recibido_en', rec.fecha, 'con_diferencia', rec.con_diferencia
               ) order by (rec.id is not null), s.fecha desc)
        from public.surtidos s
        join public.sucursales d on d.id = s.sucursal_id
        left join public.ruta_pedidos_tomados t on t.surtido_id = s.id and t.ruta_id is not null
        left join public.sucursales r on r.id = t.ruta_id
        left join lateral (select x.id, x.fecha, x.con_diferencia from public.recepciones_surtido x
                           where x.surtido_id = s.id order by x.fecha limit 1) rec on true
        where s.requiere_recepcion and d.tipo in ('TIENDA', 'RUTA') and not d.es_almacen
          and not exists (select 1 from public.cancelaciones_surtido k where k.surtido_id = s.id)
          and s.fecha > now() - make_interval(days => greatest(1, least(coalesce(p_dias, 7), 60)))
    ), '[]');
end;
$$;

revoke all on function public.ruta_pedidos_panel(integer) from public, anon;
grant execute on function public.ruta_pedidos_panel(integer) to authenticated;
