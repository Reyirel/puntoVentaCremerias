package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LecturaSueltaTest {

    private final LecturaSuelta lectura = new LecturaSuelta();

    private long escribir(String texto, long desde, long cada) {
        long t = desde;
        for (char c : texto.toCharArray()) {
            lectura.tecla(String.valueOf(c), t);
            t += cada;
        }
        return t;
    }

    @Test
    void elLectorEscribeDeGolpe() {
        long t = escribir("7501234000079", 1000, 10);
        assertEquals("7501234000079", lectura.tomar(t));
        assertNull(lectura.tomar(t), "cada lectura se toma una sola vez");
    }

    @Test
    void unaPersonaEscribiendoLaCantidadNoEsUnCodigo() {
        assertNull(lectura.tomar(escribir("12", 1000, 10)));
        assertNull(lectura.tomar(escribir("1234567", 5000, 200)));
        long t = escribir("7501234000079", 9000, 10);
        assertNull(lectura.tomar(t + 2000), "el Enter llegó mucho después");
    }

    @Test
    void alBuscarQuedaSoloElCodigoNuevoYCompleto() {
        assertEquals("7501234000079", LecturaSuelta.soloElCodigo("leche7501234000079", "7501234000079"));
        assertEquals("7501234000079", LecturaSuelta.soloElCodigo("75012340003147501234000079", "7501234000079"));
        assertEquals("7501234000079", LecturaSuelta.soloElCodigo("7501234000079", "4000079"),
                "la pantalla se detuvo a medio código");
    }

    @Test
    void unCodigoCortoDeUnProductoTambienEsDelLector() {
        assertEquals("101", lectura.tomar(escribir("101", 1000, 10), "101"::equals));
        assertNull(lectura.tomar(escribir("200", 3000, 10), "101"::equals), "un importe escrito rápido no es un código");
        assertNull(lectura.tomar(escribir("101", 5000, 200), "101"::equals), "lo tecleó una persona");
    }

    @Test
    void loTecleadoAntesNoSeMezclaConElCodigo() {
        escribir("12", 1000, 10);
        assertTrue(lectura.tecla("7", 3000));
        assertFalse(lectura.tecla("5", 3010));
        assertFalse(lectura.tecla("\r", 3015));
        assertEquals("7501234000079", lectura.tomar(escribir("01234000079", 3020, 10)));
    }

    @Test
    void unNombreAMediasNoEchaAPerderElEscaneo() {
        String codigo = "7501234000116";
        assertEquals(codigo, LecturaSuelta.sinLoAnterior("oaxaca" + codigo, codigo));
        assertEquals(codigo, LecturaSuelta.sinLoAnterior(codigo, codigo));
        assertEquals("oaxaca", LecturaSuelta.sinLoAnterior("oaxaca", null), "lo que teclea una persona queda igual");
        assertEquals("panela", LecturaSuelta.sinLoAnterior("panela", "panela"), "escribir rápido un nombre no es un código");
    }
}
