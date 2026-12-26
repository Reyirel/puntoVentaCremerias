package com.cremerias.puntoventa.util;

import com.cremerias.puntoventa.model.Unidad;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
