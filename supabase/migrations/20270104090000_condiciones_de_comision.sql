-- =====================================================================
-- Comisiones en equipo, por presentación, con tope o que no se juntan
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan sus
-- cambios y los suben cuando aparezca.
-- =====================================================================

create table public.condiciones_comision (
    id              uuid primary key, -- el de la comisión (reglas_comision o comisiones_ganancia)
    presentacion_id uuid references public.presentaciones (id) deferrable initially deferred,
    reparto         text check (reparto in ('IGUAL', 'SEGUN_VENTA')), -- nulo: cada quien gana lo suyo
    tope_centavos   bigint check (tope_centavos > 0), -- por persona y periodo
    solo_la_mejor   boolean not null default false,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);
comment on table public.condiciones_comision is 'Lo que se le agrega a cada comisión. Sin renglón: de cada quien, sin tope y se junta con las demás.';
create index idx_condiciones_comision_sincronizado on public.condiciones_comision (sincronizado_en);
create index idx_condiciones_comision_usuario on public.condiciones_comision (usuario_id);
create index idx_condiciones_comision_presentacion on public.condiciones_comision (presentacion_id);

-- Corre antes que marcar_sincronizado (van por orden alfabético): un cambio viejo no pisa uno más nuevo.
create trigger conservar_lo_nuevo before update on public.condiciones_comision
    for each row execute function privado.pago_no_pisar_lo_nuevo();
create trigger marcar_sincronizado before insert or update on public.condiciones_comision
    for each row execute function privado.marcar_sincronizado();
create trigger tocar_actualizado before update on public.condiciones_comision
    for each row execute function privado.tocar_actualizado();

alter table public.condiciones_comision enable row level security;
revoke all on public.condiciones_comision from anon, authenticated;
grant select, insert, update on public.condiciones_comision to authenticated;
create policy leer on public.condiciones_comision for select to authenticated using ((select privado.es_admin()));
create policy alta on public.condiciones_comision for insert to authenticated with check ((select privado.es_admin()));
create policy cambio on public.condiciones_comision for update to authenticated
    using ((select privado.es_admin())) with check ((select privado.es_admin()));
