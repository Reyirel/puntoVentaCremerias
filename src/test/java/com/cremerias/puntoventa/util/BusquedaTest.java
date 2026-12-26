package com.cremerias.puntoventa.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BusquedaTest {

    private static boolean en(String escrito, String... campos) {
        return Busqueda.de(escrito).en(campos);
    }

    @Test
    void lasPalabrasValenEnCualquierOrdenYSinAcentos() {
        assertTrue(en("oaxaca queso", "Queso Oaxaca a granel"));
        assertTrue(en("JAMON", "Jamón de pavo"));
        assertTrue(en("  dulce   leche ", "Dulce de leche"));
        assertTrue(en("queso de", "Queso panela"), "a medio escribir «queso de bola»");
        assertFalse(en("queso crema", "Queso panela"));
    }

    @Test
    void cadaPalabraPuedeEstarEnUnDatoDistinto() {
        assertTrue(en("centro renta", "Renta de enero", null, "Sucursal Centro"));
        assertFalse(en("centro luz", "Renta de enero", "Sucursal Centro"));
    }

    @Test
    void losNumerosYLasLetrasSueltasSoloAlEmpezarUnaPalabra() {
        assertTrue(en("leche 1 l", "Leche entera 1 L"));
        assertTrue(en("leche 1l", "Leche entera 1 L"));
        assertTrue(en("crema 500 g", "Crema 500g"));
        assertFalse(en("leche 5", "Leche 1.75 L"), "75 no empieza con 5");
        assertFalse(en("queso l", "Queso Oaxaca a granel"), "la l de «granel» no cuenta");
    }

    @Test
    void loEscritoTalCualSiempreResponde() {
        assertTrue(en("123", "V-000123"));
        assertTrue(en("la", "Lala"));
        assertTrue(en("", "lo que sea"));
        assertTrue(en("x-9", null, "AX-90"));
        assertFalse(en("queso", (String) null));
    }
}
