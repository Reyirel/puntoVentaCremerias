package com.cremerias.puntoventa.util;

import com.cremerias.puntoventa.model.Unidad;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CantidadesTest {

    @Test
    void loDeGranelSeMuestraEnKilosDesdeUnKilo() {
        assertEquals("250 g", Cantidades.formatear(Unidad.KG, new BigDecimal("0.250")));
        assertEquals("1 kg", Cantidades.formatear(Unidad.KG, new BigDecimal("1.000")));
        assertEquals("1.25 kg", Cantidades.formatear(Unidad.KG, new BigDecimal("1.250")));
        assertEquals("20 kg", Cantidades.formatear(Unidad.KG, new BigDecimal("20")));
        assertEquals("-2.5 kg", Cantidades.formatear(Unidad.KG, new BigDecimal("-2.5")));
        assertEquals("12 pzas", Cantidades.formatear(Unidad.PZA, new BigDecimal("12")));
        assertEquals("1 pza", Cantidades.formatear(Unidad.PZA, BigDecimal.ONE));
    }

    @Test
    void laCapturaSigueEnGramos() {
        assertEquals("1250", Cantidades.aCaptura(Unidad.KG, new BigDecimal("1.250")));
        assertEquals("g", Cantidades.unidadCaptura(Unidad.KG));
    }

    @Test
    void alEscribirGramosSeVeCuantosKilosSon() {
        assertEquals("g = 5 kg", Cantidades.unidadCaptura(Unidad.KG, "5000"));
        assertEquals("g = 1.25 kg", Cantidades.unidadCaptura(Unidad.KG, "1250"));
        assertEquals("g", Cantidades.unidadCaptura(Unidad.KG, "250")); // menos de un kilo no hace falta
        assertEquals("g", Cantidades.unidadCaptura(Unidad.KG, ""));
        assertEquals("g", Cantidades.unidadCaptura(Unidad.KG, null));
        assertEquals("pzas", Cantidades.unidadCaptura(Unidad.PZA, "5000"));
        assertEquals("pzas", Cantidades.unidadCaptura(null, "12")); // todavía no se elige el producto
    }

    @Test
    void conPuntoSonKilos() {
        assertEquals(new BigDecimal("1.500"), Cantidades.desdeCaptura(Unidad.KG, "1.5").orElseThrow());
        assertEquals(new BigDecimal("0.250"), Cantidades.desdeCaptura(Unidad.KG, ".25").orElseThrow());
        assertEquals(new BigDecimal("1.500"), Cantidades.desdeCaptura(Unidad.KG, "1500").orElseThrow());
        assertEquals("kg", Cantidades.unidadCaptura(Unidad.KG, "1.5"));
        assertEquals("kg = 250 g", Cantidades.unidadCaptura(Unidad.KG, "0.25"));
        assertEquals("kg", Cantidades.unidadCaptura(Unidad.KG, "."));
    }

    @Test
    void losMinimosSeEscribenEnKilos() {
        for (String[] x : new String[][]{{"13", "13"}, {"0.25", "0.25"}, {"1.5", "1.5"}, {"0.001", "0.001"}, {"0", "0"}, {"100", "100"}, {"5.", "5"}}) {
            BigDecimal kilos = Cantidades.desdeCapturaKilos(Unidad.KG, x[0]).orElseThrow();
            assertEquals(0, new BigDecimal(x[1]).compareTo(kilos), x[0]);
            assertEquals(x[1], Cantidades.aCapturaKilos(Unidad.KG, kilos));
        }
        assertEquals("12", Cantidades.aCapturaKilos(Unidad.PZA, new BigDecimal("12.000")));
        assertEquals(0, new BigDecimal("12").compareTo(Cantidades.desdeCapturaKilos(Unidad.PZA, "12").orElseThrow()));
        for (String vacio : new String[]{"", ".", null}) {
            assertTrue(Cantidades.desdeCapturaKilos(Unidad.KG, vacio).isEmpty());
        }
        assertTrue(Cantidades.parecenGramos(Unidad.KG, "13000"));
        assertTrue(Cantidades.parecenGramos(Unidad.KG, "250"));
        for (String claro : new String[]{"", "13", "99", "150.0"}) {
            assertFalse(Cantidades.parecenGramos(Unidad.KG, claro), claro);
        }
        assertFalse(Cantidades.parecenGramos(Unidad.PZA, "500"));
    }

    @Test
    void loMuyChicoPareceKilos() {
        for (String duda : new String[]{"5", "20", "100"}) {
            assertTrue(Cantidades.parecenKilos(Unidad.KG, duda), duda);
        }
        for (String claro : new String[]{"", "0", "250", "5000", "1.5", "0.05"}) {
            assertFalse(Cantidades.parecenKilos(Unidad.KG, claro), claro);
        }
        assertFalse(Cantidades.parecenKilos(Unidad.PZA, "5"));
    }
}
