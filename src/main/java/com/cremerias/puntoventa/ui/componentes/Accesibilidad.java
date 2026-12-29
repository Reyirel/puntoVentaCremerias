package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.util.Duration;

/**
 * Red de seguridad para el lector de pantalla: un botón que solo tiene dibujo (lápiz, reloj, ×) toma
 * como nombre el texto de su ayuda. Así ningún botón se anuncia como «botón» a secas aunque a alguien
 * se le olvide ponerle nombre. Los campos para escribir toman el de su letrero. Revisa la pantalla cada segundo; lo que ya tiene nombre no se toca.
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
        if (nodo instanceof javafx.scene.control.TableCell<?, ?> celda) {
            nombrarCelda(celda);
        }
        if (nodo instanceof TextInputControl || nodo instanceof javafx.scene.control.ComboBoxBase<?>) {
            ligar(nodo);
        }
        if (nodo instanceof ButtonBase b) {
            nombrar(b);
        }
        if (nodo instanceof Parent p) {
            for (Node hijo : p.getChildrenUnmodifiable()) {
                recorrer(hijo);
            }
        }
    }

    private static final String NOMBRE = "accesibilidad.nombre";

    /**
     * Windows no lee el accessibleText de un campo o lista como su nombre, sino como su contenido (tapa lo escrito).
     * El nombre solo lo toma de una etiqueta ligada con labelFor y que esté en la ventana: aquí va una que no se ve.
     */
    private static void ligar(Node campo) {
        String nombre = campo.getAccessibleText();
        if (nombre == null || nombre.isBlank()) {
            if (campo.getProperties().containsKey(NOMBRE)
                    || campo.queryAccessibleAttribute(javafx.scene.AccessibleAttribute.LABELED_BY) != null) {
                return;
            }
            nombre = letreroDe(campo);
            if (nombre == null) {
                nombre = campo instanceof TextInputControl t ? t.getPromptText()
                        : ((javafx.scene.control.ComboBoxBase<?>) campo).getPromptText();
            }
            // «0.00» no dice de qué es el campo.
            if (nombre == null || nombre.chars().noneMatch(Character::isLetter)) {
                return;
            }
        }
        campo.setAccessibleText(null);
        if (campo.getProperties().get(NOMBRE) instanceof Label puesta) {
            puesta.setText(nombre);
            return;
        }
        Label etiqueta = new Label(nombre);
        etiqueta.setManaged(false);
        etiqueta.setVisible(false);
        etiqueta.setLabelFor(campo);
        campo.getProperties().put(NOMBRE, etiqueta);
        // Hasta que termine de acomodarse la ventana: quitarla a medio acomodo (una tabla que tira sus campos) la descomponía.
        campo.sceneProperty().addListener((o, antes, ahora) ->
                javafx.application.Platform.runLater(() -> colocar(etiqueta, campo.getScene())));
        javafx.application.Platform.runLater(() -> colocar(etiqueta, campo.getScene()));
    }

    private static void colocar(Label etiqueta, Scene escena) {
        if (etiqueta.getParent() instanceof javafx.scene.layout.Pane antes) {
            antes.getChildren().remove(etiqueta);
        }
        if (escena != null && escena.getRoot() instanceof javafx.scene.layout.Pane raiz) {
            raiz.getChildren().add(etiqueta);
        }
    }

    /** Cómo se anuncia un campo o una lista; vacío si no tiene nombre. */
    public static String nombreDe(Node campo) {
        if (campo.getProperties().get(NOMBRE) instanceof Label l) {
            return l.getText();
        }
        return campo.getAccessibleText() == null ? "" : campo.getAccessibleText();
    }

    /** Una celda hecha con dibujo y letreros se lee con el texto de esos letreros. */
    private static void nombrarCelda(javafx.scene.control.TableCell<?, ?> celda) {
        StringBuilder texto = new StringBuilder();
        if (celda.getGraphic() != null && (celda.getText() == null || celda.getText().isBlank())) {
            juntar(celda.getGraphic(), texto);
        }
        String nuevo = texto.isEmpty() ? null : texto.toString();
        if (!java.util.Objects.equals(nuevo, celda.getAccessibleText())) {
            celda.setAccessibleText(nuevo);
        }
    }

    private static void juntar(Node nodo, StringBuilder texto) {
        if (!nodo.isVisible()) {
            return;
        }
        if (nodo instanceof Label l && l.getText() != null && !l.getText().isBlank()) {
            texto.append(texto.isEmpty() ? "" : ", ").append(l.getText().strip());
        }
        if (nodo instanceof Parent p) {
            p.getChildrenUnmodifiable().forEach(h -> juntar(h, texto));
        }
    }

    private static String letreroDe(Node campo) {
        Node n = campo;
        for (int nivel = 0; nivel < 3 && n.getParent() != null; nivel++) {
            int i = n.getParent().getChildrenUnmodifiable().indexOf(n);
            if (i > 0) {
                return n.getParent().getChildrenUnmodifiable().get(i - 1) instanceof Label l
                        && l.getText() != null && !l.getText().isBlank() ? l.getText().strip() : null;
            }
            n = n.getParent();
        }
        return null;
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
