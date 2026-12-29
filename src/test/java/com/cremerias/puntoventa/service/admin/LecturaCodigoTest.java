package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que se suma al surtido (la carga del camión) con cada lectura del escáner. */
class LecturaCodigoTest {

    private static ProductoCatalogo producto(String id, String nombre, String clave, Unidad unidad, boolean activo,
                                             Presentacion... presentaciones) {
        return new ProductoCatalogo(id, nombre, null, null, null, clave, "INV-" + id, unidad, false,
                Disponibilidad.values()[0], null, activo, List.of(presentaciones), null, BigDecimal.ZERO, null);
    }

    private static Presentacion pres(String id, String producto, String nombre, boolean granel, String factor,
                                     String codigo, boolean principal) {
        return new Presentacion(id, producto, nombre, granel, new BigDecimal(factor), codigo, principal, true);
    }

    private final List<ProductoCatalogo> catalogo = List.of(
            producto("crema", "Crema 1 L", "CRE", Unidad.PZA, true,
                    pres("crema-pza", "crema", "Pieza", false, "1", "7501000000011", true),
                    pres("crema-caja", "crema", "Caja 12", false, "12", "17501000000018", false)),
            producto("queso", "Queso Oaxaca", "OAX", Unidad.KG, true,
                    pres("queso-granel", "queso", "A granel", true, "1", "2000000000001", true),
                    pres("queso-pieza", "queso", "Pieza 400 g", false, "0.400", "7501000000400", false)),
            producto("viejo", "Producto dado de baja", "VIE", Unidad.PZA, false,
                    pres("viejo-pza", "viejo", "Pieza", false, "1", "7509999999999", true)));

    @Test
    void elCodigoDeLaCajaSumaSusPiezas() {
        LecturaCodigo.Lectura l = LecturaCodigo.interpretar("17501000000018", catalogo).orElseThrow();
        assertEquals("crema", l.producto().id());
        assertEquals("Caja 12", l.presentacion().nombre());
        assertEquals(new BigDecimal("12"), l.cantidadBase());
    }

    @Test
    void elMultiplicadorSumaVariasDeUnaVez() {
        assertEquals(new BigDecimal("36"), LecturaCodigo.interpretar("3*17501000000018", catalogo).orElseThrow().cantidadBase());
        assertEquals(new BigDecimal("5"), LecturaCodigo.interpretar("5 * 7501000000011", catalogo).orElseThrow().cantidadBase());
        // Un lector con teclado en español escribe «(» donde el código dice «*».
        assertEquals(new BigDecimal("12"), LecturaCodigo.interpretar("12(7501000000011", catalogo).orElseThrow().cantidadBase());
    }

    @Test
    void siNoSalenPiezasCompletasNoSeAnotaNada() {
        assertTrue(LecturaCodigo.interpretar("1.5*7501000000011", catalogo).isEmpty());
        assertTrue(LecturaCodigo.interpretar("0.4*7501000000011", catalogo).isEmpty());
        assertEquals(new BigDecimal("6"), LecturaCodigo.interpretar("0.5*17501000000018", catalogo).orElseThrow().cantidadBase(),
                "media caja de 12 sí son 6 completas");
    }

    @Test
    void unaPiezaDeQuesoSumaSuPesoYElGranelPidePesar() {
        assertEquals(new BigDecimal("0.800"), LecturaCodigo.interpretar("2*7501000000400", catalogo).orElseThrow().cantidadBase());
        assertTrue(LecturaCodigo.interpretar("2000000000001", catalogo).orElseThrow().pidePeso());
    }

    @Test
    void laClaveDelProductoSumaUnaDeSuPresentacionPrincipal() {
        LecturaCodigo.Lectura l = LecturaCodigo.interpretar("cre", catalogo).orElseThrow();
        assertEquals("Pieza", l.presentacion().nombre());
        assertEquals(new BigDecimal("1"), l.cantidadBase());
        assertTrue(LecturaCodigo.interpretar("INV-queso", catalogo).orElseThrow().pidePeso());
    }

    @Test
    void loQueNoExisteOEstaDadoDeBajaNoSeReconoce() {
        assertTrue(LecturaCodigo.interpretar("0000", catalogo).isEmpty());
        assertTrue(LecturaCodigo.interpretar("7509999999999", catalogo).isEmpty());
        assertEquals("viejo", LecturaCodigo.interpretarAlContar("7509999999999", catalogo).orElseThrow().producto().id(),
                "lo que quedó en el estante sí se puede contar");
        assertTrue(LecturaCodigo.interpretar("  ", catalogo).isEmpty());
        assertTrue(LecturaCodigo.interpretar("0*7501000000011", catalogo).isEmpty());
    }

    @Test
    void laEtiquetaDeLaBasculaTraeElPeso() {
        List<ProductoCatalogo> conClave = List.of(producto("panela", "Queso panela", "00123", Unidad.KG, true,
                pres("panela-granel", "panela", "A granel", true, "1", null, true)));
        String etiqueta = com.cremerias.puntoventa.util.CodigoBarras.completarEan13("200012301250");
        LecturaCodigo.Lectura l = LecturaCodigo.interpretar(etiqueta, conClave).orElseThrow();
        assertEquals("panela", l.producto().id());
        assertEquals(new BigDecimal("1.250"), l.cantidadBase());
    }
}
