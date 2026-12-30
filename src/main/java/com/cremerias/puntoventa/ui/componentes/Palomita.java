package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Shape;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.util.Duration;

/**
 * La palomita verde de «ya quedó»: se dibuja el aro y luego la raya, una sola vez. Es solo adorno: no detiene el
 * teclado ni atrasa nada. Con las animaciones apagadas sale ya dibujada.
 */
public final class Palomita extends Pane {

    private static final double ESPERA = 180;
    private static final double ARO = 380;
    private static final double RAYA = 240;

    private final Circle aro;
    private final Polyline raya;
    private final double largoAro;
    private final double largoRaya;
    private Timeline dibujo;
    private boolean dibujada;

    public Palomita(double lado) {
        getStyleClass().add("palomita");
        setMouseTransparent(true);
        setPrefSize(lado, lado);
        setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        double grosor = Math.max(1.8, lado / 13);
        double radio = (lado - grosor) / 2;
        aro = new Circle(lado / 2, lado / 2, radio);
        aro.setRotate(-90); // empieza arriba, como se hace a mano
        largoAro = 2 * Math.PI * radio;
        double[] p = {lado * .30, lado * .52, lado * .44, lado * .66, lado * .71, lado * .37};
        raya = new Polyline(p);
        largoRaya = Math.hypot(p[2] - p[0], p[3] - p[1]) + Math.hypot(p[4] - p[2], p[5] - p[3]);
        for (Shape s : new Shape[]{aro, raya}) {
            s.getStyleClass().add("palomita-trazo");
            s.setFill(null);
            s.setStrokeWidth(grosor);
            s.setStrokeLineCap(StrokeLineCap.ROUND);
            s.setStrokeLineJoin(StrokeLineJoin.ROUND);
        }
        getChildren().addAll(aro, raya);
        sceneProperty().addListener((o, antes, escena) -> {
            if (escena == null) {
                terminar();
            } else if (!dibujada) {
                dibujada = true;
                if (!Diseno.movimientoReducido()) {
                    dibujar();
                }
            }
        });
    }

    private void dibujar() {
        esconder(aro, largoAro);
        esconder(raya, largoRaya);
        double finAro = ESPERA + ARO;
        double inicioRaya = finAro - 60;
        dibujo = new Timeline(
                new KeyFrame(Duration.millis(ESPERA), new KeyValue(aro.visibleProperty(), true),
                        new KeyValue(aro.strokeDashOffsetProperty(), largoAro)),
                new KeyFrame(Duration.millis(inicioRaya), new KeyValue(raya.visibleProperty(), true),
                        new KeyValue(raya.strokeDashOffsetProperty(), largoRaya)),
                new KeyFrame(Duration.millis(finAro),
                        new KeyValue(aro.strokeDashOffsetProperty(), 0, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(inicioRaya + RAYA),
                        new KeyValue(raya.strokeDashOffsetProperty(), 0, Interpolator.EASE_OUT)));
        dibujo.setOnFinished(e -> terminar());
        dibujo.play();
    }

    private static void esconder(Shape s, double largo) {
        // El hueco es más largo que la línea: si no, la punta redonda asoma como un punto al final.
        s.getStrokeDashArray().setAll(largo, largo + s.getStrokeWidth() * 4);
        s.setStrokeDashOffset(largo);
        s.setVisible(false);
    }

    private void terminar() {
        if (dibujo != null) {
            dibujo.stop();
            dibujo = null;
        }
        for (Shape s : new Shape[]{aro, raya}) {
            s.getStrokeDashArray().clear();
            s.setStrokeDashOffset(0);
            s.setVisible(true);
        }
    }
}
