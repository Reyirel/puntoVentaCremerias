package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Al buscar un producto basta con escribir lo que lo distingue; si puede ser más de uno, no se adivina. */
class SelectorProductoTest {

    private static final ProductoCatalogo OAXACA = producto("Queso Oaxaca", "201", null);
    private static final ProductoCatalogo OAXACA_KILO = producto("Queso Oaxaca 1 kg", "202", "7501055300075");
    private static final ProductoCatalogo PANELA = producto("Queso panela", "203", null);
    private static final ProductoCatalogo JAMON = producto("Jamón de pavo", "301", null);
    private static final List<ProductoCatalogo> CATALOGO = List.of(OAXACA, OAXACA_KILO, PANELA, JAMON);

    @Test
    void unaParteDelNombreAlcanzaSiSoloLaTieneUnProducto() {
        assertEquals(PANELA, SelectorProducto.buscar(CATALOGO, "panela"));
        assertEquals(PANELA, SelectorProducto.buscar(CATALOGO, "  PANELA "));
        assertEquals(JAMON, SelectorProducto.buscar(CATALOGO, "jamon"));
        assertNull(SelectorProducto.buscar(CATALOGO, "queso"));
        assertNull(SelectorProducto.buscar(CATALOGO, "crema"));
        assertNull(SelectorProducto.buscar(CATALOGO, "  "));
        assertNull(SelectorProducto.buscar(CATALOGO, null));
    }

    @Test
    void elNombreCompletoGanaAunqueOtroEmpieceIgual() {
        assertEquals(OAXACA, SelectorProducto.buscar(CATALOGO, "queso oaxaca"));
        assertEquals(OAXACA_KILO, SelectorProducto.buscar(CATALOGO, "Queso Oaxaca 1 kg"));
    }

    @Test
    void tambienSeEncuentraPorSuClaveOSuCodigoDeBarras() {
        assertEquals(PANELA, SelectorProducto.buscar(CATALOGO, "203"));
        assertEquals(OAXACA_KILO, SelectorProducto.buscar(CATALOGO, "7501055300075"));
        assertNull(SelectorProducto.buscar(CATALOGO, "20"), "Una clave a medias no elige nada");
    }

    @Test
    void elCodigoEscaneadoDetrasDeLoQueYaHabiaCambiaElProducto() {
        assertEquals(OAXACA_KILO, SelectorProducto.buscar(CATALOGO, "Queso panela7501055300075"));
        ProductoCatalogo numerado = producto("Chorizo 108", "205", null);
        assertEquals(OAXACA_KILO, SelectorProducto.buscar(List.of(numerado, OAXACA_KILO), "Chorizo 1087501055300075"));
        assertNull(SelectorProducto.buscar(CATALOGO, "17501055300075"), "es otro código, más largo");
    }

    @Test
    void dosProductosConElMismoNombreSeEligenDeLaLista() {
        ProductoCatalogo otra = producto("Queso panela", "204", null);
        assertNull(SelectorProducto.buscar(List.of(PANELA, otra), "Queso panela"));
        assertEquals(otra, SelectorProducto.buscar(List.of(PANELA, otra), "204"));
    }

    @Test
    void primeroSeOfreceLoQueEmpiezaComoSeEscribio() {
        ProductoCatalogo dulce = producto("Dulce de leche", "401", null);
        ProductoCatalogo entera = producto("Leche entera", "402", null);
        ProductoCatalogo salchicha = producto("Salchicheta", "403", null);
        List<ProductoCatalogo> todos = List.of(dulce, entera, salchicha);
        assertEquals(List.of(entera, dulce), SelectorProducto.sugerencias(todos, "Leche"));
        assertEquals(List.of(salchicha), SelectorProducto.sugerencias(todos, "403"), "La clave completa la encuentra");
        assertEquals(todos, SelectorProducto.sugerencias(todos, ""), "Sin escribir nada salen todos, en su orden");
        assertEquals(List.of(), SelectorProducto.sugerencias(todos, "crema"));
    }

    @Test
    void diceQueFaltaParaSaberDeQueProductoSeTrata() {
        assertEquals("Elige el producto.", SelectorProducto.falta(CATALOGO, " "));
        assertEquals("Hay 3 productos con «queso»: elige uno de la lista.", SelectorProducto.falta(CATALOGO, "queso"));
        assertEquals("No hay ningún producto con «crema».", SelectorProducto.falta(CATALOGO, "crema "));
    }

    private static ProductoCatalogo producto(String nombre, String clave, String codigoBarras) {
        Presentacion pieza = new Presentacion("pr-" + clave, "p-" + clave, "Pieza", false, BigDecimal.ONE, codigoBarras,
                true, true);
        return new ProductoCatalogo("p-" + clave, nombre, null, "Quesos", null, clave, "INV-" + clave, Unidad.PZA, false,
                Disponibilidad.values()[0], null, true, List.of(pieza), null, null, null);
    }

    @Test
    void lasPalabrasValenEnCualquierOrden() {
        assertEquals(PANELA, SelectorProducto.buscar(CATALOGO, "panela queso"));
    }
}
