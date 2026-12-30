package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.service.InventarioSucursalService;
import com.cremerias.puntoventa.service.InventarioSucursalService.EstadoInventario;
import com.cremerias.puntoventa.service.InventarioSucursalService.FilaDetallada;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.ui.tutorial.GuiaPantalla;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Todo lo de cada sucursal en un solo lugar: qué productos vende («Agregar productos a una tienda»), cuánto tiene, con
 * qué mínimo y máximo, a qué precio y cuánto se vende. La misma lista en varias vistas para que cada
 * columna se lea completa; «Mínimos y máximos» ({@link LimitesVista}) es la única que se edita.
 */
public class ProductosSucursalPagina extends Pagina {

    private enum Vista { INVENTARIO, LIMITES, PRECIOS, VENTAS }

    private enum Estado {
        TODOS("Todos los estados", null), EN_CAMINO("Viene en camino", EstadoInventario.EN_CAMINO),
        AGOTADO("Agotado", EstadoInventario.AGOTADO),
        EN_MINIMO("En mínimo", EstadoInventario.EN_MINIMO), POR_REABASTECER("Ya lo pidió", EstadoInventario.POR_REABASTECER),
        SIN_SURTIR("Aún sin surtir", EstadoInventario.SIN_SURTIR), CON_EXISTENCIA("Con existencia", EstadoInventario.OK);

        final String texto;
        final EstadoInventario estado;

        Estado(String texto, EstadoInventario estado) {
            this.texto = texto;
            this.estado = estado;
        }
    }

    /** Cuáles son camiones, para no llamarles tiendas. */
    private java.util.Set<String> rutas = java.util.Set.of();
    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);
    private static final String TODAS_CAT = "Todas";
    private static final String TODAS_MARCAS = "Todas";
    private static final String TEMP_TODOS = "Todos";
    private static final String TEMP_SI = "De temporada";
    private static final String TEMP_NO = "Regulares";

    /** Lotes y movimientos del producto en la sucursal, para el detalle. */
    private record DatosDetalle(List<LoteRepository.Lote> lotes, List<InventarioSucursalService.Movimiento> movimientos) {
    }

    private final Cargador carga = new Cargador();
    private final Cargador cargaDetalle = new Cargador();
    private BarraHerramientas barra;
    private ComboBox<Sucursal> sucursal;
    private ComboBox<Estado> estado;
    private ComboBox<String> categoria;
    private ComboBox<String> marca;
    private ComboBox<String> temporada;
    private CheckBox soloConExistencia;
    private DatePicker desdeVendido;
    private DatePicker hastaVendido;
    private Segmentado<Vista> vista;
    private TablaDatos<FilaDetallada> tabla;
    private TableColumn<FilaDetallada, ?> columnaSucursal;
    private final List<TableColumn<FilaDetallada, ?>> columnasInventario = new ArrayList<>();
    private final List<TableColumn<FilaDetallada, ?>> columnasPrecios = new ArrayList<>();
    private final List<TableColumn<FilaDetallada, ?>> columnasVentas = new ArrayList<>();
    /** Se ocultan con el detalle acoplado: quedan la sucursal, el producto y la cifra principal de la vista. */
    private final Set<TableColumn<FilaDetallada, ?>> secundarias = new HashSet<>();
    private boolean aplicandoVista;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;
    private LimitesVista limites;
    private boolean revirtiendo;

    public ProductosSucursalPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return enLimites() ? "Mínimos y máximos" : "Productos por sucursal";
    }

    @Override
    public TextField busqueda() {
        return enLimites() ? limites.busqueda() : barra.campoBusqueda();
    }

    @Override
    public boolean cambiosPendientes() {
        return limites != null && limites.cambiosPendientes();
    }

    @Override
    public void descartarCambios() {
        limites.descartarCambios();
    }

    /** {@code "limites"} abre los mínimos y máximos; {@code "precios"}, los precios; {@code "asignar"}, el formulario para asignar productos. */
    @Override
    public void abrir(String seccion) {
        if ("existencias".equals(seccion)) {
            vista.setValor(Vista.INVENTARIO);
        } else if ("limites".equals(seccion)) {
            vista.setValor(Vista.LIMITES);
        } else if ("precios".equals(seccion)) {
            vista.setValor(Vista.PRECIOS);
        } else if ("asignar".equals(seccion)) {
            asignar(elegida());
        } else if ("excel".equals(seccion)) {
            cambiarConExcel();
        }
    }

    private void cambiarConExcel() {
        if (cambiosPendientes()) {
            a.avisos().advertencia("Tienes mínimos y máximos sin guardar. Guárdalos o descártalos antes de usar Excel.");
            return;
        }
        DialogoListaExcel.abrir(a, enLimites() ? limites.sucursal() : elegida(), this::alMostrar);
    }

    @Override
    public String claveGuia(String clave) {
        return enLimites() ? "limites" : clave;
    }

    private boolean enLimites() {
        return vista != null && vista.getValor() == Vista.LIMITES;
    }

    @Override
    protected Node construir() {
        Button asignar = Ui.principal("Agregar productos a una tienda", "mdi2p-plus");
        asignar.setOnAction(e -> asignar(enLimites() ? limites.sucursal() : elegida()));
        Button excel = Ui.boton("Cambiar con Excel", "mdi2m-microsoft-excel");
        excel.setOnAction(e -> cambiarConExcel());
        VBox pagina = Ui.pagina("Productos por sucursal",
                "Qué vende cada sucursal, cuánto tiene y con qué mínimo y máximo.", excel, asignar);

        limites = new LimitesVista(a, this::asignar);
        vista = new Segmentado<Vista>()
                .opcion(Vista.INVENTARIO, "Existencias", "mdi2p-package-variant-closed")
                .opcion(Vista.LIMITES, "Mínimos y máximos", "mdi2t-tune-vertical")
                .opcion(Vista.PRECIOS, "Precio y ganancia", "mdi2t-tag-outline")
                .opcion(Vista.VENTAS, "Qué se vende más", "mdi2c-chart-timeline-variant");
        LocalDate hoy = LocalDate.now();
        desdeVendido = new DatePicker(hoy.minusDays(29));
        hastaVendido = new DatePicker(hoy);
        for (DatePicker p : List.of(desdeVendido, hastaVendido)) {
            p.setEditable(false);
            p.setPrefWidth(150);
            p.valueProperty().addListener((o, x, y) -> cargar());
        }
        Label etiquetaPeriodo = new Label("Ventas del");
        etiquetaPeriodo.getStyleClass().add("etiqueta-filtro");
        etiquetaPeriodo.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        Label al = new Label("al");
        al.getStyleClass().add("etiqueta-filtro");
        HBox periodo = new HBox(8, etiquetaPeriodo, desdeVendido, al, hastaVendido);
        periodo.setAlignment(Pos.CENTER_RIGHT);
        periodo.visibleProperty().bind(vista.valorProperty().isEqualTo(Vista.VENTAS));
        periodo.managedProperty().bind(periodo.visibleProperty());
        HBox barraVistas = new HBox(12, vista, Ui.espacio(), periodo);
        barraVistas.setAlignment(Pos.CENTER_LEFT);

        barra = new BarraHerramientas();
        barra.buscador("Buscar producto o código");
        sucursal = barra.filtro("Sucursal", new ComboBox<>(), TODAS, s -> s.id() == null ? s.nombre() : Formatos.sucursal(s));
        sucursal.setPrefWidth(210);
        sucursal.valueProperty().addListener((o, x, y) -> cargar());
        estado = barra.filtro("Estado", new ComboBox<>(FXCollections.observableArrayList(Estado.values())), Estado.TODOS,
                e -> e.texto);
        estado.setValue(Estado.TODOS);
        categoria = barra.filtroAdicional("Categoría", new ComboBox<>(FXCollections.observableArrayList(TODAS_CAT)),
                TODAS_CAT, c -> c);
        categoria.setValue(TODAS_CAT);
        com.cremerias.puntoventa.ui.componentes.IconoCategoria.enLista(categoria, TODAS_CAT);
        marca = barra.filtroAdicional("Marca", new ComboBox<>(FXCollections.observableArrayList(TODAS_MARCAS)),
                TODAS_MARCAS, m -> m);
        marca.setValue(TODAS_MARCAS);
        temporada = barra.filtroAdicional("Temporada",
                new ComboBox<>(FXCollections.observableArrayList(TEMP_TODOS, TEMP_SI, TEMP_NO)), TEMP_TODOS, t -> t);
        temporada.setValue(TEMP_TODOS);
        soloConExistencia = new CheckBox("Solo con existencia");
        barra.filtroAdicional("", soloConExistencia, soloConExistencia::isSelected, soloConExistencia::getText,
                () -> soloConExistencia.setSelected(false), soloConExistencia.selectedProperty());
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(f -> f.sucursal().id() + "/" + f.fila().producto().id());
        columnaSucursal = tabla.dosLineas("Sucursal", f -> f.sucursal().nombre(), f -> f.sucursal().codigo())
                .ancho(190).columna();
        tabla.producto("Producto", f -> f.fila().producto().nombre(), f -> detalleProducto(f.fila().producto()), f -> f.fila().producto().categoria())
                .flexible(220);

        // Inventario
        columnasInventario.add(tabla.cantidad("Existencia", f -> f.fila().existencia(), f -> f.fila().producto().unidad(),
                        f -> enCamino(f.fila().producto().unidad(), f.fila().enCamino())).ancho(150)
                .ayuda("Lo que ya está en la tienda. Lo que viene en camino va aparte: se vende cuando lo reciba.").columna());
        columnasInventario.add(secundaria(tabla.formato("Mínimo", f -> f.fila().minimo(),
                (f, v) -> f.fila().maximo().signum() == 0 ? "Sin mínimo" : Cantidades.formatear(f.fila().producto().unidad(), v))
                .numero().ancho(110).ayuda("Al llegar aquí, la sucursal pide lo que le falta. «Sin mínimo» = no se pide solo.").columna()));
        columnasInventario.add(secundaria(tabla.formato("Máximo", f -> f.fila().maximo(),
                (f, v) -> v.signum() == 0 ? "—" : Cantidades.formatear(f.fila().producto().unidad(), v))
                .numero().ancho(116).ayuda("Lo que se pide es hasta llegar a este máximo.")
                .columna()));
        // Todas las filas dicen su estado (una celda vacía parece un error); lo normal va en gris para
        // que las excepciones resalten.
        columnasInventario.add(tabla.etiqueta("Estado", FilaDetallada::estado, ProductosSucursalPagina::textoEstado,
                        e -> e == EstadoInventario.OK ? Etiqueta.Tono.NEUTRO : tonoEstado(e))
                .ancho(150).ayuda("Resaltan los agotados, los que están en su mínimo y los que esperan su orden.")
                .columna());

        // Precios y costos
        columnasPrecios.add(tabla.formato("Precio principal", f -> precioPrincipal(f), (f, v) -> v < 0 ? "Sin precio"
                        : nombrePrincipal(f) + " · " + Dinero.formatear(v)).ancho(164)
                .ayuda("Precio actual de la presentación principal (de lo más antiguo que le queda).").columna());
        columnasPrecios.add(secundaria(tabla.textoLargo("Otros precios", ProductosSucursalPagina::otrosPrecios).ancho(150)
                .columna()));
        columnasPrecios.add(secundaria(tabla.dinero("Costo", FilaDetallada::costoPromedioCentavos).ancho(110)
                .ayuda("Valor del inventario entre la existencia.").columna()));
        columnasPrecios.add(tabla.formato("Ganas", ProductosSucursalPagina::ganas, (f, v) -> v == Long.MIN_VALUE ? "—"
                        : Dinero.formatear(v)).numero().ancho(110)
                .ayuda("El precio principal menos lo que te costó. No descuenta gastos ni sueldos.").columna());

        columnasPrecios.add(tabla.acciones(TablaDatos.Accion.<FilaDetallada>boton("mdi2t-tag-outline", "Cambiar precio",
                this::cambiarPrecio).si(f -> !f.fila().precios().isEmpty())).columna());

        // Ventas y rotación
        vendido = tabla.cantidad("Vendido", FilaDetallada::cantidadVendida, f -> f.fila().producto().unidad())
                .ancho(120).ayuda("Cantidad vendida en el periodo elegido.").columna();
        columnasVentas.add(vendido);
        columnasVentas.add(secundaria(tabla.dinero("Importe vendido", FilaDetallada::importeVendidoCentavos).ancho(140)
                .columna()));
        columnasVentas.add(tabla.formato("Ganancia", f -> f.gananciaCentavos() == null ? Long.MIN_VALUE : f.gananciaCentavos(),
                        (f, v) -> f.gananciaCentavos() != null ? Dinero.formatear(v)
                                : f.importeVendidoCentavos() == 0 ? "—" : "Sin costo")
                .numero().ancho(120).ayuda("Lo vendido en el periodo menos lo que costó. No descuenta gastos ni sueldos.")
                .columna());
        columnasVentas.add(tabla.formato("Días sin vender", f -> f.diasSinVenta() == null ? Long.MAX_VALUE : f.diasSinVenta(),
                        (f, v) -> f.diasSinVenta() == null ? "Nunca se ha vendido" : Texto.plural(v, "día", "días"))
                .numero().ancho(150).columna());

        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos productos con estos filtros.", barra::limpiar));
        tabla.setAlActivar(f -> {
            mostrarDetalle(f);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, f) -> {
            if (f != null && maestro.estaAbierto()) {
                mostrarDetalle(f);
            }
        });
        vista.valorProperty().addListener((o, antes, ahora) -> cambiarVista(antes, ahora));
        aplicarVista();

        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 640);
        maestro.setAlCerrar(() -> {
            cargaDetalle.cancelar();
            tabla.tabla().requestFocus();
        });
        maestro.tablaReducidaProperty().addListener((o, x, y) -> aplicarVista());
        aplicarVista();
        maestro.managedProperty().bind(maestro.visibleProperty());
        limites.nodo().managedProperty().bind(limites.nodo().visibleProperty());
        limites.nodo().setVisible(false);
        StackPane zona = new StackPane(maestro, limites.nodo());
        pagina.getChildren().addAll(barraVistas, zona);
        return Ui.ajustable(pagina, zona, 320);
    }

    private void cambiarPrecio(FilaDetallada f) {
        DialogoPrecioEnTienda.mostrar(a, f, sucursal.getItems().stream().filter(s -> s.id() != null).toList(), this::cargar);
    }

    /** Las vistas comparten la sucursal: lo que se elige en una se conserva al pasar a la otra. */
    private void cambiarVista(Vista antes, Vista ahora) {
        if (revirtiendo || antes == ahora) {
            return;
        }
        if (antes == Vista.LIMITES && limites.cambiosPendientes()) {
            revirtiendo = true;
            vista.setValor(Vista.LIMITES);
            revirtiendo = false;
            DialogoConfirmacion.mostrar(a.dialogos(), "¿Salir sin guardar?",
                    "Tienes mínimos y máximos sin guardar en " + limites.sucursal().nombre()
                            + ". Si sales ahora, se descartan.", "Descartar y salir", true, () -> {
                        limites.descartarCambios();
                        vista.setValor(ahora);
                    });
            return;
        }
        boolean enLimites = ahora == Vista.LIMITES;
        maestro.setVisible(!enLimites);
        limites.nodo().setVisible(enLimites);
        if (enLimites) {
            limites.mostrar(elegida());
        } else {
            aplicarVista();
            if (antes == Vista.LIMITES) {
                Sucursal viendo = limites.sucursal();
                // Quien venía viendo todas las sucursales las sigue viendo.
                boolean cambio = elegida() != null && viendo != null && !viendo.id().equals(elegida().id());
                Sucursal misma = !cambio ? null : sucursal.getItems().stream()
                        .filter(s -> viendo.id().equals(s.id())).findFirst().orElse(null);
                if (misma != null) {
                    sucursal.setValue(misma); // al cambiar, se recarga
                } else {
                    cargar();
                }
            }
        }
        if (enLimites || antes == Vista.LIMITES) {
            GuiaPantalla.entrar(claveGuia("productos-sucursal"));
        }
    }

    /** La sucursal elegida en la lista, o null si se están viendo todas. */
    private Sucursal elegida() {
        Sucursal s = sucursal.getValue();
        return s == null || s.id() == null ? null : s;
    }

    private void asignar(Sucursal s) {
        DialogoAsignar.mostrar(a, s, this::alMostrar);
    }

    private EstadoVacio vacio(Sucursal s) {
        if (sucursal.getItems().size() <= 1) {
            return new EstadoVacio("mdi2s-storefront-outline", "Todavía no hay sucursales.",
                    "Crea la primera y después eliges qué va a vender.")
                    .accion("Nueva sucursal", "mdi2p-plus", () -> a.irA().accept("sucursales#nueva"));
        }
        return new EstadoVacio("mdi2s-storefront-outline", s == TODAS ? "Ninguna sucursal tiene productos todavía."
                : s.nombre() + " todavía no tiene productos.", "Elige cuáles va a vender, con su mínimo y su máximo.")
                .accion("Agregar productos a una tienda", "mdi2p-playlist-plus", () -> asignar(elegida()));
    }

    /**
     * Muestra las columnas de la vista elegida. Primero todas, para medir lo que piden; si con el
     * detalle acoplado no caben, se quitan las secundarias (el panel las muestra).
     */
    private TableColumn<FilaDetallada, ?> vendido;

    private void aplicarVista() {
        if (aplicandoVista) {
            return;
        }
        aplicandoVista = true;
        try {
            Vista v = vista.getValor();
            if (v == Vista.LIMITES) {
                return; // esa vista tiene su propia tabla
            }
            columnasInventario.forEach(c -> c.setVisible(v == Vista.INVENTARIO));
            columnasPrecios.forEach(c -> c.setVisible(v == Vista.PRECIOS));
            columnasVentas.forEach(c -> c.setVisible(v == Vista.VENTAS));
            // Lo que más se vende, arriba; al salir, el orden de siempre.
            var orden = tabla.tabla().getSortOrder();
            if (v == Vista.VENTAS && orden.isEmpty()) {
                vendido.setSortType(TableColumn.SortType.DESCENDING);
                orden.add(vendido);
            } else if (v != Vista.VENTAS) {
                orden.remove(vendido);
            }
            if (maestro != null) {
                maestro.setAnchoCompleto(tabla.anchoNecesario());
                if (maestro.tablaReducida()) {
                    secundarias.forEach(c -> c.setVisible(false));
                }
            }
        } finally {
            aplicandoVista = false;
        }
    }

    private TableColumn<FilaDetallada, ?> secundaria(TableColumn<FilaDetallada, ?> columna) {
        secundarias.add(columna);
        return columna;
    }

    @Override
    public void alMostrar() {
        if (enLimites()) {
            limites.mostrar(null);
        }
        Cargador.ejecutar(() -> new Object[]{a.admin().sucursales().listar(), a.admin().productos().listar(),
                a.admin().sucursales().idsRutas()}, datos -> {
            @SuppressWarnings("unchecked")
            List<Sucursal> reales = (List<Sucursal>) datos[0];
            @SuppressWarnings("unchecked")
            List<ProductoCatalogo> catalogo = (List<ProductoCatalogo>) datos[1];
            @SuppressWarnings("unchecked")
            java.util.Set<String> camiones = (java.util.Set<String>) datos[2];
            rutas = camiones;
            Sucursal actual = sucursal.getValue();
            List<Sucursal> opciones = new ArrayList<>();
            opciones.add(TODAS);
            opciones.addAll(reales);
            sucursal.setItems(FXCollections.observableArrayList(opciones));
            Sucursal elegida = actual == null || actual.id() == null ? TODAS
                    : opciones.stream().filter(s -> actual.id().equals(s.id())).findFirst().orElse(TODAS);
            ProductosPagina.actualizarOpciones(categoria, TODAS_CAT, catalogo.stream().map(ProductoCatalogo::categoria).toList());
            ProductosPagina.actualizarOpciones(marca, TODAS_MARCAS, catalogo.stream().map(ProductoCatalogo::marca).toList());
            if (sucursal.getValue() == elegida) {
                cargar();
            } else {
                sucursal.setValue(elegida);
            }
        }, e -> tabla.error("No se pudieron cargar las sucursales.", AdminContexto.mensaje(e), this::alMostrar));
    }

    private void cargar() {
        Sucursal s = sucursal.getValue();
        LocalDate desde = desdeVendido.getValue();
        LocalDate hasta = hastaVendido.getValue();
        if (s == null || desde == null || hasta == null) {
            return;
        }
        if (desde.isAfter(hasta)) {
            a.avisos().advertencia("El periodo de ventas no es válido: «desde» es después de «hasta».");
            return;
        }
        if (enLimites()) {
            return; // se carga al volver a la lista
        }
        boolean todas = s == TODAS;
        columnaSucursal.setVisible(todas);
        tabla.setVacio(vacio(s));
        tabla.cargando("Cargando productos de " + (todas ? "todas las sucursales" : s.nombre()) + "…");
        List<Sucursal> elegidas = todas ? sucursal.getItems().stream().filter(x -> x.id() != null).toList() : List.of(s);
        carga.cargar(() -> Cargador.cadaUno(elegidas, real -> a.ctx().inventarioSucursal()
                .listarDetallado(a.usuario(), real, desde, hasta)).stream().flatMap(List::stream).toList(), lista -> {
            tabla.setDatos(lista);
            filtrar();
            if (maestro.estaAbierto() && tabla.seleccionado() != null) {
                mostrarDetalle(tabla.seleccionado());
            }
        }, e -> {
            if (tabla.sinDatos()) {
                tabla.error("No se pudieron cargar los productos.", AdminContexto.mensaje(e), this::cargar);
            } else {
                a.avisos().errorConAccion("No se pudieron actualizar los productos: " + AdminContexto.mensaje(e),
                        "Reintentar", this::cargar);
            }
        });
    }

    private void filtrar() {
        String t = barra.busqueda();
        Estado e = estado.getValue() == null ? Estado.TODOS : estado.getValue();
        String cat = categoria.getValue() == null ? TODAS_CAT : categoria.getValue();
        String mar = marca.getValue() == null ? TODAS_MARCAS : marca.getValue();
        String temp = temporada.getValue() == null ? TEMP_TODOS : temporada.getValue();
        tabla.setFiltro(f -> {
            ProductoCatalogo p = f.fila().producto();
            boolean deTemporada = p.temporada() != null;
            return (AlmacenPagina.coincide(p, t) || Texto.contiene(t, p.clave(), p.codigoInventario()))
                    && (e.estado == null || f.estado() == e.estado)
                    && (TODAS_CAT.equals(cat) || cat.equals(p.categoria()))
                    && (TODAS_MARCAS.equals(mar) || mar.equals(p.marca()))
                    && (TEMP_TODOS.equals(temp) || (TEMP_SI.equals(temp) == deTemporada))
                    && (!soloConExistencia.isSelected() || f.fila().existencia().signum() > 0);
        });
        long valor = tabla.visibles().stream().mapToLong(FilaDetallada::valorInventarioCentavos).sum();
        barra.exportar(tabla, "Productos por sucursal");
        barra.setResultados(cuantos() + " · " + Dinero.formatear(valor));
    }

    /**
     * «5 de 46 productos en 3 sucursales». Con varias sucursales a la vista, un mismo producto sale en un
     * renglón por cada una: se cuentan los productos, no los renglones.
     */
    private String cuantos() {
        long vistos = distintos(tabla.visibles(), f -> f.fila().producto().id());
        long todos = distintos(tabla.datos(), f -> f.fila().producto().id());
        long sucursales = distintos(tabla.visibles(), f -> f.sucursal().id());
        boolean conCamiones = tabla.visibles().stream().anyMatch(f -> rutas.contains(f.sucursal().id()));
        return (vistos == todos ? "" : Texto.numero(vistos) + " de ") + Texto.plural(todos, "producto", "productos")
                + (sucursales > 1 ? " en " + sucursales + (conCamiones ? " lugares" : " tiendas") : "");
    }

    private static long distintos(List<FilaDetallada> filas, java.util.function.Function<FilaDetallada, String> clave) {
        return filas.stream().map(clave).distinct().count();
    }

    private static String detalleProducto(ProductoCatalogo p) {
        String codigos = Formatos.codigos(p, true);
        return (p.activo() ? "" : "Deshabilitado · ") + (codigos.isBlank() ? "" : codigos + " · ")
                + Formatos.seVende(p.unidad());
    }

    /** «vienen 25 kg», o nada si no viene nada. */
    static String enCamino(com.cremerias.puntoventa.model.Unidad unidad, java.math.BigDecimal viene) {
        return viene.signum() <= 0 ? null : "vienen " + Cantidades.formatear(unidad, viene);
    }

    private static String textoEstado(EstadoInventario e) {
        return switch (e) {
            case SIN_SURTIR -> "Aún sin surtir";
            case EN_CAMINO -> "Viene en camino";
            case AGOTADO -> "Agotado";
            case EN_MINIMO -> "En mínimo";
            case POR_REABASTECER -> "Ya lo pidió";
            case OK -> "Con existencia";
        };
    }

    private static Etiqueta.Tono tonoEstado(EstadoInventario e) {
        return switch (e) {
            case SIN_SURTIR -> Etiqueta.Tono.INFO;
            case EN_CAMINO -> Etiqueta.Tono.INFO;
            case AGOTADO -> Etiqueta.Tono.PELIGRO;
            case EN_MINIMO -> Etiqueta.Tono.AVISO;
            case POR_REABASTECER -> Etiqueta.Tono.INFO;
            case OK -> Etiqueta.Tono.EXITO;
        };
    }

    /** Precio de la presentación principal (o la primera con precio); -1 si no tiene. */
    private static long precioPrincipal(FilaDetallada f) {
        List<InventarioSucursalService.Precio> precios = f.fila().precios();
        return precios.isEmpty() ? -1 : precios.getFirst().precioCentavos();
    }

    /** Lo que deja vender uno al precio principal; {@code MIN_VALUE} si falta el precio o el costo. */
    private static long ganas(FilaDetallada f) {
        if (f.fila().precios().isEmpty() || f.costoPromedioCentavos() <= 0) {
            return Long.MIN_VALUE;
        }
        InventarioSucursalService.Precio p = f.fila().precios().getFirst();
        return p.precioCentavos() - DialogoPrecioEnTienda.costo(p, f.costoPromedioCentavos());
    }

    private static String nombrePrincipal(FilaDetallada f) {
        return f.fila().precios().getFirst().presentacion().nombreClaro();
    }

    private static String otrosPrecios(FilaDetallada f) {
        List<InventarioSucursalService.Precio> precios = f.fila().precios();
        if (precios.size() <= 1) {
            return "—";
        }
        return precios.stream().skip(1).map(ProductosSucursalPagina::precio).collect(Collectors.joining(" · "));
    }

    private static String precio(InventarioSucursalService.Precio p) {
        return p.presentacion().nombreClaro() + ": " + Dinero.formatear(p.precioCentavos());
    }

    // ------------------------------------------------------------------ detalle

    private void mostrarDetalle(FilaDetallada f) {
        ProductoCatalogo p = f.fila().producto();
        detalle.setTitulo(p.nombre(), Formatos.sucursal(f.sucursal()));
        detalle.setEtiquetas(Etiqueta.de(textoEstado(f.estado()), tonoEstado(f.estado())),
                Etiqueta.simple(Formatos.seVende(p.unidad()), Etiqueta.Tono.NEUTRO));
        String[] partes = Formatos.cantidadPartida(p.unidad(), f.fila().existencia());
        VBox existencia = PanelDetalle.cifra("Existencia en la sucursal", partes[0], partes[1]);
        if (f.fila().enCamino().signum() > 0) {
            existencia.getChildren().add(Ui.texto("Y " + Cantidades.formatear(p.unidad(), f.fila().enCamino())
                    + " en camino: se podrá vender cuando la tienda lo reciba.", "campo-ayuda"));
        }
        VBox reposicion = PanelDetalle.seccion("Reposición",
                f.fila().maximo().signum() == 0
                        ? Ui.texto("No se pide solo: su máximo está en 0. Ponle mínimo y máximo para que la sucursal "
                        + "pida sola lo que le falta.", "campo-ayuda")
                        : new VBox(6, PanelDetalle.dato("Mínimo", Cantidades.formatear(p.unidad(), f.fila().minimo())),
                        PanelDetalle.dato("Máximo", Cantidades.formatear(p.unidad(), f.fila().maximo()))));
        List<Node> filasPrecio = new ArrayList<>();
        for (InventarioSucursalService.Precio pr : f.fila().precios()) {
            filasPrecio.add(PanelDetalle.filaLista(pr.presentacion().nombreClaro(), null,
                    Dinero.formatear(pr.precioCentavos()), null));
        }
        VBox precios = PanelDetalle.seccion("Precios de venta", filasPrecio.isEmpty()
                ? Ui.texto(f.fila().surtido() ? "Sin precio: ya no le queda existencia."
                : "Se le pone al surtirlo por primera vez.", "campo-ayuda") : PanelDetalle.lista(filasPrecio));
        if (!filasPrecio.isEmpty()) {
            Button cambiar = Ui.secundario("Cambiar precio…", "mdi2t-tag-outline");
            cambiar.setOnAction(e -> cambiarPrecio(f));
            precios.getChildren().add(cambiar);
        }
        VBox costos = PanelDetalle.seccion("Costo",
                PanelDetalle.dato("Costo promedio", Dinero.formatear(f.costoPromedioCentavos())),
                PanelDetalle.dato("Valor del inventario", Dinero.formatear(f.valorInventarioCentavos())));
        VBox ventas = PanelDetalle.seccion("Ventas del periodo",
                PanelDetalle.dato("Vendido", Cantidades.formatear(p.unidad(), f.cantidadVendida())),
                PanelDetalle.dato("Importe", Dinero.formatear(f.importeVendidoCentavos())),
                PanelDetalle.dato("Última venta", f.ultimaVenta() == null ? "Nunca" : Formatos.fechaHora(f.ultimaVenta())));
        Temporada t = p.temporada();
        VBox lotes = PanelDetalle.seccion("Lo que hay en la sucursal", Ui.texto("Cargando…", "texto-secundario"));
        VBox movimientos = PanelDetalle.seccion("Últimos movimientos", Ui.texto("Cargando movimientos…", "texto-secundario"));
        List<Node> secciones = new ArrayList<>(List.of(existencia, reposicion, precios, costos, ventas, lotes, movimientos));
        if (t != null) {
            secciones.add(2, PanelDetalle.seccion("Temporada", PanelDetalle.dato("Fechas",
                    Formatos.FECHA.format(t.desde()) + " – " + Formatos.FECHA.format(t.fin())
                            + (t.repite() ? " (se repite " + t.describirRepeticion() + ")" : ""))));
        }
        if (f.fila().suspendido()) {
            secciones.add(0, Ui.texto(f.sucursal().nombre() + " ya no lo vende. Regresa al almacén lo que le queda o mándalo a "
                    + "otra tienda. Para que lo vuelva a vender, márcala en «Mínimo y máximo…».", "campo-ayuda"));
        } else if (!f.fila().surtido()) {
            secciones.add(1, Ui.texto("Ya está asignado a " + f.sucursal().nombre() + ", pero todavía no le ha llegado: "
                    + "la caja lo podrá vender cuando lo surtas.", "campo-ayuda"));
        }
        detalle.setContenido(secciones.toArray(Node[]::new));
        Button surtir = Ui.principal("Surtir…", "mdi2t-truck-delivery-outline");
        surtir.setOnAction(e -> DialogoSurtido.deProducto(a, f.sucursal(), p, f.fila().maximo().signum() == 0
                ? BigDecimal.ZERO : f.fila().maximo().subtract(f.fila().conLoQueViene()), this::cargar));
        surtir.setDisable(!f.sucursal().activo() || f.fila().suspendido());
        Button ajustarLimites = Ui.secundario("Mínimo y máximo…", "mdi2t-tune-vertical");
        ajustarLimites.setOnAction(e -> DialogoDondeSeVende.mostrar(a, p, this::cargar));
        detalle.setAcciones(surtir, ajustarLimites);
        cargaDetalle.cargar(() -> new DatosDetalle(a.ctx().inventarioSucursal().lotesDe(a.usuario(), p.id(), f.sucursal().id()),
                        a.ctx().inventarioSucursal().movimientos(a.usuario(), p.id(), f.sucursal().id(), 8)),
                d -> {
                    List<Node> filas = new ArrayList<>();
                    for (LoteRepository.Lote l : d.lotes()) {
                        if (l.existencia().signum() <= 0) {
                            continue;
                        }
                        filas.add(PanelDetalle.filaLista(Formatos.origenLote(l.origen(), l.folio()) + " · " + Formatos.fechaCorta(l.fechaIngreso()),
                                "Costo " + Dinero.formatear(l.costoUnitarioCentavos()) + Formatos.porUnidad(p.unidad()),
                                Cantidades.formatear(p.unidad(), l.existencia()), null));
                    }
                    lotes.getChildren().set(1, filas.isEmpty()
                            ? Ui.texto("No le queda nada.", "texto-secundario") : PanelDetalle.lista(filas));
                    List<Node> movs = new ArrayList<>();
                    for (InventarioSucursalService.Movimiento m : d.movimientos()) {
                        String signo = m.cantidad().signum() < 0 ? "−" : "+";
                        movs.add(PanelDetalle.filaLista(Formatos.movimiento(m.tipo()), Formatos.cuando(m.fecha()),
                                signo + Cantidades.formatear(p.unidad(), m.cantidad().abs()), null));
                    }
                    movimientos.getChildren().set(1, movs.isEmpty()
                            ? Ui.texto("Sin movimientos registrados.", "texto-secundario") : PanelDetalle.lista(movs));
                },
                e -> {
                    lotes.getChildren().set(1, Ui.texto("No se pudo cargar lo que hay.", "texto-error"));
                    movimientos.getChildren().set(1, Ui.texto("No se pudieron cargar los movimientos.", "texto-error"));
                });
    }
}
