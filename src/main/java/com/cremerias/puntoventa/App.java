package com.cremerias.puntoventa;

import com.cremerias.puntoventa.ui.Fuentes;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.config.AppPaths;
import com.cremerias.puntoventa.config.InstanciaUnica;
import com.cremerias.puntoventa.ui.Splash;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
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
        iniciar(stage);
    }

    private void iniciar(Stage stage) {
        // Mientras la caja prepara su base (migraciones, respaldo), se ve el splash.
        Splash splash = new Splash();
        splash.mostrar();
        Thread hilo = new Thread(() -> {
            try {
                AppContext listo = AppContext.iniciar();
                Platform.runLater(() -> {
                    contexto = listo;
                    splash.cerrar(() -> abrir(stage));
                });
            } catch (Throwable e) {
                // También errores graves (una librería que no carga): nunca dejar el splash a la vista sin salida.
                log.error("No se pudo iniciar la aplicación", e);
                Platform.runLater(() -> splash.quitar(() -> fallo(stage, e)));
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
        if (PrepararArranque.pedido()) {
            PrepararArranque.correr(navegador, contexto);
            return;
        }
        if (respaldoPuesto == null) {
            respaldoPuesto = AppContext.respaldoTerminado();
        }
        if (respaldoPuesto != null) {
            avisarRespaldoPuesto(stage, respaldoPuesto);
            respaldoPuesto = null;
        }
    }

    /** De cuándo es el respaldo que se acaba de poner, para decirlo al abrir. */
    private java.time.LocalDateTime respaldoPuesto;

    private static void avisarRespaldoPuesto(Stage stage, java.time.LocalDateTime fecha) {
        String cuando = fecha.format(java.time.format.DateTimeFormatter.ofPattern("d 'de' MMMM, HH:mm",
                java.util.Locale.of("es", "MX")));
        Alert alerta = new Alert(Alert.AlertType.INFORMATION, "Lo que ya estaba en la nube regresa solo cuando haya internet.\n\n"
                + "Cuando diga «En línea», compara tus tickets de después de esa hora con las ventas. Lo que no aparezca no "
                + "alcanzó a subir: avísale al administrador antes de hacer el corte.");
        alerta.initOwner(stage);
        alerta.setTitle("Respaldo puesto");
        alerta.setHeaderText("La caja quedó como estaba el " + cuando);
        alerta.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        alerta.show();
    }

    private void fallo(Stage stage, Throwable e) {
        if (com.cremerias.puntoventa.db.Respaldos.estaDanada(e)) {
            ofrecerRespaldo(stage, "Se dañó el archivo donde la caja guarda sus datos", "Puede pasar si se fue la luz o falló "
                    + "el disco.\n\nEl sistema guarda un respaldo cada día. Al usarlo, lo que se hizo después de ese respaldo y "
                    + "no alcanzó a subir a la nube no va a aparecer. El archivo dañado se guarda aparte, por si se puede "
                    + "rescatar.", e instanceof com.cremerias.puntoventa.db.Respaldos.DanoParcial);
            return;
        }
        if (e instanceof com.cremerias.puntoventa.db.Respaldos.FaltaBase) {
            ofrecerRespaldo(stage, "Falta el archivo donde la caja guarda sus datos", "Pudo borrarse, moverse o quedar a medias "
                    + "al poner un respaldo.\n\nHay un respaldo guardado. Al usarlo, lo que se hizo después de ese respaldo y no "
                    + "alcanzó a subir a la nube no va a aparecer.", false);
            return;
        }
        fallo(e);
    }

    /** El archivo de la caja se dañó o falta: con un botón se pone el último respaldo y se sigue trabajando. */
    private void ofrecerRespaldo(Stage stage, String titulo, String texto, boolean todaviaAbre) {
        ButtonType poner = new ButtonType("Usar el último respaldo", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        ButtonType salir = new ButtonType("Cerrar", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alerta = new Alert(Alert.AlertType.WARNING, texto, poner, salir);
        ButtonType seguir = new ButtonType("Seguir por ahora", javafx.scene.control.ButtonBar.ButtonData.OTHER);
        if (todaviaAbre) {
            alerta.setContentText(alerta.getContentText() + "\n\nLa caja todavía abre. Si hay ventas sin subir, elige «Seguir por ahora», "
                    + "conéctala a internet hasta que diga «En línea» y al volver a abrirla usa el respaldo. No la dejes así "
                    + "varios días: mientras esté dañada no se hacen respaldos.");
            alerta.getButtonTypes().add(1, seguir);
        }
        alerta.setHeaderText(titulo);
        alerta.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        ButtonType elegido = alerta.showAndWait().orElse(salir);
        if (elegido == seguir) {
            AppContext.seguirConDano();
            iniciar(stage);
            return;
        }
        if (elegido != poner) {
            Platform.exit();
            return;
        }
        try {
            var fecha = com.cremerias.puntoventa.db.Respaldos.restaurar(AppPaths.baseDeDatos(), AppPaths.respaldos());
            if (fecha.isEmpty()) {
                fallo(new IllegalStateException("No hay ningún respaldo que sirva. No borres nada y pide ayuda: el archivo está en "
                        + AppPaths.home() + "."));
                return;
            }
            respaldoPuesto = fecha.get();
            iniciar(stage);
        } catch (Exception x) {
            log.error("No se pudo poner el respaldo", x);
            fallo(x);
        }
    }

    private static void fallo(Throwable e) {
        Alert alerta = new Alert(Alert.AlertType.ERROR,
                "No se pudieron preparar los datos de la caja.\n\n"
                + com.cremerias.puntoventa.ui.componentes.Errores.mensaje(e));
        alerta.setHeaderText("Error al iniciar el punto de venta");
        alerta.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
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
        // La hora de las tiendas, la misma que usa la nube: con otra zona en Windows cambiaban los horarios y los cortes.
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Mexico_City"));
        launch();
    }
}
