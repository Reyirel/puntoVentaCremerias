package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** El ticket cabe completo en el rollo: antes se cortaban los centavos. */
class ImpresionTest {

    private static final double TICKET = 226.8; // 42 letras

    @Test
    void enUnRolloCon72MmUtilesSeEncogeHastaCaber() {
        double util = 204;
        assertTrue(TICKET * Impresion.escala(util, TICKET) <= util + 0.01);
    }

    @Test
    void siSobraPapelNoSeAgranda() {
        assertEquals(1, Impresion.escala(612, TICKET));
    }
}
