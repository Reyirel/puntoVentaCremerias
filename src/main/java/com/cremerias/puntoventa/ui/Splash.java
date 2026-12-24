package com.cremerias.puntoventa.ui;

import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Pantalla de entrada mientras la caja prepara su base de datos: el logo de la cremería, los íconos
 * de las categorías encendiéndose uno tras otro y una barra que avanza. Usa los mismos colores y
 * letras que el resto del sistema.
 */
public final class Splash {

    static final double ANCHO = 440;
    private static final double ANCHO_BARRA = 240;
    private static final String[] ICONOS = {"mdi2c-cheese", "mdi2b-bottle-soda-outline", "mdi2b-baguette", "mdi2e-egg-outline",
            "mdi2s-sausage"};

    private final Stage stage;
    private final StackPane raiz;
    private final Label estado;
    private final Animation animacion;
    private final long mostradoEn;

    public Splash() {
        StackPane logo = new StackPane(icono("mdi2c-cheese", 46, "splash-logo-icono"));
        logo.getStyleClass().add("splash-logo");

        Label nombre = new Label("Cremería");
        nombre.getStyleClass().add("splash-nombre");
        Label lema = new Label("Punto de venta");
        lema.getStyleClass().add("splash-lema");

        HBox categorias = new HBox(10);
        categorias.setAlignment(Pos.CENTER);
        List<StackPane> fichas = new ArrayList<>();
        for (String i : ICONOS) {
            StackPane f = new StackPane(icono(i, 18, "splash-categoria-icono"));
            f.getStyleClass().add("splash-categoria");
            fichas.add(f);
            categorias.getChildren().add(f);
        }

        Region relleno = new Region();
        relleno.getStyleClass().add("splash-barra-relleno");
        relleno.setManaged(false);
        relleno.resize(ANCHO_BARRA * 0.35, 6);
        Pane barra = new Pane(relleno);
        barra.getStyleClass().add("splash-barra");
        barra.setPrefSize(ANCHO_BARRA, 6);
        barra.setMaxSize(ANCHO_BARRA, 6);
        Rectangle recorte = new Rectangle(ANCHO_BARRA, 6);
        recorte.setArcWidth(6);
        recorte.setArcHeight(6);
        barra.setClip(recorte);

        estado = new Label("Preparando la caja…");
        estado.getStyleClass().add("splash-estado");

        VBox tarjeta = new VBox(logo, nombre, lema, categorias, barra, estado);
        tarjeta.getStyleClass().add("splash");
        tarjeta.setAlignment(Pos.CENTER);
        tarjeta.setPrefWidth(ANCHO);
        tarjeta.setMaxSize(ANCHO, Region.USE_PREF_SIZE);
        VBox.setMargin(nombre, new javafx.geometry.Insets(18, 0, 0, 0));
        VBox.setMargin(categorias, new javafx.geometry.Insets(22, 0, 22, 0));
        VBox.setMargin(estado, new javafx.geometry.Insets(12, 0, 0, 0));

        raiz = new StackPane(tarjeta);
        raiz.getStyleClass().add("splash-raiz");
        raiz.setAccessibleText("Cremería, punto de venta. Preparando la caja.");

        animacion = animar(logo, fichas, relleno);

        stage = new Stage(StageStyle.TRANSPARENT);
        Scene escena = new Scene(raiz, Color.TRANSPARENT);
        Temas.aplicar(escena, false);
        raiz.setStyle("-fx-background-color: transparent;");
        stage.setScene(escena);
        stage.setTitle("Cremería");
        // No se cierra a la mitad: la caja puede estar haciendo su respaldo o bajando datos de la nube.
        stage.setOnCloseRequest(javafx.event.Event::consume);
        mostradoEn = System.nanoTime();
    }

    /** Logo que "respira", categorías que se encienden en orden y barra que recorre de lado a lado. */
    private static Animation animar(StackPane logo, List<StackPane> fichas, Region relleno) {
        ScaleTransition respira = new ScaleTransition(Duration.millis(900), logo);
        respira.setFromX(1);
        respira.setFromY(1);
        respira.setToX(1.07);
        respira.setToY(1.07);
        respira.setAutoReverse(true);
        respira.setCycleCount(Animation.INDEFINITE);
        respira.setInterpolator(Interpolator.EASE_BOTH);

        double paso = 0.32;
        Timeline encender = new Timeline();
        for (int i = 0; i < fichas.size(); i++) {
            StackPane f = fichas.get(i);
            int indice = i;
            encender.getKeyFrames().add(new KeyFrame(Duration.seconds(i * paso),
                    e -> marcar(fichas, indice)));
            encender.getKeyFrames().addAll(
                    new KeyFrame(Duration.seconds(i * paso), new KeyValue(f.translateYProperty(), 0)),
                    new KeyFrame(Duration.seconds(i * paso + 0.12), new KeyValue(f.translateYProperty(), -6, Interpolator.EASE_OUT)),
                    new KeyFrame(Duration.seconds(i * paso + 0.28), new KeyValue(f.translateYProperty(), 0, Interpolator.EASE_IN)));
        }
        encender.getKeyFrames().add(new KeyFrame(Duration.seconds(fichas.size() * paso + 0.2)));
        encender.setCycleCount(Animation.INDEFINITE);

        Timeline barra = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(relleno.translateXProperty(), -ANCHO_BARRA * 0.35)),
                new KeyFrame(Duration.millis(1300), new KeyValue(relleno.translateXProperty(), ANCHO_BARRA, Interpolator.EASE_BOTH)));
        barra.setCycleCount(Animation.INDEFINITE);
        return new ParallelTransition(respira, encender, barra);
    }

    private static void marcar(List<StackPane> fichas, int indice) {
        for (int i = 0; i < fichas.size(); i++) {
            fichas.get(i).pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("activa"), i == indice);
        }
    }

    private static FontIcon icono(String literal, int tamano, String clase) {
        FontIcon i = new FontIcon(literal);
        i.setIconSize(tamano);
        i.setStyle(i.getStyle() + ";-fx-icon-size: " + tamano + "px;");
        i.getStyleClass().add(clase);
        return i;
    }

    public void mostrar() {
        raiz.setOpacity(0);
        stage.show();
        stage.centerOnScreen();
        animacion.play();
        FadeTransition entrar = new FadeTransition(Duration.millis(220), raiz);
        entrar.setToValue(1);
        entrar.play();
    }

    public void setEstado(String texto) {
        estado.setText(texto);
    }

    /**
     * Se desvanece y cierra; luego corre {@code despues}. Si la caja cargó muy rápido, espera a que
     * el splash lleve un momento a la vista para que no sea solo un parpadeo.
     */
    public void cerrar(Runnable despues) {
        // Reloj interno (no el de Windows): si la hora de la computadora se corrige, no cambia la espera.
        long faltan = Math.max(0, 900 - (System.nanoTime() - mostradoEn) / 1_000_000);
        FadeTransition salir = new FadeTransition(Duration.millis(200), raiz);
        salir.setDelay(Duration.millis(faltan));
        salir.setToValue(0);
        salir.setOnFinished(e -> {
            animacion.stop();
            // Fuera de la animación: ahí JavaFX no deja abrir diálogos que esperan (el aviso de error).
            Platform.runLater(() -> {
                try {
                    // Primero la ventana siguiente: si el splash se cerrara antes, JavaFX vería la
                    // app sin ventanas y la terminaría.
                    despues.run();
                } catch (RuntimeException error) {
                    LoggerFactory.getLogger(Splash.class).error("No se pudo abrir la ventana principal", error);
                    Platform.exit();
                } finally {
                    stage.close();
                }
            });
        });
        salir.play();
    }

    /** Para las pruebas: el contenido sin abrir ventana. */
    StackPane raiz() {
        return raiz;
    }
}
