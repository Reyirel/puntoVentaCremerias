package com.cremerias.puntoventa.ui.admin;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Renglones de una lista de pasos: su número (o palomita si ya está), qué hay que hacer y el botón que
 * lleva a hacerlo. Los usan {@link PrimerosPasos}, {@link PrimerosPasosRutas} y el detalle de una sucursal.
 */
final class Pasos {

    private Pasos() {
    }

    static Button boton(String texto, Runnable accion) {
        Button b = Ui.secundario(texto, "mdi2a-arrow-right");
        b.setOnAction(x -> accion.run());
        return b;
    }

    /** @param ayuda por qué o cómo se hace, o qué falta; ya hecho, queda solo su nombre con la palomita */
    static HBox paso(int n, boolean hecho, String titulo, String ayuda, Button... botones) {
        Label numero = new Label(hecho ? "" : String.valueOf(n));
        numero.getStyleClass().add("paso-numero");
        if (hecho) {
            numero.setGraphic(new FontIcon("mdi2c-check"));
            numero.getStyleClass().add("paso-hecho");
        }
        Label t = new Label(titulo);
        t.getStyleClass().add("campo-etiqueta");
        t.setWrapText(true);
        t.setMinHeight(Region.USE_PREF_SIZE);
        VBox textos = new VBox(2, t);
        if (!hecho) {
            Label d = new Label(ayuda);
            d.getStyleClass().add("campo-ayuda");
            d.setWrapText(true);
            d.setMinHeight(Region.USE_PREF_SIZE);
            textos.getChildren().add(d);
        }
        textos.setAlignment(Pos.CENTER_LEFT);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        HBox fila = new HBox(12, numero, textos);
        fila.setAlignment(Pos.CENTER_LEFT);
        if (!hecho) {
            for (Button b : botones) {
                b.setMinWidth(Region.USE_PREF_SIZE);
                fila.getChildren().add(b);
            }
        } else {
            fila.setOpacity(0.65);
        }
        fila.setAccessibleText("Paso " + n + (hecho ? ", listo: " : ", pendiente: ") + titulo);
        return fila;
    }
}
