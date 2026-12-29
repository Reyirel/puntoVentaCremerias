package com.cremerias.puntoventa.ui;

import com.cremerias.puntoventa.ui.componentes.Diseno;
import javafx.animation.AnimationTimer;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.geometry.Pos;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.Consumer;

/**
 * El paso de la contraseña a la caja: el naranja de la marca se extiende sobre toda la ventana, detrás se prepara la
 * pantalla y luego se aclara. Tapa el momento en que la pantalla se arma, que antes se veía como un congelón. Mientras
 * se aclara se mide si se ve fluida: con eso la caja decide sola si esta computadora aguanta las animaciones.
 */
final class Cortina {

    private static final Duration CERRAR = Duration.millis(260);
    private static final Duration ABRIR = Duration.millis(380);
    /** Más de esto entre un cuadro y otro (menos de 22 por segundo) ya se ve a brincos. */
    private static final double TRABADO_MS = 45;

    private final StackPane raiz;
    private final Pane capa = new Pane();
    private final StackPane marca = new StackPane();

    private Cortina(StackPane raiz) {
        this.raiz = raiz;
        FontIcon logo = new FontIcon("mdi2c-cheese");
        logo.setIconSize(88);
        logo.getStyleClass().add("marca-logo");
        Label nombre = new Label("Cremería");
        nombre.getStyleClass().add("marca-titulo");
        Label lema = new Label("Punto de venta");
        lema.getStyleClass().add("marca-subtitulo");
        VBox textos = new VBox(logo, nombre, lema);
        textos.setAlignment(Pos.CENTER);
        marca.getStyleClass().add("login-marca");
        marca.getChildren().add(textos);
        marca.setManaged(false);
        capa.getChildren().add(marca);
    }

    /**
     * @param desde    el lado naranja de la entrada, de donde sale la cortina (o nulo si no se ve)
     * @param preparar pone la pantalla nueva; corre con todo tapado
     * @param medida   recibe si la animación se vio fluida
     */
    static void pasar(StackPane raiz, Node desde, Runnable preparar, Consumer<Boolean> medida) {
        if (Diseno.movimientoReducido() || raiz.getWidth() <= 0) {
            preparar.run();
            return;
        }
        Cortina c = new Cortina(raiz);
        raiz.getChildren().add(c.capa);
        double ancho = raiz.getWidth();
        double alto = raiz.getHeight();
        double inicio = 0;
        if (desde != null && desde.isVisible()) {
            Bounds b = raiz.sceneToLocal(desde.localToScene(desde.getLayoutBounds()));
            inicio = b.getWidth();
        } else {
            c.capa.setOpacity(0);
        }
        javafx.beans.property.DoubleProperty w = new javafx.beans.property.SimpleDoubleProperty(inicio == 0 ? ancho : inicio);
        // La marca se queda al centro de lo naranja: al crecer, el logo se recorre solo hasta el centro.
        w.addListener((o, x, y) -> c.marca.resizeRelocate(0, 0, y.doubleValue(), alto));
        c.marca.resizeRelocate(0, 0, w.get(), alto);
        Timeline cerrar = new Timeline(new KeyFrame(CERRAR,
                new KeyValue(w, ancho, Interpolator.EASE_BOTH),
                new KeyValue(c.capa.opacityProperty(), 1, Interpolator.EASE_OUT)));
        // Fuera de la animación: al preparar pueden salir avisos que esperan respuesta.
        cerrar.setOnFinished(e -> Platform.runLater(() -> c.abrir(preparar, medida)));
        cerrar.play();
    }

    private void abrir(Runnable preparar, Consumer<Boolean> medida) {
        try {
            preparar.run();
        } catch (RuntimeException e) {
            raiz.getChildren().remove(capa);
            throw e;
        }
        // Al poner la pantalla nueva se quitó todo: la cortina vuelve encima y ya no estorba a los clics.
        raiz.getChildren().remove(capa);
        raiz.getChildren().add(capa);
        capa.setMouseTransparent(true);
        marca.resizeRelocate(0, 0, raiz.getWidth(), raiz.getHeight());
        Node pantalla = raiz.getChildren().getFirst();
        new AnimationTimer() {
            private int cuadros;

            @Override
            public void handle(long ahora) {
                // Los primeros cuadros son los de armar la pantalla: se aclara cuando ya está dibujada.
                if (++cuadros == 3) {
                    stop();
                    aclarar(pantalla, medida);
                }
            }
        }.start();
    }

    private void aclarar(Node pantalla, Consumer<Boolean> medida) {
        TranslateTransition subir = new TranslateTransition(ABRIR, pantalla);
        subir.setFromY(14);
        subir.setToY(0);
        subir.setInterpolator(Interpolator.SPLINE(.2, .7, .2, 1));
        FadeTransition irse = new FadeTransition(ABRIR, capa);
        irse.setToValue(0);
        irse.setInterpolator(Interpolator.EASE_BOTH);
        Fluidez fluidez = new Fluidez();
        irse.setOnFinished(e -> {
            fluidez.stop();
            raiz.getChildren().remove(capa);
            pantalla.setTranslateY(0);
            medida.accept(!trabado(fluidez.cuadros, fluidez.total()));
        });
        fluidez.start();
        subir.play();
        irse.play();
    }

    /** @param ms lo que tardaron todos esos cuadros */
    static boolean trabado(int cuadros, double ms) {
        return cuadros < 2 || ms / cuadros > TRABADO_MS;
    }

    private static final class Fluidez extends AnimationTimer {
        private long primero;
        private long ultimo;
        private int cuadros;

        @Override
        public void handle(long ahora) {
            if (primero == 0) {
                primero = ahora;
            } else {
                cuadros++;
            }
            ultimo = ahora;
        }

        private double total() {
            return (ultimo - primero) / 1_000_000.0;
        }
    }
}
