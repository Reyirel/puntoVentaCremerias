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
    @FXML private MenuButton menuUsuario;
    @FXML private StackPane contenido;

    public InicioController(Navegador navegador) {
        this.navegador = navegador;
    }

    @FXML
    private void initialize() {
        Sesion sesion = navegador.contexto().sesionActual().obtener()
                .orElseThrow(() -> new IllegalStateException("No hay sesión activa"));
        Rol rol = sesion.usuario().rol();
        String sucursal = navegador.contexto().nombreSucursal(sesion.usuario().sucursalId());

        barraEstado.getChildren().add(new IndicadorConexion(navegador.contexto().sincronizador()));
        // Guías de cada pantalla: antes de cargar la vista, porque la primera pantalla ya las pide.
        boolean bienvenidaPendiente = !navegador.contexto().preferencias().tutorialVisto(sesion.usuario().id());
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.configurar(navegador.dialogos(),
                navegador.contexto().preferencias(), sesion.usuario().id());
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
                    com.cremerias.puntoventa.ui.componentes.IrA.mostrar(navegador.dialogos(), menu.destinos());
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

        // La primera vez que esta persona entra en esta caja: recorrido de bienvenida.
        if (rol == Rol.CAJERO) {
            com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.entrar("caja");
        }
        if (bienvenidaPendiente) {
            Platform.runLater(() -> mostrarTutorial(sesion, rol));
        }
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

        CheckMenuItem movimiento = new CheckMenuItem("Reducir animaciones");
        movimiento.setGraphic(new FontIcon("mdi2m-motion-pause-outline"));
        movimiento.setSelected(navegador.movimientoReducido());
        movimiento.setOnAction(e -> navegador.alternarMovimientoReducido());

        // Las pantallas suelen estar elevadas y lejos de quien atiende: todo se puede ver más grande.
        javafx.scene.control.Menu tamano = new javafx.scene.control.Menu("Tamaño de la pantalla",
                new FontIcon("mdi2m-magnify-plus-outline"));
        javafx.scene.control.ToggleGroup grupoTamano = new javafx.scene.control.ToggleGroup();
        for (int porcentaje : new int[]{100, 115, 130, 150}) {
            javafx.scene.control.RadioMenuItem opcion = new javafx.scene.control.RadioMenuItem(
                    porcentaje == 100 ? "Normal (100 %)" : porcentaje + " %");
            opcion.setToggleGroup(grupoTamano);
            opcion.setUserData(porcentaje);
            opcion.setOnAction(e -> navegador.fijarTamano(porcentaje));
            tamano.getItems().add(opcion);
        }
        MenuItem ayudaTamano = new MenuItem("También con Ctrl + / Ctrl − / Ctrl 0");
        ayudaTamano.setDisable(true);
        tamano.getItems().addAll(new SeparatorMenuItem(), ayudaTamano);

        MenuItem tutorial = new MenuItem("Ver tutorial", new FontIcon("mdi2s-school-outline"));
        tutorial.setOnAction(e -> mostrarTutorial(sesion, rol));

        MenuItem guia = new MenuItem("Cómo se usa esta pantalla", new FontIcon("mdi2h-help-circle-outline"));
        guia.setOnAction(e -> com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.mostrarActual());
        menuUsuario.setOnShowing(e -> guia.setDisable(!com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.hayGuiaActual()));

        MenuItem salir = new MenuItem("Cerrar sesión", new FontIcon("mdi2l-logout"));
        salir.getStyleClass().add("peligro");
        salir.setOnAction(e -> navegador.cerrarSesion());

        menuUsuario.getItems().setAll(info, new SeparatorMenuItem(), tema, movimiento, tamano, guia, tutorial,
                new SeparatorMenuItem(), salir);
        menuUsuario.setOnShowing(e -> {
            tema.setSelected(navegador.temaOscuro());
            movimiento.setSelected(navegador.movimientoReducido());
            grupoTamano.getToggles().forEach(t -> t.setSelected(t.getUserData().equals(navegador.tamano())));
        });
    }
}
