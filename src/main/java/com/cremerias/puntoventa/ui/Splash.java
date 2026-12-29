package com.cremerias.puntoventa.ui;

import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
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

/**
 * Lo primero que se ve mientras la caja prepara sus datos: la marca sobre naranja, igual que en las apps del teléfono, y
 * una sola cosa que se mueve. El texto sale solo si tarda.
 */
public final class Splash {

    static final double ANCHO = 420;
    private static final double ANCHO_BARRA = 150;
    /** Lo menos que se queda a la vista, para que no sea solo un parpadeo. */
    private static final long MINIMO_MS = 500;

    private final Stage stage;
    private final StackPane raiz;
    private final Label estado;
    private final Timeline barra;
    private final Timeline siTarda;
    private long mostradoEn;

    public Splash() {
        FontIcon logo = new FontIcon("mdi2c-cheese");
        logo.setIconSize(76);
        logo.setStyle(logo.getStyle() + ";-fx-icon-size: 76px;");
        logo.getStyleClass().add("splash-logo");

        Label nombre = new Label("Cremería");
        nombre.getStyleClass().add("splash-nombre");
        Label lema = new Label("Punto de venta");
        lema.getStyleClass().add("splash-lema");

        double relleno = ANCHO_BARRA * 0.4;
        Region avance = new Region();
        avance.getStyleClass().add("splash-barra-relleno");
        avance.setManaged(false);
        avance.resize(relleno, 3);
        avance.setTranslateX(-relleno);
        Pane riel = new Pane(avance);
        riel.getStyleClass().add("splash-barra");
        riel.setPrefSize(ANCHO_BARRA, 3);
        riel.setMaxSize(ANCHO_BARRA, 3);
        riel.setClip(new Rectangle(ANCHO_BARRA, 3));

        // Siempre ocupa su lugar: al salir el texto no se mueve lo demás.
        estado = new Label("Preparando la caja…");
        estado.getStyleClass().add("splash-estado");
        estado.setOpacity(0);

        VBox tarjeta = new VBox(logo, nombre, lema, riel, estado);
        tarjeta.getStyleClass().add("splash");
        tarjeta.setAlignment(Pos.CENTER);
        tarjeta.setPrefWidth(ANCHO);
        tarjeta.setMaxSize(ANCHO, Region.USE_PREF_SIZE);
        VBox.setMargin(nombre, new Insets(12, 0, 0, 0));
        VBox.setMargin(riel, new Insets(26, 0, 0, 0));
        VBox.setMargin(estado, new Insets(14, 0, 0, 0));

        raiz = new StackPane(tarjeta);
        raiz.getStyleClass().add("splash-raiz");
        raiz.setAccessibleText("Cremería, punto de venta. Preparando la caja.");

        barra = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(avance.translateXProperty(), -relleno)),
                new KeyFrame(Duration.millis(1300), new KeyValue(avance.translateXProperty(), ANCHO_BARRA, Interpolator.EASE_BOTH)));
        barra.setCycleCount(Animation.INDEFINITE);
        siTarda = new Timeline(
                new KeyFrame(Duration.millis(1500), new KeyValue(estado.opacityProperty(), 0)),
                new KeyFrame(Duration.millis(1800), new KeyValue(estado.opacityProperty(), 1)),
                new KeyFrame(Duration.seconds(10), e -> estado.setText("Sigue trabajando. No apagues la computadora.")));

        stage = new Stage(StageStyle.TRANSPARENT);
        Scene escena = new Scene(raiz, Color.TRANSPARENT);
        Temas.aplicar(escena, false);
        raiz.setStyle("-fx-background-color: transparent;");
        stage.setScene(escena);
        stage.setTitle("Cremería");
        // No se cierra a la mitad: la caja puede estar haciendo su respaldo o bajando datos de la nube.
        stage.setOnCloseRequest(javafx.event.Event::consume);
    }

    public void mostrar() {
        raiz.setOpacity(0);
        stage.show();
        stage.centerOnScreen();
        mostradoEn = System.nanoTime();
        barra.play();
        siTarda.play();
        FadeTransition entrar = new FadeTransition(Duration.millis(160), raiz);
        entrar.setToValue(1);
        entrar.play();
    }

    /**
     * Abre lo que sigue y quita el splash. La marca se queda a la vista hasta que la ventana ya está puesta: antes se
     * desvanecía primero y quedaba un hueco sin nada.
     */
    public void cerrar(Runnable despues) {
        terminar(despues, false);
    }

    /** Se quita antes de seguir: para un aviso que espera respuesta y no debe salir encima de la marca. */
    public void quitar(Runnable despues) {
        terminar(despues, true);
    }

    private void terminar(Runnable despues, boolean ocultarAntes) {
        // Reloj interno (no el de Windows): si la hora de la computadora se corrige, no cambia la espera.
        long faltan = Math.max(1, MINIMO_MS - (System.nanoTime() - mostradoEn) / 1_000_000);
        PauseTransition espera = new PauseTransition(Duration.millis(faltan));
        // Fuera de la animación: ahí JavaFX no deja abrir diálogos que esperan (el aviso de error).
        espera.setOnFinished(e -> Platform.runLater(() -> {
            if (ocultarAntes) {
                raiz.setOpacity(0);
            }
            try {
                // Primero la ventana siguiente: si el splash se cerrara antes, JavaFX vería la
                // app sin ventanas y la terminaría.
                despues.run();
            } catch (RuntimeException error) {
                LoggerFactory.getLogger(Splash.class).error("No se pudo abrir la ventana principal", error);
                Platform.exit();
            } finally {
                barra.stop();
                siTarda.stop();
                stage.close();
            }
        }));
        espera.play();
    }

    /** Para las pruebas: el contenido sin abrir ventana. */
    StackPane raiz() {
        return raiz;
    }
}
