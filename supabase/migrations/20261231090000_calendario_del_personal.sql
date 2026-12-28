-- =====================================================================
-- 1. Minutos de tolerancia de cada empleado
-- 2. Días especiales: día libre, vacaciones u otro horario
-- 3. Accesos fuera de horario que la sede dijo que no
--
-- No modifica ningún dato ni ninguna tabla existente. Las cajas nuevas
-- funcionan antes y después de aplicarla: mientras no exista, guardan sus
-- cambios y los suben cuando aparezca.
-- =====================================================================

create table public.tolerancias_horario (
    id              uuid primary key references public.usuarios (id) deferrable initially deferred,
    minutos         smallint not null check (minutos between 0 and 60),
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);
comment on table public.tolerancias_horario is 'Minutos que se le perdonan a cada empleado al llegar. El id es el del empleado.';

create table public.dias_especiales (
    id              uuid primary key,
    empleado_id     uuid not null references public.usuarios (id) deferrable initially deferred,
    fecha           date not null,
    labora          boolean not null,
    entrada         time,
    salida          time,
    descanso_inicio time,
    descanso_fin    time,
    motivo          text not null,
    quitado_en      timestamptz,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);
comment on table public.dias_especiales is 'Un día distinto al horario de siempre. quitado_en con fecha: ya no aplica.';

create table public.rechazos_acceso (
    id              uuid primary key references public.bloqueos_acceso (id) deferrable initially deferred,
    motivo          text,
    rechazado_en    timestamptz not null,
    usuario_id      uuid not null references public.usuarios (id) deferrable initially deferred,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);
comment on table public.rechazos_acceso is 'Intentos de entrar fuera de horario que no se autorizaron. El id es el del intento.';

create index idx_dias_especiales_empleado on public.dias_especiales (empleado_id, fecha);

do $$
declare
    v_tabla text;
begin
    foreach v_tabla in array array['tolerancias_horario', 'dias_especiales', 'rechazos_acceso'] loop
        execute format('create index %I on public.%I (sincronizado_en)', 'idx_' || v_tabla || '_sincronizado', v_tabla);
        execute format('create index %I on public.%I (usuario_id)', 'idx_' || v_tabla || '_usuario', v_tabla);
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

-- Igual que los horarios y los bloqueos: cada caja ve lo de la gente que puede ver.
create policy leer on public.tolerancias_horario for select to authenticated
    using ((select privado.es_admin()) or exists (select 1 from public.usuarios u where u.id = tolerancias_horario.id));
create policy leer on public.dias_especiales for select to authenticated
    using ((select privado.es_admin()) or exists (select 1 from public.usuarios u where u.id = dias_especiales.empleado_id));
create policy leer on public.rechazos_acceso for select to authenticated
    using ((select privado.es_admin()) or exists (select 1 from public.bloqueos_acceso b where b.id = rechazos_acceso.id));
