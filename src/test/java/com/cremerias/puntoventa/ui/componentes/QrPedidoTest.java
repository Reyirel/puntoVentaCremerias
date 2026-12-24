package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.LecturaCodigo;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QrPedidoTest {

    private static ProductoCatalogo producto(String id, String nombre, String clave, Unidad unidad, Presentacion... pres) {
        return new ProductoCatalogo(id, nombre, null, null, null, clave, null, unidad, false,
                Disponibilidad.values()[0], null, true, List.of(pres), null, BigDecimal.ZERO, null);
    }

    private static Presentacion pres(String id, String producto, String nombre, boolean granel, String factor, String codigo) {
        return new Presentacion(id, producto, nombre, granel, new BigDecimal(factor), codigo, true, true);
    }

    private final ProductoCatalogo crema = producto("crema", "Crema 1 L", null, Unidad.PZA,
            pres("crema-pza", "crema", "Pieza", false, "1", "7501000000011"));
    private final ProductoCatalogo yogurt = producto("yogurt", "Yogurt", null, Unidad.PZA,
            pres("yogurt-caja", "yogurt", "Caja 12", false, "12", "17501000000025"));
    private final ProductoCatalogo queso = producto("queso", "Queso Oaxaca", "OAX", Unidad.KG,
            pres("queso-granel", "queso", "A granel", true, "1", null));
    private final ProductoCatalogo sinCodigo = producto("sin", "Sin código", null, Unidad.PZA,
            pres("sin-pza", "sin", "Pieza", false, "1", null));
    private final List<ProductoCatalogo> catalogo = List.of(crema, yogurt, queso, sinCodigo);

    @Test
    void elQrLlevaCadaProductoConSuCantidadYLaCajaLoVuelveALeer() {
        List<String> faltan = new ArrayList<>();
        String texto = DialogoQrPedido.texto("Surtido S-1 · Ruta Norte", List.of(
                new SurtidoService.Linea(crema, new BigDecimal("3"), Map.of()),
                new SurtidoService.Linea(yogurt, new BigDecimal("24"), Map.of()),
                new SurtidoService.Linea(queso, new BigDecimal("2.500"), Map.of()),
                new SurtidoService.Linea(sinCodigo, new BigDecimal("1"), Map.of())), faltan);
        String[] r = texto.split("\r\n");
        assertEquals(List.of("#Surtido S-1 · Ruta Norte", "3*7501000000011", "2*17501000000025", "2.5*OAX"), List.of(r));
        assertEquals(List.of("Sin código"), faltan);

        // Cada renglón lo entiende el escáner de Nuevo surtido con la misma cantidad.
        assertEquals(0, new BigDecimal("3").compareTo(LecturaCodigo.interpretar(r[1], catalogo).orElseThrow().cantidadBase()));
        assertEquals(0, new BigDecimal("24").compareTo(LecturaCodigo.interpretar(r[2], catalogo).orElseThrow().cantidadBase()));
        assertTrue(LecturaCodigo.interpretar(r[3], catalogo).orElseThrow().pidePeso());
    }
}
