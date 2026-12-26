package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.Tooltip;
import javafx.util.Duration;

/**
 * Red de seguridad para el lector de pantalla: un botón que solo tiene dibujo (lápiz, reloj, ×) toma
 * como nombre el texto de su ayuda. Así ningún botón se anuncia como «botón» a secas aunque a alguien
 * se le olvide ponerle nombre. Revisa la pantalla cada segundo; lo que ya tiene nombre no se toca.
 */
public final class Accesibilidad {

    private static final String REVISADO = "accesibilidad.revisado";

    private Accesibilidad() {
    }

    public static void instalar(Scene escena) {
        Timeline revisar = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            if (escena.getRoot() != null) {
                recorrer(escena.getRoot());
            }
        }));
        revisar.setCycleCount(Animation.INDEFINITE);
        revisar.play();
    }

    /** Pone nombre a los botones sin texto dentro de {@code nodo}. Público para probarlo. */
    public static void recorrer(Node nodo) {
        if (nodo instanceof ButtonBase b) {
            nombrar(b);
        }
        if (nodo instanceof Parent p) {
            for (Node hijo : p.getChildrenUnmodifiable()) {
                recorrer(hijo);
            }
        }
    }

    private static void nombrar(Labeled b) {
        String propio = b.getAccessibleText();
        boolean puesto = b.getProperties().containsKey(REVISADO);
        if (propio != null && !propio.isBlank() && !puesto) {
            return;
        }
        String texto = b.getText();
        Tooltip ayuda = b.getTooltip();
        String nombre = texto != null && !texto.isBlank() ? null
                : ayuda != null && ayuda.getText() != null && !ayuda.getText().isBlank() ? ayuda.getText() : null;
        if (nombre == null) {
            if (puesto) {
                b.setAccessibleText(null);
                b.getProperties().remove(REVISADO);
            }
            return;
        }
        if (!nombre.equals(propio)) {
            b.setAccessibleText(nombre);
            b.getProperties().put(REVISADO, Boolean.TRUE);
        }
    }
}
