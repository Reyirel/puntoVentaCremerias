package com.cremerias.puntoventa.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que se lee en pantalla y en el Historial va como se dice: «1 producto», no «1 producto(s)». */
class EnPalabrasTest {

    @Test
    void conteosConSuPlural() {
        assertEquals("1 producto", EnPalabras.plural(1, "producto", "productos"));
        assertEquals("0 productos", EnPalabras.plural(0, "producto", "productos"));
        assertEquals("1,278 productos", EnPalabras.plural(1278, "producto", "productos"));
    }

    @Test
    void fechasSinNumerosDeMes() {
        String fecha = EnPalabras.fecha(LocalDate.of(2026, 12, 5));
        assertTrue(fecha.startsWith("5 dic") && fecha.endsWith("2026"), fecha);
        assertFalse(fecha.contains("12"), fecha);
        assertEquals("enero de 2027", EnPalabras.mes(2027, 1));
    }
}
