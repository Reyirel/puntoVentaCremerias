package com.cremerias.puntoventa.ui.tutorial;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.tutorial.VideosGuia.Video;
import javafx.animation.PauseTransition;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Un video de «Guías», dentro de la misma caja y sin internet. Al cerrar la ventana se calla. */
final class VentanaVideo {

    private static final Logger LOG = LoggerFactory.getLogger(VentanaVideo.class);
    /** Lo que no es video: encabezado, botones, los controles y el margen de la ventana. */
    private static final double ALTO_RESTO = 262;
    private static final double ANCHO_RESTO = 96;
    private static final double ANCHO_MAXIMO = 1280;
    private static final int INTENTOS = 12;

    private final Dialogos dialogos;
    private final Dialogo d;
    private final Video video;
    private final Consumer<Video> visto;
    private final StackPane marco = new StackPane();
    private final Label aviso = new Label("Abriendo el video…");
    private final Button seguir = new Button();
    private final Button sonido = new Button();
    private final Slider avance = new Slider(0, 1, 0);
    private final Label tiempo = new Label();
    private final Button grande = new Button();
    private MediaPlayer reproductor;
    /** Una sola: con dos vistas del mismo video, JavaFX falla al soltarlo y se queda sonando. */
    private MediaView vista;
    private Stage pantalla;
    private boolean termino;
    private boolean cerrada;

    /** @param lista vuelve a la lista de videos; {@code visto} avisa que se vio hasta el final */
    static void mostrar(Dialogos dialogos, Rol rol, Video video, Runnable lista, Consumer<Video> visto) {
        new VentanaVideo(dialogos, rol, video, lista, visto);
    }

    private VentanaVideo(Dialogos dialogos, Rol rol, Video video, Runnable lista, Consumer<Video> visto) {
        this.dialogos = dialogos;
        this.video = video;
        this.visto = visto;
        d = new Dialogo(video.titulo(), null, "mdi2p-play-circle-outline", Dialogo.Tono.ACENTO);

        Region raiz = dialogos.raiz();
        DoubleBinding ancho = Bindings.createDoubleBinding(() -> Math.clamp(
                Math.min(raiz.getWidth() - ANCHO_RESTO, (raiz.getHeight() - ALTO_RESTO) * 16 / 9), 320, ANCHO_MAXIMO),
                raiz.widthProperty(), raiz.heightProperty());
        marco.getStyleClass().add("video-marco");
        marco.getChildren().add(aviso);
        marco.prefWidthProperty().bind(ancho);
        marco.maxWidthProperty().bind(ancho);
        marco.prefHeightProperty().bind(ancho.multiply(9 / 16.0));
        marco.minHeightProperty().bind(marco.prefHeightProperty());
        d.prefWidthProperty().bind(ancho.add(48));

        seguir.getStyleClass().addAll("flat", "boton-icono");
        sonido.getStyleClass().addAll("flat", "boton-icono");
        seguir.setOnAction(e -> alternar());
        sonido.setOnAction(e -> {
            reproductor.setMute(!reproductor.isMute());
            pintarSonido();
        });
        grande.getStyleClass().addAll("flat", "boton-icono");
        grande.setOnAction(e -> verEnGrande());
        pintar(grande, "mdi2f-fullscreen", "Ver en grande");
        avance.setAccessibleText("Avance del video");
        HBox.setHgrow(avance, Priority.ALWAYS);
        tiempo.getStyleClass().add("guia-estado");
        tiempo.setMinWidth(Region.USE_PREF_SIZE);
        tiempo.setText("0:00 / " + video.duracion());
        HBox controles = new HBox(8, seguir, avance, tiempo, sonido, grande);
        controles.setAlignment(Pos.CENTER_LEFT);
        pintar(seguir, "mdi2p-pause", "Pausar");
        pintar(sonido, "mdi2v-volume-high", "Quitar el sonido");
        controles.setDisable(true);

        VBox todo = new VBox(8, marco, controles);
        todo.setAlignment(Pos.TOP_CENTER);
        d.setContenido(todo);
        d.agregarBoton("Ver los videos", "mdi2f-format-list-bulleted", () -> cambiar(lista), "flat");
        d.separarBotones();
        d.agregarBoton("Cerrar", null, d::cerrar);
        Video sigue = VideosGuia.siguiente(video, rol);
        if (sigue != null) {
            d.agregarBoton("Sigue: " + sigue.titulo(), "mdi2s-skip-next", () -> cambiar(() ->
                    mostrar(dialogos, rol, sigue, lista, visto)));
        }
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(seguir);
        // También al cerrar sesión: nada sigue sonando detrás de otra pantalla.
        d.sceneProperty().addListener((o, a, escena) -> {
            if (escena == null) {
                callar();
            }
        });
        dialogos.mostrar(d);
        Cargador.ejecutar(() -> VideosGuia.archivo(video), archivo -> abrir(archivo, controles, 1), e -> {
            LOG.warn("No se pudo preparar el video {}", video.numero(), e);
            aviso.setText("No se pudo abrir el video. Revisa que haya espacio en la computadora.");
        });
    }

    private void cambiar(Runnable a) {
        if (reproductor != null) {
            reproductor.pause();
        }
        d.cerrar();
        dialogos.cuandoNoHayaAbiertos(a);
    }

    private void callar() {
        cerrada = true;
        if (pantalla != null) {
            pantalla.close();
        }
        if (reproductor != null) {
            reproductor.dispose();
            reproductor = null;
        }
    }

    private void abrir(Path archivo, HBox controles, int intento) {
        if (cerrada) {
            return;
        }
        try {
            reproductor = new MediaPlayer(new Media(archivo.toUri().toString()));
        } catch (Exception | LinkageError e) {
            noSePuede(archivo, controles, e);
            return;
        }
        MediaPlayer r = reproductor;
        r.setOnError(() -> {
            if (cerrada || r != reproductor) {
                return;
            }
            // El reproductor de Java a veces dice que no sirve (medido: 0 a 9 de cada 100) y al abrirlo otra vez lo muestra.
            if (vista == null && intento < INTENTOS) {
                LOG.debug("El video {} no abrió a la {}: se intenta otra vez", video.numero(), intento);
                reproductor = null;
                r.dispose();
                PauseTransition espera = new PauseTransition(Duration.millis(Math.min(150 * intento, 450)));
                espera.setOnFinished(x -> abrir(archivo, controles, intento + 1));
                espera.play();
                return;
            }
            noSePuede(archivo, controles, r.getError());
        });
        r.setOnReady(() -> {
            vista = new MediaView(r);
            vista.setPreserveRatio(true);
            vista.setOnMouseClicked(e -> alternar());
            ponerEn(marco);
            avance.setMax(r.getTotalDuration().toSeconds());
            controles.setDisable(false);
            // Solo cuando la mueve la persona: al avanzar sola trae el mismo tiempo que el video.
            avance.valueProperty().addListener((o, a, v) -> {
                if (reproductor != null && Math.abs(v.doubleValue() - r.getCurrentTime().toSeconds()) > 0.6) {
                    termino = false;
                    r.seek(Duration.seconds(v.doubleValue()));
                    pintarSeguir();
                }
            });
            seguir.requestFocus();
            r.play();
        });
        r.currentTimeProperty().addListener((o, a, t) -> {
            if (!avance.isValueChanging()) {
                avance.setValue(t.toSeconds());
            }
            tiempo.setText(VideosGuia.tiempo(t.toSeconds()) + " / " + video.duracion());
        });
        r.statusProperty().addListener((o, a, s) -> pintarSeguir());
        r.setOnEndOfMedia(() -> {
            termino = true;
            r.pause();
            pintarSeguir();
            visto.accept(video);
            if (pantalla != null) {
                pantalla.close();
            }
        });
    }

    private void ponerEn(StackPane lugar) {
        lugar.getChildren().setAll(vista);
        vista.fitWidthProperty().bind(lugar.widthProperty());
        vista.fitHeightProperty().bind(lugar.heightProperty());
    }

    /** Ocupa toda la ventana de la caja: en una pantalla chica la letra del video se lee bien. */
    private void verEnGrande() {
        Window caja = d.getScene().getWindow();
        if (pantalla != null) {
            return;
        }
        Label salir = new Label("Esc para salir");
        salir.getStyleClass().add("video-salir");
        StackPane todo = new StackPane();
        StackPane.setAlignment(salir, Pos.TOP_RIGHT);
        StackPane.setMargin(salir, new Insets(16));
        Scene escena = new Scene(todo, Color.BLACK);
        escena.getStylesheets().setAll(d.getScene().getStylesheets());
        todo.getStyleClass().add("video-grande");
        ponerEn(todo);
        todo.getChildren().add(salir);
        pantalla = new Stage(StageStyle.UNDECORATED);
        pantalla.initOwner(caja);
        pantalla.initModality(Modality.WINDOW_MODAL);
        pantalla.setTitle(video.titulo());
        pantalla.setX(caja.getX());
        pantalla.setY(caja.getY());
        pantalla.setWidth(caja.getWidth());
        pantalla.setHeight(caja.getHeight());
        pantalla.setScene(escena);
        Stage esta = pantalla;
        salir.setOnMouseClicked(e -> esta.close());
        escena.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                esta.close();
            } else if (e.getCode() == KeyCode.SPACE) {
                alternar();
            }
            e.consume();
        });
        // Al terminar regresa sola a la ventana, donde está «Sigue».
        esta.setOnHidden(e -> {
            pantalla = null;
            ponerEn(marco);
        });
        esta.show();
    }

    private void alternar() {
        if (reproductor == null) {
            return;
        }
        if (termino) {
            termino = false;
            reproductor.seek(Duration.ZERO);
            reproductor.play();
        } else if (reproductor.getStatus() == MediaPlayer.Status.PLAYING) {
            reproductor.pause();
        } else {
            reproductor.play();
        }
        pintarSeguir();
    }

    private void pintarSeguir() {
        if (termino) {
            pintar(seguir, "mdi2r-replay", "Verlo otra vez");
        } else if (reproductor != null && reproductor.getStatus() == MediaPlayer.Status.PLAYING) {
            pintar(seguir, "mdi2p-pause", "Pausar");
        } else {
            pintar(seguir, "mdi2p-play", "Seguir");
        }
    }

    private void pintarSonido() {
        boolean callado = reproductor.isMute();
        pintar(sonido, callado ? "mdi2v-volume-off" : "mdi2v-volume-high", callado ? "Poner el sonido" : "Quitar el sonido");
    }

    private static void pintar(Button b, String icono, String que) {
        b.setGraphic(new FontIcon(icono));
        b.setAccessibleText(que);
        b.setTooltip(new Tooltip(que));
    }

    /** Hay Windows que no traen con qué verlo aquí dentro: se ofrece abrirlo con su propio reproductor. */
    private void noSePuede(Path archivo, HBox controles, Throwable e) {
        LOG.warn("No se pudo ver el video {} dentro de la caja", video.numero(), e);
        controles.setDisable(true);
        aviso.setText("Esta computadora no puede mostrar el video aquí.");
        Button fuera = new Button("Abrirlo con Windows", new FontIcon("mdi2o-open-in-new"));
        fuera.setOnAction(x -> {
            try {
                new ProcessBuilder(BarraHerramientas.ordenAbrir(System.getProperty("os.name", ""), archivo.toString())).start();
                visto.accept(video);
            } catch (IOException ex) {
                d.mostrarError("No se pudo abrir el video en esta computadora.");
            }
        });
        VBox caja = new VBox(12, aviso, fuera);
        caja.setAlignment(Pos.CENTER);
        marco.getChildren().setAll(caja);
    }
}
