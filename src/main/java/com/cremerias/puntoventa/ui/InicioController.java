package com.cremerias.puntoventa.ui;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.ui.componentes.MenuLateral;
import com.cremerias.puntoventa.ui.tutorial.Tutorial;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Marco común después de iniciar sesión: barra superior con la ubicación, la conexión y el menú de
 * usuario (tema, animaciones y cerrar sesión), y al centro la pantalla propia de cada rol. Si el rol
 * tiene menú lateral, va a la izquierda a toda la altura y la barra muestra la ruta actual.
 */
public class InicioController {

    private final Navegador navegador;

    @FXML private StackPane lateral;
    @FXML private HBox ruta;
    @FXML private Label rutaGrupo;
    @FXML private Label rutaPagina;
    @FXML private HBox marca;
    @FXML private Label marcaLugar;
    @FXML private HBox barraEstado;
    @FXML private HBox barraInferior;
    @FXML private MenuButton menuUsuario;
    @FXML private StackPane contenido;

    public InicioController(Navegador navegador) {
        this.navegador = navegador;
    }

    private static final int[] TAMANOS = {100, 115, 130, 150};
    private static final String[] NOMBRES_TAMANO = {"Normal", "Grande", "Más grande", "Muy grande"};

    private static String nombreTamano(int porcentaje) {
        for (int i = 0; i < TAMANOS.length; i++) {
            if (TAMANOS[i] == porcentaje) {
                return NOMBRES_TAMANO[i];
            }
        }
        return porcentaje + " %";
    }

    /**
     * Abajo, siempre a la vista: letra más grande, los atajos del teclado, la versión (para decirla cuando se
     * pide ayuda) y la hora. La barra de arriba queda solo para dónde estás, la conexión y tu usuario.
     */
    private static final String FILTRO_F1 = "cremerias.filtroF1";
    private static final String ATAJOS_ACTUALES = "cremerias.atajosF1";

    private boolean esAdministrador() {
        return navegador.contexto().sesionActual().obtener()
                .map(x -> x.usuario().rol() == Rol.ADMINISTRADOR).orElse(false);
    }

    private void armarBarraInferior() {
        javafx.scene.control.Button atajos = new javafx.scene.control.Button("Atajos");
        atajos.setGraphic(new FontIcon("mdi2k-keyboard-outline"));
        atajos.getStyleClass().addAll("flat", "boton-barra-inferior");
        // F1 solo en el panel: en la caja ya es «Buscar» y al cobrar es «Efectivo».
        boolean conF1 = esAdministrador();
        atajos.setTooltip(new javafx.scene.control.Tooltip(conF1 ? "Teclas que ahorran clics (F1)" : "Teclas que ahorran clics"));
        atajos.setOnAction(e -> mostrarAtajos());
        javafx.scene.control.Button guias = new javafx.scene.control.Button("Guías", new FontIcon("mdi2s-school-outline"));
        guias.setId("botonGuias");
        guias.getStyleClass().addAll("flat", "boton-barra-inferior");
        guias.setFocusTraversable(false);
        guias.setTooltip(new javafx.scene.control.Tooltip("Dime qué quieres hacer y te enseño cómo (Ctrl + G)"));
        guias.setOnAction(e -> com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.elegirTarea());
        javafx.event.EventHandler<javafx.scene.input.KeyEvent> conTecla = e -> {
            if (e.isShortcutDown() && e.getCode() == javafx.scene.input.KeyCode.G) {
                com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.elegirTarea();
                e.consume();
            }
        };
        barraInferior.sceneProperty().addListener((o, antes, ahora) -> {
            if (antes != null) {
                antes.removeEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, conTecla);
            }
            if (ahora != null) {
                ahora.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, conTecla);
            }
        });
        javafx.scene.control.Label version = new javafx.scene.control.Label(
                "Versión " + com.cremerias.puntoventa.util.VersionApp.actual());
        version.getStyleClass().add("barra-inferior-texto");
        javafx.scene.control.Label hora = new javafx.scene.control.Label();
        hora.getStyleClass().add("barra-inferior-texto");
        java.time.format.DateTimeFormatter formato = java.time.format.DateTimeFormatter.ofPattern(
                "EEE d 'de' MMMM · HH:mm", java.util.Locale.forLanguageTag("es-MX"));
        Runnable ponerHora = () -> hora.setText(java.time.LocalDateTime.now().format(formato));
        ponerHora.run();
        javafx.animation.Timeline reloj = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(20), e -> ponerHora.run()));
        reloj.setCycleCount(javafx.animation.Animation.INDEFINITE);
        reloj.play();
        hora.sceneProperty().addListener((o, a, escena) -> {
            if (escena == null) {
                reloj.stop();
            }
        });
        javafx.scene.layout.Region espacio = new javafx.scene.layout.Region();
        HBox.setHgrow(espacio, javafx.scene.layout.Priority.ALWAYS);
        javafx.scene.control.Button nueva = new javafx.scene.control.Button();
        nueva.setGraphic(new FontIcon("mdi2a-arrow-up-circle-outline"));
        nueva.getStyleClass().addAll("boton-barra-inferior", "version-nueva");
        nueva.setVisible(false);
        nueva.managedProperty().bind(nueva.visibleProperty());
        barraInferior.getChildren().setAll(botonLetra(), atajos, guias, espacio, nueva, version, separadorInferior(), hora);
        revisarVersionNueva(nueva);
        // La ventana es la misma para todas las sesiones: el filtro se pone una sola vez y pregunta quién está
        // dentro al pulsar F1. Antes quedaba pegado tras una sesión de administrador y en la caja del supervisor
        // F1 abría «Atajos» en lugar de «Buscar».
        barraInferior.sceneProperty().addListener((o, a, escena) -> {
            if (escena != null && !escena.getProperties().containsKey(FILTRO_F1)) {
                escena.getProperties().put(FILTRO_F1, Boolean.TRUE);
                escena.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
                    if (e.getCode() == javafx.scene.input.KeyCode.F1
                            && escena.getProperties().get(ATAJOS_ACTUALES) instanceof java.util.function.BooleanSupplier mostrar
                            && mostrar.getAsBoolean()) {
                        e.consume();
                    }
                });
            }
            if (escena != null) {
                if (conF1) {
                    escena.getProperties().put(ATAJOS_ACTUALES, (java.util.function.BooleanSupplier) () -> {
                        if (!esAdministrador()) {
                            return false;
                        }
                        mostrarAtajos();
                        return true;
                    });
                } else {
                    escena.getProperties().remove(ATAJOS_ACTUALES);
                }
            }
        });
    }

    /**
     * Si la persona administradora avisó de una versión nueva de la caja y esta tiene una anterior, lo dice
     * abajo junto a la versión. Se revisa al entrar y cada dos horas; sin nube no hace nada.
     */
    private void revisarVersionNueva(javafx.scene.control.Button boton) {
        var proyecto = navegador.contexto().proyectoNube();
        if (proyecto.isEmpty()) {
            return;
        }
        Runnable revisar = () -> com.cremerias.puntoventa.ui.componentes.Cargador.ejecutar(
                () -> com.cremerias.puntoventa.sync.VersionNueva.leer(proyecto.get()),
                ficha -> {
                    var f = ficha.filter(x -> com.cremerias.puntoventa.sync.VersionNueva.esMasNueva(x.version(),
                            com.cremerias.puntoventa.util.VersionApp.actual()));
                    boton.setVisible(f.isPresent());
                    f.ifPresent(x -> {
                        boton.setText("Hay versión nueva: " + x.version());
                        boton.setOnAction(e -> mostrarVersionNueva(x));
                    });
                },
                e -> { });
        javafx.animation.PauseTransition primera = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(4));
        primera.setOnFinished(e -> revisar.run());
        primera.play();
        javafx.animation.Timeline cada = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.hours(2), e -> revisar.run()));
        cada.setCycleCount(javafx.animation.Animation.INDEFINITE);
        cada.play();
        boton.sceneProperty().addListener((o, a, escena) -> {
            if (escena == null) {
                cada.stop();
            }
        });
    }

    private void mostrarVersionNueva(com.cremerias.puntoventa.sync.VersionNueva.Ficha f) {
        com.cremerias.puntoventa.ui.componentes.Dialogo d = new com.cremerias.puntoventa.ui.componentes.Dialogo(
                "Hay una versión nueva de la caja", "Esta caja tiene la " + com.cremerias.puntoventa.util.VersionApp.actual()
                + " y ya salió la " + f.version() + ".", "mdi2a-arrow-up-circle-outline",
                com.cremerias.puntoventa.ui.componentes.Dialogo.Tono.INFO);
        javafx.scene.control.Label que = new javafx.scene.control.Label(f.notas() == null
                ? "Trae mejoras y arreglos." : "Qué trae: " + f.notas());
        que.setWrapText(true);
        que.getStyleClass().add("dialogo-texto");
        javafx.scene.control.Label como = new javafx.scene.control.Label(
                "Pídele a quien instala el sistema que la ponga en esta computadora. Mientras, puedes seguir "
                + "trabajando normal: nada se pierde.");
        como.setWrapText(true);
        como.getStyleClass().add("texto-secundario");
        d.setContenido(que, como);
        d.agregarBoton("Entendido", null, d::cerrar, "accent");
        d.setAlConfirmar(d::cerrar);
        navegador.dialogos().mostrar(d);
    }

    private static javafx.scene.Node separadorInferior() {
        javafx.scene.control.Label punto = new javafx.scene.control.Label("·");
        punto.getStyleClass().add("barra-inferior-texto");
        return punto;
    }

    private void mostrarAtajos() {
        boolean admin = esAdministrador();
        boolean conMenu = lateral.isVisible();
        com.cremerias.puntoventa.ui.componentes.Dialogo d = new com.cremerias.puntoventa.ui.componentes.Dialogo(
                "Atajos del teclado", "Ahorran clics. No hace falta aprenderlos: todo se puede hacer con el mouse.",
                "mdi2k-keyboard-outline", com.cremerias.puntoventa.ui.componentes.Dialogo.Tono.INFO);
        javafx.scene.layout.GridPane tabla = new javafx.scene.layout.GridPane();
        tabla.setHgap(16);
        tabla.setVgap(10);
        String[][] filas = admin ? new String[][] {
                {"Ctrl + K", "Ir a cualquier pantalla, producto o persona escribiendo su nombre"},
                {"Ctrl + G", "Guías: dime qué quieres hacer y te enseño cómo"},
                {"Ctrl + F", "Buscar en la lista de la pantalla"},
                {"Ctrl + Z", "Deshacer, cuando el aviso de abajo lo ofrece"},
                {"Ctrl + C", "Copiar el nombre o folio del renglón elegido"},
                {"F5", "Volver a cargar la pantalla"},
                {"Enter", "Guardar la ventana abierta"},
                {"Esc", "Cerrar la ventana abierta sin guardar"},
                {"F1", "Ver estos atajos"}}
                : conMenu ? new String[][] {
                {"Ctrl + K", "Ir a cualquier pantalla escribiendo su nombre"},
                {"Ctrl + G", "Guías: dime qué quieres hacer y te enseño cómo"},
                {"Enter", "Guardar la ventana abierta"},
                {"Esc", "Cerrar la ventana abierta sin guardar"},
                {"Las teclas F", "En la caja, cada botón dice su tecla"}}
                : new String[][] {
                {"Enter", "Agregar el producto escaneado o confirmar"},
                {"Esc", "Cerrar la ventana abierta"},
                {"Ctrl + G", "Guías: dime qué quieres hacer y te enseño cómo"},
                {"Las teclas F", "Cada botón de la caja dice su tecla"}};
        for (int i = 0; i < filas.length; i++) {
            javafx.scene.control.Label tecla = new javafx.scene.control.Label(filas[i][0]);
            tecla.getStyleClass().add("kbd");
            tecla.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE); // si no, salía «…» en vez de la tecla
            javafx.scene.control.Label que = new javafx.scene.control.Label(filas[i][1]);
            que.setWrapText(true);
            tabla.addRow(i, tecla, que);
        }
        d.setContenido(tabla);
        d.agregarBoton("Entendido", null, d::cerrar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(d::cerrar);
        navegador.dialogos().mostrar(d);
    }

    private javafx.scene.control.MenuButton botonLetra() {
        javafx.scene.control.MenuButton letra = new javafx.scene.control.MenuButton();
        letra.setGraphic(new FontIcon("mdi2f-format-size"));
        letra.getStyleClass().addAll("flat", "boton-letra");
        javafx.scene.control.ToggleGroup grupo = new javafx.scene.control.ToggleGroup();
        for (int i = 0; i < TAMANOS.length; i++) {
            int porcentaje = TAMANOS[i];
            javafx.scene.control.RadioMenuItem opcion = new javafx.scene.control.RadioMenuItem(NOMBRES_TAMANO[i]);
            opcion.setToggleGroup(grupo);
            opcion.setUserData(porcentaje);
            opcion.setOnAction(e -> navegador.fijarTamano(porcentaje));
            letra.getItems().add(opcion);
        }
        MenuItem ayuda = new MenuItem("También con Ctrl + y Ctrl −");
        ayuda.setDisable(true);
        letra.getItems().addAll(new SeparatorMenuItem(), ayuda);
        Runnable pintar = () -> {
            int t = navegador.tamano();
            letra.setText("Letra: " + nombreTamano(t));
            letra.setAccessibleText("Tamaño de la letra: " + nombreTamano(t));
            grupo.getToggles().forEach(o -> {
                o.setSelected(o.getUserData().equals(t));
                ((MenuItem) o).setVisible(o.isSelected() || navegador.cabeTamano((Integer) o.getUserData()));
            });
        };
        navegador.tamanoProperty().addListener((o, x, y) -> pintar.run());
        letra.setOnShowing(e -> pintar.run());
        pintar.run();
        letra.setTooltip(new javafx.scene.control.Tooltip("Agranda todo si la pantalla está lejos"));
        return letra;
    }

    @FXML
    private void initialize() {
        Sesion sesion = navegador.contexto().sesionActual().obtener()
                .orElseThrow(() -> new IllegalStateException("No hay sesión activa"));
        Rol rol = sesion.usuario().rol();
        String sucursal = navegador.contexto().nombreSucursal(sesion.usuario().sucursalId());

        com.cremerias.puntoventa.ui.componentes.ResumenMetricas.configurar(
                navegador.contexto().preferencias().resumenOculto(),
                navegador.contexto().preferencias()::guardarResumenOculto);
        barraEstado.getChildren().add(new IndicadorConexion(navegador.contexto().sincronizador(), navegador.dialogos(),
                rol == Rol.ADMINISTRADOR
                        ? () -> com.cremerias.puntoventa.ui.admin.ConexionNube.reconectar(navegador, sesion.usuario().usuario())
                        : null));
        armarBarraInferior();
        // Guías de cada pantalla: antes de cargar la vista, porque la primera pantalla ya las pide.
        boolean bienvenidaPendiente = !navegador.contexto().preferencias().tutorialVisto(sesion.usuario().id());
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.configurar(navegador.dialogos(),
                navegador.contexto().preferencias(), sesion.usuario().id(), rol);
        if (bienvenidaPendiente) {
            com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.esperarBienvenida();
        }
        configurarMenuUsuario(sesion, rol);

        Navegador.Vista<Object> vista = navegador.cargarVista(vistaDe(rol));
        if (vista.controlador() instanceof ConMenuLateral conMenu) {
            MenuLateral menu = conMenu.menuLateral();
            lateral.getChildren().setAll(menu);
            // «Ir a…» (Ctrl+K): saltar a cualquier sección escribiendo su nombre.
            Runnable irA = () -> {
                if (!navegador.dialogos().hayAbierto()) {
                    com.cremerias.puntoventa.ui.componentes.IrA.mostrar(navegador.dialogos(), menu.destinos(),
                            menu.registros());
                }
            };
            menu.setAlBuscar(irA);
            javafx.event.EventHandler<javafx.scene.input.KeyEvent> atajoIrA = e -> {
                if (e.isShortcutDown() && e.getCode() == javafx.scene.input.KeyCode.K) {
                    irA.run();
                    e.consume();
                }
            };
            // En la escena (no en un nodo) para que funcione aunque el foco esté en cualquier lado;
            // se quita al cerrar sesión, cuando esta vista sale de la ventana.
            lateral.sceneProperty().addListener((o, antes, ahora) -> {
                if (antes != null) {
                    antes.removeEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, atajoIrA);
                }
                if (ahora != null) {
                    ahora.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, atajoIrA);
                }
            });
            lateral.setVisible(true);
            lateral.setManaged(true);
            ruta.setVisible(true);
            ruta.setManaged(true);
            rutaGrupo.textProperty().bind(menu.grupoActualProperty());
            rutaPagina.textProperty().bind(menu.paginaActualProperty());
            rutaGrupo.visibleProperty().bind(menu.grupoActualProperty().isNotEmpty());
            rutaGrupo.managedProperty().bind(rutaGrupo.visibleProperty());
            ruta.getChildren().get(1).visibleProperty().bind(rutaGrupo.visibleProperty());
            ruta.getChildren().get(1).managedProperty().bind(rutaGrupo.visibleProperty());
        } else {
            marca.setVisible(true);
            marca.setManaged(true);
            marcaLugar.setText("· " + sucursal);
        }
        contenido.getChildren().setAll(vista.nodo());
        vigilarUsuario(sesion);

        // La primera vez que esta persona entra en esta caja: recorrido de bienvenida.
        if (rol == Rol.CAJERO) {
            com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.entrar("caja");
        }
        if (bienvenidaPendiente) {
            Platform.runLater(() -> mostrarTutorial(sesion, rol));
        }
        // Una vez por persona. A quien apenas entra no le dice nada (todo es nuevo) y en la caja no se
        // interrumpe a quien va a cobrar: ahí queda en el menú de su cuenta.
        var prefs = navegador.contexto().preferencias();
        String persona = sesion.usuario().id();
        if (!prefs.novedadesVistas(persona, Novedades.EDICION) && rol != Rol.CAJERO) {
            boolean primeraVez = prefs.sinNovedadesPrevias(persona);
            prefs.guardarNovedadesVistas(persona, Novedades.EDICION);
            // En un negocio que apenas se está armando todo es nuevo: ahí mandan los «Primeros pasos».
            var marcha = navegador.contexto().admin().puestaEnMarcha().revisar();
            if (!primeraVez && !bienvenidaPendiente && marcha.productos() && marcha.compra()) {
                Platform.runLater(() -> navegador.dialogos().cuandoNoHayaAbiertos(
                        () -> Novedades.mostrar(navegador.dialogos(), rol)));
            }
        }
    }

    /** Lo que llega de la nube puede deshabilitar o cambiar de puesto a quien está dentro: se le saca al momento. */
    private void vigilarUsuario(Sesion sesion) {
        javafx.beans.value.ChangeListener<Number> alRecibir = (o, x, y) ->
                com.cremerias.puntoventa.ui.componentes.Cargador.ejecutar(
                        () -> navegador.contexto().auth().sigueVigente(sesion),
                        vigente -> {
                            boolean esLaMisma = navegador.contexto().sesionActual().obtener()
                                    .filter(s -> s.id().equals(sesion.id())).isPresent();
                            if (!vigente && esLaMisma) {
                                navegador.salirPorCambioDeUsuario();
                            }
                        },
                        e -> { });
        navegador.contexto().sincronizador().recibidosProperty().addListener(alRecibir);
        contenido.sceneProperty().addListener((o, a, escena) -> {
            if (escena == null) {
                navegador.contexto().sincronizador().recibidosProperty().removeListener(alRecibir);
            }
        });
    }

    private void mostrarTutorial(Sesion sesion, Rol rol) {
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.esperarBienvenida();
        Tutorial.mostrar(navegador.dialogos(), rol, () -> {
            navegador.contexto().preferencias().guardarTutorialVisto(sesion.usuario().id());
            // Al terminar la bienvenida, la pantalla en la que está se explica (si nunca se explicó).
            com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.terminoBienvenida();
        });
    }

    private static String vistaDe(Rol rol) {
        return switch (rol) {
            case ADMINISTRADOR -> "roles/administrador-view.fxml";
            case SUPERVISOR -> "roles/supervisor-view.fxml";
            case CAJERO -> "caja-view.fxml";
        };
    }

    /** Nombre y rol una sola vez; las acciones de la cuenta van dentro del menú. */
    private void configurarMenuUsuario(Sesion sesion, Rol rol) {
        Label avatar = new Label(sesion.usuario().iniciales());
        avatar.getStyleClass().add("avatar");
        Label nombre = new Label(sesion.usuario().nombreCompleto());
        nombre.getStyleClass().add("usuario-nombre");
        Label detalle = new Label(rol.nombre());
        detalle.getStyleClass().add("usuario-detalle");
        VBox textos = new VBox(0, nombre, detalle);
        textos.setAlignment(Pos.CENTER_LEFT);
        HBox grafico = new HBox(10, avatar, textos);
        grafico.setAlignment(Pos.CENTER_LEFT);
        menuUsuario.setGraphic(grafico);
        menuUsuario.setAccessibleText("Cuenta de " + sesion.usuario().nombreCompleto() + ", " + rol.nombre());

        Label cuenta = new Label("Usuario: " + sesion.usuario().usuario());
        cuenta.getStyleClass().add("usuario-detalle");
        Label sucursal = new Label(navegador.contexto().nombreSucursal(sesion.usuario().sucursalId()));
        sucursal.getStyleClass().add("usuario-detalle");
        VBox encabezado = new VBox(2, cuenta, sucursal);
        encabezado.getStyleClass().add("menu-usuario-encabezado");
        CustomMenuItem info = new CustomMenuItem(encabezado, false);
        info.setDisable(true);

        CheckMenuItem tema = new CheckMenuItem("Tema oscuro");
        tema.setGraphic(new FontIcon("mdi2w-weather-night"));
        tema.setSelected(navegador.temaOscuro());
        tema.setOnAction(e -> navegador.alternarTema());

        javafx.scene.control.ToggleGroup comoSeMueve = new javafx.scene.control.ToggleGroup();
        javafx.scene.control.RadioMenuItem solo = new javafx.scene.control.RadioMenuItem("Automático");
        solo.setOnAction(e -> navegador.elegirMovimiento(null));
        javafx.scene.control.RadioMenuItem animado = new javafx.scene.control.RadioMenuItem("Con animaciones");
        animado.setOnAction(e -> navegador.elegirMovimiento(false));
        javafx.scene.control.RadioMenuItem tranquilo = new javafx.scene.control.RadioMenuItem("Tranquilo (computadora lenta)");
        tranquilo.setOnAction(e -> navegador.elegirMovimiento(true));
        for (var m : java.util.List.of(solo, animado, tranquilo)) {
            m.setToggleGroup(comoSeMueve);
        }
        javafx.scene.control.Menu movimiento = new javafx.scene.control.Menu("Animaciones",
                new FontIcon("mdi2m-motion-outline"), solo, animado, tranquilo);

        MenuItem tutorial = new MenuItem("Ver tutorial", new FontIcon("mdi2s-school-outline"));
        tutorial.setOnAction(e -> mostrarTutorial(sesion, rol));

        MenuItem guias = new MenuItem("Guías: ¿qué quieres hacer?", new FontIcon("mdi2m-map-marker-path"));
        guias.setOnAction(e -> com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.elegirTarea());

        MenuItem guia = new MenuItem("Cómo se usa esta pantalla", new FontIcon("mdi2b-book-open-variant"));
        guia.setOnAction(e -> com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.mostrarActual());

        MenuItem novedades = new MenuItem("Qué hay de nuevo", new FontIcon("mdi2s-star-four-points-outline"));
        novedades.setOnAction(e -> Novedades.mostrar(navegador.dialogos(), rol));

        MenuItem salir = new MenuItem("Cerrar sesión", new FontIcon("mdi2l-logout"));
        salir.getStyleClass().add("peligro");
        salir.setOnAction(e -> navegador.cerrarSesion());

        menuUsuario.getItems().setAll(info, new SeparatorMenuItem(), tema, movimiento, guias, guia, tutorial, novedades,
                new SeparatorMenuItem(), salir);
        menuUsuario.setOnShowing(e -> {
            guia.setDisable(!com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.hayGuiaActual());
            tema.setSelected(navegador.temaOscuro());
            Boolean elegido = navegador.movimientoElegido().orElse(null);
            comoSeMueve.selectToggle(elegido == null ? solo : elegido ? tranquilo : animado);
            solo.setText(navegador.movimientoReducido() ? "Automático (ahora: tranquilo)" : "Automático (ahora: con animaciones)");
            if (elegido != null) {
                solo.setText("Automático (según esta computadora)");
            }
        });
    }
}
