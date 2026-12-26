package com.cremerias.puntoventa;

import com.cremerias.puntoventa.ui.Fuentes;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.config.AppPaths;
import com.cremerias.puntoventa.config.InstanciaUnica;
import com.cremerias.puntoventa.ui.Splash;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class App extends Application {

    private static final Logger log = LoggerFactory.getLogger(App.class);

    private AppContext contexto;
    private Navegador navegador;

    private static javafx.application.HostServices servicios;

    /** Abre un enlace en el navegador del equipo (mapa, foto de un chequeo, descarga). */
    public static void abrirEnlace(String url) {
        if (servicios != null && url != null && !url.isBlank()) {
            servicios.showDocument(url);
        }
    }

    @Override
    public void start(Stage stage) {
        // Una sola caja por computadora: si ya está abierta, se pone al frente y esta se cierra.
        if (!InstanciaUnica.apartar(AppPaths.home(), () -> Platform.runLater(() -> alFrente(stage)))) {
            log.info("La caja ya estaba abierta; se trajo al frente");
            Platform.exit();
            return;
        }
        servicios = getHostServices();
        Fuentes.cargar();
        cargarIcono(stage);
        // Mientras la caja prepara su base (migraciones, respaldo), se ve el splash con su animación.
        Splash splash = new Splash();
        splash.mostrar();
        Thread hilo = new Thread(() -> {
            try {
                AppContext listo = AppContext.iniciar();
                Platform.runLater(() -> {
                    contexto = listo;
                    splash.setEstado("Listo");
                    splash.cerrar(() -> abrir(stage));
                });
            } catch (Throwable e) {
                // También errores graves (una librería que no carga): nunca dejar el splash a la vista sin salida.
                log.error("No se pudo iniciar la aplicación", e);
                Platform.runLater(() -> splash.cerrar(() -> fallo(e)));
            }
        }, "inicio");
        // No es de fondo: si se cierra la app, primero termina de preparar la base (respaldo incluido).
        hilo.setDaemon(false);
        hilo.start();
    }

    private void abrir(Stage stage) {
        navegador = new Navegador(stage, contexto);
        navegador.avisarFallas();
        stage.setMinWidth(760);
        stage.setMinHeight(620);
        stage.setOnCloseRequest(e -> {
            // Cerrar la ventana también cuenta como salida.
            if (!navegador.avisarCierre(stage::hide)) {
                e.consume();
            }
        });
        navegador.mostrarLogin();
        stage.centerOnScreen();
        stage.show();
    }

    private static void fallo(Throwable e) {
        Alert alerta = new Alert(Alert.AlertType.ERROR,
                "No se pudo preparar la base de datos de la caja.\n\n" + e.getMessage());
        alerta.setHeaderText("Error al iniciar el punto de venta");
        alerta.showAndWait();
        Platform.exit();
    }

    /** Trae la ventana al frente cuando alguien intenta abrir la caja otra vez. */
    private static void alFrente(Stage stage) {
        if (!stage.isShowing()) {
            return;
        }
        stage.setIconified(false);
        stage.toFront();
        stage.requestFocus();
        // Windows a veces no deja robar el foco: un instante "siempre encima" la hace visible.
        stage.setAlwaysOnTop(true);
        stage.setAlwaysOnTop(false);
    }

    @Override
    public void stop() {
        InstanciaUnica.soltar();
        // Al conectar la caja a la nube el navegador pasa a un contexto nuevo.
        AppContext actual = navegador != null ? navegador.contexto() : contexto;
        if (actual != null) {
            actual.close();
        }
    }

    public static void main(String[] args) {
        launch();
    }

    /** Ícono de la ventana y la barra de tareas (en lugar del genérico de Java). */
    private static void cargarIcono(Stage stage) {
        for (int tam : new int[] {16, 24, 32, 48, 64, 128, 256}) {
            var in = App.class.getResourceAsStream("/com/cremerias/puntoventa/icons/icon-" + tam + ".png");
            if (in != null) {
                stage.getIcons().add(new Image(in));
            }
        }
    }
}
