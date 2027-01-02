package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService.Encargados;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.service.admin.LecturaCodigo;
import com.cremerias.puntoventa.ui.componentes.UnaSolaComputadora;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.CampoMotivo;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoTicket;
import com.cremerias.puntoventa.ui.componentes.DialogoTexto;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.ui.componentes.UnidadCaptura;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Surtido del almacén a una sucursal. Muestra claramente cuánto dinero se envía: costo de la
 * mercancía (lo que sale del almacén, por lotes), lo que se le carga a la sucursal (precio interno,
 * con el margen del canal) y su valor a precio de venta en la sucursal.
 *
 * <p>El precio de venta casi nunca se escribe: es el último que tuvo en la sucursal o, si es la primera
 * vez que se le manda, el que da el margen sobre lo que cuesta. Siempre se puede cambiar.
 */
final class DialogoSurtido {

    private static final Encargados SIN_ENCARGADOS = new Encargados(null, null);

    private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

    private enum Pago { EFECTIVO, CREDITO }

    /**
     * La tienda pidió más de lo que se le manda: ¿el resto se le queda pedido o ya no?
     *
     * @param alElegir recibe por qué ya no se manda, o {@code null} si se le deja pedido
     */
    private static void preguntarPorElResto(AdminContexto a, List<String> cortos,
                                            java.util.function.Consumer<String> alElegir) {
        int mas = cortos.size() - 8;
        Dialogo d = new Dialogo("¿Y lo que falta?", null, "mdi2c-clipboard-list-outline", Dialogo.Tono.ACENTO);
        Label texto = new Label("Mandas menos de lo que pidió la tienda:\n\n• "
                + String.join("\n• ", cortos.stream().limit(8).toList()) + (mas > 0 ? "\n• y " + mas + " más" : "")
                + "\n\nSi lo dejas pedido, sigue en «Lo que piden» para mandarlo después. Si ya no hace falta, "
                + "no se vuelve a pedir hasta que se venda más o le cambies su mínimo.");
        texto.setWrapText(true);
        texto.getStyleClass().add("dialogo-texto");
        d.setContenido(texto);
        d.agregarBoton("Regresar", null, d::cerrar, "flat");
        d.agregarBoton("Ya no hace falta", null, () -> {
            d.cerrar();
            DialogoTexto.motivo(a.dialogos(), "¿Por qué ya no se manda?", null, "mdi2c-close-circle-outline", "Motivo",
                    "Ej. con eso le alcanza", "Surtir así", List.of("Con eso le alcanza", "No hay en el almacén",
                            "Casi no se vende"), alElegir);
        });
        Button dejar = d.agregarBoton("Dejarlo pedido", null, () -> {
            d.cerrar();
            alElegir.accept(null);
        }, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(dejar::fire);
        d.setFocoInicial(dejar);
        a.dialogos().mostrar(d);
    }

    /** Costo y precios de la ganancia con la cantidad que tiene ahora el renglón. */
    private static void ponerAlDia(AdminContexto a, Linea l, Sucursal s) {
        BigDecimal cantidad = l.base();
        if (l.costeo != null && l.costeo.salidas().stream().map(x -> x.cantidad()).reduce(BigDecimal.ZERO, BigDecimal::add)
                .compareTo(cantidad) == 0) {
            return;
        }
        l.costeo = a.admin().surtidos().costear(l.producto, cantidad);
        if (!l.automaticos.isEmpty()) {
            a.admin().surtidos().preciosConMargen(s.id(), l.producto, l.costeo).forEach((presentacion, precio) -> {
                if (l.automaticos.contains(presentacion)) {
                    l.precios.put(presentacion, precio);
                }
            });
        }
    }

    /** Renglón del surtido en pantalla. */
    private static final class Linea {
        final ProductoCatalogo producto;
        final TextField cantidad = new TextField();
        Map<String, Long> precios = new HashMap<>();
        /** Presentaciones sin precio anterior en la sucursal: el suyo sale del margen y se recalcula solo. */
        final Set<String> automaticos = new HashSet<>();
        /** Precio promedio de los lotes que ya tiene la sucursal, en lugar de precio fijo. */
        boolean promedio;
        SurtidoService.Costeo costeo;
        /** Lo que se le carga a la sucursal por esta línea (precio interno); nulo hasta calcularlo. */
        Long interno;
        /** Lo que se le cobraría con el precio de siempre. */
        Long normal;
        /** Lo que se le cobra por kilo o por pieza solo en este surtido; nulo: lo de siempre. */
        Long cobro;
        /** Por qué se le cobra distinto. */
        String cobroPorQue;
        final Label existencia = etiquetaAjustada();
        final Label costo = new Label();
        final Label detalleCosto = new Label();
        final Button botonPrecios = new Button();
        /** De dónde salió el precio, para no tener que abrirlo: del margen o del promedio de sus lotes. */
        final Label origenPrecios = new Label();
        /** El costo subió desde que se puso el precio de la sucursal; nulo si no. */
        SurtidoService.Subida subida;
        /** Ya abrió los precios y los aplicó: no se le insiste. */
        boolean revisado;
        final Button usarGanancia = Ui.boton("Usar ese precio", "mdi2a-arrow-up", "small");
        final Label venta = new Label();
        /** Al verificar la carga: lo que pedía el surtido (nulo si el producto no venía en el pedido). */
        BigDecimal pedido;
        final Label verificacion = new Label();
        /** Su renglón ya dibujado; se rehace solo si cambia de verificar a no verificar. */
        javafx.scene.Node[] celdas;
        boolean celdasVerificando;

        Linea(ProductoCatalogo producto) {
            this.producto = producto;
        }

        BigDecimal base() {
            return Cantidades.desdeCaptura(producto.unidad(), cantidad.getText()).orElse(BigDecimal.ZERO);
        }

        boolean preciosCompletos() {
            return producto.presentaciones().stream().filter(Presentacion::activo)
                    .allMatch(p -> precios.getOrDefault(p.id(), 0L) > 0);
        }

        List<String> bajoCosto() {
            return costeo == null || base().signum() <= 0 ? List.of()
                    : SurtidoService.bajoCosto(producto, precios, costeo.costoUnitarioCentavos());
        }

        private boolean avisarSubida() {
            return subida != null && !promedio && !revisado && base().signum() > 0;
        }

        /** Presentación → precio con la ganancia de hoy, solo donde es más alto que el que lleva puesto. */
        Map<String, Long> porSubir() {
            return !avisarSubida() ? Map.of() : subida.nuevos().entrySet().stream()
                    .filter(e -> !automaticos.contains(e.getKey()) && e.getValue() > precios.getOrDefault(e.getKey(), 0L))
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        }

        /** «Subió el costo: con tu ganancia sería $210.00»; vacío si no hay nada que avisar. */
        String textoSubida() {
            Map<String, Long> nuevos = porSubir();
            if (!nuevos.isEmpty()) {
                boolean una = producto.presentaciones().stream().filter(Presentacion::activo).count() == 1;
                return "Subió el costo: con tu ganancia sería " + producto.presentaciones().stream()
                        .filter(p -> nuevos.containsKey(p.id()))
                        .map(p -> (una ? "" : p.nombre() + " ") + Dinero.formatear(nuevos.get(p.id())))
                        .collect(Collectors.joining(" · "));
            }
            return avisarSubida() && subida.nuevos().isEmpty() && ganaMenosDeLaMitad() ? "Subió el costo de " + Dinero.formatear(subida.costoAntes())
                    + " a " + Dinero.formatear(costeo.costoUnitarioCentavos()) + ": revisa el precio" : "";
        }

        /** Unos centavos de más no se avisan: si todos los renglones avisan, nadie los lee. */
        private boolean ganaMenosDeLaMitad() {
            return producto.presentaciones().stream().filter(Presentacion::activo).anyMatch(p -> {
                long precio = precios.getOrDefault(p.id(), 0L);
                double antes = precio - subida.costoAntes() * p.factor().doubleValue();
                double ahora = precio - costeo.costoUnitarioCentavos() * p.factor().doubleValue();
                return precio > 0 && ahora * 2 < antes;
            });
        }

        /** Todos sus precios salieron del margen: nadie los ha escrito ni los tenía la sucursal. */
        boolean todoConMargen() {
            return !automaticos.isEmpty() && preciosCompletos() && producto.presentaciones().stream()
                    .filter(Presentacion::activo).allMatch(p -> automaticos.contains(p.id()));
        }

        /** Los últimos precios de la sucursal; lo que nunca ha vendido queda para calcularse con el margen. */
        void ponerPrecios(Map<String, Long> anteriores) {
            precios = new HashMap<>(anteriores);
            automaticos.clear();
            subida = null;
            revisado = false;
            cobro = null; // el precio especial era para la otra tienda
            cobroPorQue = null;
            producto.presentaciones().stream().filter(Presentacion::activo).map(Presentacion::id)
                    .filter(id -> !anteriores.containsKey(id)).forEach(automaticos::add);
        }
    }

    /** Producto de la sucursal que llegó a su mínimo: lo que le falta para su máximo y lo que hay para mandarle. */
    private record Faltante(ProductoCatalogo producto, BigDecimal falta, BigDecimal enAlmacen) {
        BigDecimal enviar() {
            return falta.min(enAlmacen);
        }
    }

    /**
     * @param sinMaximo   productos de la sucursal sin existencia que no tienen máximo: no se sabe cuánto mandar
     * @param porEscribir los que hay en el almacén y le faltan a la sucursal sin que se sepa cuánto: se ponen en
     *                    la lista para escribir solo la cantidad (de una sucursal nueva, todo lo del almacén)
     */
    private record Faltantes(List<Faltante> enMinimo, int sinMaximo, List<Faltante> porEscribir) {
    }

    /** Más renglones que estos ya no ayudan: mejor se escanea o se busca. */
    private static final int MAXIMO_POR_ESCRIBIR = 60;

    /** Costeo por lotes, precio interno de cada línea y saldo de crédito (fuera del hilo de la interfaz). */
    private record Calculo(Map<Linea, SurtidoService.Costeo> costeos, Map<Linea, Long> internos,
                           Map<Linea, Map<String, Long>> conMargen, Map<Linea, SurtidoService.Subida> subidas, Long saldo) {
    }

    private DialogoSurtido() {
    }

    /** Surtido nuevo, vacío: se elige la sucursal y lo que se le manda. */
    static void nuevo(AdminContexto a, Runnable alTerminar) {
        mostrar(a, null, List.of(), Map.of(), false, alTerminar);
    }

    /** Surtido nuevo para una sucursal: de entrada trae lo que está en su mínimo. */
    static void paraSucursal(AdminContexto a, Sucursal sucursal, Runnable alTerminar) {
        mostrar(a, sucursal, List.of(), Map.of(), true, alTerminar);
    }

    /**
     * Lo que se acaba de comprar, ya puesto. Con una sola sucursal va completo; con varias se elige a cuál y se
     * escribe cuánto (lo que se deja sin cantidad no se manda).
     */
    static void loComprado(AdminContexto a, Map<String, BigDecimal> comprado, Runnable alTerminar) {
        Cargador.ejecutar(() -> a.admin().almacen().existencias().stream()
                .filter(e -> comprado.containsKey(e.producto().id()) && e.producto().sePuedeSurtir() && e.existencia().signum() > 0)
                .toList(), hay -> {
            List<Sucursal> destinos = a.admin().sucursales().activas();
            boolean unica = destinos.size() == 1;
            List<Map.Entry<ProductoCatalogo, BigDecimal>> lineas = new ArrayList<>();
            hay.forEach(e -> lineas.add(Map.entry(e.producto(),
                    unica ? comprado.get(e.producto().id()).min(e.existencia()) : BigDecimal.ZERO)));
            mostrar(a, unica ? destinos.getFirst() : null, lineas, Map.of(), false, alTerminar);
        }, e -> a.avisos().error("No se pudo abrir el surtido: " + AdminContexto.mensaje(e)));
    }

    /** Un solo producto para una sucursal, con lo que le falta para su máximo (o 0 para escribirlo). */
    static void deProducto(AdminContexto a, Sucursal sucursal, ProductoCatalogo p, BigDecimal falta, Runnable alTerminar) {
        Cargador.ejecutar(() -> a.admin().almacen().paraSurtir(p.id()), hay -> {
            if (hay.signum() <= 0) {
                ofrecerCompra(a, p.nombre() + " no tiene existencia en el almacén.", List.of(p), alTerminar);
                return;
            }
            mostrar(a, sucursal, List.of(Map.entry(p, falta.max(BigDecimal.ZERO).min(hay))), Map.of(), false, alTerminar);
        }, e -> a.avisos().error("No se pudo abrir el surtido: " + AdminContexto.mensaje(e)));
    }

    /**
     * Surte en un solo viaje las órdenes de reabasto de una sucursal. Se propone lo que pide cada una sin
     * pasar de lo que hay en el almacén; las que no se pueden surtir hoy siguen pendientes.
     */
    static void deOrdenes(AdminContexto a, List<OrdenRepository.Orden> ordenes, Runnable alTerminar) {
        deOrdenes(a, ordenes, alTerminar, SIN_ENCARGADOS, e -> { });
    }

    /**
     * @param quienes quién lo prepara y quién lo lleva, si ya se sabe por la tienda anterior
     * @param alFinal cuando ya se surtió y se cerraron el ticket y el QR: recibe quiénes fueron, para seguir con otra tienda
     */
    static void deOrdenes(AdminContexto a, List<OrdenRepository.Orden> ordenes, Runnable alTerminar,
                          Encargados quienes, java.util.function.Consumer<Encargados> alFinal) {
        String sucursalId = ordenes.getFirst().sucursalId();
        Cargador.ejecutar(() -> {
            Map<String, ProductoCatalogo> activos = new HashMap<>();
            a.admin().productos().listar().stream().filter(ProductoCatalogo::sePuedeSurtir).forEach(p -> activos.put(p.id(), p));
            Map<String, BigDecimal> enAlmacen = new HashMap<>();
            for (OrdenRepository.Orden o : ordenes) {
                enAlmacen.put(o.productoId(), a.admin().almacen().paraSurtir(o.productoId()));
            }
            Sucursal sucursal = a.admin().sucursales().activas().stream()
                    .filter(s -> s.id().equals(sucursalId)).findFirst().orElse(null);
            return new Object[]{sucursal, activos, enAlmacen, a.admin().control().reparto(enAlmacen)};
        }, datos -> {
            Sucursal sucursal = (Sucursal) datos[0];
            @SuppressWarnings("unchecked")
            Map<String, ProductoCatalogo> activos = (Map<String, ProductoCatalogo>) datos[1];
            @SuppressWarnings("unchecked")
            Map<String, BigDecimal> enAlmacen = (Map<String, BigDecimal>) datos[2];
            @SuppressWarnings("unchecked")
            Map<String, BigDecimal> reparto = (Map<String, BigDecimal>) datos[3];
            if (sucursal == null) {
                a.avisos().error("Esa sucursal ya no está activa: rechaza sus pedidos.");
                return;
            }
            List<Map.Entry<ProductoCatalogo, BigDecimal>> lineas = new ArrayList<>();
            Map<String, String> porProducto = new LinkedHashMap<>();
            List<ProductoCatalogo> sinAlmacen = new ArrayList<>();
            for (OrdenRepository.Orden o : ordenes) {
                ProductoCatalogo p = activos.get(o.productoId());
                if (p == null) {
                    continue;
                }
                BigDecimal toca = reparto.getOrDefault(o.id(), BigDecimal.ZERO);
                // Si no le tocó nada pero la eligieron, va lo que haya.
                BigDecimal enviar = o.cantidadSugerida().min(toca.signum() > 0 ? toca : enAlmacen.get(p.id()));
                if (enviar.signum() <= 0) {
                    sinAlmacen.add(p);
                    continue;
                }
                lineas.add(Map.entry(p, enviar));
                porProducto.put(o.id(), p.id());
            }
            if (lineas.isEmpty()) {
                if (sinAlmacen.isEmpty()) {
                    a.avisos().error("Lo que piden estos pedidos ya no está activo en el catálogo: recházalos.");
                } else {
                    ofrecerCompra(a, nombres(sinAlmacen) + (sinAlmacen.size() == 1 ? " no tiene" : " no tienen")
                            + " existencia en el almacén.", sinAlmacen, alTerminar);
                }
                return;
            }
            // Por nombre: así se palomea el ticket contra la caja, y no en el orden en que llegaron los pedidos.
            lineas.sort(Map.Entry.comparingByKey(java.util.Comparator.comparing(ProductoCatalogo::nombre, Texto.ORDEN)));
            mostrar(a, sucursal, lineas, porProducto, false, false, alTerminar, quienes, SurtidoService.Escrito.NADA, alFinal);
            if (!sinAlmacen.isEmpty()) {
                a.avisos().advertencia("Sin existencia en el almacén: " + nombres(sinAlmacen) + ". "
                        + (sinAlmacen.size() == 1 ? "Su pedido sigue pendiente." : "Sus pedidos siguen pendientes."));
            }
        }, e -> a.avisos().error("No se pudo abrir el surtido: " + AdminContexto.mensaje(e)));
    }

    /** No hay qué mandar: lo que toca es comprarlo, y la compra se abre con esos productos ya puestos. */
    private static void ofrecerCompra(AdminContexto a, String motivo, List<ProductoCatalogo> productos, Runnable alTerminar) {
        a.avisos().conAccion(motivo + " Registra su compra y ya lo puedes surtir.", "Nueva compra",
                () -> DialogoCompra.abrir(a, productos, alTerminar));
    }

    private static String nombres(List<ProductoCatalogo> productos) {
        String primeros = productos.stream().limit(3).map(ProductoCatalogo::nombre).collect(Collectors.joining(", "));
        return productos.size() <= 3 ? primeros : primeros + " y " + (productos.size() - 3) + " más";
    }

    private static Faltantes faltantes(AdminContexto a, Sucursal s) {
        List<Faltante> enMinimo = new ArrayList<>();
        int sinMaximo = 0;
        List<Faltante> porEscribir = new ArrayList<>();
        Map<String, BigDecimal> hay = a.admin().almacen().paraSurtir();
        var suyos = a.admin().limites().listar(s.id());
        if (suyos.isEmpty()) {
            a.admin().productos().listar().stream().filter(p -> p.activo() && hay.containsKey(p.id())).forEach(p -> porEscribir.add(new Faltante(p, BigDecimal.ZERO, hay.get(p.id()))));
        }
        for (var f : suyos) {
            if (f.enMinimo()) {
                enMinimo.add(new Faltante(f.producto(), f.maximo().subtract(f.conLoQueViene().max(BigDecimal.ZERO)),
                        hay.getOrDefault(f.producto().id(), BigDecimal.ZERO)));
            } else if (f.maximo().signum() == 0 && f.existencia().signum() <= 0) {
                sinMaximo++;
                if (hay.containsKey(f.producto().id())) {
                    porEscribir.add(new Faltante(f.producto(), BigDecimal.ZERO, hay.get(f.producto().id())));
                }
            }
        }
        enMinimo.sort(java.util.Comparator.comparing(x -> x.producto().nombre(), Texto.ORDEN));
        porEscribir.sort(java.util.Comparator.comparing(x -> x.producto().nombre(), Texto.ORDEN));
        return new Faltantes(enMinimo, sinMaximo, porEscribir.size() > MAXIMO_POR_ESCRIBIR ? List.of() : porEscribir);
    }

    /**
     * Surtido nuevo con lo mismo que llevó uno anterior, a la misma sucursal. Todo se puede cambiar
     * antes de surtir (la sucursal, las cantidades y los precios, que se recalculan con el costo de hoy).
     */
    static void repetir(AdminContexto a, SurtidoService.Resumen anterior, Runnable alTerminar) {
        repetir(a, anterior, false, SIN_ENCARGADOS, false, alTerminar);
    }

    /** El que se canceló por ir mal: también se queda cómo se paga y quién lo prepara y lo lleva. */
    static void corregir(AdminContexto a, SurtidoService.Resumen anterior, Runnable alTerminar) {
        repetir(a, anterior, anterior.formaPago() == SurtidoService.FormaPago.CREDITO,
                a.admin().surtidos().detalle(anterior.id()).encargados(), true, alTerminar);
    }

    private static void repetir(AdminContexto a, SurtidoService.Resumen anterior, boolean credito, Encargados quienes,
                                boolean conLoEscrito, Runnable alTerminar) {
        java.util.Map<String, ProductoCatalogo> activos = new java.util.HashMap<>();
        a.admin().productos().listar().stream().filter(ProductoCatalogo::sePuedeSurtir).forEach(p -> activos.put(p.id(), p));
        List<java.util.Map.Entry<ProductoCatalogo, BigDecimal>> iniciales = new ArrayList<>();
        int fuera = 0;
        for (SurtidoService.CantidadSurtida c : a.admin().surtidos().cantidades(anterior.id())) {
            ProductoCatalogo p = activos.get(c.productoId());
            if (p == null) {
                fuera++;
            } else {
                iniciales.add(java.util.Map.entry(p, c.cantidad()));
            }
        }
        Sucursal destino = a.admin().sucursales().activas().stream()
                .filter(s -> s.id().equals(anterior.sucursalId())).findFirst().orElse(null);
        mostrar(a, destino, iniciales, Map.of(), false, credito, alTerminar, quienes, conLoEscrito
                ? a.admin().surtidos().escrito(anterior.id(), activos) : SurtidoService.Escrito.NADA, e -> { });
        if (fuera > 0) {
            a.avisos().info(Texto.plural(fuera, "producto ya no está activo", "productos ya no están activos")
                    + " y no se copió.");
        }
    }

    private static void mostrar(AdminContexto a, Sucursal sucursalFija,
                                List<java.util.Map.Entry<ProductoCatalogo, BigDecimal>> iniciales,
                                Map<String, String> ordenes, boolean llenar, Runnable alTerminar) {
        mostrar(a, sucursalFija, iniciales, ordenes, llenar, false, alTerminar, SIN_ENCARGADOS, SurtidoService.Escrito.NADA,
                e -> { });
    }

    private static void mostrar(AdminContexto a, Sucursal sucursalFija,
                                List<java.util.Map.Entry<ProductoCatalogo, BigDecimal>> iniciales,
                                Map<String, String> ordenes, boolean llenar, boolean credito, Runnable alTerminar,
                                Encargados deAntes, SurtidoService.Escrito escrito, java.util.function.Consumer<Encargados> alFinal) {
        List<Sucursal> destinos = a.admin().sucursales().activas();
        if (destinos.isEmpty()) {
            a.avisos().conAccion("Primero crea la sucursal a la que le vas a surtir.", "Nueva sucursal",
                    () -> a.irA().accept("sucursales#nueva"));
            return;
        }
        // ordenes: id de la orden → producto que pide. Solo se dan por surtidas las que sigan en la lista.
        boolean aprobando = !ordenes.isEmpty();
        Dialogo d = new Dialogo(!aprobando ? "Nuevo surtido" : ordenes.size() == 1 ? "Surtir el pedido"
                : "Surtir " + ordenes.size() + " pedidos",
                "Sale primero lo más antiguo del almacén y entra a la sucursal con su precio de venta.",
                "mdi2t-truck-delivery-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(1180);
        d.sceneProperty().addListener((o, x, escena) -> {
            if (escena != null) {
                d.prefWidthProperty().bind(Bindings.min(1180, escena.widthProperty().subtract(72)));
            }
        });

        ComboBox<Sucursal> sucursal = new ComboBox<>(FXCollections.observableArrayList(destinos));
        sucursal.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setPromptText("Elige la sucursal");
        if (sucursalFija != null) {
            sucursal.getItems().stream().filter(s -> s.id().equals(sucursalFija.id())).findFirst().ifPresent(sucursal::setValue);
            // Las órdenes son de esa sucursal; al repetir un surtido se puede mandar a otra.
            sucursal.setDisable(aprobando);
        }
        Formulario.Campo campoSucursal = Formulario.campo("Sucursal que recibe", sucursal);
        Segmentado<Pago> pago = new Segmentado<Pago>()
                .opcion(Pago.EFECTIVO, "De contado", "mdi2c-cash")
                .opcion(Pago.CREDITO, "Crédito", "mdi2c-credit-card-clock-outline");
        if (credito) {
            pago.setValor(Pago.CREDITO);
        }
        Formulario.Campo campoPago = Formulario.campo("Forma de pago", pago);
        campoPago.setMaxWidth(Region.USE_PREF_SIZE);

        List<ProductoCatalogo> productos = a.admin().productos().listar().stream().filter(ProductoCatalogo::sePuedeSurtir).toList();
        ComboBox<ProductoCatalogo> selector = SelectorProducto.crear(productos);
        selector.setPrefWidth(380);
        selector.setId("surtido-producto");
        selector.setPromptText("…o búscalo por su nombre");

        // Si el producto tiene varias presentaciones (pieza suelta, caja de 12...) se elige en
        // cuál se está capturando la cantidad, para no tener que convertir a piezas a mano.
        ComboBox<Presentacion> presentacionNueva = new ComboBox<>();
        presentacionNueva.setConverter(Combos.de(p -> Formatos.presentacion(p, Unidad.PZA)));
        presentacionNueva.setVisible(false);
        presentacionNueva.setManaged(false);

        TextField cantidadNueva = new TextField();
        cantidadNueva.setId("surtido-cantidad");
        Campos.soloNumeros(cantidadNueva, 0);
        cantidadNueva.setPrefColumnCount(7);
        cantidadNueva.setAlignment(Pos.CENTER_RIGHT);
        cantidadNueva.setPromptText("Cantidad");
        UnidadCaptura unidadNueva = new UnidadCaptura(cantidadNueva, null);
        Button agregar = Ui.boton("Agregar", "mdi2p-plus");
        agregar.setMinWidth(Region.USE_PREF_SIZE);
        Label errorCaptura = new Label();
        errorCaptura.getStyleClass().add("campo-error");
        errorCaptura.setGraphic(new FontIcon("mdi2a-alert-circle-outline"));
        errorCaptura.managedProperty().bind(errorCaptura.visibleProperty());
        errorCaptura.setVisible(false);

        // Lector de código de barras (o clave tecleada): cada lectura suma al surtido sin tocar el mouse.
        // Así se arma rápido la carga de un camión: se escanea todo, se revisa la lista y se confirma.
        TextField escaner = new TextField();
        escaner.setId("surtido-escaner");
        escaner.setPromptText("Escanea el código de barras  (3*código suma tres)");
        escaner.setAccessibleText("Escanear producto");
        Label iconoEscaner = new Label(null, new FontIcon("mdi2b-barcode-scan"));
        iconoEscaner.getStyleClass().add("unidad-campo");
        Label ultimaLectura = Ui.texto("", "campo-ayuda");
        ultimaLectura.managedProperty().bind(ultimaLectura.visibleProperty());
        ultimaLectura.setVisible(false);
        boolean[] escaneando = {false};
        // Verificar la carga: lo pedido queda aparte y cada escaneo cuenta lo que de verdad se sube al camión.
        boolean[] verificando = {false};
        Button verificar = Ui.boton("Verificar la carga con escáner", "mdi2c-clipboard-check-outline", "small");
        verificar.setMinWidth(Region.USE_PREF_SIZE);
        verificar.setTooltip(new Tooltip("Pone lo cargado en cero y compara cada escaneo con el pedido: así sabes "
                + "que lo que sube al camión es justo lo que se pidió"));
        Button dejarDeVerificar = Ui.boton("Dejar de verificar", "mdi2u-undo", "small", "flat");
        dejarDeVerificar.setMinWidth(Region.USE_PREF_SIZE);
        Label resumenCarga = Ui.texto("", "surtido-detalle");
        resumenCarga.managedProperty().bind(resumenCarga.visibleProperty());
        resumenCarga.setVisible(false);

        List<Linea> lineas = new ArrayList<>();
        GridPane grid = new GridPane(10, 8);
        grid.getStyleClass().add("grid-surtido");
        // Caben sin barra horizontal a 1366 px: el producto (con su ícono) se encoge hasta 130 y
        // recorta el nombre; la cantidad deja lugar a su unidad («pzas», «g = 5 kg»).
        for (double ancho : new double[]{190, 172, 146, 166, 96, 36}) {
            ColumnConstraints col = new ColumnConstraints();
            col.setPrefWidth(ancho);
            col.setMinWidth(Region.USE_PREF_SIZE);
            grid.getColumnConstraints().add(col);
        }
        // Con la letra muy grande se encoge todo un poco y no se sale el botón de quitar.
        double[] angostas = {120, 178, 124, 130, 92, 36};
        for (int i = 0; i < angostas.length; i++) {
            grid.getColumnConstraints().get(i).setMinWidth(angostas[i]);
        }
        grid.getColumnConstraints().getFirst().setHgrow(Priority.ALWAYS);
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(260);
        scroll.getStyleClass().add("scroll-surtido");
        // Si no cabe (letra muy grande), se quita el valor de cada renglón: el total ya está a la derecha.
        var cabeValor = scroll.widthProperty().greaterThan(760);
        ColumnConstraints columnaValor = grid.getColumnConstraints().get(4);
        columnaValor.minWidthProperty().bind(Bindings.when(cabeValor).then(92.0).otherwise(0.0));
        columnaValor.prefWidthProperty().bind(Bindings.when(cabeValor).then(96.0).otherwise(0.0));
        Label vacio = Ui.texto("Escanea cada producto que vas a enviar, o búscalo por nombre, pon la cantidad y pulsa Enter.", "campo-ayuda");

        // Sin margen y sin precio anterior no hay de dónde sacar el precio: se dice una vez, con la salida.
        HBox avisoPrecios = Formulario.nota("mdi2t-tag-off-outline", "", "aviso");
        Label textoPrecios = (Label) avisoPrecios.getChildren().getLast();
        Button definirMargen = Ui.boton("Poner ganancia", "mdi2p-percent-outline", "small");
        definirMargen.setMinWidth(Region.USE_PREF_SIZE);
        avisoPrecios.getChildren().add(definirMargen);
        avisoPrecios.setAlignment(Pos.CENTER_LEFT);
        avisoPrecios.managedProperty().bind(avisoPrecios.visibleProperty());
        avisoPrecios.setVisible(false);

        // Resumen del dinero
        Label totalCosto = Ui.texto("$0.00", "surtido-total");
        Label totalInterno = Ui.texto("", "surtido-detalle");
        Label ganaAlmacen = Ui.texto("", "surtido-saldo");
        ganaAlmacen.setWrapText(true);
        ganaAlmacen.managedProperty().bind(ganaAlmacen.visibleProperty());
        ganaAlmacen.setVisible(false);
        Label totalVenta = Ui.texto("$0.00", "surtido-valor");
        Label numProductos = Ui.texto("Sin productos", "surtido-detalle");
        Label saldoActual = Ui.texto("", "surtido-detalle");
        Label saldoNuevo = Ui.texto("", "surtido-saldo");
        VBox bloqueCredito = new VBox(2, Ui.texto("Lo que debe la sucursal", "surtido-etiqueta"), saldoActual, saldoNuevo);
        Label deContado = Ui.texto("La tienda te paga al recibir. Cuando tengas el dinero, confírmalo en «Lo que deben».", "surtido-detalle");
        deContado.setWrapText(true);
        deContado.visibleProperty().bind(pago.valorProperty().isEqualTo(Pago.EFECTIVO));
        deContado.managedProperty().bind(deContado.visibleProperty());
        bloqueCredito.getChildren().add(deContado);
        VBox resumen = new VBox(8,
                Ui.texto("Lo que costó lo que se envía", "surtido-etiqueta"), totalCosto, totalInterno, ganaAlmacen,
                new Separator(),
                Ui.texto("Valor a precio de venta", "surtido-etiqueta"), totalVenta, numProductos, resumenCarga, bloqueCredito);
        resumen.getStyleClass().add("surtido-resumen");
        resumen.setPrefWidth(250);
        resumen.setMinWidth(230);

        Cargador calculos = new Cargador();
        Runnable[] recalcular = new Runnable[1];
        Runnable[] redibujar = new Runnable[1];
        @SuppressWarnings("unchecked")
        java.util.function.Consumer<Linea>[] quitarLinea = new java.util.function.Consumer[1];
        com.cremerias.puntoventa.ui.componentes.PorTandas tandas = new com.cremerias.puntoventa.ui.componentes.PorTandas();
        boolean[] enBloque = {false};

        Runnable pintarPrecios = () -> {
            long venta = 0;
            int sinPrecio = 0;
            for (Linea l : lineas) {
                // Hasta que se conoce el costo no se sabe si el margen le va a dar precio.
                boolean falta = l.costeo != null && l.base().signum() > 0 && !l.preciosCompletos();
                l.botonPrecios.setText(resumenPrecios(l));
                boolean pierde = !l.bajoCosto().isEmpty();
                String subio = l.textoSubida();
                String origen = pierde ? "Abajo de lo que costó" : l.promedio ? "Promedio de lo que ya tiene" : l.todoConMargen() ? "Sale de tu ganancia" : "";
                if (!subio.isEmpty()) {
                    origen = pierde ? origen + ". " + subio : subio;
                }
                l.usarGanancia.setVisible(!l.porSubir().isEmpty());
                l.origenPrecios.setText(origen);
                l.origenPrecios.setVisible(!origen.isEmpty());
                l.origenPrecios.getStyleClass().removeAll("texto-peligro", "texto-aviso");
                if (pierde || !subio.isEmpty()) {
                    l.origenPrecios.getStyleClass().add(pierde ? "texto-peligro" : "texto-aviso");
                }
                l.botonPrecios.pseudoClassStateChanged(ERROR, falta);
                long v = SurtidoService.valorVenta(l.producto, l.base(), l.precios);
                l.venta.setText(Dinero.formatear(v));
                venta += v;
                sinPrecio += falta && l.costeo.costoUnitarioCentavos() > 0 ? 1 : 0;
            }
            totalVenta.setText(Dinero.formatear(venta));
            avisoPrecios.setVisible(sinPrecio > 0 && sucursal.getValue() != null);
            textoPrecios.setText((sinPrecio == 1 ? "1 producto no tiene" : sinPrecio + " productos no tienen")
                    + " precio de venta. Escríbelo en su renglón, o pon tu ganancia una sola vez y se calcula solo.");
        };

        // Lo que no necesita la base se actualiza al instante; el costeo por lotes y el saldo llegan después.
        recalcular[0] = () -> {
            if (enBloque[0]) {
                return;
            }
            int completos = 0;
            int conPedido = 0;
            for (Linea l : lineas) {
                BigDecimal base = l.base();
                boolean porCargar = verificando[0] && l.pedido != null;
                // Sin cantidad todavía no es un error: se está llenando la lista.
                boolean enBlanco = l.cantidad.getText() == null || l.cantidad.getText().isBlank();
                l.cantidad.pseudoClassStateChanged(ERROR, (base.signum() <= 0 && !porCargar && !enBlanco)
                        || (l.costeo != null && !l.costeo.suficiente()));
                if (verificando[0]) {
                    String texto;
                    String clase;
                    if (l.pedido == null) {
                        texto = "No venía en el pedido";
                        clase = "texto-aviso";
                    } else {
                        conPedido++;
                        int cmp = base.compareTo(l.pedido);
                        if (cmp == 0) {
                            completos++;
                            texto = "✓ Completo";
                            clase = "texto-exito";
                        } else if (cmp < 0) {
                            texto = "Faltan " + Cantidades.formatear(l.producto.unidad(), l.pedido.subtract(base));
                            clase = "texto-peligro";
                        } else {
                            texto = "Sobran " + Cantidades.formatear(l.producto.unidad(), base.subtract(l.pedido));
                            clase = "texto-aviso";
                        }
                    }
                    l.verificacion.setText(texto);
                    l.verificacion.setTooltip(l.pedido == null ? null
                            : new Tooltip("Pedido: " + Cantidades.formatear(l.producto.unidad(), l.pedido)));
                    l.verificacion.getStyleClass().setAll("label", clase);
                }
            }
            pintarPrecios.run();
            resumenCarga.setVisible(verificando[0]);
            resumenCarga.setText("Carga verificada: " + completos + " de " + conPedido + " completos");
            long conCantidad = lineas.stream().filter(l -> l.base().signum() > 0).count();
            numProductos.setText(lineas.isEmpty() ? "Sin productos" : conCantidad == lineas.size()
                    ? Texto.plural(lineas.size(), "producto", "productos")
                    : conCantidad + " de " + Texto.plural(lineas.size(), "producto", "productos") + " con cantidad");
            List<Linea> copia = List.copyOf(lineas);
            Map<Linea, BigDecimal> cantidades = new HashMap<>();
            copia.forEach(l -> cantidades.put(l, l.base()));
            Set<Linea> porCalcular = copia.stream().filter(l -> !l.automaticos.isEmpty()).collect(Collectors.toSet());
            Sucursal s = sucursal.getValue();
            calculos.cargar(() -> {
                Map<Linea, SurtidoService.Costeo> costeos = new HashMap<>();
                Map<Linea, Long> internos = new HashMap<>();
                Map<Linea, Map<String, Long>> conMargen = new HashMap<>();
                Map<Linea, SurtidoService.Subida> subidas = new HashMap<>();
                for (Linea l : copia) {
                    SurtidoService.Costeo costeo = a.admin().surtidos().costear(l.producto, cantidades.get(l));
                    costeos.put(l, costeo);
                    if (s != null) {
                        internos.put(l, a.admin().surtidos().precioInterno(s, l.producto, cantidades.get(l), costeo.costoCentavos())
                                .importeCentavos());
                        a.admin().surtidos().subioElCosto(s.id(), l.producto, costeo).ifPresent(x -> subidas.put(l, x));
                        if (porCalcular.contains(l)) {
                            conMargen.put(l, a.admin().surtidos().preciosConMargen(s.id(), l.producto, costeo));
                        }
                    }
                }
                Long saldo = s == null ? null : a.admin().credito().saldos(List.of(s)).getFirst().saldo();
                return new Calculo(costeos, internos, conMargen, subidas, saldo);
            }, c -> {
                long costo = 0;
                long interno = 0;
                for (Linea l : copia) {
                    l.costeo = c.costeos().get(l);
                    l.subida = c.subidas().get(l);
                    if (l.costeo == null) {
                        continue;
                    }
                    c.conMargen().getOrDefault(l, Map.of()).forEach((presentacion, precio) -> {
                        if (l.automaticos.contains(presentacion)) {
                            l.precios.put(presentacion, precio);
                        }
                    });
                    l.costo.setText(Dinero.formatear(l.costeo.costoCentavos()));
                    boolean insuficiente = !l.costeo.suficiente();
                    l.cantidad.pseudoClassStateChanged(ERROR, insuficiente
                            || (l.base().signum() <= 0 && !l.cantidad.getText().isBlank()
                            && !(verificando[0] && l.pedido != null)));
                    l.existencia.setText("Hay " + Cantidades.formatear(l.producto.unidad(), l.costeo.disponible()));
                    l.existencia.pseudoClassStateChanged(ERROR, insuficiente);
                    l.normal = c.internos().get(l);
                    l.interno = l.cobro == null || l.normal == null ? l.normal : Long.valueOf(Dinero.importe(l.cobro, cantidades.get(l)));
                    l.detalleCosto.setText(detalleLotes(l) + (l.interno == null || l.interno == l.costeo.costoCentavos()
                            ? "" : " · Cargo " + Dinero.formatear(l.interno))
                            + (l.cobro == null ? "" : " · Precio especial: " + Dinero.formatear(l.cobro) + porUnidad(l.producto)));
                    costo += l.costeo.costoCentavos();
                    interno += l.interno == null ? l.costeo.costoCentavos() : l.interno;
                }
                pintarPrecios.run();
                totalCosto.setText(Dinero.formatear(costo));
                totalInterno.setText(s == null ? "" : interno == costo ? "Se le cobra a la sucursal lo que costó, al recibirlo"
                        : "Se le cobra a la sucursal " + Dinero.formatear(interno) + " al recibirlo (precio interno)");
                // Si falta mercancía, el costo está incompleto y la ganancia saldría de más.
                boolean todoAlcanza = copia.stream().allMatch(l -> l.costeo != null && l.costeo.suficiente());
                ganaAlmacen.setVisible(s != null && costo > 0 && interno != costo && todoAlcanza);
                ganaAlmacen.setText(ganancia(interno - costo, costo));
                if (c.saldo() != null) {
                    saldoActual.setText("Hoy: " + Dinero.saldo(c.saldo()));
                    // El crédito se carga a precio interno (costo más el margen del canal), no al costo.
                    saldoNuevo.setText("Cuando lo reciba: " + Dinero.saldo(c.saldo() + interno));
                } else {
                    saldoActual.setText("Elige la sucursal");
                    saldoNuevo.setText("");
                }
            }, e -> totalCosto.setText("—"));
        };

        java.util.function.Consumer<Linea> dibujar = l -> {
            if (l.celdas == null || l.celdasVerificando != verificando[0]) {
                Button quitar = Ui.boton(null, "mdi2t-trash-can-outline", "flat", "boton-icono", "danger");
                quitar.setAccessibleText("Quitar " + l.producto.nombre());
                quitar.setTooltip(new Tooltip("Quitar del surtido"));
                quitar.setOnAction(e -> quitarLinea[0].accept(l));
                Label nombre = Ui.texto(l.producto.nombre(), "celda-principal");
                VBox producto = new VBox(1, nombre, l.existencia);
                l.existencia.getStyleClass().setAll("celda-secundaria", "existencia-almacen");
                HBox filaCantidad = new HBox(6, l.cantidad, new UnidadCaptura(l.cantidad, l.producto.unidad()));
                filaCantidad.setAlignment(Pos.CENTER_LEFT);
                VBox cantidad = verificando[0] ? new VBox(2, filaCantidad, l.verificacion) : new VBox(filaCantidad);
                VBox costo = new VBox(1, l.costo, l.detalleCosto);
                l.costo.getStyleClass().setAll("celda-principal");
                l.detalleCosto.getStyleClass().setAll("celda-secundaria");
                l.detalleCosto.setWrapText(true);
                l.venta.getStyleClass().setAll("celda-principal");
                l.venta.visibleProperty().bind(cabeValor);
                l.venta.managedProperty().bind(cabeValor);
                l.celdas = new javafx.scene.Node[]{com.cremerias.puntoventa.ui.componentes.IconoCategoria.conIcono(
                        l.producto.categoria(), l.producto.nombre(), producto), cantidad, costo,
                        new VBox(2, l.botonPrecios, l.origenPrecios, l.usarGanancia), l.venta, quitar};
                l.celdasVerificando = verificando[0];
            }
            grid.addRow(lineas.indexOf(l) + 1, l.celdas);
        };
        Runnable alCambiarLista = () -> {
            verificar.setVisible(!lineas.isEmpty() && !verificando[0]);
            verificar.setManaged(verificar.isVisible());
            dejarDeVerificar.setVisible(verificando[0]);
            dejarDeVerificar.setManaged(verificando[0]);
            vacio.setVisible(lineas.isEmpty());
            vacio.setManaged(lineas.isEmpty());
            scroll.setVisible(!lineas.isEmpty());
            scroll.setManaged(!lineas.isEmpty());
            recalcular[0].run();
        };
        // Quitar uno solo mueve los de abajo: así la lista no regresa al principio.
        quitarLinea[0] = l -> {
            tandas.terminar();
            int fila = lineas.indexOf(l);
            if (fila < 0) {
                return;
            }
            lineas.remove(fila);
            grid.getChildren().removeAll(l.celdas);
            for (Linea otra : lineas.subList(fila, lineas.size())) {
                for (javafx.scene.Node celda : otra.celdas) {
                    GridPane.setRowIndex(celda, GridPane.getRowIndex(celda) - 1);
                }
            }
            d.marcarCambios();
            alCambiarLista.run();
        };
        redibujar[0] = () -> {
            if (enBloque[0]) {
                return; // se están agregando varios: se dibuja una sola vez al final
            }
            grid.getChildren().clear();
            String[] titulos = {"Producto", "Cantidad", "Lo que costó", "Se vende a",
                    "Valor de venta", ""};
            for (int i = 0; i < titulos.length; i++) {
                Label t = new Label(titulos[i]);
                t.getStyleClass().add("grid-surtido-encabezado");
                if (i == 4) {
                    t.visibleProperty().bind(cabeValor);
                    t.managedProperty().bind(cabeValor);
                }
                grid.add(t, i, 0);
            }
            tandas.dibujar(lineas, dibujar);
            alCambiarLista.run();
        };

        java.util.function.BiConsumer<ProductoCatalogo, BigDecimal> agregarLinea = (p, cantidad) -> {
            Linea existente = lineas.stream().filter(l -> l.producto.id().equals(p.id())).findFirst().orElse(null);
            if (existente != null) {
                // Mismo producto en otra presentación (ej. ya había cajas y ahora se agregan
                // piezas sueltas): se suma a la línea en vez de bloquear o crear una repetida.
                BigDecimal total = existente.base().add(cantidad);
                existente.cantidad.setText(Cantidades.aCaptura(p.unidad(), total));
                if (!escaneando[0]) {
                    a.avisos().info(p.nombre() + ": ahora son " + Cantidades.formatear(p.unidad(), total) + " en el surtido.");
                }
                return;
            }
            Linea l = new Linea(p);
            l.cantidad.setText(cantidad.signum() == 0 ? "" : Cantidades.aCaptura(p.unidad(), cantidad));
            l.cantidad.setPromptText("0");
            Campos.soloNumeros(l.cantidad, 0);
            l.cantidad.setPrefColumnCount(6);
            l.cantidad.setMinWidth(82);
            l.cantidad.setAlignment(Pos.CENTER_RIGHT);
            l.cantidad.getStyleClass().add("campo-cantidad-surtido");
            l.cantidad.setAccessibleText("Cantidad de " + p.nombre());
            l.cantidad.textProperty().addListener((o, x, y) -> recalcular[0].run());
            // Enter baja a la siguiente cantidad; desde la última regresa al escáner. Nunca registra el surtido.
            l.cantidad.setOnAction(e -> {
                int i = lineas.indexOf(l);
                (i >= 0 && i < lineas.size() - 1 ? lineas.get(i + 1).cantidad : escaner).requestFocus();
            });
            l.botonPrecios.getStyleClass().addAll("boton-precios");
            l.botonPrecios.setMaxWidth(320);
            l.origenPrecios.getStyleClass().add("celda-secundaria");
            l.origenPrecios.managedProperty().bind(l.origenPrecios.visibleProperty());
            l.origenPrecios.setWrapText(true);
            l.origenPrecios.setMaxWidth(320);
            l.origenPrecios.setMinHeight(Region.USE_PREF_SIZE);
            l.usarGanancia.managedProperty().bind(l.usarGanancia.visibleProperty());
            l.usarGanancia.setVisible(false);
            l.usarGanancia.setAccessibleText("Usar el precio con ganancia en " + p.nombre());
            l.usarGanancia.setOnAction(e -> {
                // Queda como calculado: si cambia la cantidad y con ella el costo, el precio lo sigue.
                l.porSubir().forEach((id, precio) -> {
                    l.precios.put(id, precio);
                    l.automaticos.add(id);
                });
                d.marcarCambios();
                recalcular[0].run();
            });
            l.botonPrecios.setOnAction(e -> editarPrecios(a, l, sucursal.getValue(), recalcular[0]));
            if (sucursal.getValue() != null) {
                l.ponerPrecios(a.admin().surtidos().preciosSugeridos(sucursal.getValue().id(), p.id()));
            }
            lineas.add(l);
            if (!enBloque[0]) {
                tandas.terminar();
                dibujar.accept(l);
                alCambiarLista.run();
            }
        };

        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable[] agregarYa = new Runnable[1];
        Runnable accionAgregar = () -> {
            errorCaptura.setVisible(false);
            ProductoCatalogo p = SelectorProducto.valor(selector);
            if (p == null) {
                errorCaptura.setText(SelectorProducto.falta(selector));
                errorCaptura.setVisible(true);
                selector.requestFocus();
                return;
            }
            BigDecimal capturado = Cantidades.desdeCaptura(p.unidad(), cantidadNueva.getText()).orElse(BigDecimal.ZERO);
            if (capturado.signum() <= 0) {
                errorCaptura.setText("Escribe la cantidad (" + (presentacionNueva.isVisible()
                        ? "en " + presentacionNueva.getValue().nombre() : Cantidades.unidadCaptura(p.unidad())) + ").");
                errorCaptura.setVisible(true);
                cantidadNueva.requestFocus();
                return;
            }
            // Sumado a lo que ya estaba, un «5» pensado en kilos ya no se nota después: se pregunta aquí.
            if (lineas.stream().anyMatch(l -> l.producto.id().equals(p.id()) && l.base().signum() > 0)
                    && peso.pregunta(p, cantidadNueva.textProperty(), agregarYa[0])) {
                return;
            }
            BigDecimal factor = presentacionNueva.isVisible() && presentacionNueva.getValue() != null
                    ? presentacionNueva.getValue().factor() : BigDecimal.ONE;
            // Las piezas se redondean a piezas enteras; los kilos se quedan como se capturaron.
            BigDecimal c = p.unidad() == Unidad.KG ? capturado
                    : capturado.multiply(factor).setScale(0, RoundingMode.HALF_UP);
            agregarLinea.accept(p, c);
            d.marcarCambios();
            selector.getEditor().clear();
            selector.setValue(null);
            cantidadNueva.clear();
            escaner.requestFocus();
        };
        agregarYa[0] = accionAgregar;
        escaner.setOnAction(e -> {
            errorCaptura.setVisible(false);
            String texto = escaner.getText();
            if (texto == null || texto.isBlank()) {
                return;
            }
            if (texto.strip().startsWith("#")) {
                // Título del QR de un pedido (folio y ruta): no es un producto, solo se informa.
                escaner.clear();
                ultimaLectura.setText("Pedido: " + texto.strip().substring(1).strip());
                ultimaLectura.setVisible(true);
                return;
            }
            LecturaCodigo.Lectura lectura = LecturaCodigo.interpretar(texto, productos).orElse(null);
            if (lectura == null) {
                errorCaptura.setText("No hay un producto activo con el código o clave «" + texto.strip() + "». "
                        + "Si es mercancía nueva, búscalo por ese código en Productos y dalo de alta desde ahí.");
                errorCaptura.setVisible(true);
                escaner.selectAll();
                return;
            }
            if (lectura.pidePeso()) {
                // A granel: se elige el producto abajo para escribir el peso.
                selector.setValue(lectura.producto());
                escaner.clear();
                ultimaLectura.setText(lectura.producto().nombre() + ": escribe el peso y pulsa Enter.");
                ultimaLectura.setVisible(true);
                return;
            }
            escaneando[0] = true;
            try {
                agregarLinea.accept(lectura.producto(), lectura.cantidadBase());
            } finally {
                escaneando[0] = false;
            }
            d.marcarCambios();
            BigDecimal enSurtido = lineas.stream().filter(l -> l.producto.id().equals(lectura.producto().id()))
                    .map(Linea::base).findFirst().orElse(lectura.cantidadBase());
            ultimaLectura.setText("✓ " + lectura.producto().nombre()
                    + (lectura.presentacion() == null ? "" : " (" + lectura.presentacion().nombre() + ")")
                    + " +" + Cantidades.formatear(lectura.producto().unidad(), lectura.cantidadBase())
                    + " · van " + Cantidades.formatear(lectura.producto().unidad(), enSurtido)
                    + lineas.stream().filter(l -> verificando[0] && l.producto.id().equals(lectura.producto().id())
                            && l.pedido != null).findFirst()
                            .map(l -> " de " + Cantidades.formatear(l.producto.unidad(), l.pedido)).orElse(""));
            ultimaLectura.setVisible(true);
            escaner.clear();
            escaner.requestFocus();
        });
        agregar.setOnAction(e -> accionAgregar.run());
        cantidadNueva.setOnAction(e -> accionAgregar.run());
        selector.valueProperty().addListener((o, x, p) -> {
            errorCaptura.setVisible(false);
            List<Presentacion> activas = p == null ? List.of()
                    : p.presentaciones().stream().filter(Presentacion::activo).toList();
            boolean varias = p != null && p.unidad() != Unidad.KG && activas.size() > 1;
            presentacionNueva.setVisible(varias);
            presentacionNueva.setManaged(varias);
            if (varias) {
                presentacionNueva.setItems(FXCollections.observableArrayList(activas));
                Presentacion principal = p.principal();
                presentacionNueva.setValue(activas.contains(principal) ? principal : activas.getFirst());
            }
            unidadNueva.setUnidad(p == null ? null : p.unidad());
            unidadNueva.setVisible(!varias); // con varias, la presentación elegida ya dice en qué se cuenta
            unidadNueva.setManaged(!varias);
            if (p != null) {
                javafx.application.Platform.runLater(cantidadNueva::requestFocus);
            }
        });
        sucursal.valueProperty().addListener((o, x, s) -> {
            campoSucursal.setError(null);
            javafx.application.Platform.runLater(escaner::requestFocus);
            for (Linea l : lineas) {
                l.ponerPrecios(a.admin().surtidos().preciosSugeridos(s.id(), l.producto.id()));
                if (l.promedio) {
                    SurtidoService.PreciosPromedio promedio = a.admin().surtidos().preciosPromedio(s.id(), l.producto.id());
                    l.promedio = promedio.lotes() > 0;
                    l.precios.putAll(promedio.precios());
                }
            }
            recalcular[0].run();
        });
        pago.valorProperty().addListener((o, x, y) -> recalcular[0].run());
        TextField notas = new TextField();
        notas.setPromptText("Notas para el ticket (opcional)");
        // Si algo llega mal, así se sabe a quién preguntarle.
        EncargadosSurtido encargados = new EncargadosSurtido(a.admin().llegadas().nombres(), deAntes);
        HBox.setHgrow(encargados.preparo, Priority.ALWAYS);
        HBox.setHgrow(encargados.llevo, Priority.ALWAYS);
        CampoDinero envio = new CampoDinero().normal();
        envio.setId("surtido-envio");
        envio.setPromptText("Envío (opcional)");
        envio.setAccessibleText("Costo del envío");
        envio.setTooltip(new javafx.scene.control.Tooltip("Gasolina o flete. Se suma a lo que cuesta la mercancía en la tienda.\n"
                + "No lo registres también en «Gastos»: contaría doble."));
        envio.setPrefWidth(200);
        HBox.setHgrow(notas, Priority.ALWAYS);
        HBox encargadosFila = new HBox(8, encargados.preparo, encargados.llevo);
        // Casi siempre van vacíos.
        HBox masOpciones = new HBox(8, envio, notas);
        if (escrito.envioCentavos() > 0) {
            envio.setCentavos(escrito.envioCentavos());
        }
        notas.setText(escrito.notas());
        Button verMas = Ui.masOpciones("Más opciones: costo del envío y notas", masOpciones,
                escrito.envioCentavos() > 0 || escrito.notas() != null);

        // Llena de un clic lo que la sucursal tiene en su mínimo, hasta su máximo (sin pasar de lo que hay en el almacén).
        // Solo aparece cuando sirve: una sucursal elegida con productos en su mínimo (antes era un botón gris sin explicación).
        String textoMinimos = "Agregar lo que le falta";
        Button llenarMinimos = new Button(textoMinimos, new FontIcon("mdi2a-arrow-collapse-up"));
        llenarMinimos.getStyleClass().add("small");
        llenarMinimos.setMinWidth(Region.USE_PREF_SIZE);
        llenarMinimos.setTooltip(new javafx.scene.control.Tooltip(
                "Agrega los productos de esta sucursal que llegaron a su mínimo, con lo que les falta para su máximo"));
        llenarMinimos.setDisable(true);
        llenarMinimos.setVisible(false);
        llenarMinimos.managedProperty().bind(llenarMinimos.visibleProperty());
        Cargador minimos = new Cargador();
        Runnable[] llenarAhora = new Runnable[1];
        java.util.function.BiConsumer<Sucursal, Faltantes> llenarCon = (destino, faltantes) -> {
            int agregados = 0;
            List<ProductoCatalogo> sinAlmacen = new ArrayList<>();
            escaneando[0] = true;
            enBloque[0] = true;
            try {
                for (Faltante f : faltantes.enMinimo()) {
                    if (lineas.stream().anyMatch(l -> l.producto.id().equals(f.producto().id()))) {
                        continue;
                    }
                    if (f.enviar().signum() <= 0) {
                        sinAlmacen.add(f.producto());
                        continue;
                    }
                    agregarLinea.accept(f.producto(), f.enviar());
                    agregados++;
                }
            } finally {
                escaneando[0] = false;
                enBloque[0] = false;
            }
            int porEscribir = 0;
            if (agregados == 0 && sinAlmacen.isEmpty()) {
                // No se sabe cuánto le toca, pero sí qué hay para mandarle: se pone y solo se escribe la cantidad.
                boolean unica = destinos.size() == 1;
                escaneando[0] = true;
                enBloque[0] = true;
                try {
                    for (Faltante f : faltantes.porEscribir()) {
                        if (lineas.stream().noneMatch(l -> l.producto.id().equals(f.producto().id()))) {
                            agregarLinea.accept(f.producto(), unica ? f.enAlmacen() : BigDecimal.ZERO);
                            porEscribir++;
                        }
                    }
                } finally {
                    escaneando[0] = false;
                    enBloque[0] = false;
                }
            }
            redibujar[0].run();
            if (agregados > 0) {
                d.marcarCambios();
            }
            if (porEscribir > 0) {
                ultimaLectura.setText(destinos.size() == 1
                        ? "Aquí está lo que hay en el almacén: cambia la cantidad, o quita lo que no vas a mandar."
                        : "Esto hay en el almacén: escribe cuánto le mandas. Lo que dejes sin cantidad no se manda.");
                ultimaLectura.setVisible(true);
                llenarMinimos.setVisible(false); // ya está todo en la lista
                lineas.getFirst().cantidad.requestFocus();
                return;
            }
            String sinMaximo = faltantes.sinMaximo() == 0 ? "" : " " + Texto.plural(faltantes.sinMaximo(),
                    "producto no tiene máximo: agrégalo", "productos no tienen máximo: agrégalos")
                    + " con la cantidad que quieras mandar.";
            if (agregados == 0 && !sinAlmacen.isEmpty()) {
                a.avisos().conAccion("Lo que le falta a " + destino.nombre() + " no está en el almacén: "
                        + nombres(sinAlmacen) + ".", "Nueva compra", () -> {
                            if (d.getScene() == null) {
                                DialogoCompra.abrir(a, sinAlmacen, alTerminar);
                                return;
                            }
                            // Se compra encima del surtido y, al registrar, lo comprado entra solo a la lista.
                            DialogoCompra.desdeSurtido(a, sinAlmacen, () -> {
                                alTerminar.run();
                                llenarAhora[0].run();
                            });
                        });
            } else if (agregados == 0 && faltantes.enMinimo().isEmpty() && !lineas.isEmpty()) {
                return; // ya está en la lista todo lo que hay para mandarle
            } else if (agregados == 0) {
                a.avisos().info(destino.nombre() + " no tiene productos en su mínimo (o ya están en el surtido)." + sinMaximo);
            } else {
                a.avisos().info((agregados == 1 ? "Se agregó 1 producto" : "Se agregaron " + agregados + " productos")
                        + " con lo que falta para su máximo; revisa las cantidades."
                        + (sinAlmacen.isEmpty() ? "" : " Sin existencia en el almacén: " + nombres(sinAlmacen) + ".")
                        + sinMaximo);
            }
        };
        java.util.function.Consumer<Boolean> revisarMinimos = agregarlos -> {
            Sucursal destino = sucursal.getValue();
            if (destino == null) {
                return;
            }
            minimos.cargar(() -> faltantes(a, destino), f -> {
                if (agregarlos) {
                    llenarCon.accept(destino, f);
                }
                List<Faltante> pendientes = f.enMinimo().stream().filter(x -> lineas.stream()
                        .noneMatch(l -> l.producto.id().equals(x.producto().id()))).toList();
                int n = (int) pendientes.stream().filter(x -> x.enviar().signum() > 0).count();
                int porComprar = pendientes.size() - n;
                // Lo que ya está en la lista no se vuelve a ofrecer.
                int otros = (int) f.porEscribir().stream().filter(x -> lineas.stream()
                        .noneMatch(l -> l.producto.id().equals(x.producto().id()))).count();
                // Lo que no hay en el almacén no se puede agregar: se dice aparte, para comprarlo.
                llenarMinimos.setText(n > 0 ? textoMinimos + " · " + n : porComprar > 0 ? "Falta comprar · " + porComprar
                        : "Ver lo que hay para mandarle · " + otros);
                llenarMinimos.getTooltip().setText(n > 0
                        ? "Agrega los productos de esta sucursal que llegaron a su mínimo, con lo que les falta para su máximo"
                        : porComprar > 0 ? "Dice qué le falta a esta sucursal que no hay en el almacén, para comprarlo"
                        : "Pone lo que hay en el almacén para que escribas cuánto le mandas");
                llenarMinimos.setDisable(n + porComprar + otros == 0);
                llenarMinimos.setVisible(n + porComprar + otros > 0);
            }, e -> {
                llenarMinimos.setDisable(true);
                llenarMinimos.setVisible(false);
            });
        };
        llenarAhora[0] = () -> revisarMinimos.accept(true);
        llenarMinimos.setOnAction(e -> {
            if (verificando[0]) {
                a.avisos().info("Estás verificando la carga: primero pulsa «Dejar de verificar» para agregar productos al pedido.");
                return;
            }
            llenarAhora[0].run();
        });
        sucursal.valueProperty().addListener((o, x, s) -> revisarMinimos.accept(false));
        VBox campoMinimos = new VBox(llenarMinimos);
        campoMinimos.setAlignment(Pos.BOTTOM_LEFT);
        HBox cabecera = new HBox(16, campoSucursal, campoPago, campoMinimos);
        HBox.setHgrow(campoSucursal, Priority.ALWAYS);
        campoSucursal.setMaxWidth(420);
        HBox captura = new HBox(8, selector, presentacionNueva, cantidadNueva, unidadNueva, agregar);
        captura.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(selector, Priority.ALWAYS);
        verificar.setOnAction(e -> {
            for (Linea l : lineas) {
                l.pedido = l.base();
                l.cantidad.setText(Cantidades.aCaptura(l.producto.unidad(), BigDecimal.ZERO));
            }
            verificando[0] = true;
            redibujar[0].run();
            ultimaLectura.setText("Escanea lo que subes al camión: cada producto se compara con lo pedido.");
            ultimaLectura.setVisible(true);
            escaner.requestFocus();
        });
        dejarDeVerificar.setOnAction(e -> {
            lineas.removeIf(l -> l.pedido == null && l.base().signum() <= 0);
            for (Linea l : lineas) {
                if (l.pedido != null) {
                    l.cantidad.setText(Cantidades.aCaptura(l.producto.unidad(), l.pedido));
                }
                l.pedido = null;
            }
            verificando[0] = false;
            ultimaLectura.setVisible(false);
            redibujar[0].run();
        });
        HBox filaEscaner = new HBox(8, iconoEscaner, escaner, verificar, dejarDeVerificar);
        filaEscaner.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(escaner, Priority.ALWAYS);
        VBox bloqueCaptura = new VBox(6, filaEscaner, ultimaLectura, captura, errorCaptura);
        bloqueCaptura.getStyleClass().add("surtido-captura");
        definirMargen.setOnAction(e -> DialogoMargen.mostrar(a, recalcular[0]));
        VBox izquierda = new VBox(12, cabecera, bloqueCaptura, vacio, avisoPrecios, scroll, encargadosFila, verMas, masOpciones);
        HBox.setHgrow(izquierda, Priority.ALWAYS);
        izquierda.setMinWidth(0);
        List<javafx.scene.Node> contenido = new ArrayList<>();
        contenido.add(Dialogo.conResumen(izquierda, resumen, 1200));
        d.setContenido(contenido.toArray(javafx.scene.Node[]::new));

        escaneando[0] = true;
        enBloque[0] = true;
        try {
            iniciales.forEach(e -> agregarLinea.accept(e.getKey(), e.getValue()));
            for (Linea l : lineas) {
                Map<String, Long> puestos = escrito.precios().getOrDefault(l.producto.id(), Map.of());
                l.precios.putAll(puestos);
                l.automaticos.removeAll(puestos.keySet());
                SurtidoService.Especial especial = escrito.especiales().get(l.producto.id());
                if (especial != null) {
                    l.cobro = especial.cobroCentavos();
                    l.cobroPorQue = especial.porQue();
                }
            }
        } finally {
            escaneando[0] = false;
            enBloque[0] = false;
        }
        redibujar[0].run();
        revisarMinimos.accept(llenar);

        boolean[] revisadoConDiferencias = {false};
        String[] bajoCostoAceptado = {null};
        String[] cobroAceptado = {""};
        long[] envioAceptado = {-1};
        String[] parcialResuelto = {null};
        /** Por qué ya no se manda lo que falta; nulo si se le deja pedido a la tienda. */
        String[] porQueNoElResto = {null};
        Runnable[] surtirAhora = new Runnable[1];
        Runnable surtir = () -> {
            if (sucursal.getValue() == null) {
                campoSucursal.setError("Elige la sucursal que recibe.");
                return;
            }
            // Lo que ya se eligió sin pulsar «Agregar» también va: antes se perdía sin avisar.
            if (SelectorProducto.pendiente(selector)) {
                accionAgregar.run();
                if (SelectorProducto.pendiente(selector)) {
                    return; // ahí mismo dice qué falta
                }
            }
            if (lineas.isEmpty()) {
                d.mostrarError("Agrega al menos un producto al surtido.");
                return;
            }
            if (verificando[0]) {
                List<String> faltan = new ArrayList<>();
                List<String> sobran = new ArrayList<>();
                for (Linea l : lineas) {
                    BigDecimal base = l.base();
                    if (l.pedido == null) {
                        sobran.add(l.producto.nombre() + " (no venía en el pedido)");
                    } else if (base.compareTo(l.pedido) < 0) {
                        faltan.add(l.producto.nombre() + ": faltan "
                                + Cantidades.formatear(l.producto.unidad(), l.pedido.subtract(base)));
                    } else if (base.compareTo(l.pedido) > 0) {
                        sobran.add(l.producto.nombre() + ": sobran "
                                + Cantidades.formatear(l.producto.unidad(), base.subtract(l.pedido)));
                    }
                }
                if (!revisadoConDiferencias[0] && (!faltan.isEmpty() || !sobran.isEmpty())) {
                    StringBuilder m = new StringBuilder("La carga no es igual al pedido.\n");
                    if (!faltan.isEmpty()) {
                        m.append("\nFalta cargar:\n• ").append(String.join("\n• ", faltan)).append('\n');
                    }
                    if (!sobran.isEmpty()) {
                        m.append("\nDe más:\n• ").append(String.join("\n• ", sobran)).append('\n');
                    }
                    m.append("\nSe envía solo lo que se cargó. Lo que no se cargó nada sale del surtido y su orden "
                            + "sigue pendiente.");
                    DialogoConfirmacion.mostrar(a.dialogos(), "Revisa la carga", m.toString(), "Surtir lo cargado", false,
                            () -> {
                                revisadoConDiferencias[0] = true;
                                surtirAhora[0].run();
                            });
                    return;
                }
                // Lo que no se cargó nada no se envía (su orden queda pendiente).
                lineas.removeIf(l -> l.pedido != null && l.base().signum() <= 0);
                redibujar[0].run();
                if (lineas.isEmpty()) {
                    d.mostrarError("No se cargó ningún producto: escanea lo que sube al camión.");
                    revisadoConDiferencias[0] = false;
                    return;
                }
            }
            // Lo que se dejó sin cantidad no se manda (al verificar la carga ya se quitó arriba).
            List<Linea> enviar = lineas.stream().filter(l -> !l.cantidad.getText().isBlank()).toList();
            if (enviar.isEmpty()) {
                d.mostrarError("Escribe cuánto mandas de al menos un producto.");
                lineas.getFirst().cantidad.requestFocus();
                return;
            }
            // Al verificar la carga ya se comparó con lo pedido.
            if (!verificando[0] && peso.pregunta(enviar.stream().map(l -> new com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito(
                    l.producto.nombre(), l.producto, l.cantidad.textProperty())).toList(), surtirAhora[0])) {
                return;
            }
            // El costo y los precios de la ganancia se calculan aparte: si la cantidad acaba de cambiar, aún son los de antes.
            Sucursal paraQuien = sucursal.getValue();
            enviar.forEach(l -> ponerAlDia(a, l, paraQuien));
            Linea sinPrecio = enviar.stream().filter(l -> !l.preciosCompletos()).findFirst().orElse(null);
            if (sinPrecio != null) {
                d.mostrarError("Falta el precio de venta de " + sinPrecio.producto.nombre() + ": escríbelo en su renglón.");
                sinPrecio.botonPrecios.requestFocus();
                return;
            }
            // Pasa cuando el proveedor subió y se quedó el precio de antes: nadie lo nota hasta el corte.
            List<String> pierden = enviar.stream().filter(l -> !l.bajoCosto().isEmpty())
                    .map(l -> l.producto.nombre() + ": " + String.join(", ", l.bajoCosto())).toList();
            String firma = String.join("|", pierden);
            if (!pierden.isEmpty() && !firma.equals(bajoCostoAceptado[0])) {
                int masDeLosQueCaben = pierden.size() - 8;
                DialogoConfirmacion.mostrar(a.dialogos(), "¿Vender en menos de lo que costó?",
                        "Con estos precios pierdes dinero:\n\n• " + String.join("\n• ", pierden.stream().limit(8).toList())
                                + (masDeLosQueCaben > 0 ? "\n• y " + masDeLosQueCaben + " más" : "")
                                + "\n\nRegresa y toca el precio del renglón para cambiarlo.", "Surtir así", true, () -> {
                            bajoCostoAceptado[0] = firma;
                            surtirAhora[0].run();
                        });
                return;
            }
            // Una cosa es ayudarle a la tienda y otra teclear mal: si el almacén pierde, se pregunta una vez.
            List<String> regalan = enviar.stream().filter(l -> l.cobro != null && l.costeo != null
                            && Dinero.importe(l.cobro, l.base()) < l.costeo.costoCentavos())
                    .map(l -> l.producto.nombre() + ": cuesta " + Dinero.formatear(l.costeo.costoCentavos()) + " y le cobras "
                            + Dinero.formatear(Dinero.importe(l.cobro, l.base()))).toList();
            String firmaCobro = String.join("|", regalan);
            if (!regalan.isEmpty() && !firmaCobro.equals(cobroAceptado[0])) {
                DialogoConfirmacion.mostrar(a.dialogos(), "¿Cobrarle menos de lo que costó?",
                        "El almacén pierde dinero en:\n\n• " + String.join("\n• ", regalan.stream().limit(8).toList())
                                + (regalan.size() > 8 ? "\n• y " + (regalan.size() - 8) + " más" : ""), "Cobrar así", true, () -> {
                            cobroAceptado[0] = firmaCobro;
                            surtirAhora[0].run();
                        });
                return;
            }
            // Un cero de más en el envío infla lo que cuesta cada producto en la tienda.
            long mercancia = enviar.stream().filter(l -> l.costeo != null).mapToLong(l -> l.costeo.costoCentavos()).sum();
            long flete = envio.centavosOCero();
            if (flete > mercancia && flete != envioAceptado[0]) {
                DialogoConfirmacion.mostrar(a.dialogos(), "¿Está bien el costo del envío?", "Pusiste "
                        + Dinero.formatear(flete) + " de envío y la mercancía cuesta " + Dinero.formatear(mercancia)
                        + ". El envío se suma a lo que cuesta cada producto en la tienda.", "Sí, está bien", false, () -> {
                            envioAceptado[0] = flete;
                            surtirAhora[0].run();
                        });
                return;
            }
            Sucursal destino = sucursal.getValue();
            List<SurtidoService.Linea> datos = enviar.stream()
                    .map(l -> new SurtidoService.Linea(l.producto, l.base(), l.precios, l.cobro, l.cobroPorQue)).toList();
            SurtidoService.FormaPago forma = pago.getValor() == Pago.CREDITO ? SurtidoService.FormaPago.CREDITO
                    : SurtidoService.FormaPago.EFECTIVO;
            String textoNotas = notas.getText();
            var quienes = encargados.valor();
            long costoEnvio = envio.centavosOCero();
            // Se aprueban solo las órdenes cuyo producto sigue en el surtido; las demás quedan pendientes.
            java.util.Set<String> surtidos = new java.util.HashSet<>();
            enviar.forEach(l -> surtidos.add(l.producto.id()));
            List<String> ordenIds = new ArrayList<>(ordenes.entrySet().stream().filter(e -> surtidos.contains(e.getValue()))
                    .map(Map.Entry::getKey).toList());
            // Si la sucursal ya tenía órdenes pendientes de estos productos, este surtido las atiende:
            // así no quedan abiertas y nadie vuelve a surtir lo mismo.
            int atendidasExtra = 0;
            List<String> cortos = new ArrayList<>();
            List<String> productosCortos = new ArrayList<>();
            for (var o : a.admin().ordenes().pendientes()) {
                if (o.sucursalId().equals(destino.id()) && surtidos.contains(o.productoId()) && !ordenIds.contains(o.id())) {
                    ordenIds.add(o.id());
                    atendidasExtra++;
                }
                if (ordenIds.contains(o.id())) {
                    BigDecimal va = enviar.stream().filter(l -> l.producto.id().equals(o.productoId())).map(Linea::base)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    if (va.compareTo(o.cantidadSugerida()) < 0) {
                        var unidad = com.cremerias.puntoventa.model.Unidad.valueOf(o.unidad());
                        cortos.add(o.producto() + ": pidió " + Cantidades.formatear(unidad, o.cantidadSugerida())
                                + " y mandas " + Cantidades.formatear(unidad, va));
                        productosCortos.add(o.productoId());
                    }
                }
            }
            String firmaCortos = String.join("|", cortos);
            if (!cortos.isEmpty() && !firmaCortos.equals(parcialResuelto[0])) {
                preguntarPorElResto(a, cortos, porQue -> {
                    parcialResuelto[0] = firmaCortos;
                    porQueNoElResto[0] = porQue;
                    surtirAhora[0].run();
                });
                return;
            }
            String porQueNo = cortos.isEmpty() ? null : porQueNoElResto[0];
            List<String> dejarPedidos = porQueNo == null ? productosCortos : List.of();
            List<String> descartar = porQueNo == null ? List.of() : productosCortos;
            int extra = atendidasExtra;
            boolean[] estrenando = {false};
            // Sin camiones nadie escanea el QR: se ahorra esa ventana (sigue en el menú ⋯ del surtido).
            boolean[] hayRutas = {true};
            // El mismo pedido en dos computadoras de la sede sacaba la mercancía dos veces.
            UnaSolaComputadora.revisar(a.ctx().sincronizador(), a.dialogos(), d, ordenIds.stream().map(com.cremerias.puntoventa.sync.Apartados::pedido).toList(),
                    () -> a.admin().ordenes().sinSubir(ordenIds), "Surtir", "la mercancía sale dos veces del almacén",
                    () -> d.enviar(() -> {
                hayRutas[0] = !a.admin().sucursales().rutas().isEmpty();
                estrenando[0] = a.admin().puestaEnMarcha().revisar().sinSurtir().stream()
                        .anyMatch(s -> s.id().equals(destino.id()));
                return a.admin().surtidos().registrarConOrdenes(destino, forma, datos, textoNotas, quienes, a.usuario(),
                        ordenIds, costoEnvio, dejarPedidos, descartar, porQueNo);
            }, detalle -> {
                d.cerrar();
                a.avisos().exito((!aprobando ? "Surtido registrado" : ordenIds.size() > 1 ? ordenIds.size()
                        + " pedidos surtidos" : "Pedido surtido") + " · Folio "
                        + detalle.resumen().folio() + " · " + Dinero.formatear(detalle.resumen().costoCentavos())
                        + (aprobando || extra == 0 ? "" : extra == 1 ? " · Con esto quedó surtido su pedido pendiente"
                        : " · Con esto quedaron surtidos sus " + extra + " pedidos pendientes"));
                a.refrescarContadores().run();
                a.ctx().sincronizador().revisarAhora();
                alTerminar.run();
                // Al cerrar el ticket sale el QR del pedido para que el chofer lo escanee, si hay camiones.
                boolean estrena = estrenando[0];
                Runnable despues = estrena ? () -> SiguientePaso.trasPrimerSurtido(a, destino, alTerminar) : () -> alFinal.accept(quienes);
                Runnable mostrarQr = !hayRutas[0] ? despues : () -> com.cremerias.puntoventa.ui.componentes.DialogoQrPedido.mostrar(a.dialogos(),
                        "Surtido " + detalle.resumen().folio() + " · " + detalle.resumen().sucursal(), datos, despues);
                DialogoTicket.mostrar(a.dialogos(), a.avisos(), "Surtido " + detalle.resumen().folio(),
                        detalle.resumen().sucursal() + " · " + Dinero.formatear(detalle.resumen().costoCentavos()),
                        TicketTexto.lineasSurtido(detalle), mostrarQr);
            }));
        };
        surtirAhora[0] = surtir;
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.separarBotones();
        d.agregarBoton("Surtir", "mdi2t-truck-delivery-outline", surtir, "accent", "large");
        d.setAlCancelar(d::cerrar);
        d.setAlEscanear(escaner);
        d.setFocoInicial(sucursalFija == null ? sucursal : escaner);
        d.vigilarCambios(sucursal, pago, notas, encargados.preparo.getEditor(), encargados.llevo.getEditor(), envio);
        a.dialogos().mostrar(d);
    }

    private static Label etiquetaAjustada() {
        Label l = new Label();
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        return l;
    }

    private static String porUnidad(ProductoCatalogo p) {
        return p.unidad() == Unidad.KG ? "/kg" : "/pza";
    }

    private static String detalleLotes(Linea l) {
        if (l.costeo == null || l.costeo.salidas().isEmpty()) {
            return l.costeo != null && !l.costeo.suficiente() ? "Sin existencia suficiente" : "";
        }
        String sufijo = porUnidad(l.producto);
        String texto = l.costeo.salidas().stream()
                .map(s -> Cantidades.formatear(l.producto.unidad(), s.cantidad()) + " a "
                        + Dinero.formatear(s.lote().costoUnitarioCentavos()) + sufijo)
                .collect(Collectors.joining(" + "));
        return (l.costeo.suficiente() ? "" : "Falta existencia · ") + texto;
    }

    private static String resumenPrecios(Linea l) {
        List<String> partes = new ArrayList<>();
        for (Presentacion p : l.producto.presentaciones()) {
            if (!p.activo()) {
                continue;
            }
            Long precio = l.precios.get(p.id());
            partes.add(p.nombre() + " " + (precio == null || precio <= 0 ? "—" : Dinero.formatear(precio)));
        }
        return String.join(" · ", partes);
    }

    /** Precio de venta de cada presentación para este lote en la sucursal. */
    private static void editarPrecios(AdminContexto a, Linea l, Sucursal sucursal, Runnable alGuardar) {
        Dialogo d = new Dialogo("Precios de " + l.producto.nombre(),
                (sucursal == null ? "Precios de venta" : "Precio de venta en " + sucursal.nombre())
                        + ". Si todavía tiene de este producto, primero termina eso con su precio de antes.",
                "mdi2t-tag-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(900);
        Map<String, Long> sugeridos = sucursal == null ? Map.of()
                : a.admin().surtidos().preciosSugeridos(sucursal.id(), l.producto.id());
        SurtidoService.PreciosPromedio promedio = sucursal == null ? null
                : a.admin().surtidos().preciosPromedio(sucursal.id(), l.producto.id());
        boolean hayPromedio = promedio != null && promedio.lotes() > 0;

        // Precio fijo (se captura) o precio promedio de los lotes que ya tiene la sucursal
        ToggleGroup modo = new ToggleGroup();
        ToggleButton fijo = new ToggleButton("Precio fijo", new FontIcon("mdi2p-pencil-outline"));
        ToggleButton promediado = new ToggleButton("Precio promedio", new FontIcon("mdi2s-scale-balance"));
        fijo.setToggleGroup(modo);
        promediado.setToggleGroup(modo);
        promediado.setDisable(!hayPromedio);
        (l.promedio && hayPromedio ? promediado : fijo).setSelected(true);
        HBox selectorModo = new HBox(2, fijo, promediado);
        selectorModo.getStyleClass().add("segmentado");
        selectorModo.setMaxWidth(Region.USE_PREF_SIZE);
        Label ayudaModo = Ui.texto("", "campo-ayuda");
        long costoBase = l.costeo == null ? 0 : l.costeo.costoUnitarioCentavos();
        // Precio al público que da la regla de margen del canal público (solo si hay una que aplique).
        Map<String, Long> conMargen = sucursal == null || costoBase == 0 ? Map.of()
                : a.admin().precios().preciosPublicosSugeridos(l.producto, costoBase, sucursal.id(), LocalDate.now());
        GridPane grid = new GridPane(14, 10);
        String[] titulos = {"Presentación", "Contiene", "Costo aprox.", "Precio anterior", "Promedio", "Con ganancia",
                "Precio de venta"};
        for (int i = 0; i < titulos.length; i++) {
            Label t = new Label(titulos[i]);
            t.getStyleClass().add("grid-surtido-encabezado");
            t.setMinWidth(Region.USE_PREF_SIZE);
            grid.add(t, i, 0);
        }
        Map<String, CampoDinero> campos = new HashMap<>();
        int r = 1;
        CampoDinero primero = null;
        for (Presentacion p : l.producto.presentaciones()) {
            if (!p.activo()) {
                continue;
            }
            CampoDinero campo = new CampoDinero().normal();
            campo.setPrefColumnCount(8);
            campo.setAccessibleText("Precio de venta de " + p.nombre());
            Long actual = l.precios.get(p.id());
            if (actual != null && actual > 0) {
                campo.setCentavos(actual);
            }
            campos.put(p.id(), campo);
            if (primero == null) {
                primero = campo;
            }
            long costoPresentacion = Dinero.importe(costoBase, p.factor());
            Long precioPromedio = hayPromedio ? promedio.precios().get(p.id()) : null;
            Label[] celdas = {new Label(p.nombre() + (p.principal() ? " (principal)" : "")),
                    new Label(p.granel() ? "A granel (por kg)" : Cantidades.formatear(l.producto.unidad(), p.factor())),
                    new Label(costoBase == 0 ? "—" : Dinero.formatear(costoPresentacion)),
                    new Label(sugeridos.containsKey(p.id()) ? Dinero.formatear(sugeridos.get(p.id())) : "Nuevo"),
                    new Label(precioPromedio == null ? "—" : Dinero.formatear(precioPromedio)),
                    new Label(conMargen.containsKey(p.id()) ? Dinero.formatear(conMargen.get(p.id())) : "—")};
            for (Label c : celdas) {
                c.setMinWidth(Region.USE_PREF_SIZE);
            }
            grid.addRow(r++, celdas[0], celdas[1], celdas[2], celdas[3], celdas[4], celdas[5], campo);
        }

        // Lo que se había escrito a mano, para regresarlo al volver a precio fijo.
        Map<String, Long> manuales = new HashMap<>(l.promedio ? sugeridos : l.precios);
        Runnable aplicarModo = () -> {
            boolean conPromedio = promediado.isSelected();
            boolean faltan = false;
            for (Map.Entry<String, CampoDinero> e : campos.entrySet()) {
                Long precioPromedio = hayPromedio ? promedio.precios().get(e.getKey()) : null;
                CampoDinero campo = e.getValue();
                if (conPromedio && precioPromedio != null) {
                    campo.setCentavos(precioPromedio);
                    campo.setDisable(true);
                } else {
                    if (!conPromedio && precioPromedio != null) {
                        Long manual = manuales.get(e.getKey());
                        if (manual != null && manual > 0) {
                            campo.setCentavos(manual);
                        } else {
                            campo.clear();
                        }
                    }
                    campo.setDisable(false);
                    faltan |= conPromedio;
                }
            }
            if (sucursal == null) {
                ayudaModo.setText("Elige la sucursal para poder usar el precio promedio.");
            } else if (!hayPromedio) {
                ayudaModo.setText(sucursal.nombre() + " aún no ha tenido este producto: escribe el precio.");
            } else if (conPromedio) {
                ayudaModo.setText((promedio.conExistencia()
                        ? "Promedio de " + entradas(promedio.lotes()) + " con existencia en " + sucursal.nombre() + "."
                        : "Ya no le queda: promedio de " + entradas(promedio.lotes()) + " anteriores en "
                        + sucursal.nombre() + ".")
                        + (faltan ? " Las presentaciones que nunca ha tenido llevan el precio que escribas." : ""));
            } else {
                ayudaModo.setText("Escribe el precio de cada presentación. El costo aproximado es el de lo que se "
                        + "va a enviar.");
            }
        };
        modo.selectedToggleProperty().addListener((o, antes, ahora) -> {
            if (ahora == null) {
                antes.setSelected(true);
                return;
            }
            if (ahora == promediado) {
                // Guarda lo escrito a mano antes de reemplazarlo por el promedio.
                campos.forEach((id, campo) -> manuales.put(id, campo.centavosOCero()));
            }
            aplicarModo.run();
        });
        aplicarModo.run();
        CampoDinero cobro = new CampoDinero().normal();
        cobro.setId("surtido-cobro");
        cobro.setPrefColumnCount(8);
        if (l.cobro != null) {
            cobro.setCentavos(l.cobro);
        }
        String porCada = l.producto.unidad() == Unidad.KG ? "por kilo" : "por pieza";
        Long siempre = l.normal == null || l.base().signum() <= 0 ? null : BigDecimal.valueOf(l.normal)
                .divide(l.base(), 0, java.math.RoundingMode.HALF_UP).longValue();
        Formulario.Campo campoCobro = Formulario.opcional("Lo que le cobras a la tienda, " + porCada, cobro)
                .ayuda((siempre == null ? "" : "Lo de siempre: " + Dinero.formatear(siempre) + " " + porCada + ". ")
                        + "Si escribes otro, vale solo en este surtido. Vacío: lo de siempre.");
        CampoMotivo porQue = new CampoMotivo(List.of("Para ayudarle a vender", "Está por caducar", "Subió el costo"));
        porQue.campo().setId("surtido-cobro-motivo");
        porQue.campo().setText(l.cobroPorQue == null ? "" : l.cobroPorQue);
        Formulario.Campo campoPorQue = Formulario.campo("¿Por qué le cobras distinto?", porQue);
        porQue.campo().textProperty().addListener((o, x, y) -> campoPorQue.setError(null));
        // Solo hace falta si se escribió otro precio.
        campoPorQue.visibleProperty().bind(cobro.textProperty().isNotEmpty());
        campoPorQue.managedProperty().bind(campoPorQue.visibleProperty());
        d.setContenido(Formulario.campo("Cómo se fija su precio", selectorModo), grid, ayudaModo, campoCobro, campoPorQue);
        Runnable guardar = () -> {
            Map<String, Long> nuevos = new HashMap<>();
            for (Map.Entry<String, CampoDinero> e : campos.entrySet()) {
                long v = e.getValue().centavosOCero();
                if (v <= 0) {
                    d.mostrarError("Escribe el precio de venta de todas las presentaciones.");
                    e.getValue().requestFocus();
                    return;
                }
                nuevos.put(e.getKey(), v);
            }
            if (cobro.getText() != null && !cobro.getText().isBlank() && cobro.centavosOCero() <= 0) {
                d.mostrarError("Lo que le cobras a la tienda debe ser mayor a cero. Para cobrar lo de siempre, déjalo vacío.");
                cobro.requestFocus();
                return;
            }
            if (cobro.centavosOCero() > 0 && porQue.texto().isEmpty()) {
                campoPorQue.setError("Escribe por qué, o toca uno de los de abajo.");
                porQue.campo().requestFocus();
                return;
            }
            l.cobro = cobro.centavosOCero() > 0 ? cobro.centavosOCero() : null;
            l.cobroPorQue = l.cobro == null ? null : porQue.texto();
            l.precios = nuevos;
            l.automaticos.clear(); // lo que se escribe a mano ya no se recalcula
            l.promedio = promediado.isSelected();
            l.revisado = true;
            d.cerrar();
            alGuardar.run();
        };
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        if (!conMargen.isEmpty()) {
            d.separarBotones();
            d.agregarBoton("Usar precio con ganancia", "mdi2p-percent-outline", () -> {
                fijo.setSelected(true);
                conMargen.forEach((id, precio) -> {
                    CampoDinero campo = campos.get(id);
                    if (campo != null) {
                        campo.setCentavos(precio);
                    }
                });
            }, "");
        }
        d.agregarBoton("Aplicar precios", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(primero);
        a.dialogos().mostrar(d);
    }

    private static String entradas(int n) {
        return n == 1 ? "1 entrada" : n + " entradas";
    }

    /** «El almacén gana $200.00 (20 % sobre lo que costó)». */
    static String ganancia(long gana, long costo) {
        if (costo <= 0) {
            return ""; // recién abierto, sin productos, no hay con qué comparar
        }
        return "El almacén " + (gana > 0 ? "gana " : "pierde ") + Dinero.formatear(Math.abs(gana)) + " ("
                + BigDecimal.valueOf(Math.abs(gana)).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(costo), 1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                + " % sobre lo que costó)";
    }
}
