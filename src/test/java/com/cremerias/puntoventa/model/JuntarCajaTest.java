package com.cremerias.puntoventa.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sueltas y paquetes que juntos completan una caja. */
class JuntarCajaTest {

    private static final PrecioCaja.Caja PAQ_5 = new PrecioCaja.Caja("p5", "Paquete 5", new BigDecimal("5"), Map.of("A", 5800L, "B", 6300L));
    private static final PrecioCaja.Caja CAJA_10 = new PrecioCaja.Caja("c10", "Caja 10", BigDecimal.TEN, Map.of("A", 10000L, "B", 11000L));
    private static final PrecioCaja.Caja CAJA_12 = new PrecioCaja.Caja("c12", "Caja 12", new BigDecimal("12"), Map.of("A", 11500L, "B", 12700L));

    /** 7 piezas del lote viejo (A) y las demás del nuevo (B), que es más caro. */
    private static Producto articulo(String id, String factor, long a, long b, String enA, List<PrecioCaja.Caja> cajas, Escala... escalas) {
        Tarifa.Tramo viejo = new Tarifa.Tramo("A", new BigDecimal(enA), a);
        Tarifa.Tramo nuevo = new Tarifa.Tramo("B", new BigDecimal("1000"), b);
        return new Producto(id, "prod", null, null, null, "Yogurt · " + id, null, Unidad.PZA, Unidad.PZA, new BigDecimal(factor),
                a, new BigDecimal("1000"), BigDecimal.ZERO, List.of(viejo, nuevo), nuevo, List.of(escalas), BigDecimal.ZERO, cajas);
    }

    private static Carrito carrito(String enA, int sueltas, int paquetes, int cajas, Escala... escalas) {
        Carrito c = new Carrito();
        if (sueltas > 0) {
            c.agregar(articulo("pz", "1", 1200, 1300, enA, List.of(PAQ_5, CAJA_10, CAJA_12), escalas), BigDecimal.valueOf(sueltas));
        }
        if (paquetes > 0) {
            c.agregar(articulo("p5", "5", 5800, 6300, enA, List.of(CAJA_10, CAJA_12), escalas), BigDecimal.valueOf(paquetes));
        }
        if (cajas > 0) {
            c.agregar(articulo("c10", "10", 10000, 11000, enA, List.of(CAJA_12), escalas), BigDecimal.valueOf(cajas));
        }
        return c;
    }

    @Test
    void cincoSueltasYUnPaqueteDeCincoSonUnaCajaDeDiez() {
        Carrito c = carrito("100", 5, 1, 0);
        assertEquals(10000, c.total());
        assertEquals("Juntando los renglones: 10 pzas a precio de Caja 10", c.lineas().getFirst().getPrecioCaja());
        assertEquals(c.lineas().getFirst().getPrecioCaja(), c.lineas().getLast().getPrecioCaja());
    }

    @Test
    void sinCompletarLaCajaNoCambiaNada() {
        Carrito c = carrito("100", 3, 1, 0);
        assertEquals(3 * 1200 + 5800, c.total());
        assertNull(c.lineas().getFirst().getPrecioCaja());
    }

    @Test
    void alQuitarElPaqueteLasSueltasVuelvenASuPrecio() {
        Carrito c = carrito("100", 4, 2, 0);
        assertEquals(11500 + 2 * 1200, c.total()); // caja de 12 y 2 sueltas: más barato que caja de 10 y 4 sueltas
        c.quitar(c.lineas().getLast());
        assertEquals(4 * 1200, c.total());
        assertNull(c.lineas().getFirst().getPrecioCaja());
    }

    @Test
    void siElMayoreoSaleMasBaratoSeQuedaElMayoreo() {
        Escala mitad = new Escala("e", "E-1", "prod", null, null, Escala.Nivel.MAYOREO, new BigDecimal("6"),
                Escala.Tipo.DESCUENTO_PCT, new BigDecimal("50"), null, java.time.LocalDate.now(), null, true);
        Carrito c = carrito("100", 5, 1, 0, mitad);
        assertEquals(3000 + 2900, c.total());
        assertEquals(Escala.Nivel.MAYOREO, c.lineas().getFirst().getNivel());
    }

    @Test
    void cadaPiezaSeCobraConElPrecioDeCajaDeSuEntrada() {
        // 7 del lote viejo y 3 del nuevo: 7 × $10.00 + 3 × $11.00.
        assertEquals(7000 + 3300, carrito("7", 5, 1, 0).total());
    }

    @Test
    void nuncaSaleMasCaroQuePorSeparadoYNingunRenglonSube() {
        Random azar = new Random(7);
        int aplico = 0;
        for (int n = 0; n < 5000; n++) {
            int s = azar.nextInt(40), p = azar.nextInt(8), k = azar.nextInt(3);
            // Todo del mismo lote: así cada renglón por su lado cuesta lo mismo que dentro de la venta.
            Carrito junto = carrito("1000", s, p, k);
            List<Long> solos = new ArrayList<>();
            if (s > 0) solos.add(carrito("1000", s, 0, 0).total());
            if (p > 0) solos.add(carrito("1000", 0, p, 0).total());
            if (k > 0) solos.add(carrito("1000", 0, 0, k).total());
            long suma = 0;
            for (int i = 0; i < solos.size(); i++) {
                assertTrue(junto.lineas().get(i).getImporte() <= solos.get(i), s + "+" + p + "+" + k);
                assertTrue(junto.lineas().get(i).getImporte() >= 0);
                suma += junto.lineas().get(i).getImporte();
            }
            assertEquals(junto.total(), suma);
            aplico += junto.total() < solos.stream().mapToLong(Long::longValue).sum() ? 1 : 0;
        }
        assertTrue(aplico > 500, "se probó de verdad: " + aplico);
    }
}
