package com.cremerias.puntoventa.ui.supervisor;

import com.cremerias.puntoventa.AppContext;
import com.cremerias.puntoventa.model.AvisoSinVenta;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.service.InventarioSucursalService;
import com.cremerias.puntoventa.service.InventarioSucursalService.Fila;
import com.cremerias.puntoventa.service.SinVentaService.SinVenta;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.ui.admin.Ui;
import com.cremerias.puntoventa.ui.componentes.Avisos;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.Errores;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Pestanas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Productos de la sucursal del supervisor, solo para consulta: existencia, precios, mínimo/máximo
 * y los que conviene poner en oferta porque llevan su plazo sin venderse. No hay nada que editar; la
 * existencia baja con cada venta registrada en caja.
 */
public class ProductosVista {

    private enum Estado {
        TODOS("Todos los estados"), OFERTAR("Se venden poco"), EN_MINIMO("En mínimo"), AGOTADOS("Agotados"),
        CON_EXISTENCIA("Con existencia"), SIN_SURTIR("Aún sin surtir");

        final String texto;

        Estado(String texto) {
            this.texto = texto;
        }
    }

    /** Productos y avisos de venta, cargados juntos. */
    private record Datos(List<Fila> filas, Map<String, SinVenta> ofertar) {
    }

    private final AppContext ctx;
    private final Avisos avisos;
    private final String sucursalId;
    private final Cargador carga = new Cargador();
    private final ScrollPane raiz;
    private final BarraHerramientas barra = new BarraHerramientas();
    private final ComboBox<Estado> estado;
    private final TablaDatos<Fila> tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
    /** Pestañas con su número: reemplazan las tarjetas de arriba y el filtro desplegable. */
    private final Pestanas pestanas = new Pestanas();
    private final ToggleButton pestanaTodos;
    private final ToggleButton pestanaOfertar;
    private final ToggleButton pestanaMinimo;
    private final ToggleButton pestanaAgotados;
    private final ToggleButton pestanaSinSurtir;
    /** Productos que llevan su plazo sin venderse (avisos para el supervisor), por id. */
    private Map<String, SinVenta> paraOfertar = Map.of();

    public ProductosVista(Navegador navegador) {
        this.ctx = navegador.contexto();
        this.avisos = navegador.avisos();
        this.sucursalId = ctx.sesionActual().obtener().orElseThrow().usuario().sucursalId();

        VBox pagina = Ui.pagina("Productos", sucursalId == null
                ? "Tu usuario no tiene una sucursal asignada."
                : ctx.nombreSucursal(sucursalId) + " · solo consulta. La existencia baja con cada venta registrada en caja y se pone al día sola.");
        // Sin botón «Actualizar»: se vuelve a leer sola cada 20 segundos mientras está a la vista.
        com.cremerias.puntoventa.ui.admin.RutasPagina.refrescarSolo(pagina, () -> actualizar(false));

        pestanaTodos = pestanas.agregar("Todos");
        pestanaMinimo = pestanas.agregar("En su mínimo");
        pestanaAgotados = pestanas.agregar("Agotados");
        pestanaOfertar = pestanas.agregar("Se venden poco");
        pestanaSinSurtir = pestanas.agregar("Aún sin surtir");

        barra.buscador("Buscar por nombre, clave o código");
        estado = new ComboBox<>(FXCollections.observableArrayList(Estado.values()));
        estado.setValue(Estado.TODOS);
        barra.setAlCambiar(this::filtrar);
        pestanas.seleccionProperty().addListener((o, x, y) -> {
            estado.setValue(y == pestanaOfertar ? Estado.OFERTAR : y == pestanaMinimo ? Estado.EN_MINIMO
                    : y == pestanaAgotados ? Estado.AGOTADOS : y == pestanaSinSurtir ? Estado.SIN_SURTIR : Estado.TODOS);
            filtrar();
        });

        tabla.setClave(f -> f.producto().id());
        tabla.producto("Producto", f -> f.producto().nombre(), ProductosVista::detalle, f -> f.producto().categoria()).flexible(260);
        tabla.cantidad("Existencia", Fila::existencia, f -> f.producto().unidad(), f -> f.enCamino().signum() == 0 ? null
                : "vienen " + Cantidades.formatear(f.producto().unidad(), f.enCamino())).ancho(150);
        tabla.dosLineas("Precio de venta", ProductosVista::precioPrincipal, ProductosVista::otrosPrecios).ancho(240);
        tabla.formato("Mín. / máx.", Fila::maximo, (f, v) -> v.signum() == 0 ? "Sin mínimo"
                : Cantidades.formatear(f.producto().unidad(), f.minimo()) + " / " + Cantidades.formatear(f.producto().unidad(), v))
                .numero().ancho(170).ayuda("Con el máximo en 0, el producto no se pide solo.");
        tabla.nodo("Estado", this::estado).ancho(200).exportar(this::estadoTexto)
                .ayuda("Solo se marcan los agotados, los que conviene poner en oferta, los que están en su mínimo y los que "
                        + "aún no te han surtido.");
        tabla.setVacio(new EstadoVacio("mdi2p-package-variant-closed", sucursalId == null
                ? "Tu usuario no tiene una sucursal asignada." : "Esta sucursal aún no tiene productos surtidos.", null));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos productos con estos filtros.", barra::limpiar));

        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(pestanas, panel);
        raiz = Ui.ajustable(pagina, panel, 300);
    }

    public Node nodo() {
        return raiz;
    }

    public void actualizar() {
        actualizar(true);
    }

    /** Sin «Cargando…» cuando se pone al día sola, para que la lista no parpadee. */
    private void actualizar(boolean mostrarCarga) {
        if (sucursalId == null) {
            tabla.setDatos(List.of());
            return;
        }
        if (mostrarCarga) {
            tabla.cargando("Cargando productos…");
        }
        carga.cargar(() -> new Datos(
                // Primero los que hay que reabastecer: ahí llega el supervisor desde el aviso de mínimos.
                // Al final, los que el administrador le asignó y todavía no le llegan.
                ctx.inventarioSucursal().listar(sucursalId).stream()
                        .sorted(Comparator.comparing((Fila f) -> !f.surtido() ? 2 : f.porReabastecer() ? 0 : 1)).toList(),
                ctx.sinVenta().pendientes(Rol.SUPERVISOR, sucursalId).stream()
                        .collect(Collectors.toMap(SinVenta::productoId, s -> s, (a, b) -> a))), d -> {
            paraOfertar = d.ofertar();
            tabla.setDatos(d.filas());
            long enMinimo = d.filas().stream().filter(Fila::enMinimo).count();
            long agotados = d.filas().stream().filter(Fila::agotado).count();
            long sinSurtir = d.filas().stream().filter(f -> !f.surtido()).count();
            Pestanas.setContador(pestanaTodos, d.filas().size(), false);
            Pestanas.setContador(pestanaMinimo, (int) enMinimo, true);
            Pestanas.setContador(pestanaAgotados, (int) agotados, true);
            Pestanas.setContador(pestanaOfertar, paraOfertar.size(), true);
            Pestanas.setContador(pestanaSinSurtir, (int) sinSurtir, false);
            pestanaSinSurtir.setVisible(sinSurtir > 0);
            pestanaSinSurtir.setManaged(sinSurtir > 0);
            filtrar();
        }, e -> tabla.error("No se pudieron cargar los productos.", Errores.mensaje(e), this::actualizar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        Estado e = estado.getValue() == null ? Estado.TODOS : estado.getValue();
        tabla.setFiltro(f -> (t.isEmpty() || coincide(f, t)) && switch (e) {
            case TODOS -> true;
            case OFERTAR -> paraOfertar.containsKey(f.producto().id());
            case EN_MINIMO -> f.enMinimo();
            case AGOTADOS -> f.agotado();
            case CON_EXISTENCIA -> f.existencia().signum() > 0;
            case SIN_SURTIR -> !f.surtido();
        });
        barra.exportar(tabla, "Productos de la sucursal");        barra.setResultados(tabla.mostrados() == tabla.total() ? Texto.plural(tabla.total(), "producto", "productos")
                : Texto.numero(tabla.mostrados()) + " de " + Texto.plural(tabla.total(), "producto", "productos"));
    }

    private static boolean coincide(Fila f, String texto) {
        var p = f.producto();
        return Texto.contiene(texto, Stream.concat(Stream.of(p.nombre(), p.marca(), p.clave(), p.codigoInventario()),
                p.presentaciones().stream().map(pr -> pr.codigoBarras())).toArray(String[]::new));
    }

    /** Solo las excepciones: sin surtir, agotado, para ofertar (con el tiempo sin venta) o en mínimo. */
    private Node estado(Fila f) {
        HBox chips = new HBox(4);
        chips.setAlignment(Pos.CENTER_LEFT);
        if (!f.surtido()) {
            Label sinSurtir = Etiqueta.de("Aún sin surtir", Etiqueta.Tono.INFO);
            sinSurtir.setTooltip(new Tooltip("El administrador ya lo asignó a tu sucursal; se podrá vender cuando llegue."));
            chips.getChildren().add(sinSurtir);
            return chips;
        }
        if (f.esperaLlegada()) {
            Label viene = Etiqueta.de("Viene en camino", Etiqueta.Tono.INFO);
            viene.setTooltip(new Tooltip("Recíbelo en «Recepción» para poder venderlo."));
            chips.getChildren().add(viene);
        }
        if (f.agotado()) {
            chips.getChildren().add(Etiqueta.de("Agotado", Etiqueta.Tono.PELIGRO));
            return chips;
        }
        SinVenta s = paraOfertar.get(f.producto().id());
        if (s != null) {
            Label ofertar = Etiqueta.de("Se vende poco · " + AvisoSinVenta.formatear(s.sinVender()), Etiqueta.Tono.AVISO);
            ofertar.setTooltip(new Tooltip("Plazo sin venta: " + s.plazo()));
            chips.getChildren().add(ofertar);
        }
        if (f.enMinimo()) {
            chips.getChildren().add(Etiqueta.de("En mínimo", Etiqueta.Tono.AVISO));
        }
        return chips;
    }

    private String estadoTexto(Fila f) {
        if (!f.surtido()) {
            return "Aún sin surtir";
        }
        if (f.agotado()) {
            return "Agotado";
        }
        java.util.List<String> partes = new java.util.ArrayList<>();
        if (f.esperaLlegada()) {
            partes.add("Viene en camino");
        }
        SinVenta s = paraOfertar.get(f.producto().id());
        if (s != null) {
            partes.add("Poner en oferta · " + AvisoSinVenta.formatear(s.sinVender()));
        }
        if (f.enMinimo()) {
            partes.add("En mínimo");
        }
        return String.join(" · ", partes);
    }

    /** Categoría y clave/PLU debajo del nombre. */
    private static String detalle(Fila f) {
        var p = f.producto();
        return Stream.of(p.activo() ? null : "Deshabilitado: ya no se vende", p.categoria(), p.clave() == null ? null : "Clave " + p.clave())
                .filter(v -> v != null && !v.isBlank())
                .collect(Collectors.joining(" · "));
    }

    private static String precioPrincipal(Fila f) {
        List<InventarioSucursalService.Precio> precios = f.precios();
        return precios.isEmpty() ? "Sin precio" : precio(precios.getFirst());
    }

    private static String otrosPrecios(Fila f) {
        return f.precios().stream().skip(1).map(ProductosVista::precio).collect(Collectors.joining(" · "));
    }

    private static String precio(InventarioSucursalService.Precio p) {
        return p.presentacion().nombreClaro() + ": " + Dinero.formatear(p.precioCentavos());
    }
}
