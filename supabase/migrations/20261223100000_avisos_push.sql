-- =====================================================================
-- Avisos push al administrador (notificaciones con el panel cerrado)
--
--   * Cada equipo (teléfono o computadora) donde un administrador activa
--     "Avisarme en este equipo" en la campana del panel queda en
--     push_suscripciones. La web la registra con push_suscribir.
--   * Cada 5 minutos pg_cron corre privado.push_disparar(): busca lo
--     urgente que apareció desde la última vez (falla crítica en el
--     chequeo, camión sin señal, envíos con error, cortes con diferencia,
--     productos bajo el mínimo) y, solo si hay algo, llama a la función
--     Edge avisos-push, que lo manda a cada equipo suscrito.
--   * Cada cosa se avisa una sola vez (privado.push_enviados). Un camión
--     que recupera la señal y la vuelve a perder se avisa otra vez.
--   * Lo que ya existía al aplicar esta migración no se avisa.
--
-- Secretos (no van aquí; se guardan aparte, ver README):
--   * Vault: avisos_push_url (URL de la función) y avisos_push_secreto
--     (lo que la base manda a la función para que sepa que es ella).
--   * Secretos de la función: AVISOS_PUSH_SECRETO (el mismo), y las llaves
--     VAPID_PUBLIC_KEY, VAPID_PRIVATE_KEY y VAPID_SUBJECT.
--   Sin los de Vault (p. ej. en una base local) no se llama a nada.
-- =====================================================================

create extension if not exists pg_cron;
create extension if not exists pg_net with schema extensions;

-- ---------------------------------------------------------------------
-- Equipos suscritos
-- ---------------------------------------------------------------------

create table public.push_suscripciones (
    id              uuid primary key default gen_random_uuid(),
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    -- Dirección del servicio push del navegador (Google, Mozilla, Apple, Microsoft).
    endpoint        text not null unique,
    p256dh          text not null,
    auth            text not null,
    dispositivo     text,
    activo          boolean not null default true,
    ultimo_envio_en timestamptz,
    ultimo_error    text,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now()
);

create index idx_push_suscripciones_activas on public.push_suscripciones (usuario_id) where activo;

-- Nadie la lee ni la cambia por la API: solo con push_suscribir /
-- push_desuscribir y la función Edge (service_role). Tampoco baja a las cajas.
alter table public.push_suscripciones enable row level security;
revoke all on public.push_suscripciones from anon, authenticated;
grant select, insert, update on public.push_suscripciones to service_role;

-- Lo que ya se avisó (clave = qué cosa). Se limpia a los 30 días.
create table privado.push_enviados (
    clave      text primary key,
    enviado_en timestamptz not null default now()
);

revoke all on privado.push_enviados from public, anon, authenticated;

-- ---------------------------------------------------------------------
-- La web registra o quita este equipo
-- ---------------------------------------------------------------------

-- Solo direcciones de los servicios push de los navegadores (la función
-- Edge manda ahí; así no se le puede pedir que llame a cualquier sitio).
create function privado.es_servicio_push(p_endpoint text)
returns boolean
language sql
immutable
set search_path = ''
as $$
    select coalesce(p_endpoint, '') ~* '^https://([a-z0-9-]+\.)*(fcm\.googleapis\.com|push\.services\.mozilla\.com|notify\.windows\.com|push\.apple\.com)/'
$$;

create function public.push_suscribir(p_endpoint text, p_p256dh text, p_auth text, p_dispositivo text default null)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_usuario uuid := privado.usuario_actual();
begin
    if v_usuario is null or privado.rol_actual() is distinct from 'ADMINISTRADOR' then
        raise exception 'Solo el administrador recibe los avisos en su equipo' using errcode = '42501';
    end if;
    if not privado.es_servicio_push(p_endpoint) or coalesce(p_p256dh, '') = '' or coalesce(p_auth, '') = '' then
        raise exception 'La suscripción del navegador no es válida' using errcode = '22023';
    end if;

    insert into public.push_suscripciones (usuario_id, endpoint, p256dh, auth, dispositivo)
    values (v_usuario, p_endpoint, p_p256dh, p_auth, left(p_dispositivo, 300))
    on conflict (endpoint) do update
        set usuario_id     = excluded.usuario_id,
            p256dh         = excluded.p256dh,
            auth           = excluded.auth,
            dispositivo    = excluded.dispositivo,
            activo         = true,
            ultimo_error   = null,
            actualizado_en = now();
end;
$$;

create function public.push_desuscribir(p_endpoint text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
    update public.push_suscripciones
    set activo = false, actualizado_en = now()
    where endpoint = p_endpoint
      and (usuario_id = privado.usuario_actual() or privado.es_admin());
end;
$$;

revoke all on function public.push_suscribir(text, text, text, text), public.push_desuscribir(text) from public, anon;
grant execute on function public.push_suscribir(text, text, text, text), public.push_desuscribir(text) to authenticated;

-- ---------------------------------------------------------------------
-- Qué hay que avisar
-- ---------------------------------------------------------------------

-- Marca como avisado lo nuevo y regresa los avisos a mandar:
-- [{"tag", "titulo", "texto", "path"}, …], uno por tipo.
-- Mismas reglas que la campana del panel (src/hooks/useAvisos.js).
create function privado.push_por_avisar()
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
        where e.estado = 'ERROR'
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
        where o.estado = 'PENDIENTE'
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

-- Lo corre pg_cron. Si hay algo nuevo y alguien a quién avisarle, llama a la
-- función Edge (sin esperar respuesta: pg_net la hace por fuera).
create function privado.push_disparar()
returns bigint
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_avisos  jsonb := privado.push_por_avisar();
    v_url     text;
    v_secreto text;
begin
    -- Sin equipos suscritos lo nuevo igual queda marcado: al suscribirse no
    -- llega de golpe todo lo que pasó antes.
    if jsonb_array_length(v_avisos) = 0
       or not exists (select 1 from public.push_suscripciones where activo) then
        return null;
    end if;

    select max(decrypted_secret) filter (where name = 'avisos_push_url'),
           max(decrypted_secret) filter (where name = 'avisos_push_secreto')
    into v_url, v_secreto
    from vault.decrypted_secrets
    where name in ('avisos_push_url', 'avisos_push_secreto');
    if v_url is null or v_secreto is null then
        return null;
    end if;

    return net.http_post(
        url := v_url,
        body := jsonb_build_object('avisos', v_avisos),
        headers := jsonb_build_object('Content-Type', 'application/json', 'x-avisos-secreto', v_secreto),
        timeout_milliseconds := 30000);
end;
$$;

revoke all on function privado.es_servicio_push(text), privado.push_por_avisar(), privado.push_disparar() from public, anon, authenticated;

-- Lo que ya existe no se avisa.
select privado.push_por_avisar();

select cron.schedule('avisos-push', '*/5 * * * *', 'select privado.push_disparar()');
