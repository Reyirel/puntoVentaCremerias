package com.cremerias.puntoventa.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * La merma se escribe y se muestra en gramos («de cada kilo se pierden 20 g»). En la base y en la nube
 * se guarda como parte del contenido ({@code merma_pct}), que es con lo que se descuenta al vender
 * cualquier cantidad: aquí se pasa de una a otra.
 */
public final class MermaGramos {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    private MermaGramos() {
    }

    /** Gramos perdidos de un contenido de {@code gramosContenido} → parte que se guarda. */
    public static BigDecimal aPorcentaje(BigDecimal gramos, BigDecimal gramosContenido) {
        if (gramos == null || gramos.signum() <= 0 || gramosContenido == null || gramosContenido.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return gramos.multiply(CIEN).divide(gramosContenido, 3, RoundingMode.HALF_UP);
    }

    /** Lo guardado → gramos que se pierden de ese contenido. */
    public static BigDecimal aGramos(BigDecimal porcentaje, BigDecimal gramosContenido) {
        if (porcentaje == null || porcentaje.signum() <= 0 || gramosContenido == null || gramosContenido.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal g = porcentaje.multiply(gramosContenido).divide(CIEN, 1, RoundingMode.HALF_UP).stripTrailingZeros();
        return g.scale() < 0 ? g.setScale(0) : g;
    }
}
