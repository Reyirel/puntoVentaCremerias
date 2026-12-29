package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Text;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Al poner el mouse encima, un texto cortado con «…» se lee completo y un botón cuyo nombre deja duda dice qué hace
 * ({@link QueHace}); el que solo tiene un ícono dice su nombre. Un solo filtro en la ventana sirve para
 * todas las etiquetas, botones y celdas, también las que aparezcan después; donde la pantalla ya puso su
 * propia ayuda no se agrega otra.
 */
public final class TextoCompleto {

    /** Donde JavaFX guarda la ayuda puesta con {@code Tooltip.install}. */
    private static final String AYUDA_INSTALADA = "javafx.scene.control.Tooltip";

    private TextoCompleto() {
    }

    public static void instalar(Scene escena) {
        escena.addEventFilter(MouseEvent.MOUSE_MOVED, e -> {
            Node n = e.getPickResult() == null ? null : e.getPickResult().getIntersectedNode();
            for (int i = 0; n != null && i < 6; i++, n = n.getParent()) {
                if (n instanceof Labeled etiqueta) {
                    revisar(etiqueta);
                    return;
                }
            }
        });
    }

    /** Le pone de ayuda su texto completo mientras esté cortado, o qué hace; se la quita cuando ya no aplica. */
    static void revisar(Labeled etiqueta) {
        Tooltip ayuda = etiqueta.getTooltip();
        boolean nuestra = ayuda != null && ayuda.getProperties().containsKey(TextoCompleto.class);
        if (!nuestra && tieneAyuda(etiqueta)) {
            return;
        }
        String texto = mensaje(etiqueta);
        if (texto == null) {
            if (nuestra) {
                etiqueta.setTooltip(null);
            }
            return;
        }
        if (nuestra) {
            ayuda.setText(texto);
            return;
        }
        Tooltip nueva = new Tooltip(texto);
        nueva.getProperties().put(TextoCompleto.class, Boolean.TRUE);
        nueva.setWrapText(true);
        nueva.setMaxWidth(420);
        nueva.setShowDelay(Duration.millis(350));
        etiqueta.setTooltip(nueva);
    }

    /** Lo que conviene decir de este texto o botón, o {@code null} si se entiende solo. */
    static String mensaje(Labeled etiqueta) {
        String completo = cortado(etiqueta) ? etiqueta.getText() : null;
        if (!(etiqueta instanceof ButtonBase)) {
            return completo;
        }
        boolean sinNombre = etiqueta.getText() == null || etiqueta.getText().isBlank();
        // Con contenido propio (una tarjeta, un renglón) ya se lee; solo falta cuando es un ícono suelto.
        if (sinNombre) {
            return etiqueta.getGraphic() instanceof FontIcon ? etiqueta.getAccessibleText() : null;
        }
        String hace = QueHace.de(etiqueta.getText());
        return completo == null ? hace : hace == null ? completo : completo + "\n" + hace;
    }

    /** La suya o la de la celda o el botón donde está. */
    private static boolean tieneAyuda(Node nodo) {
        Node n = nodo;
        for (int i = 0; n != null && i < 5; i++, n = n.getParent()) {
            if (n instanceof Control c && c.getTooltip() != null || n.getProperties().get(AYUDA_INSTALADA) != null) {
                return true;
            }
        }
        return false;
    }

    /** ¿Lo que se ve es más corto que su texto? */
    static boolean cortado(Labeled etiqueta) {
        String completo = etiqueta.getText();
        if (completo == null || completo.isBlank()) {
            return false;
        }
        for (Node n : etiqueta.getChildrenUnmodifiable()) {
            if (n instanceof Text t) {
                String visto = t.getText();
                return visto != null && !visto.equals(completo) && (visto.endsWith("…") || visto.endsWith("..."));
            }
        }
        return false;
    }
}
