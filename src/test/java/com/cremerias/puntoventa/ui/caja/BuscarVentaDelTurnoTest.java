package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.model.VentaResumen;
import com.cremerias.puntoventa.util.Busqueda;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sin ticket, la venta se encuentra por lo que el cliente sí recuerda. */
class BuscarVentaDelTurnoTest {

    private static final VentaResumen VENTA = new VentaResumen("v1", "CENTRO-1DA4-002386",
            LocalDateTime.of(2026, 12, 30, 11, 54).atZone(ZoneId.systemDefault()).toInstant(), new BigDecimal("3"),
            125_075, "Efectivo", false, "Leche entera 1 L, Queso Oaxaca, Jamón de pierna");

    @Test
    void seEncuentraPorProductoTotalHoraYFolio() {
        for (String t : new String[]{"jamon", "oaxaca leche", "1250.75", "1,250.75", "$1,250", "11:54", "2386", "efectivo", ""}) {
            assertTrue(DialogoVentasTurno.responde(VENTA, Busqueda.de(t)), t);
        }
    }

    @Test
    void loQueNoLlevaNoSale() {
        for (String t : new String[]{"bolillo", "90.75", "12:10", "tarjeta"}) {
            assertFalse(DialogoVentasTurno.responde(VENTA, Busqueda.de(t)), t);
        }
    }

    @Test
    void loQueSeBuscaSaleAlPrincipio() {
        assertEquals("Queso Oaxaca, Jamón de pierna, Leche entera 1 L",
                DialogoVentasTurno.primeroLoBuscado(VENTA.productos(), Busqueda.de("jamon oaxaca")));
        assertEquals(VENTA.productos(), DialogoVentasTurno.primeroLoBuscado(VENTA.productos(), Busqueda.de("11:54")));
        assertEquals(VENTA.productos(), DialogoVentasTurno.primeroLoBuscado(VENTA.productos(), Busqueda.de("")));
    }
}
