-- =====================================================================
-- Lo que ya se le pagó a cada quien: semanas de sueldo y bonos. Solo lo
-- ve y lo cambia el administrador.
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan sus
-- pagos y los suben cuando aparezca.
-- =====================================================================

create table public.pagos_personal (
    id               uuid primary key,
    tipo             text not null check (tipo in ('SUELDO', 'BONO')),
    usuario_id       uuid not null references public.usuarios (id) deferrable initially deferred,
    sucursal_id      uuid references public.sucursales (id) deferrable initially deferred,
    regla_id         uuid,
    concepto         text not null,
    condicion        text,
    periodo          text not null,
    periodo_inicio   date not null,
    periodo_fin      date not null,
    logrado          text,
    importe_centavos bigint not null check (importe_centavos > 0),
    pagado_en        timestamptz not null,
    pagado_por       uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en        timestamptz not null default now(),
    actualizado_en   timestamptz not null default now(),
    eliminado_en     timestamptz,
    sincronizado_en  timestamptz not null default now()
);

comment on table public.pagos_personal is 'Semanas de sueldo y bonos ya pagados: lo pagado no cambia aunque cambie la regla.';

create index idx_pagos_personal_sincronizado on public.pagos_personal (sincronizado_en);
create index idx_pagos_personal_usuario on public.pagos_personal (usuario_id, tipo, periodo_inicio);
create index idx_pagos_personal_sucursal on public.pagos_personal (sucursal_id);
create index idx_pagos_personal_pagado_por on public.pagos_personal (pagado_por);

-- Un cambio hecho antes (una caja que estuvo sin internet) no pisa uno más nuevo.
create function privado.pago_no_pisar_lo_nuevo() returns trigger
language plpgsql
set search_path = ''
as $$
begin
    if new.actualizado_en < old.actualizado_en then
        return old;
    end if;
    return new;
end;
$$;

-- Corre antes que marcar_sincronizado (van por orden alfabético): esa caja vuelve a bajar el bueno.
create trigger conservar_lo_nuevo before update on public.pagos_personal
    for each row execute function privado.pago_no_pisar_lo_nuevo();
create trigger marcar_sincronizado before insert or update on public.pagos_personal
    for each row execute function privado.marcar_sincronizado();
create trigger tocar_actualizado before update on public.pagos_personal
    for each row execute function privado.tocar_actualizado();

alter table public.pagos_personal enable row level security;
revoke all on public.pagos_personal from anon, authenticated;
grant select, insert, update on public.pagos_personal to authenticated;

create policy leer on public.pagos_personal for select to authenticated
    using ((select privado.es_admin()));
create policy alta on public.pagos_personal for insert to authenticated
    with check ((select privado.es_admin()));
create policy cambio on public.pagos_personal for update to authenticated
    using ((select privado.es_admin()))
    with check ((select privado.es_admin()));
