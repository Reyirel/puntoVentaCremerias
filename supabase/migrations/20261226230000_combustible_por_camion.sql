-- =====================================================================
-- Cargas de combustible de cada camión: kilometraje, litros, importe,
-- fecha y quién cargó. Solo las ve y las cambia el administrador.
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan sus
-- cargas y las suben cuando aparezca.
-- =====================================================================

create table public.cargas_combustible (
    id               uuid primary key default gen_random_uuid(),
    folio            text not null,
    fecha            date not null,
    vehiculo_id      uuid not null references public.vehiculos (id) deferrable initially deferred,
    vehiculo         text not null,
    kilometraje      integer not null check (kilometraje >= 0),
    litros           numeric(9, 3) not null check (litros > 0),
    importe_centavos bigint not null check (importe_centavos > 0),
    responsable      text not null,
    usuario_id       uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en        timestamptz not null default now(),
    actualizado_en   timestamptz not null default now(),
    eliminado_en     timestamptz,
    sincronizado_en  timestamptz not null default now()
);

comment on table public.cargas_combustible is 'Cargas de combustible por camión, para saber cuánto gasta cada uno.';

create index idx_cargas_combustible_sincronizado on public.cargas_combustible (sincronizado_en);
create index idx_cargas_combustible_vehiculo on public.cargas_combustible (vehiculo_id, fecha);
create index idx_cargas_combustible_usuario on public.cargas_combustible (usuario_id);

create trigger marcar_sincronizado before insert or update on public.cargas_combustible
    for each row execute function privado.marcar_sincronizado();
create trigger tocar_actualizado before update on public.cargas_combustible
    for each row execute function privado.tocar_actualizado();

alter table public.cargas_combustible enable row level security;
revoke all on public.cargas_combustible from anon, authenticated;
grant select, insert, update on public.cargas_combustible to authenticated;

create policy leer on public.cargas_combustible for select to authenticated
    using ((select privado.es_admin()));
create policy alta on public.cargas_combustible for insert to authenticated
    with check ((select privado.es_admin()));
create policy cambio on public.cargas_combustible for update to authenticated
    using ((select privado.es_admin()))
    with check ((select privado.es_admin()));
