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
        assertEquals(n("6.385", "1.615"), RecepcionVista.repartirTotal(enviadas, enviadas.get(0), new BigDecimal("8")), "sobra medio kilo, no más");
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

    @Test
    void escribirElNombreLlevaAlProductoQueFaltaDeContar() {
        List<String> productos = List.of("Queso Oaxaca", "Queso panela", "Leche entera 1 L", "Queso Oaxaca", "Jamón de pavo");
        List<String> ids = List.of("o", "p", "l", "o", "j");
        List<Boolean> nada = List.of(true, true, true, true, true);
        assertEquals(List.of(2), RecepcionVista.porNombre(productos, ids, nada, "leche"));
        assertEquals(List.of(4), RecepcionVista.porNombre(productos, ids, nada, "JAMON"));
        assertEquals(List.of(0), RecepcionVista.porNombre(productos, ids, nada, "oaxaca"), "dos entradas del mismo producto");
        assertEquals(List.of(3), RecepcionVista.porNombre(productos, ids, List.of(false, true, true, true, true), "oaxaca"));
        assertEquals(List.of(0, 1, 3), RecepcionVista.porNombre(productos, ids, nada, "queso"));
        assertEquals(List.of(1), RecepcionVista.porNombre(productos, ids, List.of(false, true, true, false, true), "queso"));
        assertEquals(List.of(2), RecepcionVista.porNombre(productos, ids, List.of(true, true, false, true, true), "leche"), "para corregirlo");
        assertEquals(List.of(), RecepcionVista.porNombre(productos, ids, nada, "yogur"));
        assertEquals(List.of(0), RecepcionVista.porNombre(productos, ids, nada, "oxaca"), "mal escrito, como en la caja");
        assertEquals(List.of(), RecepcionVista.porNombre(productos, ids, nada, "7501055300075"));
    }

    @Test
    void lasPartesDeUnProductoSalenJuntas() {
        var lineas = java.util.stream.Stream.of("o", "p", "o", "l", "p").map(id -> new com.cremerias.puntoventa.service.admin
                .RecepcionSurtidoService.LineaEnviada("d", id, id, com.cremerias.puntoventa.model.Unidad.PZA, BigDecimal.ONE, null,
                BigDecimal.ZERO)).toList();
        assertEquals(List.of("o", "o", "p", "p", "l"), RecepcionVista.juntas(lineas).stream().map(x -> x.productoId()).toList());
        assertEquals(List.of("l", "o", "o", "p", "p"), RecepcionVista.porNombre(lineas).stream().map(x -> x.productoId()).toList(),
                "por nombre, como en el ticket");
    }
}
