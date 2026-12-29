-- =====================================================================
-- Ventas sumadas por sucursal y día, para las metas de la app
--
-- La app traía las ventas del mes una por una para sumarlas, hasta 20,000.
-- Con muchas sucursales no cabían y no se podía sacar el avance de la meta.
-- Aquí la nube manda la suma ya hecha: un renglón por sucursal y día.
--
--   * El administrador ve todas; los demás solo su sucursal (como en ventas).
--   * Lo devuelto se resta el día de la devolución, como en la caja.
--   * Solo ventas de las cajas: lo del camión está en «Rutas».
--
-- Solo agrega una función de consulta. No modifica ningún dato. Sin ella, la
-- app sigue sumando como antes.
-- =====================================================================

create function public.ventas_por_dia(p_desde timestamptz, p_hasta timestamptz, p_zona text default 'America/Mexico_City')
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
    v_todas    boolean := privado.es_admin();
    v_sucursal uuid := privado.sucursal_actual();
begin
    if not v_todas and v_sucursal is null then
        raise exception 'Tu cuenta no tiene sucursal' using errcode = '42501';
    end if;
    if p_desde is null or p_hasta is null or p_hasta <= p_desde or p_hasta > p_desde + interval '370 days' then
        raise exception 'Elige un periodo de un año o menos' using errcode = '22023';
    end if;

    return (with
    renglones as (
        select v.sucursal_id, (v.fecha at time zone p_zona)::date as dia, v.total_centavos as vendido, 0::bigint as devuelto, 1 as ticket
        from public.ventas v
        where v.estado = 'COMPLETADA' and v.fecha >= p_desde and v.fecha < p_hasta and (v_todas or v.sucursal_id = v_sucursal)
        union all
        select d.sucursal_id, (d.fecha at time zone p_zona)::date, 0, d.reembolso_centavos, 0
        from public.devoluciones_venta d
        where d.fecha >= p_desde and d.fecha < p_hasta and (v_todas or d.sucursal_id = v_sucursal)
    ),
    dias as (
        select sucursal_id, dia, sum(vendido) - sum(devuelto) as centavos, sum(ticket) as tickets
        from renglones group by sucursal_id, dia
    )
    select coalesce(jsonb_agg(jsonb_build_object('sucursal_id', sucursal_id, 'dia', dia, 'centavos', centavos, 'tickets', tickets)
                              order by dia, sucursal_id), '[]')
    from dias);
end;
$$;

comment on function public.ventas_por_dia(timestamptz, timestamptz, text) is
    'Venta (menos devoluciones) y tickets por sucursal y día. El administrador ve todas; los demás, la suya.';

revoke all on function public.ventas_por_dia(timestamptz, timestamptz, text) from public, anon;
grant execute on function public.ventas_por_dia(timestamptz, timestamptz, text) to authenticated;
