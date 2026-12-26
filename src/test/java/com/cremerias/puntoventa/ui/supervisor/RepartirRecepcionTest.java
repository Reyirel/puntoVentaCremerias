package com.cremerias.puntoventa.ui.supervisor;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RepartirRecepcionTest {

    private static List<BigDecimal> n(String... v) {
        return Stream.of(v).map(BigDecimal::new).toList();
    }

    @Test
    void unaCajaLlenaVariasEntradasDelMismoProducto() {
        assertEquals(n("5", "7"), RecepcionVista.repartir(n("5", "10"), n("0", "0"), new BigDecimal("12")));
        assertEquals(n("5", "10"), RecepcionVista.repartir(n("5", "10"), n("5", "7"), new BigDecimal("3")));
        assertEquals(n("1", "0"), RecepcionVista.repartir(n("5", "10"), n("0", "0"), BigDecimal.ONE));
    }

    @Test
    void loQueLlegoDeMasSeVe() {
        assertEquals(n("5", "13"), RecepcionVista.repartir(n("5", "10"), n("5", "10"), new BigDecimal("3")));
        assertEquals(n("12"), RecepcionVista.repartir(n("5"), n("0"), new BigDecimal("12")));
    }
}
