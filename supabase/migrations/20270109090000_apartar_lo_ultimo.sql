-- =====================================================================
-- Dos cajas de una tienda ya no venden la misma última pieza
--
-- Cada caja cobra con su propia base y se pone al día cada pocos segundos:
-- en ese hueco dos cajas podían vender lo mismo. Ahora, cuando de un
-- producto queda poco y la tienda usa más de una caja, la caja lo aparta
-- aquí antes de abrir el cobro. Van de una en una por tienda.
--
--   * Cuenta lo que dice la nube, más lo que esa caja todavía no sube
--     («por_subir», con signo), menos lo que otras cajas están cobrando.
--   * Lo apartado se olvida cuando su venta ya subió, al soltarlo o a los 3
--     minutos: si una caja se apaga a medio cobro no detiene a las demás.
--   * «sin_senal»: otras cajas con turno abierto que no han avisado en 2
--     minutos. Pudieron vender sin internet: la caja pregunta a la persona.
--
-- Una caja sin internet no llega aquí: pregunta y sigue cobrando.
-- Las cajas sin actualizar siguen igual que antes.
-- =====================================================================

create table public.mercancia_apartada (
    venta_id       uuid not null,
    producto_id    uuid not null references public.productos (id) on delete cascade,
    sucursal_id    uuid not null references public.sucursales (id) on delete cascade,
    dispositivo_id uuid not null references public.dispositivo (id) on delete cascade,
    cantidad       numeric(14, 3) not null check (cantidad > 0),
    vence_en       timestamptz not null,
    primary key (venta_id, producto_id)
);

create index idx_mercancia_apartada_sucursal on public.mercancia_apartada (sucursal_id, producto_id);

-- Sin políticas: nadie la lee ni la escribe directo, solo con las funciones de abajo.
alter table public.mercancia_apartada enable row level security;
revoke all on public.mercancia_apartada from public, anon, authenticated;

-- p_lineas: [{"producto": uuid, "cantidad": 1, "por_subir": -2}, …], en unidad base.
-- Devuelve {"apartado": bool, "faltan": [{"producto", "hay", "otra"}], "sin_senal": ["Caja 2"]}.
create function public.apartar_mercancia(p_venta uuid, p_sucursal uuid, p_dispositivo uuid, p_lineas jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_linea     record;
    v_hay       numeric;
    v_otras     numeric;
    v_otra      text;
    v_faltan    jsonb := '[]';
    v_sin_senal jsonb;
begin
    if not exists (select 1 from public.dispositivo d
                   where d.id = p_dispositivo and d.auth_user_id = auth.uid() and d.activo) then
        raise exception 'Esta cuenta no corresponde a la caja %', p_dispositivo using errcode = '42501';
    end if;

    -- Una caja a la vez por tienda: así dos no apartan lo mismo en el mismo instante.
    perform pg_advisory_xact_lock(hashtextextended('mercancia:' || p_sucursal::text, 0));

    delete from public.mercancia_apartada a
    where a.sucursal_id = p_sucursal
      and (a.venta_id = p_venta or a.vence_en <= now()
           or exists (select 1 from public.movimientos_inventario m
                      where m.referencia_id = a.venta_id and m.producto_id = a.producto_id));

    for v_linea in
        select (l ->> 'producto')::uuid as producto, sum((l ->> 'cantidad')::numeric) as cantidad,
               max(coalesce((l ->> 'por_subir')::numeric, 0)) as por_subir
        from jsonb_array_elements(p_lineas) l group by 1
    loop
        select coalesce(sum(m.cantidad), 0) into v_hay
        from public.movimientos_inventario m
        where m.sucursal_id = p_sucursal and m.producto_id = v_linea.producto
          -- Igual que en la caja: ni lo caducado ni lo que viene en camino se puede vender.
          and not exists (select 1 from public.caducidades_lote k
                          where k.id = m.lote_id and k.caduca_el < (now() at time zone 'America/Mexico_City')::date)
          and not exists (select 1 from public.lotes l join public.surtidos s on s.id = l.referencia_id
                          where l.id = m.lote_id and l.origen = 'SURTIDO' and s.requiere_recepcion
                            and not exists (select 1 from public.recepciones_surtido r where r.surtido_id = s.id)
                            and not exists (select 1 from public.cancelaciones_surtido x where x.surtido_id = s.id));

        select coalesce(sum(a.cantidad), 0), min(d.nombre) into v_otras, v_otra
        from public.mercancia_apartada a
        join public.dispositivo d on d.id = a.dispositivo_id
        where a.sucursal_id = p_sucursal and a.producto_id = v_linea.producto and a.dispositivo_id <> p_dispositivo;

        v_hay := v_hay + v_linea.por_subir - v_otras;
        if v_hay < v_linea.cantidad then
            v_faltan := v_faltan || jsonb_build_object('producto', v_linea.producto, 'hay', greatest(v_hay, 0),
                                                       'otra', v_otra);
        end if;
    end loop;

    if jsonb_array_length(v_faltan) = 0 then
        insert into public.mercancia_apartada (venta_id, producto_id, sucursal_id, dispositivo_id, cantidad, vence_en)
        select p_venta, (l ->> 'producto')::uuid, p_sucursal, p_dispositivo, sum((l ->> 'cantidad')::numeric),
               now() + interval '3 minutes'
        from jsonb_array_elements(p_lineas) l group by 2;
    end if;

    select coalesce(jsonb_agg(distinct d.nombre), '[]') into v_sin_senal
    from public.turnos_caja t
    join public.dispositivo d on d.id = t.dispositivo_id
    left join public.estado_cajas e on e.dispositivo_id = d.id
    where t.sucursal_id = p_sucursal and t.estado = 'ABIERTO' and d.activo and d.id <> p_dispositivo
      and coalesce(e.ultimo_contacto, '-infinity') < now() - interval '2 minutes';

    return jsonb_build_object('apartado', jsonb_array_length(v_faltan) = 0, 'faltan', v_faltan,
                              'sin_senal', v_sin_senal);
end;
$$;

-- No se cobró: lo apartado queda libre en ese momento.
create function public.soltar_mercancia(p_venta uuid, p_dispositivo uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
    if not exists (select 1 from public.dispositivo d where d.id = p_dispositivo and d.auth_user_id = auth.uid()) then
        raise exception 'Esta cuenta no corresponde a la caja %', p_dispositivo using errcode = '42501';
    end if;
    delete from public.mercancia_apartada where venta_id = p_venta and dispositivo_id = p_dispositivo;
end;
$$;

revoke all on function public.apartar_mercancia(uuid, uuid, uuid, jsonb) from public, anon;
revoke all on function public.soltar_mercancia(uuid, uuid) from public, anon;
grant execute on function public.apartar_mercancia(uuid, uuid, uuid, jsonb) to authenticated;
grant execute on function public.soltar_mercancia(uuid, uuid) to authenticated;
