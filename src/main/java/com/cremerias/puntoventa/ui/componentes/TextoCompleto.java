package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Text;
import javafx.util.Duration;

/**
 * Un texto cortado con «…» se lee completo al poner el mouse encima. Un solo filtro en la ventana sirve para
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

    /** Le pone de ayuda su texto completo mientras esté cortado, y se la quita cuando ya cabe. */
    static void revisar(Labeled etiqueta) {
        Tooltip ayuda = etiqueta.getTooltip();
        boolean nuestra = ayuda != null && ayuda.getProperties().containsKey(TextoCompleto.class);
        if (!nuestra && tieneAyuda(etiqueta)) {
            return;
        }
        if (!cortado(etiqueta)) {
            if (nuestra) {
                etiqueta.setTooltip(null);
            }
            return;
        }
        if (nuestra) {
            ayuda.setText(etiqueta.getText());
            return;
        }
        Tooltip nueva = new Tooltip(etiqueta.getText());
        nueva.getProperties().put(TextoCompleto.class, Boolean.TRUE);
        nueva.setWrapText(true);
        nueva.setMaxWidth(420);
        nueva.setShowDelay(Duration.millis(350));
        etiqueta.setTooltip(nueva);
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
