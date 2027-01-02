package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Escala;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.PreciosService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Pestaña «Promociones» de Ganancias y promociones: un precio más bajo por unos días, que se quita solo. */
final class PromocionesVista {

    private record Datos(List<Escala> promociones, Map<String, Long> vendido, List<ProductoCatalogo> productos,
                         List<Sucursal> sucursales) {
    }

    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private final AdminContexto a;
    private final Cargador carga = new Cargador();
    private final BarraHerramientas barra = new BarraHerramientas();
    private final TablaDatos<Escala> tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
    private final VBox nodo;
    private Map<String, ProductoCatalogo> productos = Map.of();
    private Map<String, Sucursal> sucursales = Map.of();
    private Map<String, Long> vendido = Map.of();

    PromocionesVista(AdminContexto a) {
        this.a = a;
        barra.buscador("Buscar producto o sucursal");
        barra.setAlCambiar(this::filtrar);
        tabla.setClave(Escala::id);
        tabla.dosLineas("Producto", e -> producto(e.productoId()), this::presentacion).flexible(200);
        tabla.texto("Promoción", PromocionesVista::valor).ancho(150).clase("columna-fuerte");
        tabla.texto("Sucursal", e -> e.sucursalId() == null || !sucursales.containsKey(e.sucursalId())
                ? TODAS.nombre() : sucursales.get(e.sucursalId()).nombre()).flexible(150);
        tabla.dosLineas("Días", e -> "Hasta el " + Formatos.FECHA_CORTA.format(e.vigenteHasta()),
                e -> "Desde el " + Formatos.FECHA_CORTA.format(e.vigenteDesde())).ancho(170).minimo(160);
        tabla.dinero("Vendido", e -> vendido.getOrDefault(e.id(), 0L)).ancho(120)
                .ayuda("Lo que se ha vendido con esta promoción, ya sin devoluciones.");
        tabla.etiqueta("Estado", PromocionesVista::estado, x -> x, x -> switch (x) {
            case "Activa" -> Etiqueta.Tono.EXITO;
            case "Por empezar" -> Etiqueta.Tono.INFO;
            default -> Etiqueta.Tono.NEUTRO;
        }).ancho(120);
        tabla.acciones(Accion.<Escala>boton("mdi2c-cancel", "Terminar", this::terminar)
                .si(e -> !"Terminada".equals(estado(e))).peligrosa());
        tabla.marcar("atenuada", e -> "Terminada".equals(estado(e)));
        tabla.setVacio(new EstadoVacio("mdi2t-tag-heart-outline", "No hay promociones.",
                "Baja el precio de un producto por unos días. Al terminar, vuelve solo a su precio normal.")
                .accion("Nueva promoción", "mdi2p-plus", this::nueva));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos esa promoción.", barra::limpiar));
        VBox panel = Ui.panelTabla(barra, tabla);
        VBox.setVgrow(panel, Priority.ALWAYS);
        nodo = new VBox(panel);
    }

    VBox nodo() {
        return nodo;
    }

    BarraHerramientas barra() {
        return barra;
    }

    void cargar() {
        if (tabla.total() == 0) {
            tabla.cargando("Cargando promociones…");
        }
        carga.cargar(() -> new Datos(a.admin().precios().promociones(), a.admin().precios().vendidoEnPromocion(),
                a.admin().productos().listar(), a.admin().sucursales().tiendas()), d -> {
            productos = d.productos().stream().collect(Collectors.toMap(ProductoCatalogo::id, Function.identity()));
            sucursales = d.sucursales().stream().collect(Collectors.toMap(Sucursal::id, Function.identity()));
            vendido = d.vendido();
            tabla.setDatos(d.promociones());
            filtrar();
        }, e -> tabla.error("No se pudieron cargar las promociones.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(e -> Texto.contiene(t, producto(e.productoId()), presentacion(e), e.sucursalId() == null
                ? TODAS.nombre() : sucursales.containsKey(e.sucursalId()) ? sucursales.get(e.sucursalId()).nombre() : ""));
        barra.exportar(tabla, "Promociones");
        barra.setResultados(tabla.cuantos("promoción", "promociones"));
    }

    static String estado(Escala e) {
        LocalDate hoy = LocalDate.now();
        return !e.activo() || hoy.isAfter(e.vigenteHasta()) ? "Terminada"
                : hoy.isBefore(e.vigenteDesde()) ? "Por empezar" : "Activa";
    }

    private static String valor(Escala e) {
        return e.tipo() == Escala.Tipo.DESCUENTO_PCT ? e.descuentoPct().toPlainString() + " % menos"
                : "A " + Dinero.formatear(e.precioCentavos());
    }

    static String rango(long menor, long mayor) {
        return menor == mayor ? "a " + Dinero.formatear(menor)
                : "de " + Dinero.formatear(menor) + " a " + Dinero.formatear(mayor);
    }

    /** Si con esos datos algo se vendería por debajo de su costo, lo dice y pregunta; si no, sigue de una vez. */
    static void avisarSiPierde(AdminContexto a, PreciosService.DatosEscala datos, String titulo, String boton,
                               Runnable registrar) {
        var perdida = a.admin().precios().pierdeCon(datos);
        if (perdida.isEmpty()) {
            registrar.run();
            return;
        }
        PreciosService.Perdida x = perdida.get();
        DialogoConfirmacion.mostrar(a.dialogos(), titulo,
                x.producto() + " te costó " + Dinero.formatear(x.costoCentavos()) + " y se vendería en "
                        + Dinero.formatear(x.precioCentavos()) + " en " + x.sucursal() + ".", boton, true, registrar);
    }

    private String producto(String id) {
        ProductoCatalogo p = productos.get(id);
        return p == null ? "Producto" : p.nombre();
    }

    private String presentacion(Escala e) {
        ProductoCatalogo p = productos.get(e.productoId());
        if (e.presentacionId() == null || p == null) {
            return "Todas las presentaciones";
        }
        return p.presentaciones().stream().filter(x -> x.id().equals(e.presentacionId())).map(Presentacion::nombre)
                .findFirst().orElse("Presentación");
    }

    private void terminar(Escala e) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Terminar la promoción?",
                producto(e.productoId()) + " vuelve a su precio normal. Lo que ya se vendió no cambia.",
                "Terminar", true, () -> a.enFondoConDeshacer("Promoción terminada",
                        () -> a.admin().precios().desactivarEscala(e, a.usuario()), this::cargar,
                        "La promoción sigue", () -> a.admin().precios().reactivarEscala(e, a.usuario())));
    }

    void nueva() {
        Dialogo d = new Dialogo("Nueva promoción", "Al terminar, el producto vuelve solo a su precio normal.",
                "mdi2t-tag-heart-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(productos.values().stream()
                .filter(ProductoCatalogo::activo)
                .sorted((x, y) -> Texto.ORDEN.compare(x.nombre(), y.nombre())).toList());
        producto.setMaxWidth(Double.MAX_VALUE);
        Formulario.Campo campoProducto = Formulario.campo("Producto", producto);

        Segmentado<Escala.Tipo> tipo = new Segmentado<Escala.Tipo>()
                .opcion(Escala.Tipo.DESCUENTO_PCT, "Un % menos").opcion(Escala.Tipo.PRECIO_FIJO, "Un precio especial");
        TextField porcentaje = new TextField();
        Campos.soloNumeros(porcentaje, 2);
        porcentaje.setAlignment(Pos.CENTER_RIGHT);
        porcentaje.setPromptText("Ej. 10");
        Formulario.Campo campoPorcentaje = Formulario.campo("Cuánto menos", Formulario.conUnidad(porcentaje, "%"));
        CampoDinero precio = new CampoDinero().normal();
        precio.setPromptText("0.00");
        Formulario.Campo campoPrecio = Formulario.campo("Precio en promoción", precio);
        ComboBox<Presentacion> presentacion = new ComboBox<>();
        presentacion.setConverter(Combos.de(Presentacion::nombre));
        presentacion.setMaxWidth(Double.MAX_VALUE);
        Formulario.Campo campoPresentacion = Formulario.campo("¿Cuál?", presentacion);
        for (Formulario.Campo c : List.of(campoPorcentaje, campoPrecio, campoPresentacion)) {
            c.managedProperty().bind(c.visibleProperty());
        }
        // Con porcentaje aplica a todo el producto; el precio especial es de una presentación, y solo se pregunta si hay varias.
        Runnable acomodar = () -> {
            boolean fijo = tipo.getValor() == Escala.Tipo.PRECIO_FIJO;
            campoPorcentaje.setVisible(!fijo);
            campoPrecio.setVisible(fijo);
            campoPresentacion.setVisible(fijo && presentacion.getItems().size() > 1);
            ProductoCatalogo p = SelectorProducto.valor(producto);
            campoPrecio.ayuda(p != null && p.unidad() == Unidad.KG ? "Es el precio por kilo." : "");
        };
        producto.valueProperty().addListener((o, x, y) -> {
            campoProducto.setError(null);
            ProductoCatalogo p = SelectorProducto.valor(producto);
            List<Presentacion> suyas = p == null ? List.of() : p.presentaciones().stream().filter(Presentacion::activo).toList();
            presentacion.setItems(FXCollections.observableArrayList(suyas));
            presentacion.setValue(suyas.stream().filter(Presentacion::principal).findFirst()
                    .orElse(suyas.isEmpty() ? null : suyas.getFirst()));
            acomodar.run();
        });
        tipo.valorProperty().addListener((o, x, y) -> acomodar.run());
        acomodar.run();
        porcentaje.textProperty().addListener((o, x, y) -> campoPorcentaje.setError(null));
        precio.textProperty().addListener((o, x, y) -> campoPrecio.setError(null));

        LocalDate hoy = LocalDate.now();
        DatePicker desde = new DatePicker(hoy);
        desde.setEditable(false);
        DatePicker hasta = new DatePicker(hoy.plusDays(6));
        hasta.setEditable(false);
        Formulario.Campo campoHasta = Formulario.campo("Último día", hasta);
        Segmentado<String> duracion = new Segmentado<String>().opcion("1", "Solo hoy").opcion("3", "3 días")
                .opcion("7", "Una semana").opcion("mes", "Fin de mes").opcion("otro", "Otras fechas");
        duracion.setValor("7");
        var fechas = Formulario.fila(Formulario.campo("Primer día", desde), campoHasta);
        fechas.managedProperty().bind(fechas.visibleProperty());
        fechas.visibleProperty().bind(duracion.valorProperty().isEqualTo("otro"));
        duracion.valorProperty().addListener((o, x, y) -> {
            if (y != null && !"otro".equals(y)) {
                desde.setValue(hoy);
                hasta.setValue("mes".equals(y) ? hoy.with(TemporalAdjusters.lastDayOfMonth())
                        : hoy.plusDays(Integer.parseInt(y) - 1L));
            }
        });
        hasta.valueProperty().addListener((o, x, y) -> campoHasta.setError(null));

        List<Sucursal> opciones = new ArrayList<>(List.of(TODAS));
        opciones.addAll(sucursales.values().stream().filter(Sucursal::activo)
                .sorted((x, y) -> Texto.ORDEN.compare(x.nombre(), y.nombre())).toList());
        ComboBox<Sucursal> sucursal = new ComboBox<>(FXCollections.observableArrayList(opciones));
        sucursal.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setValue(TODAS);
        sucursal.setMaxWidth(Double.MAX_VALUE);

        // De cuánto a cuánto queda, antes de ponerla.
        Label queda = Ui.texto("", "campo-ayuda");
        queda.managedProperty().bind(queda.visibleProperty());
        long[][] hoyVale = new long[1][];
        Runnable pintarQueda = () -> {
            long[] v = hoyVale[0];
            queda.setVisible(v != null);
            if (v == null) {
                return;
            }
            java.util.function.LongUnaryOperator con = null;
            if (tipo.getValor() == Escala.Tipo.PRECIO_FIJO) {
                long especial = precio.centavosOCero();
                con = especial > 0 ? n -> Math.min(n, especial) : null;
            } else {
                try {
                    double menos = Double.parseDouble(porcentaje.getText().replace(',', '.').strip());
                    con = menos > 0 && menos < 100 ? n -> Math.round(n * (100 - menos) / 100) : null;
                } catch (NumberFormatException e) {
                    con = null; // todavía no escribe cuánto
                }
            }
            queda.setText("Hoy " + rango(v[0], v[1])
                    + (con == null ? "." : ", quedaría " + rango(con.applyAsLong(v[0]), con.applyAsLong(v[1])) + "."));
        };
        Runnable leerHoy = () -> {
            ProductoCatalogo p = producto.getValue();
            boolean fijo = tipo.getValor() == Escala.Tipo.PRECIO_FIJO;
            hoyVale[0] = p == null ? null : a.admin().precios().precioHoy(p.id(),
                    fijo && presentacion.getValue() != null ? presentacion.getValue().id() : null,
                    sucursal.getValue() == null ? null : sucursal.getValue().id()).orElse(null);
            pintarQueda.run();
        };
        producto.valueProperty().addListener((o, x, y) -> leerHoy.run());
        presentacion.valueProperty().addListener((o, x, y) -> leerHoy.run());
        sucursal.valueProperty().addListener((o, x, y) -> leerHoy.run());
        tipo.valorProperty().addListener((o, x, y) -> leerHoy.run());
        porcentaje.textProperty().addListener((o, x, y) -> pintarQueda.run());
        precio.textProperty().addListener((o, x, y) -> pintarQueda.run());
        queda.setVisible(false);

        d.setContenido(campoProducto, tipo, campoPorcentaje, campoPresentacion, campoPrecio, queda,
                Formulario.campo("¿Cuánto dura?", duracion), fechas, Formulario.campo("¿Dónde?", sucursal)
                        .ayuda("Solo se cobra en las cajas de las tiendas. En los camiones se vende al precio normal."));

        Runnable guardar = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            boolean fijo = tipo.getValor() == Escala.Tipo.PRECIO_FIJO;
            boolean valido = true;
            if (p == null) {
                campoProducto.setError(SelectorProducto.falta(producto));
                valido = false;
            }
            BigDecimal pct = null;
            if (!fijo) {
                try {
                    pct = new BigDecimal(porcentaje.getText().replace(',', '.').strip());
                } catch (NumberFormatException e) {
                    pct = BigDecimal.ZERO;
                }
                if (pct.signum() <= 0 || pct.compareTo(BigDecimal.valueOf(100)) >= 0) {
                    campoPorcentaje.setError("Escribe un número entre 1 y 99.");
                    valido = false;
                }
            } else if (precio.centavosOCero() <= 0) {
                campoPrecio.setError("Escribe el precio.");
                valido = false;
            } else if (hoyVale[0] != null && precio.centavosOCero() >= hoyVale[0][1]) {
                // Se cobra siempre lo más barato: una promoción más cara que el precio de hoy no haría nada.
                campoPrecio.setError("Hoy se vende " + rango(hoyVale[0][0], hoyVale[0][1]) + ": pon un precio más bajo.");
                valido = false;
            }
            if (hasta.getValue().isBefore(desde.getValue()) || hasta.getValue().isBefore(hoy)) {
                campoHasta.setError("Debe ser hoy o después, y no antes del primer día.");
                valido = false;
            }
            if (!valido) {
                com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
            }
            PreciosService.DatosEscala datos = PreciosService.DatosEscala.promocion(p.id(),
                    fijo && presentacion.getValue() != null ? presentacion.getValue().id() : null,
                    sucursal.getValue() == null ? null : sucursal.getValue().id(), tipo.getValor(), pct,
                    fijo ? precio.centavosOCero() : null, desde.getValue(), hasta.getValue());
            Runnable registrar = () -> a.guardar(d, "Promoción lista para " + p.nombre(),
                    () -> a.admin().precios().guardarEscala(datos, a.usuario()), this::cargar);
            avisarSiPierde(a, datos, "Con esa promoción pierdes dinero", "Ponerla de todos modos", registrar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Poner promoción", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(SelectorProducto.enterSigue(producto,
                () -> tipo.getValor() == Escala.Tipo.PRECIO_FIJO ? precio : porcentaje, guardar));
        d.setFocoInicial(producto);
        d.vigilarCambios(producto, porcentaje, precio, presentacion, desde, hasta, sucursal);
        a.dialogos().mostrar(d);
    }
}
