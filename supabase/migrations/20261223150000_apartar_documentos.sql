-- =====================================================================
-- Documentos que solo puede registrar UNA computadora
--
-- Una sucursal tiene varias cajas y cada una guarda en su propia base. Si
-- dos computadoras reciben el mismo surtido (casi al mismo tiempo, o una
-- sin internet), quedan dos recepciones y las diferencias se cuentan doble.
--
-- Antes de confirmar, la caja «aparta» el documento aquí: la primera
-- computadora que lo pide se queda con él y las demás reciben su nombre
-- para avisar «ya lo recibió Matriz · Caja 1». Si la caja no tiene
-- internet, pregunta al usuario y sigue (la venta no se detiene).
--
-- Solo se usa con apartar_documento (sin acceso directo a la tabla).
-- =====================================================================

create table public.documentos_apartados (
    tipo           text not null check (tipo in ('RECEPCION_SURTIDO')),
    clave          text not null,
    dispositivo_id uuid not null references public.dispositivo (id),
    creado_en      timestamptz not null default now(),
    primary key (tipo, clave)
);

alter table public.documentos_apartados enable row level security;

create function public.apartar_documento(p_tipo text, p_clave text, p_dispositivo uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_dueno  uuid;
    v_nombre text;
    v_folio  text;
begin
    if p_tipo is null or p_tipo not in ('RECEPCION_SURTIDO') then
        raise exception 'Tipo de documento no válido: %', p_tipo using errcode = '22023';
    end if;
    -- Cada caja solo aparta a su propio nombre.
    if not exists (select 1 from public.dispositivo d where d.id = p_dispositivo and d.auth_user_id = auth.uid()) then
        raise exception 'Esta cuenta no corresponde a la caja %', p_dispositivo using errcode = '42501';
    end if;

    -- Recepciones que ya subieron antes de existir este candado.
    if p_tipo = 'RECEPCION_SURTIDO' then
        select r.folio into v_folio
        from public.recepciones_surtido r
        where r.surtido_id::text = p_clave
        limit 1;
        if v_folio is not null
           and not exists (select 1 from public.documentos_apartados a
                           where a.tipo = p_tipo and a.clave = p_clave and a.dispositivo_id = p_dispositivo) then
            return jsonb_build_object('mio', false, 'nombre', 'otra computadora (folio ' || v_folio || ')');
        end if;
    end if;

    insert into public.documentos_apartados (tipo, clave, dispositivo_id)
    values (p_tipo, p_clave, p_dispositivo)
    on conflict (tipo, clave) do nothing;

    select a.dispositivo_id, d.nombre into v_dueno, v_nombre
    from public.documentos_apartados a
    join public.dispositivo d on d.id = a.dispositivo_id
    where a.tipo = p_tipo and a.clave = p_clave;

    return jsonb_build_object('mio', v_dueno = p_dispositivo, 'nombre', v_nombre);
end;
$$;

revoke all on function public.apartar_documento(text, text, uuid) from public, anon;
grant execute on function public.apartar_documento(text, text, uuid) to authenticated;
