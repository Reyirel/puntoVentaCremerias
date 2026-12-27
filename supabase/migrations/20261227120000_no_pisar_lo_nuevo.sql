-- =====================================================================
-- 1. Un cambio viejo no pisa a uno más nuevo
--    Una caja que estuvo sin internet subía lo que había editado antes y
--    regresaba, por ejemplo, a un empleado ya dado de baja.
-- 2. Un surtido cancelado ya no sale como pedido por entregar
-- =====================================================================

create or replace function privado.tocar_actualizado()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    if new.actualizado_en is not distinct from old.actualizado_en
       and coalesce(current_setting('cremerias.conservar_fecha', true), '') <> '1' then
        new.actualizado_en := now();
    end if;
    return new;
end;
$$;

create or replace function public.subir_cambios(p_cambios jsonb)
returns integer
language plpgsql
security invoker
set search_path = ''
as $$
declare
    v_cambio   jsonb;
    v_tabla    text;
    v_fila     jsonb;
    v_llave    text;
    v_columnas text;
    v_accion   text;
    v_viejo    boolean;
    v_total    integer := 0;
    v_catalogos constant text[] := array[
        'sucursales', 'usuarios', 'categorias', 'productos', 'presentaciones', 'proveedores',
        'limites_sucursal', 'reglas_precio', 'escalas_precio', 'reglas_comision', 'comisiones_ganancia', 'metas_sucursal',
        'horarios', 'gastos', 'nomina_semanal', 'claves_sat', 'caducidades_lote', 'componentes_paquete',
        'cargas_combustible'];
begin
    -- La fecha de cada cambio es la de la caja donde se hizo: la nube no la cambia (ver tocar_actualizado).
    perform set_config('cremerias.conservar_fecha', '1', true);
    for v_cambio in select value from jsonb_array_elements(p_cambios) loop
        v_tabla := v_cambio ->> 'tabla';
        v_fila := v_cambio -> 'fila';
        if v_tabla is null or v_tabla = 'usuarios_credenciales'
           or not exists (select 1 from pg_tables where schemaname = 'public' and tablename = v_tabla) then
            raise exception 'No se puede sincronizar la tabla %', coalesce(v_tabla, '(sin nombre)')
                using errcode = '42P01';
        end if;
        v_llave := case v_tabla
                       when 'configuracion_general' then 'clave'
                       when 'alertas_sucursal' then 'sucursal_id'
                       else 'id'
                   end;

        -- Lo que comparten varias cajas: un cambio hecho antes (una caja que estuvo sin internet) no pisa uno
        -- más nuevo. Se marca como recién sincronizado para que esa caja vuelva a bajar el bueno. Una fecha
        -- del futuro (reloj mal puesto) no cuenta: si no, ya nadie podría cambiar ese registro.
        if v_tabla = any (v_catalogos) and v_fila ->> 'actualizado_en' is not null then
            execute format('select exists (select 1 from public.%I t where t.id = $1 and t.actualizado_en > $2 '
                           'and t.actualizado_en <= now() + interval ''5 minutes'')', v_tabla)
                into v_viejo using (v_fila ->> 'id')::uuid, (v_fila ->> 'actualizado_en')::timestamptz;
            if v_viejo then
                execute format('update public.%I set id = id where id = $1', v_tabla) using (v_fila ->> 'id')::uuid;
                v_total := v_total + 1;
                continue;
            end if;
        end if;

        select string_agg(quote_ident(a.attname), ', ' order by a.attnum)
        into v_columnas
        from pg_attribute a
        where a.attrelid = ('public.' || quote_ident(v_tabla))::regclass
          and a.attnum > 0 and not a.attisdropped
          and a.attname not in ('sincronizado_en', 'auth_user_id')
          and v_fila ? a.attname;

        v_accion := 'nothing';
        if has_table_privilege(('public.' || quote_ident(v_tabla))::regclass, 'UPDATE') then
            select coalesce('update set ' || string_agg(format('%1$I = excluded.%1$I', a.attname), ', '), 'nothing')
            into v_accion
            from pg_attribute a
            where a.attrelid = ('public.' || quote_ident(v_tabla))::regclass
              and a.attnum > 0 and not a.attisdropped
              and a.attname not in ('sincronizado_en', 'auth_user_id', v_llave)
              and v_fila ? a.attname;
        end if;

        execute format('insert into public.%I (%s) select %s from jsonb_populate_record(null::public.%I, $1) '
                       'on conflict (%I) do %s',
                       v_tabla, v_columnas, v_columnas, v_tabla, v_llave, v_accion)
            using v_fila;

        if v_tabla = 'usuarios' and v_fila ? 'password_hash' then
            insert into public.usuarios_credenciales (usuario_id, password_hash, actualizado_en)
            values ((v_fila ->> 'id')::uuid, v_fila ->> 'password_hash',
                    coalesce((v_fila ->> 'actualizado_en')::timestamptz, now()))
            on conflict (usuario_id) do update
                set password_hash = excluded.password_hash,
                    actualizado_en = excluded.actualizado_en
                where public.usuarios_credenciales.password_hash is distinct from excluded.password_hash;
        end if;

        v_total := v_total + 1;
    end loop;
    return v_total;
end;
$$;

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
