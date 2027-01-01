package com.cremerias.puntoventa.ui.caja;

import atlantafx.base.controls.CustomTextField;
import atlantafx.base.controls.Spacer;
import atlantafx.base.util.Animations;
import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.Carrito;
import com.cremerias.puntoventa.model.Escala;
import com.cremerias.puntoventa.model.Escalas;
import com.cremerias.puntoventa.model.LineaVenta;
import com.cremerias.puntoventa.model.Pago;
import com.cremerias.puntoventa.model.Producto;
import com.cremerias.puntoventa.model.ResumenTurno;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.model.VentaEspera;
import com.cremerias.puntoventa.model.VentaResumen;
import com.cremerias.puntoventa.repository.VentaEsperaRepository;
import com.cremerias.puntoventa.service.CajaService.TipoMovimiento;
import com.cremerias.puntoventa.service.CatalogoService;
import com.cremerias.puntoventa.service.DevolucionService;
import com.cremerias.puntoventa.service.SinVentaService;
import com.cremerias.puntoventa.service.UltimasPiezas;
import com.cremerias.puntoventa.service.VentaService;
import com.cremerias.puntoventa.sync.MercanciaApartada;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Ids;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.ui.componentes.Avisos;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.IconoCategoria;
import com.cremerias.puntoventa.ui.componentes.DialogoTexto;
import com.cremerias.puntoventa.ui.componentes.DialogoTicket;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Impresion;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.ui.tutorial.RecorridoGuiado;
import com.cremerias.puntoventa.util.Dinero;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.event.EventType;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pantalla de caja: captura de productos (lector de código de barras, nombre o clave),
 * carrito, cobro y operaciones del turno.
 */
public class CajaController {

    private static final Logger log = LoggerFactory.getLogger(CajaController.class);
    /** Se lanza desde la caja al registrar una venta (el panel del supervisor revisa los mínimos). */
    public static final EventType<Event> VENTA_REGISTRADA = new EventType<>(Event.ANY, "VENTA_REGISTRADA");
    private static final double BRILLO = 0.38;
    /** Avisos que hablan de la venta en pantalla: se van con ella. */
    private static final String DE_LA_VENTA = "de-la-venta";
    private static final String VENTA_VACIA = "venta-vacia";
    private static final PseudoClass RESALTADA = PseudoClass.getPseudoClass("resaltada");
    private static final PseudoClass COMPACTA = PseudoClass.getPseudoClass("compacta");
    private static final PseudoClass ANGOSTA = PseudoClass.getPseudoClass("angosta");
    private static final PseudoClass BAJA = PseudoClass.getPseudoClass("baja");
    private static final PseudoClass MUY_BAJA = PseudoClass.getPseudoClass("muy-baja");
    /** Medidas de la columna de acciones (app.css): márgenes, separación y «Cobrar», normales y en «.caja:baja». */
    private static final double SEPARACION = 14;
    private static final double SEPARACION_BAJA = 8;
    private static final double MARGENES_Y_COBRAR = 2 * 20 + 124;
    private static final double MARGENES_Y_COBRAR_BAJA = 2 * 12 + 96;
    private static final double ALTO_ULTIMO = 84;
    /** Por debajo de este ancho la cuenta usa letra más chica para no recortar «Total a pagar». */
    private static final double ANCHO_CUENTA_COMPACTA = 760;
    private static final double ALTO_RESULTADO = 66;
    private static final double CAJA_ANGOSTA = 1040;
    private static final double LATERAL_NORMAL = 400;
    private static final double LATERAL_ANGOSTO = 372;
    /** "3*" o "3*7501000..." multiplica la cantidad del siguiente producto. */
    private static final javafx.css.PseudoClass VACIA = javafx.css.PseudoClass.getPseudoClass("vacia");
    private static final Pattern MULTIPLICADOR = Pattern.compile("^(\\d{1,4}(?:[.,]\\d{1,3})?)\\s*\\*\\s*(.*)$");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final int MAX_RESULTADOS = 40;
    /** Botón de la columna de acciones; su tecla hace lo mismo. */
    private record Accion(String texto, String icono, String tecla, String ayuda, Runnable hacer) {
    }

    private final Navegador navegador;
    private final AppContext ctx;
    private final Sesion sesion;
    private final Dialogos dialogos;
    private final Avisos avisos;
    private final Carrito carrito = new Carrito();
    private final ObjectProperty<LineaVenta> resaltada = new SimpleObjectProperty<>();
    /** Qué tan encendido está el renglón recién agregado: se prende de golpe y se apaga suave. */
    private final javafx.beans.property.DoubleProperty brillo = new javafx.beans.property.SimpleDoubleProperty();
    private Timeline apagarBrillo;
    private final DoubleProperty totalAnimado = new SimpleDoubleProperty(0);
    private final PauseTransition esperaBusqueda = new PauseTransition(Duration.millis(140));
    private final EventHandler<KeyEvent> filtroTeclas = this::teclas;
    private final EventHandler<KeyEvent> filtroEscritura = this::escritura;
    private final com.cremerias.puntoventa.ui.componentes.LecturaSuelta lector =
            new com.cremerias.puntoventa.ui.componentes.LecturaSuelta();

    private Timeline animacionTotal;
    private Turno turno;
    /** Devolución tipo «cambio» que se liga a la siguiente venta que se cobre. */
    private String cambioPendiente;
    private BigDecimal multiplicadorPendiente;
    /** Número suelto que ya se buscó con Enter: el segundo Enter sí agrega. */
    private String numeroVisto;
    private boolean restaurando;
    private Label textoRecuperar;

    @FXML private BorderPane raiz;
    @FXML private Label multiplicador;
    @FXML private CustomTextField campoBusqueda;
    @FXML private TableView<LineaVenta> tablaCarrito;
    @FXML private VBox panelResultados;
    @FXML private Label resultadosTitulo;
    @FXML private Label resultadosAyuda;
    @FXML private ListView<Producto> listaResultados;
    @FXML private FlowPane barraAtajos;
    @FXML private HBox tarjetaTotal;
    @FXML private Label etiquetaTotal;
    @FXML private Label etiquetaArticulos;
    @FXML private Label etiquetaRenglones;
    @FXML private VBox lateral;
    @FXML private VBox tarjetaUltimo;
    @FXML private Label ultimoNombre;
    @FXML private Label ultimoDetalle;
    @FXML private Label ultimoImporte;
    @FXML private Button botonCobrar;
    @FXML private GridPane gridAcciones;
    @FXML private Label infoTurno;
    @FXML private Label infoVentas;
    @FXML private Button avisoOfertar;
    @FXML private Label avisoOfertarTitulo;

    /** Revisa cada 30 s los productos que llevan su plazo sin venderse (solo con la caja en pantalla). */
    private volatile Long diaRevisadoEn;
    private final Timeline revisionSinVenta = new Timeline(new KeyFrame(Duration.seconds(30), e -> revisarSinVenta()));
    private List<SinVentaService.SinVenta> sinVenta = List.of();
    private final com.cremerias.puntoventa.ui.componentes.Cargador cargaSinVenta = new com.cremerias.puntoventa.ui.componentes.Cargador();
    /** Productos de los que ya se avisó; nulo hasta la primera revisión. */
    private Set<String> avisados;
    /** Si la vista ya se mostró una vez (el catálogo se cargó al crearla). */
    private boolean mostrada;
    /** Ya se agregó algo en esta venta (la tarjeta se muestra solo si cabe). */
    private boolean hayUltimo;
    /** Lo último que midió {@link #acomodarAlto()}; sin medir todavía, no cabe nada de más. */
    private double altoNecesario = Double.MAX_VALUE;

    public CajaController(Navegador navegador) {
        this.navegador = navegador;
        this.ctx = navegador.contexto();
        this.sesion = ctx.sesionActual().obtener().orElseThrow();
        this.dialogos = navegador.dialogos();
        this.avisos = navegador.avisos();
    }

    @FXML
    private void initialize() {
        RecorridoGuiado.setAlLeerCodigo(this::escaneadoConGuia);
        // Antes de revisar el turno: al recuperar la venta autoguardada se buscan sus productos.
        ctx.catalogo().cargarSucursal(sesion.usuario().sucursalId());
        configurarTabla();
        configurarBusqueda();
        configurarTotales();
        construirAcciones();
        construirAtajos();

        tarjetaUltimo.setVisible(false);
        tarjetaUltimo.managedProperty().bind(tarjetaUltimo.visibleProperty());
        // Nunca más alta que su lugar: si no, se salían de la ventana el encabezado, la cuenta y «Cobrar».
        raiz.setMinHeight(0);
        raiz.heightProperty().addListener((o, a, b) -> Platform.runLater(this::acomodarAlto));
        avisoOfertar.heightProperty().addListener((o, a, b) -> Platform.runLater(this::acomodarAlto));
        avisoOfertar.visibleProperty().addListener((o, a, b) -> acomodarAlto());
        multiplicador.setVisible(false);
        multiplicador.managedProperty().bind(multiplicador.visibleProperty());
        avisoOfertar.setVisible(false);
        avisoOfertar.managedProperty().bind(avisoOfertar.visibleProperty());
        revisionSinVenta.setCycleCount(Timeline.INDEFINITE);

        carrito.lineas().addListener((ListChangeListener<LineaVenta>) c -> {
            if (!restaurando && turno != null) {
                autoguardar();
            }
        });

        raiz.sceneProperty().addListener((obs, anterior, nueva) -> {
            if (anterior != null) {
                anterior.removeEventFilter(KeyEvent.KEY_PRESSED, filtroTeclas);
                anterior.removeEventFilter(KeyEvent.KEY_TYPED, filtroEscritura);
            }
            if (nueva != null) {
                nueva.addEventFilter(KeyEvent.KEY_PRESSED, filtroTeclas);
                nueva.addEventFilter(KeyEvent.KEY_TYPED, filtroEscritura);
                if (anterior == null) {
                    if (mostrada) {
                        // El supervisor volvió a la caja desde otra vista: pudieron surtirle mientras tanto.
                        ctx.catalogo().recargar();
                    }
                    mostrada = true;
                    revalidarTurno();
                }
            }
            if (nueva == null) {
                revisionSinVenta.stop();
            } else {
                revisarSinVenta();
                revisionSinVenta.play();
            }
        });
        Platform.runLater(this::alEntrar);
        navegador.setCorteAlSalir(this::corteCaja);
        navegador.setSeGuardaAlSalir(() -> carrito.vacio() ? null
                : "Tienes una venta sin cobrar. No se pierde: aquí estará cuando vuelvas a entrar con tu usuario.");
    }

    // =====================================================================
    // Configuración de la vista
    // =====================================================================

    private void configurarTabla() {
        tablaCarrito.setItems(carrito.lineas());
        tablaCarrito.setFixedCellSize(64);
        tablaCarrito.setFocusTraversable(false);

        VBox vacio = new VBox(10);
        vacio.setAlignment(Pos.CENTER);
        vacio.getStyleClass().add("carrito-vacio");
        StackPane icono = new StackPane(new FontIcon("mdi2b-barcode-scan"));
        icono.getStyleClass().add("carrito-vacio-icono");
        Label titulo = new Label("Escanea un producto para comenzar");
        titulo.getStyleClass().add("carrito-vacio-titulo");
        Label ayuda = new Label("También puedes escribir su nombre o clave. Escribe 3* antes del código para agregar 3 piezas.");
        ayuda.getStyleClass().add("carrito-vacio-ayuda");
        ayuda.setWrapText(true);
        ayuda.setMaxWidth(420);
        ayuda.setAlignment(Pos.CENTER);
        ayuda.setStyle("-fx-text-alignment: center;");
        vacio.getChildren().addAll(icono, titulo, ayuda);
        tablaCarrito.setPlaceholder(vacio);

        TableColumn<LineaVenta, LineaVenta> numero = columna("#", 48);
        numero.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(LineaVenta item, boolean vacio) {
                super.updateItem(item, vacio);
                setText(vacio || item == null ? null : String.valueOf(getIndex() + 1));
                getStyleClass().add("celda-numero");
            }
        });

        TableColumn<LineaVenta, LineaVenta> producto = columna("Producto", 300);
        producto.setCellFactory(c -> new TableCell<>() {
            private final PrecioDeLinea precioDebajo = new PrecioDeLinea(new HBox(6));

            {
                precioDebajo.caja.getStyleClass().add("precio-debajo");
                precioDebajo.caja.visibleProperty().bind(precioAbajo);
                precioDebajo.caja.managedProperty().bind(precioAbajo);
                precioDebajo.valor.setWrapText(false);
                precioDebajo.valor.setMinWidth(Region.USE_PREF_SIZE);
            }

            @Override
            protected void updateItem(LineaVenta item, boolean vacio) {
                super.updateItem(item, vacio);
                precioDebajo.mostrar(vacio ? null : item);
                if (vacio || item == null) {
                    setGraphic(null);
                    return;
                }
                Producto p = item.producto();
                // «1 L» y «450 ml» no se parten entre dos renglones.
                Label nombre = new Label(p.nombre().replaceAll("(?<=\\d) (?=\\S{1,4}$)", "\u00A0"));
                nombre.getStyleClass().add("celda-producto-nombre");
                // Solo el nombre, en dos renglones si hace falta: el código salía cortado y se ve en la búsqueda.
                nombre.setWrapText(true);
                nombre.setMinWidth(0);
                nombre.setMaxHeight(44);
                Node dibujo = IconoCategoria.crear(p.categoria(), p.nombre(), 32);
                dibujo.visibleProperty().bind(getTableColumn().widthProperty().greaterThan(NOMBRE_CON_DIBUJO));
                dibujo.managedProperty().bind(dibujo.visibleProperty());
                VBox textos = new VBox(nombre, precioDebajo.caja);
                textos.setAlignment(Pos.CENTER_LEFT);
                HBox fila = new HBox(10, dibujo, textos);
                fila.setAlignment(Pos.CENTER_LEFT);
                setGraphic(fila);
            }
        });

        TableColumn<LineaVenta, LineaVenta> precio = columna("Precio", 120);
        precio.setCellFactory(c -> new CeldaPrecio());

        TableColumn<LineaVenta, LineaVenta> cantidad = columna("Cantidad", 170);
        cantidad.setCellFactory(c -> new CeldaCantidad());

        TableColumn<LineaVenta, LineaVenta> importe = columna("Importe", 130);
        importe.setCellFactory(c -> new TableCell<>() {
            private final Label etiqueta = new Label();

            {
                etiqueta.getStyleClass().add("celda-importe");
                setAlignment(Pos.CENTER_RIGHT);
            }

            @Override
            protected void updateItem(LineaVenta item, boolean vacio) {
                super.updateItem(item, vacio);
                etiqueta.textProperty().unbind();
                if (vacio || item == null) {
                    setGraphic(null);
                    return;
                }
                etiqueta.textProperty().bind(Bindings.createStringBinding(
                        () -> Dinero.formatear(item.getImporte()), item.importeProperty()));
                setGraphic(etiqueta);
            }
        });
        importe.getStyleClass().add("columna-derecha");

        TableColumn<LineaVenta, LineaVenta> quitar = columna("", 60);
        quitar.setCellFactory(c -> new TableCell<>() {
            private final Button boton = new Button(null, new FontIcon("mdi2t-trash-can-outline"));

            {
                boton.getStyleClass().addAll("button-icon", "flat", "danger", "boton-quitar");
                boton.setFocusTraversable(false);
                boton.setTooltip(new Tooltip("Quitar (Supr)"));
                boton.setAccessibleText("Quitar producto de la venta");
                boton.setOnAction(e -> quitar(getItem()));
                setAlignment(Pos.CENTER);
            }

            @Override
            protected void updateItem(LineaVenta item, boolean vacio) {
                super.updateItem(item, vacio);
                setGraphic(vacio || item == null ? null : boton);
            }
        });

        tablaCarrito.getColumns().setAll(List.of(numero, producto, precio, cantidad, importe, quitar));
        // El producto se queda con el espacio que sobra. Si la pantalla es angosta (o la interfaz está agrandada)
        // ceden las demás columnas, cada una hasta donde todavía se ve completa: el botón «+» nunca se corta.
        List<TableColumn<LineaVenta, LineaVenta>> fijas = List.of(numero, precio, cantidad, importe, quitar);
        tablaCarrito.widthProperty().addListener((o, a, b) -> {
            double disponible = b.doubleValue() - 24;
            double[] anchos = anchosDelCarrito(disponible);
            // Sin lugar para el nombre, el precio de cada pieza baja debajo de él: «Huevo blanco…» no dice cuál es.
            boolean abajo = precioVaAbajo(disponible);
            precioAbajo.set(abajo);
            precio.setVisible(!abajo);
            if (abajo) {
                anchos[1] = 0;
            }
            for (int i = 0; i < fijas.size(); i++) {
                if (anchos[i] > 0) {
                    fijas.get(i).setPrefWidth(anchos[i]);
                }
            }
            producto.setPrefWidth(Math.max(NOMBRE_MINIMO, disponible - java.util.Arrays.stream(anchos).sum()));
        });

        tablaCarrito.setRowFactory(t -> {
            TableRow<LineaVenta> fila = new TableRow<>();
            Runnable actualizar = () -> {
                boolean esta = fila.getItem() != null && fila.getItem() == resaltada.get();
                fila.pseudoClassStateChanged(RESALTADA, esta);
                fila.setStyle(esta ? "-brillo: rgba(249, 115, 22, " + Math.round(brillo.get() * 100) / 100.0 + ");" : "");
            };
            fila.itemProperty().addListener((o, a, b) -> actualizar.run());
            resaltada.addListener((o, a, b) -> actualizar.run());
            brillo.addListener((o, a, b) -> {
                if (fila.getItem() != null && fila.getItem() == resaltada.get()) {
                    actualizar.run();
                }
            });
            return fila;
        });
    }

    /** Lo que quieren y lo menos que aceptan: número, precio, cantidad, importe y quitar. */
    private static final double[] ANCHO_NORMAL = {48, 120, 170, 130, 60};
    private static final double[] ANCHO_MINIMO = {42, 88, 134, 104, 44};
    private static final double NOMBRE_COMODO = 240;
    private static final double NOMBRE_MINIMO = 90;
    private static final double NOMBRE_LEGIBLE = 180;
    private final javafx.beans.property.BooleanProperty precioAbajo = new javafx.beans.property.SimpleBooleanProperty();
    /** Más angosto que esto, el dibujo le deja su lugar al nombre. */
    private static final double NOMBRE_CON_DIBUJO = 210;

    static boolean precioVaAbajo(double disponible) {
        return disponible - java.util.Arrays.stream(ANCHO_MINIMO).sum() < NOMBRE_LEGIBLE;
    }

    static double[] anchosDelCarrito(double disponible) {
        double normal = java.util.Arrays.stream(ANCHO_NORMAL).sum();
        double minimo = java.util.Arrays.stream(ANCHO_MINIMO).sum();
        double parte = Math.clamp((disponible - NOMBRE_COMODO - minimo) / (normal - minimo), 0, 1);
        double[] anchos = new double[ANCHO_NORMAL.length];
        for (int i = 0; i < anchos.length; i++) {
            anchos[i] = Math.floor(ANCHO_MINIMO[i] + (ANCHO_NORMAL[i] - ANCHO_MINIMO[i]) * parte);
        }
        return anchos;
    }

    private static TableColumn<LineaVenta, LineaVenta> columna(String titulo, double ancho) {
        TableColumn<LineaVenta, LineaVenta> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(f.getValue()));
        c.setPrefWidth(ancho);
        c.setSortable(false);
        c.setReorderable(false);
        c.setResizable(false);
        return c;
    }

    /**
     * Precio por unidad. Con mayoreo muestra el precio que se cobra y el nivel alcanzado; se
     * actualiza solo al cambiar la cantidad (el carrito recalcula el nivel).
     */
    private static final class CeldaPrecio extends TableCell<LineaVenta, LineaVenta> {
        private final PrecioDeLinea precio = new PrecioDeLinea(new VBox(2));

        @Override
        protected void updateItem(LineaVenta item, boolean vacio) {
            super.updateItem(item, vacio);
            precio.mostrar(vacio ? null : item);
            setGraphic(vacio || item == null ? null : precio.caja);
        }
    }

    /** El precio de cada pieza de un renglón y por qué es ese (mayoreo, por caja…): en su columna o bajo el nombre. */
    private static final class PrecioDeLinea {
        private final Label valor = new Label();
        private final Label nivel = Etiqueta.de("", Etiqueta.Tono.ACENTO);
        private final javafx.scene.layout.Pane caja;
        private final javafx.beans.InvalidationListener repintar = o -> pintar();
        private LineaVenta actual;

        PrecioDeLinea(javafx.scene.layout.Pane caja) {
            this.caja = caja;
            caja.getChildren().addAll(valor, nivel);
            valor.getStyleClass().add("celda-precio");
            valor.setWrapText(true); // en una pantalla angosta «/kg» baja al siguiente renglón
            nivel.managedProperty().bind(nivel.visibleProperty());
            if (caja instanceof VBox v) {
                v.setAlignment(Pos.CENTER_LEFT);
            } else if (caja instanceof HBox h) {
                h.setAlignment(Pos.CENTER_LEFT);
            }
        }

        void mostrar(LineaVenta item) {
            if (actual != null) {
                actual.importeProperty().removeListener(repintar);
                actual.nivelProperty().removeListener(repintar);
                actual.precioCajaProperty().removeListener(repintar);
                actual.variosPreciosProperty().removeListener(repintar);
            }
            actual = item;
            if (actual == null) {
                return;
            }
            actual.importeProperty().addListener(repintar);
            actual.nivelProperty().addListener(repintar);
            actual.precioCajaProperty().addListener(repintar);
            actual.variosPreciosProperty().addListener(repintar);
            pintar();
        }

        private void pintar() {
            if (actual == null) {
                return;
            }
            boolean mayoreo = actual.getNivel() != null && actual.getNivel() != Escala.Nivel.MENUDEO;
            boolean precioCaja = actual.getPrecioCaja() != null;
            boolean variosPrecios = actual.getVariosPrecios() != null;
            long precio = mayoreo || precioCaja || variosPrecios ? actual.precioAplicado() : actual.producto().precioCentavos();
            valor.setText(Dinero.formatear(precio) + (actual.producto().unidad() == Unidad.KG ? " /kg" : ""));
            nivel.setVisible(mayoreo || precioCaja || variosPrecios);
            if (mayoreo) {
                Etiqueta.aplicar(nivel, actual.getNivel().nombre(), Etiqueta.Tono.ACENTO);
                nivel.setTooltip(null);
            } else if (precioCaja) {
                // Las piezas sueltas juntaron una caja: se cobran a precio de caja.
                Etiqueta.aplicar(nivel, "Precio de caja", Etiqueta.Tono.EXITO);
                nivel.setTooltip(new javafx.scene.control.Tooltip(actual.getPrecioCaja()));
                nivel.setAccessibleText("Precio de caja: " + actual.getPrecioCaja());
            } else if (variosPrecios) {
                // Se acabó lo de la entrada anterior y el resto es de la nueva, que tiene otro precio.
                Etiqueta.aplicar(nivel, "2 precios", Etiqueta.Tono.INFO);
                nivel.setTooltip(new javafx.scene.control.Tooltip(actual.getVariosPrecios()));
                nivel.setAccessibleText("Dos precios: " + actual.getVariosPrecios());
            }
        }
    }

    /** Cantidad con botones − / + (piezas) o botón para capturar el peso (granel). */
    private final class CeldaCantidad extends TableCell<LineaVenta, LineaVenta> {
        private final Label valor = new Label();
        private final Button menos = botonCantidad("mdi2m-minus", "Una pieza menos (−)");
        private final Button mas = botonCantidad("mdi2p-plus", "Una pieza más (+)");
        private final Button peso = new Button();
        private final HBox piezas = new HBox(6, menos, valor, mas);

        CeldaCantidad() {
            piezas.setAlignment(Pos.CENTER_LEFT);
            valor.getStyleClass().add("celda-cantidad-valor");
            // Para llevar 24 se toca el número y se escribe, en vez de pulsar + muchas veces.
            valor.setCursor(javafx.scene.Cursor.HAND);
            valor.setTooltip(new javafx.scene.control.Tooltip("Toca para escribir la cantidad"));
            valor.setOnMouseClicked(e -> editarCantidad(getItem()));
            peso.getStyleClass().addAll("boton-peso");
            peso.setGraphic(new FontIcon("mdi2s-scale-balance"));
            peso.setFocusTraversable(false);
            menos.setOnAction(e -> ajustar(getItem(), -1));
            mas.setOnAction(e -> ajustar(getItem(), 1));
            peso.setOnAction(e -> editarCantidad(getItem()));
        }

        @Override
        protected void updateItem(LineaVenta item, boolean vacio) {
            super.updateItem(item, vacio);
            valor.textProperty().unbind();
            peso.textProperty().unbind();
            if (vacio || item == null) {
                setGraphic(null);
                return;
            }
            Unidad unidad = item.producto().unidad();
            if (unidad == Unidad.KG) {
                peso.textProperty().bind(Bindings.createStringBinding(
                        () -> unidad.formatear(item.getCantidad()), item.cantidadProperty()));
                setGraphic(peso);
            } else {
                valor.textProperty().bind(Bindings.createStringBinding(
                        () -> unidad.formatear(item.getCantidad()), item.cantidadProperty()));
                setGraphic(piezas);
            }
        }

        private Button botonCantidad(String icono, String nombre) {
            Button b = new Button(null, new FontIcon(icono));
            b.setAccessibleText(nombre);
            b.setTooltip(new Tooltip(nombre));
            b.getStyleClass().addAll("button-icon", "rounded", "boton-cantidad");
            b.setFocusTraversable(false);
            return b;
        }
    }

    private void configurarBusqueda() {
        panelResultados.setVisible(false);
        listaResultados.setFixedCellSize(ALTO_RESULTADO);
        listaResultados.setCellFactory(l -> new CeldaResultado());
        listaResultados.setPlaceholder(new Label("Prueba con otra palabra o con su clave."));
        listaResultados.setOnMouseClicked(e -> {
            Producto p = listaResultados.getSelectionModel().getSelectedItem();
            if (p != null) {
                agregar(p, null);
            }
        });
        listaResultados.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                Producto p = listaResultados.getSelectionModel().getSelectedItem();
                if (p != null) {
                    agregar(p, null);
                }
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                ocultarResultados();
                campoBusqueda.requestFocus();
                e.consume();
            }
        });

        // Sin lugar para los dos, se queda lo que se encontró; las teclas están también en «Atajos».
        resultadosAyuda.visibleProperty().bind(panelResultados.widthProperty().greaterThan(620));
        resultadosAyuda.managedProperty().bind(resultadosAyuda.visibleProperty());
        esperaBusqueda.setOnFinished(e -> actualizarResultados());
        campoBusqueda.textProperty().addListener((o, antes, ahora) -> {
            if (ahora != null && ahora.matches("\\d{1,4}([.,]\\d{1,3})?\\s*\\*")) {
                Platform.runLater(() -> {
                    fijarMultiplicador(new BigDecimal(ahora.replace("*", "").replace(',', '.').strip()));
                    // En una computadora lenta ya se tecleó algo más: solo se quita el «3*», no el nombre.
                    String todo = campoBusqueda.getText() == null ? "" : campoBusqueda.getText();
                    campoBusqueda.setText(todo.startsWith(ahora) ? todo.substring(ahora.length()) : "");
                    campoBusqueda.end();
                });
                return;
            }
            numeroVisto = null;
            esperaBusqueda.playFromStart();
        });
        campoBusqueda.setOnAction(e -> procesarCaptura());
        campoBusqueda.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            switch (e.getCode()) {
                case DOWN -> moverSeleccion(1);
                case UP -> moverSeleccion(-1);
                case ESCAPE -> {
                    if (panelResultados.isVisible()) {
                        ocultarResultados();
                    } else if (!campoBusqueda.getText().isEmpty()) {
                        campoBusqueda.clear();
                    } else if (multiplicadorPendiente != null) {
                        fijarMultiplicador(null);
                    } else {
                        return;
                    }
                }
                default -> {
                    return;
                }
            }
            e.consume();
        });
    }

    /** Resultado de búsqueda: nombre, clave, precio y existencia. */
    private static final class CeldaResultado extends ListCell<Producto> {
        private static final double LISTA_CON_DIBUJO = 560;

        @Override
        protected void updateItem(Producto p, boolean vacio) {
            super.updateItem(p, vacio);
            setPrefWidth(0); // cabe en la lista: antes, en una pantalla angosta, el precio quedaba fuera, a la derecha
            if (vacio || p == null) {
                setGraphic(null);
                return;
            }
            StackPane icono = IconoCategoria.crear(p.categoria(), p.nombre(), 40);
            Label nombre = new Label(p.nombre());
            nombre.getStyleClass().add("resultado-nombre");
            nombre.setWrapText(true);
            nombre.setMinWidth(0);
            nombre.setMinHeight(Region.USE_PREF_SIZE); // completo aunque ocupe dos renglones
            icono.visibleProperty().bind(getListView().widthProperty().greaterThan(LISTA_CON_DIBUJO));
            icono.managedProperty().bind(icono.visibleProperty());
            Label detalle = new Label(descripcionCorta(p));
            detalle.getStyleClass().add("resultado-detalle");
            VBox textos = new VBox(2, nombre, detalle);
            textos.setAlignment(Pos.CENTER_LEFT);
            textos.setMinWidth(0);
            HBox.setHgrow(textos, Priority.ALWAYS);

            var oferta = Escalas.aplicar(p.precioCentavos(), BigDecimal.ONE, Escalas.promocion(p.escalas(), java.time.LocalDate.now()));
            Label precio = new Label(Dinero.formatear(oferta.importe()));
            precio.getStyleClass().add("resultado-precio");
            Label unidad = new Label(oferta.escala() == null ? "por " + p.seCobraPor()
                    : "Promoción · antes " + Dinero.formatear(p.precioCentavos()));
            unidad.getStyleClass().add("resultado-unidad");
            VBox precios = new VBox(0, precio, unidad);
            precios.setAlignment(Pos.CENTER_RIGHT);
            precio.setMinWidth(Region.USE_PREF_SIZE);
            precios.setMinWidth(88); // lo que queda de cada uno sale en la misma columna

            Label existencia = new Label(p.sinExistencia() ? "Sin existencia"
                    : "Quedan " + p.unidadBase().formatear(p.existencia()));
            existencia.getStyleClass().addAll("chip-existencia",
                    p.sinExistencia() ? "agotado" : p.existenciaBaja() ? "baja" : "normal");

            existencia.setMinWidth(Region.USE_PREF_SIZE);

            HBox fila = new HBox(12, icono, textos, existencia, precios);
            fila.setAlignment(Pos.CENTER_LEFT);
            if (p.sinExistencia()) {
                fila.getStyleClass().add("resultado-agotado");
            }
            setGraphic(fila);
        }
    }

    private void configurarTotales() {
        etiquetaTotal.textProperty().bind(Bindings.createStringBinding(
                () -> Dinero.formatear(Math.round(totalAnimado.get())), totalAnimado));
        carrito.totalProperty().addListener((o, antes, ahora) -> animarTotal(antes.longValue(), ahora.longValue()));
        carrito.lineas().addListener((javafx.beans.Observable o) -> {
            if (!carrito.vacio()) {
                avisos.quitar(VENTA_VACIA);
            }
        });
        etiquetaArticulos.textProperty().bind(Bindings.createStringBinding(() -> {
            BigDecimal n = carrito.articulosProperty().get();
            String texto = n.stripTrailingZeros().toPlainString();
            return texto + (n.compareTo(BigDecimal.ONE) == 0 ? " artículo" : " artículos");
        }, carrito.articulosProperty()));
        etiquetaRenglones.textProperty().bind(Bindings.createStringBinding(() -> {
            int n = carrito.lineas().size();
            // Si son los mismos que los artículos de arriba, repetirlo no dice nada.
            return n == 0 ? "Sin productos" : carrito.articulosProperty().get().compareTo(BigDecimal.valueOf(n)) == 0 ? ""
                    : n == 1 ? "1 producto en la venta" : n + " productos en la venta";
        }, carrito.lineas(), carrito.articulosProperty()));
        botonCobrar.disableProperty().bind(Bindings.isEmpty(carrito.lineas()));
        // Sin nada que cobrar la franja va clara: el naranja fuerte aparece cuando ya hay una cuenta.
        tarjetaTotal.pseudoClassStateChanged(VACIA, carrito.lineas().isEmpty());
        carrito.lineas().addListener((javafx.beans.InvalidationListener) o ->
                tarjetaTotal.pseudoClassStateChanged(VACIA, carrito.lineas().isEmpty()));
        // Con el menú del supervisor en pantallas chicas la franja de la cuenta queda angosta.
        // En una pantalla angosta los botones ceden lo que les sobra: la venta se ve completa, con todo y «Quitar».
        raiz.widthProperty().addListener((o, antes, ancho) -> {
            boolean angosta = ancho.doubleValue() < CAJA_ANGOSTA;
            raiz.pseudoClassStateChanged(ANGOSTA, angosta);
            lateral.setPrefWidth(angosta ? LATERAL_ANGOSTO : LATERAL_NORMAL);
        });
        tarjetaTotal.widthProperty().addListener((o, antes, ancho) ->
                tarjetaTotal.pseudoClassStateChanged(COMPACTA, ancho.doubleValue() < ANCHO_CUENTA_COMPACTA));
    }

    private void animarTotal(long antes, long ahora) {
        if (animacionTotal != null) {
            animacionTotal.stop();
        }
        if (com.cremerias.puntoventa.ui.componentes.Diseno.movimientoReducido()) {
            totalAnimado.set(ahora);
            return;
        }
        animacionTotal = new Timeline(new KeyFrame(Duration.millis(240),
                new KeyValue(totalAnimado, ahora, Interpolator.EASE_OUT)));
        animacionTotal.play();
        if (ahora > antes) {
            ScaleTransition pulso = new ScaleTransition(Duration.millis(140), etiquetaTotal);
            pulso.setFromX(1);
            pulso.setFromY(1);
            pulso.setToX(1.03);
            pulso.setToY(1.03);
            pulso.setAutoReverse(true);
            pulso.setCycleCount(2);
            pulso.play();
        }
    }

    private void construirAcciones() {
        List<Accion> acciones = List.of(
                new Accion("Cantidad", "mdi2n-numeric", "F2", "Cambiar cantidad o peso del producto seleccionado",
                        this::editarCantidadSeleccionada),
                new Accion("Quitar", "mdi2t-trash-can-outline", "Supr", "Quitar el producto seleccionado",
                        this::quitarSeleccionada),
                new Accion("En espera", "mdi2p-pause-circle-outline", "F3", "Pausar la venta para atender a otro cliente",
                        this::ponerEnEspera),
                new Accion("Recuperar", "mdi2p-playlist-play", "F4", "Retomar una venta en espera", this::recuperarEspera),
                new Accion("Ventas", "mdi2h-history", "F5", "Ventas del turno: reimprimir, cancelar o devolver",
                        this::verVentasTurno),
                new Accion("Devolución", "mdi2k-keyboard-return", "F7", "Un cliente regresa algo: se busca con su ticket",
                        this::devolucion),
                new Accion("Meter / sacar", "mdi2s-swap-horizontal", "F6", "Meter o sacar efectivo del cajón", this::movimientoCaja),
                new Accion("Cancelar", "mdi2c-cart-remove", "F8", "Cancelar la venta en curso", this::cancelarVenta),
                new Accion("Corte", "mdi2c-calculator-variant-outline", "F9", "Corte de caja y cierre del turno",
                        this::corteCaja));
        ColumnConstraints mitad = new ColumnConstraints();
        mitad.setPercentWidth(50);
        gridAcciones.getColumnConstraints().setAll(mitad, mitad);
        for (int i = 0; i < acciones.size(); i++) {
            Accion a = acciones.get(i);
            Label texto = new Label(a.texto());
            texto.getStyleClass().add("accion-texto");
            texto.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            Label tecla = new Label(a.tecla());
            tecla.getStyleClass().add("kbd");
            tecla.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            HBox contenido = new HBox(8, new FontIcon(a.icono()), texto, new Spacer(), tecla);
            contenido.getStyleClass().add("accion-fila");
            contenido.setAlignment(Pos.CENTER_LEFT);
            Button boton = new Button(null, contenido);
            boton.getStyleClass().add("boton-accion");
            boton.setId("accion-" + a.tecla());
            if ("F8".equals(a.tecla())) {
                boton.getStyleClass().add("accion-peligro");
            }
            boton.setMaxWidth(Double.MAX_VALUE);
            boton.setFocusTraversable(false);
            boton.setTooltip(new Tooltip(a.ayuda()));
            // El texto va dentro del gráfico: sin esto un lector de pantalla no sabría qué botón es.
            boton.setAccessibleText(a.texto() + " (" + a.tecla() + "): " + a.ayuda());
            boton.setOnAction(e -> a.hacer().run());
            contenido.prefWidthProperty().bind(boton.widthProperty().subtract(24));
            if ("F4".equals(a.tecla())) {
                textoRecuperar = texto;
            }
            // El corte cierra el turno: va al final y a todo lo ancho.
            gridAcciones.add(boton, i % 2, i / 2, i == acciones.size() - 1 ? 2 : 1, 1);
        }
    }

    private void construirAtajos() {
        String[][] atajos = {{"Enter", "Agregar"}, {"3*", "Varias piezas"}, {"+ / −", "Ajustar"}};
        for (String[] a : atajos) {
            Label tecla = new Label(a[0]);
            tecla.getStyleClass().add("kbd");
            Label texto = new Label(a[1]);
            texto.getStyleClass().add("atajo-texto");
            HBox atajo = new HBox(6, tecla, texto);
            atajo.setAlignment(Pos.CENTER_LEFT);
            atajo.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            atajo.managedProperty().bind(atajo.visibleProperty());
            barraAtajos.getChildren().add(atajo);
        }
        // Solo lo que no tiene su propio botón. Siempre en un renglón: si no cabe, se esconden los del final.
        barraAtajos.widthProperty().addListener((o, a, b) -> acomodarAtajos());
    }

    private void acomodarAtajos() {
        double disponible = barraAtajos.getWidth() - barraAtajos.snappedLeftInset() - barraAtajos.snappedRightInset();
        if (disponible <= 0) {
            return;
        }
        double usado = 0;
        boolean cabe = true;
        for (javafx.scene.Node n : barraAtajos.getChildren()) {
            double ancho = n.prefWidth(-1) + (usado > 0 ? barraAtajos.getHgap() : 0);
            cabe = cabe && usado + ancho <= disponible;
            n.setVisible(cabe);
            if (cabe) {
                usado += ancho;
            }
        }
    }

    // =====================================================================
    // Teclado
    // =====================================================================

    private void teclas(KeyEvent e) {
        if (dialogos.hayAbierto() || RecorridoGuiado.leyendo()) {
            return;
        }
        boolean campoVacio = campoBusqueda.getText() == null || campoBusqueda.getText().isEmpty();
        switch (e.getCode()) {
            case F1 -> {
                enfocarBusqueda();
                if (campoVacio && cajaAbierta()) {
                    mostrarMasVendidos(); // lo mismo que el botón de la lupa, que dice «F1»
                }
            }
            case F2 -> editarCantidadSeleccionada();
            case F3 -> ponerEnEspera();
            case F4 -> recuperarEspera();
            case F5 -> verVentasTurno();
            case F6 -> movimientoCaja();
            case F7 -> devolucion();
            case F8 -> cancelarVenta();
            case F9 -> corteCaja();
            case F12 -> onCobrar();
            case DELETE -> {
                if (!campoVacio && campoBusqueda.isFocused()) {
                    return;
                }
                quitarSeleccionada();
            }
            case ADD, PLUS -> {
                if (!campoVacio) {
                    return;
                }
                ajustar(seleccionada(), 1);
            }
            case SUBTRACT, MINUS -> {
                if (!campoVacio) {
                    return;
                }
                ajustar(seleccionada(), -1);
            }
            default -> {
                return;
            }
        }
        e.consume();
    }

    /** Si el foco no está en un campo, lo que se teclea (o escanea) va a la búsqueda. */
    private void escritura(KeyEvent e) {
        if (dialogos.hayAbierto() || RecorridoGuiado.leyendo()) {
            return;
        }
        String caracter = e.getCharacter();
        lector.tecla(caracter, System.nanoTime() / 1_000_000);
        boolean campoVacio = campoBusqueda.getText() == null || campoBusqueda.getText().isEmpty();
        if (campoVacio && ("+".equals(caracter) || "-".equals(caracter))) {
            e.consume();
            return;
        }
        Node foco = raiz.getScene() == null ? null : raiz.getScene().getFocusOwner();
        if (foco instanceof TextInputControl || caracter.isEmpty() || Character.isISOControl(caracter.charAt(0))) {
            return;
        }
        campoBusqueda.requestFocus();
        campoBusqueda.appendText(caracter);
        campoBusqueda.end();
        e.consume();
    }

    // =====================================================================
    // Captura de productos
    // =====================================================================

    @FXML
    private void onBuscar() {
        String texto = campoBusqueda.getText();
        if (texto == null || texto.isBlank()) {
            enfocarBusqueda();
            // Con la búsqueda vacía, F1 muestra lo más vendido: se elige con flechas y Enter.
            mostrarMasVendidos();
            return;
        }
        procesarCaptura();
    }

    /** Lo que se escanea con la guía abierta. Se agrega en cuanto se cierra. */
    private boolean escaneadoConGuia(String codigo) {
        if (raiz.getScene() == null || !cajaAbierta() || dialogos.hayAbierto()) {
            return false;
        }
        javafx.application.Platform.runLater(() -> {
            campoBusqueda.setText(codigo);
            procesarCaptura();
        });
        return true;
    }

    private void procesarCaptura() {
        String codigo = lector.tomar(System.nanoTime() / 1_000_000);
        if (!cajaAbierta()) {
            return;
        }
        String texto = campoBusqueda.getText() == null ? "" : campoBusqueda.getText().strip();
        if (texto.isEmpty()) {
            // Enter sobre la lista de lo más vendido.
            Producto elegido = panelResultados.isVisible() ? listaResultados.getSelectionModel().getSelectedItem() : null;
            if (elegido != null) {
                agregar(elegido, multiplicadorPendiente);
            }
            return;
        }
        BigDecimal cantidad = multiplicadorPendiente;
        Matcher m = MULTIPLICADOR.matcher(texto);
        if (m.matches()) {
            cantidad = new BigDecimal(m.group(1).replace(',', '.'));
            texto = m.group(2).strip();
            if (texto.isEmpty()) {
                fijarMultiplicador(cantidad);
                campoBusqueda.clear();
                return;
            }
        }

        // Un nombre a medias que se quedó en la búsqueda no debe echar a perder el escaneo.
        String soloCodigo = com.cremerias.puntoventa.ui.componentes.LecturaSuelta.sinLoAnterior(texto, codigo);
        if (!soloCodigo.equals(texto)) {
            texto = soloCodigo;
            campoBusqueda.setText(texto);
        }

        Optional<CatalogoService.Escaneo> escaneo = ctx.catalogo().resolverCodigo(texto);
        if (escaneo.isPresent()) {
            BigDecimal peso = escaneo.get().cantidad();
            agregar(escaneo.get().producto(), conPeso(peso, cantidad));
            return;
        }

        if (esperaBusqueda.getStatus() == javafx.animation.Animation.Status.RUNNING) {
            // El lector da Enter antes de que la lista cambie: lo que se ve es de lo escrito antes y se
            // agregaría un producto que nadie pidió.
            esperaBusqueda.stop();
            actualizarResultados();
        }
        Producto elegido = panelResultados.isVisible() ? listaResultados.getSelectionModel().getSelectedItem() : null;
        if (esNumeroSuelto(texto) && !texto.equals(numeroVisto)
                && listaResultados.getSelectionModel().getSelectedIndex() <= 0) {
            // «250» era el peso o lo que pagó el cliente, y se vendía «Café de olla 250 g» sin que nadie lo pidiera.
            List<Producto> conEseNumero = ctx.catalogo().buscar(texto, MAX_RESULTADOS);
            if (!conEseNumero.isEmpty()) {
                numeroVisto = texto;
                mostrarResultados(texto, conEseNumero);
                resultadosTitulo.setText("«" + texto + "» no es una clave. ¿Es uno de estos?");
                return;
            }
        }
        if (elegido != null) {
            agregar(elegido, cantidad);
            return;
        }

        List<Producto> encontrados = ctx.catalogo().buscar(texto, MAX_RESULTADOS);
        if (encontrados.size() == 1) {
            agregar(encontrados.getFirst(), cantidad);
        } else if (encontrados.isEmpty()) {
            // Pudo darse de alta o surtirse desde la última venta: se vuelve a leer antes de decir que no existe.
            ctx.catalogo().recargar();
            Optional<CatalogoService.Escaneo> recien = ctx.catalogo().resolverCodigo(texto);
            if (recien.isPresent()) {
                agregar(recien.get().producto(), conPeso(recien.get().cantidad(), cantidad));
                return;
            }
            encontrados = ctx.catalogo().buscar(texto, MAX_RESULTADOS);
            if (!encontrados.isEmpty()) {
                mostrarResultados(texto, encontrados);
                return;
            }
            Optional<String> sinPrecio = ctx.catalogo().productoSinPrecioAqui(texto);
            if (sinPrecio.isEmpty() && mostrarParecidos(texto)) {
                listaResultados.getSelectionModel().selectFirst(); // con otro Enter se agrega
                return;
            }
            avisos.error(sinPrecio.isPresent()
                    ? sinPrecio.get() + " existe, pero aún no se puede vender en esta sucursal: no se le ha "
                            + "surtido o no tiene precio. Avisa al administrador."
                    : "No se encontró ningún producto con «" + texto + "». Revisa el código o búscalo por nombre.");
            Animations.shakeX(campoBusqueda, 6).playFromStart();
            campoBusqueda.selectAll();
        } else {
            mostrarResultados(texto, encontrados);
        }
    }

    /** Unas cuantas cifras que no son clave ni código: puede ser un peso o un importe tecleado donde no iba. */
    static boolean esNumeroSuelto(String texto) {
        return texto.matches("\\d{1,5}([.,]\\d{1,3})?");
    }

    /** «3*» y una etiqueta de la báscula son tres paquetes de ese peso. */
    static BigDecimal conPeso(BigDecimal peso, BigDecimal veces) {
        return peso == null || veces == null ? peso != null ? peso : veces : peso.multiply(veces);
    }

    private void actualizarResultados() {
        String texto = campoBusqueda.getText() == null ? "" : campoBusqueda.getText().strip();
        Matcher m = MULTIPLICADOR.matcher(texto);
        if (m.matches()) {
            texto = m.group(2).strip();
        }
        // Los códigos de barras (solo números largos) no abren la lista: se procesan con Enter.
        if (texto.length() < 2 || texto.matches("\\d{6,}")) {
            ocultarResultados();
            return;
        }
        List<Producto> encontrados = ctx.catalogo().buscar(texto, MAX_RESULTADOS);
        if (!encontrados.isEmpty() || !mostrarParecidos(texto)) {
            mostrarResultados(texto, encontrados);
        }
    }

    /**
     * «oxaca» no está, pero sí «Oaxaca». Se ofrecen sin elegir ninguno: que Enter no venda algo que nadie pidió.
     *
     * @return si hay algo parecido
     */
    private boolean mostrarParecidos(String texto) {
        List<Producto> parecidos = ctx.catalogo().parecidos(texto, MAX_RESULTADOS);
        if (parecidos.isEmpty()) {
            return false;
        }
        mostrarResultados(texto, parecidos);
        listaResultados.getSelectionModel().clearSelection();
        resultadosTitulo.setText("No hay «" + texto + "». ¿Buscabas esto?");
        return true;
    }

    private void mostrarResultados(String texto, List<Producto> productos) {
        listaResultados.getItems().setAll(productos);
        resultadosTitulo.setText(productos.isEmpty() ? "Sin resultados para «" + texto + "»"
                : productos.size() == 1 ? "1 producto encontrado" : productos.size() + " productos encontrados");
        listaResultados.setPrefHeight(productos.isEmpty() ? ALTO_RESULTADO : Math.min(7, productos.size()) * ALTO_RESULTADO + 2);
        if (!productos.isEmpty()) {
            listaResultados.getSelectionModel().selectFirst();
            listaResultados.scrollTo(0);
        }
        if (!panelResultados.isVisible()) {
            panelResultados.setVisible(true);
            Animations.fadeIn(panelResultados, Duration.millis(120)).playFromStart();
        }
    }

    private void mostrarMasVendidos() {
        List<Producto> frecuentes = ctx.catalogo().masVendidos(30, 8);
        if (frecuentes.isEmpty()) {
            avisos.infoUnico("mas-vendidos", "Aún no hay ventas para sugerir lo más vendido. Escribe el nombre del producto.");
            return;
        }
        mostrarResultados("", frecuentes);
        resultadosTitulo.setText("Lo más vendido aquí (últimos 30 días)");
    }

    private void ocultarResultados() {
        esperaBusqueda.stop();
        panelResultados.setVisible(false);
    }

    private void moverSeleccion(int delta) {
        if (panelResultados.isVisible() && !listaResultados.getItems().isEmpty()) {
            int i = Math.max(0, Math.min(listaResultados.getItems().size() - 1,
                    listaResultados.getSelectionModel().getSelectedIndex() + delta));
            listaResultados.getSelectionModel().select(i);
            listaResultados.scrollTo(Math.max(0, i - 3));
        } else if (carrito.vacio() && (campoBusqueda.getText() == null || campoBusqueda.getText().isBlank())) {
            // Sin venta en curso, la flecha abre lo más vendido.
            mostrarMasVendidos();
        } else if (!carrito.vacio()) {
            int actual = tablaCarrito.getSelectionModel().getSelectedIndex();
            int i = Math.max(0, Math.min(carrito.lineas().size() - 1, (actual < 0 ? carrito.lineas().size() : actual) + delta));
            tablaCarrito.getSelectionModel().select(i);
            tablaCarrito.scrollTo(i);
        }
    }

    private void fijarMultiplicador(BigDecimal valor) {
        multiplicadorPendiente = valor != null && valor.signum() > 0 ? valor : null;
        multiplicador.setVisible(multiplicadorPendiente != null);
        if (multiplicadorPendiente != null) {
            multiplicador.setText("× " + multiplicadorPendiente.stripTrailingZeros().toPlainString());
            Animations.pulse(multiplicador).playFromStart();
        }
    }

    /** Agrega un producto; si es a granel y no trae peso, lo pide. */
    private void agregar(Producto producto, BigDecimal cantidad) {
        if (!cajaAbierta()) {
            return;
        }
        if (existenciaActual(producto).signum() <= 0) {
            ctx.catalogo().recargar(List.of(producto.productoId())); // pudo llegar un surtido desde la última venta
        }
        if (existenciaActual(producto).signum() <= 0) {
            rechazarPorExistencia(producto.nombre() + " ya no tiene existencia", producto);
            return;
        }
        BigDecimal cantidadFinal = cantidad != null ? cantidad : multiplicadorPendiente;
        if (cantidadFinal == null && producto.unidad().esGranel()) {
            // Si se cancela el peso, lo que se escribió no se debe juntar con lo siguiente.
            campoBusqueda.clear();
            ocultarResultados();
            DialogoCantidad.mostrar(dialogos, producto, null, c -> confirmarAgregado(producto, c));
            return;
        }
        confirmarAgregado(producto, cantidadFinal == null ? BigDecimal.ONE : cantidadFinal);
    }

    private void confirmarAgregado(Producto producto, BigDecimal cantidad) {
        if (!producto.unidad().esGranel() && cantidad.stripTrailingZeros().scale() > 0) {
            avisos.advertencia(producto.nombre() + " se vende por pieza completa: escribe un número sin punto.");
            limpiarCaptura();
            return;
        }
        BigDecimal normalizada = producto.unidad().normalizar(cantidad);
        if (normalizada.signum() <= 0) {
            avisos.advertencia("La cantidad debe ser mayor a cero.");
            limpiarCaptura();
            return;
        }
        if (!alcanza(producto, null, normalizada)) {
            return;
        }
        long totalAntes = carrito.total();
        LineaVenta linea = carrito.agregar(producto, normalizada);
        limpiarCaptura();
        resaltar(linea);
        mostrarUltimo(producto, normalizada, linea.precioAplicado(), carrito.total() - totalAntes,
                linea.getPrecioCaja(), linea.getVariosPrecios());
    }

    /** Existencia del producto en la sucursal según el catálogo (se recarga después de cada venta). */
    private BigDecimal existenciaActual(Producto producto) {
        return ctx.catalogo().porId(producto.id()).map(Producto::existencia).orElse(producto.existencia());
    }

    /**
     * Revisa que la venta, con este cambio, no pida más de lo que hay del producto; si no alcanza
     * lo avisa y no se debe aplicar.
     *
     * @param reemplaza renglón al que se le cambia la cantidad, o {@code null} si se agrega
     */
    private boolean alcanza(Producto producto, LineaVenta reemplaza, BigDecimal cantidad) {
        // El que cambia va primero: el aviso lleva el nombre de la presentación que se está agregando.
        List<VentaService.Renglon> renglones = new ArrayList<>();
        renglones.add(new VentaService.Renglon(producto, cantidad));
        for (LineaVenta l : carrito.lineas()) {
            if (l != reemplaza) {
                renglones.add(new VentaService.Renglon(l.producto(), l.getCantidad()));
            }
        }
        Optional<VentaService.Faltante> falta = faltaDe(producto, renglones);
        if (falta.isPresent()) {
            ctx.catalogo().recargar(List.of(producto.productoId()));
            falta = faltaDe(producto, renglones);
        }
        falta.ifPresent(f -> rechazarPorExistencia(f.mensaje(), producto));
        return falta.isEmpty();
    }

    private Optional<VentaService.Faltante> faltaDe(Producto producto, List<VentaService.Renglon> renglones) {
        return VentaService.faltantes(renglones, this::existenciaActual).stream()
                .filter(f -> f.productoId().equals(producto.productoId()))
                .findFirst();
    }

    private void rechazarPorExistencia(String mensaje, Producto producto) {
        String motivo = ctx.catalogo().porQueNoSeVende(producto.productoId());
        avisos.error(mensaje + "." + (motivo.isEmpty() ? " No se puede vender más de lo que hay." : motivo));
        Animations.shakeX(campoBusqueda, 6).playFromStart();
        limpiarCaptura();
    }

    private void limpiarCaptura() {
        campoBusqueda.clear();
        fijarMultiplicador(null);
        ocultarResultados();
        enfocarBusqueda();
    }

    private void enfocarBusqueda() {
        campoBusqueda.requestFocus();
        campoBusqueda.selectAll();
    }

    private void resaltar(LineaVenta linea) {
        if (apagarBrillo != null) {
            apagarBrillo.stop();
        }
        brillo.set(BRILLO);
        resaltada.set(linea);
        tablaCarrito.getSelectionModel().select(linea);
        tablaCarrito.scrollTo(linea);
        // Con las animaciones apagadas se ve encendido un momento y se quita, sin desvanecerse.
        apagarBrillo = new Timeline(new KeyFrame(Duration.millis(250), new KeyValue(brillo, BRILLO)),
                new KeyFrame(Duration.millis(900), new KeyValue(brillo,
                        com.cremerias.puntoventa.ui.componentes.Diseno.movimientoReducido() ? BRILLO : 0,
                        Interpolator.EASE_BOTH)));
        apagarBrillo.setOnFinished(e -> resaltada.set(null));
        apagarBrillo.play();
    }

    private void mostrarUltimo(Producto producto, BigDecimal cantidad, long precio, long importe, String precioCaja,
                                String variosPrecios) {
        ultimoNombre.setText(producto.nombre());
        String piezas = producto.cuantos(cantidad);
        // Con precio de caja el importe no es cantidad × precio de pieza: se dice por qué.
        ultimoDetalle.setText(precioCaja != null ? piezas + "  ·  con precio de caja"
                : variosPrecios != null ? variosPrecios
                // El precio que se cobró: con promoción o mayoreo no es el de lista.
                : piezas + "  ×  " + Dinero.formatear(precio)
                        + (producto.unidad() == Unidad.KG ? " /kg" : ""));
        ultimoImporte.setText("+" + Dinero.formatear(importe));
        hayUltimo = true;
        mostrarUltimoSiCabe();
        Animations.fadeInRight(tarjetaUltimo, Duration.millis(260)).playFromStart();
    }

    private void ocultarUltimo() {
        hayUltimo = false;
        mostrarUltimoSiCabe();
    }

    /**
     * En una pantalla baja no cabe toda la columna de acciones. Primero cede «Último agregado» (es el renglón
     * que queda resaltado en la venta) y, si todavía falta, se aprietan los márgenes: la cuenta y «Cobrar»
     * siempre se ven completos.
     * <p>Siempre se mide empezando sin apretar: apretados, los botones piden menos, parecía que ya cabían, se
     * aflojaban y la pantalla parpadeaba sin parar.
     */
    private void acomodarAlto() {
        double alto = raiz.getHeight();
        if (alto <= 0) {
            return;
        }
        raiz.pseudoClassStateChanged(MUY_BAJA, false);
        raiz.pseudoClassStateChanged(BAJA, false);
        altoNecesario = altoNecesario(MARGENES_Y_COBRAR, SEPARACION);
        boolean baja = altoNecesario > alto;
        raiz.pseudoClassStateChanged(BAJA, baja);
        boolean muyBaja = baja && altoNecesario(MARGENES_Y_COBRAR_BAJA, SEPARACION_BAJA) > alto;
        raiz.pseudoClassStateChanged(MUY_BAJA, muyBaja);
        etiquetaRenglones.setVisible(!muyBaja); // ya no caben tres renglones; los artículos se siguen viendo
        etiquetaRenglones.setManaged(!muyBaja);
        mostrarUltimoSiCabe();
    }

    /** Lo que pide la columna de acciones, sin «Último agregado», con los estilos que tiene puestos ahora. */
    private double altoNecesario(double margenesYCobrar, double separacion) {
        raiz.applyCss();
        double necesita = margenesYCobrar;
        for (Node n : lateral.getChildren()) {
            if (n != tarjetaUltimo && n != botonCobrar && n.isManaged()) {
                necesita += n.minHeight(-1) + separacion;
            }
        }
        return necesita;
    }

    /** Aparte de {@link #acomodarAlto()}: se llama con cada producto y no hace falta volver a medir todo. */
    private void mostrarUltimoSiCabe() {
        tarjetaUltimo.setVisible(hayUltimo && altoNecesario + ALTO_ULTIMO + SEPARACION <= raiz.getHeight());
    }

    // =====================================================================
    // Edición del carrito
    // =====================================================================

    private LineaVenta seleccionada() {
        LineaVenta linea = tablaCarrito.getSelectionModel().getSelectedItem();
        return linea != null ? linea : (carrito.vacio() ? null : carrito.lineas().getLast());
    }

    private void ajustar(LineaVenta linea, int delta) {
        if (linea == null) {
            return;
        }
        if (linea.producto().unidad().esGranel()) {
            editarCantidad(linea);
            return;
        }
        BigDecimal nueva = linea.getCantidad().add(BigDecimal.valueOf(delta));
        if (nueva.signum() <= 0) {
            quitar(linea);
            return;
        }
        if (delta > 0 && !alcanza(linea.producto(), linea, nueva)) {
            return;
        }
        carrito.cambiarCantidad(linea, nueva);
        resaltar(linea);
        enfocarBusqueda();
    }

    private void editarCantidadSeleccionada() {
        LineaVenta linea = seleccionada();
        if (linea == null) {
            avisos.info("Primero agrega un producto.");
            return;
        }
        editarCantidad(linea);
    }

    private void editarCantidad(LineaVenta linea) {
        if (linea == null) {
            return;
        }
        DialogoCantidad.mostrar(dialogos, linea.producto(), linea.getCantidad(), c -> {
            if (c.compareTo(linea.getCantidad()) > 0 && !alcanza(linea.producto(), linea, c)) {
                return;
            }
            carrito.cambiarCantidad(linea, c);
            resaltar(linea);
            enfocarBusqueda();
        });
    }

    private void quitarSeleccionada() {
        LineaVenta linea = tablaCarrito.getSelectionModel().getSelectedItem();
        if (linea == null && !carrito.vacio()) {
            linea = carrito.lineas().getLast();
        }
        quitar(linea);
    }

    /** Cambia con cada venta que se cobra, se cancela o se pone en espera. */
    private int ventaEnCurso;
    private boolean revisandoLoUltimo;

    private void vaciarCarrito() {
        ventaEnCurso++;
        carrito.vaciar();
        avisos.quitar(DE_LA_VENTA);
    }

    private void quitar(LineaVenta linea) {
        if (linea == null) {
            return;
        }
        int indice = carrito.lineas().indexOf(linea);
        carrito.quitar(linea);
        if (carrito.vacio()) {
            ocultarUltimo();
        } else {
            tablaCarrito.getSelectionModel().select(Math.min(indice, carrito.lineas().size() - 1));
        }
        int venta = ventaEnCurso;
        avisos.conAccion("Se quitó " + linea.producto().nombre() + ".", "Deshacer", () -> {
            if (venta != ventaEnCurso) {
                avisos.info("Esa venta ya terminó: no se agregó nada a la de ahora.");
                return;
            }
            carrito.lineas().add(Math.min(indice, carrito.lineas().size()), linea);
            resaltar(linea);
        });
        enfocarBusqueda();
    }

    private void cancelarVenta() {
        if (carrito.vacio()) {
            avisos.info(cambioPendiente == null ? "No hay una venta en curso."
                    : "El cliente no se llevó nada a cambio: la siguiente venta ya es de otra persona.");
            cambioPendiente = null;
            return;
        }
        DialogoConfirmacion.mostrar(dialogos, "¿Cancelar la venta en curso?",
                (carrito.lineas().size() == 1 ? "Se quitará el producto capturado." : "Se quitarán los " + carrito.lineas().size()
                        + " productos capturados.") + " Esta venta aún no se ha cobrado.",
                "Sí, cancelar venta", true, () -> {
                    vaciarCarrito();
                    cambioPendiente = null; // el cambio ya no se cobró: la venta de otro cliente no es suya
                    ocultarUltimo();
                    avisos.info("Venta cancelada.");
                    enfocarBusqueda();
                });
    }

    // =====================================================================
    // Cobro
    // =====================================================================

    @FXML
    private void onCobrar() {
        if (!cajaAbierta()) {
            return;
        }
        if (carrito.vacio()) {
            avisos.advertenciaDe(VENTA_VACIA, "Agrega productos antes de cobrar.");
            enfocarBusqueda();
            return;
        }
        ocultarResultados();
        ponerAlDia();
        List<LineaVenta> yaNo = carrito.lineas().stream()
                .filter(l -> ctx.catalogo().porId(l.producto().id()).isEmpty()).toList();
        if (!yaNo.isEmpty()) {
            DialogoConfirmacion.mostrar(dialogos, "Hay algo que ya no se vende",
                    String.join("\n", yaNo.stream().map(l -> "• " + l.producto().nombre()).distinct().toList())
                            + "\n\nLa sede principal lo quitó mientras hacías la venta.",
                    "Quitarlo de la venta", false, () -> {
                        yaNo.forEach(carrito::quitar);
                        avisos.info(carrito.vacio() ? "La venta quedó vacía." : "Listo. Revisa el total y cobra.");
                        enfocarBusqueda();
                    });
            return;
        }
        List<VentaService.Faltante> faltan = VentaService.faltantes(renglonesCarrito(), this::existenciaActual);
        if (!faltan.isEmpty()) {
            DialogoConfirmacion.mostrar(dialogos, "No hay existencia suficiente",
                    String.join("\n", faltan.stream().map(f -> "• " + f.mensaje() + "."
                            + ctx.catalogo().porQueNoSeVende(f.productoId())).toList())
                            + "\n\n«Ajustar a lo que hay» baja esas cantidades a lo disponible (y quita lo que "
                            + "ya no hay) para que puedas cobrar.",
                    "Ajustar a lo que hay", false, this::ajustarCarritoAExistencia);
            return;
        }
        avisos.quitarErrores();
        revisarLoUltimo();
    }

    /**
     * Si queda poco y la tienda usa más de una caja, se aparta en la nube para que la otra no venda lo mismo. Casi
     * siempre no hay nada que revisar y el cobro se abre al momento.
     */
    private void revisarLoUltimo() {
        String ventaId = Ids.nuevo();
        List<UltimasPiezas.Escaso> escasos = List.of();
        try {
            escasos = ctx.ultimasPiezas().revisar(renglonesCarrito(), turno.sucursalId());
        } catch (RuntimeException e) {
            log.warn("No se pudo ver si queda poco; se cobra como siempre", e);
        }
        if (escasos.isEmpty()) {
            abrirCobro(ventaId, false);
            return;
        }
        if (revisandoLoUltimo) {
            return;
        }
        revisandoLoUltimo = true;
        // Casi siempre contesta antes: solo se avisa si el internet va lento.
        javafx.animation.PauseTransition tarda = new javafx.animation.PauseTransition(javafx.util.Duration.millis(600));
        tarda.setOnFinished(x -> avisos.info("Revisando con las otras cajas…"));
        tarda.play();
        List<UltimasPiezas.Escaso> revisar = escasos;
        String sucursalId = turno.sucursalId();
        int venta = ventaEnCurso;
        List<VentaService.Renglon> renglones = renglonesCarrito();
        Cargador.ejecutar(() -> ctx.sincronizador().apartarMercancia(sucursalId, ventaId, revisar), r -> {
            tarda.stop();
            revisandoLoUltimo = false;
            if (venta != ventaEnCurso || !renglones.equals(renglonesCarrito()) || dialogos.hayAbierto()) {
                // Se siguió capturando mientras contestaba: se vuelve a cobrar con lo que hay ahora.
                soltar(ventaId);
                return;
            }
            switch (r.estado()) {
                case APARTADA -> abrirCobro(ventaId, true);
                case NO_APLICA -> abrirCobro(ventaId, false);
                default -> preguntarPorLoUltimo(ventaId, revisar, r);
            }
        }, e -> {
            tarda.stop();
            revisandoLoUltimo = false;
            abrirCobro(ventaId, false);
        });
    }

    /** Quien cobra tiene la mercancía enfrente: es quien de verdad sabe si todavía hay. */
    private void preguntarPorLoUltimo(String ventaId, List<UltimasPiezas.Escaso> escasos, MercanciaApartada.Resultado r) {
        String titulo;
        String porque;
        List<UltimasPiezas.Escaso> cuales = escasos;
        if (r.estado() == MercanciaApartada.Estado.NO_ALCANZA) {
            java.util.Set<String> faltan = r.faltan().stream().map(MercanciaApartada.Falta::productoId)
                    .collect(java.util.stream.Collectors.toSet());
            cuales = escasos.stream().filter(e -> faltan.contains(e.productoId())).toList();
            String otra = r.faltan().stream().map(MercanciaApartada.Falta::otraCaja).filter(java.util.Objects::nonNull)
                    .findFirst().orElse(null);
            titulo = "Parece que otra caja vendió lo último";
            porque = otra == null ? "Otra caja de la tienda acaba de vender de esto:" : otra + " está cobrando esto ahora:";
        } else {
            titulo = "¿Tienes aquí la mercancía?";
            porque = (r.sinSenal().isEmpty() ? "Queda poco y ahora no se puede revisar con las otras cajas:"
                    : "Queda poco y no se sabe qué ha vendido " + String.join(" ni ", r.sinSenal()) + ", que está sin internet:");
        }
        DialogoConfirmacion.mostrar(dialogos, titulo, porque + "\n\n"
                        + String.join("\n", cuales.stream().map(e -> "• " + e.nombre() + ": lleva "
                                + Cantidades.formatear(e.unidadBase(), e.pide())).toList())
                        + "\n\nSi la tienes en la mano, cóbrala. Si no, regresa y quítala de la venta.",
                "Sí la tengo, cobrar", r.estado() == MercanciaApartada.Estado.NO_ALCANZA, () -> abrirCobro(ventaId, true), () -> {
                    soltar(ventaId);
                    enfocarBusqueda();
                });
    }

    private void abrirCobro(String ventaId, boolean apartada) {
        DialogoCobro.mostrar(dialogos, carrito.total(), ctx.catalogo()::esCodigoDeBarras,
                pagos -> registrarVenta(ventaId, pagos, apartada), () -> {
                    if (apartada) {
                        soltar(ventaId);
                    }
                });
    }

    private void soltar(String ventaId) {
        Cargador.ejecutar(() -> {
            ctx.sincronizador().soltarMercancia(ventaId);
            return null;
        }, x -> { }, e -> { });
    }

    private void ajustarCarritoAExistencia() {
        List<LineaVenta> lineas = List.copyOf(carrito.lineas());
        List<BigDecimal> cantidades = VentaService.ajustarAExistencia(renglonesCarrito(), this::existenciaActual);
        int quitados = 0;
        for (int i = 0; i < lineas.size(); i++) {
            BigDecimal nueva = cantidades.get(i);
            if (nueva.signum() <= 0) {
                carrito.quitar(lineas.get(i));
                quitados++;
            } else if (nueva.compareTo(lineas.get(i).getCantidad()) != 0) {
                carrito.cambiarCantidad(lineas.get(i), nueva);
            }
        }
        avisos.info(carrito.vacio() ? "Ninguno de esos productos tiene existencia; la venta quedó vacía."
                : "Cantidades ajustadas a lo que hay" + (quitados > 0 ? " · se quitaron " + quitados : "")
                        + ". Revisa el total y cobra.");
        enfocarBusqueda();
    }

    /**
     * Vuelve a leer precios y existencias y los pone en la venta en curso. Otra caja pudo acabarse lo que
     * tenía el precio de antes: sin esto se le diría un total al cliente y se cobraría otro.
     */
    private void ponerAlDia() {
        long antes = carrito.total();
        try {
            ctx.catalogo().recargar(carrito.lineas().stream().map(l -> l.producto().productoId()).toList());
        } catch (RuntimeException e) {
            log.warn("No se pudieron releer los precios; al guardar se revisan de nuevo", e);
            return;
        }
        if (carrito.vacio()) {
            return;
        }
        int elegida = tablaCarrito.getSelectionModel().getSelectedIndex();
        carrito.reemplazar(carrito.lineas().stream()
                .map(l -> ctx.catalogo().porId(l.producto().id()).map(p -> new LineaVenta(p, l.getCantidad())).orElse(l))
                .toList());
        tablaCarrito.getSelectionModel().select(elegida);
        if (carrito.total() != antes) {
            avisos.advertencia("Un precio cambió mientras capturabas: eran " + Dinero.formatear(antes) + " y ahora son "
                    + Dinero.formatear(carrito.total()) + ".");
        }
    }

    private List<VentaService.Renglon> renglonesCarrito() {
        return carrito.lineas().stream()
                .map(l -> new VentaService.Renglon(l.producto(), l.getCantidad()))
                .toList();
    }

    private void registrarVenta(String ventaId, List<Pago> pagos, boolean apartada) {
        if (!cajaAbierta()) {
            return;
        }
        Ticket ticket;
        long seLeDijo = carrito.total();
        List<String> vendidos = carrito.lineas().stream().map(l -> l.producto().productoId()).toList();
        try {
            ticket = ctx.ventas().registrar(ventaId, renglonesCarrito(), pagos, sesion, turno);
        } catch (RuntimeException e) {
            log.error("No se pudo registrar la venta", e);
            if (apartada) {
                soltar(ventaId);
            }
            // Otra caja pudo vender mientras tanto: al volver a cobrar ya van la existencia y el precio nuevos.
            ponerAlDia();
            DialogoConfirmacion.aviso(dialogos, "No se pudo registrar la venta",
                    mensaje(e) + "\n\nLos productos siguen en pantalla; no se perdió nada.", true);
            return;
        }
        vaciarCarrito();
        ocultarUltimo();
        if (ticket.totalCentavos() != seLeDijo) {
            avisos.advertencia("El precio cambió justo al cobrar: fueron " + Dinero.formatear(ticket.totalCentavos())
                    + " y no " + Dinero.formatear(seLeDijo) + ". Revisa el cambio.");
        }
        ligarCambio(ticket);
        ctx.catalogo().recargar(vendidos);
        // Lo demás de la tienda (precios nuevos, lo que vendió otra caja) se repasa sin hacer esperar al cliente.
        Cargador.ejecutar(() -> {
            ctx.catalogo().repasar();
            return null;
        }, x -> { }, e -> log.warn("No se pudo repasar el catálogo", e));
        raiz.fireEvent(new Event(VENTA_REGISTRADA));
        ctx.sincronizador().revisarAhora();
        actualizarInfoTurno();
        revisarSinVenta();
        DialogoVentaExitosa.mostrar(dialogos, ticket, () -> imprimir(TicketTexto.lineasVenta(ticket)), this::enfocarBusqueda,
                letra -> {
                    if (ticket.cambioCentavos() > 0) {
                        avisos.exito("Cambio de la venta anterior: " + Dinero.formatear(ticket.cambioCentavos()));
                    }
                    enfocarBusqueda();
                    lector.tecla(letra, System.nanoTime() / 1_000_000);
                    campoBusqueda.setText(letra);
                    campoBusqueda.end();
                });
    }

    private void imprimir(List<TicketTexto.Linea> lineas) {
        String error = Impresion.imprimir(lineas);
        if (error == null) {
            avisos.exito("Ticket enviado a la impresora.");
        } else {
            avisos.error(error);
        }
    }

    // =====================================================================
    // Ventas en espera
    // =====================================================================

    private void ponerEnEspera() {
        if (!cajaAbierta()) {
            return;
        }
        if (carrito.vacio()) {
            avisos.info("No hay una venta en curso para poner en espera.");
            return;
        }
        if (guardarEnEspera()) {
            avisos.exito("Venta en espera. Recupérala con F4.");
            enfocarBusqueda();
        }
    }

    /** Aparta la venta de la pantalla, sin preguntar nada: en la lista se reconoce por lo que lleva. */
    private boolean guardarEnEspera() {
        try {
            // El cambio va con su venta: al recuperarla sigue siendo suyo y no del cliente de en medio.
            ctx.ventasEspera().ponerEnEspera(sesion.usuario().id(), null,
                    List.copyOf(carrito.lineas()), cambioPendiente);
        } catch (RuntimeException e) {
            log.error("No se pudo guardar la venta en espera", e);
            avisos.error("No se pudo poner en espera: " + mensaje(e));
            return false;
        }
        cambioPendiente = null;
        restaurando = true;
        vaciarCarrito();
        restaurando = false;
        ocultarUltimo();
        actualizarContadorEspera();
        return true;
    }

    private void recuperarEspera() {
        if (!cajaAbierta()) {
            return;
        }
        List<VentaEspera> ventas = ctx.ventasEspera().listar();
        if (ventas.isEmpty()) {
            avisos.info("No hay ventas en espera.");
            return;
        }
        DialogoVentasEspera.mostrar(dialogos, ventas, v -> {
            // La que estaba en pantalla se aparta sola, y solo si de verdad se eligió otra: mirar la lista no la mueve.
            boolean habiaOtra = !carrito.vacio();
            if (habiaOtra && !guardarEnEspera()) {
                return;
            }
            // Mientras esperaba pudo cambiar un precio o quitarse un producto.
            ctx.catalogo().recargar();
            List<String> cambios = cargarRenglones(ctx.ventasEspera().recuperar(v.id()));
            cambioPendiente = v.cambioId();
            actualizarContadorEspera();
            if (carrito.total() != v.totalCentavos()) {
                cambios.add((cambios.isEmpty() ? "Un precio cambió mientras esperaba: eran " : "Eran ")
                        + Dinero.formatear(v.totalCentavos())
                        + " y ahora son " + Dinero.formatear(carrito.total()) + ".");
            }
            if (!cambios.isEmpty()) {
                avisos.advertenciaDe(DE_LA_VENTA, String.join(" ", cambios));
            } else {
                avisos.exito(habiaOtra ? "Venta recuperada. La que tenías quedó en espera." : "Venta recuperada.");
            }
            enfocarBusqueda();
        }, v -> DialogoConfirmacion.mostrar(dialogos, "¿Descartar la venta en espera?",
                "Se eliminará la de " + Dinero.formatear(v.totalCentavos()) + ": " + v.comoSeReconoce() + ".",
                "Descartar", true, () -> {
                    ctx.ventasEspera().descartar(v.id());
                    actualizarContadorEspera();
                    avisos.info("Venta en espera descartada.");
                }));
    }

    /** @return lo que hay que avisar, en un solo aviso para que uno no tape al otro; vacío si no cambió nada */
    private List<String> cargarRenglones(List<VentaEsperaRepository.Renglon> renglones) {
        List<LineaVenta> lineas = new ArrayList<>();
        List<String> faltantes = new ArrayList<>();
        for (VentaEsperaRepository.Renglon r : renglones) {
            Optional<Producto> producto = ctx.catalogo().porId(r.presentacionId());
            if (producto.isPresent()) {
                lineas.add(new LineaVenta(producto.get(), r.cantidad()));
            } else {
                faltantes.add("«" + (r.nombre() == null ? "Un producto" : r.nombre()) + "»");
            }
        }
        carrito.reemplazar(lineas);
        if (!lineas.isEmpty()) {
            LineaVenta ultima = lineas.getLast();
            mostrarUltimo(ultima.producto(), ultima.getCantidad(), ultima.precioAplicado(), ultima.getImporte(),
                    ultima.getPrecioCaja(), ultima.getVariosPrecios());
        }
        List<String> cambios = new ArrayList<>();
        if (!faltantes.isEmpty()) {
            cambios.add(switch (faltantes.size()) {
                case 1 -> faltantes.getFirst() + " ya no se vende y se quitó de la venta.";
                case 2, 3 -> String.join(", ", faltantes) + " ya no se venden y se quitaron de la venta.";
                default -> faltantes.size() + " productos ya no se venden y se quitaron de la venta: "
                        + String.join(", ", faltantes.subList(0, 3)) + "…";
            });
        }
        // Se dice cuál y cuánto hay: con veinte renglones, «1 producto» obligaba a revisarlos uno por uno.
        List<VentaService.Faltante> noAlcanzan = VentaService.faltantes(renglonesCarrito(), this::existenciaActual);
        if (noAlcanzan.size() == 1) {
            cambios.add(noAlcanzan.getFirst().mensaje() + ". Ajústalo antes de cobrar.");
        } else if (!noAlcanzan.isEmpty()) {
            cambios.add("Ya no alcanza la existencia de " + noAlcanzan.stream().limit(3)
                    .map(f -> "«" + f.nombre() + "»").collect(java.util.stream.Collectors.joining(", "))
                    + (noAlcanzan.size() > 3 ? " y " + (noAlcanzan.size() - 3) + " más" : "")
                    + ". Al cobrar puedes ajustarlos a lo que hay.");
        }
        return cambios;
    }

    private void autoguardar() {
        try {
            ctx.ventasEspera().autoguardar(sesion.usuario().id(), List.copyOf(carrito.lineas()), cambioPendiente);
        } catch (RuntimeException e) {
            log.warn("No se pudo autoguardar la venta en curso", e);
        }
    }

    private void actualizarContadorEspera() {
        int n = ctx.ventasEspera().contar();
        textoRecuperar.setText(n == 0 ? "Recuperar" : "Recuperar (" + n + ")");
        textoRecuperar.getParent().pseudoClassStateChanged(PseudoClass.getPseudoClass("con-pendientes"), n > 0);
    }

    // =====================================================================
    // Turno: ventas, movimientos y corte
    // =====================================================================

    private void verVentasTurno() {
        if (sinTurnoQueVer() || !cajaAbierta()) {
            return;
        }
        Runnable[] refrescar = new Runnable[1];
        refrescar[0] = DialogoVentasTurno.mostrar(dialogos, () -> ctx.ventas().delTurno(turno.id()),
                codigo -> ctx.devoluciones().leer(codigo).map(DevolucionService.Leido::nombre).orElse(null),
                this::verTicket, v -> cancelarVentaRegistrada(v, refrescar[0]), v -> devolver(v.id(), refrescar[0]));
    }

    // =====================================================================
    // Devoluciones de clientes
    // =====================================================================

    /**
     * F7: devolución de un ticket de esta sucursal (de este turno o de días anteriores), por el número de
     * su folio. También la abre el supervisor desde «Devoluciones».
     */
    public void devolucion() {
        if (!cajaAbierta()) {
            return;
        }
        List<DevolucionService.VentaDevolvible> tickets = new ArrayList<>();
        DevolucionService.Leido[] sinTicket = new DevolucionService.Leido[1];
        DialogoTexto.mostrar(dialogos, "Devolución",
                "Escribe el folio del ticket que trae el cliente. Basta el número del final: de «…-000123», 123. "
                        + "Si no trae el ticket, escanea lo que regresa.",
                "mdi2k-keyboard-return", "Folio del ticket o código del producto", "Ej. 123", true, "Buscar", folio -> {
                    try {
                        tickets.clear();
                        sinTicket[0] = null;
                        tickets.addAll(ctx.devoluciones().buscarVentas(folio, sesion.usuario().sucursalId()));
                        var producto = tickets.isEmpty() ? ctx.devoluciones().leer(folio) : Optional.<DevolucionService.Leido>empty();
                        if (producto.isPresent()) {
                            tickets.addAll(ctx.devoluciones().conProducto(producto.get().productoId(), sesion.usuario().sucursalId()));
                            if (tickets.isEmpty()) {
                                return "En esta sucursal no se ha vendido " + producto.get().nombre() + " en los últimos "
                                        + DevolucionService.DIAS_SIN_TICKET + " días, o ya se devolvió.";
                            }
                            sinTicket[0] = producto.get();
                        }
                    } catch (RuntimeException e) {
                        return mensaje(e);
                    }
                    if (tickets.isEmpty() && folio.strip().matches("\\d{8,}")) {
                        return "Ese código no es de ningún producto. Escribe el número del ticket o busca la venta en Ventas (F5).";
                    }
                    return tickets.isEmpty() ? "No encontramos el ticket " + folio + " en esta sucursal. Si se acaba de cobrar "
                            + "en otra caja, espera un minuto o haz la devolución en esa caja." : null;
                }, folio -> {
                    if (sinTicket[0] != null) {
                        DevolucionService.Leido leido = sinTicket[0];
                        DialogoElegirTicket.conProducto(dialogos, tickets, leido.productoId(), leido.nombre(),
                                t -> abrirDevolucion(t, leido, () -> { }));
                    } else if (tickets.size() == 1) {
                        abrirDevolucion(tickets.getFirst(), () -> { });
                    } else {
                        DialogoElegirTicket.mostrar(dialogos, tickets, t -> abrirDevolucion(t, () -> { }));
                    }
                });
    }

    private void devolver(String ventaId, Runnable refrescar) {
        DevolucionService.VentaDevolvible venta;
        try {
            venta = ctx.devoluciones().venta(ventaId);
        } catch (RuntimeException e) {
            avisos.error(mensaje(e));
            return;
        }
        abrirDevolucion(venta, refrescar);
    }

    private void abrirDevolucion(DevolucionService.VentaDevolvible venta, Runnable refrescar) {
        abrirDevolucion(venta, null, refrescar);
    }

    /** @param leido lo que ya se escaneó para encontrar el ticket, o nulo: queda contado */
    private void abrirDevolucion(DevolucionService.VentaDevolvible venta, DevolucionService.Leido leido, Runnable refrescar) {
        if (venta.cancelada()) {
            avisos.advertencia("La venta " + venta.folio() + " está cancelada: no hay nada que devolver.");
            return;
        }
        if (!venta.algoPorDevolver()) {
            avisos.advertencia("Del ticket " + venta.folio() + " ya se devolvió todo.");
            return;
        }
        DialogoDevolucion.mostrar(dialogos, avisos, ctx.devoluciones(), venta, leido, turno, sesion.usuario(),
                ctx.nombreSucursal(sesion.usuario().sucursalId()), this::autorizar,
                (d, seguir) -> unaSolaVez(d, venta.ventaId(), "Devolver", seguir), resultado -> {
                    if (resultado.tipo() == DevolucionService.Tipo.CAMBIO) {
                        cambioPendiente = resultado.id();
                        avisos.info("Cobra los productos del cambio: la siguiente venta quedará ligada a "
                                + resultado.folio() + ".");
                    }
                    refrescar.run();
                    ctx.catalogo().recargar();
                    actualizarInfoTurno();
                    ctx.sincronizador().revisarAhora();
                });
    }

    /** La venta que se cobra después de un cambio queda ligada a la devolución. */
    private void ligarCambio(Ticket ticket) {
        if (cambioPendiente == null) {
            return;
        }
        try {
            ctx.devoluciones().ligarCambio(cambioPendiente, ticket.ventaId());
        } catch (RuntimeException e) {
            log.warn("No se pudo ligar el cambio {} con la venta {}", cambioPendiente, ticket.folio(), e);
        }
        cambioPendiente = null;
    }

    private void verTicket(VentaResumen venta) {
        Ticket ticket = ctx.ventas().ticket(venta.id());
        DialogoTicket.mostrar(dialogos, avisos, "Ticket " + ticket.folio(),
                ticket.cancelada() ? "Venta cancelada" : "Total " + Dinero.formatear(ticket.totalCentavos()),
                TicketTexto.lineasCopia(ticket), null);
    }

    /** Con dos cajas en la tienda, la misma venta no se devuelve o se cancela en las dos: el dinero saldría dos veces. */
    private void unaSolaVez(Dialogo d, String ventaId, String accion, Runnable seguir) {
        java.util.List<String> clave = ctx.ultimasPiezas().hayOtrasCajas(turno.sucursalId())
                ? List.of(com.cremerias.puntoventa.sync.Apartados.regreso(ventaId, ctx.devoluciones().cuantas(ventaId))) : List.of();
        com.cremerias.puntoventa.ui.componentes.UnaSolaComputadora.revisar(ctx.sincronizador(), dialogos, d, clave,
                () -> ctx.devoluciones().soloAqui(ventaId), accion, "el dinero sale dos veces y la mercancía se cuenta doble", seguir);
    }

    private void cancelarVentaRegistrada(VentaResumen venta, Runnable refrescar) {
        LoQueRegresa regresa = new LoQueRegresa(ctx.ventas().productosDeVenta(venta.id()));
        DialogoTexto.motivo(dialogos, "Cancelar venta " + venta.folio(),
                "Total " + Dinero.formatear(venta.totalCentavos()) + ".",
                "mdi2c-close-circle-outline", "Motivo de la cancelación", "Ej. El cliente devolvió la mercancía",
                "Cancelar la venta", List.of("El cliente no se lo llevó", "Se cobró dos veces", "Producto equivocado", "Ya no lo quiso"),
                regresa, regresa::problema,
                motivo -> autorizar("cancelar la venta " + venta.folio() + regresa.paraAutorizar(), autorizador -> unaSolaVez(null, venta.id(), "Cancelar", () -> {
                            try {
                                ctx.ventas().cancelar(venta.id(), turno, sesion.usuario(), autorizador, motivo,
                                        regresa.perdidos());
                            } catch (RuntimeException e) {
                                avisos.error(mensaje(e));
                                return;
                            }
                            refrescar.run();
                            ctx.catalogo().recargar();
                            actualizarInfoTurno();
                            revisarSinVenta();
                            ctx.sincronizador().revisarAhora();
                            avisos.exito("Venta " + venta.folio() + " cancelada. " + comoSeRegresa(venta));
                        })));
    }

    /** «Entrega $20.00 en efectivo y cancela $24.50 en la terminal»: se regresa como se pagó. */
    private String comoSeRegresa(VentaResumen venta) {
        Ticket t = ctx.ventas().ticket(venta.id());
        List<String> partes = new java.util.ArrayList<>();
        for (Ticket.PagoTicket p : t.pagos()) {
            long monto = p.recibidoCentavos() - (p.metodo() == com.cremerias.puntoventa.model.MetodoPago.EFECTIVO
                    ? t.cambioCentavos() : 0);
            if (monto > 0) {
                partes.add(switch (p.metodo()) {
                    case EFECTIVO -> "entrega " + Dinero.formatear(monto) + " en efectivo";
                    case TARJETA -> "cancela " + Dinero.formatear(monto) + " en la terminal";
                    case TRANSFERENCIA -> "regresa " + Dinero.formatear(monto) + " por transferencia";
                });
            }
        }
        String texto = String.join(" y ", partes);
        return texto.isEmpty() ? "" : Character.toUpperCase(texto.charAt(0)) + texto.substring(1) + ".";
    }

    private void movimientoCaja() {
        boolean sinTurno = turno == null;
        if (!cajaAbierta()) {
            return;
        }
        if (sinTurno) {
            // Primero se contesta con cuánto se empieza: de ahí sale el efectivo que se puede retirar.
            Platform.runLater(() -> dialogos.cuandoNoHayaAbiertos(this::pedirMovimiento));
        } else {
            pedirMovimiento();
        }
    }

    private void pedirMovimiento() {
        if (turno == null) {
            return;
        }
        long disponible = ctx.caja().resumen(turno).efectivoEsperado();
        DialogoMovimientoCaja.mostrar(dialogos, disponible, deSucursal(), sesion.usuario().rol() == Rol.CAJERO, proveedoresActivos(), cuentaDeLaTienda(), (tipo, monto, concepto, cerrar, corregir) -> {
            if (tipo == TipoMovimiento.RETIRO) {
                autorizar("retiro de " + Dinero.formatear(monto),
                        autorizador -> registrarMovimiento(tipo, monto, concepto, autorizador, cerrar, corregir));
            } else {
                registrarMovimiento(tipo, monto, concepto, null, cerrar, corregir);
            }
        });
    }

    /** Lo que debe la tienda, para quien lo puede ver; el cajero no. */
    private com.cremerias.puntoventa.service.admin.CreditoService.Cuenta cuentaDeLaTienda() {
        if (sesion.usuario().rol() == Rol.CAJERO) {
            return null;
        }
        try {
            return ctx.admin().credito().cuenta(turno.sucursalId(), sesion.usuario());
        } catch (RuntimeException e) {
            // Sin ese dato la ventana abre igual; si su usuario ya no está activo, se le dice al registrar.
            log.warn("No se pudo leer lo que debe la tienda: {}", mensaje(e));
            return null;
        }
    }

    private List<String> proveedoresActivos() {
        return ctx.admin().compras().proveedores().stream()
                .filter(com.cremerias.puntoventa.service.admin.CompraService.Proveedor::activo)
                .map(com.cremerias.puntoventa.service.admin.CompraService.Proveedor::nombre).toList();
    }

    private void registrarMovimiento(TipoMovimiento tipo, long monto, String concepto, Usuario autorizador,
                                     Runnable cerrar, Runnable corregir) {
        String folio;
        try {
            folio = ctx.caja().registrarMovimiento(turno, tipo, monto, concepto, sesion.usuario(), autorizador);
        } catch (RuntimeException e) {
            avisos.error(mensaje(e));
            corregir.run();
            return;
        }
        cerrar.run();
        actualizarInfoTurno();
        ctx.sincronizador().revisarAhora();
        avisos.quitarErrores();
        avisos.exito(tipo == TipoMovimiento.RETIRO ? "Retiro de " + Dinero.formatear(monto) + " registrado."
                : "Entrada de " + Dinero.formatear(monto) + " registrada.");
        if (tipo == TipoMovimiento.RETIRO && com.cremerias.puntoventa.model.PagoAlmacen.es(concepto)) {
            DialogoTicket.mostrar(dialogos, avisos, "Comprobante del pago", "Mándalo con el dinero y pide que lo firmen.",
                    TicketTexto.lineasPagoAlmacen(folio, java.time.Instant.now(), ctx.nombreSucursal(turno.sucursalId()),
                            sesion.usuario().nombreCompleto(), autorizador == null || autorizador.id().equals(sesion.usuario().id())
                                    ? null : autorizador.nombreCompleto(), monto), null);
        }
    }

    /**
     * Después del corte no se abre otro turno: quedaría uno vacío a nombre de quien ya se va y el siguiente
     * encontraría la caja ocupada. Si vuelve a vender, se abre solo.
     */
    private void turnoTerminado(Turno cerrado) {
        enfocarBusqueda();
        if (!cerrado.usuarioId().equals(sesion.usuario().id())) {
            avisos.exito("Se hizo el corte de " + cerrado.usuarioNombre() + ". Ya puedes vender en tu propio turno.");
            return;
        }
        avisos.conAccion("Tu turno quedó cerrado. Si vuelves a vender, se abre otro solo.", "Cerrar sesión",
                navegador::cerrarSesionSinPreguntar);
    }

    /** Sin turno no hay ventas ni corte que ver: se dice, en vez de abrir uno solo para mostrarlo vacío. */
    private boolean sinTurnoQueVer() {
        if (turno == null && ctx.caja().turnoAbierto().isEmpty()) {
            avisos.info("No hay turno abierto. Se abre solo con la siguiente venta.");
            return true;
        }
        return false;
    }

    private static boolean deOtroDia(Turno t) {
        return t.abiertoEn().atZone(ZoneId.systemDefault()).toLocalDate().isBefore(java.time.LocalDate.now());
    }

    private void corteCaja() {
        if (sinTurnoQueVer() || !cajaAbierta()) {
            return;
        }
        if (!carrito.vacio()) {
            // En ventana y no en aviso: así se contesta con Enter, sin soltar el teclado.
            DialogoConfirmacion.mostrar(dialogos, "Hay una venta sin cobrar",
                    "Son " + Dinero.formatear(carrito.total()) + ". Si la dejas en espera no se pierde: la recuperas "
                            + "con F4 y la cobras después.",
                    "Dejar en espera y hacer el corte", false, () -> {
                        if (carrito.vacio() || guardarEnEspera()) {
                            corteCaja();
                        }
                    });
            return;
        }
        hacerCorte(turno);
    }

    /** Quien solo vende hace su propio corte; el de otra persona lo hace ella o un supervisor. */
    private boolean puedeCortar(Turno t) {
        return sesion.usuario().rol() != Rol.CAJERO || t.usuarioId().equals(sesion.usuario().id());
    }

    private void hacerCorte(Turno t) {
        if (!puedeCortar(t)) {
            // Se dice antes de contar el cajón: antes lo rechazaba al final y se perdía todo el conteo.
            avisos.advertencia("Este turno es de " + t.usuarioNombre() + ": su corte lo hace " + t.usuarioNombre()
                    + " o un supervisor.");
            return;
        }
        ResumenTurno resumen = ctx.caja().resumen(t);
        DialogoCorte.mostrar(dialogos, resumen, deSucursal(), (contado, notas) -> {
            ResumenTurno final_;
            try {
                final_ = ctx.caja().cerrar(t, contado, notas, sesion.usuario());
            } catch (RuntimeException e) {
                log.error("No se pudo cerrar el turno", e);
                avisos.error("No se pudo cerrar el turno: " + mensaje(e));
                return;
            }
            String sucursal = ctx.nombreSucursal(sesion.usuario().sucursalId());
            List<TicketTexto.Linea> texto = TicketTexto.lineasCorte(final_, contado, sucursal, Instant.now(), notas,
                    sesion.usuario().nombreCompleto(), deSucursal());
            long diferencia = contado - final_.efectivoEsperado();
            turno = null;
            actualizarInfoTurno();
            ctx.sincronizador().revisarAhora();
            DialogoTicket.mostrarHecho(dialogos, avisos, "Corte de caja realizado",
                    deSucursal() ? "Contaste " + Dinero.formatear(contado) + ". La sede principal lo revisa."
                            : diferencia == 0 ? "La caja cuadró exacto." : (diferencia < 0 ? "Faltante de " : "Sobrante de ")
                            + Dinero.formatear(Math.abs(diferencia)),
                    texto, () -> turnoTerminado(t));
        });
    }

    /** El supervisor entra casi siempre a otra cosa: si la caja la tiene alguien más, se le dice hasta que vaya a vender. */
    private void alEntrar() {
        boolean deOtro = ctx.caja().turnoAbierto().filter(t -> !t.usuarioId().equals(sesion.usuario().id())).isPresent();
        if (deOtro && sesion.usuario().rol() != Rol.CAJERO && ctx.ventasEspera().autoguardado(sesion.usuario().id())
                .filter(r -> !r.isEmpty()).isEmpty()) {
            actualizarInfoTurno();
            actualizarContadorEspera();
            enfocarBusqueda();
            return;
        }
        verificarTurno();
    }

    private void verificarTurno() {
        Optional<Turno> abierto = ctx.caja().turnoAbierto();
        if (abierto.isEmpty()) {
            // El supervisor entra casi siempre a otra cosa: su turno se abre hasta que venda, para no dejar la
            // caja ocupada. Si dejó una venta a medias, se abre de una vez para recuperarla.
            boolean vaAVender = sesion.usuario().rol() == com.cremerias.puntoventa.model.Rol.CAJERO
                    || ctx.ventasEspera().autoguardado(sesion.usuario().id()).filter(r -> !r.isEmpty()).isPresent();
            if (vaAVender) {
                abrirTurno();
            } else {
                actualizarInfoTurno();
                actualizarContadorEspera();
                enfocarBusqueda();
            }
            return;
        }
        Turno t = abierto.get();
        if (t.usuarioId().equals(sesion.usuario().id())) {
            turno = t;
            iniciarTurno();
            if (deOtroDia(t)) {
                avisos.conAccion("Tu caja sigue abierta desde otro día: haz su corte antes de seguir vendiendo.", "Hacer corte",
                        this::corteCaja);
            }
            return;
        }
        actualizarInfoTurno();
        Dialogo d = new Dialogo("Caja con turno abierto",
                "El turno de " + t.usuarioNombre() + (deOtroDia(t) ? " sigue abierto desde otro día."
                        : " sigue abierto desde las " + HORA.format(t.abiertoEn().atZone(ZoneId.systemDefault())) + "."),
                "mdi2a-alert-outline", Dialogo.Tono.ADVERTENCIA);
        // El turno es de otra tienda: vender ahí sacaría la mercancía de esa tienda.
        boolean deOtraTienda = sesion.usuario().rol() != Rol.ADMINISTRADOR
                && !java.util.Objects.equals(sesion.usuario().sucursalId(), t.sucursalId());
        Label texto = new Label(deOtraTienda
                ? "Ese turno es de otra tienda. Para vender aquí, pídele al administrador que haga el corte del de "
                + t.usuarioNombre() + "."
                : (puedeCortar(t) ? "Para vender con tu propio turno, primero haz el corte del de " + t.usuarioNombre()
                : "Para vender con tu propio turno, pídele a un supervisor que haga el corte del de " + t.usuarioNombre())
                + ". Si solo lo vas a cubrir un rato, vende en su turno: lo que cobres se suma a su corte.");
        texto.setWrapText(true);
        texto.getStyleClass().add("dialogo-texto");
        d.setContenido(texto);
        Button salir = d.agregarBoton("Cerrar sesión", "mdi2l-logout", () -> {
            d.cerrar();
            navegador.cerrarSesionSinPreguntar();
        }, deOtraTienda ? "accent" : "flat");
        d.separarBotones();
        if (puedeCortar(t)) {
            d.agregarBoton("Hacer su corte", "mdi2c-calculator-variant-outline", () -> {
                d.cerrar();
                hacerCorte(t);
            }, "");
        }
        if (deOtraTienda) {
            d.setFocoInicial(salir);
        } else {
            Button continuar = d.agregarBoton("Vender en su turno", null, () -> {
                d.cerrar();
                turno = t;
                iniciarTurno();
                // Lo que se escaneó antes de elegir también es de esta venta.
                if (campoBusqueda.getText() != null && !campoBusqueda.getText().isBlank()) {
                    Platform.runLater(this::procesarCaptura);
                }
            }, "accent");
            d.setFocoInicial(continuar);
        }
        // Se puede cerrar (X o Esc) para ir a otra sección del menú; la caja vuelve a preguntar al vender.
        d.setAlCancelar(() -> {
            d.cerrar();
            avisos.info("La caja sigue con el turno de " + t.usuarioNombre()
                    + ". Te volverá a preguntar cuando quieras vender.");
        });
        dialogos.mostrar(d);
    }

    /**
     * Operaciones delicadas: un cajero necesita que un supervisor autorice;
     * un supervisor o administrador ya tiene el permiso.
     */
    private void autorizar(String operacion, java.util.function.Consumer<Usuario> accion) {
        if (sesion.usuario().rol() == Rol.CAJERO) {
            String tienda = turno == null ? sesion.usuario().sucursalId() : turno.sucursalId();
            DialogoAutorizacion.mostrar(dialogos, ctx.auth(), operacion, unicoSupervisor(tienda),
                    quien -> com.cremerias.puntoventa.service.Permisos.exigirAutorizador(quien, tienda, "esto"), accion);
        } else {
            accion.accept(sesion.usuario());
        }
    }

    /** El usuario del supervisor de esa tienda si solo hay uno: ya no hay que escribirlo para autorizar. */
    private String unicoSupervisor(String tienda) {
        List<String> suyos = ctx.admin().usuarios().listar().stream()
                .map(com.cremerias.puntoventa.service.admin.UsuarioService.Fila::usuario)
                .filter(u -> u.activo() && u.rol() == Rol.SUPERVISOR && tienda != null && tienda.equals(u.sucursalId()))
                .map(Usuario::usuario).toList();
        return suyos.size() == 1 ? suyos.getFirst() : null;
    }

    /**
     * Al volver a esta pantalla (ej. el supervisor regresa de "Cortes de caja"), confirma que
     * el turno siga abierto: pudo haberse hecho el corte desde otra pantalla.
     */
    private void revalidarTurno() {
        if (turno == null) {
            actualizarInfoTurno();
            return;
        }
        if (ctx.caja().abiertoPorId(turno.id()).isEmpty()) {
            turno = null;
            if (!carrito.vacio()) {
                abrirTurno();
            } else {
                actualizarInfoTurno();
            }
            avisos.info("Se hizo el corte de esta caja; se abrirá un turno nuevo con la siguiente venta.");
        } else {
            actualizarInfoTurno();
        }
    }

    /** El turno se abre solo (el cajero al entrar, el supervisor al vender) y pregunta con cuánto se empieza. */
    private void abrirTurno() {
        try {
            turno = ctx.caja().abrir(sesion, 0);
        } catch (RuntimeException e) {
            log.error("No se pudo abrir el turno", e);
            avisos.error("No se pudo abrir el turno: " + mensaje(e));
            return;
        }
        ctx.sincronizador().revisarAhora();
        iniciarTurno();
        Turno recien = turno;
        // Después de lo que se esté abriendo (el cobro, un retiro): así la pregunta queda encima y se contesta primero.
        Platform.runLater(() -> preguntarFondo(recien));
    }

    private void preguntarFondo(Turno recien) {
        if (turno == null || !turno.id().equals(recien.id())) {
            return;
        }
        DialogoFondo.mostrar(dialogos, ctx.caja().ultimoFondo(), fondo -> {
            try {
                Turno conFondo = ctx.caja().anotarFondo(recien, fondo, sesion.usuario());
                if (turno != null && turno.id().equals(conFondo.id())) {
                    turno = conFondo;
                }
            } catch (RuntimeException e) {
                log.error("No se pudo anotar el fondo", e);
                avisos.error("No se pudo anotar el fondo: " + mensaje(e));
                return;
            }
            ctx.sincronizador().revisarAhora();
            avisos.exito("Empiezas con " + Dinero.formatear(fondo) + " para dar cambio.");
            if (!dialogos.hayAbierto() && !RecorridoGuiado.leyendo()) {
                enfocarBusqueda();
            }
        });
    }

    private void iniciarTurno() {
        actualizarInfoTurno();
        actualizarContadorEspera();
        ctx.ventasEspera().autoguardado(sesion.usuario().id()).ifPresent(renglones -> {
            // Con productos en pantalla no hay nada que recuperar: es la misma venta.
            if (!renglones.isEmpty() && carrito.vacio()) {
                cambioPendiente = ctx.ventasEspera().cambioAutoguardado(sesion.usuario().id()).orElse(null);
                restaurando = true;
                List<String> cambios = cargarRenglones(renglones);
                restaurando = false;
                String recuperada = "Se recuperó la venta que estaba en curso. Todavía no se cobra.";
                if (cambios.isEmpty()) {
                    avisos.info(recuperada);
                } else {
                    avisos.advertencia(recuperada + " " + String.join(" ", cambios));
                }
            }
        });
        avisarUltimaCobrada();
        enfocarBusqueda();
    }

    /** Si la caja se apagó al cobrar, al volver se ve vacía: se dice que esa venta sí quedó, para no cobrarla otra vez. */
    private void avisarUltimaCobrada() {
        if (!carrito.vacio()) {
            return;
        }
        ctx.ventas().delTurno(turno.id()).stream().max(java.util.Comparator.comparing(VentaResumen::fecha))
                .filter(v -> !v.cancelada() && v.fecha().isAfter(java.time.Instant.now().minus(java.time.Duration.ofMinutes(15))))
                .ifPresent(v -> avisos.info("La última venta sí se cobró: " + Dinero.formatear(v.totalCentavos())
                        + ", ticket " + v.folio() + ". Está en Ventas (F5) por si falta imprimirla."));
    }

    private boolean cajaAbierta() {
        if (turno != null && ctx.caja().abiertoPorId(turno.id()).isEmpty()) {
            // Le hicieron el corte desde otra pantalla u otra computadora: lo que siga va en un turno nuevo.
            turno = null;
        }
        if (turno == null) {
            if (ctx.caja().turnoAbierto().isPresent()) {
                // Otro usuario dejó su turno abierto: se pregunta qué hacer en vez de fallar al abrir uno nuevo.
                verificarTurno();
            } else {
                abrirTurno();
            }
        }
        return turno != null;
    }

    // =====================================================================
    // Productos para ofertar (llevan su plazo sin venderse)
    // =====================================================================

    /** Actualiza la tarjeta de productos para ofertar. Se busca en segundo plano: después de cobrar no debe detener la caja. */
    private void revisarSinVenta() {
        String sucursal = sesion.usuario().sucursalId();
        if (sucursal == null) {
            return;
        }
        cargaSinVenta.cargar(() -> {
            revisarElDia(sucursal);
            return ctx.sinVenta().pendientes(sesion.usuario().rol(), sucursal);
        }, this::mostrarSinVenta,
                e -> log.warn("No se pudieron revisar los productos sin venta", e));
    }

    /**
     * Al abrir la caja y cada hora: empieza o termina las temporadas y pide lo que llegó a su mínimo sin que se vendiera
     * nada (caducó en la noche, o la temporada empezó con la tienda en cero).
     */
    private void revisarElDia(String sucursal) {
        long ahora = System.nanoTime();
        if (diaRevisadoEn != null && ahora - diaRevisadoEn < java.util.concurrent.TimeUnit.HOURS.toNanos(1)) {
            return;
        }
        diaRevisadoEn = ahora;
        try {
            if (ctx.admin().productos().revisarTemporadas() > 0) {
                Platform.runLater(() -> ctx.catalogo().recargar());
            }
            ctx.admin().limites().revisarMinimos(sucursal);
        } catch (RuntimeException e) {
            log.warn("No se pudieron revisar las temporadas y los mínimos", e);
        }
    }

    /** Pone la tarjeta al día y resalta los que acaban de cumplir su plazo. */
    private void mostrarSinVenta(List<SinVentaService.SinVenta> encontrados) {
        sinVenta = encontrados;
        avisoOfertarTitulo.setText(sinVenta.size() == 1 ? "1 producto por ofrecer"
                : sinVenta.size() + " productos por ofrecer");
        avisoOfertar.setAccessibleText(avisoOfertarTitulo.getText());
        avisoOfertar.setVisible(!sinVenta.isEmpty());

        Set<String> actuales = new HashSet<>();
        List<SinVentaService.SinVenta> nuevos = new ArrayList<>();
        for (SinVentaService.SinVenta s : sinVenta) {
            actuales.add(s.productoId());
            if (avisados == null || !avisados.contains(s.productoId())) {
                nuevos.add(s);
            }
        }
        avisados = actuales; // al venderse sale de la lista y, si vuelve a cumplir su plazo, se avisa otra vez
        // Antes salía además un aviso flotante que tapaba «Cobrar» y repetía lo mismo: ahora solo se resalta
        // la tarjeta unos segundos para que se note.
        if (!nuevos.isEmpty()) {
            avisoOfertar.getStyleClass().remove("recien");
            avisoOfertar.getStyleClass().add("recien");
            javafx.animation.PauseTransition quitar = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(8));
            quitar.setOnFinished(e -> avisoOfertar.getStyleClass().remove("recien"));
            quitar.play();
        }
    }

    @FXML
    private void onOfertar() {
        if (sinVenta.isEmpty()) {
            return;
        }
        DialogoOfertar.mostrar(dialogos, sinVenta, this::enfocarBusqueda);
    }

    private void actualizarInfoTurno() {
        if (turno == null) {
            // Dos renglones cortos en lugar de uno largo que se recorta en la tarjeta.
            infoTurno.setText("Aún no tienes turno abierto");
            infoVentas.setText(ctx.caja().turnoAbierto()
                    .map(t -> "Está abierto el de " + t.usuarioNombre())
                    .orElse("Se abre con la siguiente venta"));
            return;
        }
        ResumenTurno r = ctx.caja().resumen(turno);
        infoTurno.setText((deOtroDia(turno) ? "Turno desde el " : "Turno desde las ")
                + com.cremerias.puntoventa.util.FechaEscrita.horaODia(turno.abiertoEn(), java.time.LocalDate.now()));
        infoVentas.setText((r.numeroVentas() == 1 ? "1 venta" : r.numeroVentas() + " ventas")
                + (deSucursal() ? "" : " · " + Dinero.formatear(r.totalVentas()) + " vendido"));
    }

    /** A la gente de la tienda no se le dice cuánto debe haber en el cajón: lo cuenta, y la sede principal compara. */
    private boolean deSucursal() {
        return sesion.usuario().rol() != Rol.ADMINISTRADOR;
    }

    private static String descripcionCorta(Producto p) {
        List<String> partes = new ArrayList<>();
        if (p.clave() != null) {
            partes.add("Clave " + p.clave());
        }
        if (p.categoria() != null) {
            partes.add(p.categoria());
        }
        return String.join("  ·  ", partes);
    }

    private static String mensaje(Throwable e) {
        // Lo que dice el sistema («No hay existencia suficiente», con su lista) pasa completo; lo demás, en palabras.
        boolean delSistema = e.getClass() != NumberFormatException.class && e.getCause() == null && e.getMessage() != null
                && (e instanceof IllegalStateException || e instanceof IllegalArgumentException);
        return delSistema ? e.getMessage() : com.cremerias.puntoventa.ui.componentes.Errores.mensaje(e);
    }
}
