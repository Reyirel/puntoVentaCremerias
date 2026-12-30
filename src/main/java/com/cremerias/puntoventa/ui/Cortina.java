package com.cremerias.puntoventa.ui;

import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import javafx.animation.Animation;
import javafx.animation.AnimationTimer;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.CacheHint;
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
 *
 * <p>Para que no se corte, mientras se mueve no se vuelve a dibujar nada: lo naranja, la marca y las dos pantallas son
 * imágenes que solo se recorren o se aclaran, y no empieza a aclararse hasta que la pantalla nueva ya está quieta.
 */
final class Cortina {

    private static final Duration CERRAR = Duration.millis(340);
    private static final Duration ABRIR = Duration.millis(440);
    /** Arranca y frena despacio: sin el tirón del principio ni el alto seco del final. */
    private static final Interpolator SUAVE = Interpolator.SPLINE(.45, .05, .25, 1);
    /** Más de esto entre un cuadro y otro (menos de 22 por segundo) ya se ve a brincos. */
    private static final double TRABADO_MS = 45;
    /** Un cuadro así de rápido dice que la pantalla ya no está ocupada; tantos seguidos, que ya acabó de armarse. */
    private static final double QUIETO_MS = 36;
    private static final int QUIETOS = 5;
    /** Lo más que se espera a que la pantalla nueva esté quieta: nadie se queda viendo lo naranja. */
    private static final double ESPERA_MS = 700;

    private final StackPane raiz;
    private final Pane capa = new Pane();
    private final StackPane fondo = new StackPane();
    private final VBox marca;

    private Cortina(StackPane raiz) {
        this.raiz = raiz;
        FontIcon logo = new FontIcon("mdi2c-cheese");
        logo.setIconSize(88);
        logo.getStyleClass().add("marca-logo");
        Label nombre = new Label("Cremería");
        nombre.getStyleClass().add("marca-titulo");
        Label lema = new Label("Punto de venta");
        lema.getStyleClass().add("marca-subtitulo");
        marca = new VBox(logo, nombre, lema);
        marca.setAlignment(Pos.CENTER);
        fondo.getStyleClass().add("login-marca");
        capa.getChildren().addAll(fondo, marca);
        for (Node n : capa.getChildren()) {
            n.setManaged(false);
            comoImagen(n, true);
        }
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
        new Cortina(raiz).cerrar(desde, preparar, medida);
    }

    private void cerrar(Node desde, Runnable preparar, Consumer<Boolean> medida) {
        Node entrada = raiz.getChildren().isEmpty() ? null : raiz.getChildren().getFirst();
        comoImagen(entrada, true);
        raiz.getChildren().add(capa);
        acomodar();
        ParallelTransition cerrar = new ParallelTransition();
        if (desde != null && desde.isVisible()) {
            Bounds b = raiz.sceneToLocal(desde.localToScene(desde.getLayoutBounds()));
            cerrar.getChildren().add(recorrer(fondo, b.getWidth() - raiz.getWidth()));
            // El logo sale justo de donde está en la entrada y llega al centro de la ventana.
            cerrar.getChildren().add(recorrer(marca, (b.getWidth() - raiz.getWidth()) / 2));
            if (desde.lookup(".marca-saludo") instanceof Label saludo && !saludo.getText().isEmpty()) {
                cerrar.getChildren().add(despedir(saludo));
            }
        } else {
            capa.setOpacity(0);
            cerrar.getChildren().add(aclarar(capa, CERRAR, 1));
        }
        // Fuera de la animación: al preparar pueden salir avisos que esperan respuesta.
        cerrar.setOnFinished(e -> Platform.runLater(() -> {
            comoImagen(entrada, false);
            abrir(preparar, medida);
        }));
        // El primer cuadro hace las imágenes y tarda más: se empieza a mover después de ese.
        cuandoEsteQuieto(2, 120, cerrar::play);
    }

    /** El «Buenas tardes» de abajo se va de a poco: al taparlo de golpe se notaba el cambio. */
    private Animation despedir(Label saludo) {
        Label copia = new Label(saludo.getText());
        copia.getStyleClass().setAll(saludo.getStyleClass());
        Bounds b = raiz.sceneToLocal(saludo.localToScene(saludo.getLayoutBounds()));
        copia.setManaged(false);
        copia.resizeRelocate(b.getMinX(), b.getMinY(), b.getWidth(), b.getHeight());
        capa.getChildren().add(copia);
        return aclarar(copia, CERRAR.multiply(.5), 0);
    }

    private void acomodar() {
        double ancho = raiz.getWidth();
        double alto = raiz.getHeight();
        fondo.resizeRelocate(0, 0, ancho, alto);
        marca.applyCss();
        double w = Math.ceil(marca.prefWidth(-1));
        double h = Math.ceil(marca.prefHeight(-1));
        marca.resizeRelocate(Math.round((ancho - w) / 2), Math.round((alto - h) / 2), w, h);
    }

    private static Animation recorrer(Node n, double desdeX) {
        TranslateTransition t = new TranslateTransition(CERRAR, n);
        n.setTranslateX(desdeX);
        t.setFromX(desdeX);
        t.setToX(0);
        t.setInterpolator(SUAVE);
        return t;
    }

    private static Animation aclarar(Node n, Duration cuanto, double hasta) {
        FadeTransition f = new FadeTransition(cuanto, n);
        f.setToValue(hasta);
        f.setInterpolator(Interpolator.EASE_BOTH);
        return f;
    }

    private static void comoImagen(Node n, boolean si) {
        if (n != null) {
            n.setCache(si);
            n.setCacheHint(si ? CacheHint.SPEED : CacheHint.DEFAULT);
        }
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
        // La ventana pudo crecer al entrar (la caja se abre a toda la pantalla).
        raiz.layoutBoundsProperty().addListener(alCrecer);
        acomodar();
        Node pantalla = raiz.getChildren().getFirst();
        comoImagen(pantalla, true);
        cuandoEsteQuieto(QUIETOS, ESPERA_MS, () -> descubrir(pantalla, medida));
    }

    private final javafx.beans.value.ChangeListener<Bounds> alCrecer = (o, antes, ahora) -> acomodar();

    private void descubrir(Node pantalla, Consumer<Boolean> medida) {
        // El logo se va primero: encima de los letreros de la pantalla nueva se veía encimado.
        Animation irse = new ParallelTransition(aclarar(capa, ABRIR, 0), aclarar(marca, ABRIR.multiply(.45), 0));
        Fluidez fluidez = new Fluidez();
        irse.setOnFinished(e -> {
            fluidez.stop();
            raiz.layoutBoundsProperty().removeListener(alCrecer);
            raiz.getChildren().remove(capa);
            comoImagen(pantalla, false);
            medida.accept(!trabado(fluidez.cuadros, fluidez.total()));
        });
        fluidez.start();
        irse.play();
    }

    /** Espera a que pasen varios cuadros rápidos seguidos y sin nada cargando, con un tope. */
    private static void cuandoEsteQuieto(int seguidos, double tope, Runnable seguir) {
        new AnimationTimer() {
            private long primero;
            private long antes;
            private int quietos;

            @Override
            public void handle(long marcaDeTiempo) {
                long ahora = System.nanoTime();
                if (primero == 0) {
                    primero = ahora;
                } else {
                    quietos = quieto((ahora - antes) / 1e6, Cargador.trabajando()) ? quietos + 1 : 0;
                }
                antes = ahora;
                if (quietos >= seguidos || (ahora - primero) / 1e6 > tope) {
                    stop();
                    seguir.run();
                }
            }
        }.start();
    }

    static boolean quieto(double ms, boolean cargando) {
        return ms <= QUIETO_MS && !cargando;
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
