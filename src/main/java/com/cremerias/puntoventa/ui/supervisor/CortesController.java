package com.cremerias.puntoventa.ui.supervisor;

import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.CorteRealizado;
import com.cremerias.puntoventa.model.ResumenTurno;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Turno;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.ui.caja.DialogoCorte;
import com.cremerias.puntoventa.ui.componentes.Avisos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoTicket;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EncabezadoPagina;
import com.cremerias.puntoventa.ui.componentes.Errores;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.EnPalabras;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Cajas abiertas y cortes realizados. El supervisor ve solo su sucursal; el administrador, todas o
 * la que elija (misma vista en su panel).
 */
public class CortesController {

    private static final Logger log = LoggerFactory.getLogger(CortesController.class);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("d MMM, HH:mm",
            Locale.forLanguageTag("es-MX"));
    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    /** Lo que se muestra, cargado fuera del hilo de la interfaz. */
    private record Datos(List<ResumenTurno> abiertas, List<CorteRealizado> cortesHoy, List<CorteRealizado> cortesFecha,
                         Optional<LocalDate> ultimoDia) {
    }

    private final AppContext ctx;
    private final Sesion sesion;
    private final Dialogos dialogos;
    private final Avisos avisos;
    private final boolean esAdministrador;
    private final Map<String, String> nombresSucursal = new HashMap<>();
    private final Cargador carga = new Cargador();
    /** Sucursal que se muestra; nula = todas (solo el administrador). */
    private String sucursalId;
    private String nombreSucursal;
    private Runnable alCambiar = () -> { };

    @FXML private VBox pagina;
    private EncabezadoPagina encabezado;
    private ComboBox<Sucursal> filtroSucursal;
    private ResumenMetricas.Metrica metricaAbiertas;
    private ResumenMetricas.Metrica metricaEfectivo;
    private ResumenMetricas.Metrica metricaCortes;
    private Label contadorAbiertas;
    private VBox listaAbiertas;
    private Node sinAbiertas;
    private HBox tituloAbiertas;
    private Label contadorCortes;
    private DatePicker fecha;
    private TablaDatos<CorteRealizado> tablaCortes;

    public CortesController(Navegador navegador) {
        this.ctx = navegador.contexto();
        this.sesion = ctx.sesionActual().obtener().orElseThrow();
        this.dialogos = navegador.dialogos();
        this.avisos = navegador.avisos();
        this.esAdministrador = sesion.usuario().rol() == Rol.ADMINISTRADOR;
        this.sucursalId = esAdministrador ? null : sesion.usuario().sucursalId();
        this.nombreSucursal = esAdministrador ? "Todas las sucursales" : ctx.nombreSucursal(sucursalId);
    }

    public void setAlCambiar(Runnable alCambiar) {
        this.alCambiar = alCambiar;
    }

    @FXML
    private void initialize() {
        // Sin botón «Actualizar»: la pantalla se pone al día sola cada 20 segundos mientras está a la vista.
        encabezado = new EncabezadoPagina("Cortes de caja", null);
        com.cremerias.puntoventa.ui.admin.RutasPagina.refrescarSolo(encabezado, () -> actualizar(false));
        if (esAdministrador) {
            filtroSucursal = new ComboBox<>();
            filtroSucursal.setAccessibleText("Sucursal");
            filtroSucursal.setPrefWidth(250);
            filtroSucursal.setConverter(new StringConverter<>() {
                @Override
                public String toString(Sucursal s) {
                    return s == null ? "" : s.id() == null ? s.nombre() : s.nombre() + " (" + s.codigo() + ")";
                }

                @Override
                public Sucursal fromString(String t) {
                    return filtroSucursal.getValue();
                }
            });
            encabezado.acciones(filtroSucursal);
        }
        encabezado.setDescripcion(descripcion());

        ResumenMetricas resumen = new ResumenMetricas();
        metricaAbiertas = resumen.agregar("Cajas abiertas").principal();
        if (esAdministrador) {
            metricaEfectivo = resumen.agregar("Dinero en las cajas");
        }
        metricaCortes = resumen.agregar("Cortes de hoy");
        // En la tienda las dos listas de abajo ya dicen lo mismo.
        resumen.setVisible(esAdministrador);
        resumen.setManaged(esAdministrador);

        contadorAbiertas = new Label();
        contadorAbiertas.getStyleClass().add("seccion-contador");
        listaAbiertas = new VBox();
        listaAbiertas.getStyleClass().addAll("panel", "cajas-abiertas");
        // Un renglón: el recuadro grande dejaba los cortes, que es lo que se viene a ver, fuera de la pantalla.
        org.kordamp.ikonli.javafx.FontIcon bien = new org.kordamp.ikonli.javafx.FontIcon("mdi2c-check-circle-outline");
        Label nadaAbierto = new Label("No hay cajas abiertas: todas tienen su corte hecho.");
        nadaAbierto.setWrapText(true);
        HBox panelSinAbiertas = new HBox(10, bien, nadaAbierto);
        panelSinAbiertas.getStyleClass().addAll("panel", "renglon-vacio");
        panelSinAbiertas.setAlignment(Pos.CENTER_LEFT);
        panelSinAbiertas.managedProperty().bind(panelSinAbiertas.visibleProperty());
        listaAbiertas.managedProperty().bind(listaAbiertas.visibleProperty());
        sinAbiertas = panelSinAbiertas;

        fecha = new DatePicker(LocalDate.now());
        fecha.setAccessibleText("Fecha");
        fecha.setEditable(false);
        fecha.setPrefWidth(160);
        fecha.setAccessibleText("Fecha de los cortes");
        fecha.valueProperty().addListener((o, a, b) -> actualizar());
        contadorCortes = new Label();
        contadorCortes.getStyleClass().add("seccion-contador");
        Label etiquetaFecha = new Label("Fecha");
        etiquetaFecha.getStyleClass().add("etiqueta-filtro");
        HBox tituloCortes = new HBox(10, titulo("Cortes realizados"), contadorCortes, espacio(), etiquetaFecha, fecha);
        tituloCortes.setAlignment(Pos.CENTER_LEFT);

        tablaCortes = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tablaCortes.setClave(c -> c.turno().id());
        tablaCortes.tabla().setAccessibleText("Cortes realizados");
        tablaCortes.dosLineas("Caja", c -> c.turno().dispositivoNombre(),
                c -> esAdministrador ? nombresSucursal.getOrDefault(c.turno().sucursalId(), "") : null).ancho(186);
        // Quién hizo el corte va junto al horario solo si fue otra persona (casi siempre es el mismo).
        tablaCortes.dosLineas("Cajero y horario", c -> c.turno().usuarioNombre(), c -> horario(c)
                + (c.cerradoPor() == null || c.cerradoPor().equals(c.turno().usuarioNombre()) ? "" : " · cortó " + c.cerradoPor().strip().split("\\s+")[0]))
                .flexible(200);
        tablaCortes.formato("Horario", c -> c.turno().abiertoEn(), (c, v) -> horario(c)).ancho(132).oculta();
        tablaCortes.numero("Tickets", CorteRealizado::numeroVentas, String::valueOf).ancho(80).oculta();
        // Lo vendido, lo esperado y la diferencia son de la sede: la sucursal cuenta sin saberlos.
        if (esAdministrador) {
            tablaCortes.dinero("Vendido", CorteRealizado::totalVendido).ancho(98).ayuda("Ya sin lo que se devolvió a clientes.");
            tablaCortes.dinero("Esperado", CorteRealizado::efectivoEsperado).ancho(98).ayuda("Efectivo que debía haber en el cajón.");
        }
        tablaCortes.dinero("Contado", CorteRealizado::efectivoContado).ancho(98);
        if (esAdministrador) {
            tablaCortes.etiqueta("Diferencia", CorteRealizado::diferencia,
                    d -> d == 0 ? "Exacto" : (d < 0 ? "Faltan " : "Sobran ") + Dinero.formatear(Math.abs(d)),
                    d -> d == 0 ? Etiqueta.Tono.EXITO : d < 0 ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.AVISO).ancho(136);
        }
        // La sucursal no ve cuánto se esperaba: esto solo lo lee la sede.
        tablaCortes.textoLargo("Notas", c -> (esAdministrador && c.llegoDespues() != 0
                ? "Después del corte llegaron movimientos por " + Dinero.formatear(c.llegoDespues())
                        + " que esa caja no había mandado: revisa la diferencia. " : "")
                + (c.notas() == null ? "" : c.notas())).flexible(130);
        tablaCortes.texto("Hizo el corte", CorteRealizado::cerradoPor).ancho(170).oculta();
        tablaCortes.acciones(TablaDatos.Accion.<CorteRealizado>boton("mdi2r-receipt-text-outline", "Ver ticket del corte",
                this::verTicket));
        tablaCortes.setAlActivar(this::verTicket);
        tablaCortes.tabla().prefHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> 40.0 + Math.clamp(tablaCortes.tabla().getItems().size(), 4, 7) * 48,
                tablaCortes.tabla().getItems()));
        tablaCortes.tabla().setMinHeight(40 + 3 * 48);
        VBox panelCortes = new VBox(tablaCortes.tabla());
        panelCortes.getStyleClass().add("panel-tabla");
        Diseno.recortarRedondeado(panelCortes, Diseno.RADIO_PANEL);

        tituloAbiertas = new HBox(10, titulo("Cajas abiertas"), contadorAbiertas);
        tituloAbiertas.setAlignment(Pos.CENTER_LEFT);
        tituloAbiertas.managedProperty().bind(tituloAbiertas.visibleProperty());
        pagina.getChildren().setAll(encabezado, resumen, tituloAbiertas, listaAbiertas, sinAbiertas, tituloCortes,
                panelCortes);

        if (esAdministrador) {
            configurarFiltro();
        } else if (sucursalId == null) {
            encabezado.setDescripcion("Tu usuario no tiene una sucursal asignada.");
            return;
        }
        actualizar();
    }

    private static Label titulo(String texto) {
        Label l = new Label(texto);
        l.getStyleClass().add("seccion-titulo");
        return l;
    }

    private static Region espacio() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private String descripcion() {
        return esAdministrador
                ? (sucursalId == null ? "Cajas de todas las sucursales." : "Cajas de " + nombreSucursal + ".")
                : nombreSucursal + " · solo ves y cierras las cajas de esta sucursal.";
    }

    /** El administrador puede ver y cortar las cajas de todas las sucursales o de una. */
    private void configurarFiltro() {
        List<Sucursal> opciones = new ArrayList<>();
        opciones.add(TODAS);
        for (Sucursal s : ctx.admin().sucursales().listar()) {
            opciones.add(s);
            nombresSucursal.put(s.id(), s.nombre());
        }
        filtroSucursal.setItems(FXCollections.observableArrayList(opciones));
        filtroSucursal.setValue(TODAS);
        filtroSucursal.valueProperty().addListener((o, x, s) -> {
            if (s == null) {
                return;
            }
            sucursalId = s.id();
            nombreSucursal = s.nombre();
            encabezado.setDescripcion(descripcion());
            actualizar();
        });
    }

    public void verHoy() {
        fecha.setValue(LocalDate.now());
    }

    public void actualizar() {
        actualizar(true);
    }

    /** Sin «Cargando…» cuando se pone al día sola, para que la tabla no parpadee. */
    private void actualizar(boolean mostrarCarga) {
        if (sucursalId == null && !esAdministrador) {
            return;
        }
        LocalDate dia = fecha.getValue() == null ? LocalDate.now() : fecha.getValue();
        String sucursal = sucursalId;
        if (mostrarCarga) {
            tablaCortes.cargando("Cargando cortes…");
        }
        carga.cargar(() -> {
            List<CorteRealizado> delDia = ctx.caja().cortesDelDia(sucursal, dia);
            return new Datos(ctx.caja().abiertosDeSucursal(sucursal), ctx.caja().cortesDelDia(sucursal, LocalDate.now()),
                    delDia, delDia.isEmpty() ? ctx.caja().ultimoDiaConCortes(sucursal, dia) : Optional.empty());
        }, this::pintar,
                e -> tablaCortes.error("No se pudieron cargar los cortes.", Errores.mensaje(e), this::actualizar));
    }

    /** Un día sin cortes lleva con un clic al último que sí tuvo, sin buscarlo en el calendario. */
    private EstadoVacio sinCortes(Optional<LocalDate> ultimoDia) {
        EstadoVacio e = new EstadoVacio("mdi2c-calculator-variant-outline", "No hay cortes en esta fecha.",
                ultimoDia.isPresent() ? null : "Aquí queda cada corte cuando se cierra una caja.").compacto();
        ultimoDia.ifPresent(dia -> e.accion("Ver los del " + EnPalabras.fecha(dia), "mdi2c-calendar-arrow-left",
                () -> fecha.setValue(dia)));
        return e;
    }

    private static final int ABIERTAS_A_LA_VISTA = 5;
    private boolean verTodasAbiertas;

    private static boolean deOtroDia(Turno t) {
        return !t.abiertoEn().atZone(ZoneId.systemDefault()).toLocalDate().equals(LocalDate.now());
    }

    private void pintar(Datos d) {
        // Primero las que se quedaron abiertas otro día; las demás, por sucursal.
        List<GridPane> renglones = d.abiertas().stream()
                .sorted(Comparator.comparing((ResumenTurno r) -> !deOtroDia(r.turno()))
                        .thenComparing(r -> nombresSucursal.getOrDefault(r.turno().sucursalId(), ""))
                        .thenComparing(r -> r.turno().abiertoEn()))
                .map(this::renglon).toList();
        // Con 30 cajas abiertas, los cortes ya hechos quedaban varias pantallas abajo.
        boolean caben = verTodasAbiertas || renglones.size() <= ABIERTAS_A_LA_VISTA + 1;
        listaAbiertas.getChildren().setAll(caben ? renglones : renglones.subList(0, ABIERTAS_A_LA_VISTA));
        if (!caben) {
            Button todas = new Button("Ver las otras " + (renglones.size() - ABIERTAS_A_LA_VISTA) + " cajas abiertas",
                    new FontIcon("mdi2c-chevron-down"));
            todas.getStyleClass().add("flat");
            todas.setMaxWidth(Double.MAX_VALUE);
            todas.setOnAction(e -> {
                verTodasAbiertas = true;
                pintar(d);
            });
            listaAbiertas.getChildren().add(todas);
        }
        listaAbiertas.setVisible(!d.abiertas().isEmpty());
        // Al administrador ya se lo dice arriba «Cajas abiertas: 0, todas con su corte».
        sinAbiertas.setVisible(d.abiertas().isEmpty() && !esAdministrador);
        tituloAbiertas.setVisible(!d.abiertas().isEmpty() || !esAdministrador);
        contadorAbiertas.setText(String.valueOf(d.abiertas().size()));

        long vendidoAbiertas = d.abiertas().stream().mapToLong(ResumenTurno::ventaNeta).sum();
        long efectivoPorRecoger = d.abiertas().stream().mapToLong(ResumenTurno::efectivoEsperado).sum();
        long vendidoCortes = d.cortesHoy().stream().mapToLong(CorteRealizado::totalVendido).sum();
        long diferencias = d.cortesHoy().stream().mapToLong(CorteRealizado::diferencia).sum();
        tablaCortes.setVacio(sinCortes(d.ultimoDia()));
        tablaCortes.setDatos(d.cortesFecha());
        contadorCortes.setText(String.valueOf(d.cortesFecha().size()));
        if (!esAdministrador) {
            metricaAbiertas.setValor(d.abiertas().size())
                    .setContexto(d.abiertas().isEmpty() ? "Todas con su corte" : "Falta su corte");
            metricaCortes.setValor(d.cortesHoy().size())
                    .setContexto(d.cortesHoy().isEmpty() ? "Aún no hay cortes hoy" : "La sede principal los revisa");
            return;
        }
        metricaAbiertas.setValor(d.abiertas().size())
                .setContexto(d.abiertas().isEmpty() ? "Todas con su corte"
                        : "Llevan " + Dinero.formatear(vendidoAbiertas) + " vendido");
        metricaEfectivo.setValor(Dinero.formatear(efectivoPorRecoger)).setContexto("Lo que debe haber en los cajones");
        metricaCortes.setValor(d.cortesHoy().isEmpty() ? "0" : d.cortesHoy().size() + " · " + Dinero.formatear(vendidoCortes))
                .setContexto(diferencias == 0 ? (d.cortesHoy().isEmpty() ? "Aún no hay cortes hoy" : "Sin diferencias")
                        : (diferencias < 0 ? "Faltantes " : "Sobrantes ") + Dinero.formatear(Math.abs(diferencias)));
    }

    // ---------------------------------------------------------------------
    // Cajas abiertas
    // ---------------------------------------------------------------------

    /** "07:32 – 14:05": de cuándo a cuándo estuvo abierta la caja. */
    private static String horario(CorteRealizado c) {
        return HORA.format(c.turno().abiertoEn().atZone(ZoneId.systemDefault())) + " – "
                + HORA.format(c.cerradoEn().atZone(ZoneId.systemDefault()));
    }

    /** Una caja por renglón: de quién es, cuánto lleva, cuánto debe haber en el cajón y su corte. */
    private GridPane renglon(ResumenTurno r) {
        Turno t = r.turno();
        boolean estaCaja = t.dispositivoId().equals(ctx.caja().dispositivoId());
        boolean deOtroDia = deOtroDia(t);

        boolean conSucursal = esAdministrador && sucursalId == null;
        VBox caja = dato(conSucursal ? nombresSucursal.getOrDefault(t.sucursalId(), "") : t.dispositivoNombre(),
                conSucursal ? t.dispositivoNombre() : null, false);
        if (estaCaja) {
            caja.getChildren().add(Etiqueta.simple("Esta caja", Etiqueta.Tono.NEUTRO));
        }
        VBox cajero = dato(t.usuarioNombre(), deOtroDia ? null : "Desde las "
                + HORA.format(t.abiertoEn().atZone(ZoneId.systemDefault())), false);
        if (deOtroDia) {
            // Se quedó abierta de un día para otro: es la que hay que cortar primero.
            cajero.getChildren().add(Etiqueta.simple("Desde el " + desde(t.abiertoEn()), Etiqueta.Tono.AVISO));
        }
        String numero = Texto.plural(r.numeroVentas(), "venta", "ventas");

        GridPane fila = new GridPane(Diseno.ESPACIO_L, 0);
        fila.getStyleClass().add("caja-abierta");
        fila.setAlignment(Pos.CENTER_LEFT);
        int columna = 0;
        columna = poner(fila, columna, caja, 28, false);
        columna = poner(fila, columna, cajero, 26, false);
        // «Desde el 27 dic, 06:30» se encimaba con lo vendido.
        fila.getColumnConstraints().getLast().setMinWidth(160);
        if (esAdministrador) {
            long sinEfectivo = r.ventasTarjeta() + r.ventasTransferencia();
            VBox vendido = dato(Dinero.formatear(r.totalVentas()), numero
                    + (sinEfectivo > 0 ? " · " + Dinero.formatear(sinEfectivo) + " sin efectivo" : ""), false);
            columna = poner(fila, columna, vendido, 30, false);
            columna = poner(fila, columna, dato(Dinero.formatear(r.efectivoEsperado()), t.fondoInicialCentavos() == 0
                    ? "debe haber en el cajón" : "con " + Dinero.formatear(t.fondoInicialCentavos()) + " de cambio", true), 24, false);
        } else {
            columna = poner(fila, columna, dato(numero, null, false), 24, false);
        }
        Button corte = new Button("Hacer corte", new FontIcon("mdi2c-calculator-variant-outline"));
        corte.getStyleClass().addAll(deOtroDia ? "accent" : "button-outlined"); // resalta solo la que urge
        corte.setMinWidth(Region.USE_PREF_SIZE);
        corte.setAccessibleText("Hacer corte de " + t.dispositivoNombre() + ", " + t.usuarioNombre());
        corte.setOnAction(e -> hacerCorte(t, estaCaja));
        poner(fila, columna, corte, 0, true);
        return fila;
    }

    /** Agrega la celda con su parte del ancho; así las columnas quedan alineadas entre renglones. */
    private static int poner(GridPane fila, int columna, Node nodo, double porcentaje, boolean fija) {
        ColumnConstraints c = new ColumnConstraints();
        if (fija) {
            c.setMinWidth(Region.USE_PREF_SIZE);
        } else {
            c.setMinWidth(0);
            c.setPrefWidth(porcentaje * 10);
            c.setHgrow(Priority.ALWAYS);
        }
        fila.getColumnConstraints().add(c);
        fila.add(nodo, columna, 0);
        return columna + 1;
    }

    private static VBox dato(String principal, String detalle, boolean destacado) {
        Label arriba = new Label(principal);
        arriba.getStyleClass().add(destacado ? "caja-abierta-efectivo" : "caja-abierta-dato");
        enVariosRenglones(arriba);
        VBox caja = new VBox(2, arriba);
        caja.setAlignment(Pos.CENTER_LEFT);
        if (detalle != null) {
            Label abajo = new Label(detalle);
            abajo.getStyleClass().add("caja-abierta-detalle");
            enVariosRenglones(abajo);
            caja.getChildren().add(abajo);
        }
        return caja;
    }

    /** Con la letra grande, la tienda, el nombre y lo del cambio bajan de renglón: a medias no se sabe de quién es. */
    private static void enVariosRenglones(Label l) {
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
    }

    private static String desde(Instant instante) {
        LocalDate dia = instante.atZone(ZoneId.systemDefault()).toLocalDate();
        return dia.equals(LocalDate.now())
                ? "Hoy, " + HORA.format(instante.atZone(ZoneId.systemDefault()))
                : FECHA_HORA.format(instante.atZone(ZoneId.systemDefault()));
    }

    // ---------------------------------------------------------------------
    // Corte
    // ---------------------------------------------------------------------

    private void hacerCorte(Turno turno, boolean estaCaja) {
        Optional<Turno> vigente = ctx.caja().abiertoPorId(turno.id());
        if (vigente.isEmpty()) {
            avisos.info("A esta caja ya se le hizo el corte.");
            actualizar();
            alCambiar.run();
            return;
        }
        if (estaCaja) {
            contar(turno, "Cuenta el efectivo del cajón y registra el cierre del turno.");
            return;
        }
        String base = turno.dispositivoNombre() + ": asegúrate de que " + turno.usuarioNombre()
                + " ya terminó de vender y cuenta el efectivo de su cajón.";
        // Si esa caja no ha subido sus ventas, el corte saldría con dinero de más y sin saber por qué.
        Cargador.ejecutar(() -> ctx.sincronizador().estadoCajas().stream()
                .filter(c -> c.id().equals(turno.dispositivoId())).findFirst(), caja -> {
            String falta = caja.map(CortesController::loQueFaltaPorSubir).orElse(null);
            if (falta == null) {
                contar(turno, base);
            } else {
                avisarFaltaPorSubir(turno, falta, base);
            }
        }, e -> contar(turno, base + " Esa computadora debe tener internet: lo que no haya subido no entra al corte."));
    }

    /** Nulo si esa caja está en línea y ya subió todo. */
    static String loQueFaltaPorSubir(com.cremerias.puntoventa.sync.EstadoCajas.Caja c) {
        if (c.pendientes() > 0) {
            return "Le " + (c.pendientes() == 1 ? "falta 1 cambio" : "faltan " + c.pendientes() + " cambios")
                    + " por subir y pueden ser ventas.";
        }
        return c.conexion() == com.cremerias.puntoventa.sync.EstadoCajas.Conexion.EN_LINEA ? null
                : "No tiene internet o está apagada: puede tener ventas que aquí no se ven.";
    }

    private void avisarFaltaPorSubir(Turno turno, String falta, String base) {
        var d = new com.cremerias.puntoventa.ui.componentes.Dialogo("Todavía no hagas este corte", turno.dispositivoNombre(),
                "mdi2w-wifi-off", com.cremerias.puntoventa.ui.componentes.Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(500);
        Label texto = new Label(falta + "\n\nLo que no haya subido no entra al corte y el dinero no va a cuadrar. Conéctala a "
                + "internet y espera un minuto, o haz el corte en esa misma computadora.");
        texto.setWrapText(true);
        d.setContenido(texto);
        d.agregarBoton("Hacerlo de todos modos", null, () -> {
            d.cerrar();
            contar(turno, base);
        }, "flat");
        var esperar = d.agregarBoton("Mejor espero", "mdi2c-check", d::cancelar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(esperar);
        dialogos.mostrar(d);
    }

    private void contar(Turno turno, String indicacion) {
        // Se vuelve a leer: mientras se revisaba la otra caja pudieron llegar más ventas.
        Optional<Turno> vigente = ctx.caja().abiertoPorId(turno.id());
        if (vigente.isEmpty()) {
            avisos.info("A esta caja ya se le hizo el corte.");
            actualizar();
            return;
        }
        DialogoCorte.mostrar(dialogos, ctx.caja().resumen(vigente.get()), !esAdministrador, indicacion,
                (contado, notas) -> cerrar(vigente.get(), contado, notas));
    }

    private void cerrar(Turno turno, long contado, String notas) {
        ResumenTurno fin;
        try {
            fin = ctx.caja().cerrar(turno, contado, notas, sesion.usuario());
        } catch (RuntimeException e) {
            log.error("No se pudo hacer el corte", e);
            avisos.error("No se pudo hacer el corte: " + com.cremerias.puntoventa.ui.componentes.Errores.mensaje(e));
            actualizar();
            return;
        }
        long diferencia = contado - fin.efectivoEsperado();
        List<TicketTexto.Linea> texto = TicketTexto.lineasCorte(fin, contado, nombreDe(turno), Instant.now(), notas,
                sesion.usuario().nombreCompleto(), !esAdministrador);
        ctx.sincronizador().revisarAhora();
        fecha.setValue(LocalDate.now());
        actualizar();
        alCambiar.run();
        DialogoTicket.mostrarHecho(dialogos, avisos, "Corte de " + turno.dispositivoNombre() + " registrado",
                !esAdministrador ? "Se contaron " + Dinero.formatear(contado) + ". La sede principal lo revisa."
                        : diferencia == 0 ? "La caja cuadró exacto." : (diferencia < 0 ? "Faltante de " : "Sobrante de ")
                        + Dinero.formatear(Math.abs(diferencia)), texto, null);
    }

    // ---------------------------------------------------------------------
    // Historial
    // ---------------------------------------------------------------------

    private String nombreDe(Turno turno) {
        return esAdministrador ? nombresSucursal.getOrDefault(turno.sucursalId(), "") : nombreSucursal;
    }

    private void verTicket(CorteRealizado corte) {
        if (corte == null) {
            return;
        }
        Cargador.ejecutar(() -> ctx.caja().resumen(corte.turno()), r -> {
            List<TicketTexto.Linea> texto = TicketTexto.lineasCorte(corte, r, nombreDe(corte.turno()), !esAdministrador);
            DialogoTicket.mostrar(dialogos, avisos, "Corte de " + corte.turno().dispositivoNombre(),
                    corte.turno().usuarioNombre() + " · " + Texto.plural(corte.numeroVentas(), "venta", "ventas"), texto, null);
        }, e -> avisos.error("No se pudo preparar el ticket: " + Errores.mensaje(e)));
    }
}
