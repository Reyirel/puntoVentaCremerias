package com.cremerias.puntoventa.ui.caja;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Un peso o un importe tecleado en la búsqueda no vende solo lo que lleva ese número en el nombre. */
class NumeroSueltoTest {

    @Test
    void unPesoOUnImporteEsUnNumeroSuelto() {
        for (String t : new String[]{"250", "0.250", "1,5", "20", "304"}) {
            assertTrue(CajaController.esNumeroSuelto(t), t);
        }
    }

    @Test
    void unNombreOUnCodigoDeBarrasNoLoEs() {
        for (String t : new String[]{"leche", "7501055300075", "coca 600", "250 g", ""}) {
            assertFalse(CajaController.esNumeroSuelto(t), t);
        }
    }
}
