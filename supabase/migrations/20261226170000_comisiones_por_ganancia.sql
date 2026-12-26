-- =====================================================================
-- Comisiones por ganancia: un porcentaje de lo ganado (precio menos costo)
-- de todo lo que vende un empleado o de una categoría.
--
--   * Tabla aparte de reglas_comision a propósito: una caja sin actualizar
--     no acepta un tipo que no conoce y dejaría de bajar todo lo demás.
--     Una tabla que no conoce, simplemente no la pide.
--   * Solo la ven y la cambian el administrador y las cajas.
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan sus
-- comisiones y las suben cuando aparezca.
-- =====================================================================

create table public.comisiones_ganancia (
    id              uuid primary key default gen_random_uuid(),
    folio           text not null,
    nombre          text not null,
    porcentaje      numeric(5, 2) not null check (porcentaje > 0 and porcentaje <= 100),
    -- Nulo: todos los productos.
    categoria_id    uuid references public.categorias (id) deferrable initially deferred,
    periodo         text not null check (periodo in ('DIARIO', 'SEMANAL', 'MENSUAL')),
    usuario_id      uuid references public.usuarios (id) deferrable initially deferred,
    sucursal_id     uuid references public.sucursales (id) deferrable initially deferred,
    activo          boolean not null default true,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    eliminado_en    timestamptz,
    sincronizado_en timestamptz not null default now()
);

comment on table public.comisiones_ganancia is
    'Comisiones que son un porcentaje de la ganancia (precio menos costo), de todo o de una categoría.';

create index idx_comisiones_ganancia_sincronizado on public.comisiones_ganancia (sincronizado_en);
create index idx_comisiones_ganancia_categoria on public.comisiones_ganancia (categoria_id);
create index idx_comisiones_ganancia_usuario on public.comisiones_ganancia (usuario_id);
create index idx_comisiones_ganancia_sucursal on public.comisiones_ganancia (sucursal_id);

create trigger marcar_sincronizado before insert or update on public.comisiones_ganancia
    for each row execute function privado.marcar_sincronizado();
create trigger tocar_actualizado before update on public.comisiones_ganancia
    for each row execute function privado.tocar_actualizado();

alter table public.comisiones_ganancia enable row level security;
revoke all on public.comisiones_ganancia from anon, authenticated;
grant select, insert, update on public.comisiones_ganancia to authenticated;

create policy leer on public.comisiones_ganancia for select to authenticated
    using ((select privado.es_admin()));
create policy alta on public.comisiones_ganancia for insert to authenticated
    with check ((select privado.es_admin()));
create policy cambio on public.comisiones_ganancia for update to authenticated
    using ((select privado.es_admin()))
    with check ((select privado.es_admin()));
