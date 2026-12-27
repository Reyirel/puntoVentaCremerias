-- =====================================================================
-- 1. registrar_caja ya no convierte cualquier cuenta suelta en caja
--    Una caja ve y cambia todo, así que solo la crea la función
--    vincular-caja (con un administrador). Antes, la cuenta web que se le
--    reemplazaba a una persona podía registrarse como caja.
-- 2. Lo ya resuelto no regresa a pendiente (órdenes, sobrantes, bloqueos)
-- 3. Un cambio viejo tampoco pisa a uno nuevo en los días sin venta de
--    cada sucursal ni en la configuración general
-- 4. Un turno con su corte no se vuelve a abrir ni una venta cancelada
--    vuelve a contar
-- 5. Los gramos vendidos se guardan en cada renglón de venta: corregir el
--    gramaje de un producto ya no cambia los kilos ni los bonos pasados
-- =====================================================================

create or replace function public.registrar_caja(p_id uuid, p_nombre text, p_sucursal_id uuid)
returns public.dispositivo
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_caja public.dispositivo;
begin
    if auth.uid() is null then
        raise exception 'Hay que iniciar sesión con la cuenta de la caja' using errcode = '42501';
    end if;
    -- La sucursal no se toma de aquí: la que vale es la que ya tiene en la nube.
    update public.dispositivo set nombre = p_nombre
    where id = p_id and auth_user_id = auth.uid() and activo
    returning * into v_caja;
    if v_caja.id is null then
        raise exception 'Esta computadora no está conectada a la nube: tiene que entrar un administrador para conectarla'
            using errcode = '42501';
    end if;
    return v_caja;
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
    v_id       text;
    v_tipo     text;
    v_columnas text;
    v_accion   text;
    v_viejo    boolean;
    v_total    integer := 0;
    v_catalogos constant text[] := array[
        'sucursales', 'usuarios', 'categorias', 'productos', 'presentaciones', 'proveedores',
        'limites_sucursal', 'reglas_precio', 'escalas_precio', 'reglas_comision', 'comisiones_ganancia', 'metas_sucursal',
        'horarios', 'gastos', 'nomina_semanal', 'claves_sat', 'caducidades_lote', 'componentes_paquete',
        'cargas_combustible', 'alertas_sucursal', 'configuracion_general'];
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
-- Gramos vendidos
-- ---------------------------------------------------------------------

alter table public.venta_detalle add column gramos_netos numeric(12, 3);

-- Lo ya vendido se llena sin marcarlo como recién cambiado: si no, todas las cajas volverían a bajar todas
-- sus ventas (cada caja llena las suyas con la misma cuenta).
alter table public.venta_detalle disable trigger user;
update public.venta_detalle d
set gramos_netos = greatest(0, coalesce(p.gramaje_gramos, case p.unidad when 'KG' then 1000 else 0 end) - p.merma_gramos)
from public.productos p
where p.id = d.producto_id;
alter table public.venta_detalle enable trigger user;

-- Las ventas de ruta y las cajas con una versión anterior no mandan los gramos: se ponen al llegar.
create function privado.poner_gramos_netos()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
    new.gramos_netos := (
        select greatest(0, coalesce(p.gramaje_gramos, case p.unidad when 'KG' then 1000 else 0 end) - p.merma_gramos)
        from public.productos p where p.id = new.producto_id);
    return new;
end;
$$;

create trigger poner_gramos_netos before insert on public.venta_detalle
for each row when (new.gramos_netos is null) execute function privado.poner_gramos_netos();
