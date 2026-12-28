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

    @Test
    void unTicketLargoSigueEnOtraHojaSinPerderRenglones() {
        java.util.List<Double> finales = java.util.stream.IntStream.rangeClosed(1, 25).mapToObj(i -> i * 10.0).toList();
        assertEquals(java.util.List.of(0, 10, 20), Impresion.cortes(finales, 105));
        assertEquals(java.util.List.of(0), Impresion.cortes(finales, 250), "si cabe justo, es una sola");
        assertEquals(java.util.List.of(0, 1, 2), Impresion.cortes(java.util.List.of(10.0, 20.0, 30.0), 5), "nunca se queda dando vueltas");
    }
}
