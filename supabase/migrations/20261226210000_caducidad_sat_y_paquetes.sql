-- =====================================================================
-- Caducidad de cada entrada, clave del SAT de cada producto y productos
-- armados con varios componentes (paquetes).
--
--   * Cuatro tablas nuevas: las cajas sin actualizar no las piden y siguen
--     sincronizando lo demás.
--   * Solo las ven el administrador y las cajas.
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan lo
-- suyo y lo suben cuando aparezca.
-- =====================================================================

create table public.caducidades_lote (
    -- El mismo id de la entrada: solo tiene una fecha.
    id              uuid primary key references public.lotes (id) deferrable initially deferred,
    -- Nulo: se le quitó la fecha.
    caduca_el       date,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

create table public.claves_sat (
    -- El mismo id del producto.
    id              uuid primary key references public.productos (id) deferrable initially deferred,
    clave           text check (clave ~ '^[0-9]{8}$'),
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

create table public.componentes_paquete (
    -- Sale del paquete y el componente: dos cajas nunca lo repiten.
    id              uuid primary key,
    paquete_id      uuid not null references public.productos (id) deferrable initially deferred,
    componente_id   uuid not null references public.productos (id) deferrable initially deferred,
    cantidad        numeric(14, 3) not null check (cantidad > 0),
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    eliminado_en    timestamptz,
    sincronizado_en timestamptz not null default now()
);

create table public.paquetes_armados (
    id              uuid primary key default gen_random_uuid(),
    folio           text not null unique,
    paquete_id      uuid not null references public.productos (id) deferrable initially deferred,
    cantidad        integer not null check (cantidad > 0),
    costo_centavos  bigint not null check (costo_centavos >= 0),
    lote_id         uuid not null references public.lotes (id) deferrable initially deferred,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    fecha           timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

comment on table public.caducidades_lote is 'Cuándo caduca cada entrada de mercancía.';
comment on table public.claves_sat is 'Clave de producto o servicio del SAT, para facturar.';
comment on table public.componentes_paquete is 'Qué lleva cada producto que se arma con otros.';
comment on table public.paquetes_armados is 'Cada vez que se armaron paquetes en el almacén.';

create index idx_componentes_paquete_paquete on public.componentes_paquete (paquete_id);
create index idx_componentes_paquete_componente on public.componentes_paquete (componente_id);
create index idx_paquetes_armados_paquete on public.paquetes_armados (paquete_id);
create index idx_paquetes_armados_lote on public.paquetes_armados (lote_id);

do $$
declare
    t text;
begin
    foreach t in array array['caducidades_lote', 'claves_sat', 'componentes_paquete', 'paquetes_armados'] loop
        execute format('create index %I on public.%I (sincronizado_en)', 'idx_' || t || '_sincronizado', t);
        execute format('create index %I on public.%I (usuario_id)', 'idx_' || t || '_usuario', t);
        execute format('create trigger marcar_sincronizado before insert or update on public.%I '
                       'for each row execute function privado.marcar_sincronizado()', t);
        execute format('alter table public.%I enable row level security', t);
        execute format('revoke all on public.%I from anon, authenticated', t);
        execute format('grant select, insert, update on public.%I to authenticated', t);
        execute format('create policy leer on public.%I for select to authenticated using ((select privado.es_admin()))', t);
        execute format('create policy alta on public.%I for insert to authenticated with check ((select privado.es_admin()))', t);
        execute format('create policy cambio on public.%I for update to authenticated using ((select privado.es_admin())) '
                       'with check ((select privado.es_admin()))', t);
        if t <> 'paquetes_armados' then
            execute format('create trigger tocar_actualizado before update on public.%I '
                           'for each row execute function privado.tocar_actualizado()', t);
        end if;
    end loop;
end;
$$;
