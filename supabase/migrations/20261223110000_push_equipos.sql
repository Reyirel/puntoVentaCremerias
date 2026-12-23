-- =====================================================================
-- Equipos que reciben los avisos push
--
-- El administrador ve en el panel qué equipos (de cualquier
-- administrador) reciben los avisos y puede quitar uno, por ejemplo un
-- teléfono perdido. push_suscripciones sigue cerrada a la API: solo se
-- ve lo necesario y solo con estas funciones.
-- =====================================================================

-- p_endpoint: la suscripción del equipo que pregunta, para marcar "este equipo".
create function public.push_equipos(p_endpoint text default null)
returns table (
    id              uuid,
    usuario         text,
    dispositivo     text,
    creado_en       timestamptz,
    ultimo_envio_en timestamptz,
    ultimo_error    text,
    es_este         boolean
)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if privado.usuario_actual() is null or privado.rol_actual() is distinct from 'ADMINISTRADOR' then
        raise exception 'Solo el administrador ve los equipos que reciben avisos' using errcode = '42501';
    end if;
    return query
        select p.id, u.nombre_completo, p.dispositivo, p.creado_en, p.ultimo_envio_en, p.ultimo_error,
               p.endpoint = p_endpoint
        from public.push_suscripciones p
        join public.usuarios u on u.id = p.usuario_id
        where p.activo
        order by (p.endpoint = p_endpoint) desc nulls last, p.creado_en desc;
end;
$$;

create function public.push_quitar(p_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
    if privado.usuario_actual() is null or privado.rol_actual() is distinct from 'ADMINISTRADOR' then
        raise exception 'Solo el administrador quita equipos' using errcode = '42501';
    end if;
    update public.push_suscripciones
    set activo = false, ultimo_error = 'Quitado desde el panel', actualizado_en = now()
    where id = p_id;
end;
$$;

revoke all on function public.push_equipos(text), public.push_quitar(uuid) from public, anon;
grant execute on function public.push_equipos(text), public.push_quitar(uuid) to authenticated;
