package com.cremerias.puntoventa.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MermaGramosTest {

    @Test
    void deCadaKiloSePierdenVeinteGramos() {
        igual("2", MermaGramos.aPorcentaje(n("20"), n("1000")));
        igual("20", MermaGramos.aGramos(n("2"), n("1000")));
    }

    /** Lo escrito en gramos se vuelve a ver igual, aunque la parte que se guarda se redondee. */
    @Test
    void losGramosEscritosSeVuelvenAVerIguales() {
        for (int contenido : new int[]{100, 350, 400, 900, 1000, 5000, 20000}) {
            for (int g = 1; g < 100; g++) {
                BigDecimal guardada = MermaGramos.aPorcentaje(BigDecimal.valueOf(g), BigDecimal.valueOf(contenido));
                igual(String.valueOf(g), MermaGramos.aGramos(guardada, BigDecimal.valueOf(contenido)));
            }
        }
    }

    @Test
    void sinPesoOSinMermaEsCero() {
        igual("0", MermaGramos.aPorcentaje(n("20"), null));
        igual("0", MermaGramos.aPorcentaje(null, n("1000")));
        igual("0", MermaGramos.aGramos(BigDecimal.ZERO, n("1000")));
    }

    private static BigDecimal n(String v) {
        return new BigDecimal(v);
    }

    private static void igual(String esperado, BigDecimal real) {
        assertEquals(0, n(esperado).compareTo(real), () -> esperado + " ≠ " + real);
    }
}
