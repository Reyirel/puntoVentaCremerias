package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.LoteRepository;
import com.cremerias.puntoventa.service.AjusteService;
import com.cremerias.puntoventa.service.InventarioSucursalService;
import com.cremerias.puntoventa.service.admin.AlmacenService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * Inventario del almacén central por lotes. Pantalla de referencia del sistema de diseño:
 * resumen compacto, tabla con búsqueda y filtros, y detalle del producto elegido con sus
 * presentaciones, lotes y últimos movimientos. Lleva a la compra (única entrada) y al ajuste (merma).
 */
public class AlmacenPagina extends Pagina {

    /** Filtro de estado de la tabla. */
    private enum Estado {
        TODOS("Todos"), CON_EXISTENCIA("Con existencia"), AGOTADOS("Agotados");

        final String texto;

        Estado(String texto) {
            this.texto = texto;
        }
    }

    /** Lo que se señala en la columna de estado (solo excepciones; lo normal va sin etiqueta). */
    private enum Situacion {
        AGOTADO("Agotado", Etiqueta.Tono.PELIGRO), DESHABILITADO("Deshabilitado", Etiqueta.Tono.NEUTRO),
        POR_EMPEZAR("Por empezar", Etiqueta.Tono.INFO), NORMAL("Con existencia", Etiqueta.Tono.NEUTRO);

        final String texto;
        final Etiqueta.Tono tono;

        Situacion(String texto, Etiqueta.Tono tono) {
            this.texto = texto;
            this.tono = tono;
        }
    }

    /** Lotes y movimientos del producto en el detalle (se cargan aparte). */
    private record DatosDetalle(List<LoteRepository.Lote> lotes, List<InventarioSucursalService.Movimiento> movimientos) {
    }

    private static final String TODAS = "Todas las categorías";
    private static final int LOTES_EN_DETALLE = 4;

    private final Cargador carga = new Cargador();
    private final Cargador cargaDetalle = new Cargador();
    private TablaDatos<AlmacenService.Existencia> tabla;
    private BarraHerramientas barra;
    private ComboBox<Estado> estado;
    private ComboBox<String> categoria;
    private String valorAlmacen = "";
    /** Pestañas con su número, como en SIBIM: un clic y sin abrir un desplegable. */
    private final com.cremerias.puntoventa.ui.componentes.Pestanas pestanas = new com.cremerias.puntoventa.ui.componentes.Pestanas();
    private javafx.scene.control.ToggleButton pestanaTodos;
    private javafx.scene.control.ToggleButton pestanaCon;
    private javafx.scene.control.ToggleButton pestanaAgotados;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;

    public AlmacenPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Inventario del almacén";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        Button registrar = Ui.principal("Nueva compra", "mdi2c-cart-arrow-down");
        registrar.setOnAction(e -> DialogoCompra.abrir(a, this::cargar));
        Button inicial = Ui.boton("Lo que ya tenía", "mdi2p-package-down");
        inicial.setTooltip(new javafx.scene.control.Tooltip("Cargar la mercancía que había antes de usar el sistema"));
        inicial.setOnAction(e -> DialogoInventarioInicial.mostrar(a, this::cargar));
        VBox pagina = Ui.pagina("Inventario del almacén",
                "Lo que hay en el almacén y lo que costó. Al surtir sale primero lo más antiguo.", inicial, registrar);

        pestanaTodos = pestanas.agregar("Todos");
        pestanaCon = pestanas.agregar("Con existencia");
        pestanaAgotados = pestanas.agregar("Agotados");

        barra = new BarraHerramientas();
        barra.buscador("Buscar producto o clave");
        estado = new ComboBox<>(FXCollections.observableArrayList(Estado.values()));
        estado.setValue(Estado.TODOS);
        pestanas.seleccionProperty().addListener((o, x, y) -> {
            estado.setValue(y == pestanaCon ? Estado.CON_EXISTENCIA : y == pestanaAgotados ? Estado.AGOTADOS : Estado.TODOS);
            filtrar();
        });
        categoria = barra.filtro("Categoría", new ComboBox<>(FXCollections.observableArrayList(TODAS)), TODAS, c -> c);
        categoria.setValue(TODAS);
        com.cremerias.puntoventa.ui.componentes.IconoCategoria.enLista(categoria, TODAS);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(e -> e.producto().id());
        tabla.producto("Producto", e -> e.producto().nombre(), e -> Formatos.codigos(e.producto(), true), e -> e.producto().categoria()).flexible(220);
        tabla.cantidad("Existencia", AlmacenService.Existencia::existencia, e -> e.producto().unidad()).ancho(120);
        tabla.numero("Entradas", AlmacenService.Existencia::lotesConExistencia, String::valueOf).ancho(86)
                .ayuda("Cuántas compras de este producto todavía tienen mercancía (sale primero la más antigua)").oculta();
        tabla.formato("Costo actual", AlmacenService.Existencia::costoActualCentavos,
                        (e, v) -> e.lotesConExistencia() == 0 ? "—" : Dinero.formatear(v) + Formatos.porUnidad(e.producto().unidad()))
                .numero().ancho(136)
                .ayuda("Lo que costó la entrada más antigua que queda: es la que sale primero.");
        tabla.dinero("Valor", AlmacenService.Existencia::valorCentavos).ancho(124)
                .ayuda("Lo que hay por lo que costó.");
        var columnaEstado = tabla.etiqueta("Estado", this::situacion,
                s -> s == Situacion.NORMAL ? null : s.texto, s -> s.tono).ancho(130);
        var columnaAcciones = tabla.acciones(
                Accion.<AlmacenService.Existencia>boton("mdi2c-cart-arrow-down", "Comprar este producto",
                        e -> DialogoCompra.abrir(a, e.producto(), this::cargar)).si(e -> e.producto().sePuedeSurtir()),
                Accion.<AlmacenService.Existencia>boton("mdi2l-layers-outline", "Ver entradas", e -> lotes(e.producto())),
                Accion.<AlmacenService.Existencia>menu("mdi2c-clipboard-edit-outline", e -> "Ajustar existencia",
                        e -> ajustar(e.producto())));
        tabla.setVacio(new EstadoVacio("mdi2p-package-variant", "Aún no hay productos en el catálogo.",
                "Da de alta los productos para registrar sus compras al almacén.")
                .accion("Ir a Productos", "mdi2a-arrow-right", () -> a.irA().accept("productos")));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos productos con estos filtros.", barra::limpiar));
        tabla.setAlActivar(e -> {
            mostrarDetalle(e);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, e) -> {
            if (e != null && maestro.estaAbierto()) {
                mostrarDetalle(e);
            }
        });

        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 640);
        maestro.setAlCerrar(() -> {
            cargaDetalle.cancelar();
            tabla.tabla().requestFocus();
        });
        // Si con el detalle acoplado no cabe todo, se quitan las acciones y el estado: ya están en el panel.
        maestro.setAnchoCompleto(tabla.anchoNecesario());
        maestro.tablaReducidaProperty().addListener((o, x, reducida) -> {
            columnaEstado.columna().setVisible(!reducida);
            columnaAcciones.columna().setVisible(!reducida);
        });
        pagina.getChildren().addAll(pestanas, maestro);
        return Ui.ajustable(pagina, maestro, 320);
    }

    @Override
    public void abrir(String seccion) {
        if ("inicial".equals(seccion)) {
            DialogoInventarioInicial.mostrar(a, this::cargar);
        }
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        tabla.cargando("Cargando inventario…");
        carga.cargar(() -> a.admin().almacen().existencias(), lista -> {
            actualizarCategorias(lista);
            actualizarResumen(lista);
            tabla.setDatos(lista.stream().filter(e -> e.producto().activo() || e.existencia().signum() > 0).toList());
            filtrar();
            if (maestro.estaAbierto() && tabla.seleccionado() != null) {
                mostrarDetalle(tabla.seleccionado());
            }
        }, e -> {
            if (tabla.sinDatos()) {
                tabla.error("No se pudo cargar el inventario.", AdminContexto.mensaje(e), this::cargar);
            } else {
                a.avisos().errorConAccion("No se pudo actualizar el inventario: " + AdminContexto.mensaje(e),
                        "Reintentar", this::cargar);
            }
        });
    }

    private void actualizarCategorias(List<AlmacenService.Existencia> lista) {
        List<String> categorias = new ArrayList<>();
        categorias.add(TODAS);
        lista.stream().map(e -> e.producto().categoria()).filter(c -> c != null && !c.isBlank()).distinct()
                .sorted(Texto.ORDEN).forEach(categorias::add);
        if (!categorias.equals(categoria.getItems())) {
            String actual = categoria.getValue();
            categoria.setItems(FXCollections.observableArrayList(categorias));
            categoria.setValue(categorias.contains(actual) ? actual : TODAS);
        }
    }

    private void actualizarResumen(List<AlmacenService.Existencia> lista) {
        long valor = lista.stream().mapToLong(AlmacenService.Existencia::valorCentavos).sum();
        long conExistencia = lista.stream().filter(e -> e.existencia().signum() > 0).count();
        long agotados = lista.stream().filter(e -> e.producto().activo() && e.existencia().signum() <= 0).count();
        valorAlmacen = " · Costó " + Dinero.formatear(valor);
        com.cremerias.puntoventa.ui.componentes.Pestanas.setContador(pestanaTodos, (int) (conExistencia + agotados), false);
        com.cremerias.puntoventa.ui.componentes.Pestanas.setContador(pestanaCon, (int) conExistencia, false);
        com.cremerias.puntoventa.ui.componentes.Pestanas.setContador(pestanaAgotados, (int) agotados, true);
    }

    private void filtrar() {
        String t = barra.busqueda();
        Estado e = estado.getValue() == null ? Estado.TODOS : estado.getValue();
        String cat = categoria.getValue() == null ? TODAS : categoria.getValue();
        tabla.setSinResultados(e == Estado.AGOTADOS && t.isEmpty() && TODAS.equals(cat)
                ? new EstadoVacio("mdi2c-check-circle-outline", "No hay nada agotado en el almacén.", null).tono("exito")
                : EstadoVacio.sinResultados("No encontramos productos con estos filtros.", barra::limpiar));
        tabla.setFiltro(x -> coincide(x.producto(), t)
                && switch (e) {
                    case TODOS -> true;
                    case CON_EXISTENCIA -> x.existencia().signum() > 0;
                    case AGOTADOS -> x.existencia().signum() <= 0;
                }
                && (TODAS.equals(cat) || cat.equals(x.producto().categoria())));
        long valor = tabla.visibles().stream().mapToLong(AlmacenService.Existencia::valorCentavos).sum();
        barra.exportar(tabla, "Inventario");
        barra.setResultados(tabla.mostrados() == tabla.total()
                ? Texto.plural(tabla.total(), "producto", "productos") + valorAlmacen
                : Texto.numero(tabla.mostrados()) + " de " + Texto.plural(tabla.total(), "producto", "productos")
                + " · " + Dinero.formatear(valor));
    }

    static boolean coincide(ProductoCatalogo p, String busqueda) {
        if (busqueda.isEmpty()) {
            return true;
        }
        return Texto.contiene(busqueda, p.nombre(), p.marca()) || Texto.empieza(p.clave(), busqueda)
                || Texto.empieza(p.codigoInventario(), busqueda)
                || p.presentaciones().stream().anyMatch(pr -> Texto.empieza(pr.codigoBarras(), busqueda));
    }

    private Situacion situacion(AlmacenService.Existencia e) {
        if (!e.producto().activo()) {
            return e.producto().porEmpezar(java.time.LocalDate.now()) ? Situacion.POR_EMPEZAR : Situacion.DESHABILITADO;
        }
        return e.existencia().signum() <= 0 ? Situacion.AGOTADO : Situacion.NORMAL;
    }

    // ------------------------------------------------------------------ detalle

    private void mostrarDetalle(AlmacenService.Existencia e) {
        ProductoCatalogo p = e.producto();
        Unidad u = p.unidad();
        detalle.setTitulo(p.nombre(), Formatos.codigos(p, true)
                + (p.marca() == null || p.marca().isBlank() ? "" : " · " + p.marca()));
        List<Node> etiquetas = new ArrayList<>();
        etiquetas.add(Etiqueta.simple(Formatos.seVende(u), Etiqueta.Tono.NEUTRO));
        Situacion s = situacion(e);
        if (s.texto != null) {
            etiquetas.add(Etiqueta.de(s.texto, s.tono));
        }
        if (p.sujetoMerma()) {
            etiquetas.add(Etiqueta.simple("Sujeto a merma", Etiqueta.Tono.NEUTRO));
        }
        detalle.setEtiquetas(etiquetas.toArray(Node[]::new));

        String[] partes = Formatos.cantidadPartida(u, e.existencia());
        VBox existencia = PanelDetalle.cifra("Existencia en el almacén", partes[0], partes[1]);
        VBox datos = new VBox(6,
                PanelDetalle.dato("Lo que costó", Dinero.formatear(e.valorCentavos())),
                PanelDetalle.dato("Costo de lo que sale primero", e.lotesConExistencia() == 0 ? "—"
                        : Dinero.formatear(e.costoActualCentavos()) + Formatos.porUnidad(u)),
                PanelDetalle.dato("Entradas que quedan", String.valueOf(e.lotesConExistencia())));

        List<Node> filasPresentacion = new ArrayList<>();
        for (Presentacion pr : p.presentaciones()) {
            String contenido = pr.granel() ? "A granel, por kilo" : "Contiene " + Cantidades.formatear(u, pr.factor());
            String codigo = pr.codigoBarras() == null || pr.codigoBarras().isBlank() ? null : pr.codigoBarras();
            Node marca = !pr.activo() ? Etiqueta.simple("Inactiva", Etiqueta.Tono.NEUTRO)
                    : pr.principal() ? Etiqueta.simple("Principal", Etiqueta.Tono.ACENTO) : null;
            filasPresentacion.add(PanelDetalle.filaLista(pr.nombre(), codigo == null ? contenido : contenido + " · " + codigo,
                    null, marca));
        }
        VBox presentaciones = PanelDetalle.seccion("Presentaciones", filasPresentacion.isEmpty()
                ? Ui.texto("Sin presentaciones.", "texto-secundario") : PanelDetalle.lista(filasPresentacion));

        VBox lotes = PanelDetalle.seccion("Entradas que quedan", Ui.texto("Cargando…", "texto-secundario"));
        VBox movimientos = PanelDetalle.seccion("Últimos movimientos", Ui.texto("Cargando movimientos…", "texto-secundario"));
        detalle.setContenido(existencia, datos, presentaciones, lotes, movimientos);

        Button compra = Ui.principal("Comprar este producto", "mdi2c-cart-arrow-down");
        compra.setOnAction(x -> DialogoCompra.abrir(a, p, this::cargar));
        compra.setDisable(!p.sePuedeSurtir());
        Button verLotes = Ui.secundario("Ver entradas", "mdi2l-layers-outline");
        verLotes.setOnAction(x -> lotes(p));
        Button ajuste = Ui.boton("Ajustar", "mdi2c-clipboard-edit-outline", "flat");
        ajuste.setOnAction(x -> ajustar(p));
        detalle.setAcciones(compra, verLotes, ajuste);

        String almacen = a.admin().almacen().almacenId();
        cargaDetalle.cargar(() -> new DatosDetalle(a.admin().almacen().lotes(p.id(), almacen),
                        a.ctx().inventarioSucursal().movimientos(a.usuario(), p.id(), almacen, 6)),
                d -> {
                    llenarLotes(lotes, p, d.lotes());
                    llenarMovimientos(movimientos, u, d.movimientos());
                },
                err -> {
                    lotes.getChildren().set(1, Ui.texto("No se pudieron cargar las entradas.", "texto-error"));
                    movimientos.getChildren().set(1, Ui.texto("No se pudieron cargar los movimientos.", "texto-error"));
                });
    }

    private void llenarLotes(VBox seccion, ProductoCatalogo p, List<LoteRepository.Lote> todos) {
        List<LoteRepository.Lote> conExistencia = todos.stream().filter(l -> l.existencia().signum() > 0).toList();
        List<Node> filas = new ArrayList<>();
        for (LoteRepository.Lote l : conExistencia.stream().limit(LOTES_EN_DETALLE).toList()) {
            String titulo = l.folio() == null ? Formatos.origenLote(l.origen()) : l.folio();
            filas.add(PanelDetalle.filaLista(titulo,
                    "Ingresó " + Formatos.fechaCorta(l.fechaIngreso()) + " · " + Dinero.formatear(l.costoUnitarioCentavos())
                            + Formatos.porUnidad(p.unidad()),
                    Cantidades.formatear(p.unidad(), l.existencia()), null));
        }
        Node contenido = filas.isEmpty()
                ? Ui.texto("No queda nada de este producto en el almacén.", "texto-secundario")
                : PanelDetalle.lista(filas);
        seccion.getChildren().set(1, contenido);
        if (conExistencia.size() > LOTES_EN_DETALLE) {
            Button todosLotes = Ui.boton("Ver las " + conExistencia.size() + " entradas", "mdi2l-layers-outline", "flat", "small");
            todosLotes.setOnAction(e -> lotes(p));
            if (seccion.getChildren().size() > 2) {
                seccion.getChildren().set(2, todosLotes);
            } else {
                seccion.getChildren().add(todosLotes);
            }
        } else if (seccion.getChildren().size() > 2) {
            seccion.getChildren().remove(2);
        }
    }

    private void llenarMovimientos(VBox seccion, Unidad u, List<InventarioSucursalService.Movimiento> lista) {
        if (lista.isEmpty()) {
            seccion.getChildren().set(1, Ui.texto("Sin movimientos registrados.", "texto-secundario"));
            return;
        }
        List<Node> filas = new ArrayList<>();
        for (InventarioSucursalService.Movimiento m : lista) {
            String signo = m.cantidad().signum() < 0 ? "−" : "+";
            String cantidad = signo + Cantidades.formatear(u, m.cantidad().abs());
            String notas = m.notas() == null || m.notas().isBlank() ? "" : " · " + m.notas();
            filas.add(PanelDetalle.filaLista(Formatos.movimiento(m.tipo()), Formatos.cuando(m.fecha()) + notas, cantidad, null));
        }
        seccion.getChildren().set(1, PanelDetalle.lista(filas));
    }

    // ------------------------------------------------------------------ acciones

    private void lotes(ProductoCatalogo producto) {
        Dialogo d = new Dialogo("Entradas de " + producto.nombre(),
                "Se surten y venden en orden: primero la entrada más antigua.", "mdi2l-layers-outline",
                Dialogo.Tono.INFO);
        d.setPrefWidth(900);
        List<Sucursal> ubicaciones = a.admin().sucursales().ubicaciones();
        ComboBox<Sucursal> ubicacion = new ComboBox<>(FXCollections.observableArrayList(ubicaciones));
        ubicacion.setConverter(Combos.sucursal());
        TablaDatos<LoteRepository.Lote> lista = new TablaDatos<>(Diseno.Densidad.COMPACTA);
        lista.setClave(LoteRepository.Lote::id);
        lista.dosLineas("Entrada", l -> l.folio() == null ? Formatos.origenLote(l.origen()) : l.folio(),
                l -> Formatos.origenLote(l.origen(), l.folio())).flexible(170);
        lista.fecha("Ingreso", LoteRepository.Lote::fechaIngreso, Formatos.FECHA_HORA).ancho(150);
        lista.cantidad("Cantidad inicial", LoteRepository.Lote::cantidadInicial, l -> producto.unidad()).ancho(140);
        lista.cantidad("Existencia", LoteRepository.Lote::existencia, l -> producto.unidad()).ancho(130);
        lista.formato("Costo", LoteRepository.Lote::costoUnitarioCentavos,
                (l, v) -> Dinero.formatear(v) + Formatos.porUnidad(producto.unidad())).numero().ancho(130);
        lista.texto("Id de la entrada", LoteRepository.Lote::id).ancho(300).clase("columna-tenue").oculta();
        lista.marcar("atenuada", l -> l.existencia().signum() <= 0);
        lista.setVacio(new EstadoVacio("mdi2l-layers-off-outline", "No hay entradas en esta ubicación.", null).compacto());
        lista.tabla().setPrefHeight(340);
        Cargador cargaLotes = new Cargador();
        Runnable cargar = () -> {
            Sucursal u = ubicacion.getValue();
            if (u == null) {
                return;
            }
            lista.cargando("Cargando…");
            cargaLotes.cargar(() -> a.admin().almacen().lotes(producto.id(), u.id()), lista::setDatos,
                    e -> lista.error("No se pudieron cargar las entradas.", AdminContexto.mensaje(e), null));
        };
        ubicacion.valueProperty().addListener((o, x, u) -> cargar.run());
        ubicacion.setValue(ubicaciones.isEmpty() ? null : ubicaciones.getFirst());
        VBox tablaPanel = new VBox(lista.tabla());
        tablaPanel.getStyleClass().add("panel-tabla");
        Diseno.recortarRedondeado(tablaPanel, Diseno.RADIO_PANEL);
        d.setContenido(Formulario.campo("Ubicación", ubicacion), tablaPanel,
                Ui.texto("Las que ya se acabaron salen en gris.",
                        "campo-ayuda"));
        d.agregarBoton("Cerrar", null, d::cerrar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(d::cerrar);
        a.dialogos().mostrar(d);
    }

    /**
     * Merma, caducidad, daño o conteo físico: todo es un ajuste de inventario (un solo registro que
     * resta de la utilidad en Indicadores). En el almacén y con caducidad si el producto se merma.
     */
    private record Ubicaciones(List<Sucursal> ubicaciones, List<ProductoCatalogo> productos) {
    }

    private void ajustar(ProductoCatalogo producto) {
        Cargador.ejecutar(() -> new Ubicaciones(a.admin().sucursales().ubicaciones(),
                a.admin().productos().conMercanciaOActivos()), datos -> {
            Sucursal almacen = datos.ubicaciones().stream().filter(u -> u.id().equals(a.admin().almacen().almacenId()))
                    .findFirst().orElse(null);
            AjustesPagina.nuevoAjuste(a, datos.ubicaciones(), datos.productos(), almacen, producto,
                    producto.sujetoMerma() ? AjusteService.Motivo.CADUCIDAD : null, this::cargar);
        }, e -> a.avisos().error("No se pudo abrir el ajuste: " + AdminContexto.mensaje(e)));
    }
}
