package com.cremerias.puntoventa.service.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.FacturaXml.Concepto;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProductoDeFacturaTest {

    private static final Presentacion PIEZA = pr("pieza", false, "1", "750100000001");
    private static final Presentacion CAJA = pr("caja", false, "12", "750100000012");
    private static final ProductoCatalogo LECHE = producto("leche", "Leche entera 1 L", Unidad.PZA, PIEZA, CAJA);
    private static final ProductoCatalogo QUESO = producto("queso", "Queso Oaxaca", Unidad.KG, pr("kilo", true, "1", null));
    private static final List<ProductoCatalogo> CATALOGO = List.of(LECHE, QUESO);

    @Test
    void elCodigoDeBarrasDiceElProductoYLaPresentacion() {
        var r = ProductoDeFactura.encontrar(concepto("750100000012", "LECHE ENT CJA", "XBX", "5", "1200"), CATALOGO).orElseThrow();
        assertEquals(LECHE, r.producto());
        assertEquals(CAJA, r.presentacion());
        assertEquals(new BigDecimal("5"), r.cantidad());
        assertEquals(24000L, r.costoCentavos());
    }

    @Test
    void elMismoNombreEnOtroOrdenEsElMismoProducto() {
        var r = ProductoDeFactura.encontrar(concepto(null, "OAXACA, QUESO", "KGM", "10.5", "1050"), CATALOGO).orElseThrow();
        assertEquals(QUESO, r.producto());
        assertNull(r.presentacion(), "solo se vende de una forma");
        assertEquals(10000L, r.costoCentavos());
    }

    @Test
    void siHayDudaNoSeAdivina() {
        assertTrue(ProductoDeFactura.encontrar(concepto("203", "QUESO OAXACA AHUMADO", "KGM", "1", "1"), CATALOGO).isEmpty());
        assertTrue(ProductoDeFactura.encontrar(concepto(null, "QUESO", "KGM", "1", "1"), CATALOGO).isEmpty());
        assertTrue(ProductoDeFactura.encontrar(concepto(null, null, null, null, null), CATALOGO).isEmpty());
    }

    @Test
    void laUnidadDeLaFacturaDiceSiSonPiezasOCajas() {
        assertEquals(PIEZA, ProductoDeFactura.de(concepto(null, "x", "H87", "24", "480"), LECHE).presentacion());
        assertEquals(CAJA, ProductoDeFactura.de(concepto(null, "x", "XBX", "2", "480"), LECHE).presentacion());
    }

    @Test
    void siLaUnidadNoCuadraLaCantidadSeEscribeAMano() {
        assertNull(ProductoDeFactura.de(concepto(null, "x", "XBX", "2", "480"), QUESO).cantidad(), "cajas de algo por kilo");
        var medias = ProductoDeFactura.de(concepto(null, "x", "H87", "2.5", "480"), LECHE);
        assertNull(medias.cantidad());
        assertNull(medias.costoCentavos());
    }

    @Test
    void unaCajaConElCodigoDeLaPiezaNoEntraComoPiezas() {
        var r = ProductoDeFactura.encontrar(concepto("750100000001", "x", "XBX", "5", "1200"), CATALOGO).orElseThrow();
        assertEquals(CAJA, r.presentacion());
        assertEquals(PIEZA, ProductoDeFactura.encontrar(concepto("750100000001", "x", "H87", "5", "100"), CATALOGO)
                .orElseThrow().presentacion());
    }

    @Test
    void laHuellaDependeDelProveedor() {
        Concepto c = concepto("A1", "Crema", "H87", "1", "1");
        assertNotEquals(ProductoDeFactura.huella("AAA", c), ProductoDeFactura.huella("BBB", c));
        assertEquals("aaa|a1", ProductoDeFactura.huella("AAA", c));
    }

    private static Concepto concepto(String codigo, String nombre, String unidad, String cantidad, String importe) {
        return new Concepto(codigo, nombre, unidad, cantidad == null ? null : new BigDecimal(cantidad),
                importe == null ? null : new BigDecimal(importe));
    }

    private static Presentacion pr(String id, boolean granel, String factor, String codigo) {
        return new Presentacion(id, "p", id, granel, new BigDecimal(factor), codigo, factor.equals("1"), true);
    }

    private static ProductoCatalogo producto(String id, String nombre, Unidad unidad, Presentacion... presentaciones) {
        return new ProductoCatalogo(id, nombre, null, "Lácteos", null, null, null, unidad, false,
                Disponibilidad.values()[0], null, true, List.of(presentaciones), null, null, null);
    }

    @Test
    void loQueSoloSeVendeEnPaqueteSeCuentaPorPaquetes() {
        Presentacion paquete = pr("paquete", false, "0.400", "750100000400");
        ProductoCatalogo panela = producto("panela", "Queso panela 400 g", Unidad.KG, paquete);
        for (var r : List.of(ProductoDeFactura.encontrar(concepto("750100000400", "PANELA", "H87", "10", "500"), List.of(panela)).orElseThrow(),
                ProductoDeFactura.de(concepto(null, "PANELA", "H87", "10", "500"), panela))) {
            assertEquals(paquete, r.presentacion(), "10 paquetes no son 10 kilos");
            assertEquals(new BigDecimal("10"), r.cantidad());
        }
        assertNull(ProductoDeFactura.de(concepto(null, "PANELA", "KGM", "4.5", "500"), panela).presentacion());
    }
}
