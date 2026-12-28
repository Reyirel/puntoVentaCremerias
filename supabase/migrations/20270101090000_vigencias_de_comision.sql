-- =====================================================================
-- Desde y hasta cuándo vale cada comisión
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan sus
-- cambios y los suben cuando aparezca.
-- =====================================================================

create table public.vigencias_comision (
    id              uuid primary key, -- el de la comisión (reglas_comision o comisiones_ganancia)
    desde           date,
    hasta           date,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now(),
    check (desde is null or hasta is null or desde <= hasta)
);
comment on table public.vigencias_comision is 'Fechas en que vale cada comisión. Sin renglón, vale siempre.';
create index idx_vigencias_comision_sincronizado on public.vigencias_comision (sincronizado_en);
create index idx_vigencias_comision_usuario on public.vigencias_comision (usuario_id);

-- Corre antes que marcar_sincronizado (van por orden alfabético): un cambio viejo no pisa uno más nuevo.
create trigger conservar_lo_nuevo before update on public.vigencias_comision
    for each row execute function privado.pago_no_pisar_lo_nuevo();
create trigger marcar_sincronizado before insert or update on public.vigencias_comision
    for each row execute function privado.marcar_sincronizado();
create trigger tocar_actualizado before update on public.vigencias_comision
    for each row execute function privado.tocar_actualizado();

alter table public.vigencias_comision enable row level security;
revoke all on public.vigencias_comision from anon, authenticated;
grant select, insert, update on public.vigencias_comision to authenticated;
create policy leer on public.vigencias_comision for select to authenticated using ((select privado.es_admin()));
create policy alta on public.vigencias_comision for insert to authenticated with check ((select privado.es_admin()));
create policy cambio on public.vigencias_comision for update to authenticated
    using ((select privado.es_admin())) with check ((select privado.es_admin()));
