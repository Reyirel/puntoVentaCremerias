package com.cremerias.puntoventa.ui.caja;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DialogoCantidadTest {

    @Test
    void unCodigoDelLectorNoEsUnaCantidad() {
        assertTrue(DialogoCantidad.pareceCodigo("7501234000314"));
        assertTrue(DialogoCantidad.pareceCodigo("750123400")); // el campo corta lo que no cabe
        assertTrue(DialogoCantidad.pareceCodigo("00012345"));
    }

    @Test
    void loQueSiSeVendeSigueIgual() {
        for (String s : new String[]{"0.250", "250", "1500", "12.5", "100000", "", "2"}) {
            assertFalse(DialogoCantidad.pareceCodigo(s), s);
        }
        assertFalse(DialogoCantidad.pareceCodigo(null));
    }

    @Test
    void sinPuntoYDeCienEnAdelanteSonGramos() {
        for (String s : new String[]{"100", "250", "1500", "49999"}) {
            assertTrue(DialogoCantidad.sonGramos(s), s);
        }
        for (String s : new String[]{"0.250", ".5", "2", "12", "60", "99", "100.5", "50000", "750123", "", null}) {
            assertFalse(DialogoCantidad.sonGramos(s), s);
        }
    }
}
