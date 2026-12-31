-- El camión no vende lo caducado y los avisos al celular no se repiten cada mes.

-- 1. El teléfono del camión ve cuándo caduca lo que él mismo lleva (antes solo el administrador, y el
--    chofer podía vender algo ya caducado sin que nada le avisara).
drop policy leer on public.caducidades_lote;
create policy leer on public.caducidades_lote for select to authenticated
    using ((select privado.es_admin())
           or exists (select 1 from public.lotes l
                      where l.id = caducidades_lote.id and l.sucursal_id = (select privado.cuenta_ruta())));

-- 2. Al registrar una venta del camión, lo caducado sale al último.
create or replace function privado.descontar_peps(p_producto uuid, p_sucursal uuid, p_cantidad numeric, p_tipo text,
                                       p_referencia uuid, p_usuario uuid, p_fecha timestamptz, p_notas text)
returns bigint
language plpgsql
set search_path = ''
as $$
declare
    v_lote   record;
    v_resto  numeric := p_cantidad;
    v_tomar  numeric;
    v_costo  numeric := 0;
    v_ultimo bigint := 0;
begin
    -- Dos envíos del mismo producto y ruta a la vez no toman el mismo lote.
    perform pg_advisory_xact_lock(hashtextextended(p_sucursal::text || p_producto::text, 0));

    for v_lote in
        select l.id, l.costo_unitario_centavos,
               coalesce((select sum(m.cantidad) from public.movimientos_inventario m where m.lote_id = l.id), 0)
                   as existencia
        from public.lotes l
        where l.producto_id = p_producto and l.sucursal_id = p_sucursal
        -- Al vender, lo caducado sale al último: el chofer lo aparta y lo registra como merma. El día que
        -- caduca todavía se vende. Lo ya cobrado nunca se rechaza.
        order by p_tipo = 'VENTA' and exists (
                     select 1 from public.caducidades_lote k
                     where k.id = l.id and k.caduca_el < (p_fecha at time zone 'America/Mexico_City')::date),
                 l.fecha_ingreso, l.id
    loop
        exit when v_resto <= 0;
        v_ultimo := v_lote.costo_unitario_centavos;
        continue when v_lote.existencia <= 0;
        v_tomar := least(v_resto, v_lote.existencia);
        insert into public.movimientos_inventario
            (producto_id, sucursal_id, lote_id, tipo, cantidad, referencia_id, usuario_id, fecha, notas)
        values (p_producto, p_sucursal, v_lote.id, p_tipo, -v_tomar, p_referencia, p_usuario, p_fecha, p_notas);
        v_costo := v_costo + v_tomar * v_lote.costo_unitario_centavos;
        v_resto := v_resto - v_tomar;
    end loop;

    if v_resto > 0 then
        insert into public.movimientos_inventario
            (producto_id, sucursal_id, lote_id, tipo, cantidad, referencia_id, usuario_id, fecha, notas)
        values (p_producto, p_sucursal, null, p_tipo, -v_resto, p_referencia, p_usuario, p_fecha,
                concat_ws(' · ', p_notas, 'sin existencia en lotes'));
        v_costo := v_costo + v_resto * v_ultimo;
    end if;

    return round(v_costo);
end;
$$;

-- 3. Lo ya avisado se olvida a los 30 días: sin este límite, un pedido o un envío viejo que sigue
--    pendiente se volvía a avisar al celular como si fuera nuevo.
create or replace function privado.push_por_avisar()
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    -- "Hoy" en la hora de las sucursales
    v_hoy    timestamptz := date_trunc('day', now() at time zone 'America/Mexico_City') at time zone 'America/Mexico_City';
    v_avisos jsonb := '[]';
    v_ids    uuid[];
    v_n      integer;
    v_texto  text;
    v_extra  text;
begin
    delete from privado.push_enviados where enviado_en < now() - interval '30 days';

    -- 1. Camión que salió hoy con una falla crítica en el chequeo
    with nuevos as (
        insert into privado.push_enviados (clave)
        select 'chequeo:' || c.id
        from public.chequeos c
        where c.resultado = 'FALLA_CRITICA' and c.fecha >= v_hoy
        on conflict do nothing
        returning substr(clave, 9)::uuid as id
    )
    select array_agg(id) into v_ids from nuevos;
    if v_ids is not null then
        if cardinality(v_ids) = 1 then
            select s.nombre,
                   (select string_agg(r.punto, ', ' order by r.punto)
                    from public.chequeo_respuestas r
                    where r.chequeo_id = c.id and r.critico and r.estado = 'MAL')
            into v_texto, v_extra
            from public.chequeos c
            join public.sucursales s on s.id = c.sucursal_id
            where c.id = v_ids[1];
            v_texto := coalesce(v_texto, 'Un camión') || ' salió con una falla crítica en el chequeo'
                       || coalesce(' (' || v_extra || ')', '');
        else
            select string_agg(distinct s.nombre, ', ') into v_extra
            from public.chequeos c
            join public.sucursales s on s.id = c.sucursal_id
            where c.id = any (v_ids);
            v_texto := cardinality(v_ids) || ' camiones salieron con una falla crítica en el chequeo: ' || v_extra;
        end if;
        v_avisos := v_avisos || jsonb_build_object('tag', 'chequeos', 'titulo', 'Falla crítica en el chequeo',
                                                   'texto', v_texto, 'path', '/rutas');
    end if;

    -- 2. Camión en ruta que lleva más de 2 horas sin mandar su ubicación
    --    (las jornadas abiertas desde hace más de 18 h son "sin cerrar", no "sin señal")
    with abiertas as (
        select j.id,
               coalesce((select max(u.en) from public.ruta_ubicaciones u where u.jornada_id = j.id), j.salida) as ultimo
        from public.ruta_jornadas j
        where j.estado = 'EN_RUTA' and j.salida >= now() - interval '18 hours'
    ), nuevos as (
        insert into privado.push_enviados (clave)
        select 'sin-senal:' || id || ':' || floor(extract(epoch from ultimo))::bigint
        from abiertas
        where ultimo < now() - interval '2 hours'
        on conflict do nothing
        returning split_part(clave, ':', 2)::uuid as id
    )
    select array_agg(id) into v_ids from nuevos;
    if v_ids is not null then
        if cardinality(v_ids) = 1 then
            select s.nombre || ' lleva más de 2 horas sin mandar su ubicación: llama a '
                   || coalesce(u.nombre_completo, 'el chofer')
            into v_texto
            from public.ruta_jornadas j
            join public.sucursales s on s.id = j.sucursal_id
            left join public.usuarios u on u.id = j.chofer_id
            where j.id = v_ids[1];
        else
            select cardinality(v_ids) || ' camiones llevan más de 2 horas sin mandar su ubicación: '
                   || string_agg(distinct s.nombre, ', ')
            into v_texto
            from public.ruta_jornadas j
            join public.sucursales s on s.id = j.sucursal_id
            where j.id = any (v_ids);
        end if;
        v_avisos := v_avisos || jsonb_build_object('tag', 'sin-senal', 'titulo', 'Camión sin señal',
                                                   'texto', v_texto, 'path', '/rutas');
    end if;

    -- 3. Envíos de los teléfonos que no se pudieron registrar
    with nuevos as (
        insert into privado.push_enviados (clave)
        select 'envio:' || e.id
        from public.ruta_envios e
        where e.estado = 'ERROR' and e.recibido_en > now() - interval '25 days'
        on conflict do nothing
        returning clave
    )
    select count(*) into v_n from nuevos;
    if v_n > 0 then
        v_avisos := v_avisos || jsonb_build_object(
            'tag', 'envios', 'titulo', 'Envíos con error', 'path', '/rutas',
            'texto', case when v_n = 1 then '1 envío de los teléfonos no se pudo registrar: revísalo en Rutas'
                          else v_n || ' envíos de los teléfonos no se pudieron registrar: revísalos en Rutas' end);
    end if;

    -- 4. Cortes de caja de hoy que cerraron con diferencia
    with nuevos as (
        insert into privado.push_enviados (clave)
        select 'corte:' || t.id
        from public.turnos_caja t
        where t.estado = 'CERRADO' and t.diferencia_centavos <> 0 and t.cerrado_en >= v_hoy
        on conflict do nothing
        returning substr(clave, 7)::uuid as id
    )
    select array_agg(id) into v_ids from nuevos;
    if v_ids is not null then
        if cardinality(v_ids) = 1 then
            select coalesce(d.nombre || ' de ', '') || s.nombre || ' cerró con '
                   || case when t.diferencia_centavos < 0 then 'un faltante' else 'un sobrante' end
                   || ' de $' || to_char(abs(t.diferencia_centavos) / 100.0, 'FM999,999,990.00')
            into v_texto
            from public.turnos_caja t
            join public.sucursales s on s.id = t.sucursal_id
            left join public.dispositivo d on d.id = t.dispositivo_id
            where t.id = v_ids[1];
        else
            v_texto := cardinality(v_ids) || ' cortes de caja de hoy cerraron con diferencia';
        end if;
        v_avisos := v_avisos || jsonb_build_object('tag', 'cortes', 'titulo', 'Corte con diferencia',
                                                   'texto', v_texto, 'path', '/cajas');
    end if;

    -- 5. Productos que bajaron del mínimo (reabastecimiento pendiente)
    with nuevos as (
        insert into privado.push_enviados (clave)
        select 'orden:' || o.id
        from public.ordenes_reabastecimiento o
        where o.estado = 'PENDIENTE' and o.creado_en > now() - interval '25 days'
          -- Lo que otra caja de la tienda ya había pedido es el mismo pedido: se avisa una vez.
          and not exists (select 1 from public.ordenes_reabastecimiento r
                          where r.sucursal_id = o.sucursal_id and r.producto_id = o.producto_id
                            and r.estado = 'PENDIENTE' and r.id <> o.id
                            and ((r.creado_en, r.id) < (o.creado_en, o.id)
                                 or exists (select 1 from privado.push_enviados e where e.clave = 'orden:' || r.id)))
        on conflict do nothing
        returning substr(clave, 7)::uuid as id
    )
    select array_agg(id) into v_ids from nuevos;
    if v_ids is not null then
        if cardinality(v_ids) = 1 then
            select p.nombre || ' bajó del mínimo en ' || s.nombre
            into v_texto
            from public.ordenes_reabastecimiento o
            join public.productos p on p.id = o.producto_id
            join public.sucursales s on s.id = o.sucursal_id
            where o.id = v_ids[1];
        else
            v_texto := cardinality(v_ids) || ' productos bajaron del mínimo: reabastecimiento pendiente';
        end if;
        v_avisos := v_avisos || jsonb_build_object('tag', 'ordenes', 'titulo', 'Reabastecimiento pendiente',
                                                   'texto', coalesce(v_texto, 'Un producto bajó del mínimo'),
                                                   'path', '/inventario');
    end if;

    return v_avisos;
end;
$$;

-- 4. Lo caducado que sigue en cada lugar, para que el inventario del panel no lo cuente como que hay.
create view public.v_caducado
with (security_invoker = true) as
select l.producto_id, l.sucursal_id, round(sum(m.cantidad), 3) as existencia
from public.caducidades_lote k
join public.lotes l on l.id = k.id
join public.movimientos_inventario m on m.lote_id = l.id
where k.caduca_el < (now() at time zone 'America/Mexico_City')::date
group by l.producto_id, l.sucursal_id
having round(sum(m.cantidad), 3) <> 0;

revoke all on public.v_caducado from anon, authenticated;
grant select on public.v_caducado to authenticated;
