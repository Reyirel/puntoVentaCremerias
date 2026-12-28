package com.cremerias.puntoventa.model;

import java.math.BigDecimal;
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

    public Presentacion principal() {
        return presentaciones.stream().filter(Presentacion::principal).findFirst()
                .orElse(presentaciones.isEmpty() ? null : presentaciones.getFirst());
    }
}
