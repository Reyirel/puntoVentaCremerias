package com.cremerias.puntoventa.model;

import java.math.BigDecimal;
import java.time.Instant;

/** Renglón del listado de ventas del turno. */
public record VentaResumen(
        String id,
        String folio,
        Instant fecha,
        BigDecimal articulos,
        long totalCentavos,
        String metodos,
        boolean cancelada,
        /** Los nombres de lo que llevó, en el orden del ticket y separados con comas. */
        String productos
) {
}
