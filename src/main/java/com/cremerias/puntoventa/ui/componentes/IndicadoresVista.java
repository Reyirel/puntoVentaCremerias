package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.repository.IndicadoresRepository;
import com.cremerias.puntoventa.service.IndicadoresService;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Masa;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;
import javafx.util.StringConverter;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * Indicadores de una sucursal calculados directo de las operaciones del POS: venta, utilidad,
 * margen y avance de la meta mensual, su evolución por día y, debajo, las métricas de detalle.
 * La usan el Administrador (con selector de sucursal y comparación entre sucursales) y el
 * Supervisor (fija a su sucursal; el servicio también lo valida).
 *
 * <p>Las fórmulas son las de {@link IndicadoresService}; aquí solo se presentan. No se calculan
 * comparaciones contra otros periodos.
 */
public class IndicadoresVista {

    private static final Locale ES = Locale.forLanguageTag("es-MX");
    private static final String[] MESES = {"Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio", "Julio",
            "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"};
    private static final DateTimeFormatter DIA_LARGO = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ES);
    /** Con más días que esto la gráfica agrupa por mes. */
    private static final int DIAS_POR_DIA = 62;

    private enum Modo { MES, ANIO, RANGO }

    /** Todo lo que se pinta, calculado fuera del hilo de la interfaz. */
    private record Datos(String sucursalId, LocalDate desde, LocalDate hasta, IndicadoresService.Resumen resumen,
                         IndicadoresService.VentasDetalle ventas, IndicadoresService.KilosResumen kilos,
                         IndicadoresService.KpisResumen kpis, IndicadoresService.InventarioResumen inventario,
                         IndicadoresService.UtilidadResumen utilidad, List<IndicadoresService.VentaDia> dias) {
    }

    private final IndicadoresService servicio;
    private final Usuario usuario;
    private final Supplier<List<Sucursal>> sucursalesSeleccionables;
    private final Function<String, String> nombreSucursal;
    private final Dialogos dialogos;
    private final Avisos avisos;
    private final boolean esAdmin;
    private final Cargador carga = new Cargador();
    private final Cargador cargaConsolidado = new Cargador();

    private ScrollPane raiz;
    private ComboBox<Sucursal> comboSucursal;
    private Segmentado<Modo> modo;
    private ComboBox<Integer> comboAnio;
    private ComboBox<String> comboMes;
    private DatePicker campoDesde;
    private DatePicker campoHasta;
    private Label periodoTexto;
    private Label actualizando;
    private VBox contenido;
    private StackPane zonaContenido;
    private VBox estadoCarga;
    private boolean cargado;

    private Tarjeta tarjetaVenta;
    private Tarjeta tarjetaUtilidad;
    private Tarjeta tarjetaMargen;
    private Tarjeta tarjetaMeta;
    private GraficaVentas grafica;
    private StackPane zonaGrafica;
    private Label tituloGrafica;
    private VBox cuerpoMeta;
    private Grupo grupoVentas;
    private Grupo grupoKilos;
    private VBox marcas;
    private Grupo grupoUtilidad;
    private Grupo grupoInventario;
    private TablaDatos<IndicadoresService.Kpi> tablaKpis;
    private VBox panelKpis;
    private Label avanceTotal;
    private TablaDatos<IndicadoresService.ConsolidadoFila> tablaConsolidado;
    private BarChart<Number, String> graficaSucursales;
    /** Lo que ya se vio crecer: al ponerse al día con una venta nueva las barras no vuelven a empezar. */
    private String graficaVista;
    private String comparacionVista;
    private StackPane zonaComparacion;
    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);
    private static final int EN_LA_GRAFICA = 10;
    private Label tituloComparacion;
    private VBox contenidoTodas;
    private ResumenMetricas totales;
    private ResumenMetricas.Metrica totalVenta;
    private ResumenMetricas.Metrica totalGanancia;
    private ResumenMetricas.Metrica totalQueda;

    public IndicadoresVista(IndicadoresService servicio, Usuario usuario,
                            Supplier<List<Sucursal>> sucursalesSeleccionables, Function<String, String> nombreSucursal,
                            Dialogos dialogos, Avisos avisos) {
        this.servicio = servicio;
        this.usuario = usuario;
        this.sucursalesSeleccionables = sucursalesSeleccionables;
        this.nombreSucursal = nombreSucursal;
        this.dialogos = dialogos;
        this.avisos = avisos;
        this.esAdmin = usuario.rol() == Rol.ADMINISTRADOR;
    }

    public Node nodo() {
        if (raiz == null) {
            raiz = construir();
        }
        return raiz;
    }

    /** Recarga sucursales (si aplica) y los indicadores del periodo actual. */
    public void actualizar() {
        nodo();
        if (sucursalesSeleccionables != null) {
            Cargador.ejecutar(sucursalesSeleccionables::get, lista -> {
                Sucursal actual = comboSucursal.getValue();
                List<Sucursal> opciones = new ArrayList<>(lista);
                if (esAdmin && lista.size() > 1) {
                    opciones.addFirst(TODAS);
                }
                comboSucursal.setItems(FXCollections.observableArrayList(opciones));
                Sucursal elegida = opciones.stream().filter(s -> actual != null && Objects.equals(s.id(), actual.id()))
                        .findFirst().orElse(opciones.isEmpty() ? null : opciones.getFirst());
                if (comboSucursal.getValue() == elegida) {
                    cargar();
                } else {
                    comboSucursal.setValue(elegida);
                }
            }, e -> mostrarError(Errores.mensaje(e)));
        } else {
            cargar();
        }
    }

    // ------------------------------------------------------------------ construcción

    private ScrollPane construir() {
        EncabezadoPagina encabezado = new EncabezadoPagina("Indicadores", sucursalesSeleccionables != null
                ? "Venta, ganancia y avance de meta de cada sucursal, calculados de las ventas registradas."
                : nombreSucursal.apply(usuario.sucursalId()) + " · calculados de las ventas registradas.");
        VBox pagina = new VBox(Diseno.ESPACIO_L, encabezado, construirFiltros());
        pagina.getStyleClass().add("pagina");

        contenido = new VBox(Diseno.ESPACIO_L, construirTarjetas(), construirEvolucion(), construirDetalle());
        if (esAdmin && sucursalesSeleccionables != null) {
            totales = new ResumenMetricas();
            totalVenta = totales.agregar("Vendido");
            totalGanancia = totales.agregar("Ganancia");
            totalQueda = totales.agregar("Te queda").principal();
            contenidoTodas = new VBox(Diseno.ESPACIO_L, totales, construirComparacion());
        }
        estadoCarga = Esqueleto.tarjetas("Calculando indicadores…");
        estadoCarga.setMinHeight(320);
        zonaContenido = new StackPane(estadoCarga);
        pagina.getChildren().add(zonaContenido);

        ScrollPane scroll = new ScrollPane(pagina);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("pagina-desplazable");
        return scroll;
    }

    private Node construirFiltros() {
        LocalDate hoy = LocalDate.now();
        modo = new Segmentado<Modo>().opcion(Modo.MES, "Mes").opcion(Modo.ANIO, "Año").opcion(Modo.RANGO, "Rango");
        comboAnio = new ComboBox<>(FXCollections.observableArrayList(
                IntStream.rangeClosed(hoy.getYear() - 4, hoy.getYear()).boxed().sorted(Comparator.reverseOrder()).toList()));
        comboAnio.setValue(hoy.getYear());
        comboAnio.setAccessibleText("Año");
        comboMes = new ComboBox<>(FXCollections.observableArrayList(MESES));
        comboMes.getSelectionModel().select(hoy.getMonthValue() - 1);
        comboMes.setAccessibleText("Mes");
        comboMes.setMinWidth(Region.USE_PREF_SIZE); // cortado no se sabía qué mes ni qué año era
        comboAnio.setMinWidth(Region.USE_PREF_SIZE);
        campoDesde = new DatePicker(hoy.withDayOfMonth(1));
        campoHasta = new DatePicker(hoy);
        for (DatePicker p : List.of(campoDesde, campoHasta)) {
            p.setEditable(false);
            p.setPrefWidth(150);
        }
        Label al = new Label("al");
        al.getStyleClass().add("etiqueta-filtro");
        HBox rango = new HBox(8, campoDesde, al, campoHasta);
        rango.setAlignment(Pos.CENTER_LEFT);
        comboMes.managedProperty().bind(comboMes.visibleProperty());
        comboAnio.managedProperty().bind(comboAnio.visibleProperty());
        rango.managedProperty().bind(rango.visibleProperty());

        Button hoyBtn = acceso("Hoy", () -> fijarRango(hoy, hoy));
        Button semana = acceso("Esta semana", () -> fijarRango(hoy.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), hoy));

        // «Este mes» y «Mes anterior» ya se eligen con el mes: solo quedan a la vista «Hoy» y «Esta semana».
        for (Button b : List.of(hoyBtn, semana)) {
            b.getStyleClass().setAll("button", "flat");
            b.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox periodo = new HBox(4, hoyBtn, semana);
        periodo.setAlignment(Pos.CENTER_LEFT);
        HBox fila = new HBox(8, modo, comboMes, comboAnio, rango, new Region(), periodo);
        HBox.setHgrow(fila.getChildren().get(4), Priority.ALWAYS);
        fila.setAlignment(Pos.CENTER_LEFT);

        if (sucursalesSeleccionables != null) {
            comboSucursal = new ComboBox<>();
            comboSucursal.setPromptText("Elige la sucursal");
            comboSucursal.setAccessibleText("Sucursal");
            comboSucursal.setConverter(new StringConverter<>() {
                @Override
                public String toString(Sucursal s) {
                    return s == null ? "" : s.nombre() + (s.codigo() == null || s.codigo().isBlank() ? "" : " (" + s.codigo() + ")");
                }

                @Override
                public Sucursal fromString(String t) {
                    return comboSucursal.getValue();
                }
            });
            TeclearEnLista.en(comboSucursal);
            comboSucursal.setPrefWidth(250);
            comboSucursal.setMinWidth(150);
            comboSucursal.valueProperty().addListener((o, x, y) -> cargar());
            fila.getChildren().addFirst(comboSucursal);
        }

        periodoTexto = new Label();
        periodoTexto.getStyleClass().add("nota-periodo");
        periodoTexto.setGraphic(new FontIcon("mdi2c-calendar-range"));
        periodoTexto.setWrapText(true);
        actualizando = new Label("Actualizando…");
        actualizando.getStyleClass().add("nota-periodo");
        actualizando.setVisible(false);
        HBox nota = new HBox(12, periodoTexto, actualizando);
        nota.setAlignment(Pos.CENTER_LEFT);

        modo.valorProperty().addListener((o, x, y) -> {
            actualizarControles();
            cargar();
        });
        comboAnio.valueProperty().addListener((o, x, y) -> cargar());
        comboMes.valueProperty().addListener((o, x, y) -> cargar());
        campoDesde.valueProperty().addListener((o, x, y) -> cargar());
        campoHasta.valueProperty().addListener((o, x, y) -> cargar());
        actualizarControles();

        VBox filtros = new VBox(10, fila, nota);
        filtros.getStyleClass().add("panel");
        filtros.setPadding(new Insets(12, 16, 12, 16));
        return filtros;
    }

    private Button acceso(String texto, Runnable accion) {
        Button b = new Button(texto);
        b.getStyleClass().addAll("flat", "small");
        b.setOnAction(e -> accion.run());
        return b;
    }

    private void actualizarControles() {
        Modo m = modo.getValor();
        comboMes.setVisible(m == Modo.MES);
        comboAnio.setVisible(m != Modo.RANGO);
        campoDesde.getParent().setVisible(m == Modo.RANGO);
    }

    private void fijarRango(LocalDate desde, LocalDate hasta) {
        campoDesde.setValue(desde);
        campoHasta.setValue(hasta);
        modo.setValor(Modo.RANGO);
        cargar();
    }

    private Node construirTarjetas() {
        tarjetaVenta = new Tarjeta("Lo vendido").principal();
        tarjetaUtilidad = new Tarjeta("Ganancia de lo vendido");
        tarjetaMargen = new Tarjeta("Ganancia en %");
        tarjetaMeta = new Tarjeta("Avance de la meta");
        tarjetaMeta.conBarra();
        HBox fila = new HBox(Diseno.ESPACIO_L);
        // Lo que se gana y lo que cuesta es de la sede principal: la sucursal ve sus ventas y su meta.
        fila.getChildren().addAll(esAdmin ? List.of(tarjetaVenta, tarjetaUtilidad, tarjetaMargen, tarjetaMeta)
                : List.of(tarjetaVenta, tarjetaMeta));
        for (Node n : fila.getChildren()) {
            HBox.setHgrow(n, Priority.ALWAYS);
        }
        return fila;
    }

    private Node construirEvolucion() {
        CategoryAxis x = new CategoryAxis();
        NumberAxis y = new NumberAxis();
        y.setTickLabelFormatter(new StringConverter<>() {
            @Override
            public String toString(Number n) {
                return dineroCorto(n.longValue());
            }

            @Override
            public Number fromString(String s) {
                return 0;
            }
        });
        grafica = new GraficaVentas(x, y);
        grafica.setPrefHeight(300);
        grafica.setMinHeight(240);
        tituloGrafica = new Label("Venta por día");
        tituloGrafica.getStyleClass().add("panel-titulo");
        Region muestraVenta = new Region();
        muestraVenta.getStyleClass().addAll("leyenda-muestra", "serie-venta");
        Region muestraMeta = new Region();
        muestraMeta.getStyleClass().addAll("leyenda-muestra", "serie-meta");
        Label etiquetaVenta = new Label("Venta");
        Label etiquetaMeta = new Label("Meta diaria");
        etiquetaVenta.getStyleClass().add("texto-secundario");
        etiquetaMeta.getStyleClass().add("texto-secundario");
        HBox leyendaMeta = new HBox(6, muestraMeta, etiquetaMeta);
        leyendaMeta.setAlignment(Pos.CENTER_LEFT);
        leyendaMeta.visibleProperty().bind(grafica.conMetaProperty());
        leyendaMeta.managedProperty().bind(leyendaMeta.visibleProperty());
        HBox leyenda = new HBox(16, new HBox(6, muestraVenta, etiquetaVenta), leyendaMeta);
        leyenda.getStyleClass().add("leyenda-grafica");
        HBox encabezado = new HBox(12, tituloGrafica, new Region(), leyenda);
        HBox.setHgrow(encabezado.getChildren().get(1), Priority.ALWAYS);
        encabezado.setAlignment(Pos.CENTER_LEFT);
        encabezado.getStyleClass().add("panel-encabezado");
        zonaGrafica = new StackPane(grafica);
        zonaGrafica.setPadding(new Insets(0, 12, 8, 4));
        VBox panelGrafica = new VBox(encabezado, zonaGrafica);
        panelGrafica.getStyleClass().add("panel");
        HBox.setHgrow(panelGrafica, Priority.ALWAYS);
        panelGrafica.setMinWidth(0);

        cuerpoMeta = new VBox(10);
        VBox panelMeta = new VBox(cabeceraPanel("Meta del mes"), cuerpoMeta);
        cuerpoMeta.setPadding(new Insets(0, 16, 16, 16));
        panelMeta.getStyleClass().add("panel");
        panelMeta.setPrefWidth(320);
        panelMeta.setMinWidth(280);
        panelMeta.setMaxWidth(340);
        return new HBox(Diseno.ESPACIO_L, panelGrafica, panelMeta);
    }

    private static HBox cabeceraPanel(String titulo) {
        Label t = new Label(titulo);
        t.getStyleClass().add("panel-titulo");
        HBox h = new HBox(t);
        h.getStyleClass().add("panel-encabezado");
        return h;
    }

    private Node construirDetalle() {
        grupoVentas = new Grupo("Tickets y clientes");
        grupoVentas.agregar("tickets", "Número de tickets");
        grupoVentas.agregar("ticket", "Gasto promedio por ticket");
        grupoVentas.agregar("articulos", "Productos por ticket");
        grupoVentas.agregar("articulo", "Precio promedio por producto");
        grupoVentas.agregar("clientes", "Clientes por día");
        grupoVentas.agregar("empleado", "Clientes por empleado al día");
        grupoVentas.agregar("mayor", "Horas de mayor venta");
        grupoVentas.agregar("menor", "Horas de menor venta");

        grupoKilos = new Grupo("Kilos vendidos");
        grupoKilos.agregar("kilos", "Kilos vendidos");
        grupoKilos.agregar("meta", "Meta de kilos del mes");
        grupoKilos.agregar("diferencia", "Diferencia contra la meta");
        marcas = new VBox(6);
        grupoKilos.extra(marcas);

        grupoInventario = new Grupo("Inventario y crédito");
        grupoInventario.agregar("inicial", "Inventario inicial (al costo)");
        grupoInventario.agregar("final", "Inventario final (al costo)");
        grupoInventario.agregar("promedio", "Inventario promedio");
        grupoInventario.agregar("dias", "Días de inventario");
        grupoInventario.agregar("credito", "Saldo de crédito con el almacén");

        tablaKpis = new TablaDatos<>(Diseno.Densidad.COMPACTA);
        tablaKpis.texto("Meta de", IndicadoresService.Kpi::nombre).flexible(160);
        tablaKpis.texto("Logrado", IndicadoresService.Kpi::logrado).ancho(130).numero();
        tablaKpis.texto("Meta", IndicadoresService.Kpi::meta).ancho(130).numero();
        tablaKpis.formato("Avance", k -> k.avancePct().orElse(-1.0), (k, v) -> v < 0 ? "Sin meta" : porcentaje(v)).numero().ancho(110);
        tablaKpis.numero("Vale", IndicadoresService.Kpi::ponderacion, v -> v + "%").ancho(80)
                .ayuda("Cuánto pesa esta meta en el avance total.");
        tablaKpis.formato("Suma", k -> k.avancePonderado().orElse(-1.0), (k, v) -> v < 0 ? "—" : porcentaje(v)).numero().ancho(100)
                .ayuda("Lo que esta meta le suma al avance total: su avance por lo que vale.");
        tablaKpis.tabla().setPrefHeight(40 + 4 * 44 + 2);
        tablaKpis.tabla().setMinHeight(40 + 4 * 44 + 2);
        tablaKpis.setVacio(new EstadoVacio("mdi2c-chart-donut", "Sin metas para este periodo.", null).compacto());
        avanceTotal = new Label();
        avanceTotal.getStyleClass().add("panel-descripcion");
        VBox panelTabla = new VBox(tablaKpis.tabla());
        panelTabla.getStyleClass().add("panel-tabla");
        Diseno.recortarRedondeado(panelTabla, Diseno.RADIO_PANEL);
        panelKpis = new VBox(Diseno.ESPACIO_S, cabeceraKpis(), panelTabla);

        GridPane grid = new GridPane(Diseno.ESPACIO_L, Diseno.ESPACIO_L);
        ColumnConstraints mitad = new ColumnConstraints();
        mitad.setPercentWidth(50);
        mitad.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(mitad, mitad);
        grid.add(grupoVentas, 0, 0);
        grid.add(grupoKilos, 1, 0);
        if (esAdmin) {
            grupoUtilidad = new Grupo("Lo que te queda");
            grupoUtilidad.agregar("bruta", "Ganancia de lo vendido");
            grupoUtilidad.agregar("gastos", "Gastos del periodo");
            grupoUtilidad.agregar("nomina", "Nómina del periodo");
            grupoUtilidad.agregar("comisiones", "Comisiones ya pagadas");
            grupoUtilidad.agregar("mermas", "Pérdidas (merma, caducado, dañado y faltante)");
            grupoUtilidad.agregar("neta", "Lo que te queda");
            grupoUtilidad.agregar("margen", "Lo que te queda en %");
            Label parcial = new Label("Solo resta lo que ya está anotado. Si falta capturar la renta, la luz o los sueldos, o pagar "
                    + "comisiones, de verdad te queda menos.");
            parcial.getStyleClass().add("campo-ayuda");
            parcial.setWrapText(true);
            grupoUtilidad.extra(parcial);
            grid.add(grupoUtilidad, 0, 1);
            grid.add(grupoInventario, 1, 1);
        }
        grid.add(panelKpis, 0, 2, 2, 1);
        return grid;
    }

    private Node cabeceraKpis() {
        Label t = new Label("Avance de las metas");
        t.getStyleClass().add("grupo-metricas-titulo");
        HBox h = new HBox(12, t, new Region(), avanceTotal);
        HBox.setHgrow(h.getChildren().get(1), Priority.ALWAYS);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    private Node construirComparacion() {
        NumberAxis x = new NumberAxis();
        x.setTickLabelFormatter(new StringConverter<>() {
            @Override
            public String toString(Number n) {
                return dineroCorto(n.longValue());
            }

            @Override
            public Number fromString(String s) {
                return 0;
            }
        });
        CategoryAxis y = new CategoryAxis();
        graficaSucursales = new BarChart<>(x, y);
        graficaSucursales.setAnimated(false);
        graficaSucursales.setLegendVisible(false);
        graficaSucursales.getStyleClass().addAll("grafica", "barras-horizontales");
        graficaSucursales.setPrefHeight(220);
        graficaSucursales.setCategoryGap(14);
        graficaSucursales.setBarGap(0); // cada barra frente a su nombre
        x.setAutoRanging(false);
        x.setLowerBound(0);

        tablaConsolidado = new TablaDatos<>(Diseno.Densidad.COMPACTA);
        tablaConsolidado.setClave(f -> f.sucursal().id());
        tablaConsolidado.dosLineas("Sucursal", f -> f.sucursal().nombre(), f -> f.sucursal().codigo()).flexible(170);
        tablaConsolidado.dinero("Venta", IndicadoresService.ConsolidadoFila::ventaNeta).ancho(140);
        tablaConsolidado.dinero("Costo", IndicadoresService.ConsolidadoFila::costoVenta).ancho(140);
        tablaConsolidado.dinero("Ganancia", IndicadoresService.ConsolidadoFila::utilidadBruta).ancho(140);
        tablaConsolidado.dinero("Gastos y pérdidas", IndicadoresService.ConsolidadoFila::seRestaCentavos).ancho(150)
                .ayuda("Gastos, nómina, comisiones ya pagadas y lo que se perdió.");
        tablaConsolidado.dinero("Te queda", IndicadoresService.ConsolidadoFila::utilidadNeta).ancho(140)
                .ayuda("La ganancia, menos gastos, nómina, comisiones ya pagadas y pérdidas.");
        tablaConsolidado.formato("Meta venta", f -> f.cumplimientoPct().orElse(-1.0), (f, v) -> v < 0 ? "—" : porcentaje(v))
                .numero().ancho(110).ayuda("Avance de la meta de venta del mes (solo si el periodo es un mes).");
        tablaConsolidado.formato("Avance total", f -> f.avanceTotalPonderado().orElse(-1.0), (f, v) -> v < 0 ? "—" : porcentaje(v))
                .numero().ancho(110).oculta().ayuda("Todas sus metas juntas: venta, kilos, artículos por ticket y ganancia.");
        tablaConsolidado.tabla().setPrefHeight(40 + 10 * 44 + 2);
        tablaConsolidado.setVacio(new EstadoVacio("mdi2s-storefront-outline", "No hay sucursales activas.", null).compacto());
        VBox panelTabla = new VBox(tablaConsolidado.tabla());
        panelTabla.getStyleClass().add("panel-tabla");
        Diseno.recortarRedondeado(panelTabla, Diseno.RADIO_PANEL);

        zonaComparacion = new StackPane(graficaSucursales);
        var cabecera = cabeceraPanel("Lo vendido por sucursal");
        tituloComparacion = (Label) cabecera.getChildren().getFirst();
        VBox panelGrafica = new VBox(cabecera, zonaComparacion);
        panelGrafica.getStyleClass().add("panel");
        zonaComparacion.setPadding(new Insets(0, 16, 8, 4));
        Label titulo = new Label("Comparación por sucursal");
        titulo.getStyleClass().add("seccion-titulo");
        Label nota = new Label("Mismo periodo para todas las sucursales activas; cada una con sus propias ventas, gastos y metas.");
        nota.getStyleClass().add("seccion-descripcion");
        return new VBox(Diseno.ESPACIO_S, new VBox(2, titulo, nota), panelGrafica, panelTabla);
    }

    // ------------------------------------------------------------------ carga

    private LocalDate[] calcularRango() {
        LocalDate hoy = LocalDate.now();
        return switch (modo.getValor()) {
            case ANIO -> {
                int anio = comboAnio.getValue();
                yield new LocalDate[]{LocalDate.of(anio, 1, 1), anio == hoy.getYear() ? hoy : LocalDate.of(anio, 12, 31)};
            }
            case MES -> {
                int anio = comboAnio.getValue();
                int mes = comboMes.getSelectionModel().getSelectedIndex() + 1;
                LocalDate primero = LocalDate.of(anio, mes, 1);
                LocalDate ultimoDelMes = primero.withDayOfMonth(primero.lengthOfMonth());
                LocalDate ultimo = (anio == hoy.getYear() && mes == hoy.getMonthValue() && ultimoDelMes.isAfter(hoy))
                        ? hoy : ultimoDelMes;
                yield new LocalDate[]{primero, ultimo};
            }
            case RANGO -> new LocalDate[]{campoDesde.getValue(), campoHasta.getValue()};
        };
    }

    private boolean verTodas() {
        return comboSucursal != null && comboSucursal.getValue() == TODAS;
    }

    private String sucursalActual() {
        return sucursalesSeleccionables != null
                ? (comboSucursal.getValue() == null ? null : comboSucursal.getValue().id())
                : usuario.sucursalId();
    }

    private void cargar() {
        if (raiz == null || comboAnio.getValue() == null) {
            return;
        }
        String sucursalId = sucursalActual();
        LocalDate[] rango = calcularRango();
        if (sucursalId == null && !verTodas()) {
            zonaContenido.getChildren().setAll(new EstadoVacio("mdi2s-storefront-outline", "Primero crea una sucursal.",
                    "Se da de alta en «Sucursales». Cuando venda, aquí verás cómo va."));
            return;
        }
        if (rango[0] == null || rango[1] == null) {
            return;
        }
        if (rango[0].isAfter(rango[1])) {
            periodoTexto.setText("El periodo no es válido: la fecha inicial es después de la final.");
            return;
        }
        LocalDate desde = rango[0];
        LocalDate hasta = rango[1];
        if (verTodas()) {
            carga.cancelar();
            actualizando.setVisible(false);
            periodoTexto.setText(textoPeriodo(desde, hasta, (int) (hasta.toEpochDay() - desde.toEpochDay()) + 1)
                    + ". Elige una sucursal para ver su meta, sus kilos y su venta por día.");
            zonaContenido.getChildren().setAll(contenidoTodas);
            cargarConsolidado(desde, hasta);
            return;
        }
        actualizando.setVisible(cargado);
        carga.cargar(() -> {
            IndicadoresService.Resumen resumen = servicio.calcular(usuario, sucursalId, desde, hasta);
            IndicadoresService.VentasDetalle ventas = servicio.calcularVentasDetalle(usuario, sucursalId, desde, hasta);
            IndicadoresService.KilosResumen kilos = servicio.calcularKilos(usuario, sucursalId, desde, hasta);
            return new Datos(sucursalId, desde, hasta, resumen, ventas, kilos,
                    servicio.calcularKpis(usuario, sucursalId, desde, hasta, resumen, ventas, kilos),
                    esAdmin ? servicio.calcularInventario(usuario, sucursalId, desde, hasta, resumen) : null,
                    esAdmin ? servicio.calcularUtilidad(usuario, sucursalId, desde, hasta, resumen) : null,
                    servicio.ventaPorDia(usuario, sucursalId, desde, hasta));
        }, d -> {
            actualizando.setVisible(false);
            cargado = true;
            zonaContenido.getChildren().setAll(contenido);
            pintar(d);
        }, e -> {
            actualizando.setVisible(false);
            if (cargado) {
                avisos.errorConAccion("No se pudieron actualizar los indicadores: " + Errores.mensaje(e), "Reintentar",
                        this::cargar);
            } else {
                mostrarError(Errores.mensaje(e));
            }
        });
    }

    private void mostrarError(String mensaje) {
        zonaContenido.getChildren().setAll(EstadoVacio.error("No se pudieron calcular los indicadores.", mensaje,
                this::cargar));
    }

    private void cargarConsolidado(LocalDate desde, LocalDate hasta) {
        tablaConsolidado.cargando("Calculando la comparación…");
        cargaConsolidado.cargar(() -> Cargador.cadaUno(sucursalesSeleccionables.get(), s ->
                        servicio.calcularConsolidado(usuario, List.of(s), desde, hasta).getFirst()),
                filas -> {
                    tablaConsolidado.setDatos(filas.stream()
                            .sorted(Comparator.comparingLong(IndicadoresService.ConsolidadoFila::ventaNeta).reversed()).toList());
                    totalVenta.setValor(Dinero.formatear(filas.stream()
                            .mapToLong(IndicadoresService.ConsolidadoFila::ventaNeta).sum()));
                    totalGanancia.setValor(Dinero.formatear(filas.stream()
                            .mapToLong(IndicadoresService.ConsolidadoFila::utilidadBruta).sum())).setContexto("La venta menos lo que costó");
                    totalQueda.setValor(Dinero.formatear(filas.stream()
                            .mapToLong(IndicadoresService.ConsolidadoFila::utilidadNeta).sum())).setContexto("Ya sin gastos, sueldos ni pérdidas");
                    boolean hayVentas = filas.stream().anyMatch(f -> f.ventaNeta() != 0);
                    if (!hayVentas) {
                        zonaComparacion.getChildren().setAll(new EstadoVacio("mdi2c-chart-bar",
                                "Sin ventas en ninguna sucursal en este periodo.", null).compacto());
                        return;
                    }
                    XYChart.Series<Number, String> serie = new XYChart.Series<>();
                    List<IndicadoresService.ConsolidadoFila> todas = new ArrayList<>(filas);
                    todas.sort(Comparator.comparingLong(IndicadoresService.ConsolidadoFila::ventaNeta));
                    // Las que más venden; todas están en la tabla de abajo.
                    List<IndicadoresService.ConsolidadoFila> ordenadas =
                            todas.subList(Math.max(0, todas.size() - EN_LA_GRAFICA), todas.size());
                    tituloComparacion.setText(filas.size() > EN_LA_GRAFICA ? "Las " + EN_LA_GRAFICA + " que más venden"
                            : "Lo vendido por sucursal");
                    for (IndicadoresService.ConsolidadoFila f : ordenadas) {
                        XYChart.Data<Number, String> dato = new XYChart.Data<>(f.ventaNeta() / 100.0, f.sucursal().nombre());
                        dato.nodeProperty().addListener((o, x, nodo) -> {
                            if (nodo != null) {
                                Tooltip.install(nodo, new Tooltip(f.sucursal().nombre() + ": " + Dinero.formatear(f.ventaNeta())));
                            }
                        });
                        serie.getData().add(dato);
                    }
                    // Pocos números abajo: el monto exacto está en la tabla y al pasar el cursor.
                    NumberAxis montos = (NumberAxis) graficaSucursales.getXAxis();
                    double tope = GraficaVentas.escala(ordenadas.isEmpty() ? 0 : ordenadas.getLast().ventaNeta() / 100.0);
                    // Si alguna devolvió más de lo que vendió, su barra va hacia el otro lado y la escala la calcula JavaFX.
                    montos.setAutoRanging(!ordenadas.isEmpty() && ordenadas.getFirst().ventaNeta() < 0);
                    montos.setUpperBound(tope);
                    montos.setTickUnit(tope / 5);
                    graficaSucursales.getData().setAll(List.of(serie));
                    graficaSucursales.setPrefHeight(Math.max(160, 40 * ordenadas.size() + 60));
                    zonaComparacion.getChildren().setAll(graficaSucursales);
                    String vista = desde + "|" + hasta;
                    if (!vista.equals(comparacionVista)) {
                        comparacionVista = vista;
                        Cifras.crecer(graficaSucursales, true);
                    }
                },
                e -> tablaConsolidado.error("No se pudo calcular la comparación.", Errores.mensaje(e), () -> cargarConsolidado(desde, hasta)));
    }

    // ------------------------------------------------------------------ pintar

    private void pintar(Datos d) {
        IndicadoresService.Resumen r = d.resumen();
        boolean sinVentas = d.ventas().tickets() == 0;
        periodoTexto.setText(textoPeriodo(d.desde(), d.hasta(), r.diasEnPeriodo())
                + ". Cuentan solo las ventas completadas" + (esAdmin ? "; el costo es lo que de verdad costó lo vendido." : "."));

        tarjetaVenta.valor(Dinero.formatear(r.ventaNeta()), sinVentas ? "Sin ventas registradas en el periodo"
                : Texto.plural(d.ventas().tickets(), "ticket", "tickets") + " · promedio diario " + Dinero.formatear(r.promedioDiario()));
        tarjetaUtilidad.valor(Dinero.formatear(r.utilidadBruta()), "Costo de lo vendido " + Dinero.formatear(r.costoVenta()));
        tarjetaMargen.valor(sinVentas ? "—" : porcentaje(r.margenPct()),
                sinVentas ? "Sin ventas: no hay ganancia que calcular" : "Cuánto ganas de cada $100 que vendes");
        tarjetaMargen.sinDato(sinVentas);
        pintarMeta(d);
        pintarGrafica(d);

        IndicadoresService.VentasDetalle v = d.ventas();
        grupoVentas.valor("tickets", Texto.numero(v.tickets()));
        grupoVentas.valor("ticket", sinVentas ? "—" : Dinero.formatear(v.ticketPromedioCentavos()));
        grupoVentas.valor("articulos", sinVentas ? "—" : uno(v.articulosPorTicket()));
        grupoVentas.valor("articulo", sinVentas ? "—" : Dinero.formatear(v.valorPromedioArticuloCentavos()));
        grupoVentas.valor("clientes", uno(v.clientesPorDia()));
        grupoVentas.valor("empleado", v.clientesPorEmpleadoDiario().map(IndicadoresVista::uno).orElse("Sin empleados activos"));
        grupoVentas.valor("mayor", horas(v.horasMayores()));
        grupoVentas.valor("menor", horas(v.horasMenores()));

        IndicadoresService.KilosResumen k = d.kilos();
        grupoKilos.valor("kilos", Masa.formatear(k.kilosVendidosGramos()));
        grupoKilos.valor("meta", k.metaKilosGramos().map(Masa::formatear).orElse(mismoMes(d) ? "Sin capturar" : "Solo por mes"));
        grupoKilos.valor("diferencia", k.diferenciaGramos().map(g -> (g.signum() > 0 ? "+" : "") + Masa.formatear(g)).orElse("—"));
        marcas.getChildren().clear();
        if (!k.porMarca().isEmpty()) {
            Label t = new Label("Por marca");
            t.getStyleClass().add("detalle-seccion-titulo");
            List<Node> filas = new ArrayList<>();
            for (IndicadoresRepository.MarcaKilos m : k.porMarca().stream().limit(5).toList()) {
                filas.add(PanelDetalle.filaLista(m.marca() == null || m.marca().isBlank() ? "Sin marca" : m.marca(), null,
                        Masa.formatear(m.gramos()), null));
            }
            marcas.getChildren().addAll(t, PanelDetalle.lista(filas));
            if (k.porMarca().size() > 5) {
                marcas.getChildren().add(Etiqueta.simple("y " + (k.porMarca().size() - 5) + " marcas más", Etiqueta.Tono.NEUTRO));
            }
        }

        if (grupoUtilidad != null && d.utilidad() != null) {
            IndicadoresService.UtilidadResumen u = d.utilidad();
            grupoUtilidad.valor("bruta", Dinero.formatear(r.utilidadBruta()));
            grupoUtilidad.valor("gastos", menos(u.gastosCentavos()));
            grupoUtilidad.valor("nomina", menos(u.nominaCentavos()));
            grupoUtilidad.valor("comisiones", menos(u.comisionesCentavos()));
            grupoUtilidad.valor("mermas", menos(u.mermasCentavos()));
            grupoUtilidad.valor("neta", Dinero.formatear(u.utilidadNeta()));
            grupoUtilidad.valor("margen", sinVentas ? "—" : porcentaje(u.margenNetoPct()));
            grupoUtilidad.resaltar("neta", u.utilidadNeta() < 0);
        }

        if (d.inventario() != null) {
            IndicadoresService.InventarioResumen inv = d.inventario();
            grupoInventario.valor("inicial", Dinero.formatear(inv.inventarioInicialCentavos()));
            grupoInventario.valor("final", Dinero.formatear(inv.inventarioFinalCentavos()));
            grupoInventario.valor("promedio", Dinero.formatear(inv.inventarioPromedioCentavos()));
            grupoInventario.valor("dias", inv.diasInventario().map(x -> uno(x) + " días").orElse("Sin ventas al costo"));
            grupoInventario.valor("credito", Dinero.saldo(inv.saldoCreditoCentavos()));
        }

        List<IndicadoresService.Kpi> kpis = d.kpis().kpis().stream()
                .filter(kpi -> esAdmin || !IndicadoresService.KPI_UTILIDAD.equals(kpi.nombre())).toList();
        tablaKpis.setDatos(kpis);
        // Con una sola meta, la de venta, ya la dice la tarjeta de arriba: la tabla repetida solo confundía.
        boolean otraMeta = kpis.stream().anyMatch(kpi -> kpi.avancePct().isPresent()
                && !IndicadoresService.KPI_VENTA.equals(kpi.nombre()));
        panelKpis.setVisible(otraMeta);
        panelKpis.setManaged(otraMeta);
        // Una meta sin capturar no suma: sin decirlo, «30%» parecería ir mal aunque la única meta esté cumplida.
        int posible = kpis.stream().filter(kpi -> kpi.avancePct().isPresent())
                .mapToInt(IndicadoresService.Kpi::ponderacion).sum();
        boolean faltan = kpis.stream().anyMatch(kpi -> kpi.avancePct().isEmpty());
        List<Double> sumas = kpis.stream().map(IndicadoresService.Kpi::avancePonderado).flatMap(java.util.Optional::stream).toList();
        avanceTotal.setText((sumas.isEmpty() ? java.util.Optional.<Double>empty()
                : java.util.Optional.of(sumas.stream().mapToDouble(x -> x).sum()))
                .map(a -> "Avance total: " + porcentaje(a)
                        + (faltan ? " de " + posible + "%, porque faltan metas por capturar" : ""))
                .orElse(mismoMes(d) ? "Sin metas capturadas para este mes" : "Las metas son por mes: elige un solo mes"));
    }

    private void pintarMeta(Datos d) {
        IndicadoresService.Resumen r = d.resumen();
        cuerpoMeta.getChildren().clear();
        if (!mismoMes(d)) {
            tarjetaMeta.valor("—", "La meta es mensual: elige un solo mes");
            tarjetaMeta.sinDato(true);
            tarjetaMeta.barra(-1, null);
            cuerpoMeta.getChildren().add(Ui.texto("La meta se captura por mes. Con un periodo de varios meses no se "
                    + "calcula el avance para no mezclar metas.", "campo-ayuda"));
            return;
        }
        int anio = d.desde().getYear();
        int mes = d.desde().getMonthValue();
        if (r.metaMensual().isEmpty()) {
            tarjetaMeta.valor("Sin meta", "No se ha capturado la meta de " + MESES[mes - 1].toLowerCase(ES));
            tarjetaMeta.sinDato(true);
            tarjetaMeta.barra(-1, null);
            cuerpoMeta.getChildren().add(Ui.texto("Aún no se ha capturado la meta de " + MESES[mes - 1].toLowerCase(ES) + " de " + anio + ".",
                    "campo-ayuda"));
            if (esAdmin) {
                Button capturar = Ui.boton("Capturar meta", "mdi2t-target", "accent");
                capturar.setOnAction(e -> capturarMeta(d.sucursalId(), anio, mes));
                cuerpoMeta.getChildren().add(capturar);
            }
            return;
        }
        double cumplimiento = r.cumplimientoPct().orElse(0.0);
        // Contra lo que tocaría llevar a estas alturas: el día 12 nadie lleva el mes completo, y salía en rojo.
        double ritmo = ritmoDeMeta(r.ventaNeta(), r.metaDiaria().orElse(0L), r.diasEnPeriodo());
        String estado = cumplimiento >= 100 || ritmo >= 95 ? "exito" : ritmo >= 80 ? "advertencia" : "peligro";
        String textoEstado = cumplimiento >= 100 ? "Meta alcanzada" : ritmo >= 95 ? "Va bien"
                : ritmo >= 80 ? "Va un poco atrás" : "Va atrás";
        boolean desdeElDiaUno = d.desde().getDayOfMonth() == 1;
        // «Hoy» o una semana se comparan con lo que toca vender en esos días, no con el mes completo.
        long toca = desdeElDiaUno ? r.metaMensual().get() : r.metaDiaria().orElse(0L) * r.diasEnPeriodo();
        long falta = desdeElDiaUno ? r.faltanteMeta() : Math.max(0, toca - r.ventaNeta());
        double avance = desdeElDiaUno ? cumplimiento : ritmo;
        tarjetaMeta.sinDato(false);
        tarjetaMeta.valor(porcentaje(avance), textoEstado + (falta > 0 ? " · faltan " + Dinero.formatear(falta) : ""));
        tarjetaMeta.barra(Math.max(0, Math.min(1.0, avance / 100.0)), estado);

        Label estadoTexto = new Label(textoEstado);
        estadoTexto.getStyleClass().addAll("indicadores-meta-estado", estado);
        cuerpoMeta.getChildren().addAll(
                PanelDetalle.dato("Meta de " + MESES[mes - 1].toLowerCase(ES), Dinero.formatear(r.metaMensual().get())));
        if (!desdeElDiaUno) {
            cuerpoMeta.getChildren().add(PanelDetalle.dato(r.diasEnPeriodo() == 1 ? "Toca en un día"
                    : "Toca en estos " + r.diasEnPeriodo() + " días", Dinero.formatear(toca)));
        }
        cuerpoMeta.getChildren().addAll(
                PanelDetalle.dato("Vendido", Dinero.formatear(r.ventaNeta())),
                PanelDetalle.dato(falta > 0 ? "Falta" : "Arriba de la meta",
                        Dinero.formatear(falta > 0 ? falta : r.ventaNeta() - toca)),
                estadoTexto,
                new javafx.scene.control.Separator(),
                PanelDetalle.dato("Meta diaria", r.metaDiaria().map(Dinero::formatear).orElse("—")),
                PanelDetalle.dato("Promedio diario vendido", Dinero.formatear(r.promedioDiario())));
        if (esAdmin) {
            Button editar = Ui.boton("Editar meta", "mdi2p-pencil-outline", "small");
            editar.setOnAction(e -> capturarMeta(d.sucursalId(), anio, mes));
            cuerpoMeta.getChildren().add(editar);
        }
    }

    /** Qué porcentaje lleva de lo que debería llevar en estos días para llegar a la meta. */
    static double ritmoDeMeta(long vendido, long metaDiaria, int dias) {
        return metaDiaria <= 0 || dias <= 0 ? 100 : vendido * 100.0 / ((double) metaDiaria * dias);
    }

    private void pintarGrafica(Datos d) {
        List<IndicadoresService.VentaDia> dias = d.dias();
        boolean hayVentas = dias.stream().anyMatch(x -> x.totalCentavos() != 0);
        if (!hayVentas) {
            zonaGrafica.getChildren().setAll(new EstadoVacio("mdi2c-chart-bar", "Sin ventas en el periodo.",
                    "Cuando haya ventas completadas aparecerá aquí su evolución.").compacto());
            return;
        }
        boolean porMes = dias.size() > DIAS_POR_DIA;
        Map<String, Long> puntos = new LinkedHashMap<>();
        Map<String, String> ayudas = new LinkedHashMap<>();
        boolean mismoMesCalendario = YearMonth.from(d.desde()).equals(YearMonth.from(d.hasta()));
        if (porMes) {
            tituloGrafica.setText("Venta por mes");
            for (IndicadoresService.VentaDia v : dias) {
                YearMonth m = YearMonth.from(v.dia());
                String clave = m.getMonth().getDisplayName(TextStyle.SHORT, ES) + (d.desde().getYear() != d.hasta().getYear()
                        ? " " + (m.getYear() % 100) : "");
                puntos.merge(clave, v.totalCentavos(), Long::sum);
                ayudas.put(clave, Texto.capitalizar(m.getMonth().getDisplayName(TextStyle.FULL, ES)) + " " + m.getYear());
            }
        } else {
            tituloGrafica.setText("Venta por día");
            for (IndicadoresService.VentaDia v : dias) {
                String clave = mismoMesCalendario ? String.valueOf(v.dia().getDayOfMonth())
                        : v.dia().getDayOfMonth() + "/" + v.dia().getMonthValue();
                puntos.put(clave, v.totalCentavos());
                ayudas.put(clave, Texto.capitalizar(DIA_LARGO.format(v.dia())));
            }
        }
        XYChart.Series<String, Number> serie = new XYChart.Series<>();
        long maximo = 0;
        for (Map.Entry<String, Long> e : puntos.entrySet()) {
            XYChart.Data<String, Number> dato = new XYChart.Data<>(e.getKey(), e.getValue() / 100.0);
            String texto = ayudas.get(e.getKey()) + ": " + Dinero.formatear(e.getValue());
            dato.nodeProperty().addListener((o, x, nodo) -> {
                if (nodo != null) {
                    Tooltip.install(nodo, new Tooltip(texto));
                }
            });
            serie.getData().add(dato);
            maximo = Math.max(maximo, e.getValue());
        }
        Double metaDiaria = !porMes && d.resumen().metaDiaria().isPresent() ? d.resumen().metaDiaria().get() / 100.0 : null;
        grafica.getData().setAll(List.of(serie));
        grafica.setMeta(metaDiaria, Math.max(maximo / 100.0, metaDiaria == null ? 0 : metaDiaria));
        grafica.setCategoryGap(puntos.size() > 20 ? 3 : 10);
        zonaGrafica.getChildren().setAll(grafica);
        String vista = d.sucursalId() + "|" + d.desde() + "|" + d.hasta();
        if (!vista.equals(graficaVista)) {
            graficaVista = vista;
            Cifras.crecer(grafica, false);
        }
    }

    private static boolean mismoMes(Datos d) {
        return d.desde().getYear() == d.hasta().getYear() && d.desde().getMonthValue() == d.hasta().getMonthValue();
    }

    private static String textoPeriodo(LocalDate desde, LocalDate hasta, int diasTranscurridos) {
        long diasTotales = ChronoUnit.DAYS.between(desde, hasta) + 1;
        String rango = desde.equals(hasta) ? "El " + FECHA.format(desde) : "Del " + FECHA.format(desde) + " al " + FECHA.format(hasta);
        return rango + " · " + Texto.plural(diasTranscurridos, "día transcurrido", "días transcurridos")
                + (diasTotales != diasTranscurridos ? " de " + diasTotales : "");
    }

    private static String horas(List<IndicadoresService.HoraVenta> horas) {
        if (horas.isEmpty()) {
            return "Sin ventas";
        }
        return String.join(", ", horas.stream().map(h -> String.format("%02d:00–%02d:00", h.hora(), h.hora() + 1)).toList());
    }

    private static String uno(double valor) {
        return String.format(Locale.US, "%.1f", valor);
    }

    private static String porcentaje(double valor) {
        return String.format(Locale.US, "%.1f%%", valor);
    }

    /** "$12.5k", "$1.2M" para los ejes de las gráficas. */
    private static String dineroCorto(long pesos) {
        double v = Math.abs(pesos);
        String signo = pesos < 0 ? "−" : "";
        if (v >= 1_000_000) {
            return signo + "$" + String.format(Locale.US, "%.1fM", v / 1_000_000);
        }
        if (v >= 1_000) {
            return signo + "$" + String.format(Locale.US, v >= 10_000 ? "%.0fk" : "%.1fk", v / 1_000);
        }
        return signo + "$" + (long) v;
    }

    // ------------------------------------------------------------------ meta

    private void capturarMeta(String sucursalId, int anio, int mes) {
        Optional<IndicadoresService.MetaCapturada> actual;
        try {
            actual = servicio.metaCapturada(usuario, sucursalId, anio, mes);
        } catch (RuntimeException e) {
            avisos.error(Errores.mensaje(e));
            return;
        }
        String nombre = sucursalesSeleccionables != null && comboSucursal.getValue() != null
                ? comboSucursal.getValue().nombre() : nombreSucursal.apply(sucursalId);
        Dialogo d = new Dialogo("Meta de " + MESES[mes - 1].toLowerCase(ES) + " " + anio, nombre, "mdi2t-target",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        CampoDinero campoVenta = new CampoDinero().normal();
        campoVenta.setPromptText("0.00");
        CampoMasa campoKilos = new CampoMasa();
        campoKilos.selectorUnidad().setValue(Masa.KG);
        TextField campoArticulos = new TextField();
        Campos.soloNumeros(campoArticulos, 1);
        campoArticulos.setPromptText("0.0");
        campoArticulos.setAlignment(Pos.CENTER_RIGHT);
        TextField campoUtilidad = new TextField();
        Campos.soloNumeros(campoUtilidad, 1);
        campoUtilidad.setPromptText("0.0");
        campoUtilidad.setAlignment(Pos.CENTER_RIGHT);
        actual.ifPresent(m -> {
            if (m.ventaCentavos() > 0) {
                campoVenta.setCentavos(m.ventaCentavos());
            }
            m.kilosGramos().ifPresent(campoKilos::setGramos);
            m.articulosTicket().ifPresent(v -> campoArticulos.setText(v.stripTrailingZeros().toPlainString()));
            m.utilidadPct().ifPresent(v -> campoUtilidad.setText(String.valueOf(v)));
        });
        d.setContenido(
                Formulario.campo("Meta mensual de venta", campoVenta)
                        .ayuda("Con ella se calculan el avance, la meta diaria y lo que falta."),
                Formulario.seccionSeparada("Otras metas", "Opcionales. Las que dejes vacías no suman en el avance total.",
                        Formulario.fila(Formulario.opcional("Kilos vendidos", campoKilos),
                                Formulario.opcional("Productos por ticket", campoArticulos)),
                        Formulario.opcional("Ganancia (%)", Formulario.conUnidad(campoUtilidad, "%"))));
        Runnable guardar = () -> {
            long venta = campoVenta.centavosOCero();
            BigDecimal kilos = campoKilos.gramos().orElse(null);
            BigDecimal articulos = decimal(campoArticulos);
            Double utilidad = decimal(campoUtilidad) == null ? null : decimal(campoUtilidad).doubleValue();
            d.enviar(() -> servicio.guardarMeta(usuario, sucursalId, anio, mes, venta, kilos, articulos, utilidad), folio -> {
                d.cerrar();
                avisos.exito("Meta de " + MESES[mes - 1].toLowerCase(ES) + " guardada");
                cargar();
            });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar meta", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(campoVenta);
        d.vigilarCambios(campoVenta, campoKilos, campoArticulos, campoUtilidad);
        dialogos.mostrar(d);
    }

    private static BigDecimal decimal(TextField campo) {
        String t = campo.getText();
        return (t == null || t.isBlank() || t.equals(".")) ? null : new BigDecimal(t);
    }

    // ------------------------------------------------------------------ piezas visuales

    /** Indicador principal: etiqueta, cifra y contexto; opcionalmente una barra de avance. */
    private static final class Tarjeta extends VBox {
        private final Label valor = new Label("—");
        private final Label contexto = new Label();
        private ProgressBar barra;

        Tarjeta(String titulo) {
            super(4);
            getStyleClass().add("kpi");
            Label etiqueta = new Label(titulo);
            etiqueta.getStyleClass().add("kpi-etiqueta");
            valor.getStyleClass().add("kpi-valor");
            valor.setMinWidth(Region.USE_PREF_SIZE);
            contexto.getStyleClass().add("kpi-contexto");
            contexto.setWrapText(true);
            setMinWidth(0);
            setMaxWidth(Double.MAX_VALUE);
            getChildren().addAll(etiqueta, valor, contexto);
        }

        Tarjeta principal() {
            getStyleClass().add("principal");
            return this;
        }

        void conBarra() {
            barra = new ProgressBar(0);
            barra.getStyleClass().add("barra-meta");
            barra.setMaxWidth(Double.MAX_VALUE);
            barra.managedProperty().bind(barra.visibleProperty());
            getChildren().add(2, barra);
        }

        void valor(String cifra, String texto) {
            Cifras.poner(valor, cifra);
            contexto.setText(texto);
        }

        void sinDato(boolean sinDato) {
            getStyleClass().remove("sin-dato");
            if (sinDato) {
                getStyleClass().add("sin-dato");
            }
        }

        void barra(double avance, String estado) {
            if (barra == null) {
                return;
            }
            barra.setVisible(avance >= 0);
            Cifras.llenar(barra, Math.max(0, avance));
            barra.getStyleClass().removeAll("exito", "advertencia", "peligro");
            if (estado != null) {
                barra.getStyleClass().add(estado);
            }
        }
    }

    /** Grupo compacto de métricas secundarias en dos columnas. */
    private static final class Grupo extends VBox {
        private final GridPane rejilla = new GridPane(Diseno.ESPACIO_XL, Diseno.ESPACIO_M);
        private final Map<String, Label> valores = new LinkedHashMap<>();
        private int indice;

        Grupo(String titulo) {
            super(Diseno.ESPACIO_M);
            getStyleClass().add("panel");
            setPadding(new Insets(14, 16, 16, 16));
            Label t = new Label(titulo);
            t.getStyleClass().add("grupo-metricas-titulo");
            ColumnConstraints c = new ColumnConstraints();
            c.setPercentWidth(50);
            rejilla.getColumnConstraints().addAll(c, c);
            getChildren().addAll(t, rejilla);
            setMaxWidth(Double.MAX_VALUE);
            setMaxHeight(Double.MAX_VALUE);
        }

        void agregar(String clave, String etiqueta) {
            Label e = new Label(etiqueta);
            e.getStyleClass().add("mini-metrica-etiqueta");
            e.setWrapText(true);
            Label v = new Label("—");
            v.getStyleClass().add("mini-metrica-valor");
            v.setWrapText(true);
            VBox caja = new VBox(2, e, v);
            caja.getStyleClass().add("mini-metrica");
            rejilla.add(caja, indice % 2, indice / 2);
            indice++;
            valores.put(clave, v);
        }

        void extra(Node nodo) {
            getChildren().add(nodo);
        }

        void valor(String clave, String texto) {
            valores.get(clave).setText(texto);
        }

        void resaltar(String clave, boolean negativo) {
            Label l = valores.get(clave);
            l.getStyleClass().remove("celda-peligro");
            if (negativo) {
                l.getStyleClass().add("celda-peligro");
            }
        }
    }

    /**
     * Barras de venta con una línea de referencia para la meta diaria. La línea se acomoda en
     * {@link #layoutPlotChildren()}, que es parte de la API pública para extender gráficas.
     */
    private static final class GraficaVentas extends BarChart<String, Number> {
        private final Line lineaMeta = new Line();
        private final javafx.beans.property.BooleanProperty conMeta = new javafx.beans.property.SimpleBooleanProperty(false);
        private Double meta;

        GraficaVentas(CategoryAxis x, NumberAxis y) {
            super(x, y);
            setAnimated(false);
            setLegendVisible(false);
            setBarGap(0);
            getStyleClass().add("grafica");
            lineaMeta.getStyleClass().add("linea-meta");
            lineaMeta.setManaged(false);
            y.setAutoRanging(false);
            y.setLowerBound(0);
            y.setMinorTickVisible(false);
            x.setTickLabelGap(6);
        }

        javafx.beans.property.BooleanProperty conMetaProperty() {
            return conMeta;
        }

        /** @param maximo valor más alto a mostrar (ventas o meta), para que la línea quepa en la escala */
        void setMeta(Double meta, double maximo) {
            this.meta = meta;
            conMeta.set(meta != null);
            NumberAxis y = (NumberAxis) getYAxis();
            double tope = escala(maximo * 1.08);
            y.setUpperBound(tope);
            y.setTickUnit(tope / 4);
            if (meta == null) {
                getPlotChildren().remove(lineaMeta);
            } else if (!getPlotChildren().contains(lineaMeta)) {
                getPlotChildren().add(lineaMeta);
            }
            requestChartLayout();
        }

        /** Tope "redondo" para el eje (1, 2, 2.5 o 5 por potencia de 10). */
        private static double escala(double valor) {
            if (valor <= 0) {
                return 100;
            }
            double potencia = Math.pow(10, Math.floor(Math.log10(valor)));
            for (double paso : new double[]{1, 2, 2.5, 5, 10}) {
                if (paso * potencia >= valor) {
                    return paso * potencia;
                }
            }
            return 10 * potencia;
        }

        @Override
        protected void layoutPlotChildren() {
            super.layoutPlotChildren();
            if (meta != null) {
                double y = getYAxis().getDisplayPosition(meta);
                lineaMeta.setStartX(0);
                lineaMeta.setEndX(getXAxis().getWidth());
                lineaMeta.setStartY(y);
                lineaMeta.setEndY(y);
                lineaMeta.toFront();
            }
        }
    }

    /** Atajo para textos con estilo (evita depender del paquete de administración). */
    private static final class Ui {
        static Label texto(String contenido, String clase) {
            Label l = new Label(contenido);
            l.getStyleClass().add(clase);
            l.setWrapText(true);
            return l;
        }

        static Button boton(String texto, String icono, String... clases) {
            Button b = new Button(texto, icono == null ? null : new FontIcon(icono));
            b.getStyleClass().addAll(clases);
            return b;
        }
    }

    /** Lo que se resta; en cero va sin signo. */
    private static String menos(long centavos) {
        return (centavos == 0 ? "" : "−") + Dinero.formatear(centavos);
    }
}
