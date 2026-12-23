-- =====================================================================
-- Venta en ruta (camiones)
--
-- Reemplaza la propuesta cremeria-ruta/supabase/propuesta-ruta.sql con
-- cinco cambios:
--
--   1. El vehículo va aparte de la ruta. La ruta sigue siendo una sucursal
--      (inventario por lotes, surtidos desde la bodega, crédito, merma y
--      folios); el vehículo (placas, número económico, kilometraje) vive en
--      `vehiculos`, y cada jornada dice qué vehículo salió en qué ruta.
--   2. Chequeo del vehículo al salir: puntos que configura el
--      administrador (`chequeo_puntos`, algunos críticos), y cada chequeo
--      con quién lo hizo, kilometraje y cada punto bien/mal con comentario
--      y foto opcional (Storage, bucket `chequeos`).
--   3. El PIN del personal de ruta se puede repetir: en el teléfono se
--      elige primero a la persona y luego se pone su PIN. Así dar de alta un
--      PIN ya no revela el de otra persona.
--   4. Lo que suben los teléfonos llega a `ruta_envios` (bandeja de
--      entrada) y en ese momento se pasa a sus tablas reales: jornadas,
--      ventas con su detalle, merma (en `mermas`), recorrido y chequeos. El
--      inventario de la ruta se descuenta por lotes (PEPS) en
--      `movimientos_inventario`. Un envío que no se puede pasar se guarda con
--      su error (no se pierde) y se reintenta.
--   5. Las sucursales tienen tipo (TIENDA o RUTA). Una caja de escritorio
--      no se puede registrar en una ruta.
--
-- Qué baja a las cajas de escritorio (sin tocar Java):
--   * La sucursal de la ruta SÍ baja: el almacén la surte desde la caja
--     (canal RUTA_SIERRA), y ahí ve su crédito y su inventario.
--   * La merma de ruta (en `mermas`) y los movimientos de inventario de la
--     ruta también bajan: así el inventario de la ruta cuadra en la caja.
--   * Las ventas de ruta NO van a `ventas`: esa tabla exige turno y caja
--     (`dispositivo`), que bajarían a las cajas sin existir en ellas y
--     detendrían su sincronización. Viven en `ruta_ventas`, que las cajas no
--     piden (no está en su lista de tablas). Por lo mismo los teléfonos no
--     son `dispositivo`: entran con una cuenta de `usuarios` de la sucursal
--     de la ruta.
--
-- Escrituras: solo por funciones. Las del panel revisan que quien llama
-- sea una PERSONA administradora (privado.es_admin() también es verdadero
-- para las cajas). Las del teléfono revisan que la cuenta sea de una ruta
-- y el teléfono esté registrado con ella. Nada se borra.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 5. Tipo de sucursal
-- ---------------------------------------------------------------------

alter table public.sucursales add column tipo text not null default 'TIENDA'
    check (tipo in ('TIENDA', 'RUTA'));
alter table public.sucursales add constraint sucursales_almacen_no_es_ruta
    check (not (es_almacen and tipo = 'RUTA'));

-- Una caja de escritorio no puede quedar en una ruta (ni por la API, ni por
-- registrar_caja, ni por la función vincular-caja).
create function privado.caja_fuera_de_ruta()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    if new.sucursal_id is not null
       and exists (select 1 from public.sucursales s where s.id = new.sucursal_id and s.tipo = 'RUTA') then
        raise exception 'Una caja de escritorio no puede estar en una sucursal de ruta' using errcode = '23514';
    end if;
    return new;
end;
$$;

create trigger caja_fuera_de_ruta
    before insert or update of sucursal_id on public.dispositivo
    for each row execute function privado.caja_fuera_de_ruta();

-- ---------------------------------------------------------------------
-- 1. Vehículos y rutas
-- ---------------------------------------------------------------------

create table public.vehiculos (
    id               uuid primary key default gen_random_uuid(),
    numero_economico text not null,
    placas           text not null,
    marca            text,
    modelo           text,
    anio             smallint check (anio is null or anio between 1980 and 2100),
    -- Último kilometraje conocido (sube solo con los chequeos y cierres).
    kilometraje      integer not null default 0 check (kilometraje >= 0),
    kilometraje_en   timestamptz,
    notas            text,
    activo           boolean not null default true,
    creado_en        timestamptz not null default now(),
    actualizado_en   timestamptz not null default now(),
    eliminado_en     timestamptz,
    sincronizado_en  timestamptz not null default now()
);

create unique index ux_vehiculos_placas on public.vehiculos (upper(placas)) where eliminado_en is null;
create unique index ux_vehiculos_numero on public.vehiculos (lower(numero_economico)) where eliminado_en is null;

-- Datos de la ruta que no caben en sucursales. La ruta es la sucursal.
create table public.rutas (
    sucursal_id     uuid primary key references public.sucursales (id),
    -- Folios de la ruta: PREFIJO-TERMINAL-consecutivo (ej. RNORTE-3F25-000001).
    prefijo         text not null check (prefijo ~ '^[A-Z0-9]{2,10}$'),
    -- Vehículo que sale normalmente; en cada jornada puede salir otro.
    vehiculo_id     uuid references public.vehiculos (id),
    activo          boolean not null default true,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

create unique index ux_rutas_prefijo on public.rutas (prefijo);

-- Teléfonos de cada ruta. El id lo genera el teléfono; la terminal (4
-- caracteres hex, única en la ruta) la asigna la nube al registrarlo.
create table public.ruta_telefonos (
    id              uuid primary key,
    sucursal_id     uuid not null references public.sucursales (id),
    -- Cuenta con la que entra (una persona de usuarios de la sucursal de la ruta).
    usuario_id      uuid not null references public.usuarios (id),
    terminal        text not null check (terminal ~ '^[0-9A-F]{4}$'),
    nombre          text,
    activo          boolean not null default true,
    registrado_en   timestamptz not null default now(),
    ultimo_contacto timestamptz,
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

create unique index ux_ruta_telefonos_terminal on public.ruta_telefonos (sucursal_id, terminal);

-- ---------------------------------------------------------------------
-- 3. Personal de ruta (PIN que el teléfono revisa sin internet)
-- ---------------------------------------------------------------------

create table public.ruta_personal (
    usuario_id      uuid primary key references public.usuarios (id),
    rol_ruta        text not null check (rol_ruta in ('CHOFER', 'ENCARGADO', 'ALMACEN')),
    -- Nulo: puede trabajar en cualquier ruta.
    sucursal_id     uuid references public.sucursales (id),
    -- bcrypt. Se puede repetir entre personas: el teléfono pide primero
    -- quién es y luego su PIN. No se lee por la API (permiso por columna).
    pin_hash        text not null,
    activo          boolean not null default true,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    sincronizado_en timestamptz not null default now()
);

-- ---------------------------------------------------------------------
-- 2. Chequeo del vehículo
-- ---------------------------------------------------------------------

create table public.chequeo_puntos (
    id              uuid primary key default gen_random_uuid(),
    nombre          text not null,
    descripcion     text,
    -- Si falla, el panel lo marca en rojo (y, si así se configura, el
    -- teléfono no deja salir).
    critico         boolean not null default false,
    orden           integer not null default 0,
    activo          boolean not null default true,
    creado_en       timestamptz not null default now(),
    actualizado_en  timestamptz not null default now(),
    eliminado_en    timestamptz,
    sincronizado_en timestamptz not null default now()
);

create unique index ux_chequeo_puntos_nombre on public.chequeo_puntos (lower(nombre)) where eliminado_en is null;

insert into public.chequeo_puntos (nombre, descripcion, critico, orden) values
    ('Llantas', 'Presión, desgaste y llanta de refacción', true, 10),
    ('Frenos', 'Pedal firme, sin ruidos; freno de mano', true, 20),
    ('Luces', 'Faros, calaveras, direccionales e intermitentes', true, 30),
    ('Aceite de motor', 'Nivel y fugas', false, 40),
    ('Anticongelante', 'Nivel del radiador', false, 50),
    ('Refrigeración', 'La caja enfría y marca la temperatura correcta', true, 60),
    ('Combustible', 'Tanque suficiente para la ruta', false, 70),
    ('Documentos', 'Tarjeta de circulación, póliza de seguro y licencia vigentes', true, 80),
    ('Limpieza de la caja', 'Caja y charolas limpias', false, 90),
    ('Extintor y señalamientos', 'Extintor cargado y triángulos', false, 100);

-- 'SI': el teléfono no deja iniciar la ruta si falla un punto crítico.
-- Lo aplica el teléfono (trabaja sin internet); la nube siempre registra.
insert into public.configuracion_general (clave, valor) values ('ruta.chequeo_bloquea_salida', 'NO')
on conflict (clave) do nothing;

create table public.chequeos (
    id              uuid primary key,
    vehiculo_id     uuid not null references public.vehiculos (id),
    sucursal_id     uuid not null references public.sucursales (id),
    -- Sin llave foránea: el chequeo se hace antes de salir y puede llegar
    -- antes que la jornada.
    jornada_id      uuid,
    telefono_id     uuid references public.ruta_telefonos (id),
    usuario_id      uuid not null references public.usuarios (id),
    fecha           timestamptz not null,
    kilometraje     integer check (kilometraje is null or kilometraje >= 0),
    -- Lo calcula la nube con las respuestas.
    resultado       text not null check (resultado in ('BIEN', 'CON_FALLAS', 'FALLA_CRITICA')),
    notas           text,
    sincronizado_en timestamptz not null default now()
);

create index idx_chequeos_jornada on public.chequeos (jornada_id);
create index idx_chequeos_vehiculo on public.chequeos (vehiculo_id, fecha);
create index idx_chequeos_sucursal on public.chequeos (sucursal_id, fecha);

create table public.chequeo_respuestas (
    id              uuid primary key default gen_random_uuid(),
    chequeo_id      uuid not null references public.chequeos (id) on delete cascade,
    punto_id        uuid references public.chequeo_puntos (id),
    -- Copia del punto: el chequeo no cambia si después se edita la plantilla.
    punto           text not null,
    critico         boolean not null,
    estado          text not null check (estado in ('BIEN', 'MAL', 'NO_APLICA')),
    comentario      text,
    -- Ruta del archivo en Storage (bucket chequeos): <sucursal_id>/<chequeo_id>/<archivo>.
    foto            text,
    sincronizado_en timestamptz not null default now()
);

create index idx_chequeo_respuestas_chequeo on public.chequeo_respuestas (chequeo_id);

-- ---------------------------------------------------------------------
-- Jornadas, ventas y recorrido
-- ---------------------------------------------------------------------

-- Una jornada: un día de un chofer en un vehículo cubriendo una ruta.
create table public.ruta_jornadas (
    id                        uuid primary key,
    sucursal_id               uuid not null references public.sucursales (id),
    vehiculo_id               uuid not null references public.vehiculos (id),
    telefono_id               uuid references public.ruta_telefonos (id),
    chofer_id                 uuid not null references public.usuarios (id),
    salida                    timestamptz not null,
    fondo_centavos            bigint not null default 0 check (fondo_centavos >= 0),
    km_salida                 integer check (km_salida is null or km_salida >= 0),
    -- Almacenista que firmó la carga.
    carga_firmada_por         uuid references public.usuarios (id),
    estado                    text not null default 'EN_RUTA' check (estado in ('EN_RUTA', 'CERRADA')),
    cierre                    timestamptz,
    km_cierre                 integer check (km_cierre is null or km_cierre >= 0),
    -- Lo esperado se calcula en v_ruta_jornadas (fondo + ventas en efectivo),
    -- para que una venta que llega después del cierre también cuente.
    efectivo_contado_centavos bigint check (efectivo_contado_centavos is null or efectivo_contado_centavos >= 0),
    -- Si el almacén contó billete por billete:
    -- {"billetes": [{"valor_centavos": 50000, "piezas": 2}], "monedas_centavos": 1550, "total_centavos": 101550}
    efectivo_desglose         jsonb,
    cierre_firmado_por        uuid references public.usuarios (id),
    notas_cierre              text,
    creado_en                 timestamptz not null default now(),
    actualizado_en            timestamptz not null default now(),
    sincronizado_en           timestamptz not null default now()
);

create index idx_ruta_jornadas_sucursal on public.ruta_jornadas (sucursal_id, salida);
create index idx_ruta_jornadas_salida on public.ruta_jornadas (salida);
create index idx_ruta_jornadas_abiertas on public.ruta_jornadas (estado) where estado = 'EN_RUTA';
create index idx_ruta_jornadas_vehiculo on public.ruta_jornadas (vehiculo_id, salida);
create index idx_ruta_jornadas_chofer on public.ruta_jornadas (chofer_id, salida);

create table public.ruta_ventas (
    id                 uuid primary key,
    folio              text not null unique,
    jornada_id         uuid not null references public.ruta_jornadas (id),
    sucursal_id        uuid not null references public.sucursales (id),
    telefono_id        uuid references public.ruta_telefonos (id),
    chofer_id          uuid not null references public.usuarios (id),
    fecha              timestamptz not null,
    articulos          numeric(14, 3) not null,
    total_centavos     bigint not null check (total_centavos >= 0),
    metodo             text not null check (metodo in ('EFECTIVO', 'TRANSFERENCIA', 'TARJETA')),
    pagado_centavos    bigint,
    cambio_centavos    bigint not null default 0,
    referencia         text,
    ticket             text check (ticket is null or ticket in ('IMPRESO', 'REIMPRESO', 'QR', 'ENVIADO', 'SIN_TICKET')),
    lat                double precision,
    lng                double precision,
    estado             text not null default 'COMPLETADA' check (estado in ('COMPLETADA', 'CANCELADA')),
    cancelada_en       timestamptz,
    -- Encargado que autorizó la cancelación con su PIN.
    autorizada_por     uuid references public.usuarios (id),
    motivo_cancelacion text,
    sincronizado_en    timestamptz not null default now()
);

create index idx_ruta_ventas_jornada on public.ruta_ventas (jornada_id);
create index idx_ruta_ventas_sucursal_fecha on public.ruta_ventas (sucursal_id, fecha);
create index idx_ruta_ventas_fecha on public.ruta_ventas (fecha);

create table public.ruta_venta_detalle (
    id                       uuid primary key default gen_random_uuid(),
    venta_id                 uuid not null references public.ruta_ventas (id) on delete cascade,
    renglon                  integer not null,
    producto_id              uuid not null references public.productos (id),
    presentacion_id          uuid references public.presentaciones (id),
    descripcion              text not null,
    unidad                   text not null,
    cantidad                 numeric(14, 3) not null check (cantidad > 0),
    cantidad_base            numeric(14, 3) not null check (cantidad_base > 0),
    precio_unitario_centavos bigint not null check (precio_unitario_centavos >= 0),
    importe_centavos         bigint not null check (importe_centavos >= 0),
    sincronizado_en          timestamptz not null default now(),
    unique (venta_id, renglon)
);

create index idx_ruta_venta_detalle_producto on public.ruta_venta_detalle (producto_id);

-- Recorrido: un punto por minuto en movimiento, uno cada 5 min parado.
create table public.ruta_ubicaciones (
    id              uuid primary key default gen_random_uuid(),
    jornada_id      uuid not null references public.ruta_jornadas (id),
    lat             double precision not null check (lat between -90 and 90),
    lng             double precision not null check (lng between -180 and 180),
    precision_m     real,
    en              timestamptz not null,
    sincronizado_en timestamptz not null default now(),
    -- Reenviar un punto no lo duplica.
    unique (jornada_id, en)
);

-- La merma de ruta va a la tabla de siempre, ligada a su jornada y con su
-- valor a precio de venta (lo que se revisa en el panel). Las cajas
-- ignoran estas columnas.
alter table public.mermas add column jornada_id uuid references public.ruta_jornadas (id) deferrable initially deferred;
alter table public.mermas add column valor_venta_centavos bigint
    check (valor_venta_centavos is null or valor_venta_centavos >= 0);
create index idx_mermas_jornada on public.mermas (jornada_id) where jornada_id is not null;

-- ---------------------------------------------------------------------
-- 4. Bandeja de entrada de los teléfonos
-- ---------------------------------------------------------------------

create table public.ruta_envios (
    -- Lo genera el teléfono: reenviar el mismo envío no lo duplica.
    id              uuid primary key,
    telefono_id     uuid not null references public.ruta_telefonos (id),
    sucursal_id     uuid not null references public.sucursales (id),
    jornada_id      uuid,
    -- CHEQUEO, JORNADA_INICIO, VENTA, CANCELACION, TICKET, MERMA, UBICACIONES,
    -- JORNADA_CIERRE. Sin check: un tipo que esta versión no conoce se
    -- guarda con su error en lugar de rechazarse.
    tipo            text not null,
    datos           jsonb not null,
    -- Hora del teléfono al crearlo.
    creado_en       timestamptz not null,
    recibido_en     timestamptz not null default now(),
    estado          text not null default 'PENDIENTE' check (estado in ('PENDIENTE', 'PROCESADO', 'ERROR')),
    procesado_en    timestamptz,
    error           text,
    intentos        integer not null default 0,
    sincronizado_en timestamptz not null default now()
);

create index idx_ruta_envios_jornada on public.ruta_envios (jornada_id, estado);
create index idx_ruta_envios_errores on public.ruta_envios (recibido_en) where estado = 'ERROR';
create index idx_ruta_envios_sucursal on public.ruta_envios (sucursal_id, recibido_en);

-- ---------------------------------------------------------------------
-- Fechas automáticas e índice de sincronización
-- ---------------------------------------------------------------------

do $$
declare
    t text;
begin
    foreach t in array array['vehiculos', 'rutas', 'ruta_telefonos', 'ruta_personal', 'chequeo_puntos', 'chequeos',
                             'chequeo_respuestas', 'ruta_jornadas', 'ruta_ventas', 'ruta_venta_detalle',
                             'ruta_ubicaciones', 'ruta_envios']
    loop
        execute format('create trigger marcar_sincronizado before insert or update on public.%I '
                       'for each row execute function privado.marcar_sincronizado()', t);
        if exists (select 1 from information_schema.columns
                   where table_schema = 'public' and table_name = t and column_name = 'actualizado_en') then
            execute format('create trigger tocar_actualizado before update on public.%I '
                           'for each row execute function privado.tocar_actualizado()', t);
        end if;
        execute format('create index %I on public.%I (sincronizado_en)', 'idx_' || t || '_sincronizado', t);
    end loop;
end;
$$;

-- ---------------------------------------------------------------------
-- Quién llama
-- ---------------------------------------------------------------------

-- Sucursal de ruta de la cuenta de la sesión (la del teléfono), o nulo.
create function privado.cuenta_ruta()
returns uuid
language sql
stable
security definer
set search_path = ''
as $$
    select u.sucursal_id
    from public.usuarios u
    join public.sucursales s on s.id = u.sucursal_id
    where u.auth_user_id = auth.uid() and u.activo and u.eliminado_en is null
      and s.tipo = 'RUTA' and s.activo and s.eliminado_en is null
$$;

-- Las funciones del panel: solo una persona administradora (no una caja).
-- Sin sesión (editor SQL del panel de Supabase) también se permite.
create function privado.exigir_admin()
returns void
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
    if auth.uid() is not null and coalesce(privado.rol_actual(), '') <> 'ADMINISTRADOR' then
        raise exception 'Solo el administrador puede hacer esto' using errcode = '42501';
    end if;
end;
$$;

revoke all on function privado.cuenta_ruta(), privado.exigir_admin() from public;
grant execute on function privado.cuenta_ruta() to authenticated;

-- ---------------------------------------------------------------------
-- Permisos y RLS
-- ---------------------------------------------------------------------

alter table public.vehiculos enable row level security;
alter table public.rutas enable row level security;
alter table public.ruta_telefonos enable row level security;
alter table public.ruta_personal enable row level security;
alter table public.chequeo_puntos enable row level security;
alter table public.chequeos enable row level security;
alter table public.chequeo_respuestas enable row level security;
alter table public.ruta_jornadas enable row level security;
alter table public.ruta_ventas enable row level security;
alter table public.ruta_venta_detalle enable row level security;
alter table public.ruta_ubicaciones enable row level security;
alter table public.ruta_envios enable row level security;

revoke all on public.vehiculos, public.rutas, public.ruta_telefonos, public.ruta_personal, public.chequeo_puntos,
    public.chequeos, public.chequeo_respuestas, public.ruta_jornadas, public.ruta_ventas, public.ruta_venta_detalle,
    public.ruta_ubicaciones, public.ruta_envios
    from anon, authenticated;

-- Solo lectura por la API: todo se escribe con las funciones de abajo.
grant select on public.vehiculos, public.rutas, public.ruta_telefonos, public.chequeo_puntos, public.chequeos,
    public.chequeo_respuestas, public.ruta_jornadas, public.ruta_ventas, public.ruta_venta_detalle,
    public.ruta_ubicaciones, public.ruta_envios
    to authenticated;
-- El hash del PIN no se lee nunca por la API.
grant select (usuario_id, rol_ruta, sucursal_id, activo, creado_en, actualizado_en, sincronizado_en)
    on public.ruta_personal to authenticated;

do $$
declare
    con_perfil  constant text := '(select privado.rol_actual()) is not null';
    su_sucursal constant text := '((select privado.es_admin()) or sucursal_id = (select privado.sucursal_actual()))';
    t           text;
    hijo        record;
begin
    -- Catálogos de ruta: los ve cualquiera con perfil (el teléfono los necesita).
    foreach t in array array['vehiculos', 'rutas', 'chequeo_puntos']
    loop
        execute format('create policy leer on public.%I for select to authenticated using (%s)', t, con_perfil);
    end loop;

    -- De la ruta: el administrador y la propia ruta.
    foreach t in array array['ruta_telefonos', 'chequeos', 'ruta_jornadas', 'ruta_ventas', 'ruta_envios']
    loop
        execute format('create policy leer on public.%I for select to authenticated using (%s)', t, su_sucursal);
    end loop;

    for hijo in
        select * from (values
            ('chequeo_respuestas', 'chequeos',      'chequeo_id'),
            ('ruta_venta_detalle', 'ruta_ventas',   'venta_id'),
            ('ruta_ubicaciones',   'ruta_jornadas', 'jornada_id')
        ) as h (tabla, padre, columna)
    loop
        execute format('create policy leer on public.%I for select to authenticated using '
                       '((select privado.es_admin()) or exists (select 1 from public.%I p where p.id = %I.%I))',
                       hijo.tabla, hijo.padre, hijo.tabla, hijo.columna);
    end loop;
end;
$$;

create policy leer on public.ruta_personal for select to authenticated
    using ((select privado.es_admin()) or (select privado.cuenta_ruta()) is not null);

-- ---------------------------------------------------------------------
-- Vistas para el panel (respetan el RLS de quien consulta)
-- ---------------------------------------------------------------------

create view public.v_ruta_jornadas
with (security_invoker = true) as
select j.id                                                        as jornada_id,
       j.sucursal_id,
       s.nombre                                                    as ruta,
       j.vehiculo_id,
       concat_ws(' · ', ve.numero_economico, ve.placas)            as vehiculo,
       j.chofer_id,
       ch.nombre_completo                                          as chofer,
       j.salida,
       j.cierre,
       j.estado,
       j.fondo_centavos,
       j.km_salida,
       j.km_cierre,
       coalesce(vt.vendido, 0)                                     as vendido_centavos,
       coalesce(vt.ventas, 0)                                      as ventas,
       coalesce(vt.canceladas, 0)                                  as canceladas,
       case when j.estado = 'CERRADA' then j.fondo_centavos + coalesce(vt.efectivo, 0) end
                                                                   as efectivo_esperado_centavos,
       j.efectivo_contado_centavos,
       j.efectivo_desglose,
       case when j.estado = 'CERRADA'
            then greatest(j.fondo_centavos + coalesce(vt.efectivo, 0) - coalesce(j.efectivo_contado_centavos, 0), 0)
       end                                                         as a_cargo_centavos,
       case when j.estado = 'CERRADA'
            then coalesce(j.efectivo_contado_centavos, 0) - j.fondo_centavos - coalesce(vt.efectivo, 0)
       end                                                         as diferencia_centavos,
       coalesce(me.mermas, 0)                                      as mermas,
       coalesce(me.merma, 0)                                       as merma_centavos,
       ub.lat,
       ub.lng,
       ub.en                                                       as ultima_ubicacion_en,
       cq.id                                                       as chequeo_id,
       cq.resultado                                                as chequeo_resultado,
       cq.fallas                                                   as chequeo_fallas
from public.ruta_jornadas j
join public.sucursales s on s.id = j.sucursal_id
left join public.vehiculos ve on ve.id = j.vehiculo_id
left join public.usuarios ch on ch.id = j.chofer_id
left join lateral (
    select sum(v.total_centavos) filter (where v.estado = 'COMPLETADA')                          as vendido,
           count(*) filter (where v.estado = 'COMPLETADA')                                       as ventas,
           count(*) filter (where v.estado = 'CANCELADA')                                        as canceladas,
           sum(v.total_centavos) filter (where v.estado = 'COMPLETADA' and v.metodo = 'EFECTIVO') as efectivo
    from public.ruta_ventas v
    where v.jornada_id = j.id
) vt on true
left join lateral (
    select count(*) as mermas, sum(coalesce(m.valor_venta_centavos, 0)) as merma
    from public.mermas m
    where m.jornada_id = j.id
) me on true
left join lateral (
    select u.lat, u.lng, u.en
    from public.ruta_ubicaciones u
    where u.jornada_id = j.id
    order by u.en desc
    limit 1
) ub on true
left join lateral (
    select c.id, c.resultado,
           (select count(*) from public.chequeo_respuestas r where r.chequeo_id = c.id and r.estado = 'MAL') as fallas
    from public.chequeos c
    where c.jornada_id = j.id
    order by c.fecha desc
    limit 1
) cq on true;

create view public.v_ruta_ventas
with (security_invoker = true) as
select v.*,
       coalesce((select jsonb_agg(jsonb_build_object(
                            'descripcion', d.descripcion, 'unidad', d.unidad, 'cantidad', d.cantidad,
                            'precio_unitario_centavos', d.precio_unitario_centavos,
                            'importe_centavos', d.importe_centavos) order by d.renglon)
                 from public.ruta_venta_detalle d
                 where d.venta_id = v.id), '[]') as detalle
from public.ruta_ventas v;

create view public.v_ruta_mermas
with (security_invoker = true) as
select m.id, m.folio, m.jornada_id, m.sucursal_id, m.fecha, m.producto_id,
       p.nombre               as descripcion,
       p.unidad,
       m.cantidad,
       m.motivo,
       m.costo_centavos,
       m.valor_venta_centavos as importe_centavos
from public.mermas m
join public.productos p on p.id = m.producto_id
where m.jornada_id is not null;

grant select on public.v_ruta_jornadas, public.v_ruta_ventas, public.v_ruta_mermas to authenticated;

-- ---------------------------------------------------------------------
-- Inventario: descuento por lotes, el más antiguo primero (PEPS)
-- Si no alcanza (el teléfono vende sin internet), lo que falta se
-- registra sin lote y la existencia queda negativa: se ve y se corrige.
-- Regresa el costo de lo descontado, en centavos.
-- ---------------------------------------------------------------------

create function privado.descontar_peps(p_producto uuid, p_sucursal uuid, p_cantidad numeric, p_tipo text,
                                       p_referencia uuid, p_usuario uuid, p_fecha timestamptz, p_notas text)
returns bigint
language plpgsql
set search_path = ''
as $$
declare
    v_lote   record;
    v_resto  numeric := p_cantidad;
    v_tomar  numeric;
    v_costo  numeric := 0;
    v_ultimo bigint := 0;
begin
    -- Dos envíos del mismo producto y ruta a la vez no toman el mismo lote.
    perform pg_advisory_xact_lock(hashtextextended(p_sucursal::text || p_producto::text, 0));

    for v_lote in
        select l.id, l.costo_unitario_centavos,
               coalesce((select sum(m.cantidad) from public.movimientos_inventario m where m.lote_id = l.id), 0)
                   as existencia
        from public.lotes l
        where l.producto_id = p_producto and l.sucursal_id = p_sucursal
        order by l.fecha_ingreso, l.id
    loop
        exit when v_resto <= 0;
        v_ultimo := v_lote.costo_unitario_centavos;
        continue when v_lote.existencia <= 0;
        v_tomar := least(v_resto, v_lote.existencia);
        insert into public.movimientos_inventario
            (producto_id, sucursal_id, lote_id, tipo, cantidad, referencia_id, usuario_id, fecha, notas)
        values (p_producto, p_sucursal, v_lote.id, p_tipo, -v_tomar, p_referencia, p_usuario, p_fecha, p_notas);
        v_costo := v_costo + v_tomar * v_lote.costo_unitario_centavos;
        v_resto := v_resto - v_tomar;
    end loop;

    if v_resto > 0 then
        insert into public.movimientos_inventario
            (producto_id, sucursal_id, lote_id, tipo, cantidad, referencia_id, usuario_id, fecha, notas)
        values (p_producto, p_sucursal, null, p_tipo, -v_resto, p_referencia, p_usuario, p_fecha,
                concat_ws(' · ', p_notas, 'sin existencia en lotes'));
        v_costo := v_costo + v_resto * v_ultimo;
    end if;

    return round(v_costo);
end;
$$;

-- ---------------------------------------------------------------------
-- Procesar cada tipo de envío (datos = el JSON que manda el teléfono).
-- Cada uno es idempotente: si el registro ya existe, no hace nada.
-- ---------------------------------------------------------------------

create function privado.ruta_uuid(p_datos jsonb, p_campo text, p_obligatorio boolean default true)
returns uuid
language plpgsql
immutable
set search_path = ''
as $$
begin
    if nullif(p_datos ->> p_campo, '') is null then
        if p_obligatorio then
            raise exception 'Falta "%"', p_campo using errcode = '22023';
        end if;
        return null;
    end if;
    return (p_datos ->> p_campo)::uuid;
end;
$$;

-- La jornada debe haber llegado y ser de la misma ruta.
create function privado.ruta_jornada(p_jornada uuid, p_sucursal uuid)
returns public.ruta_jornadas
language plpgsql
set search_path = ''
as $$
declare
    v_jornada public.ruta_jornadas;
begin
    select * into v_jornada from public.ruta_jornadas where id = p_jornada;
    if v_jornada.id is null then
        raise exception 'La jornada % todavía no llega', p_jornada using errcode = 'P0002';
    end if;
    if v_jornada.sucursal_id <> p_sucursal then
        raise exception 'La jornada % es de otra ruta', p_jornada using errcode = '42501';
    end if;
    return v_jornada;
end;
$$;

create function privado.ruta_exigir_usuario(p_usuario uuid)
returns void
language plpgsql
set search_path = ''
as $$
begin
    if p_usuario is null or not exists (select 1 from public.usuarios where id = p_usuario) then
        raise exception 'No existe la persona %', p_usuario using errcode = 'P0002';
    end if;
end;
$$;

create function privado.ruta_kilometraje(p_vehiculo uuid, p_km integer, p_fecha timestamptz)
returns void
language sql
set search_path = ''
as $$
    update public.vehiculos
    set kilometraje = p_km, kilometraje_en = p_fecha
    where id = p_vehiculo and p_km is not null and p_km >= kilometraje
$$;

-- CHEQUEO: {id, vehiculo_id, jornada_id?, usuario_id, fecha, kilometraje?, notas?,
--           respuestas: [{punto_id, estado: BIEN|MAL|NO_APLICA, comentario?, foto?}]}
create function privado.ruta_chequeo(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_id       uuid := privado.ruta_uuid(d, 'id');
    v_vehiculo uuid := privado.ruta_uuid(d, 'vehiculo_id');
    v_usuario  uuid := privado.ruta_uuid(d, 'usuario_id');
    v_fecha    timestamptz := coalesce((d ->> 'fecha')::timestamptz, now());
    v_km       integer := (d ->> 'kilometraje')::integer;
begin
    if exists (select 1 from public.chequeos where id = v_id) then
        return;
    end if;
    if not exists (select 1 from public.vehiculos where id = v_vehiculo) then
        raise exception 'No existe el vehículo %', v_vehiculo using errcode = 'P0002';
    end if;
    perform privado.ruta_exigir_usuario(v_usuario);
    if jsonb_typeof(d -> 'respuestas') is distinct from 'array' or jsonb_array_length(d -> 'respuestas') = 0 then
        raise exception 'El chequeo no trae puntos revisados' using errcode = '22023';
    end if;

    insert into public.chequeos (id, vehiculo_id, sucursal_id, jornada_id, telefono_id, usuario_id, fecha,
                                 kilometraje, resultado, notas)
    values (v_id, v_vehiculo, p_sucursal, privado.ruta_uuid(d, 'jornada_id', false), p_telefono, v_usuario, v_fecha,
            v_km, 'BIEN', d ->> 'notas');

    insert into public.chequeo_respuestas (chequeo_id, punto_id, punto, critico, estado, comentario, foto)
    select v_id, p.id, coalesce(p.nombre, r ->> 'punto', 'Punto sin nombre'), coalesce(p.critico, false),
           upper(r ->> 'estado'), nullif(r ->> 'comentario', ''), nullif(r ->> 'foto', '')
    from jsonb_array_elements(d -> 'respuestas') r
    left join public.chequeo_puntos p on p.id = (r ->> 'punto_id')::uuid;

    update public.chequeos c
    set resultado = case
            when exists (select 1 from public.chequeo_respuestas r
                         where r.chequeo_id = c.id and r.estado = 'MAL' and r.critico) then 'FALLA_CRITICA'
            when exists (select 1 from public.chequeo_respuestas r
                         where r.chequeo_id = c.id and r.estado = 'MAL') then 'CON_FALLAS'
            else 'BIEN'
        end
    where c.id = v_id;

    perform privado.ruta_kilometraje(v_vehiculo, v_km, v_fecha);
end;
$$;

-- JORNADA_INICIO: {id, vehiculo_id, chofer_id, salida, fondo_centavos?, km_salida?,
--                  carga_firmada_por?, chequeo_id?}
create function privado.ruta_jornada_inicio(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_id       uuid := privado.ruta_uuid(d, 'id');
    v_vehiculo uuid := privado.ruta_uuid(d, 'vehiculo_id');
    v_chofer   uuid := privado.ruta_uuid(d, 'chofer_id');
    v_firma    uuid := privado.ruta_uuid(d, 'carga_firmada_por', false);
    v_salida   timestamptz := coalesce((d ->> 'salida')::timestamptz, now());
    v_km       integer := (d ->> 'km_salida')::integer;
begin
    if exists (select 1 from public.ruta_jornadas where id = v_id) then
        return;
    end if;
    if not exists (select 1 from public.vehiculos where id = v_vehiculo) then
        raise exception 'No existe el vehículo %', v_vehiculo using errcode = 'P0002';
    end if;
    perform privado.ruta_exigir_usuario(v_chofer);
    if v_firma is not null then
        perform privado.ruta_exigir_usuario(v_firma);
    end if;

    insert into public.ruta_jornadas (id, sucursal_id, vehiculo_id, telefono_id, chofer_id, salida, fondo_centavos,
                                      km_salida, carga_firmada_por)
    values (v_id, p_sucursal, v_vehiculo, p_telefono, v_chofer, v_salida,
            coalesce((d ->> 'fondo_centavos')::bigint, 0), v_km, v_firma);

    -- El chequeo se hizo antes de salir: se liga si llegó sin jornada.
    update public.chequeos
    set jornada_id = v_id
    where id = privado.ruta_uuid(d, 'chequeo_id', false) and jornada_id is null and sucursal_id = p_sucursal;

    perform privado.ruta_kilometraje(v_vehiculo, v_km, v_salida);
end;
$$;

-- VENTA: {id, folio, jornada_id, fecha, metodo: EFECTIVO|TRANSFERENCIA|TARJETA, pagado_centavos?,
--         cambio_centavos?, referencia?, ticket?, lat?, lng?, chofer_id?,
--         detalle: [{producto_id, presentacion_id?, descripcion?, unidad?, cantidad, cantidad_base?,
--                    precio_unitario_centavos, importe_centavos?}]}
create function privado.ruta_venta(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_id      uuid := privado.ruta_uuid(d, 'id');
    v_jornada public.ruta_jornadas;
    v_chofer  uuid;
    v_fecha   timestamptz := coalesce((d ->> 'fecha')::timestamptz, now());
    v_r       record;
    v_prod    public.productos;
    v_factor  numeric;
    v_cant    numeric;
    v_base    numeric;
    v_precio  bigint;
    v_importe bigint;
    v_total   bigint := 0;
    v_arts    numeric := 0;
begin
    if exists (select 1 from public.ruta_ventas where id = v_id) then
        return;
    end if;
    v_jornada := privado.ruta_jornada(privado.ruta_uuid(d, 'jornada_id'), p_sucursal);
    v_chofer := coalesce(privado.ruta_uuid(d, 'chofer_id', false), v_jornada.chofer_id);
    perform privado.ruta_exigir_usuario(v_chofer);
    if nullif(d ->> 'folio', '') is null then
        raise exception 'Falta "folio"' using errcode = '22023';
    end if;
    if jsonb_typeof(d -> 'detalle') is distinct from 'array' or jsonb_array_length(d -> 'detalle') = 0 then
        raise exception 'La venta % no trae productos', d ->> 'folio' using errcode = '22023';
    end if;

    insert into public.ruta_ventas (id, folio, jornada_id, sucursal_id, telefono_id, chofer_id, fecha, articulos,
                                    total_centavos, metodo, pagado_centavos, cambio_centavos, referencia, ticket,
                                    lat, lng)
    values (v_id, d ->> 'folio', v_jornada.id, p_sucursal, p_telefono, v_chofer, v_fecha, 0, 0,
            upper(coalesce(nullif(d ->> 'metodo', ''), 'EFECTIVO')), (d ->> 'pagado_centavos')::bigint,
            coalesce((d ->> 'cambio_centavos')::bigint, 0), nullif(d ->> 'referencia', ''),
            upper(nullif(d ->> 'ticket', '')), (d ->> 'lat')::double precision, (d ->> 'lng')::double precision);

    for v_r in select value as r, ordinality as n from jsonb_array_elements(d -> 'detalle') with ordinality loop
        select * into v_prod from public.productos where id = (v_r.r ->> 'producto_id')::uuid;
        if v_prod.id is null then
            raise exception 'No existe el producto % (renglón %)', v_r.r ->> 'producto_id', v_r.n using errcode = 'P0002';
        end if;
        v_factor := 1;
        if nullif(v_r.r ->> 'presentacion_id', '') is not null then
            select factor into v_factor from public.presentaciones
            where id = (v_r.r ->> 'presentacion_id')::uuid and producto_id = v_prod.id;
            if v_factor is null then
                raise exception 'La presentación % no es del producto % (renglón %)',
                    v_r.r ->> 'presentacion_id', v_prod.nombre, v_r.n using errcode = 'P0002';
            end if;
        end if;
        v_cant := (v_r.r ->> 'cantidad')::numeric;
        if v_cant is null or v_cant <= 0 then
            raise exception 'Cantidad inválida en el renglón %', v_r.n using errcode = '22023';
        end if;
        v_base := coalesce((v_r.r ->> 'cantidad_base')::numeric, round(v_cant * v_factor, 3));
        v_precio := (v_r.r ->> 'precio_unitario_centavos')::bigint;
        if v_precio is null then
            raise exception 'Falta el precio en el renglón %', v_r.n using errcode = '22023';
        end if;
        v_importe := coalesce((v_r.r ->> 'importe_centavos')::bigint, round(v_cant * v_precio));

        insert into public.ruta_venta_detalle (venta_id, renglon, producto_id, presentacion_id, descripcion, unidad,
                                               cantidad, cantidad_base, precio_unitario_centavos, importe_centavos)
        values (v_id, v_r.n, v_prod.id, nullif(v_r.r ->> 'presentacion_id', '')::uuid,
                coalesce(nullif(v_r.r ->> 'descripcion', ''), v_prod.nombre),
                coalesce(nullif(v_r.r ->> 'unidad', ''), v_prod.unidad), v_cant, v_base, v_precio, v_importe);

        perform privado.descontar_peps(v_prod.id, p_sucursal, v_base, 'VENTA', v_id, v_chofer, v_fecha,
                                       'Venta en ruta ' || (d ->> 'folio'));
        v_total := v_total + v_importe;
        v_arts := v_arts + v_cant;
    end loop;

    update public.ruta_ventas set total_centavos = v_total, articulos = v_arts where id = v_id;
end;
$$;

-- CANCELACION: {venta_id, fecha?, motivo, autorizada_por?}
-- La mercancía regresa a los mismos lotes de los que salió.
create function privado.ruta_cancelacion(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_venta public.ruta_ventas;
    v_fecha timestamptz := coalesce((d ->> 'fecha')::timestamptz, now());
    v_autor uuid := privado.ruta_uuid(d, 'autorizada_por', false);
begin
    select * into v_venta from public.ruta_ventas
    where id = privado.ruta_uuid(d, 'venta_id') and sucursal_id = p_sucursal;
    if v_venta.id is null then
        raise exception 'La venta % todavía no llega', d ->> 'venta_id' using errcode = 'P0002';
    end if;
    if v_venta.estado = 'CANCELADA' then
        return;
    end if;
    if v_autor is not null then
        perform privado.ruta_exigir_usuario(v_autor);
    end if;

    update public.ruta_ventas
    set estado = 'CANCELADA', cancelada_en = v_fecha, autorizada_por = v_autor,
        motivo_cancelacion = nullif(d ->> 'motivo', '')
    where id = v_venta.id;

    insert into public.movimientos_inventario
        (producto_id, sucursal_id, lote_id, tipo, cantidad, referencia_id, usuario_id, fecha, notas)
    select m.producto_id, m.sucursal_id, m.lote_id, 'CANCELACION_VENTA', -m.cantidad, m.referencia_id,
           coalesce(v_autor, v_venta.chofer_id), v_fecha, 'Cancelación en ruta ' || v_venta.folio
    from public.movimientos_inventario m
    where m.referencia_id = v_venta.id and m.tipo = 'VENTA';
end;
$$;

-- TICKET: {venta_id, ticket}  (p. ej. se reimprimió o se mandó por WhatsApp después)
create function privado.ruta_ticket(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
begin
    update public.ruta_ventas
    set ticket = upper(d ->> 'ticket')
    where id = privado.ruta_uuid(d, 'venta_id') and sucursal_id = p_sucursal;
    if not found then
        raise exception 'La venta % todavía no llega', d ->> 'venta_id' using errcode = 'P0002';
    end if;
end;
$$;

-- MERMA: {id, folio, jornada_id, producto_id, cantidad (unidad base), motivo, fecha?, usuario_id?,
--         valor_venta_centavos?}
create function privado.ruta_merma(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_id       uuid := privado.ruta_uuid(d, 'id');
    v_jornada  public.ruta_jornadas;
    v_producto uuid := privado.ruta_uuid(d, 'producto_id');
    v_cantidad numeric := (d ->> 'cantidad')::numeric;
    v_fecha    timestamptz := coalesce((d ->> 'fecha')::timestamptz, now());
    v_usuario  uuid;
    v_costo    bigint;
begin
    if exists (select 1 from public.mermas where id = v_id) then
        return;
    end if;
    v_jornada := privado.ruta_jornada(privado.ruta_uuid(d, 'jornada_id'), p_sucursal);
    v_usuario := coalesce(privado.ruta_uuid(d, 'usuario_id', false), v_jornada.chofer_id);
    perform privado.ruta_exigir_usuario(v_usuario);
    if not exists (select 1 from public.productos where id = v_producto) then
        raise exception 'No existe el producto %', v_producto using errcode = 'P0002';
    end if;
    if v_cantidad is null or v_cantidad <= 0 then
        raise exception 'Cantidad de merma inválida' using errcode = '22023';
    end if;
    if nullif(d ->> 'folio', '') is null or nullif(d ->> 'motivo', '') is null then
        raise exception 'La merma necesita folio y motivo' using errcode = '22023';
    end if;

    v_costo := privado.descontar_peps(v_producto, p_sucursal, v_cantidad, 'MERMA', v_id, v_usuario, v_fecha,
                                      'Merma en ruta ' || (d ->> 'folio'));

    insert into public.mermas (id, folio, producto_id, sucursal_id, cantidad, costo_centavos, motivo, usuario_id,
                               fecha, jornada_id, valor_venta_centavos)
    values (v_id, d ->> 'folio', v_producto, p_sucursal, v_cantidad, v_costo, d ->> 'motivo', v_usuario, v_fecha,
            v_jornada.id, (d ->> 'valor_venta_centavos')::bigint);
end;
$$;

-- UBICACIONES: {jornada_id, puntos: [{lat, lng, precision_m?, en}]}
-- Los puntos sin coordenadas válidas se descartan.
create function privado.ruta_ubicaciones(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_jornada public.ruta_jornadas := privado.ruta_jornada(privado.ruta_uuid(d, 'jornada_id'), p_sucursal);
begin
    insert into public.ruta_ubicaciones (jornada_id, lat, lng, precision_m, en)
    select v_jornada.id, (p ->> 'lat')::double precision, (p ->> 'lng')::double precision,
           (p ->> 'precision_m')::real, (p ->> 'en')::timestamptz
    from jsonb_array_elements(coalesce(d -> 'puntos', '[]')) p
    where (p ->> 'en') is not null
      and (p ->> 'lat')::double precision between -90 and 90
      and (p ->> 'lng')::double precision between -180 and 180
    on conflict (jornada_id, en) do nothing;
end;
$$;

-- JORNADA_CIERRE: {jornada_id, cierre?, efectivo_contado_centavos, efectivo_desglose?, km_cierre?,
--                  cierre_firmado_por?, notas?}
create function privado.ruta_jornada_cierre(p_sucursal uuid, p_telefono uuid, d jsonb)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_jornada public.ruta_jornadas := privado.ruta_jornada(privado.ruta_uuid(d, 'jornada_id'), p_sucursal);
    v_firma   uuid := privado.ruta_uuid(d, 'cierre_firmado_por', false);
    v_cierre  timestamptz := coalesce((d ->> 'cierre')::timestamptz, now());
    v_km      integer := (d ->> 'km_cierre')::integer;
begin
    if v_jornada.estado = 'CERRADA' then
        return;
    end if;
    if (d ->> 'efectivo_contado_centavos') is null then
        raise exception 'Falta "efectivo_contado_centavos"' using errcode = '22023';
    end if;
    if v_firma is not null then
        perform privado.ruta_exigir_usuario(v_firma);
    end if;

    update public.ruta_jornadas
    set estado = 'CERRADA', cierre = v_cierre, km_cierre = v_km,
        efectivo_contado_centavos = (d ->> 'efectivo_contado_centavos')::bigint,
        efectivo_desglose = d -> 'efectivo_desglose', cierre_firmado_por = v_firma,
        notas_cierre = nullif(d ->> 'notas', '')
    where id = v_jornada.id;

    perform privado.ruta_kilometraje(v_jornada.vehiculo_id, v_km, v_cierre);
end;
$$;

-- Intenta pasar un envío a sus tablas. Si falla, se deshace solo lo de ese
-- envío y queda con estado ERROR y el motivo; nunca se pierde.
create function privado.ruta_intentar(p_envio uuid)
returns text
language plpgsql
set search_path = ''
as $$
declare
    v_envio public.ruta_envios;
begin
    select * into v_envio from public.ruta_envios where id = p_envio for update;
    if v_envio.id is null or v_envio.estado = 'PROCESADO' then
        return v_envio.estado;
    end if;

    begin
        case v_envio.tipo
            when 'CHEQUEO'        then perform privado.ruta_chequeo(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'JORNADA_INICIO' then perform privado.ruta_jornada_inicio(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'VENTA'          then perform privado.ruta_venta(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'CANCELACION'    then perform privado.ruta_cancelacion(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'TICKET'         then perform privado.ruta_ticket(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'MERMA'          then perform privado.ruta_merma(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'UBICACIONES'    then perform privado.ruta_ubicaciones(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            when 'JORNADA_CIERRE' then perform privado.ruta_jornada_cierre(v_envio.sucursal_id, v_envio.telefono_id, v_envio.datos);
            else raise exception 'Tipo de envío desconocido: %', v_envio.tipo using errcode = '22023';
        end case;
        -- Las llaves foráneas de mermas y movimientos son diferibles: se
        -- revisan aquí para que un error caiga en este envío y no al final.
        set constraints all immediate;
        set constraints all deferred;

        update public.ruta_envios
        set estado = 'PROCESADO', procesado_en = now(), error = null, intentos = intentos + 1
        where id = p_envio;
        return 'PROCESADO';
    exception when others then
        update public.ruta_envios
        set estado = 'ERROR', error = sqlerrm, intentos = intentos + 1
        where id = p_envio;
        return 'ERROR';
    end;
end;
$$;

-- Después de pasar un envío con jornada, reintenta los de esa jornada que
-- fallaron porque llegaron antes de tiempo (p. ej. una venta antes que el
-- inicio de la jornada). Una sola pasada, en el orden en que se crearon.
create function privado.ruta_reintentar_jornada(p_jornada uuid, p_excepto uuid)
returns void
language plpgsql
set search_path = ''
as $$
declare
    v_id uuid;
begin
    if p_jornada is null then
        return;
    end if;
    for v_id in
        select e.id from public.ruta_envios e
        where e.jornada_id = p_jornada and e.estado = 'ERROR' and e.id <> p_excepto and e.intentos < 20
        order by e.creado_en, e.recibido_en
    loop
        perform privado.ruta_intentar(v_id);
    end loop;
end;
$$;

revoke all on function privado.descontar_peps(uuid, uuid, numeric, text, uuid, uuid, timestamptz, text),
    privado.ruta_uuid(jsonb, text, boolean), privado.ruta_jornada(uuid, uuid), privado.ruta_exigir_usuario(uuid),
    privado.ruta_kilometraje(uuid, integer, timestamptz), privado.ruta_chequeo(uuid, uuid, jsonb),
    privado.ruta_jornada_inicio(uuid, uuid, jsonb), privado.ruta_venta(uuid, uuid, jsonb),
    privado.ruta_cancelacion(uuid, uuid, jsonb), privado.ruta_ticket(uuid, uuid, jsonb),
    privado.ruta_merma(uuid, uuid, jsonb), privado.ruta_ubicaciones(uuid, uuid, jsonb),
    privado.ruta_jornada_cierre(uuid, uuid, jsonb), privado.ruta_intentar(uuid),
    privado.ruta_reintentar_jornada(uuid, uuid)
    from public;

-- ---------------------------------------------------------------------
-- Funciones del teléfono
-- ---------------------------------------------------------------------

-- Registra el teléfono en la ruta de la cuenta y le asigna su terminal.
-- Volver a llamarla con el mismo id regresa lo mismo.
create function public.ruta_registrar_telefono(p_id uuid, p_nombre text default null)
returns table (telefono_id uuid, terminal text, sucursal_id uuid, ruta text, prefijo text)
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_sucursal uuid := privado.cuenta_ruta();
    v_tel      public.ruta_telefonos;
    v_terminal text;
    v_intento  integer := 0;
begin
    if v_sucursal is null then
        raise exception 'Esta cuenta no es de una ruta: entra con la cuenta del camión' using errcode = '42501';
    end if;
    if not exists (select 1 from public.rutas r where r.sucursal_id = v_sucursal and r.activo) then
        raise exception 'La ruta no está dada de alta o está desactivada' using errcode = '42501';
    end if;

    select * into v_tel from public.ruta_telefonos t where t.id = p_id;
    if v_tel.id is not null then
        if v_tel.sucursal_id <> v_sucursal then
            raise exception 'Este teléfono ya está registrado en otra ruta' using errcode = '42501';
        end if;
        if not v_tel.activo then
            raise exception 'Este teléfono fue dado de baja: pide al administrador que lo reactive' using errcode = '42501';
        end if;
        update public.ruta_telefonos t
        set nombre = coalesce(nullif(trim(p_nombre), ''), t.nombre), usuario_id = privado.usuario_actual(),
            ultimo_contacto = now()
        where t.id = p_id;
    else
        loop
            v_intento := v_intento + 1;
            v_terminal := upper(lpad(to_hex((random() * 65535)::integer), 4, '0'));
            exit when not exists (select 1 from public.ruta_telefonos t
                                  where t.sucursal_id = v_sucursal and t.terminal = v_terminal);
            if v_intento > 200 then
                raise exception 'No hay terminales libres en esta ruta';
            end if;
        end loop;
        insert into public.ruta_telefonos (id, sucursal_id, usuario_id, terminal, nombre, ultimo_contacto)
        values (p_id, v_sucursal, privado.usuario_actual(), v_terminal, nullif(trim(p_nombre), ''), now());
    end if;

    return query
    select t.id, t.terminal, t.sucursal_id, s.nombre, r.prefijo
    from public.ruta_telefonos t
    join public.sucursales s on s.id = t.sucursal_id
    join public.rutas r on r.sucursal_id = t.sucursal_id
    where t.id = p_id;
end;
$$;

-- Personal que puede entrar en el teléfono de esta ruta, con el hash de su
-- PIN para revisarlo sin internet. El teléfono reemplaza su lista con esto
-- (quien ya no viene, ya no entra).
create function public.ruta_bajar_personal()
returns table (usuario_id uuid, nombre text, usuario text, rol_ruta text, sucursal_id uuid, pin_hash text)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
    v_sucursal uuid := privado.cuenta_ruta();
begin
    if v_sucursal is null then
        raise exception 'Esta cuenta no es de una ruta' using errcode = '42501';
    end if;
    return query
    select p.usuario_id, u.nombre_completo, u.usuario, p.rol_ruta, p.sucursal_id, p.pin_hash
    from public.ruta_personal p
    join public.usuarios u on u.id = p.usuario_id
    where p.activo and u.activo and u.eliminado_en is null
      and (p.sucursal_id is null or p.sucursal_id = v_sucursal)
    order by u.nombre_completo;
end;
$$;

-- Sube lo que el teléfono tiene en cola, en el orden en que lo creó:
--   p_envios: [{"id": uuid, "tipo": "VENTA", "creado_en": "...", "datos": {...}}, ...]
-- Regresa por cada envío su estado: PROCESADO, o ERROR con el motivo. En los
-- dos casos ya quedó guardado en la nube y el teléfono lo puede quitar de su
-- cola; los errores los revisa el administrador en el panel. Si el mismo id
-- ya había llegado, regresa su estado sin volver a procesarlo.
create function public.ruta_subir(p_telefono_id uuid, p_envios jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_sucursal  uuid := privado.cuenta_ruta();
    v_tel       public.ruta_telefonos;
    v_e         jsonb;
    v_id        uuid;
    v_tipo      text;
    v_jornada   uuid;
    v_existente public.ruta_envios;
    v_estado    text;
    v_resultado jsonb := '[]';
begin
    if v_sucursal is null then
        raise exception 'Esta cuenta no es de una ruta' using errcode = '42501';
    end if;
    select * into v_tel from public.ruta_telefonos where id = p_telefono_id;
    if v_tel.id is null or v_tel.sucursal_id <> v_sucursal then
        raise exception 'Este teléfono no está registrado en la ruta' using errcode = '42501';
    end if;
    if not v_tel.activo then
        raise exception 'Este teléfono fue dado de baja' using errcode = '42501';
    end if;
    if jsonb_typeof(p_envios) is distinct from 'array' then
        raise exception 'p_envios debe ser una lista' using errcode = '22023';
    end if;

    update public.ruta_telefonos set ultimo_contacto = now() where id = p_telefono_id;

    for v_e in select value from jsonb_array_elements(p_envios) loop
        v_id := (v_e ->> 'id')::uuid;
        v_tipo := upper(coalesce(v_e ->> 'tipo', ''));
        if v_id is null or v_tipo = '' or jsonb_typeof(v_e -> 'datos') is distinct from 'object' then
            raise exception 'Cada envío necesita id, tipo y datos' using errcode = '22023';
        end if;

        select * into v_existente from public.ruta_envios where id = v_id;
        if v_existente.id is not null then
            v_resultado := v_resultado || jsonb_build_object('id', v_id, 'estado', v_existente.estado,
                                                             'error', v_existente.error, 'repetido', true);
            continue;
        end if;

        v_jornada := case when v_tipo = 'JORNADA_INICIO' then (v_e -> 'datos' ->> 'id')
                          else v_e -> 'datos' ->> 'jornada_id' end;
        insert into public.ruta_envios (id, telefono_id, sucursal_id, jornada_id, tipo, datos, creado_en)
        values (v_id, p_telefono_id, v_sucursal, v_jornada, v_tipo, v_e -> 'datos',
                coalesce((v_e ->> 'creado_en')::timestamptz, now()));

        v_estado := privado.ruta_intentar(v_id);
        if v_estado = 'PROCESADO' then
            perform privado.ruta_reintentar_jornada(v_jornada, v_id);
        end if;

        v_resultado := v_resultado || jsonb_build_object(
            'id', v_id, 'estado', v_estado,
            'error', (select error from public.ruta_envios where id = v_id));
    end loop;

    return v_resultado;
end;
$$;

-- ---------------------------------------------------------------------
-- Funciones del panel (solo una persona administradora)
-- ---------------------------------------------------------------------

-- Alta o cambio de una ruta. Sin p_sucursal_id crea la sucursal (con el
-- prefijo como código); con él, convierte esa sucursal en ruta (no puede ser
-- el almacén ni tener cajas). Regresa el id de la sucursal.
create function public.ruta_guardar(p_sucursal_id uuid, p_nombre text, p_prefijo text,
                                    p_vehiculo_id uuid default null, p_activo boolean default true)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_prefijo  text := upper(trim(coalesce(p_prefijo, '')));
    v_nombre   text := nullif(trim(coalesce(p_nombre, '')), '');
    v_sucursal public.sucursales;
    v_id       uuid := p_sucursal_id;
begin
    perform privado.exigir_admin();
    if v_prefijo !~ '^[A-Z0-9]{2,10}$' then
        raise exception 'El prefijo lleva de 2 a 10 letras o números, sin espacios' using errcode = '22023';
    end if;
    if exists (select 1 from public.rutas where prefijo = v_prefijo and sucursal_id is distinct from p_sucursal_id) then
        raise exception 'Ese prefijo ya lo usa otra ruta' using errcode = '23505';
    end if;
    if p_vehiculo_id is not null
       and not exists (select 1 from public.vehiculos where id = p_vehiculo_id and activo and eliminado_en is null) then
        raise exception 'El vehículo no existe o está inactivo' using errcode = 'P0002';
    end if;

    if v_id is null then
        if v_nombre is null then
            raise exception 'Escribe el nombre de la ruta' using errcode = '22023';
        end if;
        if exists (select 1 from public.sucursales where lower(codigo) = lower(v_prefijo)) then
            raise exception 'Ya hay una sucursal con el código %: usa otro prefijo', v_prefijo using errcode = '23505';
        end if;
        insert into public.sucursales (codigo, nombre, tipo) values (v_prefijo, v_nombre, 'RUTA')
        returning id into v_id;
    else
        select * into v_sucursal from public.sucursales where id = v_id;
        if v_sucursal.id is null then
            raise exception 'No existe la sucursal' using errcode = 'P0002';
        end if;
        if v_sucursal.es_almacen then
            raise exception 'El almacén no puede ser una ruta' using errcode = '22023';
        end if;
        if v_sucursal.tipo <> 'RUTA'
           and exists (select 1 from public.dispositivo where sucursal_id = v_id and activo) then
            raise exception 'Esa sucursal tiene cajas de escritorio: una ruta no lleva cajas' using errcode = '22023';
        end if;
        update public.sucursales set tipo = 'RUTA', nombre = coalesce(v_nombre, nombre) where id = v_id;
    end if;

    insert into public.rutas (sucursal_id, prefijo, vehiculo_id, activo)
    values (v_id, v_prefijo, p_vehiculo_id, coalesce(p_activo, true))
    on conflict (sucursal_id) do update
        set prefijo = excluded.prefijo, vehiculo_id = excluded.vehiculo_id, activo = excluded.activo;
    return v_id;
end;
$$;

-- Alta (p_id nulo) o cambio de un vehículo. Regresa su id.
create function public.ruta_guardar_vehiculo(p_id uuid, p_numero_economico text, p_placas text,
                                             p_marca text default null, p_modelo text default null,
                                             p_anio integer default null, p_kilometraje integer default null,
                                             p_notas text default null, p_activo boolean default true)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_numero text := nullif(trim(coalesce(p_numero_economico, '')), '');
    v_placas text := nullif(upper(trim(coalesce(p_placas, ''))), '');
    v_id     uuid := p_id;
begin
    perform privado.exigir_admin();
    if v_numero is null or v_placas is null then
        raise exception 'El vehículo necesita número económico y placas' using errcode = '22023';
    end if;
    if p_kilometraje is not null and p_kilometraje < 0 then
        raise exception 'El kilometraje no puede ser negativo' using errcode = '22023';
    end if;
    if exists (select 1 from public.vehiculos
               where upper(placas) = v_placas and eliminado_en is null and id is distinct from p_id) then
        raise exception 'Ya hay un vehículo con las placas %', v_placas using errcode = '23505';
    end if;
    if exists (select 1 from public.vehiculos
               where lower(numero_economico) = lower(v_numero) and eliminado_en is null and id is distinct from p_id) then
        raise exception 'Ya hay un vehículo con el número económico %', v_numero using errcode = '23505';
    end if;

    if v_id is null then
        insert into public.vehiculos (numero_economico, placas, marca, modelo, anio, kilometraje, kilometraje_en,
                                      notas, activo)
        values (v_numero, v_placas, nullif(trim(p_marca), ''), nullif(trim(p_modelo), ''), p_anio,
                coalesce(p_kilometraje, 0), case when p_kilometraje is not null then now() end,
                nullif(trim(p_notas), ''), coalesce(p_activo, true))
        returning id into v_id;
    else
        update public.vehiculos
        set numero_economico = v_numero, placas = v_placas, marca = nullif(trim(p_marca), ''),
            modelo = nullif(trim(p_modelo), ''), anio = p_anio,
            -- El administrador puede corregir el kilometraje (p. ej. cambio de tablero).
            kilometraje = coalesce(p_kilometraje, kilometraje),
            kilometraje_en = case when p_kilometraje is not null and p_kilometraje <> kilometraje
                                  then now() else kilometraje_en end,
            notas = nullif(trim(p_notas), ''), activo = coalesce(p_activo, true)
        where id = v_id and eliminado_en is null;
        if not found then
            raise exception 'No existe el vehículo' using errcode = 'P0002';
        end if;
    end if;
    return v_id;
end;
$$;

-- Alta (p_id nulo) o cambio de un punto del chequeo. Regresa su id.
create function public.ruta_guardar_punto_chequeo(p_id uuid, p_nombre text, p_descripcion text default null,
                                                  p_critico boolean default false, p_orden integer default null,
                                                  p_activo boolean default true)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_nombre text := nullif(trim(coalesce(p_nombre, '')), '');
    v_id     uuid := p_id;
begin
    perform privado.exigir_admin();
    if v_nombre is null then
        raise exception 'Escribe el nombre del punto' using errcode = '22023';
    end if;
    if exists (select 1 from public.chequeo_puntos
               where lower(nombre) = lower(v_nombre) and eliminado_en is null and id is distinct from p_id) then
        raise exception 'Ya hay un punto llamado %', v_nombre using errcode = '23505';
    end if;

    if v_id is null then
        insert into public.chequeo_puntos (nombre, descripcion, critico, orden, activo)
        values (v_nombre, nullif(trim(p_descripcion), ''), coalesce(p_critico, false),
                coalesce(p_orden, (select coalesce(max(orden), 0) + 10 from public.chequeo_puntos)),
                coalesce(p_activo, true))
        returning id into v_id;
    else
        update public.chequeo_puntos
        set nombre = v_nombre, descripcion = nullif(trim(p_descripcion), ''), critico = coalesce(p_critico, false),
            orden = coalesce(p_orden, orden), activo = coalesce(p_activo, true)
        where id = v_id and eliminado_en is null;
        if not found then
            raise exception 'No existe el punto' using errcode = 'P0002';
        end if;
    end if;
    return v_id;
end;
$$;

-- Si falla un punto crítico, ¿el teléfono deja salir? (lo aplica el teléfono)
create function public.ruta_configurar_chequeo(p_bloquea_salida boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
    perform privado.exigir_admin();
    insert into public.configuracion_general (clave, valor)
    values ('ruta.chequeo_bloquea_salida', case when p_bloquea_salida then 'SI' else 'NO' end)
    on conflict (clave) do update set valor = excluded.valor;
end;
$$;

-- Dar de baja (o reactivar) un teléfono: ya no puede subir ni registrarse.
create function public.ruta_cambiar_telefono(p_id uuid, p_activo boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
    perform privado.exigir_admin();
    update public.ruta_telefonos set activo = p_activo where id = p_id;
    if not found then
        raise exception 'No existe el teléfono' using errcode = 'P0002';
    end if;
end;
$$;

-- Alta o cambio del personal de ruta. Sin p_pin conserva el que tenía; al
-- dar o devolver el acceso es obligatorio. Los PIN se pueden repetir.
create function public.ruta_guardar_personal(p_usuario_id uuid, p_rol text, p_sucursal_id uuid default null,
                                             p_pin text default null)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_actual public.ruta_personal;
begin
    perform privado.exigir_admin();
    if p_rol is null or p_rol not in ('CHOFER', 'ENCARGADO', 'ALMACEN') then
        raise exception 'El rol de ruta es chofer, encargado o almacén' using errcode = '22023';
    end if;
    if not exists (select 1 from public.usuarios where id = p_usuario_id and activo and eliminado_en is null) then
        raise exception 'La persona no existe o está desactivada' using errcode = 'P0002';
    end if;
    if p_sucursal_id is not null
       and not exists (select 1 from public.sucursales where id = p_sucursal_id and tipo = 'RUTA') then
        raise exception 'Esa sucursal no es una ruta' using errcode = '22023';
    end if;

    select * into v_actual from public.ruta_personal where usuario_id = p_usuario_id;
    if p_pin is null and (v_actual.usuario_id is null or not v_actual.activo) then
        raise exception 'Asigna un PIN de 4 números (es obligatorio al dar o devolver el acceso)' using errcode = '22023';
    end if;
    if p_pin is not null and p_pin !~ '^[0-9]{4}$' then
        raise exception 'El PIN son 4 números' using errcode = '22023';
    end if;

    insert into public.ruta_personal (usuario_id, rol_ruta, sucursal_id, pin_hash, activo)
    values (p_usuario_id, p_rol, p_sucursal_id,
            coalesce(extensions.crypt(p_pin, extensions.gen_salt('bf', 10)), v_actual.pin_hash), true)
    on conflict (usuario_id) do update
        set rol_ruta = excluded.rol_ruta, sucursal_id = excluded.sucursal_id, activo = true,
            pin_hash = excluded.pin_hash;
end;
$$;

-- Nada se borra: la persona deja de poder entrar al teléfono.
create function public.ruta_quitar_personal(p_usuario_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
    perform privado.exigir_admin();
    update public.ruta_personal set activo = false where usuario_id = p_usuario_id;
end;
$$;

-- Reintentar un envío con error (después de corregir lo que faltaba, p. ej.
-- dar de alta un producto o un vehículo). Regresa el estado y el error.
create function public.ruta_reprocesar(p_envio_id uuid)
returns table (estado text, error text)
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_estado text;
begin
    perform privado.exigir_admin();
    v_estado := privado.ruta_intentar(p_envio_id);
    if v_estado is null then
        raise exception 'No existe el envío' using errcode = 'P0002';
    end if;
    if v_estado = 'PROCESADO' then
        perform privado.ruta_reintentar_jornada((select e.jornada_id from public.ruta_envios e where e.id = p_envio_id),
                                                p_envio_id);
    end if;
    return query select e.estado, e.error from public.ruta_envios e where e.id = p_envio_id;
end;
$$;

revoke all on function public.ruta_registrar_telefono(uuid, text), public.ruta_bajar_personal(),
    public.ruta_subir(uuid, jsonb), public.ruta_guardar(uuid, text, text, uuid, boolean),
    public.ruta_guardar_vehiculo(uuid, text, text, text, text, integer, integer, text, boolean),
    public.ruta_guardar_punto_chequeo(uuid, text, text, boolean, integer, boolean),
    public.ruta_configurar_chequeo(boolean), public.ruta_cambiar_telefono(uuid, boolean),
    public.ruta_guardar_personal(uuid, text, uuid, text), public.ruta_quitar_personal(uuid),
    public.ruta_reprocesar(uuid)
    from public, anon;
grant execute on function public.ruta_registrar_telefono(uuid, text), public.ruta_bajar_personal(),
    public.ruta_subir(uuid, jsonb), public.ruta_guardar(uuid, text, text, uuid, boolean),
    public.ruta_guardar_vehiculo(uuid, text, text, text, text, integer, integer, text, boolean),
    public.ruta_guardar_punto_chequeo(uuid, text, text, boolean, integer, boolean),
    public.ruta_configurar_chequeo(boolean), public.ruta_cambiar_telefono(uuid, boolean),
    public.ruta_guardar_personal(uuid, text, uuid, text), public.ruta_quitar_personal(uuid),
    public.ruta_reprocesar(uuid)
    to authenticated;

-- ---------------------------------------------------------------------
-- Fotos del chequeo (Storage, privado)
--   El teléfono sube a  <sucursal_id de su ruta>/<chequeo_id>/<archivo>.
--   Las ven el administrador y la propia ruta (el panel usa URL firmadas).
-- ---------------------------------------------------------------------

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('chequeos', 'chequeos', false, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do nothing;

create policy chequeos_subir on storage.objects for insert to authenticated
    with check (bucket_id = 'chequeos'
                and (storage.foldername(name))[1] = (select privado.cuenta_ruta())::text);
create policy chequeos_ver on storage.objects for select to authenticated
    using (bucket_id = 'chequeos'
           and ((select privado.es_admin())
                or (storage.foldername(name))[1] = (select privado.sucursal_actual())::text));

-- ---------------------------------------------------------------------
-- App de los choferes para descargar (Storage, público)
--   choferes/ultima.json  {"version", "archivo", "notas", "publicada_en", "tamano_bytes"}
--   choferes/<archivo>.apk
--   Cualquiera con el enlace la descarga (página pública /descargas del
--   panel web); solo una persona administradora publica versiones.
-- ---------------------------------------------------------------------

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('apps', 'apps', true, 104857600,
        array['application/vnd.android.package-archive', 'application/octet-stream', 'application/json'])
on conflict (id) do nothing;

create policy apps_publicar on storage.objects for insert to authenticated
    with check (bucket_id = 'apps' and (select privado.rol_actual()) = 'ADMINISTRADOR');
create policy apps_reemplazar on storage.objects for update to authenticated
    using (bucket_id = 'apps' and (select privado.rol_actual()) = 'ADMINISTRADOR')
    with check (bucket_id = 'apps' and (select privado.rol_actual()) = 'ADMINISTRADOR');
create policy apps_ver on storage.objects for select to authenticated
    using (bucket_id = 'apps');

-- ---------------------------------------------------------------------
-- Tiempo real: el panel se recarga con cada envío que llega.
-- ---------------------------------------------------------------------

alter publication supabase_realtime add table public.ruta_envios;
