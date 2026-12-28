-- =====================================================================
-- El chofer cuenta también lo que lleva para vender
--
-- La carga de un camión es un surtido a su propia ruta. Como el camión no
-- tiene caja, nadie la recibía: se quedaba «en camino» para siempre.
-- Ahora el chofer la cuenta igual que los pedidos de las sucursales
-- (ruta_cargas) y ese conteo ES su recepción:
--
--   * Completa: queda recibida.
--   * Si algo falta, espera al administrador. Cuando dice que salga así, se
--     recibe lo que contó; lo que falta sale de la existencia del camión y
--     queda en «Lo que no cuadró», para decidir en la caja si regresó al
--     almacén o se perdió. Igual que cuando recibe una tienda.
--   * Se carga a la cuenta de la ruta solo lo que recibió.
--
-- Los teléfonos y las cajas sin actualizar siguen igual.
-- =====================================================================

-- El pedido lo debe llevar este camión, o ser su propia carga; y no estar cancelado.
create or replace function privado.ruta_exigir_pedido(p_surtido uuid, p_ruta uuid)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_folio    text;
    v_lleva    uuid;
    v_sucursal uuid;
begin
    -- Con candado: dos teléfonos del mismo camión no reciben a la vez la misma carga.
    select folio, sucursal_id into v_folio, v_sucursal from public.surtidos where id = p_surtido for update;
    if v_folio is null then
        raise exception 'No existe ese pedido' using errcode = 'P0002';
    end if;
    if exists (select 1 from public.cancelaciones_surtido where surtido_id = p_surtido) then
        raise exception 'El pedido % se canceló: la mercancía regresa al almacén', v_folio using errcode = 'P0001';
    end if;
    if v_sucursal = p_ruta then
        if exists (select 1 from public.recepciones_surtido where surtido_id = p_surtido) then
            raise exception 'La carga % ya se había contado', v_folio using errcode = 'P0001';
        end if;
        return;
    end if;
    select ruta_id into v_lleva from public.ruta_pedidos_tomados where surtido_id = p_surtido for update;
    if v_lleva is distinct from p_ruta then
        raise exception 'El pedido % no lo lleva este camión', v_folio using errcode = '42501';
    end if;
end;
$$;

-- El conteo ya aceptado de la carga propia queda como su recepción.
create function privado.ruta_recibir_carga()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_sur        public.surtidos;
    v_recepcion  uuid := gen_random_uuid();
    v_fecha      timestamptz := now();
    v_r          record;
    v_falta      numeric;
    v_hay        numeric;
    v_debe       numeric := 0;
    v_diferencia boolean := false;
    v_cargo      text;
begin
    select * into v_sur from public.surtidos where id = new.surtido_id for update;
    if v_sur.sucursal_id <> new.ruta_id or not v_sur.requiere_recepcion
       or exists (select 1 from public.recepciones_surtido where surtido_id = v_sur.id) then
        return null;
    end if;
    -- Una caja lo apartó para cancelarlo y su cancelación todavía no llega.
    if exists (select 1 from public.cancelaciones_surtido where surtido_id = v_sur.id)
       or exists (select 1 from public.documentos_apartados where tipo = 'RECEPCION_SURTIDO' and clave = v_sur.id::text) then
        raise exception 'La central está cancelando la carga %: pregunta antes de salir', v_sur.folio using errcode = 'P0001';
    end if;

    insert into public.recepciones_surtido (id, folio, surtido_id, sucursal_id, con_diferencia, notas, usuario_id, fecha)
    values (v_recepcion, 'REC-' || v_sur.folio, v_sur.id, v_sur.sucursal_id, false, 'La contó el chofer en el teléfono',
            new.chofer_id, v_fecha);

    for v_r in
        select sd.id, sd.producto_id, p.nombre, sd.cantidad, sd.lote_destino_id as lote_id,
               coalesce(sd.importe_interno_centavos, sd.costo_total_centavos) as interno,
               (x.value ->> 'cargada')::numeric as cargada, x.value ->> 'motivo' as motivo
        from public.surtido_detalle sd
        join public.productos p on p.id = sd.producto_id
        join jsonb_array_elements(new.renglones) x on (x.value ->> 'detalle_id')::uuid = sd.id
        where sd.surtido_id = v_sur.id
        order by sd.renglon
    loop
        v_falta := v_r.cantidad - v_r.cargada;
        insert into public.recepcion_surtido_detalle (recepcion_id, surtido_detalle_id, producto_id, lote_id,
                                                      cantidad_enviada, cantidad_recibida, diferencia, motivo)
        values (v_recepcion, v_r.id, v_r.producto_id, v_r.lote_id, v_r.cantidad, v_r.cargada, v_falta,
                case when v_falta <= 0 then null when v_r.motivo = 'Está dañado' then 'DANADO' else 'NO_LLEGO' end);
        if v_falta > 0 then
            v_diferencia := true;
            perform pg_advisory_xact_lock(hashtextextended(v_sur.sucursal_id::text || v_r.producto_id::text, 0));
            select coalesce(sum(cantidad), 0) into v_hay from public.movimientos_inventario where lote_id = v_r.lote_id;
            if v_hay < v_falta then
                raise exception 'De % ya se vendió parte de esta carga: no pueden faltar tantas. Que la cuente otra vez',
                    v_r.nombre using errcode = 'P0001';
            end if;
            insert into public.movimientos_inventario
                (producto_id, sucursal_id, lote_id, tipo, cantidad, referencia_id, usuario_id, fecha, notas)
            values (v_r.producto_id, v_sur.sucursal_id, v_r.lote_id, 'DIFERENCIA_SURTIDO', -v_falta, v_recepcion,
                    new.chofer_id, v_fecha, 'No se cargó en el camión: ' || coalesce(v_r.motivo, 'faltó') || ' · ' || v_sur.folio);
        end if;
        v_debe := v_debe + v_r.interno - round(v_r.interno * v_falta / v_r.cantidad);
    end loop;
    update public.recepciones_surtido set con_diferencia = v_diferencia where id = v_recepcion and v_diferencia;

    -- El mismo número que pondría una caja al recibirlo: nunca quedan dos cargos.
    if v_debe > 0 and not exists (select 1 from public.movimientos_credito where surtido_id = v_sur.id and tipo = 'CARGO') then
        v_cargo := md5('cargo:' || v_sur.id::text);
        v_cargo := overlay(v_cargo placing '3' from 13 for 1);
        v_cargo := overlay(v_cargo placing substr('89ab', (('x' || substr(v_cargo, 17, 1))::bit(4)::integer & 3) + 1, 1) from 17 for 1);
        insert into public.movimientos_credito (id, folio, sucursal_id, tipo, concepto, monto_centavos, surtido_id,
                                                referencia_id, usuario_id, fecha)
        values (v_cargo::uuid, v_sur.folio, v_sur.sucursal_id, 'CARGO', 'SURTIDO', v_debe, v_sur.id, v_recepcion,
                new.chofer_id, v_fecha);
    end if;
    return null;
end;
$$;

revoke all on function privado.ruta_recibir_carga() from public, anon, authenticated;

create trigger recibir_carga_nueva after insert on public.ruta_cargas
    for each row when (new.estado = 'COMPLETA') execute function privado.ruta_recibir_carga();
create trigger recibir_carga_autorizada after update of estado on public.ruta_cargas
    for each row when (new.estado = 'AUTORIZADA' and old.estado is distinct from new.estado)
    execute function privado.ruta_recibir_carga();

-- ---------------------------------------------------------------------
-- La lista del teléfono: lo que le cargaron para vender y todavía cuenta,
-- con la misma forma que ruta_pedidos_por_entregar.
-- ---------------------------------------------------------------------

create function public.ruta_carga_para_vender(p_dias integer default 7)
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
                   'id', s.id, 'folio', s.folio, 'fecha', s.fecha, 'notas', s.notas, 'para_vender', true,
                   'sucursal', jsonb_build_object('id', d.id, 'nombre', d.nombre, 'direccion', null, 'telefono', null),
                   'tomado_por_mi', true, 'lo_lleva', null, 'recibido', false, 'fallo', null,
                   'carga', (select jsonb_build_object('id', k.id, 'estado', k.estado, 'revisada_en', k.revisada_en,
                                                       'nota', k.nota, 'renglones', k.renglones)
                             from public.ruta_cargas k
                             where k.surtido_id = s.id and k.ruta_id = v_ruta and k.estado <> 'REEMPLAZADA'),
                   'renglones', (
                       select coalesce(jsonb_agg(jsonb_build_object(
                                  'detalle_id', sd.id, 'caduca', cad.caduca_el,
                                  'codigos', (
                                      select coalesce(jsonb_agg(jsonb_build_object('codigo', c.codigo, 'suma', c.suma)), '[]')
                                      from (select btrim(x.codigo_barras) as codigo, x.factor as suma
                                            from public.presentaciones x
                                            where x.producto_id = p.id and x.activo and x.eliminado_en is null
                                              and x.tipo <> 'GRANEL' and x.factor > 0
                                            union all select btrim(p.clave), coalesce(nullif(pr.factor, 0), 1)
                                            union all select btrim(p.codigo_inventario), coalesce(nullif(pr.factor, 0), 1)) c
                                      where c.codigo <> ''),
                                  'producto_id', p.id, 'nombre', p.nombre, 'unidad', p.unidad, 'cantidad', sd.cantidad,
                                  'granel', coalesce(pr.tipo = 'GRANEL', p.unidad = 'KG'),
                                  'codigo', coalesce(nullif(btrim(pr.codigo_barras), ''), nullif(btrim(p.clave), ''), nullif(btrim(p.codigo_inventario), '')),
                                  'veces', case when pr.tipo = 'GRANEL' or pr.factor is null or pr.factor <= 0 then sd.cantidad
                                                else round(sd.cantidad / pr.factor, 3) end
                              ) order by sd.renglon), '[]')
                       from public.surtido_detalle sd
                       join public.productos p on p.id = sd.producto_id
                       left join public.caducidades_lote cad on cad.id = sd.lote_destino_id
                       left join lateral (
                           select x.tipo, x.factor
                                , x.codigo_barras
                           from public.presentaciones x
                           where x.producto_id = p.id and x.activo and x.eliminado_en is null
                           order by x.es_principal desc, x.factor
                           limit 1
                       ) pr on true
                       where sd.surtido_id = s.id)
               ) order by s.fecha)
        from public.surtidos s
        join public.sucursales d on d.id = s.sucursal_id
        where s.sucursal_id = v_ruta and s.requiere_recepcion
          and s.fecha > now() - make_interval(days => greatest(1, least(coalesce(p_dias, 7), 30)))
          and not exists (select 1 from public.cancelaciones_surtido k where k.surtido_id = s.id)
          -- Lo ya contado sale un día más, para que el teléfono vea que quedó bien.
          and not exists (select 1 from public.recepciones_surtido r
                          where r.surtido_id = s.id
                            and (r.fecha < now() - interval '24 hours'
                                 or not exists (select 1 from public.ruta_cargas k where k.surtido_id = s.id)))
    ), '[]');
end;
$$;

revoke all on function public.ruta_carga_para_vender(integer) from public, anon;
grant execute on function public.ruta_carga_para_vender(integer) to authenticated;

-- ---------------------------------------------------------------------
-- El panel: la misma lista, y además lo que cada camión lleva para vender
-- ---------------------------------------------------------------------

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
                   'productos', (select count(*) from public.surtido_detalle sd where sd.surtido_id = s.id),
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
