-- =====================================================================
-- Estado de las cajas
--
-- Cada computadora avisa cada minuto que sigue viva: cuántos cambios tiene
-- por subir, cuántos le rechazó la nube y qué versión de la app usa. El
-- administrador lo ve en «Estado de las cajas» para saber qué computadora
-- está desconectada, atorada o sin actualizar.
--
-- Va en una tabla aparte de public.dispositivo a propósito: el aviso llega
-- cada minuto de cada caja y no debe marcar la caja como cambiada (eso haría
-- que todas las cajas la volvieran a bajar). Esta tabla no se sincroniza:
-- solo se lee con public.estado_cajas().
-- =====================================================================

create table public.estado_cajas (
    dispositivo_id  uuid primary key references public.dispositivo (id) on delete cascade,
    ultimo_contacto timestamptz not null default now(),
    pendientes      integer not null default 0 check (pendientes >= 0),
    rechazados      integer not null default 0 check (rechazados >= 0),
    version         text
);

-- Sin políticas: nadie la lee ni la escribe directo, solo con las funciones de abajo.
alter table public.estado_cajas enable row level security;

-- La caja de la sesión avisa cómo está. Una cuenta que no es caja no hace nada.
create function public.reportar_estado_caja(p_pendientes integer, p_rechazados integer, p_version text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_caja uuid := privado.dispositivo_actual();
begin
    if v_caja is null then
        return;
    end if;
    insert into public.estado_cajas (dispositivo_id, ultimo_contacto, pendientes, rechazados, version)
    values (v_caja, now(), greatest(coalesce(p_pendientes, 0), 0), greatest(coalesce(p_rechazados, 0), 0),
            left(p_version, 40))
    on conflict (dispositivo_id) do update
        set ultimo_contacto = excluded.ultimo_contacto,
            pendientes      = excluded.pendientes,
            rechazados      = excluded.rechazados,
            version         = excluded.version;
end;
$$;

-- Todas las cajas con su último aviso y quién tiene turno abierto en cada una.
-- Solo el administrador (o una caja del almacén central). «ahora» es la hora
-- del servidor, para calcular «hace cuánto» sin depender del reloj de la caja.
create function public.estado_cajas()
returns table (
    dispositivo_id  uuid,
    nombre          text,
    sucursal_id     uuid,
    sucursal        text,
    activo          boolean,
    ultimo_contacto timestamptz,
    pendientes      integer,
    rechazados      integer,
    version         text,
    turno_de        text,
    turno_desde     timestamptz,
    ahora           timestamptz
)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if not privado.es_admin() then
        raise exception 'Solo el administrador puede ver el estado de las cajas' using errcode = '42501';
    end if;
    return query
        select d.id, d.nombre, d.sucursal_id, s.nombre, d.activo,
               e.ultimo_contacto, coalesce(e.pendientes, 0), coalesce(e.rechazados, 0), e.version,
               u.nombre_completo, t.abierto_en, now()
        from public.dispositivo d
        left join public.sucursales s on s.id = d.sucursal_id
        left join public.estado_cajas e on e.dispositivo_id = d.id
        left join lateral (
            select tc.usuario_id, tc.abierto_en
            from public.turnos_caja tc
            where tc.dispositivo_id = d.id and tc.estado = 'ABIERTO'
            order by tc.abierto_en desc
            limit 1) t on true
        left join public.usuarios u on u.id = t.usuario_id
        order by s.nombre nulls last, d.nombre;
end;
$$;

revoke all on function public.reportar_estado_caja(integer, integer, text) from public, anon;
revoke all on function public.estado_cajas() from public, anon;
grant execute on function public.reportar_estado_caja(integer, integer, text) to authenticated;
grant execute on function public.estado_cajas() to authenticated;
