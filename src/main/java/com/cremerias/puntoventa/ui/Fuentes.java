package com.cremerias.puntoventa.ui;

import javafx.scene.Node;
import javafx.scene.text.Font;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.stream.Stream;

/**
 * Carga la tipografía Inter incluida en la aplicación (funciona sin internet).
 *
 * <p>Cada peso viene en su propio archivo y se registra con su propia familia: "Inter" (400 y la
 * negrita 700), "Inter Medium" (500), "Inter SemiBold" (600) e "Inter ExtraBold" (800). JavaFX solo
 * distingue normal y negrita al buscar una fuente por peso, así que en las hojas de estilo los pesos
 * intermedios se piden por familia (ver app.css), no con {@code -fx-font-weight}.
 */
public final class Fuentes {

    private static final Logger log = LoggerFactory.getLogger(Fuentes.class);
    private static final int[] PESOS = {400, 500, 600, 700, 800};
    private static String anchoFijo;

    private Fuentes() {
    }

    /**
     * Letra de ancho fijo: con otra, las columnas del ticket no quedan alineadas. JavaFX solo toma la primera
     * familia de {@code -fx-font-family}, así que se busca aquí: Consolas en Windows, Menlo en Mac.
     */
    public static void deAnchoFijo(Node texto) {
        if (anchoFijo == null) {
            List<String> hay = Font.getFamilies();
            anchoFijo = Stream.of("Consolas", "Menlo").filter(hay::contains).findFirst().orElse("Monospaced");
        }
        texto.setStyle("-fx-font-family: \"" + anchoFijo + "\";");
    }

    public static void cargar() {
        for (int peso : PESOS) {
            try (InputStream in = Fuentes.class.getResourceAsStream(
                    "/com/cremerias/puntoventa/fonts/Inter-" + peso + ".ttf")) {
                Font fuente = in == null ? null : Font.loadFont(in, 13);
                if (fuente == null) {
                    log.warn("No se pudo cargar Inter {}: se usará la fuente del sistema para ese peso", peso);
                }
            } catch (IOException e) {
                log.warn("No se pudo leer Inter {}", peso, e);
            }
        }
    }
}
