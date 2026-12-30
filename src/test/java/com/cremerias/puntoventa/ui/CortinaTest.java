package com.cremerias.puntoventa.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CortinaTest {

    @Test
    void trabadoEsMenosDeVeintidosCuadrosPorSegundo() {
        assertFalse(Cortina.trabado(23, 380)); // 60 por segundo
        assertFalse(Cortina.trabado(11, 380)); // 30 por segundo todavía se ve bien
        assertTrue(Cortina.trabado(6, 380));
        assertTrue(Cortina.trabado(1, 380));
        assertTrue(Cortina.trabado(0, 0));
    }

    @Test
    void noSeAclaraMientrasLaPantallaNuevaSigueOcupada() {
        assertTrue(Cortina.quieto(16, false));
        assertTrue(Cortina.quieto(33, false)); // una computadora modesta que va parejo también cuenta como quieta
        assertFalse(Cortina.quieto(128, false));
        assertFalse(Cortina.quieto(16, true));
    }
}
