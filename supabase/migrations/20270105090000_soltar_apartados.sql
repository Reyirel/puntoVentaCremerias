-- =====================================================================
-- Soltar lo que se apartó y no se hizo
--
-- Al surtir varios pedidos a la vez, la caja los aparta uno por uno. Si uno
-- ya lo tenía otra computadora se detenía, pero los que sí alcanzó a apartar
-- se quedaban a su nombre para siempre: otro día se avisaba «ya lo están
-- haciendo en otra computadora» sin que nadie lo estuviera haciendo.
--
--   * apartar_documento dice además si se apartó en ese momento («nuevo»).
--   * soltar_documentos quita los de esa misma caja. Nunca una recepción ni
--     una cancelación de surtido (su clave no lleva «:»).
--   * Una caja desactivada ya no aparta nada.
--
-- Las cajas sin actualizar siguen igual.
-- =====================================================================

create or replace function public.apartar_documento(p_tipo text, p_clave text, p_dispositivo uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_dueno  uuid;
    v_nombre text;
    v_folio  text;
    v_nuevo  boolean;
begin
    if p_tipo is null or p_tipo not in ('RECEPCION_SURTIDO') then
        raise exception 'Tipo de documento no válido: %', p_tipo using errcode = '22023';
    end if;
    -- Cada caja solo aparta a su propio nombre, y solo si sigue activa.
    if not exists (select 1 from public.dispositivo d
                   where d.id = p_dispositivo and d.auth_user_id = auth.uid() and d.activo) then
        raise exception 'Esta cuenta no corresponde a la caja %', p_dispositivo using errcode = '42501';
    end if;

    -- Recepciones que ya subieron antes de existir este candado.
    select r.folio into v_folio
    from public.recepciones_surtido r
    where r.surtido_id::text = p_clave
    limit 1;
    if v_folio is not null
       and not exists (select 1 from public.documentos_apartados a
                       where a.tipo = p_tipo and a.clave = p_clave and a.dispositivo_id = p_dispositivo) then
        return jsonb_build_object('mio', false, 'nombre', 'otra computadora (folio ' || v_folio || ')');
    end if;

    insert into public.documentos_apartados (tipo, clave, dispositivo_id)
    values (p_tipo, p_clave, p_dispositivo)
    on conflict (tipo, clave) do nothing;
    v_nuevo := found;

    select a.dispositivo_id, d.nombre into v_dueno, v_nombre
    from public.documentos_apartados a
    join public.dispositivo d on d.id = a.dispositivo_id
    where a.tipo = p_tipo and a.clave = p_clave;

    return jsonb_build_object('mio', v_dueno = p_dispositivo, 'nombre', v_nombre, 'nuevo', v_nuevo);
end;
$$;

revoke all on function public.apartar_documento(text, text, uuid) from public, anon;
grant execute on function public.apartar_documento(text, text, uuid) to authenticated;

create function public.soltar_documentos(p_claves text[], p_dispositivo uuid)
returns integer
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_cuantos integer;
begin
    if not exists (select 1 from public.dispositivo d where d.id = p_dispositivo and d.auth_user_id = auth.uid()) then
        raise exception 'Esta cuenta no corresponde a la caja %', p_dispositivo using errcode = '42501';
    end if;
    delete from public.documentos_apartados
    where tipo = 'RECEPCION_SURTIDO' and dispositivo_id = p_dispositivo
      and clave = any (p_claves) and position(':' in clave) > 0;
    get diagnostics v_cuantos = row_count;
    return v_cuantos;
end;
$$;

revoke all on function public.soltar_documentos(text[], uuid) from public, anon;
grant execute on function public.soltar_documentos(text[], uuid) to authenticated;
