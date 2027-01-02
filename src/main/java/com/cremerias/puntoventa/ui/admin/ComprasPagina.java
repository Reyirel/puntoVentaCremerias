package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.Pestanas;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Compras a proveedores (entran al almacén por lotes con su costo), proveedores y devoluciones a
 * proveedor. Cómo se cuenta lo que regala el proveedor se elige en la compra misma ({@link DialogoCompra}).
 */
public class ComprasPagina extends Pagina {

    private static final CompraService.Proveedor TODOS = new CompraService.Proveedor(null, "Todos los proveedores",
            null, null, null, null, true);

    private final Cargador carga = new Cargador();
    private final Cargador cargaDetalle = new Cargador();
    private ToggleButton pestanaCompras;
    private ToggleButton pestanaProveedores;
    private ToggleButton pestanaDevoluciones;
    private Button principal;
    private DatePicker desde;
    private DatePicker hasta;
    private BarraHerramientas barraCompras;
    private ComboBox<CompraService.Proveedor> filtroProveedor;
    private TablaDatos<CompraService.Resumen> compras;
    private ResumenMetricas.Metrica metricaTotal;
    private ResumenMetricas.Metrica metricaDevuelto;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;
    private BarraHerramientas barraProveedores;
    private TablaDatos<CompraService.Proveedor> proveedores;
    private BarraHerramientas barraDevoluciones;
    private TablaDatos<CompraService.DevolucionResumen> devoluciones;
    private ToggleButton pestanaPagos;
    private ToggleButton pestanaComparar;
    private final com.cremerias.puntoventa.ui.componentes.Cargador cargaComparar =
            new com.cremerias.puntoventa.ui.componentes.Cargador();
    private BarraHerramientas barraComparar;
    private TablaDatos<com.cremerias.puntoventa.service.admin.ControlService.Comparado> comparados;
    private BarraHerramientas barraPagos;
    private TablaDatos<CompraService.PagoEnCaja> pagos;

    public ComprasPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Compras";
    }

    @Override
    public TextField busqueda() {
        BarraHerramientas barra = pestanaCompras.isSelected() ? barraCompras
                : pestanaProveedores.isSelected() ? barraProveedores : pestanaPagos.isSelected() ? barraPagos
                : pestanaComparar.isSelected() ? barraComparar
                : barraDevoluciones;
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        principal = Ui.principal("Nueva compra", "mdi2c-cart-arrow-down");
        principal.setOnAction(e -> {
            if (pestanaProveedores.isSelected()) {
                DialogoCompra.proveedor(a, null, this::cargar);
            } else if (pestanaDevoluciones.isSelected()) {
                devolver(null);
            } else {
                nuevaCompra();
            }
        });
        // Sin botón, «¿Cómo se usa?» se recorre a la orilla en vez de quedarse flotando a media pantalla.
        principal.managedProperty().bind(principal.visibleProperty());
        VBox pagina = Ui.pagina("Compras",
                "Lo que entra al almacén con su proveedor, nota y costo; y lo que se le regresa.", principal);

        Pestanas pestanas = new Pestanas();
        pestanaCompras = pestanas.agregar("Compras");
        pestanaProveedores = pestanas.agregar("Proveedores");
        pestanaPagos = pestanas.agregar("Pagos en caja");
        pestanaDevoluciones = pestanas.agregar("Devoluciones a proveedor");
        pestanaComparar = pestanas.agregar("Quién vende más barato");

        desde = new DatePicker(LocalDate.now().minusDays(29));
        hasta = new DatePicker(LocalDate.now());
        for (DatePicker p : List.of(desde, hasta)) {
            p.setEditable(false);
            p.setPrefWidth(150);
            p.valueProperty().addListener((o, x, y) -> cargar());
        }

        VBox vistaCompras = construirCompras();
        VBox vistaProveedores = construirProveedores();
        VBox vistaDevoluciones = construirDevoluciones();
        VBox vistaPagos = construirPagos();
        VBox vistaComparar = construirComparar();
        StackPane zona = new StackPane(vistaCompras);
        pestanas.seleccionProperty().addListener((o, x, y) -> {
            zona.getChildren().setAll(pestanaCompras.isSelected() ? vistaCompras
                    : pestanaProveedores.isSelected() ? vistaProveedores : pestanaPagos.isSelected() ? vistaPagos
                    : pestanaComparar.isSelected() ? vistaComparar : vistaDevoluciones);
            if (pestanaComparar.isSelected()) {
                cargarComparar();
            }
            // Las fechas se comparten entre compras, pagos y devoluciones.
            HBox periodo = periodo();
            if (pestanaCompras.isSelected()) {
                barraCompras.agregar(periodo);
            } else if (pestanaDevoluciones.isSelected()) {
                barraDevoluciones.agregar(periodo);
            } else if (pestanaPagos.isSelected()) {
                barraPagos.agregar(periodo);
            }
            principal.setVisible(!pestanaPagos.isSelected() && !pestanaComparar.isSelected());
            principal.setText(pestanaProveedores.isSelected() ? "Nuevo proveedor"
                    : pestanaDevoluciones.isSelected() ? "Devolver a proveedor" : "Nueva compra");
            principal.setGraphic(new org.kordamp.ikonli.javafx.FontIcon(pestanaProveedores.isSelected() ? "mdi2p-plus"
                    : pestanaDevoluciones.isSelected() ? "mdi2k-keyboard-return" : "mdi2c-cart-arrow-down"));
        });
        barraCompras.agregar(periodo());
        pagina.getChildren().addAll(pestanas, zona);
        return Ui.ajustable(pagina, zona, 320);
    }

    // ------------------------------------------------------------------ quién vende más barato

    private VBox construirComparar() {
        barraComparar = new BarraHerramientas();
        barraComparar.buscador("Buscar producto o proveedor");
        barraComparar.setAlCambiar(this::filtrarComparar);
        comparados = new TablaDatos<>(Diseno.Densidad.NORMAL);
        comparados.setClave(x -> x.productoId());
        comparados.dosLineas("Producto", x -> x.producto(), x -> x.ofertas().stream()
                .map(o -> o.proveedor() + " " + Dinero.formatear(o.costoCentavos()))
                .collect(java.util.stream.Collectors.joining(" · "))).flexible(260);
        comparados.dosLineas("Más barato", x -> x.mejor().proveedor(), x -> costo(x.unidad(), x.mejor())).ancho(210);
        comparados.dosLineas("Última compra", x -> x.ultima().proveedor(), x -> costo(x.unidad(), x.ultima())).ancho(210);
        comparados.etiqueta("Pagaste", x -> x.deMas(), v -> v <= 0 ? "El mejor precio" : Dinero.formatear(v) + " de más",
                v -> v <= 0 ? Etiqueta.Tono.EXITO : Etiqueta.Tono.AVISO).ancho(160).ayuda("Por pieza o por kilo, contra el más barato.");
        comparados.setVacio(new EstadoVacio("mdi2s-scale-balance", "Todavía no hay qué comparar.",
                "Salen los productos que compraste a dos o más proveedores en los últimos seis meses."));
        comparados.setSinResultados(EstadoVacio.sinResultados("No encontramos ese producto.", () -> barraComparar.limpiar()));
        VBox panel = Ui.panelTabla(barraComparar, comparados);
        VBox.setVgrow(panel, Priority.ALWAYS);
        return new VBox(panel);
    }

    private static String costo(com.cremerias.puntoventa.model.Unidad unidad,
                                com.cremerias.puntoventa.service.admin.ControlService.Oferta o) {
        return Dinero.formatear(o.costoCentavos()) + (unidad == com.cremerias.puntoventa.model.Unidad.PZA ? " / pza · " : " / kg · ")
                + Formatos.fechaCorta(o.fecha());
    }

    private void cargarComparar() {
        comparados.cargando("Comparando proveedores…");
        cargaComparar.cargar(() -> a.admin().control().proveedores(a.usuario()), lista -> {
            comparados.setDatos(lista);
            filtrarComparar();
        }, e -> comparados.error("No se pudieron comparar los proveedores.", AdminContexto.mensaje(e), this::cargarComparar));
    }

    private void filtrarComparar() {
        String t = barraComparar.busqueda();
        comparados.setFiltro(x -> Texto.contiene(t, x.producto()) || x.ofertas().stream().anyMatch(o -> Texto.contiene(t, o.proveedor())));
        barraComparar.exportar(comparados, "Quién vende más barato");
        barraComparar.setResultados(comparados.cuantos("producto", "productos"));
    }

    private HBox periodoActual;

    /** Del … al … (se mueve a la barra de la pestaña visible). */
    private HBox periodo() {
        if (periodoActual == null) {
            Label del = new Label("Del");
            del.getStyleClass().add("etiqueta-filtro");
            Label al = new Label("al");
            al.getStyleClass().add("etiqueta-filtro");
            periodoActual = com.cremerias.puntoventa.ui.componentes.AtajosPeriodo.fila(del, desde, al, hasta);
            periodoActual.setAlignment(Pos.CENTER_LEFT);
        }
        if (periodoActual.getParent() instanceof javafx.scene.layout.Pane padre) {
            padre.getChildren().remove(periodoActual);
        }
        return periodoActual;
    }

    // ------------------------------------------------------------------ compras

    private VBox construirCompras() {
        ResumenMetricas resumen = new ResumenMetricas();
        metricaTotal = resumen.agregar("Comprado").principal();
        metricaDevuelto = resumen.agregar("Devuelto a proveedores");

        barraCompras = new BarraHerramientas();
        barraCompras.buscador("Buscar folio, nota o proveedor");
        filtroProveedor = barraCompras.filtro("Proveedor", new ComboBox<>(), TODOS, CompraService.Proveedor::nombre);
        filtroProveedor.setValue(TODOS);
        filtroProveedor.setPrefWidth(220);
        barraCompras.setAlCambiar(this::filtrarCompras);

        compras = new TablaDatos<>(Diseno.Densidad.NORMAL);
        compras.setClave(CompraService.Resumen::id);
        compras.fecha("Fecha", CompraService.Resumen::fecha, null).ancho(124);
        compras.dosLineas("Folio", CompraService.Resumen::folio,
                c -> c.documento() == null ? null : "Nota " + c.documento()).ancho(170).minimo(160);
        compras.texto("Proveedor", CompraService.Resumen::proveedor).flexible(180);
        var columnaLineas = compras.numero("Productos", CompraService.Resumen::lineas, String::valueOf).ancho(96).minimo(94);
        compras.dinero("Total", CompraService.Resumen::totalCentavos).ancho(124);
        var columnaBonificacion = compras.etiqueta("Mercancía regalada", c -> c.conBonificacion() ? c.politica().nombre() : null,
                t -> t == null ? null : "Con regalo", t -> Etiqueta.Tono.INFO).ancho(150);
        compras.texto("Registró", CompraService.Resumen::usuario).ancho(170).oculta();
        var columnaAcciones = compras.acciones(
                Accion.<CompraService.Resumen>boton("mdi2e-eye-outline", "Ver detalle", c -> {
                    compras.tabla().getSelectionModel().select(c);
                    mostrarDetalle(c);
                    maestro.abrir();
                }),
                Accion.<CompraService.Resumen>menu("mdi2p-pencil-outline", c -> "Corregir", this::corregir),
                Accion.<CompraService.Resumen>menu("mdi2k-keyboard-return", c -> "Devolver al proveedor", this::devolver),
                Accion.<CompraService.Resumen>menu("mdi2t-trash-can-outline", c -> "Eliminar", this::eliminar));
        compras.setVacio(new EstadoVacio("mdi2c-cart-outline", "No hay compras en estas fechas.",
                "Aquí queda la mercancía que llega de tus proveedores.")
                .accion("Nueva compra", "mdi2p-plus", this::nuevaCompra));
        compras.setSinResultados(EstadoVacio.sinResultados("No encontramos compras con estos filtros.", barraCompras::limpiar));
        compras.setAlActivar(c -> {
            mostrarDetalle(c);
            maestro.abrir();
        });
        compras.seleccionadoProperty().addListener((o, x, c) -> {
            if (c != null && maestro.estaAbierto()) {
                mostrarDetalle(c);
            }
        });
        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barraCompras, compras), detalle, 640);
        maestro.setAlCerrar(() -> {
            cargaDetalle.cancelar();
            compras.tabla().requestFocus();
        });
        maestro.setAnchoCompleto(compras.anchoNecesario());
        maestro.tablaReducidaProperty().addListener((o, x, reducida) -> {
            columnaLineas.columna().setVisible(!reducida);
            columnaBonificacion.columna().setVisible(!reducida);
            columnaAcciones.columna().setVisible(!reducida);
        });

        VBox.setVgrow(maestro, Priority.ALWAYS);
        return new VBox(Diseno.ESPACIO_L, resumen, maestro);
    }

    private void filtrarCompras() {
        String t = barraCompras.busqueda();
        CompraService.Proveedor p = filtroProveedor.getValue() == null ? TODOS : filtroProveedor.getValue();
        compras.setFiltro(c -> (p.id() == null || p.id().equals(c.proveedorId()))
                && Texto.contiene(t, c.folio(), c.documento(), c.proveedor()));
        List<CompraService.Resumen> visibles = compras.visibles();
        metricaTotal.setValor(Dinero.formatear(visibles.stream().mapToLong(CompraService.Resumen::totalCentavos).sum()))
                .setContexto(periodoTexto());
        barraCompras.exportar(compras, "Compras");
        barraCompras.setResultados(compras.cuantos("compra", "compras"));
    }

    private String periodoTexto() {
        return Formatos.periodo(desde.getValue(), hasta.getValue());
    }

    private void mostrarDetalle(CompraService.Resumen c) {
        detalle.setTitulo("Compra " + c.folio(), c.proveedor() + " · " + Formatos.fechaHora(c.fecha()));
        List<Node> etiquetas = new ArrayList<>();
        if (c.conBonificacion()) {
            etiquetas.add(Etiqueta.de("Con regalo", Etiqueta.Tono.INFO));
            etiquetas.add(Etiqueta.simple(c.politica() == CompraService.PoliticaBonificacion.PRORRATEAR
                    ? "Costo repartido" : "Regalo a costo cero", Etiqueta.Tono.NEUTRO));
        }
        detalle.setEtiquetas(etiquetas.toArray(Node[]::new));
        VBox cifras = new VBox(6, PanelDetalle.cifra("Total de la compra", Dinero.formatear(c.totalCentavos()), null),
                PanelDetalle.dato("Nota o factura", c.documento() == null ? "—" : c.documento()),
                PanelDetalle.dato("Fecha de la nota", c.fechaDocumento() == null ? "—"
                        : Formatos.FECHA_CORTA.format(c.fechaDocumento())),
                PanelDetalle.dato("Registró", c.usuario()));
        VBox lineas = PanelDetalle.seccion("Productos", Ui.texto("Cargando…", "texto-secundario"));
        detalle.setContenido(cifras, lineas);
        Button devolver = Ui.secundario("Devolver al proveedor", "mdi2k-keyboard-return");
        devolver.setOnAction(e -> devolver(c));
        Button corregir = Ui.secundario("Corregir", "mdi2p-pencil-outline");
        corregir.setTooltip(new javafx.scene.control.Tooltip("Cambia un costo, una cantidad o un producto que se capturó mal"));
        corregir.setOnAction(e -> corregir(c));
        detalle.setAcciones(corregir, devolver);
        cargaDetalle.cargar(() -> a.admin().compras().detalle(c.id()), d -> {
            List<Node> filas = new ArrayList<>();
            for (CompraService.DetalleLinea l : d.lineas()) {
                String unidad = l.presentacion() == null ? (l.unidad() == Unidad.KG ? "kg" : "pzas")
                        : l.cantidadPagada().compareTo(java.math.BigDecimal.ONE) == 0 ? l.presentacion()
                        : enPlural(l.presentacion());
                String cantidades = l.cantidadPagada().stripTrailingZeros().toPlainString() + " " + unidad
                        + (l.cantidadBonificada().signum() > 0 ? " + " + l.cantidadBonificada().stripTrailingZeros()
                        .toPlainString() + " de regalo" : "") + " · " + Dinero.formatear(l.costoUnitarioCentavos()) + " c/u";
                String entro = "Entró " + Cantidades.formatear(l.unidad(), l.recibidaBase()) + " a "
                        + Dinero.formatear(l.costoBaseCentavos()) + Formatos.porUnidad(l.unidad())
                        + (l.loteBonificadoId() == null ? "" : " (lo regalado, aparte y sin costo)");
                filas.add(PanelDetalle.filaLista(l.producto(), cantidades + "\n" + entro,
                        Dinero.formatear(l.importeCentavos()), null));
            }
            List<Node> contenido = new ArrayList<>();
            contenido.add(lineas.getChildren().getFirst());
            contenido.add(filas.isEmpty() ? Ui.texto("Sin productos.", "texto-secundario") : PanelDetalle.lista(filas));
            if (d.notas() != null && !d.notas().isBlank()) {
                contenido.add(Ui.texto("Notas: " + d.notas(), "campo-ayuda"));
            }
            lineas.getChildren().setAll(contenido);
        }, e -> lineas.getChildren().set(1, Ui.texto("No se pudo cargar el detalle: " + AdminContexto.mensaje(e),
                "texto-error")));
    }

    private void nuevaCompra() {
        DialogoCompra.abrir(a, this::cargar);
    }

    // ------------------------------------------------------------------ proveedores

    private VBox construirProveedores() {
        barraProveedores = new BarraHerramientas();
        barraProveedores.buscador("Buscar proveedor, RFC o contacto");
        barraProveedores.setAlCambiar(this::filtrarProveedores);
        proveedores = new TablaDatos<>(Diseno.Densidad.NORMAL);
        proveedores.setClave(CompraService.Proveedor::id);
        proveedores.dosLineas("Proveedor", CompraService.Proveedor::nombre,
                p -> p.rfc() == null ? null : "RFC " + p.rfc()).flexible(220);
        proveedores.dosLineas("Contacto", p -> p.contacto() == null ? "—" : p.contacto(),
                CompraService.Proveedor::telefono).ancho(220);
        proveedores.textoLargo("Notas", p -> p.notas() == null ? "" : p.notas()).ancho(240);
        proveedores.etiqueta("Estado", p -> p.activo() ? 0 : 1, v -> v == 0 ? "Activo" : "Inactivo",
                v -> v == 0 ? Etiqueta.Tono.EXITO : Etiqueta.Tono.NEUTRO).ancho(110);
        proveedores.acciones(
                Accion.<CompraService.Proveedor>boton("mdi2p-pencil-outline", "Editar",
                        p -> DialogoCompra.proveedor(a, p, this::cargar)),
                Accion.<CompraService.Proveedor>menu("mdi2c-cancel", p -> p.activo() ? "Deshabilitar" : "Habilitar",
                        this::cambiarActivo));
        proveedores.marcar("atenuada", p -> !p.activo());
        proveedores.setVacio(new EstadoVacio("mdi2t-truck-outline", "Aún no hay proveedores.",
                "Agrega a quienes te venden mercancía para registrar sus compras.")
                .accion("Nuevo proveedor", "mdi2p-plus", () -> DialogoCompra.proveedor(a, null, this::cargar)));
        proveedores.setSinResultados(EstadoVacio.sinResultados("No encontramos proveedores con esa búsqueda.",
                barraProveedores::limpiar));
        proveedores.setAlActivar(p -> DialogoCompra.proveedor(a, p, this::cargar));
        VBox panel = Ui.panelTabla(barraProveedores, proveedores);
        VBox.setVgrow(panel, Priority.ALWAYS);
        return new VBox(panel);
    }

    /** El proveedor que se pidió desde «Ir a…»: se elige en cuanto cargue la lista. */
    private String proveedorPorVer;

    private void filtrarProveedores() {
        String t = barraProveedores.busqueda();
        proveedores.setFiltro(p -> Texto.contiene(t, p.nombre(), p.rfc(), p.contacto()));
        barraProveedores.exportar(proveedores, "Proveedores");
        barraProveedores.setResultados(proveedores.cuantos("proveedor", "proveedores"));
    }

    private void cambiarActivo(CompraService.Proveedor p) {
        boolean activar = !p.activo();
        DialogoConfirmacion.mostrar(a.dialogos(), (activar ? "¿Habilitar a " : "¿Deshabilitar a ") + p.nombre() + "?",
                activar ? "Volverá a aparecer al registrar compras."
                        : "Ya no aparecerá al registrar compras. Sus compras y devoluciones se conservan.",
                activar ? "Habilitar" : "Deshabilitar", !activar,
                () -> a.enFondo(activar ? "Proveedor habilitado" : "Proveedor deshabilitado",
                        () -> a.admin().compras().cambiarActivoProveedor(p, activar, a.usuario()), this::cargar));
    }

    // ------------------------------------------------------------------ pagos con dinero de la caja

    private VBox construirPagos() {
        barraPagos = new BarraHerramientas();
        barraPagos.buscador("Buscar proveedor, nota o sucursal");
        barraPagos.setAlCambiar(this::filtrarPagos);
        pagos = new TablaDatos<>(Diseno.Densidad.NORMAL);
        pagos.setClave(CompraService.PagoEnCaja::id);
        pagos.fecha("Fecha", CompraService.PagoEnCaja::fecha, null).ancho(124);
        pagos.dosLineas("Proveedor", p -> p.proveedor() == null ? "No dijeron a quién" : p.proveedor(),
                p -> p.nota() == null ? null : "Nota " + p.nota()).flexible(180);
        pagos.dosLineas("Salió de", CompraService.PagoEnCaja::sucursal, p -> p.cajero()
                + (p.autorizo() == null ? "" : " · autorizó " + p.autorizo())).flexible(200);
        pagos.dinero("Pagado", CompraService.PagoEnCaja::montoCentavos).ancho(110);
        pagos.etiqueta("¿Tiene su compra?", CompraService.PagoEnCaja::estado, CompraService.EstadoPago::nombre,
                e -> switch (e) {
                    case CUADRA -> Etiqueta.Tono.EXITO;
                    case SIN_COMPRA, DE_MAS -> Etiqueta.Tono.PELIGRO;
                    case FALTA, SIN_NOTA -> Etiqueta.Tono.AVISO;
                }).ancho(184);
        pagos.textoLargo("Detalle", p -> p.compraFolio() == null ? "" : p.compraFolio()
                + (p.diferenciaCentavos() == 0 ? "" : p.diferenciaCentavos() < 0
                ? " · faltan " + Dinero.formatear(-p.diferenciaCentavos())
                : " · sobran " + Dinero.formatear(p.diferenciaCentavos()))).ancho(190);
        pagos.setVacio(new EstadoVacio("mdi2c-cash-minus", "No hay pagos con dinero de la caja en estas fechas.",
                "Salen aquí cuando en una caja hacen un retiro con el concepto «Pago a proveedor»."));
        pagos.setSinResultados(EstadoVacio.sinResultados("No encontramos pagos con esa búsqueda.", barraPagos::limpiar));
        VBox panel = Ui.panelTabla(barraPagos, pagos);
        VBox.setVgrow(panel, Priority.ALWAYS);
        return new VBox(panel);
    }

    private void filtrarPagos() {
        String t = barraPagos.busqueda();
        pagos.setFiltro(p -> Texto.contiene(t, p.proveedor(), p.nota(), p.sucursal(), p.cajero(), p.compraFolio(),
                p.estado().nombre()));
        barraPagos.exportar(pagos, "Pagos a proveedores en caja");
        barraPagos.setResultados(pagos.cuantos("pago", "pagos") + " · "
                + Dinero.formatear(pagos.visibles().stream().mapToLong(CompraService.PagoEnCaja::montoCentavos).sum()));
    }

    // ------------------------------------------------------------------ devoluciones a proveedor

    private VBox construirDevoluciones() {
        barraDevoluciones = new BarraHerramientas();
        barraDevoluciones.buscador("Buscar folio, proveedor o motivo");
        barraDevoluciones.setAlCambiar(this::filtrarDevoluciones);
        devoluciones = new TablaDatos<>(Diseno.Densidad.NORMAL);
        devoluciones.setClave(CompraService.DevolucionResumen::id);
        devoluciones.fecha("Fecha", CompraService.DevolucionResumen::fecha, null).ancho(124);
        devoluciones.dosLineas("Folio", CompraService.DevolucionResumen::folio,
                d -> d.compraFolio() == null ? null : "De la compra " + d.compraFolio()).ancho(190).minimo(180);
        devoluciones.texto("Proveedor", CompraService.DevolucionResumen::proveedor).ancho(200);
        devoluciones.textoLargo("Motivo", CompraService.DevolucionResumen::motivo).flexible(200);
        devoluciones.etiqueta("Compensación", CompraService.DevolucionResumen::tratamiento, CompraService.Tratamiento::nombre,
                t -> Etiqueta.Tono.NEUTRO).ancho(210);
        devoluciones.dinero("Costo", CompraService.DevolucionResumen::costoCentavos).ancho(120)
                .ayuda("Lo que costó la mercancía que salió del almacén.");
        devoluciones.texto("Registró", CompraService.DevolucionResumen::usuario).ancho(170).oculta();
        devoluciones.acciones(Accion.<CompraService.DevolucionResumen>boton("mdi2u-undo", "Deshacer", this::deshacerDevolucion));
        devoluciones.setVacio(new EstadoVacio("mdi2k-keyboard-return", "No hay devoluciones a proveedor en estas fechas.",
                "Si algo llegó mal o caducado, regrésalo con «Devolver a proveedor»."));
        devoluciones.setSinResultados(EstadoVacio.sinResultados("No encontramos devoluciones con esa búsqueda.",
                barraDevoluciones::limpiar));
        VBox panel = Ui.panelTabla(barraDevoluciones, devoluciones);
        VBox.setVgrow(panel, Priority.ALWAYS);
        return new VBox(panel);
    }

    private void deshacerDevolucion(CompraService.DevolucionResumen d) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Deshacer esta devolución?", "La mercancía que se le regresó a " + d.proveedor()
                        + " vuelve al almacén, como si no se hubiera devuelto.", "Deshacer", false,
                () -> a.enFondo("Devolución deshecha", () -> a.admin().compras().deshacerDevolucion(d.id(), a.usuario()),
                        this::cargar));
    }

    private void filtrarDevoluciones() {
        String t = barraDevoluciones.busqueda();
        devoluciones.setFiltro(d -> Texto.contiene(t, d.folio(), d.proveedor(), d.motivo(), d.compraFolio()));
        barraDevoluciones.exportar(devoluciones, "Devoluciones a proveedor");
        barraDevoluciones.setResultados(devoluciones.cuantos("devolución", "devoluciones"));
    }

    /** Regresa mercancía al proveedor; {@code compra} la liga a una compra (sale de sus lotes). */
    /** «Pieza» → «Piezas», «Caja de leche» → «Cajas de leche». */
    static String enPlural(String presentacion) {
        String[] partes = presentacion.strip().split(" ", 2);
        return partes[0].isEmpty() ? presentacion : com.cremerias.puntoventa.model.Producto.enPlural(partes[0])
                + (partes.length > 1 ? " " + partes[1] : "");
    }

    /** La compra corregida es otra: se cierra el panel, que enseñaba la que estaba mal. */
    private void corregir(CompraService.Resumen c) {
        DialogoCompra.corregir(a, c, () -> {
            maestro.cerrar();
            cargar();
        });
    }

    private void eliminar(CompraService.Resumen c) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Eliminar la compra " + c.folio() + "?",
                "De " + c.proveedor() + " por " + Dinero.formatear(c.totalCentavos()) + ". Su mercancía sale del almacén y la compra "
                        + "deja de contar. Úsalo si se capturó dos veces; si solo tiene un dato mal, mejor «Corregir».",
                "Eliminar compra", true, () -> a.enFondo("Compra eliminada", () -> a.admin().compras().quitar(c.id(), a.usuario()),
                        () -> {
                            maestro.cerrar();
                            cargar();
                        }));
    }

    private void devolver(CompraService.Resumen compra) {
        List<CompraService.Proveedor> lista = proveedores.datos().stream().filter(CompraService.Proveedor::activo).toList();
        Dialogo d = new Dialogo("Devolver a proveedor", compra == null ? "Al registrarla sale del almacén, a lo que costó: primero lo que ya caducó y luego lo más antiguo."
                : "De la compra " + compra.folio() + " · " + compra.proveedor(), "mdi2k-keyboard-return", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(640);
        String devolucionId = Ids.nuevo();
        ComboBox<CompraService.Proveedor> proveedor = new ComboBox<>(FXCollections.observableArrayList(lista));
        proveedor.setConverter(Combos.de(CompraService.Proveedor::nombre));
        proveedor.setMaxWidth(Double.MAX_VALUE);
        proveedor.setPromptText("Elige el proveedor");
        if (compra != null) {
            lista.stream().filter(p -> p.id().equals(compra.proveedorId())).findFirst().ifPresent(proveedor::setValue);
            proveedor.setDisable(true);
        }
        Formulario.Campo campoProveedor = Formulario.campo("Proveedor", proveedor);

        // De una compra solo se regresa lo que venía en ella: lo demás se rechazaba al guardar.
        java.util.Set<String> deLaCompra = compra == null ? null : a.admin().compras().detalle(compra.id()).lineas().stream()
                .map(CompraService.DetalleLinea::productoId).collect(java.util.stream.Collectors.toSet());
        List<ProductoCatalogo> productos = a.admin().productos().listar().stream()
                .filter(p -> deLaCompra == null ? p.activo() : deLaCompra.contains(p.id())).toList();
        ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(productos);
        producto.setMaxWidth(Double.MAX_VALUE);
        TextField cantidad = new TextField();
        Campos.soloNumeros(cantidad, 0);
        cantidad.setPrefColumnCount(7);
        cantidad.setMinWidth(Region.USE_PREF_SIZE); // un nombre largo no le quita su lugar
        cantidad.setAlignment(Pos.CENTER_RIGHT);
        cantidad.setPromptText("Cantidad");
        UnidadCaptura unidad = new UnidadCaptura(cantidad, null);
        producto.valueProperty().addListener((o, x, p) -> unidad.setUnidad(p == null ? null : p.unidad()));
        Button agregar = Ui.boton("Agregar", "mdi2p-plus");
        agregar.setMinWidth(Region.USE_PREF_SIZE);
        HBox captura = new HBox(8, producto, cantidad, unidad, agregar);
        captura.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(producto, Priority.ALWAYS);
        Label errorCaptura = Ui.texto("", "campo-error");
        errorCaptura.managedProperty().bind(errorCaptura.visibleProperty());
        errorCaptura.setVisible(false);
        List<CompraService.LineaDevolucion> lineas = new ArrayList<>();
        VBox listaLineas = new VBox(4);
        Runnable[] dibujar = new Runnable[1];
        dibujar[0] = () -> {
            listaLineas.getChildren().clear();
            for (CompraService.LineaDevolucion l : lineas) {
                Button quitar = Ui.boton(null, "mdi2t-trash-can-outline", "flat", "boton-icono", "danger");
                quitar.setOnAction(e -> {
                    lineas.remove(l);
                    dibujar[0].run();
                });
                listaLineas.getChildren().add(PanelDetalle.filaLista(l.producto().nombre(), null,
                        Cantidades.formatear(l.producto().unidad(), l.cantidad()), quitar));
            }
            if (lineas.isEmpty()) {
                listaLineas.getChildren().add(Ui.texto("Agrega lo que se regresa.", "campo-ayuda"));
            }
        };
        dibujar[0].run();
        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable[] otraVez = new Runnable[1];
        Runnable accionAgregar = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            BigDecimal c = p == null ? null : DialogoCompra.base(p, cantidad.getText()).orElse(null);
            if (p == null || c == null) {
                errorCaptura.setText(p == null ? SelectorProducto.falta(producto) : "Escribe la cantidad.");
                errorCaptura.setVisible(true);
                return;
            }
            BigDecimal hay = a.admin().almacen().existencia(p.id(), a.admin().almacen().almacenId());
            if (c.compareTo(hay) > 0) {
                errorCaptura.setText(hay.signum() <= 0 ? "Ya no hay " + p.nombre() + " en el almacén."
                        : "Solo hay " + Cantidades.formatear(p.unidad(), hay) + " de " + p.nombre() + " en el almacén.");
                errorCaptura.setVisible(true);
                cantidad.requestFocus();
                return;
            }
            errorCaptura.setVisible(false);
            lineas.removeIf(l -> l.producto().id().equals(p.id()));
            lineas.add(new CompraService.LineaDevolucion(p, null, c));
            producto.getEditor().clear();
            producto.setValue(null);
            cantidad.clear();
            d.marcarCambios();
            dibujar[0].run();
        };
        Runnable agregarRevisando = () -> {
            if (!peso.pregunta(SelectorProducto.valor(producto), cantidad.textProperty(), accionAgregar)) {
                accionAgregar.run();
            }
        };
        agregar.setOnAction(e -> agregarRevisando.run());
        cantidad.setOnAction(e -> agregarRevisando.run());

        TextField motivo = new TextField();
        motivo.setPromptText("Ej. Llegó caducado, empaque roto");
        Formulario.Campo campoMotivo = Formulario.campo("Motivo", motivo);
        ComboBox<CompraService.Tratamiento> tratamiento = new ComboBox<>(FXCollections.observableArrayList(
                CompraService.Tratamiento.values()));
        tratamiento.setValue(CompraService.Tratamiento.POR_DEFINIR);
        tratamiento.setMaxWidth(Double.MAX_VALUE);
        TextField evidencia = new TextField();
        evidencia.setPromptText("Folio de la nota de crédito, foto…");
        motivo.textProperty().addListener((o, x, y) -> campoMotivo.setError(null));

        d.setContenido(campoProveedor,
                Formulario.seccionSeparada("Qué se regresa", compra == null
                                ? null : "Al registrarla sale del almacén, de lo que entró con esa compra: primero lo que ya caducó.",
                        captura, errorCaptura, listaLineas),
                Formulario.seccionSeparada("Motivo y compensación",
                        "La compensación se acuerda con el proveedor; si aún no se sabe, queda «Por definir».",
                        campoMotivo, Formulario.fila(Formulario.campo("Compensación", tratamiento),
                                Formulario.opcional("Comprobante", evidencia))));
        Runnable guardar = () -> {
            boolean valido = true;
            if (proveedor.getValue() == null) {
                campoProveedor.setError("Elige el proveedor.");
                valido = false;
            }
            if (motivo.getText() == null || motivo.getText().isBlank()) {
                campoMotivo.setError("Escribe por qué se regresa.");
                valido = false;
            }
            // Lo elegido sin pulsar «Agregar» también va: antes se perdía sin avisar.
            if (SelectorProducto.pendiente(producto)) {
                if (peso.pregunta(SelectorProducto.valor(producto), cantidad.textProperty(), otraVez[0])) {
                    return;
                }
                accionAgregar.run();
                if (SelectorProducto.pendiente(producto)) {
                    return; // ahí mismo dice qué falta
                }
            }
            if (lineas.isEmpty()) {
                d.mostrarError("Agrega al menos un producto.");
                valido = false;
            }
            if (!valido) {
                com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
            }
            CompraService.Proveedor p = proveedor.getValue();
            String m = motivo.getText();
            CompraService.Tratamiento t = tratamiento.getValue();
            String ev = evidencia.getText();
            List<CompraService.LineaDevolucion> datos = List.copyOf(lineas);
            a.guardar(d, "Devolución a proveedor registrada", () -> a.admin().compras().devolverAProveedor(devolucionId, p,
                    compra == null ? null : compra.id(), datos, m, t, ev, a.usuario()), this::cargar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        otraVez[0] = guardar;
        d.agregarBoton("Registrar devolución", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        SelectorProducto.alLeer(d, producto, cantidad);
        d.setFocoInicial(compra == null ? proveedor : producto);
        d.vigilarCambios(proveedor, motivo, tratamiento, evidencia);
        a.dialogos().mostrar(d);
    }

    // ------------------------------------------------------------------ carga

    private record Datos(List<CompraService.Resumen> compras, List<CompraService.Proveedor> proveedores,
                         List<CompraService.DevolucionResumen> devoluciones, List<CompraService.PagoEnCaja> pagos) {
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    /** {@code "nueva"} registra una compra; {@code "proveedores"} abre su pestaña. */
    @Override
    public void abrir(String seccion) {
        if ("nueva".equals(seccion)) {
            nuevaCompra();
        } else if ("proveedores".equals(seccion)) {
            pestanaProveedores.setSelected(true);
        } else if (seccion.startsWith("ver:")) {
            pestanaProveedores.setSelected(true);
            barraProveedores.limpiar();
            proveedorPorVer = seccion.substring("ver:".length());
            cargar();
        }
    }

    private void cargar() {
        LocalDate d = desde.getValue();
        LocalDate h = hasta.getValue();
        if (d == null || h == null) {
            return;
        }
        if (d.isAfter(h)) {
            a.avisos().advertencia("Revisa las fechas: la primera es después de la segunda.");
            return;
        }
        compras.cargando("Cargando compras…");
        carga.cargar(() -> new Datos(a.admin().compras().listar(d, h, null), a.admin().compras().proveedores(),
                a.admin().compras().devolucionesProveedor(d, h), a.admin().compras().pagosEnCaja(d, h, a.usuario())), datos -> {
            CompraService.Proveedor elegido = filtroProveedor.getValue();
            List<CompraService.Proveedor> opciones = new ArrayList<>();
            opciones.add(TODOS);
            opciones.addAll(datos.proveedores());
            filtroProveedor.setItems(FXCollections.observableArrayList(opciones));
            filtroProveedor.setValue(elegido == null || elegido.id() == null ? TODOS : opciones.stream()
                    .filter(p -> Objects.equals(p.id(), elegido.id())).findFirst().orElse(TODOS));
            compras.setDatos(datos.compras());
            proveedores.setDatos(datos.proveedores());
            devoluciones.setDatos(datos.devoluciones());
            pagos.setDatos(datos.pagos());
            Pestanas.setContador(pestanaPagos, (int) datos.pagos().stream()
                    .filter(p -> p.estado() == CompraService.EstadoPago.SIN_COMPRA
                            || p.estado() == CompraService.EstadoPago.DE_MAS).count(), true);
            filtrarPagos();
            long devuelto = datos.devoluciones().stream().mapToLong(CompraService.DevolucionResumen::costoCentavos).sum();
            metricaDevuelto.setValor(Dinero.formatear(devuelto))
                    .setContexto(Texto.plural(datos.devoluciones().size(), "devolución", "devoluciones"));
            filtrarCompras();
            filtrarProveedores();
            if (proveedorPorVer != null) {
                proveedores.seleccionar(proveedorPorVer);
                proveedorPorVer = null;
            }
            filtrarDevoluciones();
            if (maestro.estaAbierto() && compras.seleccionado() != null) {
                mostrarDetalle(compras.seleccionado());
            }
        }, e -> {
            if (compras.sinDatos()) {
                compras.error("No se pudieron cargar las compras.", AdminContexto.mensaje(e), this::cargar);
            } else {
                a.avisos().errorConAccion("No se pudieron actualizar las compras: " + AdminContexto.mensaje(e),
                        "Reintentar", this::cargar);
            }
        });
    }
}
