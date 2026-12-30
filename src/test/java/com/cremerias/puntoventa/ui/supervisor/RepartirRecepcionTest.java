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
    void elPesoDeTodoJuntoSeReparteSolo() {
        List<BigDecimal> enviadas = n("6.385", "1.115");
        assertEquals(n("6.385", "1.115"), RecepcionVista.repartirTotal(enviadas, enviadas.get(0), new BigDecimal("7.5")));
        assertEquals(n("6.385", "0.615"), RecepcionVista.repartirTotal(enviadas, enviadas.get(1), new BigDecimal("7")));
        assertEquals(List.of(), RecepcionVista.repartirTotal(enviadas, enviadas.get(0), new BigDecimal("6.385")));
        assertEquals(List.of(), RecepcionVista.repartirTotal(enviadas, enviadas.get(0), new BigDecimal("8")));
        assertEquals(List.of(), RecepcionVista.repartirTotal(n("5"), new BigDecimal("5"), new BigDecimal("7")));
    }

    @Test
    void loQueLlegoDeMasSeVe() {
        assertEquals(n("5", "13"), RecepcionVista.repartir(n("5", "10"), n("5", "10"), new BigDecimal("3")));
        assertEquals(n("12"), RecepcionVista.repartir(n("5"), n("0"), new BigDecimal("12")));
    }

    @Test
    void losGramosSePasanAKilosSoloCuandoNoHayDuda() {
        var kg = com.cremerias.puntoventa.model.Unidad.KG;
        assertEquals(new BigDecimal("8.000"), RecepcionVista.enKilos(kg, "8000", new BigDecimal("8")).orElseThrow());
        assertEquals(new BigDecimal("0.250"), RecepcionVista.enKilos(kg, "250", new BigDecimal("0.5")).orElseThrow());
        assertEquals(java.util.Optional.empty(), RecepcionVista.enKilos(kg, "110", new BigDecimal("100")));
        assertEquals(java.util.Optional.empty(), RecepcionVista.enKilos(kg, "8.5", new BigDecimal("8")));
        assertEquals(java.util.Optional.empty(), RecepcionVista.enKilos(com.cremerias.puntoventa.model.Unidad.PZA, "800", BigDecimal.ONE));
    }
}
