-- =====================================================================
-- El chofer revisa la carga antes de salir
--
--   * ruta_cargas: lo que el chofer contó de cada pedido, producto por
--     producto. Si está completo, puede salir. Si algo falta (o ya caducó),
--     queda POR_AUTORIZAR hasta que el administrador decide. Más de lo
--     autorizado no se acepta.
--   * ruta_entregas_fallidas: el pedido que no se pudo entregar. La mercancía
--     la sigue trayendo el chofer hasta que se entrega o regresa al almacén
--     (en la caja, al cancelar el surtido).
--
-- El teléfono los manda en la misma cola que sus ventas (ruta_subir), así
-- que también se guardan sin señal y reenviarlos no los duplica. No mueve
-- inventario: lo que faltó se descuenta cuando la tienda recibe.
-- Los teléfonos sin actualizar siguen igual.
-- =====================================================================

create table public.ruta_cargas (
    -- Lo genera el teléfono.
    id              uuid primary key,
    surtido_id      uuid not null references public.surtidos (id) deferrable initially deferred,
    ruta_id         uuid not null references public.sucursales (id) deferrable initially deferred,
    chofer_id       uuid not null references public.usuarios (id) deferrable initially deferred,
    estado          text not null check (estado in ('COMPLETA', 'POR_AUTORIZAR', 'AUTORIZADA', 'RECHAZADA', 'REEMPLAZADA')),
    -- [{detalle_id, producto_id, nombre, unidad, pedida, cargada, motivo, caducado}]
    renglones       jsonb not null,
    -- Hora del teléfono.
    revisada_en     timestamptz not null,
    decidida_por    uuid references public.usuarios (id) deferrable initially deferred,
    decidida_en     timestamptz,
    nota            text,
    recibido_en     timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

comment on table public.ruta_cargas is 'Lo que el chofer contó de cada pedido antes de salir.';

-- De cada pedido vale una sola revisión: la última.
create unique index ruta_cargas_vigente on public.ruta_cargas (surtido_id) where estado <> 'REEMPLAZADA';
create index idx_ruta_cargas_surtido on public.ruta_cargas (surtido_id);
create index idx_ruta_cargas_ruta on public.ruta_cargas (ruta_id);
create index idx_ruta_cargas_chofer on public.ruta_cargas (chofer_id);
create index idx_ruta_cargas_decidida_por on public.ruta_cargas (decidida_por);

create table public.ruta_entregas_fallidas (
    id              uuid primary key,
    surtido_id      uuid not null references public.surtidos (id) deferrable initially deferred,
    ruta_id         uuid not null references public.sucursales (id) deferrable initially deferred,
    chofer_id       uuid not null references public.usuarios (id) deferrable initially deferred,
    motivo          text not null,
    fecha           timestamptz not null,
    recibido_en     timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

comment on table public.ruta_entregas_fallidas is 'Pedidos que no se pudieron entregar: los sigue trayendo el chofer.';

create index idx_ruta_entregas_fallidas_surtido on public.ruta_entregas_fallidas (surtido_id, fecha);
create index idx_ruta_entregas_fallidas_ruta on public.ruta_entregas_fallidas (ruta_id);
create index idx_ruta_entregas_fallidas_chofer on public.ruta_entregas_fallidas (chofer_id);

create trigger marcar_sincronizado before insert or update on public.ruta_cargas
    for each row execute function privado.marcar_sincronizado();
create trigger marcar_sincronizado before insert or update on public.ruta_entregas_fallidas
    for each row execute function privado.marcar_sincronizado();

-- Se consultan desde el panel; solo cambian con las funciones de abajo.
alter table public.ruta_cargas enable row level security;
alter table public.ruta_entregas_fallidas enable row level security;
revoke all on public.ruta_cargas, public.ruta_entregas_fallidas from anon, authenticated;
grant select on public.ruta_cargas, public.ruta_entregas_fallidas to authenticated;
create policy leer on public.ruta_cargas for select to authenticated using ((select privado.es_admin()));
create policy leer on public.ruta_entregas_fallidas for select to authenticated using ((select privado.es_admin()));

-- ---------------------------------------------------------------------
-- Lo que manda el teléfono
-- ---------------------------------------------------------------------

-- El pedido lo debe llevar este camión y no estar cancelado.
create function privado.ruta_exigir_pedido(p_surtido uuid, p_ruta uuid)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_folio text;
    v_lleva uuid;
begin
    select folio into v_folio from public.surtidos where id = p_surtido;
    if v_folio is null then
        raise exception 'No existe ese pedido' using errcode = 'P0002';
    end if;
    if exists (select 1 from public.cancelaciones_surtido where surtido_id = p_surtido) then
        raise exception 'El pedido % se canceló: la mercancía regresa al almacén', v_folio using errcode = 'P0001';
    end if;
    select ruta_id into v_lleva from public.ruta_pedidos_tomados where surtido_id = p_surtido for update;
    if v_lleva is distinct from p_ruta then
        raise exception 'El pedido % no lo lleva este camión', v_folio using errcode = '42501';
    end if;
end;
$$;

-- CARGA_PEDIDO: {id, surtido_id, usuario_id, fecha, renglones: [{detalle_id, cargada, motivo?}]}
create function privado.ruta_carga_pedido(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_id        uuid := privado.ruta_uuid(d, 'id');
    v_surtido   uuid := privado.ruta_uuid(d, 'surtido_id');
    v_chofer    uuid := privado.ruta_uuid(d, 'usuario_id');
    v_fecha     timestamptz := least(coalesce((d ->> 'fecha')::timestamptz, now()), now());
    v_hoy       date := (now() at time zone 'America/Mexico_City')::date;
    v_r         record;
    v_cargada   numeric;
    v_motivo    text;
    v_renglones jsonb := '[]';
    v_completa  boolean := true;
    v_algo      boolean := false;
    v_vieja     boolean;
begin
    if exists (select 1 from public.ruta_cargas where id = v_id) then
        return;
    end if;
    perform privado.ruta_exigir_usuario(v_chofer);
    perform privado.ruta_exigir_pedido(v_surtido, p_sucursal);
    if jsonb_typeof(d -> 'renglones') is distinct from 'array' then
        raise exception 'Falta lo que se cargó de cada producto' using errcode = '22023';
    end if;
    if exists (select 1 from jsonb_array_elements(d -> 'renglones') x
               where not exists (select 1 from public.surtido_detalle sd
                                 where sd.surtido_id = v_surtido and sd.id = (x ->> 'detalle_id')::uuid)) then
        raise exception 'Hay un producto que no va en este pedido' using errcode = '22023';
    end if;
    if (select count(*) <> count(distinct x ->> 'detalle_id') from jsonb_array_elements(d -> 'renglones') x) then
        raise exception 'Hay un producto repetido en la revisión' using errcode = '22023';
    end if;

    for v_r in
        select sd.id, sd.producto_id, p.nombre, p.unidad, sd.cantidad, x.dato,
               coalesce(k.caduca_el < v_hoy, false) as caducado
        from public.surtido_detalle sd
        join public.productos p on p.id = sd.producto_id
        left join public.caducidades_lote k on k.id = sd.lote_destino_id
        left join lateral (select e.value as dato from jsonb_array_elements(d -> 'renglones') e
                           where (e.value ->> 'detalle_id')::uuid = sd.id) x on true
        where sd.surtido_id = v_surtido
        order by sd.renglon
    loop
        v_cargada := round((v_r.dato ->> 'cargada')::numeric, 3);
        v_motivo := left(nullif(btrim(coalesce(v_r.dato ->> 'motivo', '')), ''), 200);
        if v_cargada is null then
            raise exception 'Falta contar %', v_r.nombre using errcode = '22023';
        end if;
        if v_cargada < 0 or v_cargada > v_r.cantidad then
            raise exception 'De % no se puede cargar más de lo autorizado', v_r.nombre using errcode = '22023';
        end if;
        if v_cargada < v_r.cantidad and v_motivo is null then
            raise exception 'Falta decir por qué va menos de %', v_r.nombre using errcode = '22023';
        end if;
        v_completa := v_completa and v_cargada = v_r.cantidad and not v_r.caducado;
        v_algo := v_algo or v_cargada > 0;
        v_renglones := v_renglones || jsonb_build_object(
            'detalle_id', v_r.id, 'producto_id', v_r.producto_id, 'nombre', v_r.nombre, 'unidad', v_r.unidad,
            'pedida', v_r.cantidad, 'cargada', v_cargada,
            'motivo', case when v_cargada < v_r.cantidad then v_motivo end, 'caducado', v_r.caducado);
    end loop;
    if not v_algo then
        raise exception 'No se cargó nada de este pedido' using errcode = '22023';
    end if;

    -- Una revisión que llegó tarde no quita la más nueva: solo queda en el historial.
    v_vieja := exists (select 1 from public.ruta_cargas
                       where surtido_id = v_surtido and estado <> 'REEMPLAZADA' and revisada_en > v_fecha);
    if not v_vieja then
        update public.ruta_cargas set estado = 'REEMPLAZADA' where surtido_id = v_surtido and estado <> 'REEMPLAZADA';
    end if;
    insert into public.ruta_cargas (id, surtido_id, ruta_id, chofer_id, estado, renglones, revisada_en)
    values (v_id, v_surtido, p_sucursal, v_chofer,
            case when v_vieja then 'REEMPLAZADA' when v_completa then 'COMPLETA' else 'POR_AUTORIZAR' end,
            v_renglones, v_fecha);
end;
$$;

-- PEDIDO_NO_ENTREGADO: {id, surtido_id, usuario_id, motivo, fecha}
create function privado.ruta_pedido_no_entregado(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_id      uuid := privado.ruta_uuid(d, 'id');
    v_surtido uuid := privado.ruta_uuid(d, 'surtido_id');
    v_chofer  uuid := privado.ruta_uuid(d, 'usuario_id');
    v_motivo  text := left(nullif(btrim(coalesce(d ->> 'motivo', '')), ''), 200);
begin
    if exists (select 1 from public.ruta_entregas_fallidas where id = v_id) then
        return;
    end if;
    if v_motivo is null then
        raise exception 'Falta decir por qué no se entregó' using errcode = '22023';
    end if;
    perform privado.ruta_exigir_usuario(v_chofer);
    perform privado.ruta_exigir_pedido(v_surtido, p_sucursal);
    insert into public.ruta_entregas_fallidas (id, surtido_id, ruta_id, chofer_id, motivo, fecha)
    values (v_id, v_surtido, p_sucursal, v_chofer, v_motivo,
            least(coalesce((d ->> 'fecha')::timestamptz, now()), now()));
end;
$$;

revoke all on function privado.ruta_exigir_pedido(uuid, uuid), privado.ruta_carga_pedido(uuid, uuid, jsonb),
    privado.ruta_pedido_no_entregado(uuid, uuid, jsonb) from public, anon, authenticated;

-- Igual que antes, con los dos envíos nuevos.
create or replace function privado.ruta_intentar(p_envio uuid)
returns text
language plpgsql
set search_path = ''
as $$
declare
    v_envio public.ruta_envios;
begin
    select * into v_envio from public.ruta_envios where id = p_envio for update;
    if v_envio.id is null or v_envio.estado = 'PROCESADO' then
        return v_envio.estado;
    end if;

    begin
        case v_envio.tipo
            when 'CHEQUEO'        then perform privado.ruta_chequeo(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'JORNADA_INICIO' then perform privado.ruta_jornada_inicio(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'VENTA'          then perform privado.ruta_venta(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'CANCELACION'    then perform privado.ruta_cancelacion(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'TICKET'         then perform privado.ruta_ticket(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'MERMA'          then perform privado.ruta_merma(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'UBICACIONES'    then perform privado.ruta_ubicaciones(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'JORNADA_CIERRE' then perform privado.ruta_jornada_cierre(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'CARGA_PEDIDO'   then perform privado.ruta_carga_pedido(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'PEDIDO_NO_ENTREGADO' then perform privado.ruta_pedido_no_entregado(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            else raise exception 'Tipo de envío desconocido: %', v_envio.tipo using errcode = '22023';
        end case;
        -- Las llaves foráneas de mermas y movimientos son diferibles: se
        -- revisan aquí para que un error caiga en este envío y no al final.
        set constraints all immediate;
        set constraints all deferred;

        update public.ruta_envios
        set estado = 'PROCESADO', procesado_en = now(), error = null, intentos = intentos + 1
        where id = p_envio;
        return 'PROCESADO';
    exception when others then
        update public.ruta_envios
        set estado = 'ERROR', error = sqlerrm, intentos = intentos + 1
        where id = p_envio;
        return 'ERROR';
    end;
end;
$$;

-- ---------------------------------------------------------------------
-- La central contesta
-- ---------------------------------------------------------------------

create function public.ruta_decidir_carga(p_carga_id uuid, p_autorizar boolean, p_nota text default null)
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_carga public.ruta_cargas;
    v_nuevo text := case when p_autorizar then 'AUTORIZADA' else 'RECHAZADA' end;
begin
    perform privado.exigir_admin();
    if privado.usuario_actual() is null then
        raise exception 'Solo el administrador puede hacer esto' using errcode = '42501';
    end if;
    if p_autorizar is null then
        raise exception 'Falta decir si sale así o no' using errcode = '22023';
    end if;
    select * into v_carga from public.ruta_cargas where id = p_carga_id for update;
    if v_carga.id is null then
        raise exception 'No existe esa revisión' using errcode = 'P0002';
    end if;
    if v_carga.estado = v_nuevo then
        return v_nuevo;
    end if;
    if v_carga.estado <> 'POR_AUTORIZAR' then
        raise exception 'Esa revisión ya cambió: actualiza la lista' using errcode = 'P0001';
    end if;
    update public.ruta_cargas
    set estado = v_nuevo, decidida_por = privado.usuario_actual(), decidida_en = now(),
        nota = left(nullif(btrim(coalesce(p_nota, '')), ''), 200)
    where id = p_carga_id;
    return v_nuevo;
end;
$$;

revoke all on function public.ruta_decidir_carga(uuid, boolean, text) from public, anon;
grant execute on function public.ruta_decidir_carga(uuid, boolean, text) to authenticated;

-- ---------------------------------------------------------------------
-- Las listas: las mismas de antes, con la revisión de la carga
-- ---------------------------------------------------------------------

create or replace function public.ruta_pedidos_por_entregar(p_dias integer default 7)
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
                   -- La revisión que vale y la última vez que no se pudo entregar
                   'carga', (select jsonb_build_object('id', k.id, 'estado', k.estado, 'revisada_en', k.revisada_en,
                                                       'nota', k.nota, 'renglones', k.renglones)
                             from public.ruta_cargas k
                             where k.surtido_id = s.id and k.ruta_id = v_ruta and k.estado <> 'REEMPLAZADA'),
                   'fallo', (select jsonb_build_object('id', e.id, 'motivo', e.motivo, 'fecha', e.fecha)
                             from public.ruta_entregas_fallidas e
                             where e.surtido_id = s.id and e.ruta_id = v_ruta order by e.fecha desc limit 1),
                   'renglones', (
                       select coalesce(jsonb_agg(jsonb_build_object(
                                  'detalle_id', sd.id, 'caduca', cad.caduca_el,
                                  -- Todos sus códigos y cuánto suma cada uno
                                  'codigos', (
                                      select coalesce(jsonb_agg(jsonb_build_object('codigo', c.codigo, 'suma', c.suma)), '[]')
                                      from (select btrim(x.codigo_barras) as codigo, x.factor as suma
                                            from public.presentaciones x
                                            where x.producto_id = p.id and x.activo and x.eliminado_en is null
                                              and x.tipo <> 'GRANEL' and x.factor > 0
                                            union all select btrim(p.clave), coalesce(nullif(pr.factor, 0), 1)
                                            union all select btrim(p.codigo_inventario), coalesce(nullif(pr.factor, 0), 1)) c
                                      where c.codigo <> ''),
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
                       left join public.caducidades_lote cad on cad.id = sd.lote_destino_id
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
          and not exists (select 1 from public.cancelaciones_surtido k where k.surtido_id = s.id)
          and d.tipo = 'TIENDA' and not d.es_almacen and d.activo and d.eliminado_en is null
          and s.fecha > now() - make_interval(days => greatest(1, least(coalesce(p_dias, 7), 30)))
          and (rec.id is null
               or (t.ruta_id = v_ruta and exists (select 1 from public.recepciones_surtido x
                                                  where x.surtido_id = s.id and x.fecha > now() - interval '24 hours')))
    ), '[]');
end;
$$;

create or replace function public.ruta_tomar_pedido(p_surtido_id uuid, p_tomar boolean default true)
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
                   where s.id = p_surtido_id and s.requiere_recepcion and d.tipo = 'TIENDA'
                     and not exists (select 1 from public.cancelaciones_surtido k where k.surtido_id = s.id)) then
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
    -- Lo ya cargado no se suelta a medio camino: se entrega, o regresa al almacén y ahí se cancela.
    if exists (select 1 from public.ruta_cargas where surtido_id = p_surtido_id and estado in ('COMPLETA', 'AUTORIZADA')) then
        raise exception 'Ese pedido ya está cargado: si no se entrega, regresa al almacén' using errcode = 'P0001';
    end if;
    update public.ruta_cargas set estado = 'REEMPLAZADA'
    where surtido_id = p_surtido_id and ruta_id = v_ruta and estado <> 'REEMPLAZADA';
    update public.ruta_pedidos_tomados set ruta_id = null, tomado_en = null, actualizado_en = now()
    where surtido_id = p_surtido_id and ruta_id = v_ruta;
    return 'SOLTADO';
end;
$$;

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
                   'sucursal', d.nombre,
                   'productos', (select count(*) from public.surtido_detalle sd where sd.surtido_id = s.id),
                   'ruta', r.nombre, 'tomado_en', t.tomado_en,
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
        where s.requiere_recepcion and d.tipo = 'TIENDA' and not d.es_almacen
          and not exists (select 1 from public.cancelaciones_surtido k where k.surtido_id = s.id)
          and s.fecha > now() - make_interval(days => greatest(1, least(coalesce(p_dias, 7), 60)))
    ), '[]');
end;
$$;
