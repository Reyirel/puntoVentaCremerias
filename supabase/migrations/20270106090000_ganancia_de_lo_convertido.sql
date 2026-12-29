-- =====================================================================
-- «Quién gana» en la app: lo que la tienda convirtió también cuenta
--
-- Cuando una tienda convierte mercancía (una barra en paquetes), la ganancia
-- del almacén se perdía al vender lo nuevo: aparecía como ganancia de la tienda.
-- La caja ya lo suma bien (IndicadoresRepository.MARGEN); aquí se hace la
-- misma cuenta, también con lo que se convierte dos veces.
--
-- Solo cambia la función de consulta. No modifica ningún dato.
-- =====================================================================

create index if not exists idx_transformaciones_lote_destino on public.transformaciones (lote_destino_id);

create or replace function public.quien_gana(p_desde timestamptz, p_hasta timestamptz)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if not privado.es_admin() then
        raise exception 'Solo el administrador ve las ganancias' using errcode = '42501';
    end if;
    if p_desde is null or p_hasta is null or p_hasta <= p_desde or p_hasta > p_desde + interval '370 days' then
        raise exception 'Elige un mes' using errcode = '22023';
    end if;

    return (with recursive
    vende as (
        select s.id, s.nombre, s.activo, s.tipo from public.sucursales s
        where s.eliminado_en is null and not s.es_almacen
          and (s.tipo <> 'RUTA' or exists (select 1 from public.ruta_ventas v where v.sucursal_id = s.id))
    ),
    ventas as materialized (
        select id, sucursal_id, total_centavos from public.ventas
        where estado = 'COMPLETADA' and fecha >= p_desde and fecha < p_hasta
        union all
        select id, sucursal_id, total_centavos from public.ruta_ventas
        where estado = 'COMPLETADA' and fecha >= p_desde and fecha < p_hasta
    ),
    -- Cada salida o entrada de mercancía que cuenta en el mes, y por qué. La sucursal es la del documento.
    movs as materialized (
        select 'VENTA' as que, v.sucursal_id, m.sucursal_id as sucursal_lote, m.producto_id, m.lote_id, m.cantidad, null::uuid as documento
        from ventas v join public.movimientos_inventario m on m.referencia_id = v.id and m.tipo = 'VENTA'
        union all
        select 'REGRESO', m.sucursal_id, m.sucursal_id, m.producto_id, m.lote_id, m.cantidad, null
        from public.movimientos_inventario m
        where m.tipo = 'DEVOLUCION_CLIENTE' and m.fecha >= p_desde and m.fecha < p_hasta
        union all
        select 'MERMA', x.sucursal_id, m.sucursal_id, m.producto_id, m.lote_id, m.cantidad, null
        from public.mermas x join public.movimientos_inventario m on m.referencia_id = x.id and m.tipo = 'MERMA'
        where x.fecha >= p_desde and x.fecha < p_hasta
        union all
        select case when a.motivo in ('CADUCIDAD', 'DANO') then 'AJUSTE' else 'CONTEO' end,
               a.sucursal_id, m.sucursal_id, a.producto_id, m.lote_id, m.cantidad, null
        from public.ajustes_inventario a join public.movimientos_inventario m on m.referencia_id = a.id and m.tipo = 'AJUSTE'
        where a.fecha >= p_desde and a.fecha < p_hasta and a.motivo in ('CADUCIDAD', 'DANO', 'FALTANTE', 'SOBRANTE')
        union all
        select 'NO_ACEPTADO', d.sucursal_id, m.sucursal_id, m.producto_id, m.lote_id, m.cantidad, d.id
        from public.devoluciones_sucursal d
        join public.movimientos_inventario m on m.referencia_id = d.id and m.tipo = 'DEVOLUCION_SUCURSAL_SALIDA'
        where d.fecha >= p_desde and d.fecha < p_hasta and d.nota_credito_centavos = 0
    ),
    camino as materialized (
        select r.sucursal_id, x.lote_id, a.cantidad,
               exists (select 1 from public.movimientos_credito k where k.referencia_id = a.id and k.tipo = 'CARGO')
               or (a.nota_credito_centavos = 0
                   and exists (select 1 from public.movimientos_credito k where k.surtido_id = r.surtido_id
                               and k.tipo = 'CARGO' and k.referencia_id = r.surtido_id)) as lo_pago_la_tienda
        from public.aclaraciones_surtido a
        join public.recepcion_surtido_detalle x on x.id = a.recepcion_detalle_id
        join public.recepciones_surtido r on r.id = x.recepcion_id
        where a.decision = 'PERDIDA' and a.fecha >= p_desde and a.fecha < p_hasta
    ),
    recibido as materialized (
        select r.sucursal_id, x.lote_id, x.cantidad_recibida
        from public.recepciones_surtido r join public.recepcion_surtido_detalle x on x.recepcion_id = r.id
        where r.fecha >= p_desde and r.fecha < p_hasta
    ),
    entradas as materialized (
        select l.id, l.costo_unitario_centavos, l.referencia_id
        from public.lotes l
        where l.id in (select lote_id from movs union select lote_id from camino union select lote_id from recibido)
    ),
    -- El costo sin redondear, de donde salió esa entrada. Si no cuadra con lo guardado, vale lo guardado.
    candidatos as (
        select e.id, 1 as orden, d.importe_centavos::numeric / d.cantidad_recibida_base as costo
        from entradas e join public.compra_detalle d on d.lote_id = e.id
        union all
        select e.id, 2, d.costo_total_centavos::numeric / d.cantidad
        from entradas e join public.surtido_detalle d on d.lote_destino_id = e.id
        union all
        select e.id, 3, t.costo_origen_centavos::numeric / t.cantidad_destino
        from entradas e join public.transformaciones t on t.lote_destino_id = e.id
        union all
        select e.id, 4, d.costo_centavos::numeric / d.cantidad
        from entradas e join public.devolucion_sucursal_detalle d on d.lote_destino_id = e.id
        union all
        select e.id, 5, k.costo_centavos::numeric / k.cantidad
        from entradas e join public.paquetes_armados k on k.lote_id = e.id
        union all
        select e.id, 6, s.costo_total_centavos::numeric / s.cantidad
        from entradas e
        join public.aclaraciones_surtido a on a.id = e.referencia_id
        join public.recepcion_surtido_detalle r on r.id = a.recepcion_detalle_id
        join public.surtido_detalle s on s.lote_destino_id = r.lote_id
    ),
    exactos as materialized (
        select distinct on (c.id) c.id, c.costo
        from candidatos c join entradas e on e.id = c.id
        where round(c.costo) = e.costo_unitario_centavos
        order by c.id, c.orden
    ),
    costos as materialized (
        select e.id, coalesce(x.costo, e.costo_unitario_centavos::numeric) as costo
        from entradas e left join exactos x on x.id = e.id
    ),
    -- Lo convertido: cuánto de cada entrada de donde salió lleva una pieza o kilo de lo nuevo, hasta llegar a lo surtido.
    partes_convertidas(id, origen, parte) as (
        select t.lote_destino_id, m.lote_id, -m.cantidad::numeric / t.cantidad_destino
        from entradas e join public.transformaciones t on t.lote_destino_id = e.id
        join public.movimientos_inventario m on m.referencia_id = t.id and m.tipo = 'TRANSFORMACION_SALIDA'
        union all
        select p.id, m.lote_id, p.parte * -m.cantidad / t.cantidad_destino
        from partes_convertidas p join public.transformaciones t on t.lote_destino_id = p.origen
        join public.movimientos_inventario m on m.referencia_id = t.id and m.tipo = 'TRANSFORMACION_SALIDA'
    ),
    -- Lo que el almacén le gana por pieza o kilo: a cuánto se la dio a la tienda menos lo que le costó.
    surtidos_margen as materialized (
        select d.lote_destino_id as id,
               sum(coalesce(d.importe_interno_centavos, d.costo_total_centavos) - d.costo_total_centavos)::numeric / sum(d.cantidad) as margen
        from public.surtido_detalle d
        where d.lote_destino_id in (select id from entradas union select origen from partes_convertidas)
        group by d.lote_destino_id
    ),
    margenes as materialized (
        select s.id, s.margen from surtidos_margen s join entradas e on e.id = s.id
        union all
        select p.id, sum(p.parte * s.margen) from partes_convertidas p join surtidos_margen s on s.id = p.origen
        group by p.id
    ),
    malas as (
        select d.devolucion_id, d.producto_id, sum(d.cantidad) as todas,
               coalesce(sum(d.cantidad) filter (where d.estado_producto <> 'VENDIBLE'), 0) as malas
        from public.devolucion_sucursal_detalle d
        where d.devolucion_id in (select documento from movs)
        group by d.devolucion_id, d.producto_id
    ),
    -- Un renglón por sucursal y concepto, cada uno redondeado por su cuenta como en la caja
    partes as (
        select sucursal_id, 'venta' as parte, sum(total_centavos)::numeric as n from ventas group by 1
        union all
        select sucursal_id, 'venta', -sum(reembolso_centavos) from public.devoluciones_venta
        where fecha >= p_desde and fecha < p_hasta group by 1
        union all
        select m.sucursal_id, 'costo', round(sum(-m.cantidad * coalesce(c.costo,
                   (select l.costo_unitario_centavos from public.lotes l
                    where c.id is null and l.producto_id = m.producto_id and l.sucursal_id = m.sucursal_lote
                    order by l.fecha_ingreso desc limit 1), 0)))
        from movs m left join costos c on c.id = m.lote_id where m.que = 'VENTA' group by 1
        union all
        select m.sucursal_id, 'costo', -round(sum(m.cantidad * c.costo))
        from movs m join costos c on c.id = m.lote_id where m.que = 'REGRESO' group by 1
        union all
        select sucursal_id, 'perdido', sum(costo_centavos) from public.mermas
        where fecha >= p_desde and fecha < p_hasta group by 1
        union all
        select sucursal_id, 'perdido', -sum(costo_centavos) from public.ajustes_inventario
        where fecha >= p_desde and fecha < p_hasta and motivo in ('CADUCIDAD', 'DANO') group by 1
        union all
        select sucursal_id, 'perdido', sum(greatest(0, falta))
        from (select sucursal_id, -sum(costo_centavos) as falta from public.ajustes_inventario
              where fecha >= p_desde and fecha < p_hasta and motivo in ('FALTANTE', 'SOBRANTE')
              group by sucursal_id, producto_id) f group by 1
        union all
        select k.sucursal_id, 'perdido', round(sum(k.cantidad * c.costo))
        from camino k join costos c on c.id = k.lote_id group by 1
        union all
        select v.sucursal_id, 'perdido', sum(x.costo_centavos)
        from public.devoluciones_sucursal v join public.devolucion_sucursal_detalle x on x.devolucion_id = v.id
        where v.fecha >= p_desde and v.fecha < p_hasta and x.estado_producto <> 'VENDIBLE' group by 1
        union all
        select m.sucursal_id, 'almacen', round(sum(-m.cantidad * g.margen))
        from movs m join margenes g on g.id = m.lote_id
        where m.que in ('VENTA', 'REGRESO', 'MERMA', 'AJUSTE') group by m.sucursal_id, m.que
        union all
        select sucursal_id, 'almacen', round(sum(greatest(0, falta)))
        from (select m.sucursal_id, sum(-m.cantidad * g.margen) as falta
              from movs m join margenes g on g.id = m.lote_id
              where m.que = 'CONTEO' group by m.sucursal_id, m.producto_id) f group by 1
        union all
        select m.sucursal_id, 'almacen', round(sum(-m.cantidad * g.margen * x.malas / x.todas))
        from movs m join malas x on x.devolucion_id = m.documento and x.producto_id = m.producto_id
        join margenes g on g.id = m.lote_id
        where m.que = 'NO_ACEPTADO' group by 1
        union all
        -- Lo perdido en el camino: si la tienda lo pagó, el almacén ganó igual; si no, pierde lo que le costó
        select k.sucursal_id, 'almacen', round(sum(case when k.lo_pago_la_tienda then k.cantidad * g.margen else -k.cantidad * c.costo end))
        from camino k join costos c on c.id = k.lote_id join margenes g on g.id = k.lote_id group by 1
        union all
        select v.sucursal_id, 'almacen', -sum(x.costo_centavos)
        from public.devoluciones_sucursal v join public.devolucion_sucursal_detalle x on x.devolucion_id = v.id
        where v.fecha >= p_desde and v.fecha < p_hasta and x.estado_producto <> 'VENDIBLE' and v.nota_credito_centavos > 0 group by 1
        union all
        select r.sucursal_id, 'recibido', round(sum(r.cantidad_recibida * g.margen))
        from recibido r join margenes g on g.id = r.lote_id group by 1
    ),
    sumas as (
        select s.id, s.nombre, s.activo, s.tipo,
               coalesce(sum(p.n) filter (where p.parte = 'venta'), 0)::bigint as venta,
               coalesce(sum(case p.parte when 'venta' then p.n when 'costo' then -p.n when 'perdido' then -p.n end), 0)::bigint as ganancia,
               coalesce(sum(p.n) filter (where p.parte = 'almacen'), 0)::bigint as almacen,
               coalesce(sum(p.n) filter (where p.parte = 'recibido'), 0)::bigint as recibido
        from vende s left join partes p on p.sucursal_id = s.id
        group by s.id, s.nombre, s.activo, s.tipo
    )
    select coalesce(jsonb_agg(jsonb_build_object('sucursal_id', id, 'sucursal', nombre, 'es_ruta', tipo = 'RUTA',
                                                 'venta_centavos', venta, 'ganancia_centavos', ganancia,
                                                 'almacen_centavos', almacen, 'recibido_centavos', recibido)
                              order by tipo = 'RUTA', nombre), '[]')
    from sumas where activo or venta <> 0 or ganancia <> 0);
end;
$$;
