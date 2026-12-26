package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CambioDeCostoTest {

    @Test
    void diceCuantoSubioOBajoContraLaUltimaCompra() {
        assertEquals("Subió 12 %\nAntes $100.00", DialogoCompra.cambioDeCosto(10000L, 11200));
        assertEquals("Bajó 10 %\nAntes $100.00", DialogoCompra.cambioDeCosto(10000L, 9000));
        assertEquals("Subió $0.10\nAntes $100.00", DialogoCompra.cambioDeCosto(10000L, 10010));
        assertEquals("", DialogoCompra.cambioDeCosto(10000L, 10000));
        assertEquals("", DialogoCompra.cambioDeCosto(null, 10000));
        assertEquals("", DialogoCompra.cambioDeCosto(10000L, 0));
    }
}
