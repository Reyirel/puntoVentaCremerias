-- =====================================================================
-- Cambiar el precio de lo que ya está en la tienda
--
-- Hasta ahora lote_precios era solo de alta: el precio con el que se
-- surtió ya no cambiaba. Con esto el administrador puede corregirlo y el
-- cambio llega a todas las cajas (cambia su sincronizado_en, así que lo
-- bajan solas, también las que tengan una versión anterior).
--
--   * cambiado_en: cuándo se cambió el precio a mano; nulo = es el del
--     surtido. Las ventas ya cobradas no cambian: guardan su propio precio.
--   * Gana siempre el cambio más nuevo. Una caja que vuelve a subir un
--     lote viejo manda el precio anterior sin cambiado_en (o con uno más
--     viejo): se ignora en lugar de pisar el precio nuevo.
--   * Solo cambia el precio: el lote y la presentación se quedan.
--
-- No modifica ningún precio existente. Se aplica ANTES de instalar en las
-- cajas la versión que permite cambiar precios en la tienda.
-- =====================================================================

alter table public.lote_precios add column cambiado_en timestamptz;

comment on column public.lote_precios.cambiado_en is
    'Cuándo se cambió el precio a mano después de surtirlo. Nulo: es el precio del surtido.';

create function privado.cuidar_cambio_precio()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    -- Va aparte y primero: least() ignora los nulos y lo daría por recién cambiado.
    if new.cambiado_en is null then
        return null; -- es el precio del surtido: la fila se queda como está
    end if;

    -- Una caja con el reloj adelantado no debe impedir los cambios que sigan.
    new.cambiado_en := least(new.cambiado_en, now());
    if new.cambiado_en <= old.cambiado_en then
        return null; -- es un cambio más viejo que el que ya está
    end if;

    new.id := old.id;
    new.lote_id := old.lote_id;
    new.presentacion_id := old.presentacion_id;
    return new;
end;
$$;

revoke all on function privado.cuidar_cambio_precio() from public;

-- Corre antes que marcar_sincronizado (van en orden alfabético): lo que se
-- ignora tampoco se vuelve a mandar a las cajas.
create trigger cuidar_cambio_precio
    before update on public.lote_precios
    for each row execute function privado.cuidar_cambio_precio();

-- Con este permiso, subir_cambios deja de ignorar los cambios de esta tabla.
grant update on public.lote_precios to authenticated;

-- El administrador y las cajas; en la web, un supervisor o cajero no.
create policy cambio on public.lote_precios for update to authenticated
    using ((select privado.es_admin()))
    with check ((select privado.es_admin()));
