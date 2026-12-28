-- =====================================================================
-- 1. Un cambio con fecha del futuro (reloj mal puesto) cuenta como de ahora
-- 2. Editar a alguien sin saber que ya se dio de baja no lo revive
-- 3. Solo las cajas y el administrador escriben la operación (ventas,
--    cortes, inventario…). La app de los choferes usa sus funciones ruta_*
-- 4. Los intentos de contraseña se cuentan de uno en uno
-- =====================================================================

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
    v_id       text;
    v_tipo     text;
    v_columnas text;
    v_accion   text;
    v_viejo    boolean;
    v_baja     jsonb;
    v_total    integer := 0;
    v_catalogos constant text[] := array[
        'sucursales', 'usuarios', 'categorias', 'productos', 'presentaciones', 'proveedores',
        'limites_sucursal', 'reglas_precio', 'escalas_precio', 'reglas_comision', 'comisiones_ganancia', 'metas_sucursal',
        'horarios', 'gastos', 'nomina_semanal', 'claves_sat', 'caducidades_lote', 'componentes_paquete',
        'cargas_combustible', 'alertas_sucursal', 'configuracion_general'];
    v_con_baja constant text[] := array[
        'sucursales', 'usuarios', 'categorias', 'productos', 'presentaciones', 'proveedores',
        'reglas_precio', 'escalas_precio', 'reglas_comision', 'comisiones_ganancia'];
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
        v_id := v_fila ->> v_llave;
        v_tipo := case v_tabla when 'configuracion_general' then 'text' else 'uuid' end;

        -- Una fecha del futuro (reloj adelantado) haría que ese cambio ganara siempre: se toma como de ahora.
        if (v_fila ->> 'actualizado_en')::timestamptz > now() + interval '5 minutes' then
            v_fila := jsonb_set(v_fila, '{actualizado_en}', to_jsonb(now()));
        end if;

        -- La caja dice qué versión conocía ("base"). Si después alguien lo dio de baja en otro lado y ella no se
        -- había enterado, entra lo demás que cambió, pero la baja se queda. Quien ya la conoce sí puede reactivarlo.
        if v_tabla = any (v_con_baja) and v_cambio ->> 'base' is not null then
            execute format('select to_jsonb(t) from public.%I t where t.id = $1::uuid '
                           'and (not t.activo or t.eliminado_en is not null) '
                           'and abs(extract(epoch from t.actualizado_en - $2)) > 0.002', v_tabla)
                into v_baja using v_id, (v_cambio ->> 'base')::timestamptz;
            if v_baja is not null then
                v_fila := v_fila || jsonb_build_object('activo', v_baja -> 'activo', 'eliminado_en', v_baja -> 'eliminado_en');
            end if;
        end if;

        -- Lo que comparten varias cajas: un cambio hecho antes (una caja que estuvo sin internet) no pisa uno
        -- más nuevo. Se marca como recién sincronizado para que esa caja vuelva a bajar el bueno. Una fecha
        -- del futuro (reloj mal puesto) no cuenta: si no, ya nadie podría cambiar ese registro.
        if v_tabla = any (v_catalogos) and v_fila ->> 'actualizado_en' is not null then
            execute format('select exists (select 1 from public.%I t where t.%I = $1::%s and t.actualizado_en > $2 '
                           'and t.actualizado_en <= now() + interval ''5 minutes'')', v_tabla, v_llave, v_tipo)
                into v_viejo using v_id, (v_fila ->> 'actualizado_en')::timestamptz;
            if v_viejo then
                execute format('update public.%1$I set %2$I = %2$I where %2$I = $1::%3$s', v_tabla, v_llave, v_tipo)
                    using v_id;
                v_total := v_total + 1;
                continue;
            end if;
        end if;

        -- Lo que ya se resolvió no regresa a pendiente: si se perdió la respuesta de una subida, la caja
        -- reenvía su copia de antes (una orden ya aprobada se podría surtir dos veces).
        v_viejo := case v_tabla
            when 'ordenes_reabastecimiento' then v_fila ->> 'estado' = 'PENDIENTE' and exists (
                select 1 from public.ordenes_reabastecimiento o where o.id = v_id::uuid and o.estado <> 'PENDIENTE')
            when 'sobrantes_surtido' then v_fila ->> 'decision' is null and exists (
                select 1 from public.sobrantes_surtido o where o.id = v_id::uuid and o.decision is not null)
            when 'bloqueos_acceso' then exists (
                select 1 from public.bloqueos_acceso o where o.id = v_id::uuid
                   and ((v_fila ->> 'estado' = 'PENDIENTE' and o.estado <> 'PENDIENTE')
                        or (v_fila ->> 'usado_en' is null and o.usado_en is not null)))
            when 'turnos_caja' then v_fila ->> 'estado' = 'ABIERTO' and exists (
                select 1 from public.turnos_caja o where o.id = v_id::uuid and o.estado <> 'ABIERTO')
            when 'ventas' then v_fila ->> 'estado' = 'COMPLETADA' and exists (
                select 1 from public.ventas o where o.id = v_id::uuid and o.estado = 'CANCELADA')
            else false
        end;
        if v_viejo then
            execute format('update public.%I set id = id where id = $1::uuid', v_tabla) using v_id;
            v_total := v_total + 1;
            continue;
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

-- ---------------------------------------------------------------------
-- Quién escribe la operación. privado.es_admin() vale para las cajas
-- conectadas y para el administrador; las demás cuentas solo consultan.
-- ---------------------------------------------------------------------

do $$
declare
    p record;
begin
    for p in
        select tablename, policyname, cmd
        from pg_policies
        where schemaname = 'public' and policyname in ('alta', 'cambio')
          and tablename in ('ajustes_inventario', 'bitacora', 'bitacora_accesos', 'bloqueos_acceso',
                            'devoluciones_venta', 'devolucion_venta_detalle', 'mermas', 'movimientos_caja',
                            'movimientos_inventario', 'ordenes_reabastecimiento', 'recepciones_surtido',
                            'recepcion_surtido_detalle', 'sesiones', 'transformaciones', 'turnos_caja',
                            'ventas', 'venta_detalle', 'venta_pagos')
    loop
        execute format('drop policy %I on public.%I', p.policyname, p.tablename);
        if p.cmd = 'INSERT' then
            execute format('create policy %I on public.%I for insert to authenticated '
                           'with check ((select privado.es_admin()))', p.policyname, p.tablename);
        else
            execute format('create policy %I on public.%I for update to authenticated '
                           'using ((select privado.es_admin())) with check ((select privado.es_admin()))',
                           p.policyname, p.tablename);
        end if;
    end loop;
end;
$$;

-- Lo esperado y la diferencia de un corte solo los ve la sede (en la caja ya era así).
drop policy leer on public.turnos_caja;
create policy leer on public.turnos_caja for select to authenticated using ((select privado.es_admin()));

-- ---------------------------------------------------------------------
-- Intentos de contraseña: se apunta antes de revisarla y de uno en uno por
-- usuario, así muchos a la vez no se brincan el límite. Devuelve el
-- intento (se borra si la contraseña era buena) o nulo si ya fueron muchos.
-- ---------------------------------------------------------------------

create function public.apuntar_intento(p_usuario text, p_motivo text, p_motivos text[], p_max integer, p_minutos integer)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_id uuid;
begin
    perform pg_advisory_xact_lock(hashtextextended('intento:' || lower(p_usuario), 0));
    if (select count(*) from public.bitacora_accesos b
        where b.usuario_texto = lower(p_usuario) and not b.exitoso and b.motivo = any (p_motivos)
          and b.fecha >= now() - make_interval(mins => p_minutos)) >= p_max then
        return null;
    end if;
    insert into public.bitacora_accesos (usuario_texto, usuario_id, exitoso, motivo, fecha)
    values (lower(p_usuario),
            (select u.id from public.usuarios u where lower(u.usuario) = lower(p_usuario) and u.activo
                                                  and u.eliminado_en is null limit 1),
            false, p_motivo, now())
    returning id into v_id;
    return v_id;
end;
$$;

revoke all on function public.apuntar_intento(text, text, text[], integer, integer) from public, anon, authenticated;
grant execute on function public.apuntar_intento(text, text, text[], integer, integer) to service_role;
