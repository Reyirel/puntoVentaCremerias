package com.cremerias.puntoventa.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrecioCajaTest {

    private static final BigDecimal UNO = BigDecimal.ONE;
    private static final PrecioCaja.Caja CAJA_12 = new PrecioCaja.Caja("cj", "Caja 12", new BigDecimal("12"), Map.of("L", 30000L));

    private static PrecioCaja.Resultado piezas(int n, List<PrecioCaja.Caja> cajas) {
        List<Tarifa.Parte> partes = List.of(new Tarifa.Parte("L", BigDecimal.valueOf(n), n * 2800L));
        return PrecioCaja.aplicar(UNO, Map.of("L", 2800L), cajas, partes, n * 2800L);
    }

    @Test
    void doceSueltasSeCobranComoUnaCaja() {
        PrecioCaja.Resultado r = piezas(12, List.of(CAJA_12));
        assertEquals(30000, r.importe());
        assertTrue(r.aplico());
        assertEquals("12 pzas a precio de Caja 12", r.detalle());
    }

    @Test
    void loQueSobraDeLaCajaVaAPrecioDePieza() {
        assertEquals(30000 + 2 * 2800, piezas(14, List.of(CAJA_12)).importe());
        assertEquals(2 * 30000 + 2800, piezas(25, List.of(CAJA_12)).importe());
    }

    @Test
    void sinJuntarUnaCajaNoCambiaNada() {
        PrecioCaja.Resultado r = piezas(11, List.of(CAJA_12));
        assertEquals(11 * 2800, r.importe());
        assertFalse(r.aplico());
    }

    @Test
    void siLaCajaNoSaleMasBarataSeCobraPorPieza() {
        PrecioCaja.Caja cara = new PrecioCaja.Caja("cj", "Caja 12", new BigDecimal("12"), Map.of("L", 36000L));
        PrecioCaja.Resultado r = piezas(12, List.of(cara));
        assertEquals(12 * 2800, r.importe());
        assertFalse(r.aplico());
    }

    @Test
    void primeroLaCajaMasGrandeYLuegoLaChica() {
        PrecioCaja.Caja seis = new PrecioCaja.Caja("p6", "Paquete 6", new BigDecimal("6"), Map.of("L", 15600L));
        // 19 = 1 caja de 12 + 1 paquete de 6 + 1 pieza.
        PrecioCaja.Resultado r = piezas(19, List.of(seis, CAJA_12));
        assertEquals(30000 + 15600 + 2800, r.importe());
        assertEquals("12 pzas a precio de Caja 12 + 6 pzas a precio de Paquete 6", r.detalle());
    }

    @Test
    void cadaLoteSeCobraConSuPrecioDeCaja() {
        // 5 piezas del lote viejo y 9 del nuevo: la caja toma 5 del viejo y 7 del nuevo; sobran 2 del nuevo.
        PrecioCaja.Caja caja = new PrecioCaja.Caja("cj", "Caja 12", new BigDecimal("12"), Map.of("A", 24000L, "B", 30000L));
        List<Tarifa.Parte> partes = List.of(new Tarifa.Parte("A", new BigDecimal("5"), 5 * 2200L),
                new Tarifa.Parte("B", new BigDecimal("9"), 9 * 2800L));
        long lista = 5 * 2200L + 9 * 2800L;
        PrecioCaja.Resultado r = PrecioCaja.aplicar(UNO, Map.of("A", 2200L, "B", 2800L), List.of(caja), partes, lista);
        assertEquals(5 * 2000 + 7 * 2500 + 2 * 2800, r.importe());
    }

    @Test
    void siLaCajaNoTienePrecioEnUnLoteNoSeAplica() {
        PrecioCaja.Caja caja = new PrecioCaja.Caja("cj", "Caja 12", new BigDecimal("12"), Map.of("B", 30000L));
        List<Tarifa.Parte> partes = List.of(new Tarifa.Parte("A", new BigDecimal("12"), 12 * 2800L));
        assertFalse(PrecioCaja.aplicar(UNO, Map.of("A", 2800L), List.of(caja), partes, 12 * 2800L).aplico());
    }

    @Test
    void enElCarritoDocePiezasSueltasSeCobranAPrecioDeCaja() {
        Tarifa.Tramo lote = new Tarifa.Tramo("L", new BigDecimal("100"), 2800);
        Producto pieza = new Producto("pz", "leche", null, null, null, "Leche", null, Unidad.PZA, Unidad.PZA, UNO, 2800,
                new BigDecimal("100"), BigDecimal.ZERO, List.of(lote), lote).conCajas(List.of(CAJA_12));
        Carrito carrito = new Carrito();
        LineaVenta linea = carrito.agregar(pieza, new BigDecimal("11"));
        assertEquals(11 * 2800, carrito.total());
        assertEquals(null, linea.getPrecioCaja());
        carrito.agregar(pieza, UNO); // la pieza 12 junta la caja
        assertEquals(30000, carrito.total());
        assertEquals("12 pzas a precio de Caja 12", linea.getPrecioCaja());
        assertEquals(12 * 2800, linea.getImporteLista()); // se ve cuánto se ahorró
    }

    @Test
    void elMayoreoYElPrecioDeCajaNoSeJuntanSeCobraElMasBarato() {
        PrecioCaja.Resultado caja = new PrecioCaja.Resultado(32000, "12 pzas a precio de Caja 12");
        Escala diez = new Escala("e", "E-1", "p", null, null, Escala.Nivel.MAYOREO, new BigDecimal("6"),
                Escala.Tipo.DESCUENTO_PCT, new BigDecimal("10"), null, null, null, true);
        // Lista $336: el 10 % deja $302.40, más barato que la caja ($320); no $288 (10 % sobre la caja).
        Escalas.Aplicacion a = Escalas.conCajas(33600, caja, new BigDecimal("12"), diez);
        assertEquals(30240, a.importe());
        assertEquals(Escala.Nivel.MAYOREO, a.nivel());
        assertEquals(33600, a.importeLista());

        Escala tres = new Escala("e", "E-1", "p", null, null, Escala.Nivel.MAYOREO, new BigDecimal("6"),
                Escala.Tipo.DESCUENTO_PCT, new BigDecimal("3"), null, null, null, true);
        // El 3 % deja $325.92: gana la caja ($320) y la línea queda con precio de caja, sin escala.
        Escalas.Aplicacion b = Escalas.conCajas(33600, caja, new BigDecimal("12"), tres);
        assertEquals(32000, b.importe());
        assertEquals(Escala.Nivel.MENUDEO, b.nivel());
    }
}
