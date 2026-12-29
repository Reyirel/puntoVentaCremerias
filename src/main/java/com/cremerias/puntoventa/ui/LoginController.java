package com.cremerias.puntoventa.ui;

import atlantafx.base.controls.CustomTextField;
import atlantafx.base.controls.Message;
import atlantafx.base.controls.PasswordTextField;
import atlantafx.base.util.Animations;
import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.ModoConexion;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.ResultadoLogin;
import com.cremerias.puntoventa.sync.DatosPorDecidir;
import com.cremerias.puntoventa.sync.ErrorNube;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class LoginController {

    private static final Logger log = LoggerFactory.getLogger(LoginController.class);
    /** Por debajo de este ancho se oculta el panel de marca. */
    private static final double ANCHO_MINIMO_MARCA = 920;

    private final Navegador navegador;

    @FXML private HBox raiz;
    @FXML private StackPane panelMarca;
    @FXML private Label saludo;
    @FXML private Label titulo;
    @FXML private Label subtitulo;
    @FXML private VBox personas;
    @FXML private HBox elegida;
    @FXML private Label elegidaIniciales;
    @FXML private Label elegidaNombre;
    @FXML private Label elegidaRol;
    @FXML private Button noSoyYo;
    @FXML private Button otraPersona;
    @FXML private VBox bloqueUsuario;
    @FXML private VBox bloquePassword;
    @FXML private Label ayuda;
    @FXML private VBox formulario;
    @FXML private CustomTextField campoUsuario;
    @FXML private PasswordTextField campoPassword;
    @FXML private CheckBox recordarUsuario;
    @FXML private Label avisoMayusculas;
    @FXML private Message mensajeError;
    @FXML private Button botonEntrar;
    @FXML private Button botonTema;
    @FXML private HBox barraEstado;
    private IndicadorConexion indicador;

    /** Los que ya entraron aquí; vacía la primera vez. */
    private List<Usuario> conocidas = List.of();
    /** A quien se tocó en la lista; nula si se escribe el usuario. */
    private Usuario persona;
    /** Ya se pulsó «Entrar» y se está revisando: un segundo Enter no lo repite. */
    private boolean entrando;

    public LoginController(Navegador navegador) {
        this.navegador = navegador;
    }

    @FXML
    private void initialize() {
        panelMarca.visibleProperty().bind(raiz.widthProperty().greaterThan(ANCHO_MINIMO_MARCA));
        panelMarca.managedProperty().bind(panelMarca.visibleProperty());

        configurarMostrarPassword();
        configurarAvisoMayusculas();
        actualizarIconoTema();
        indicador = new IndicadorConexion(navegador.contexto().sincronizador());
        barraEstado.getChildren().add(indicador);

        mensajeError.setVisible(false);
        mensajeError.managedProperty().bind(mensajeError.visibleProperty());
        campoUsuario.textProperty().addListener((o, a, b) -> ocultarError());
        campoPassword.passwordProperty().addListener((o, a, b) -> ocultarError());

        for (Region r : List.of(personas, elegida, otraPersona, bloqueUsuario, bloquePassword, recordarUsuario,
                botonEntrar, ayuda, subtitulo)) {
            r.managedProperty().bind(r.visibleProperty());
        }
        ponerSaludo();
        conocidas = navegador.contexto().preferencias().personasDelEquipo();
        conocidas.forEach(u -> personas.getChildren().add(tarjeta(u)));
        otraPersona.setOnAction(e -> {
            if (entrando) {
                return;
            }
            if (personas.isVisible()) {
                escribirUsuario();
            } else {
                volver();
            }
        });
        noSoyYo.setOnAction(e -> {
            if (entrando) {
                return;
            }
            if (conocidas.size() > 1) {
                elegirDeLaLista();
            } else {
                escribirUsuario();
            }
        });
        formulario.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE && !conocidas.isEmpty() && !personas.isVisible() && !entrando) {
                volver();
                e.consume();
            }
        });
        volver();

        Platform.runLater(() -> {
            enfocar();
            if (!com.cremerias.puntoventa.ui.componentes.Diseno.movimientoReducido()) {
                Animations.fadeIn(formulario, Duration.millis(180)).playFromStart();
            }
        });
    }

    // ------------------------------------------------------------------ los tres pasos

    /** Lo primero que se ve: la lista si hay varias personas; si es una sola, directo su contraseña. */
    private void volver() {
        if (conocidas.isEmpty()) {
            escribirUsuario();
        } else if (conocidas.size() == 1) {
            elegir(conocidas.getFirst());
        } else {
            elegirDeLaLista();
        }
    }

    private void elegirDeLaLista() {
        persona = null;
        acomodar("¿Quién eres?", "Toca tu nombre para entrar.", true, false);
        otraPersona.setText("No estoy en la lista");
    }

    private void elegir(Usuario u) {
        persona = u;
        elegidaIniciales.setText(u.iniciales());
        elegidaNombre.setText(u.nombreCompleto());
        elegidaRol.setText(u.rol().nombre());
        acomodar("Hola, " + u.nombreCompleto().strip().split("\\s+")[0], null, false, false);
        recordarUsuario.setSelected(true);
    }

    private void escribirUsuario() {
        persona = null;
        acomodar(conocidas.isEmpty() ? "Bienvenido" : "Entra con tu usuario",
                conocidas.isEmpty() ? "Escribe tu usuario y tu contraseña." : "La próxima vez ya sales en la lista.", false, true);
        recordarUsuario.setSelected(true);
        otraPersona.setText("Regresar");
    }

    private void acomodar(String queHacer, String detalle, boolean lista, boolean escribir) {
        titulo.setText(queHacer);
        subtitulo.setText(detalle);
        subtitulo.setVisible(detalle != null);
        personas.setVisible(lista);
        elegida.setVisible(!lista && !escribir);
        bloqueUsuario.setVisible(escribir);
        bloquePassword.setVisible(!lista);
        // Quien ya sale en la lista ya está recordado: no se le pregunta otra vez.
        recordarUsuario.setVisible(escribir);
        botonEntrar.setVisible(!lista);
        botonEntrar.setDefaultButton(!lista);
        ayuda.setVisible(!lista);
        otraPersona.setVisible(lista || escribir && !conocidas.isEmpty());
        campoPassword.setText("");
        ocultarError();
        Platform.runLater(this::enfocar);
    }

    private void enfocar() {
        if (personas.isVisible()) {
            personas.getChildren().getFirst().requestFocus();
        } else if (persona == null && campoUsuario.getText().isBlank()) {
            campoUsuario.requestFocus();
        } else {
            campoPassword.requestFocus();
        }
    }

    private Button tarjeta(Usuario u) {
        Label iniciales = new Label(u.iniciales());
        iniciales.getStyleClass().add("login-avatar");
        Label nombre = new Label(u.nombreCompleto());
        nombre.getStyleClass().add("login-persona-nombre");
        Label rol = new Label(u.rol().nombre());
        rol.getStyleClass().add("login-persona-rol");
        VBox textos = new VBox(1, nombre, rol);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        HBox fila = new HBox(14, iniciales, textos, new FontIcon("mdi2c-chevron-right"));
        fila.setAlignment(Pos.CENTER_LEFT);
        Button b = new Button(null, fila);
        fila.prefWidthProperty().bind(b.widthProperty().subtract(30));
        b.getStyleClass().add("login-persona");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAccessibleText("Entrar como " + u.nombreCompleto() + ", " + u.rol().nombre());
        b.setOnAction(e -> elegir(u));
        b.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                b.fire();
                e.consume();
            }
        });
        return b;
    }

    private void ponerSaludo() {
        LocalDateTime ahora = LocalDateTime.now();
        int hora = ahora.getHour();
        String cuando = hora < 12 ? "Buenos días" : hora < 19 ? "Buenas tardes" : "Buenas noches";
        String dia = ahora.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale.of("es", "MX")));
        saludo.setText(cuando + ", es " + dia);
    }

    private void configurarMostrarPassword() {
        FontIcon ojo = new FontIcon("mdi2e-eye-outline");
        ojo.setCursor(Cursor.HAND);
        ojo.getStyleClass().add("icono-accion");
        ojo.setOnMouseClicked(e -> {
            boolean mostrar = !campoPassword.getRevealPassword();
            campoPassword.setRevealPassword(mostrar);
            ojo.setIconLiteral(mostrar ? "mdi2e-eye-off-outline" : "mdi2e-eye-outline");
        });
        javafx.scene.control.Tooltip.install(ojo, new javafx.scene.control.Tooltip("Muestra u oculta lo que escribes"));
        campoPassword.setRight(ojo);
    }

    private void configurarAvisoMayusculas() {
        avisoMayusculas.setVisible(false);
        avisoMayusculas.managedProperty().bind(avisoMayusculas.visibleProperty());
        Runnable revisar = () -> avisoMayusculas.setVisible(campoPassword.isFocused()
                && Platform.isKeyLocked(KeyCode.CAPS).orElse(false));
        campoPassword.setOnKeyReleased(e -> revisar.run());
        campoPassword.focusedProperty().addListener((o, a, b) -> revisar.run());
    }

    @FXML
    private void onEntrar() {
        if (entrando) {
            return;
        }
        String usuario = persona != null ? persona.usuario() : campoUsuario.getText();
        String clave = campoPassword.getPassword();
        char[] password = clave.toCharArray();

        if (usuario.isBlank()) {
            mostrarError("Escribe tu usuario.");
            campoUsuario.requestFocus();
            return;
        }
        if (password.length == 0 && campoUsuario.isFocused()) {
            // Enter después del usuario pasa a la contraseña, sin regañar.
            campoPassword.requestFocus();
            return;
        }
        if (password.length == 0) {
            mostrarError("Escribe tu contraseña.");
            campoPassword.requestFocus();
            return;
        }

        AppContext contexto = navegador.contexto();
        ModoConexion modo = contexto.sincronizador().enLinea() ? ModoConexion.ONLINE : ModoConexion.OFFLINE;
        Task<Ingreso> tarea = new Task<>() {
            @Override
            protected Ingreso call() {
                // iniciarSesion borra la contraseña al terminar: la nube necesita su propia copia.
                char[] paraLaNube = contexto.porConectarALaNube() ? password.clone() : new char[0];
                try {
                    ResultadoLogin local = contexto.auth().iniciarSesion(usuario, password, modo);
                    if (local instanceof ResultadoLogin.Rechazado rechazado && contexto.porConectarALaNube()) {
                        updateMessage("Conectando con la nube…");
                        return entrarConLaNube(contexto, usuario, paraLaNube, rechazado, null);
                    }
                    if (local instanceof ResultadoLogin.Exitoso && contexto.porConectarALaNube()
                            && contexto.sincronizador().enLinea()) {
                        // Entró con los datos de esta computadora, pero la caja no está conectada:
                        // si el usuario también existe en la nube, la conecta ahora. Si no se puede
                        // (sin internet, usuario solo local), entra normal y se queda en local.
                        updateMessage("Conectando con la nube…");
                        Ingreso conNube = conectarSiSePuede(contexto, usuario, paraLaNube, local, null);
                        if (conNube != null) {
                            return conNube;
                        }
                    }
                    return new Ingreso(contexto, local, null);
                } finally {
                    Arrays.fill(paraLaNube, '\0');
                }
            }
        };
        tarea.messageProperty().addListener((o, a, mensaje) -> {
            if (!mensaje.isBlank()) {
                botonEntrar.setText(mensaje);
            }
        });
        java.util.function.Consumer<Ingreso> terminar = i -> alTerminar(i, () -> {
            if (i.resultado() instanceof ResultadoLogin.Exitoso ok
                    && ok.sesion().usuario().rol() == com.cremerias.puntoventa.model.Rol.ADMINISTRADOR) {
                com.cremerias.puntoventa.ui.admin.ConexionNube.alEntrar(i.contexto(), usuario, clave);
            }
        });
        tarea.setOnSucceeded(e -> {
            Ingreso i = tarea.getValue();
            if (i.decidir() == null || !i.decidir().administrador()) {
                terminar.accept(i);
                return;
            }
            // La nube lo aceptó, pero antes tiene que decir qué hacer con los datos de esta computadora.
            com.cremerias.puntoventa.ui.componentes.EleccionDatosNube.mostrar(navegador.dialogos(), i.decidir(),
                    conservar -> i.resultado() instanceof ResultadoLogin.Rechazado r
                            ? entrarConLaNube(contexto, usuario, clave.toCharArray(), r, conservar)
                            : conectarOSeguir(contexto, usuario, clave.toCharArray(), i.resultado(), conservar),
                    terminar, () -> terminar.accept(i));
        });
        tarea.setOnFailed(e -> {
            log.error("Error al iniciar sesión", tarea.getException());
            ocupado(false);
            mostrarError(com.cremerias.puntoventa.ui.componentes.Errores.esDelDisco(tarea.getException())
                    ? com.cremerias.puntoventa.ui.componentes.Errores.mensaje(tarea.getException())
                    : "No se pudieron leer los datos de esta caja. Ciérrala, vuelve a abrirla e inténtalo de nuevo.");
        });

        ocupado(true);
        Thread hilo = new Thread(tarea, "login");
        hilo.setDaemon(true);
        hilo.start();
    }

    /**
     * Esta computadora no está conectada a la nube y el usuario no entró con los datos locales: si
     * es un usuario de la nube, se conecta la caja (trae usuarios, catálogo y existencias) y
     * entra con los datos recién bajados.
     */
    private static Ingreso entrarConLaNube(AppContext contexto, String usuario, char[] password,
                                           ResultadoLogin.Rechazado local, Boolean conservar) {
        AppContext nuevo;
        try {
            nuevo = contexto.conectarALaNube(usuario, password, conservar);
        } catch (DatosPorDecidir e) {
            return new Ingreso(contexto, local, e.getMessage(), e);
        } catch (ErrorNube e) {
            // Si tampoco sirven en la nube, el aviso de la caja es el que aplica.
            return new Ingreso(contexto, local, e.estado() == 401
                    ? "Ese usuario no está en esta computadora ni en la nube, o la contraseña no coincide. Si se"
                            + " creó en otra computadora, esa tiene que estar conectada a la nube para que suba."
                    : e.getMessage());
        } catch (IOException e) {
            log.warn("No se pudo conectar la caja a la nube", e);
            return new Ingreso(contexto, local, "Esta computadora todavía no está conectada a la nube y no se pudo"
                    + " llegar a ella. Revisa el internet: la primera vez se necesita para traer los usuarios.");
        } catch (RuntimeException e) {
            log.error("La caja se conectó a la nube, pero no se pudieron preparar los datos", e);
            return new Ingreso(contexto, local, "La caja se conectó a la nube, pero no se pudieron preparar los datos ("
                    + e.getMessage() + "). Cierra la app y vuelve a abrirla.");
        }
        return new Ingreso(nuevo, nuevo.auth().iniciarSesion(usuario, password, ModoConexion.ONLINE), null);
    }

    /**
     * La caja no está conectada y el usuario ya entró en local: intenta conectarla con el mismo
     * usuario. Devuelve el ingreso con la caja ya conectada, o {@code null} si no se pudo y debe
     * seguir con el ingreso local (sin avisar: la caja trabaja igual sin nube).
     */
    private static Ingreso conectarSiSePuede(AppContext contexto, String usuario, char[] password, ResultadoLogin local,
                                             Boolean conservar) {
        AppContext nuevo;
        try {
            nuevo = contexto.conectarALaNube(usuario, password, conservar);
        } catch (DatosPorDecidir e) {
            return new Ingreso(contexto, local, "Entraste, pero sin conectar a la nube. " + e.getMessage(), e);
        } catch (ErrorNube e) {
            // Entra con los datos de esta computadora, pero se avisa por qué no quedó conectada.
            log.info("La caja sigue sin conectar a la nube: {}", e.getMessage());
            String motivo = e.estado() == 401
                    ? "en la nube ese usuario no existe o su contraseña es distinta. Entra con un usuario y"
                            + " contraseña de la nube para conectarla."
                    : e.getMessage();
            return new Ingreso(contexto, local, "Entraste, pero esta computadora no se pudo conectar a la nube: " + motivo);
        } catch (IOException e) {
            log.info("La caja sigue sin conectar a la nube: no se pudo llegar a Supabase ({})", e.getMessage());
            return null;
        } catch (RuntimeException e) {
            // La caja ya cambió de cuenta y cerró sus datos: no se puede seguir con el ingreso local.
            log.error("La caja se conectó a la nube, pero no se pudieron preparar los datos", e);
            return new Ingreso(contexto, new ResultadoLogin.Rechazado(ResultadoLogin.Motivo.DATOS_INCOMPLETOS,
                    "La caja se conectó a la nube, pero no se pudieron preparar los datos (" + e.getMessage()
                            + "). Cierra la app y vuelve a abrirla.", null), null);
        }
        return new Ingreso(nuevo, nuevo.auth().iniciarSesion(usuario, password, ModoConexion.ONLINE), null);
    }

    /** Lo mismo ya con la decisión tomada: si se fue el internet, entra con los datos de esta computadora. */
    private static Ingreso conectarOSeguir(AppContext contexto, String usuario, char[] password, ResultadoLogin local,
                                           Boolean conservar) {
        Ingreso i = conectarSiSePuede(contexto, usuario, password, local, conservar);
        return i != null ? i : new Ingreso(contexto, local, "Entraste, pero no hay internet para conectar esta computadora.");
    }

    private void alTerminar(Ingreso ingreso, Runnable yaAdentro) {
        boolean recienConectada = ingreso.contexto() != navegador.contexto();
        if (recienConectada) {
            // La caja se acaba de conectar a la nube: todo sigue con los servicios nuevos.
            navegador.cambiarContexto(ingreso.contexto());
            IndicadorConexion nuevo = new IndicadorConexion(ingreso.contexto().sincronizador());
            barraEstado.getChildren().set(barraEstado.getChildren().indexOf(indicador), nuevo);
            indicador = nuevo;
        }
        switch (ingreso.resultado()) {
            case ResultadoLogin.Exitoso exitoso -> {
                navegador.contexto().preferencias().recordarPersona(exitoso.sesion().usuario().id(), recordarUsuario.isSelected());
                navegador.entrar(exitoso.sesion(), panelMarca, () -> {
                    yaAdentro.run();
                    if (ingreso.aviso() != null) {
                        navegador.avisos().info(ingreso.aviso());
                    }
                    if (recienConectada) {
                        navegador.avisos().info("Esta computadora quedó conectada a la nube. Si sus datos se cambiaron"
                                + " por los de la nube, los que tenía quedaron en una copia en la carpeta «reserva».");
                    }
                });
            }
            case ResultadoLogin.Rechazado rechazado -> {
                ocupado(false);
                if (rechazado.bloqueoId() != null) {
                    // El administrador o el supervisor lo ve en segundos, no en la siguiente revisión.
                    navegador.contexto().sincronizador().revisarAhora();
                }
                // Primero se limpia: al cambiar el campo se oculta el error.
                campoPassword.setText("");
                mostrarError(ingreso.aviso() != null ? ingreso.aviso() : rechazado.mensaje());
                campoPassword.requestFocus();
            }
        }
    }

    /** Resultado de entrar; el contexto es otro si la caja se acaba de conectar a la nube. */
    private record Ingreso(AppContext contexto, ResultadoLogin resultado, String aviso, DatosPorDecidir decidir) {

        Ingreso(AppContext contexto, ResultadoLogin resultado, String aviso) {
            this(contexto, resultado, aviso, null);
        }
    }

    @FXML
    private void onAlternarTema() {
        navegador.alternarTema();
        actualizarIconoTema();
    }

    private void actualizarIconoTema() {
        FontIcon icono = new FontIcon(navegador.temaOscuro() ? "mdi2w-white-balance-sunny" : "mdi2w-weather-night");
        botonTema.setGraphic(icono);
    }

    private void ocupado(boolean ocupado) {
        // No se apaga la pantalla entera: parpadeaba en gris y se perdía el lugar donde se escribía.
        entrando = ocupado;
        formulario.setMouseTransparent(ocupado);
        campoUsuario.setEditable(!ocupado);
        campoPassword.setEditable(!ocupado);
        if (ocupado) {
            ProgressIndicator progreso = new ProgressIndicator();
            progreso.setPrefSize(18, 18);
            progreso.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            botonEntrar.setGraphic(progreso);
            botonEntrar.setText("Entrando…");
        } else {
            botonEntrar.setGraphic(new FontIcon("mdi2l-login"));
            botonEntrar.setText("Entrar");
        }
    }

    private void mostrarError(String texto) {
        mensajeError.setDescription(texto);
        if (!mensajeError.isVisible()) {
            mensajeError.setVisible(true);
            Animations.fadeIn(mensajeError, Duration.millis(200)).playFromStart();
        }
        Animations.shakeX(formulario, 6).playFromStart();
    }

    private void ocultarError() {
        mensajeError.setVisible(false);
    }
}
