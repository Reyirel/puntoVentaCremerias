package com.cremerias.puntoventa.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

public enum Unidad {

    PZA(0),
    KG(3);

    private final int decimales;

    Unidad(int decimales) {
        this.decimales = decimales;
    }

    public boolean esGranel() {
        return this == KG;
    }

    public BigDecimal normalizar(BigDecimal cantidad) {
        return cantidad.setScale(decimales, RoundingMode.HALF_UP);
    }

    /** "3", "0.250 kg" */
    public String formatear(BigDecimal cantidad) {
        return this == KG
                ? normalizar(cantidad).toPlainString() + " kg"
                : normalizar(cantidad).toPlainString();
    }
}
