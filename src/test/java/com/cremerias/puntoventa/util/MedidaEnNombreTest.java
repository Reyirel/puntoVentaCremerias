package com.cremerias.puntoventa.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Lo que el nombre ya dice que trae no se vuelve a capturar. */
class MedidaEnNombreTest {

    @Test
    void tomaElPesoDelNombre() {
        assertEquals("900", gramos("Yogurt griego natural 900 g"));
        assertEquals("250", gramos("Café de olla 250g"));
        assertEquals("400", gramos("Barra de 400 gr"));
        assertEquals("1000", gramos("Bola 1 kg"));
        assertEquals("1250", gramos("Queso 1.250 KG"));
        assertEquals("1500", gramos("Crema 1,5 kilos"));
        assertEquals("1000", gramos("Mantequilla 1,000 g"));
        assertEquals("25000", gramos("Azúcar costal 25 Kg."));
    }

    @Test
    void siNoEsClaroNoAdivina() {
        assertEquals("nada", gramos("Leche entera 1 L"));
        assertEquals("nada", gramos("Queso Oaxaca"));
        assertEquals("nada", gramos("Crema 1/2 kg"));
        assertEquals("nada", gramos("Paquete 80 g y 90 g"));
        assertEquals("nada", gramos("Pan 7 granos"));
        assertEquals("nada", gramos("Refresco 600 ml"));
        assertEquals("nada", gramos("Jamón 0 g"));
        assertEquals("nada", gramos(null));
        for (String varias : java.util.List.of("Yogurt 6 x 125 g", "Yogurt 6x125 g", "Jamón 250 g x 2", "Paquete 4 de 100 g",
                "Salchicha paquete 8 pzas de 50 g")) {
            assertEquals("nada", gramos(varias), varias);
        }
    }

    @Test
    void tomaLasPiezasDelNombre() {
        assertEquals("12", piezas("Caja 12 pzas"));
        assertEquals("6", piezas("Paquete de 6 piezas"));
        assertEquals("30", piezas("Cono 30pz"));
        assertEquals("nada", piezas("Caja 10 paquetes"));
        assertEquals("nada", piezas("Paquete 2"));
        assertEquals("nada", piezas("Caja"));
    }

    private static String gramos(String nombre) {
        return MedidaEnNombre.gramos(nombre).map(java.math.BigDecimal::toPlainString).orElse("nada");
    }

    private static String piezas(String nombre) {
        return MedidaEnNombre.piezas(nombre).map(java.math.BigDecimal::toPlainString).orElse("nada");
    }
}
