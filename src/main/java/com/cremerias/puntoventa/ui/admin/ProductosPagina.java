package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Disponibilidad;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Temporada;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.LimitesService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Masa;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Catálogo de todo el negocio: alta, edición, dónde se vende cada producto, habilitación y borrado. */
public class ProductosPagina extends Pagina {

    private record Datos(List<ProductoCatalogo> productos, Set<String> sinSucursal) {
    }

    private enum Estado {
        TODOS("Todos los estados"), ACTIVOS("Activos"), DESHABILITADOS("Deshabilitados");

        final String texto;

        Estado(String texto) {
            this.texto = texto;
        }
    }

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("d MMM yyyy", Formatos.ES);
    private static final String TODOS_TIPOS = "Todos los tipos";
    private static final String TODAS_CATEGORIAS = "Todas";
    private static final String TODAS_MARCAS = "Todas";

    private final Cargador carga = new Cargador();
    private final Cargador cargaDonde = new Cargador();
    /** Los que todavía no vende ninguna sucursal. */
    private Set<String> sinSucursal = Set.of();
    private TablaDatos<ProductoCatalogo> tabla;
    private EstadoVacio sinResultados;
    private BarraHerramientas barra;
    private ComboBox<Estado> estado;
    private MarcarVarios marcar;
    /** El estado se elige con pestañas que dicen cuántos hay; el combo queda solo como valor interno. */
    private final com.cremerias.puntoventa.ui.componentes.Pestanas pestanasEstado =
            new com.cremerias.puntoventa.ui.componentes.Pestanas();
    private javafx.scene.control.ToggleButton pestanaTodos;
    private javafx.scene.control.ToggleButton pestanaActivos;
    private javafx.scene.control.ToggleButton pestanaDeshabilitados;
    private ComboBox<String> tipo;
    private ComboBox<String> categoria;
    private ComboBox<String> marca;
    private CheckBox soloMerma;
    private CheckBox sinGramaje;
    private CheckBox conAviso;
    private CheckBox soloSinSucursal;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;

    public ProductosPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Productos";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        Button nuevo = Ui.principal("Nuevo producto", "mdi2p-plus");
        nuevo.setOnAction(e -> DialogoProducto.mostrar(a, null, this::cargar));
        Button subir = Ui.boton("Subir desde Excel", "mdi2m-microsoft-excel");
        subir.setOnAction(e -> DialogoSubirProductos.abrir(a, this::cargar));
        VBox pagina = Ui.pagina("Productos",
                "Cada producto se da de alta una sola vez; aquí mismo dices en qué sucursales se vende.",
                subir, nuevo);

        barra = new BarraHerramientas();
        barra.buscador("Buscar por nombre o código");
        estado = new ComboBox<>(FXCollections.observableArrayList(Estado.values()));
        estado.setValue(Estado.TODOS);
        pestanaTodos = pestanasEstado.agregar("Todos");
        pestanaActivos = pestanasEstado.agregar("Activos");
        pestanaDeshabilitados = pestanasEstado.agregar("Deshabilitados");
        pestanasEstado.seleccionProperty().addListener((o, x, y) -> {
            estado.setValue(y == pestanaActivos ? Estado.ACTIVOS : y == pestanaDeshabilitados ? Estado.DESHABILITADOS
                    : Estado.TODOS);
            filtrar();
        });
        List<String> tipos = new ArrayList<>(List.of(TODOS_TIPOS));
        tipos.add(Disponibilidad.REGULAR.nombre());
        tipos.add(Disponibilidad.TEMPORADA.nombre());
        tipo = barra.filtro("Tipo", new ComboBox<>(FXCollections.observableArrayList(tipos)), TODOS_TIPOS, t -> t);
        tipo.setValue(TODOS_TIPOS);
        categoria = barra.filtroAdicional("Categoría", new ComboBox<>(FXCollections.observableArrayList(TODAS_CATEGORIAS)),
                TODAS_CATEGORIAS, c -> c);
        categoria.setValue(TODAS_CATEGORIAS);
        com.cremerias.puntoventa.ui.componentes.IconoCategoria.enLista(categoria, TODAS_CATEGORIAS);
        marca = barra.filtroAdicional("Marca", new ComboBox<>(FXCollections.observableArrayList(TODAS_MARCAS)),
                TODAS_MARCAS, m -> m);
        marca.setValue(TODAS_MARCAS);
        soloMerma = casilla("Sujetos a merma");
        sinGramaje = casilla("Sin peso");
        conAviso = casilla("Con aviso propio sin venta");
        soloSinSucursal = casilla("Que no vende ninguna sucursal");
        for (CheckBox c : List.of(soloSinSucursal, soloMerma, sinGramaje, conAviso)) {
            barra.filtroAdicional("", c, c::isSelected, c::getText, () -> c.setSelected(false), c.selectedProperty());
        }
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        tabla.setClave(ProductoCatalogo::id);
        tabla.producto("Producto", ProductoCatalogo::nombre, ProductosPagina::marcaCategoria, ProductoCatalogo::categoria).flexible(200);
        tabla.dosLineas("Código", p -> codigos(p).isEmpty() ? "—" : codigos(p).getFirst(),
                p -> codigos(p).size() < 2 ? null : "Clave " + codigos(p).get(1))
                .ancho(140).minimo(140).ayuda("El código de barras; debajo, la clave corta si tiene.");
        tabla.dosLineas("Se vende", p -> Formatos.seVende(p.unidad()), ProductosPagina::gramaje).ancho(140);
        tabla.nodo("Presentaciones", ProductosPagina::presentaciones).ancho(210)
                .exportar(p -> String.join(" / ", p.presentaciones().stream().filter(Presentacion::activo)
                        .map(pr -> pr.codigoBarras() == null || pr.codigoBarras().isBlank() ? pr.nombre()
                                : pr.nombre() + " (" + pr.codigoBarras() + ")").toList()));
        var columnaEstado = tabla.nodo("Estado", this::estado).ancho(196)
                .exportar(p -> (p.activo() ? "Activo" : "Deshabilitado") + (p.disponibilidad() == Disponibilidad.REGULAR ? ""
                        : p.disponibilidad() == Disponibilidad.TEMPORADA ? " · Temporada" : " · Edición especial")
                        + (sinSucursal.contains(p.id()) ? " · Sin sucursal" : ""));
        var columnaAcciones = tabla.acciones(
                Accion.<ProductoCatalogo>boton("mdi2p-pencil-outline", "Editar", p -> DialogoProducto.mostrar(a, p, this::cargar)),
                Accion.<ProductoCatalogo>menu("mdi2s-storefront-outline", p -> "¿Dónde se vende?…",
                        p -> DialogoDondeSeVende.mostrar(a, p, this::cargar)),
                Accion.<ProductoCatalogo>menu("mdi2h-history", p -> "Su historia (entradas y salidas)",
                        p -> DialogoHistoriaProducto.mostrar(a, p)),
                Accion.<ProductoCatalogo>menu("mdi2t-tag-text-outline", p -> "Imprimir etiqueta de precio",
                        p -> DialogoEtiquetas.abrir(a, List.of(p))),
                Accion.<ProductoCatalogo>menu("mdi2c-content-copy", p -> "Duplicar (otro sabor o tamaño)",
                        p -> DialogoProducto.duplicar(a, p, this::cargar)),
                Accion.<ProductoCatalogo>menu("mdi2e-eye-off-outline",
                                p -> p.activo() ? "Deshabilitar (deja de venderse)" : "Habilitar", this::cambiarActivo),
                Accion.<ProductoCatalogo>menu("mdi2t-trash-can-outline", p -> "Eliminar…", this::eliminar).peligrosa());
        tabla.setVacio(new EstadoVacio("mdi2p-package-variant-closed", "Aún no hay productos en el catálogo.",
                "Crea el primero con «Nuevo producto».")
                .accion("Nuevo producto", "mdi2p-plus", () -> DialogoProducto.mostrar(a, null, this::cargar)));
        // Al buscar un código de barras que nadie tiene (mercancía nueva) se ofrece darla de alta con él.
        sinResultados = EstadoVacio.sinResultados("No encontramos productos con estos filtros.", barra::limpiar)
                .accion("Nuevo producto", "mdi2p-plus", () -> {
                    String t = barra.busqueda();
                    if (esCodigoDeBarras(t)) {
                        DialogoProducto.nuevoConCodigo(a, t, this::cargar);
                    } else {
                        DialogoProducto.mostrar(a, null, this::cargar);
                    }
                });
        tabla.setSinResultados(sinResultados);
        marcar = new MarcarVarios(a, tabla, this::cargar);
        barra.agregarDerecha(marcar.boton());
        tabla.marcar("atenuada", p -> !p.activo());
        tabla.setAlActivar(p -> {
            mostrarDetalle(p);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, p) -> {
            if (p != null && maestro.estaAbierto()) {
                mostrarDetalle(p);
            }
        });

        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 680);
        maestro.setAlCerrar(() -> tabla.tabla().requestFocus());
        maestro.setAnchoCompleto(tabla.anchoNecesario());
        maestro.tablaReducidaProperty().addListener((o, x, reducida) -> {
            columnaEstado.columna().setVisible(!reducida);
            columnaAcciones.columna().setVisible(!reducida);
        });
        pagina.getChildren().addAll(pestanasEstado, marcar.barra(), maestro);
        return Ui.ajustable(pagina, maestro, 340);
    }

    private static CheckBox casilla(String texto) {
        CheckBox c = new CheckBox(texto);
        c.setMinWidth(CheckBox.USE_PREF_SIZE);
        return c;
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    /** El que se pidió desde «Ir a…»: se elige en cuanto cargue la lista. */
    private String porVer;

    @Override
    public void abrir(String seccion) {
        if (seccion.startsWith("ver:")) {
            porVer = seccion.substring("ver:".length());
            barra.limpiar();
            pestanaTodos.setSelected(true);
            cargar();
            return;
        }
        if ("nuevo".equals(seccion)) {
            DialogoProducto.mostrar(a, null, this::cargar);
        }
    }

    private void cargar() {
        tabla.cargando("Cargando productos…");
        carga.cargar(() -> new Datos(a.admin().productos().listar(), a.admin().limites().sinSucursal()), datos -> {
            List<ProductoCatalogo> lista = datos.productos();
            sinSucursal = datos.sinSucursal();
            actualizarOpciones(categoria, TODAS_CATEGORIAS, lista.stream().map(ProductoCatalogo::categoria).toList());
            actualizarOpciones(marca, TODAS_MARCAS, lista.stream().map(ProductoCatalogo::marca).toList());
            tabla.setDatos(lista);
            long activos = lista.stream().filter(ProductoCatalogo::activo).count();
            com.cremerias.puntoventa.ui.componentes.Pestanas.setContador(pestanaTodos, lista.size(), false);
            com.cremerias.puntoventa.ui.componentes.Pestanas.setContador(pestanaActivos, (int) activos, false);
            com.cremerias.puntoventa.ui.componentes.Pestanas.setContador(pestanaDeshabilitados,
                    (int) (lista.size() - activos), false);
            filtrar();
            if (porVer != null) {
                if (tabla.seleccionar(porVer)) {
                    maestro.abrir();
                }
                porVer = null;
            }
            if (maestro.estaAbierto()) {
                if (tabla.seleccionado() != null) {
                    mostrarDetalle(tabla.seleccionado());
                } else {
                    maestro.cerrar();
                }
            }
        }, e -> {
            if (tabla.sinDatos()) {
                tabla.error("No se pudo cargar el catálogo.", AdminContexto.mensaje(e), this::cargar);
            } else {
                a.avisos().errorConAccion("No se pudo actualizar el catálogo: " + AdminContexto.mensaje(e),
                        "Reintentar", this::cargar);
            }
        });
    }

    static void actualizarOpciones(ComboBox<String> combo, String todas, List<String> valores) {
        List<String> opciones = new ArrayList<>();
        opciones.add(todas);
        valores.stream().filter(v -> v != null && !v.isBlank()).distinct().sorted(Texto.ORDEN).forEach(opciones::add);
        if (!opciones.equals(combo.getItems())) {
            String actual = combo.getValue();
            combo.setItems(FXCollections.observableArrayList(opciones));
            combo.setValue(opciones.contains(actual) ? actual : todas);
        }
    }

    private void filtrar() {
        String t = barra.busqueda();
        Estado e = estado.getValue() == null ? Estado.TODOS : estado.getValue();
        String ti = tipo.getValue() == null ? TODOS_TIPOS : tipo.getValue();
        String cat = categoria.getValue() == null ? TODAS_CATEGORIAS : categoria.getValue();
        String mar = marca.getValue() == null ? TODAS_MARCAS : marca.getValue();
        tabla.setFiltro(p -> AlmacenPagina.coincide(p, t)
                && switch (e) {
                    case TODOS -> true;
                    case ACTIVOS -> p.activo();
                    case DESHABILITADOS -> !p.activo();
                }
                && (TODOS_TIPOS.equals(ti) || p.disponibilidad().nombre().equals(ti))
                && (TODAS_CATEGORIAS.equals(cat) || cat.equals(p.categoria()))
                && (TODAS_MARCAS.equals(mar) || mar.equals(p.marca()))
                && (!soloMerma.isSelected() || p.sujetoMerma())
                && (!sinGramaje.isSelected() || p.gramajeGramos() == null)
                && (!conAviso.isSelected() || p.avisoSinVenta() != null)
                && (!soloSinSucursal.isSelected() || sinSucursal.contains(p.id())));
        if (sinResultados != null) {
            if (esCodigoDeBarras(t)) {
                sinResultados.setTextos("Ningún producto tiene el código " + t.strip() + ".",
                        "Si es mercancía nueva, dala de alta: el código ya va capturado.");
            } else {
                sinResultados.setTextos("No encontramos productos con estos filtros.",
                        "Prueba con otra búsqueda o quita algún filtro.");
            }
        }
        long activos = tabla.datos().stream().filter(ProductoCatalogo::activo).count();
        if (marcar != null) {
            marcar.alRecargar();
        }
        barra.exportar(tabla, "Productos");
        barra.setResultados(tabla.mostrados() == tabla.total()
                ? Texto.plural(tabla.total(), "producto", "productos") + " · " + activos + (activos == 1 ? " activo" : " activos")
                + (sinSucursal.isEmpty() ? "" : " · " + sinSucursal.size() + " sin sucursal")
                : Texto.numero(tabla.mostrados()) + " de " + Texto.plural(tabla.total(), "producto", "productos"));
    }

    /** Lo escaneado con el lector: solo dígitos y de 6 o más (las claves y PLU son más cortas). */
    static boolean esCodigoDeBarras(String t) {
        return t != null && t.strip().matches("\\d{6,}");
    }

    private static String marcaCategoria(ProductoCatalogo p) {
        String marca = p.marca() == null || p.marca().isBlank() ? null : p.marca();
        String categoria = p.categoria() == null || p.categoria().isBlank() ? "Sin categoría" : p.categoria();
        return marca == null ? categoria : marca + " · " + categoria;
    }

    /** Lo que pesa cada unidad; en productos por kilo es por cada kilo. */
    private static String gramaje(ProductoCatalogo p) {
        if (p.gramajeGramos() == null) {
            return "Sin peso";
        }
        String porUnidad = p.unidad() == Unidad.KG ? " por kg" : "";
        return Masa.formatear(p.gramajeGramos()) + porUnidad;
    }

    /** Activo o deshabilitado; si es de temporada o edición especial, y si aún no se vende en ninguna sucursal. */
    private Node estado(ProductoCatalogo p) {
        FlowPane f = new FlowPane(4, 4);
        f.setAlignment(Pos.CENTER_LEFT);
        f.getChildren().add(p.activo() ? Etiqueta.de("Activo", Etiqueta.Tono.EXITO)
                : p.porEmpezar(LocalDate.now()) ? Etiqueta.de("Empieza el " + FECHA.format(p.temporada().desde()), Etiqueta.Tono.INFO)
                : Etiqueta.de("Deshabilitado", Etiqueta.Tono.NEUTRO));
        if (p.disponibilidad() != Disponibilidad.REGULAR) {
            Label tipo = Etiqueta.simple(p.disponibilidad() == Disponibilidad.TEMPORADA ? "Temporada" : "Edición especial",
                    p.disponibilidad() == Disponibilidad.TEMPORADA ? Etiqueta.Tono.INFO : Etiqueta.Tono.ACENTO);
            if (p.temporada() != null) {
                Temporada t = p.temporada();
                tipo.setTooltip(new Tooltip(FECHA.format(t.desde()) + " – " + FECHA.format(t.fin())
                        + (t.repite() ? " · se repite " + t.describirRepeticion() : "")));
            }
            f.getChildren().add(tipo);
        }
        if (sinSucursal.contains(p.id())) {
            Label falta = Etiqueta.simple("Sin sucursal", Etiqueta.Tono.AVISO);
            falta.setTooltip(new Tooltip("Todavía no lo vende ninguna sucursal: usa «¿Dónde se vende?» en el menú ⋯"));
            f.getChildren().add(falta);
        }
        return f;
    }

    private static Node presentaciones(ProductoCatalogo p) {
        FlowPane f = new FlowPane(4, 4);
        f.setAlignment(Pos.CENTER_LEFT);
        f.setPrefWrapLength(220);
        int mostradas = 0;
        for (Presentacion pr : p.presentaciones()) {
            if (mostradas == 3) {
                Label mas = Etiqueta.simple("+" + (p.presentaciones().size() - 3), Etiqueta.Tono.NEUTRO);
                mas.setTooltip(new Tooltip(String.join("\n", p.presentaciones().stream().map(Presentacion::nombre).toList())));
                f.getChildren().add(mas);
                break;
            }
            f.getChildren().add(pr.activo() ? Etiqueta.simple(pr.nombre(), Etiqueta.Tono.NEUTRO) : Etiqueta.tachada(pr.nombre()));
            mostradas++;
        }
        return f;
    }

    // ------------------------------------------------------------------ detalle

    private void mostrarDetalle(ProductoCatalogo p) {
        detalle.setTitulo(p.nombre(), marcaCategoria(p));
        List<Node> etiquetas = new ArrayList<>();
        etiquetas.add(p.activo() ? Etiqueta.de("Activo", Etiqueta.Tono.EXITO)
                : p.porEmpezar(LocalDate.now()) ? Etiqueta.de("Empieza el " + FECHA.format(p.temporada().desde()), Etiqueta.Tono.INFO)
                : Etiqueta.de("Deshabilitado", Etiqueta.Tono.NEUTRO));
        if (p.disponibilidad() != Disponibilidad.REGULAR) {
            etiquetas.add(Etiqueta.simple(p.disponibilidad().nombre(),
                    p.disponibilidad() == Disponibilidad.TEMPORADA ? Etiqueta.Tono.INFO : Etiqueta.Tono.ACENTO));
        }
        detalle.setEtiquetas(etiquetas.toArray(Node[]::new));

        VBox donde = PanelDetalle.seccion("Dónde se vende", Ui.texto("Cargando…", "texto-secundario"));
        cargaDonde.cargar(() -> a.admin().limites().enSucursales(p.id()),
                lista -> donde.getChildren().set(1, dondeSeVende(p, lista)),
                e -> donde.getChildren().set(1, Ui.texto("No se pudo cargar: " + AdminContexto.mensaje(e), "texto-error")));

        VBox venta = PanelDetalle.seccion("Venta",
                PanelDetalle.dato("Se vende", Formatos.seVende(p.unidad())),
                PanelDetalle.dato("Clave corta", p.clave()),
                PanelDetalle.dato("Código de inventario", p.codigoInventario()));

        List<Node> gramaje = new ArrayList<>();
        if (p.gramajeGramos() == null) {
            gramaje.add(Ui.texto("Falta cuánto pesa: escríbelo al editar el producto (lo usan las comisiones por kilos).",
                    "campo-ayuda"));
        } else {
            String porUnidad = p.unidad() == Unidad.KG ? " por kg" : " por pieza";
            gramaje.add(PanelDetalle.dato("Cuánto pesa", Masa.formatear(p.gramajeGramos()) + porUnidad));
        }
        VBox seccionGramaje = PanelDetalle.seccion("Peso", gramaje.toArray(Node[]::new));

        List<Node> filas = new ArrayList<>();
        for (Presentacion pr : p.presentaciones()) {
            String contenido = pr.granel() ? "A granel, por kilo" : "Contiene " + Cantidades.formatear(p.unidad(), pr.factor());
            String codigo = pr.codigoBarras() == null || pr.codigoBarras().isBlank() ? "Sin código de barras" : pr.codigoBarras();
            if (pr.conMerma() && p.gramajeGramos() != null) {
                // De un kilo o de la pieza salen los gramos: a granel el factor es 1.
                BigDecimal trae = (p.unidad() == Unidad.KG ? new BigDecimal("1000") : p.gramajeGramos()).multiply(pr.factor());
                contenido += " · se pierden " + com.cremerias.puntoventa.util.MermaGramos.aGramos(pr.mermaPct(), trae)
                        .toPlainString() + " g";
            }
            Node marca = !pr.activo() ? Etiqueta.simple("Inactiva", Etiqueta.Tono.NEUTRO)
                    : pr.principal() ? Etiqueta.simple("Principal", Etiqueta.Tono.ACENTO) : null;
            filas.add(PanelDetalle.filaLista(pr.nombre(), contenido + " · " + codigo, null, marca));
        }
        VBox seccionPresentaciones = PanelDetalle.seccion("Presentaciones", filas.isEmpty()
                ? Ui.texto("Sin presentaciones.", "texto-secundario") : PanelDetalle.lista(filas));

        List<Node> reglas = new ArrayList<>();
        if (p.disponibilidad() == Disponibilidad.TEMPORADA && p.temporada() != null) {
            Temporada t = p.temporada();
            reglas.add(PanelDetalle.dato("Temporada", FECHA.format(t.desde()) + " – " + FECHA.format(t.fin())));
            reglas.add(PanelDetalle.dato("Se repite", t.repite() ? t.describirRepeticion() : "No"));
            if (t.vencida(LocalDate.now())) {
                reglas.add(Ui.texto("La temporada ya terminó: al habilitarlo se piden las fechas nuevas.", "campo-ayuda"));
            }
        }
        reglas.add(PanelDetalle.dato("Aviso si no se vende", p.avisoSinVenta() == null
                ? "El de la sucursal" : p.avisoSinVenta().describir()));
        if (p.avisoSinVenta() != null) {
            reglas.add(PanelDetalle.dato("Se avisa a", p.avisoSinVenta().destinatarios()));
        }
        VBox seccionReglas = PanelDetalle.seccion("Disponibilidad y avisos", reglas.toArray(Node[]::new));

        detalle.setContenido(donde, venta, seccionPresentaciones, seccionGramaje, seccionReglas);

        Button editar = Ui.principal("Editar", "mdi2p-pencil-outline");
        editar.setOnAction(e -> DialogoProducto.mostrar(a, p, this::cargar));
        Button historia = Ui.secundario("Su historia", "mdi2h-history");
        historia.setOnAction(e -> DialogoHistoriaProducto.mostrar(a, p));
        List<Node> acciones = new ArrayList<>(List.of(editar, historia));
        Button activar = Ui.secundario(p.activo() ? "Deshabilitar" : "Habilitar",
                p.activo() ? "mdi2e-eye-off-outline" : "mdi2e-eye-outline");
        activar.setOnAction(e -> cambiarActivo(p));
        acciones.add(activar);
        detalle.setAcciones(acciones.toArray(Node[]::new));
    }

    /** Las sucursales que lo venden, con lo que tienen y su mínimo y máximo, y el botón para cambiarlo. */
    private Node dondeSeVende(ProductoCatalogo p, List<LimitesService.EnSucursal> lista) {
        List<LimitesService.EnSucursal> venden = lista.stream().filter(LimitesService.EnSucursal::loVende).toList();
        List<String> faltan = lista.stream().filter(x -> !x.asignado()).map(x -> x.sucursal().nombre()).toList();
        List<String> dejaron = lista.stream().filter(LimitesService.EnSucursal::suspendido).map(x -> x.sucursal().nombre()
                + (x.existencia().signum() > 0 ? " (le quedan " + Cantidades.formatear(p.unidad(), x.existencia()) + ")" : ""))
                .toList();
        VBox v = new VBox(10);
        if (venden.isEmpty()) {
            v.getChildren().add(Ui.texto(lista.isEmpty() ? "Todavía no hay sucursales."
                    : "Todavía en ninguna sucursal: di cuáles lo venden para que lo puedan pedir.", "campo-ayuda"));
        } else {
            v.getChildren().add(PanelDetalle.lista(venden.stream().map(x -> PanelDetalle.filaLista(x.sucursal().nombre(),
                    x.maximo().signum() == 0 ? "Sin mínimo ni máximo: no se pide solo"
                            : "Mínimo " + Cantidades.formatear(p.unidad(), x.minimo()) + " · máximo "
                            + Cantidades.formatear(p.unidad(), x.maximo()),
                    Cantidades.formatear(p.unidad(), x.existencia()), null)).toList()));
            if (!faltan.isEmpty()) {
                v.getChildren().add(Ui.texto("No lo venden: " + String.join(", ", faltan) + ".", "campo-ayuda"));
            }
        }
        if (!dejaron.isEmpty()) {
            v.getChildren().add(Ui.texto("Ya no lo venden: " + String.join(", ", dejaron) + ".", "campo-ayuda"));
        }
        if (!lista.isEmpty()) {
            Button cambiar = Ui.boton(venden.isEmpty() ? "Elegir sucursales" : "Cambiar sucursales, mínimos y máximos",
                    "mdi2s-storefront-outline", "small");
            cambiar.setOnAction(e -> DialogoDondeSeVende.mostrar(a, p, this::cargar));
            v.getChildren().add(cambiar);
        }
        return v;
    }

    // ------------------------------------------------------------------ acciones

    private void cambiarActivo(ProductoCatalogo p) {
        if (!p.activo() && p.disponibilidad() == Disponibilidad.TEMPORADA && p.temporada() != null
                && p.temporada().vencida(LocalDate.now())) {
            DialogoTemporada.mostrarRenovar(a, p, this::cargar);
            return;
        }
        DialogoConfirmacion.mostrar(a.dialogos(), (p.activo() ? "¿Deshabilitar " : "¿Habilitar ") + p.nombre() + "?",
                p.activo() ? "Dejará de venderse en las cajas y no se podrá surtir. Lo que quede en las tiendas se sigue viendo y se "
                        + "puede regresar al almacén. Lo puedes habilitar después."
                        : "Volverá a venderse en las sucursales que tengan existencia.",
                p.activo() ? "Deshabilitar" : "Habilitar", p.activo(),
                () -> a.enFondo(p.activo() ? "Producto deshabilitado: " + p.nombre() : "Producto habilitado: " + p.nombre(),
                        () -> a.admin().productos().cambiarActivo(p, !p.activo(), a.usuario()), this::cargar));
    }

    /** Uno que ya se compró o vendió no se elimina: se ofrece deshabilitarlo, que conserva su historia. */
    private void eliminar(ProductoCatalogo p) {
        Cargador.ejecutar(() -> a.admin().productos().yaSeUso(p.id()), usado -> {
            if (!usado) {
                confirmarEliminar(p);
            } else if (p.activo()) {
                DialogoConfirmacion.mostrar(a.dialogos(), "Mejor deshabilítalo",
                        p.nombre() + " ya tuvo compras o ventas, así que no se elimina: se deshabilita. Deja de venderse y "
                                + "de surtirse, conserva su historia y lo puedes habilitar cuando quieras.",
                        "Deshabilitar", true, () -> a.enFondo("Producto deshabilitado: " + p.nombre(),
                                () -> a.admin().productos().cambiarActivo(p, false, a.usuario()), this::cargar));
            } else {
                DialogoConfirmacion.aviso(a.dialogos(), "Ya está deshabilitado",
                        p.nombre() + " ya tuvo compras o ventas: se queda así para conservar su historia. No se vende ni se surte.",
                        false);
            }
        }, e -> a.avisos().error(AdminContexto.mensaje(e)));
    }

    private void confirmarEliminar(ProductoCatalogo p) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Eliminar «" + p.nombre() + "»?",
                "Nunca se ha comprado ni vendido. Se quitará del catálogo.",
                "Eliminar producto", true,
                () -> a.enFondo("Producto eliminado: " + p.nombre(),
                        () -> a.admin().productos().eliminar(p, a.usuario()), () -> {
                            maestro.cerrar();
                            cargar();
                        }));
    }

    /** El código de barras y la clave, sin los que falten. */
    private static List<String> codigos(ProductoCatalogo p) {
        Presentacion pr = p.principal();
        List<String> codigos = new ArrayList<>();
        if (pr != null && pr.codigoBarras() != null && !pr.codigoBarras().isBlank()) {
            codigos.add(pr.codigoBarras());
        }
        if (p.clave() != null && !p.clave().isBlank()) {
            codigos.add(p.clave());
        }
        return codigos;
    }
}
