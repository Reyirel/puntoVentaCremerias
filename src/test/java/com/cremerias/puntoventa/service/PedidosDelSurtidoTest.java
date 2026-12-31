package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.service.admin.SurtidoService;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Un surtido de muchos pedidos no imprime todos sus folios: dice cuántos son. */
class PedidosDelSurtidoTest {

    private static String pedidos(String folios) {
        return new SurtidoService.Resumen("1", "SUR-1", Instant.EPOCH, "Centro", SurtidoService.FormaPago.CREDITO, 0, 0, 1,
                "Ana", folios, "c", 0).pedidos();
    }

    @Test
    void conUnoSaleSuFolioYConVariosCuantosSon() {
        assertNull(pedidos(null));
        assertEquals("ORD-1", pedidos("ORD-1"));
        assertEquals("3 pedidos", pedidos("ORD-1, ORD-2, ORD-3"));
    }
}
