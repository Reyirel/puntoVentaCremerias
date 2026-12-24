package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Pantalla de carga con la forma de lo que va a aparecer (renglones o tarjetas en gris que
 * "respiran"). Se entiende mejor que un círculo girando: se ve que vienen datos y dónde.
 *
 * <ul>
 *   <li>Solo aparece si la carga tarda más de {@value #ESPERA_MS} ms; lo que llega al instante no
 *       parpadea.</li>
 *   <li>Con "Reducir animaciones" se queda quieto.</li>
 *   <li>El lector de pantalla anuncia el texto (p. ej. «Cargando inventario…»).</li>
 * </ul>
 */
public final class Esqueleto {

    static final int ESPERA_MS = 120;

    /** Anchos de las barras por renglón, para que no se vean todos iguales. */
    private static final double[][] ANCHOS = {
            {210, 120, 90, 70}, {160, 90, 110, 60}, {240, 140, 80, 80}, {180, 100, 100, 50},
            {200, 80, 90, 70}, {150, 120, 70, 60}, {220, 110, 100, 80}};

    private Esqueleto() {
    }

    /** Renglones como los de una tabla: ícono, nombre con detalle y columnas a la derecha. */
    public static VBox renglones(String mensaje) {
        VBox caja = base(mensaje);
        for (double[] a : ANCHOS) {
            Region icono = barra(28, 28);
            icono.getStyleClass().add("esqueleto-icono");
            VBox nombre = new VBox(6, barra(a[0], 12), barra(a[1], 9));
            nombre.setAlignment(Pos.CENTER_LEFT);
            Region espacio = new Region();
            HBox.setHgrow(espacio, Priority.ALWAYS);
            HBox fila = new HBox(12, icono, nombre, espacio, barra(a[2], 12), barra(a[3], 12));
            fila.setAlignment(Pos.CENTER_LEFT);
            fila.getStyleClass().add("esqueleto-fila");
            caja.getChildren().add(fila);
        }
        return caja;
    }

    /** Una fila de tarjetas de indicadores y renglones debajo. */
    public static VBox tarjetas(String mensaje) {
        VBox caja = base(mensaje);
        HBox fila = new HBox(12);
        for (int i = 0; i < 4; i++) {
            VBox tarjeta = new VBox(10, barra(90, 10), barra(130, 22), barra(70, 9));
            tarjeta.getStyleClass().add("esqueleto-tarjeta");
            HBox.setHgrow(tarjeta, Priority.ALWAYS);
            tarjeta.setMaxWidth(Double.MAX_VALUE);
            fila.getChildren().add(tarjeta);
        }
        caja.getChildren().add(fila);
        for (int i = 0; i < 4; i++) {
            Region espacio = new Region();
            HBox.setHgrow(espacio, Priority.ALWAYS);
            HBox r = new HBox(12, barra(ANCHOS[i][0], 12), espacio, barra(ANCHOS[i][2], 12));
            r.setAlignment(Pos.CENTER_LEFT);
            r.getStyleClass().add("esqueleto-fila");
            caja.getChildren().add(r);
        }
        return caja;
    }

    private static VBox base(String mensaje) {
        Label texto = new Label(mensaje);
        texto.getStyleClass().add("esqueleto-mensaje");
        VBox caja = new VBox(14, texto);
        caja.getStyleClass().add("esqueleto");
        caja.setPadding(new Insets(16, 20, 16, 20));
        caja.setAlignment(Pos.TOP_LEFT);
        caja.setFillWidth(true);
        caja.setAccessibleRole(AccessibleRole.TEXT);
        caja.setAccessibleText(mensaje);
        animar(caja);
        return caja;
    }

    private static Region barra(double ancho, double alto) {
        Region r = new Region();
        r.getStyleClass().add("esqueleto-barra");
        r.setMinSize(Math.min(ancho, 24), alto);
        r.setPrefSize(ancho, alto);
        r.setMaxSize(ancho, alto);
        return r;
    }

    /** Aparece tras una espera corta y "respira" solo mientras está en pantalla. */
    private static void animar(VBox caja) {
        caja.setOpacity(0);
        PauseTransition espera = new PauseTransition(Duration.millis(ESPERA_MS));
        FadeTransition respirar = new FadeTransition(Duration.millis(900), caja);
        respirar.setFromValue(1);
        respirar.setToValue(0.5);
        respirar.setAutoReverse(true);
        respirar.setCycleCount(Timeline.INDEFINITE);
        respirar.setInterpolator(Interpolator.EASE_BOTH);
        espera.setOnFinished(e -> {
            caja.setOpacity(1);
            if (!Diseno.movimientoReducido()) {
                respirar.play();
            }
        });
        caja.sceneProperty().addListener((o, antes, ahora) -> {
            if (ahora == null) {
                espera.stop();
                respirar.stop();
                caja.setOpacity(0);
            } else {
                espera.playFromStart();
            }
        });
    }
}
