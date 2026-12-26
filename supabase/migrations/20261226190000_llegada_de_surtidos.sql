-- =====================================================================
-- Llegada de surtidos: quién lo preparó y quién lo llevó, lo que llegó de
-- más o no venía, y las fotos al recibir.
--
--   * Tres tablas nuevas: las cajas sin actualizar no las piden y siguen
--     sincronizando lo demás.
--   * Las fotos suben, pero las cajas no las bajan: se piden al abrirlas
--     con ver_fotos_surtido.
--   * Solo las ven el administrador y las cajas.
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan lo
-- suyo y lo suben cuando aparezca.
-- =====================================================================

create table public.surtido_encargados (
    -- El mismo id del surtido: solo hay uno por surtido.
    id              uuid primary key references public.surtidos (id) deferrable initially deferred,
    preparo         text,
    llevo           text,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

create table public.sobrantes_surtido (
    id               uuid primary key default gen_random_uuid(),
    surtido_id       uuid not null references public.surtidos (id) deferrable initially deferred,
    recepcion_id     uuid not null references public.recepciones_surtido (id) deferrable initially deferred,
    producto_id      uuid not null references public.productos (id) deferrable initially deferred,
    cantidad         numeric(14, 3) not null check (cantidad > 0),
    no_venia         boolean not null,
    usuario_id       uuid not null references public.usuarios (id) deferrable initially deferred,
    fecha            timestamptz not null default now(),
    -- Nulo: la sede todavía no decide.
    decision         text check (decision in ('SE_QUEDA', 'REGRESA')),
    surtido_nuevo_id uuid references public.surtidos (id) deferrable initially deferred,
    nota             text,
    resuelto_por     uuid references public.usuarios (id) deferrable initially deferred,
    resuelto_en      timestamptz,
    actualizado_en   timestamptz not null default now(),
    sincronizado_en  timestamptz not null default now()
);

create table public.fotos_surtido (
    id              uuid primary key default gen_random_uuid(),
    surtido_id      uuid not null references public.surtidos (id) deferrable initially deferred,
    -- JPEG en base64, ya reducido por la caja.
    imagen          text not null check (length(imagen) <= 600000),
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    fecha           timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

comment on table public.surtido_encargados is 'Quién preparó y quién llevó cada surtido.';
comment on table public.sobrantes_surtido is 'Lo que llegó de más o no venía en un surtido, y qué decidió la sede.';
comment on table public.fotos_surtido is 'Fotos que tomó la sucursal al recibir un surtido.';

create index idx_surtido_encargados_sincronizado on public.surtido_encargados (sincronizado_en);
create index idx_surtido_encargados_usuario on public.surtido_encargados (usuario_id);
create index idx_sobrantes_surtido_sincronizado on public.sobrantes_surtido (sincronizado_en);
create index idx_sobrantes_surtido_surtido on public.sobrantes_surtido (surtido_id);
create index idx_sobrantes_surtido_recepcion on public.sobrantes_surtido (recepcion_id);
create index idx_sobrantes_surtido_producto on public.sobrantes_surtido (producto_id);
create index idx_fotos_surtido_surtido on public.fotos_surtido (surtido_id);

create trigger marcar_sincronizado before insert or update on public.surtido_encargados
    for each row execute function privado.marcar_sincronizado();
create trigger tocar_actualizado before update on public.surtido_encargados
    for each row execute function privado.tocar_actualizado();
create trigger marcar_sincronizado before insert or update on public.sobrantes_surtido
    for each row execute function privado.marcar_sincronizado();
create trigger tocar_actualizado before update on public.sobrantes_surtido
    for each row execute function privado.tocar_actualizado();
create trigger marcar_sincronizado before insert or update on public.fotos_surtido
    for each row execute function privado.marcar_sincronizado();

alter table public.surtido_encargados enable row level security;
alter table public.sobrantes_surtido enable row level security;
alter table public.fotos_surtido enable row level security;
revoke all on public.surtido_encargados, public.sobrantes_surtido, public.fotos_surtido from anon, authenticated;
-- UPDATE en las fotos: subir_cambios repite el envío si se perdió la respuesta.
grant select, insert, update on public.surtido_encargados, public.sobrantes_surtido, public.fotos_surtido to authenticated;

do $$
declare
    t text;
begin
    foreach t in array array['surtido_encargados', 'sobrantes_surtido', 'fotos_surtido'] loop
        execute format('create policy leer on public.%I for select to authenticated using ((select privado.es_admin()))', t);
        execute format('create policy alta on public.%I for insert to authenticated with check ((select privado.es_admin()))', t);
        execute format('create policy cambio on public.%I for update to authenticated using ((select privado.es_admin())) '
                       'with check ((select privado.es_admin()))', t);
    end loop;
end;
$$;

create function public.ver_fotos_surtido(p_surtido uuid)
returns jsonb
language sql
stable
security invoker
set search_path = ''
as $$
    select coalesce(jsonb_agg(f.imagen order by f.fecha, f.id), '[]') from public.fotos_surtido f where f.surtido_id = p_surtido;
$$;

revoke all on function public.ver_fotos_surtido(uuid) from public, anon;
grant execute on function public.ver_fotos_surtido(uuid) to authenticated;
