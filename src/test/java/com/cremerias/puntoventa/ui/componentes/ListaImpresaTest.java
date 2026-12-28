package com.cremerias.puntoventa.ui.componentes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Las listas en papel: nada se sale de la hoja y se entiende de qué es cada una. */
class ListaImpresaTest {

    @TempDir
    Path carpeta;

    private static List<List<String>> filas(int cuantas) {
        List<List<String>> filas = new ArrayList<>();
        filas.add(List.of("Producto", "Existencia", "Máximo", "Precio", "Nota", "Vacía"));
        for (int i = 0; i < cuantas; i++) {
            filas.add(List.of("Queso Oaxaca de la sierra número " + i + " · Clave 105 · Inv. INV-Q05 · Quesos · Por kilo", i + ".5 kg",
                    i % 5 == 0 ? "Sin mínimo" : "20 kg", "$1,234.50", i % 7 == 0 ? "Se cambió porque subió el proveedor ".repeat(4) : "—", "—"));
        }
        return filas;
    }

    private static List<String> textos(Group hoja) {
        return hoja.getChildren().stream().filter(Text.class::isInstance).map(n -> ((Text) n).getText()).toList();
    }

    @Test
    void nadaSeSaleDeLaHojaYLosTitulosSalenEnTodas() {
        List<Group> hojas = ListaImpresa.paginas("Productos", "Cremería Centro", filas(90), 720, 540);
        assertTrue(hojas.size() > 2);
        for (Group hoja : hojas) {
            for (Node n : hoja.getChildren()) {
                var b = n.getBoundsInParent();
                assertTrue(b.getMinX() >= -1 && b.getMaxX() <= 721 && b.getMaxY() <= 541, n.toString());
            }
            assertTrue(textos(hoja).contains("Existencia"));
        }
        assertTrue(textos(hojas.getLast()).contains("Hoja " + hojas.size() + " de " + hojas.size()));
        long productos = hojas.stream().flatMap(h -> textos(h).stream()).filter(t -> t.equals("$1,234.50")).count();
        assertEquals(90, productos, "salen todos los renglones");
    }

    @Test
    void elDetalleVaAbajoDelNombreYLoVacioNoOcupaLugar() {
        List<String> t = textos(ListaImpresa.paginas("Productos", null, filas(3), 720, 540).getFirst());
        assertTrue(t.contains("Queso Oaxaca de la sierra número 1"), t.toString());
        assertTrue(t.stream().anyMatch(x -> x.startsWith("Clave 105")));
        assertFalse(t.contains("Vacía"));
    }

    @Test
    void unaListaSinRenglonesTambienSale() {
        assertEquals(1, ListaImpresa.paginas("Productos", "", filas(0), 540, 720).size());
    }

    @Test
    void elPdfSeGuardaConTodasSusHojas() throws Exception {
        Path archivo = carpeta.resolve("lista.pdf");
        ListaImpresa.pdf(archivo, "Productos (año)", "Del 1 al 31 \\ todo", filas(60));
        String pdf = Files.readString(archivo, StandardCharsets.ISO_8859_1);
        assertTrue(pdf.startsWith("%PDF-") && pdf.stripTrailing().endsWith("%%EOF"));
        assertTrue(pdf.contains("/Count "));
    }
}
