package com.cremerias.puntoventa.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Maestro: con varios tamaños de caja se cobra la oferta más favorable, no siempre la caja más grande. */
class MejorCombinacionCajaTest {

    private static PrecioCaja.Caja caja(int trae, long precio) {
        return new PrecioCaja.Caja("c" + trae, "Caja " + trae, BigDecimal.valueOf(trae), Map.of("L", precio));
    }

    private static PrecioCaja.Resultado sueltas(int n, long pieza, List<PrecioCaja.Caja> cajas) {
        return PrecioCaja.aplicar(BigDecimal.ONE, Map.of("L", pieza), cajas,
                List.of(new Tarifa.Parte("L", BigDecimal.valueOf(n), n * pieza)), n * pieza);
    }

    @Test
    void veintePiezasSonDosCajasDeDiez() {
        PrecioCaja.Resultado r = sueltas(20, 1200, List.of(caja(10, 10000), caja(12, 11500)));
        assertEquals(20000, r.importe());
        assertEquals("20 pzas a precio de Caja 10", r.detalle());
        assertEquals("12 pzas a precio de Caja 12 + 10 pzas a precio de Caja 10",
                sueltas(22, 1200, List.of(caja(10, 10000), caja(12, 11500))).detalle());
    }

    @Test
    void sueltasYPaquetesTambienJuntanLaCombinacionMasBarata() {
        List<PrecioCaja.Caja> cajas = List.of(caja(10, 10000), caja(12, 11500));
        PrecioCaja.Renglon sueltas = new PrecioCaja.Renglon(BigDecimal.ONE, Map.of("L", 1200L), cajas,
                List.of(new Tarifa.Parte("L", BigDecimal.TEN, 12000)), 12000);
        PrecioCaja.Renglon paquetes = new PrecioCaja.Renglon(new BigDecimal("5"), Map.of("L", 5900L), cajas,
                List.of(new Tarifa.Parte("L", BigDecimal.TEN, 11800)), 11800);
        // Entre las diez sueltas y los dos paquetes de 5: dos cajas de 10.
        PrecioCaja.Junto j = PrecioCaja.juntar(List.of(sueltas, paquetes));
        assertEquals(20000, j.importes().stream().mapToLong(Long::longValue).sum());
        assertEquals("Juntando los renglones: 20 pzas a precio de Caja 10", j.detalle());
    }

    @Test
    void alAzarSiempreEsElMejorPrecioPosible() {
        Random azar = new Random(28);
        int[] tamanos = {4, 5, 6, 8, 10, 12, 15, 24};
        for (int v = 0; v < 3000; v++) {
            long pieza = 100 * (5 + azar.nextInt(30));
            List<PrecioCaja.Caja> cajas = new ArrayList<>();
            for (int k = 0; k < 1 + azar.nextInt(3); k++) {
                int trae = tamanos[azar.nextInt(tamanos.length)];
                if (cajas.stream().noneMatch(c -> c.factor().intValue() == trae)) {
                    cajas.add(caja(trae, trae * pieza * (75 + azar.nextInt(30)) / 100));
                }
            }
            int n = 1 + azar.nextInt(90);
            long[] mejor = new long[n + 1];
            for (int i = 1; i <= n; i++) {
                mejor[i] = mejor[i - 1] + pieza;
                for (PrecioCaja.Caja c : cajas) {
                    int trae = c.factor().intValue();
                    if (trae <= i) {
                        mejor[i] = Math.min(mejor[i], mejor[i - trae] + c.precioPorLote().get("L"));
                    }
                }
            }
            assertEquals(mejor[n], sueltas(n, pieza, cajas).importe(), () -> n + " piezas a " + pieza + " con " + cajas);
        }
    }

    @Test
    void muchasPiezasYCajasRarasNoLoHacenLento() {
        List<PrecioCaja.Caja> cajas = Arrays.stream(new int[]{97, 101, 103, 107, 12, 10}).mapToObj(t -> caja(t, t * 1000L - t)).toList();
        assertTimeout(Duration.ofSeconds(2), () -> sueltas(50_000, 1200, cajas));
    }
}
