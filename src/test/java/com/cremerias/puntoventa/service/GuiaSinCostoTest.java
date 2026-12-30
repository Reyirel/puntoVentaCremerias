package com.cremerias.puntoventa.service;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.util.Dinero;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** La hoja que viaja con la mercancía la lee la tienda: dice lo que se le cobra, nunca lo que costó comprarla. */
class GuiaSinCostoTest extends EscenarioBase {

    @Test
    void laHojaDelSurtidoNoDiceElCosto() {
        ProductoCatalogo leche = catalogoAdmin("Leche entera 1 L");
        var precios = leche.presentaciones().stream().filter(Presentacion::activo)
                .collect(Collectors.toMap(Presentacion::id, p -> 987_600L));
        var detalle = admin.surtidos().registrar(matriz, SurtidoService.FormaPago.CREDITO,
                List.of(new SurtidoService.Linea(leche, new BigDecimal("3"), precios, 7_654_300L, "Acuerdo")), null, administrador, null);
        long costo = detalle.resumen().costoCentavos();
        long cobro = detalle.resumen().internoCentavos();
        assertNotEquals(costo, cobro);
        String hoja = TicketTexto.surtido(detalle);
        assertTrue(hoja.contains(Dinero.formatear(cobro)), hoja);
        assertFalse(hoja.contains(Dinero.formatear(costo)), hoja);
        assertFalse(hoja.toUpperCase().contains("COSTO"), hoja);
    }
}
