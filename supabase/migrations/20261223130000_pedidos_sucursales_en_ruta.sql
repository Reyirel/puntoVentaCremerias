-- =====================================================================
-- Pedidos de sucursales que lleva el camión
--
-- El camión hace dos trabajos: vender en ruta (como la Sierra) y llevar a
-- las sucursales los surtidos que ya les preparó el almacén. Para lo segundo:
--   * ruta_pedidos_por_entregar: el teléfono ve los surtidos a tiendas que
--     esperan recepción (la cuenta del camión no puede leer surtidos de otras
--     sucursales por RLS; esta función solo da lo necesario para entregarlos:
--     sucursal, folio y productos con su código para el escáner).
--   * ruta_tomar_pedido: el almacén le da el pedido al chofer y él escanea su
--     QR (folio en la primera línea); queda a nombre de su camión y otro
--     camión no lo puede tomar.
-- La entrega se confirma como hoy: la sucursal recibe el surtido en su caja
-- (Recibir surtido) escaneando los códigos que enseña el teléfono del chofer.
-- =====================================================================

create table public.ruta_pedidos_tomados (
    surtido_id      uuid primary key references public.surtidos (id) deferrable initially deferred,
    -- Ruta (sucursal tipo RUTA) que lo lleva; nulo si lo soltó.
    ruta_id         uuid references public.sucursales (id) deferrable initially deferred,
    tomado_en       timestamptz,
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

create index idx_ruta_pedidos_tomados_ruta on public.ruta_pedidos_tomados (ruta_id);

create trigger marcar_sincronizado before insert or update on public.ruta_pedidos_tomados
    for each row execute function privado.marcar_sincronizado();

-- Lo ve el administrador (panel); se cambia solo con las funciones de abajo.
grant select on public.ruta_pedidos_tomados to authenticated;
create policy leer on public.ruta_pedidos_tomados for select to authenticated using ((select privado.es_admin()));

-- Surtidos a tiendas que esperan recepción (de los últimos p_dias días), más
-- los que lleva este camión y ya se recibieron en las últimas 24 horas (para
-- que el chofer vea "Recibido").
create function public.ruta_pedidos_por_entregar(p_dias integer default 7)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
    v_ruta uuid := privado.cuenta_ruta();
begin
    if v_ruta is null then
        raise exception 'Esta cuenta no es de una ruta' using errcode = '42501';
    end if;
    return coalesce((
        select jsonb_agg(jsonb_build_object(
                   'id', s.id, 'folio', s.folio, 'fecha', s.fecha, 'notas', s.notas,
                   'sucursal', jsonb_build_object('id', d.id, 'nombre', d.nombre, 'direccion', d.direccion, 'telefono', d.telefono),
                   'tomado_por_mi', t.ruta_id = v_ruta,
                   'lo_lleva', case when t.ruta_id is not null and t.ruta_id <> v_ruta then r.nombre end,
                   'recibido', rec.id is not null,
                   'renglones', (
                       select coalesce(jsonb_agg(jsonb_build_object(
                                  'producto_id', p.id, 'nombre', p.nombre, 'unidad', p.unidad,
                                  'cantidad', sd.cantidad,
                                  'granel', coalesce(pr.tipo = 'GRANEL', p.unidad = 'KG'),
                                  'codigo', coalesce(nullif(btrim(pr.codigo_barras), ''), nullif(btrim(p.clave), ''), nullif(btrim(p.codigo_inventario), '')),
                                  -- Cuántas de la presentación principal (lo que suma cada lectura en la caja)
                                  'veces', case when pr.tipo = 'GRANEL' or pr.factor is null or pr.factor <= 0 then sd.cantidad
                                                else round(sd.cantidad / pr.factor, 3) end
                              ) order by sd.renglon), '[]')
                       from public.surtido_detalle sd
                       join public.productos p on p.id = sd.producto_id
                       left join lateral (
                           select x.tipo, x.factor, x.codigo_barras
                           from public.presentaciones x
                           where x.producto_id = p.id and x.activo and x.eliminado_en is null
                           order by x.es_principal desc, x.factor
                           limit 1
                       ) pr on true
                       where sd.surtido_id = s.id)
               ) order by d.nombre, s.fecha)
        from public.surtidos s
        join public.sucursales d on d.id = s.sucursal_id
        left join public.ruta_pedidos_tomados t on t.surtido_id = s.id
        left join public.sucursales r on r.id = t.ruta_id
        left join lateral (select x.id from public.recepciones_surtido x where x.surtido_id = s.id limit 1) rec on true
        where s.requiere_recepcion
          and d.tipo = 'TIENDA' and not d.es_almacen and d.activo and d.eliminado_en is null
          and s.fecha > now() - make_interval(days => greatest(1, least(coalesce(p_dias, 7), 30)))
          and (rec.id is null
               or (t.ruta_id = v_ruta and exists (select 1 from public.recepciones_surtido x
                                                  where x.surtido_id = s.id and x.fecha > now() - interval '24 hours')))
    ), '[]');
end;
$$;

-- "Me lo llevo" (p_tomar = true) o "Ya no lo llevo". No se le quita a otro camión.
create function public.ruta_tomar_pedido(p_surtido_id uuid, p_tomar boolean default true)
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_ruta uuid := privado.cuenta_ruta();
    v_otro text;
begin
    if v_ruta is null then
        raise exception 'Esta cuenta no es de una ruta' using errcode = '42501';
    end if;
    if not exists (select 1 from public.surtidos s join public.sucursales d on d.id = s.sucursal_id
                   where s.id = p_surtido_id and s.requiere_recepcion and d.tipo = 'TIENDA') then
        raise exception 'Ese pedido no es de una sucursal' using errcode = 'P0002';
    end if;
    select r.nombre into v_otro
    from public.ruta_pedidos_tomados t join public.sucursales r on r.id = t.ruta_id
    where t.surtido_id = p_surtido_id and t.ruta_id <> v_ruta;
    if v_otro is not null then
        raise exception 'Ese pedido ya lo lleva %', v_otro using errcode = 'P0001';
    end if;
    if p_tomar then
        insert into public.ruta_pedidos_tomados (surtido_id, ruta_id, tomado_en)
        values (p_surtido_id, v_ruta, now())
        on conflict (surtido_id) do update set ruta_id = v_ruta, tomado_en = now(), actualizado_en = now();
        return 'TOMADO';
    end if;
    update public.ruta_pedidos_tomados set ruta_id = null, tomado_en = null, actualizado_en = now()
    where surtido_id = p_surtido_id and ruta_id = v_ruta;
    return 'SOLTADO';
end;
$$;

revoke all on function public.ruta_pedidos_por_entregar(integer), public.ruta_tomar_pedido(uuid, boolean) from public, anon;
grant execute on function public.ruta_pedidos_por_entregar(integer), public.ruta_tomar_pedido(uuid, boolean) to authenticated;
