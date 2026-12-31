package com.cremerias.puntoventa.ui.caja;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DialogoCantidadTest {

    @Test
    void unCodigoDelLectorNoEsUnaCantidad() {
        assertTrue(DialogoCantidad.pareceCodigo("7501234000314"));
        assertTrue(DialogoCantidad.pareceCodigo("750123400")); // el campo corta lo que no cabe
        assertTrue(DialogoCantidad.pareceCodigo("00012345"));
    }

    @Test
    void loQueSiSeVendeSigueIgual() {
        for (String s : new String[]{"0.250", "250", "1500", "12.5", "100000", "", "2"}) {
            assertFalse(DialogoCantidad.pareceCodigo(s), s);
        }
        assertFalse(DialogoCantidad.pareceCodigo(null));
    }

    @Test
    void sinPuntoYDeCienEnAdelanteSonGramos() {
        for (String s : new String[]{"100", "250", "1500", "49999"}) {
            assertTrue(DialogoCantidad.sonGramos(s), s);
        }
        for (String s : new String[]{"0.250", ".5", "2", "12", "60", "99", "100.5", "50000", "750123", "", null}) {
            assertFalse(DialogoCantidad.sonGramos(s), s);
        }
    }

    @Test
    void pedirPorDineroNuncaCobraDeMas() {
        for (long precio = 8000; precio <= 32000; precio += 37) {
            for (long pide : new long[]{1000, 2000, 5000, 10000, 20000}) {
                var queso = queso(precio);
                long cobra = DialogoCantidad.seCobra(queso, DialogoCantidad.pesoPorImporte(queso, pide));
                assertTrue(cobra <= pide && pide - cobra <= precio / 1000 + 1, precio + " " + pide + " " + cobra);
            }
        }
    }

    private static com.cremerias.puntoventa.model.Producto queso(long precio) {
        var kg = com.cremerias.puntoventa.model.Unidad.KG;
        var lote = new com.cremerias.puntoventa.model.Tarifa.Tramo("l", new java.math.BigDecimal("50"), precio);
        return new com.cremerias.puntoventa.model.Producto("q", "q", null, null, null, "Queso", null, kg, kg,
                java.math.BigDecimal.ONE, precio, new java.math.BigDecimal("50"), java.math.BigDecimal.ZERO,
                java.util.List.of(lote), lote, java.util.List.of(), java.math.BigDecimal.ZERO, java.util.List.of());
    }
}
