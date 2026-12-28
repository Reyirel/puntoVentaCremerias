-- =====================================================================
-- 1. Productos que no entran sin fecha de caducidad
-- 2. Productos que una tienda dejó de vender (las demás siguen)
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan sus
-- cambios y los suben cuando aparezca.
-- =====================================================================

create table public.productos_con_caducidad (
    id              uuid primary key references public.productos (id) deferrable initially deferred,
    pide_desde      timestamptz,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

comment on table public.productos_con_caducidad is 'Productos que no entran sin fecha de caducidad. pide_desde nulo: ya no se pide.';

create index idx_productos_con_caducidad_sincronizado on public.productos_con_caducidad (sincronizado_en);
create index idx_productos_con_caducidad_usuario on public.productos_con_caducidad (usuario_id);

create table public.suspensiones_sucursal (
    id              uuid primary key,
    sucursal_id     uuid not null references public.sucursales (id) deferrable initially deferred,
    producto_id     uuid not null references public.productos (id) deferrable initially deferred,
    suspendido_en   timestamptz,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

comment on table public.suspensiones_sucursal is 'Productos que una tienda dejó de vender. suspendido_en nulo: se volvió a vender.';

create index idx_suspensiones_sucursal_sincronizado on public.suspensiones_sucursal (sincronizado_en);
create index idx_suspensiones_sucursal_tienda on public.suspensiones_sucursal (sucursal_id, producto_id);
create index idx_suspensiones_sucursal_producto on public.suspensiones_sucursal (producto_id);
create index idx_suspensiones_sucursal_usuario on public.suspensiones_sucursal (usuario_id);

do $$
declare
    v_tabla text;
begin
    foreach v_tabla in array array['productos_con_caducidad', 'suspensiones_sucursal'] loop
        -- Un cambio hecho antes (una caja que estuvo sin internet) no pisa uno más nuevo. Corre antes que
        -- marcar_sincronizado (van por orden alfabético): esa caja vuelve a bajar el bueno.
        execute format('create trigger conservar_lo_nuevo before update on public.%I '
                       'for each row execute function privado.pago_no_pisar_lo_nuevo()', v_tabla);
        execute format('create trigger marcar_sincronizado before insert or update on public.%I '
                       'for each row execute function privado.marcar_sincronizado()', v_tabla);
        execute format('create trigger tocar_actualizado before update on public.%I '
                       'for each row execute function privado.tocar_actualizado()', v_tabla);
        execute format('alter table public.%I enable row level security', v_tabla);
        execute format('revoke all on public.%I from anon, authenticated', v_tabla);
        execute format('grant select, insert, update on public.%I to authenticated', v_tabla);
        execute format('create policy alta on public.%I for insert to authenticated '
                       'with check ((select privado.es_admin()))', v_tabla);
        execute format('create policy cambio on public.%I for update to authenticated '
                       'using ((select privado.es_admin())) with check ((select privado.es_admin()))', v_tabla);
    end loop;
end;
$$;

create policy leer on public.productos_con_caducidad for select to authenticated
    using ((select privado.es_admin()));
-- Igual que los mínimos: cada quien ve lo de su tienda.
create policy leer on public.suspensiones_sucursal for select to authenticated
    using ((select privado.es_admin()) or sucursal_id = (select privado.sucursal_actual()));
