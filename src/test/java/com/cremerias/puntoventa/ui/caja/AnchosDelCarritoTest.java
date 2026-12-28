package com.cremerias.puntoventa.ui.caja;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnchosDelCarritoTest {

    @Test
    void enUnaPantallaAnchaCadaColumnaTieneSuMedidaNormal() {
        assertArrayEquals(new double[]{48, 120, 170, 130, 60}, CajaController.anchosDelCarrito(900));
    }

    @Test
    void enUnaPantallaAngostaElBotonDeMasYElNumeroSiguenCabiendo() {
        for (double ancho = 300; ancho < 900; ancho += 10) {
            double[] a = CajaController.anchosDelCarrito(ancho);
            assertTrue(a[0] >= 42 && a[2] >= 134, "a " + ancho + " de ancho: " + Arrays.toString(a));
        }
    }
}
