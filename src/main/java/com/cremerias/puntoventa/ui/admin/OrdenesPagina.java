package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService.Encargados;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoTexto;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Pestanas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pedidos de sucursales que generan las sucursales al llegar a su mínimo. Lo normal es surtir de una vez
 * todo lo que pide una sucursal (un viaje); cada orden también se puede surtir o rechazar por separado.
 */
public class OrdenesPagina extends Pagina {

    /** Pendientes y atendidas (para los conteos de las pestañas) y lo que hay en el almacén de cada producto. */
    private record Ordenes(List<OrdenRepository.Orden> pendientes, List<OrdenRepository.Orden> atendidas,
                           List<Sucursal> sucursales, Map<String, BigDecimal> enAlmacen, Map<String, BigDecimal> toca) {
    }

    private final Cargador carga = new Cargador();
    private final Map<String, Sucursal> sucursales = new HashMap<>();
    private Map<String, BigDecimal> enAlmacen = Map.of();
    /** Cuánto le toca a cada orden de lo que hay en el almacén. */
    private Map<String, BigDecimal> toca = Map.of();
    /** Hasta estas sucursales caben en un renglón o dos de botones. */
    private static final int MAX_BOTONES = 5;
    /** «Surtir todo lo que pide»: un botón por sucursal, o un menú si son muchas. */
    private final FlowPane porSucursal = new FlowPane(8, 8);
    private Pestanas pestanas;
    private ToggleButton porAprobar;
    private ToggleButton atendidasPestana;
    private BarraHerramientas barra;
    private TablaDatos<OrdenRepository.Orden> pendientes;
    private TablaDatos<OrdenRepository.Orden> atendidas;
    private StackPane zonaTabla;

    public OrdenesPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Lo que piden";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Lo que piden",
                "Al llegar a su mínimo, cada sucursal pide sola lo que le falta para su máximo. Tú decides qué se le manda.");
        pestanas = new Pestanas();
        porAprobar = pestanas.agregar("Por surtir");
        atendidasPestana = pestanas.agregar("Atendidos");

        barra = new BarraHerramientas();
        barra.buscador("Buscar folio, sucursal o producto");
        barra.setAlCambiar(this::filtrar);

        pendientes = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        pendientes.setClave(OrdenRepository.Orden::id);
        pendientes.fecha("Llegó", OrdenRepository.Orden::creadoEn, Formatos.FECHA_HORA_CORTA).ancho(106);
        pendientes.dosLineas("Sucursal", OrdenRepository.Orden::sucursal, o -> codigo(o.sucursalId())).flexible(205).minimo(140);
        // El folio no ayuda a decidir; se puede buscar y sale en el Excel.
        pendientes.dosLineas("Producto", OrdenRepository.Orden::producto, OrdenesPagina::porQueSigue).flexible(205).minimo(130)
                .exportar(o -> o.producto() + " · " + o.folio())
                .ayuda("«Falta completar»: ya no está en su mínimo, pero se le mandó solo una parte o le llegó después. "
                        + "Si ya no hace falta, recházalo.");
        pendientes.cantidad("Le quedaba", OrdenRepository.Orden::existencia, o -> Unidad.valueOf(o.unidad()),
                        o -> "Mín. " + cantidad(o, o.minimo())).ancho(112).minimo(104)
                .ayuda("Lo que tenía la sucursal cuando pidió, y el mínimo al que llegó.");
        pendientes.cantidad("Se pide", OrdenRepository.Orden::cantidadSugerida, o -> Unidad.valueOf(o.unidad()),
                        o -> "Máx. " + cantidad(o, o.maximo())).ancho(118).clase("columna-fuerte").minimo(110)
                .ayuda("Lo que falta para llegar al máximo.");
        pendientes.cantidad("En el almacén", this::enAlmacen, o -> Unidad.valueOf(o.unidad()), this::reparto).ancho(128).minimo(120)
                .ayuda("Lo que hay para mandarle. Si no alcanza para todas las que lo piden, dice cuánto le toca a "
                        + "cada una según lo que pidió.");
        pendientes.nodo("", this::botonesDecision).ancho(154).minimo(154);
        pendientes.setVacio(new EstadoVacio("mdi2c-check-circle-outline", "No hay pedidos pendientes.",
                "Llegan solos cuando un producto baja a su mínimo en una sucursal.").tono("exito")
                .accion("Ver mínimos y máximos", "mdi2t-tune-vertical", () -> a.irA().accept("productos-sucursal#limites")));
        pendientes.setSinResultados(EstadoVacio.sinResultados("No encontramos pedidos con esa búsqueda.", barra::limpiar));

        atendidas = new TablaDatos<>(Diseno.Densidad.NORMAL);
        atendidas.setClave(OrdenRepository.Orden::id);
        atendidas.fecha("Llegó", OrdenRepository.Orden::creadoEn, Formatos.FECHA_HORA_CORTA).ancho(120);
        atendidas.dosLineas("Sucursal", OrdenRepository.Orden::sucursal, o -> codigo(o.sucursalId())).ancho(180);
        atendidas.dosLineas("Producto", OrdenRepository.Orden::producto, OrdenRepository.Orden::folio).flexible(190);
        atendidas.cantidad("Pedía", OrdenRepository.Orden::cantidadSugerida, o -> Unidad.valueOf(o.unidad())).ancho(110);
        atendidas.etiqueta("Resultado", OrdenRepository.Orden::estado,
                e -> "APROBADA".equals(e) ? "Surtida" : "Rechazada",
                e -> "APROBADA".equals(e) ? Etiqueta.Tono.EXITO : Etiqueta.Tono.PELIGRO).ancho(126);
        atendidas.dosLineas("Atendió", OrdenRepository.Orden::resueltoPor, o -> Formatos.fechaHora(o.resueltoEn())).ancho(190);
        atendidas.textoLargo("Motivo del rechazo", o -> o.motivoRechazo() == null ? "—" : o.motivoRechazo()).ancho(220);
        atendidas.setVacio(new EstadoVacio("mdi2c-clipboard-list-outline", "Aún no se ha atendido ningún pedido.", null));
        atendidas.setSinResultados(EstadoVacio.sinResultados("No encontramos pedidos con esa búsqueda.", barra::limpiar));

        zonaTabla = new StackPane(pendientes.tabla());
        VBox panel = new VBox(barra, zonaTabla);
        panel.getStyleClass().add("panel-tabla");
        VBox.setVgrow(zonaTabla, javafx.scene.layout.Priority.ALWAYS);
        Diseno.recortarRedondeado(panel, Diseno.RADIO_PANEL);
        porSucursal.setAlignment(Pos.CENTER_LEFT);
        porSucursal.managedProperty().bind(porSucursal.visibleProperty());
        porSucursal.setVisible(false);
        pestanas.seleccionProperty().addListener((o, x, y) -> {
            zonaTabla.getChildren().setAll(porAprobar.isSelected() ? pendientes.tabla() : atendidas.tabla());
            actualizarPorSucursal();
            filtrar();
        });
        pagina.getChildren().addAll(pestanas, porSucursal, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    private String codigo(String sucursalId) {
        Sucursal s = sucursales.get(sucursalId);
        return s == null ? null : s.codigo();
    }

    /** Sin esto, «le quedaban 27, mínimo 10» parece un error de cuentas. */
    private static String porQueSigue(OrdenRepository.Orden o) {
        return o.existencia().compareTo(o.minimo()) > 0 ? "Falta completar" : null;
    }

    private static String cantidad(OrdenRepository.Orden o, BigDecimal valor) {
        return Cantidades.formatear(Unidad.valueOf(o.unidad()), valor);
    }

    private BigDecimal enAlmacen(OrdenRepository.Orden o) {
        return enAlmacen.getOrDefault(o.productoId(), BigDecimal.ZERO);
    }

    private String reparto(OrdenRepository.Orden o) {
        BigDecimal suyo = toca.get(o.id());
        return suyo == null || enAlmacen(o).signum() <= 0 || suyo.compareTo(o.cantidadSugerida()) >= 0 ? null
                : "Le tocan " + cantidad(o, suyo);
    }

    private Node botonesDecision(OrdenRepository.Orden o) {
        boolean hay = enAlmacen(o).signum() > 0;
        Button surtir = hay ? Ui.boton("Surtir…", null, "small")
                : Ui.boton("Comprar…", null, "small");
        surtir.setOnAction(e -> surtir(List.of(o)));
        surtir.setMinWidth(Region.USE_PREF_SIZE);
        surtir.setTooltip(new Tooltip(hay ? "Revisa la cantidad y súrtela desde el almacén"
                : "No hay en el almacén: registra su compra y después la surtes"));
        if (!hay) {
            surtir.setOnAction(e -> comprar(o));
        }
        Button rechazar = Ui.boton(null, "mdi2c-close-circle-outline", "flat", "danger", "small", "button-icon");
        rechazar.setTooltip(new Tooltip("Rechazar el pedido…"));
        rechazar.setAccessibleText("Rechazar el pedido " + o.folio());
        rechazar.setMinWidth(Region.USE_PREF_SIZE);
        rechazar.setOnAction(e -> rechazar(o));
        HBox h = new HBox(6, surtir, rechazar);
        h.setAlignment(Pos.CENTER_RIGHT);
        return h;
    }

    /** Todo lo que pide una sucursal se manda en un solo viaje: un botón por sucursal (o un menú), arriba de la lista. */
    private void actualizarPorSucursal() {
        Map<String, List<OrdenRepository.Orden>> grupos = grupos();
        porSucursal.getChildren().clear();
        Label etiqueta = new Label("Surtir de una vez todo lo que pide:");
        etiqueta.getStyleClass().add("etiqueta-filtro");
        porSucursal.getChildren().add(etiqueta);
        if (grupos.size() > MAX_BOTONES) {
            // Con muchas sucursales los botones se amontonan y tapan la lista: se elige de un menú.
            MenuButton elegir = new MenuButton("Elige la sucursal", new FontIcon("mdi2t-truck-delivery-outline"));
            for (List<OrdenRepository.Orden> suyas : grupos.values()) {
                MenuItem opcion = new MenuItem(suyas.getFirst().sucursal() + " · "
                        + Texto.plural(suyas.size(), "producto", "productos"));
                opcion.setMnemonicParsing(false);
                opcion.setOnAction(e -> surtirTodo(suyas));
                elegir.getItems().add(opcion);
            }
            porSucursal.getChildren().add(elegir);
        }
        for (List<OrdenRepository.Orden> suyas : grupos.size() > MAX_BOTONES ? List.<List<OrdenRepository.Orden>>of()
                : grupos.values()) {
            String nombre = suyas.getFirst().sucursal();
            long conExistencia = suyas.stream().filter(o -> enAlmacen(o).signum() > 0).count();
            Button b = Ui.boton(nombre + " · " + Texto.plural(suyas.size(), "producto", "productos"),
                    "mdi2t-truck-delivery-outline");
            b.setAccessibleText("Surtir todo lo que pide " + nombre);
            b.setTooltip(new Tooltip(conExistencia == suyas.size() ? "En el almacén hay de todo lo que pide"
                    : "En el almacén hay de " + conExistencia + " de los " + suyas.size() + " que pide"));
            b.setOnAction(e -> surtirTodo(suyas));
            porSucursal.getChildren().add(b);
        }
        porSucursal.setVisible(porAprobar.isSelected() && grupos.values().stream().anyMatch(g -> g.size() > 1));
    }

    @Override
    public void alMostrar() {
        pendientes.cargando("Cargando pedidos…");
        atendidas.cargando("Cargando pedidos…");
        carga.cargar(() -> {
            Map<String, BigDecimal> hay = new HashMap<>();
            hay.putAll(a.admin().almacen().paraSurtir()); // sin lo caducado: eso ya no se puede mandar
            return new Ordenes(a.admin().ordenes().pendientes(), a.admin().ordenes().atendidas(),
                    a.admin().sucursales().listar(), hay, a.admin().control().reparto(hay));
        }, o -> {
            sucursales.clear();
            o.sucursales().forEach(s -> sucursales.put(s.id(), s));
            enAlmacen = o.enAlmacen();
            toca = o.toca();
            pendientes.setDatos(o.pendientes());
            actualizarPorSucursal();
            atendidas.setDatos(o.atendidas());
            Pestanas.setContador(porAprobar, o.pendientes().size(), true);
            Pestanas.setContador(atendidasPestana, o.atendidas().size(), false);
            filtrar();
        }, e -> {
            String m = AdminContexto.mensaje(e);
            pendientes.error("No se pudieron cargar los pedidos.", m, this::alMostrar);
            atendidas.error("No se pudieron cargar los pedidos.", m, this::alMostrar);
        });
    }

    private void filtrar() {
        String t = barra.busqueda();
        for (TablaDatos<OrdenRepository.Orden> tabla : List.of(pendientes, atendidas)) {
            tabla.setFiltro(o -> Texto.contiene(t, o.folio(), o.sucursal(), o.producto()));
        }
        TablaDatos<OrdenRepository.Orden> visible = porAprobar.isSelected() ? pendientes : atendidas;
        barra.exportar(visible, "Lo que piden");
        barra.setResultados(visible.cuantos("pedido", "pedidos"));
    }

    private void surtir(List<OrdenRepository.Orden> ordenes) {
        DialogoSurtido.deOrdenes(a, ordenes, this::recargar);
    }

    /** Lo que pide cada sucursal, por nombre. */
    private Map<String, List<OrdenRepository.Orden>> grupos() {
        Map<String, List<OrdenRepository.Orden>> grupos = new LinkedHashMap<>();
        pendientes.datos().stream().sorted(java.util.Comparator.comparing(OrdenRepository.Orden::sucursal, Texto.ORDEN))
                .forEach(o -> grupos.computeIfAbsent(o.sucursalId(), k -> new ArrayList<>()).add(o));
        return grupos;
    }

    private void surtirTodo(List<OrdenRepository.Orden> suyas) {
        surtirTodo(suyas, new Encargados(null, null));
    }

    private void surtirTodo(List<OrdenRepository.Orden> suyas, Encargados quienes) {
        DialogoSurtido.deOrdenes(a, suyas, this::recargar, quienes, fueron -> ofrecerSiguiente(suyas.getFirst(), fueron));
    }

    /** Al preparar la salida se surte tienda por tienda: la que sigue queda a un clic, sin volver a buscarla. */
    private void ofrecerSiguiente(OrdenRepository.Orden surtida, Encargados quienes) {
        List<List<OrdenRepository.Orden>> faltan = grupos().values().stream()
                .filter(g -> !g.getFirst().sucursalId().equals(surtida.sucursalId()))
                .filter(g -> g.stream().anyMatch(o -> enAlmacen(o).signum() > 0)).toList();
        if (faltan.isEmpty()) {
            return;
        }
        List<OrdenRepository.Orden> sigue = faltan.stream()
                .filter(g -> Texto.ORDEN.compare(g.getFirst().sucursal(), surtida.sucursal()) > 0).findFirst().orElse(faltan.getFirst());
        a.avisos().conAccion("Sigue " + sigue.getFirst().sucursal() + ": pide " + Texto.plural(sigue.size(), "producto", "productos")
                + (faltan.size() == 1 ? ". Es la última." : ". Faltan " + faltan.size() + " sucursales."), "Surtir", () -> surtirTodo(sigue, quienes));
    }

    private void comprar(OrdenRepository.Orden o) {
        Cargador.ejecutar(() -> a.admin().productos().listar().stream()
                .filter(p -> p.id().equals(o.productoId()) && p.activo()).findFirst(), p -> {
            if (p.isEmpty()) {
                a.avisos().error(o.producto() + " ya no está activo en el catálogo: rechaza el pedido.");
            } else {
                DialogoCompra.abrir(a, p.get(), this::recargar);
            }
        }, e -> a.avisos().error(AdminContexto.mensaje(e)));
    }

    private void recargar() {
        alMostrar();
        a.refrescarContadores().run();
    }

    private void rechazar(OrdenRepository.Orden o) {
        DialogoTexto.motivo(a.dialogos(), "Rechazar el pedido " + o.folio(),
                o.sucursal() + " pide " + cantidad(o, o.cantidadSugerida()) + " de " + o.producto()
                        + ". Se cierra sin surtir; si la sucursal sigue en su mínimo, más adelante saldrá otro.",
                "mdi2c-close-circle-outline", "Motivo del rechazo", "Ej. No hay existencia en el almacén",
                "Rechazar pedido", java.util.List.of("No hay en el almacén", "Ya se le mandó", "Ya no lo vende"), motivo -> a.enFondo("Pedido " + o.folio() + " rechazado",
                        () -> a.admin().ordenes().rechazar(o, motivo, a.usuario()), this::alMostrar));
    }
}
