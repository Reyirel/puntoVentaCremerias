package com.cremerias.puntoventa.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Producto tal como lo administra el almacén.
 *
 * @param avisoSinVenta aviso propio si no se vende en cierto plazo; nulo = usa el de la sucursal
 */
public record ProductoCatalogo(
        String id,
        String nombre,
        String categoriaId,
        String categoria,
        String marca,
        String clave,
        String codigoInventario,
        Unidad unidad,
        boolean sujetoMerma,
        Disponibilidad disponibilidad,
        Temporada temporada,
        boolean activo,
        List<Presentacion> presentaciones,
        BigDecimal gramajeGramos,
        BigDecimal mermaGramos,
        AvisoSinVenta avisoSinVenta
) {

    /**
     * Lo que pesa cada unidad base que se lleva el cliente (por kilo, cada kilo). Cero si aún no tiene gramaje. La merma
     * no se resta: sale aparte del inventario y no cambia lo que se vendió.
     */
    public BigDecimal gramajeNeto() {
        return gramajeGramos == null ? BigDecimal.ZERO : gramajeGramos;
    }

    /** De temporada y todavía no empieza: no se vende ni se pide solo, pero ya se puede comprar y mandar a las tiendas. */
    public boolean porEmpezar(LocalDate hoy) {
        return !activo && disponibilidad == Disponibilidad.TEMPORADA && temporada != null && hoy.isBefore(temporada.desde());
    }

    /** Si se puede comprar y surtir: lo que se vende y lo de una temporada que viene. */
    public boolean sePuedeSurtir() {
        return activo || porEmpezar(LocalDate.now());
    }

    public Presentacion principal() {
        return presentaciones.stream().filter(Presentacion::principal).findFirst()
                .orElse(presentaciones.isEmpty() ? null : presentaciones.getFirst());
    }
}
