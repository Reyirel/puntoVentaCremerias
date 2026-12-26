package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.sync.CuentaDeCajaInvalida;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MermaRutaTest {

    @Test
    void laMermaDeLasRutasSeLeeEnGramos() {
        assertEquals("18 g", RutasDatos.cantidadMerma("0.018", "KG"));
        assertEquals("1.25 kg", RutasDatos.cantidadMerma("1.250", "KG"));
        assertEquals("2 pzas", RutasDatos.cantidadMerma("2", "PZA"));
        assertEquals("", RutasDatos.cantidadMerma(null, null));
    }

    @Test
    void siLaNubeRechazaLaCajaSeExplicaEnEspanol() {
        String m = ConexionNube.explicar(new CuentaDeCajaInvalida(400,
                "No se pudo iniciar sesión con la cuenta de la caja: Invalid login credentials"));
        assertFalse(m.contains("Invalid"), m);
        assertTrue(m.contains("conectarla de nuevo"), m);
    }
}
