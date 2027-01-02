package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.CompraService;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.FacturaXml;
import com.cremerias.puntoventa.service.admin.ProductoDeFactura;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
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
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Compra a un proveedor con varias líneas. Cada línea va en la presentación comprada (caja,
 * pieza, kilo) con lo pagado, lo bonificado y el costo que cobra el proveedor. Al guardar entra
 * todo al almacén en una sola operación: todas las líneas o ninguna.
 */
final class DialogoCompra {

    /** Ancho en que caben el buscador y sus tres botones en un renglón. */
    private static final double CAPTURA_COMPLETA = 720;

    private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

    /** Renglón de la compra en pantalla. */
    private static final class Linea {
        final ProductoCatalogo producto;
        /** Presentación comprada; {@code null} = la unidad del producto (pieza o kilo). */
        final Presentacion presentacion;
        final TextField pagada = new TextField();
        final TextField bonificada = new TextField();
        final CampoDinero costo = new CampoDinero().normal();
        final Label importe = new Label();
        final Label entra = new Label();
        /** Costo de la última compra de este producto en esta presentación, si la hubo. */
        Long ultimoCosto;
        /** «Subió 12 %»: se ve al escribirlo, para acordarse de revisar el precio de venta. */
        final Label cambioCosto = new Label();
        final DatePicker caduca = new DatePicker();
        /** Este producto no entra sin fecha. */
        boolean pideCaducidad;
        /** La del renglón de la factura, si se leyó de ahí. */
        String claveSat;
        /** Lo que puso la factura en este renglón; null si no vino de una. */
        Long importeFactura;
        BigDecimal pagadaFactura;
        long costoFactura;
        /** Se puso al repetir la última compra: si se deja en blanco es que esta vez no llegó. */
        boolean propuesta;
        /** Con qué se recuerda que este renglón de la factura es este producto; null si no hubo que decirlo. */
        String huella;

        boolean enBlanco() {
            return pagada().signum() <= 0 && bonificada().signum() <= 0;
        }

        Linea(ProductoCatalogo producto, Presentacion presentacion) {
            this.producto = producto;
            this.presentacion = presentacion;
        }

        /** Kilos con decimales; piezas, cajas y paquetes en unidades enteras. */
        boolean porPeso() {
            return producto.unidad() == Unidad.KG && (presentacion == null || presentacion.granel());
        }

        BigDecimal factor() {
            return presentacion == null ? BigDecimal.ONE : presentacion.factor();
        }

        String unidad() {
            if (presentacion == null) {
                return producto.unidad() == Unidad.KG ? "kg" : "pzas";
            }
            if (porPeso()) {
                return "kg";
            }
            return presentacion.factor().compareTo(BigDecimal.ONE) == 0 ? "pzas" : presentacion.nombre().toLowerCase(Locale.ROOT);
        }

        BigDecimal pagada() {
            return numero(pagada.getText());
        }

        BigDecimal bonificada() {
            return numero(bonificada.getText());
        }

        long importeCentavos() {
            return aRegistrar().importe();
        }

        CompraService.Linea aRegistrar() {
            // El total de la factura vale mientras no se corrija la cantidad ni el costo que ella puso.
            boolean igual = importeFactura != null && pagada().compareTo(pagadaFactura) == 0
                    && costo.centavosOCero() == costoFactura;
            return new CompraService.Linea(producto, presentacion, pagada(), bonificada(), costo.centavosOCero(),
                    caduca.getValue(), claveSat, igual ? importeFactura : null);
        }

        BigDecimal base(BigDecimal cantidad) {
            return producto.unidad().normalizar(cantidad.multiply(factor()));
        }
    }

    /** Más que esto en un renglón se pregunta: casi siempre es un cero de más. */
    private static final BigDecimal MUCHO = new BigDecimal("5000");

    private DialogoCompra() {
    }

    /**
     * Abre una compra nueva con los proveedores al día. Es la única forma de meter mercancía al
     * almacén (Compras y el inventario del almacén la usan); sin proveedores, pide agregar uno.
     */
    static void abrir(AdminContexto a, Runnable alTerminar) {
        abrir(a, List.of(), alTerminar);
    }

    /** Compra con un producto ya puesto en la lista: solo falta escribir cuánto llegó y a qué costo. */
    static void abrir(AdminContexto a, ProductoCatalogo producto, Runnable alTerminar) {
        abrir(a, List.of(producto), alTerminar);
    }

    static void abrir(AdminContexto a, List<ProductoCatalogo> iniciales, Runnable alTerminar) {
        abrir(a, iniciales, true, alTerminar);
    }

    /** Desde un surtido a medias: al registrar se vuelve a él, así que no hace falta decir qué sigue. */
    static void desdeSurtido(AdminContexto a, List<ProductoCatalogo> iniciales, Runnable alTerminar) {
        abrir(a, iniciales, false, alTerminar);
    }

    /** La compra que se capturó mal, ya llena: se cambia lo que estaba mal y se guarda en su lugar. */
    static void corregir(AdminContexto a, CompraService.Resumen mala, Runnable alTerminar) {
        Cargador.ejecutar(() -> a.admin().compras().paraCorregir(mala.id()),
                corrige -> mostrar(a, a.admin().compras().proveedores(), List.of(), corrige, false, alTerminar),
                e -> a.avisos().error(AdminContexto.mensaje(e)));
    }

    private static void abrir(AdminContexto a, List<ProductoCatalogo> iniciales, boolean decirQueSigue,
                              Runnable alTerminar) {
        Cargador.ejecutar(() -> a.admin().compras().proveedores(),
                lista -> {
                    // Sin proveedores también se abre: el primero se da de alta con «Nuevo» junto al campo.
                    mostrar(a, lista, iniciales, null, decirQueSigue, alTerminar);
                }, e -> a.avisos().error("No se pudo abrir la compra: " + AdminContexto.mensaje(e)));
    }

    private static void mostrar(AdminContexto a, List<CompraService.Proveedor> proveedores,
                                List<ProductoCatalogo> iniciales, CompraService.ParaCorregir corrige,
                                boolean decirQueSigue, Runnable alTerminar) {
        // El id se genera al abrir: si «Registrar» se manda dos veces, la compra no se duplica.
        String compraId = Ids.nuevo();
        CompraService.Resumen mala = corrige == null ? null : corrige.detalle().resumen();
        String boton = mala == null ? "Registrar compra" : "Guardar corrección";
        Dialogo d = mala == null ? new Dialogo("Nueva compra", "La mercancía entra al almacén con lo que costó.",
                "mdi2c-cart-arrow-down", Dialogo.Tono.ACENTO)
                : new Dialogo("Corregir compra", "Cambia lo que estaba mal. Esta compra queda en lugar de la " + mala.folio() + ".",
                "mdi2p-pencil-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(1160);
        d.sceneProperty().addListener((o, x, escena) -> {
            if (escena != null) {
                d.prefWidthProperty().bind(Bindings.min(1160, escena.widthProperty().subtract(72)));
            }
        });

        ComboBox<CompraService.Proveedor> proveedor = new ComboBox<>(FXCollections.observableArrayList(
                proveedores.stream().filter(CompraService.Proveedor::activo).toList()));
        proveedor.setConverter(Combos.de(CompraService.Proveedor::nombre));
        proveedor.setPromptText("Elige el proveedor");
        proveedor.setId("compra-proveedor");
        proveedor.setMaxWidth(Double.MAX_VALUE);
        // Proveedor nuevo sin salir de la compra.
        Button proveedorNuevo = Ui.secundario("Nuevo", "mdi2p-plus");
        proveedorNuevo.setMinWidth(Region.USE_PREF_SIZE);
        proveedorNuevo.setTooltip(new javafx.scene.control.Tooltip("Dar de alta un proveedor sin salir de la compra"));
        Runnable elegirNuevo = () -> {
            List<CompraService.Proveedor> antes = List.copyOf(proveedor.getItems());
            List<CompraService.Proveedor> ahora = a.admin().compras().proveedores().stream()
                    .filter(CompraService.Proveedor::activo).toList();
            proveedor.getItems().setAll(ahora);
            ahora.stream().filter(n -> antes.stream().noneMatch(v -> v.id().equals(n.id()))).findFirst()
                    .ifPresent(proveedor::setValue);
            proveedor.requestFocus();
        };
        proveedorNuevo.setOnAction(x -> proveedor(a, null, elegirNuevo));
        HBox.setHgrow(proveedor, Priority.ALWAYS);
        HBox proveedorConBoton = new HBox(8, proveedor, proveedorNuevo);
        proveedorConBoton.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        Formulario.Campo campoProveedor = Formulario.campo("Proveedor", proveedorConBoton);
        if (proveedor.getItems().isEmpty()) {
            campoProveedor.ayuda("Todavía no hay proveedores: pulsa «Nuevo» para dar de alta el primero.");
        } else if (proveedor.getItems().size() == 1) {
            proveedor.setValue(proveedor.getItems().getFirst()); // con uno solo no hay nada que elegir
        }
        TextField documento = new TextField();
        documento.setPromptText("Ej. Factura A-1234");
        DatePicker fechaDocumento = new DatePicker(LocalDate.now());
        fechaDocumento.setEditable(false);
        fechaDocumento.setMaxWidth(Double.MAX_VALUE);
        HBox cabecera = Formulario.fila(campoProveedor, Formulario.opcional("Nota o factura", documento),
                Formulario.campo("Fecha de la nota", fechaDocumento));

        List<ProductoCatalogo> productos = a.admin().productos().listar().stream().filter(ProductoCatalogo::sePuedeSurtir).toList();
        ComboBox<ProductoCatalogo> selector = SelectorProducto.crear(productos);
        selector.setPrefWidth(380);
        selector.setId("compra-producto");
        ComboBox<Presentacion> presentacionNueva = new ComboBox<>();
        presentacionNueva.setConverter(Combos.de(p -> Formatos.presentacion(p,
                selector.getValue() == null ? Unidad.PZA : selector.getValue().unidad())));
        presentacionNueva.setMinWidth(150); // que se lea «Bolsa 10 pzas»: junto a los botones se quedaba en «P…»
        presentacionNueva.setVisible(false);
        presentacionNueva.setManaged(false);
        Button agregar = Ui.boton("Agregar", "mdi2p-plus");
        agregar.setMinWidth(Region.USE_PREF_SIZE);
        Label errorCaptura = new Label();
        errorCaptura.getStyleClass().add("campo-error");
        errorCaptura.setGraphic(new FontIcon("mdi2a-alert-circle-outline"));
        errorCaptura.managedProperty().bind(errorCaptura.visibleProperty());
        errorCaptura.setVisible(false);

        List<Linea> lineas = new ArrayList<>();
        GridPane grid = new GridPane(10, 8);
        grid.getStyleClass().add("grid-surtido");
        for (double ancho : new double[]{220, 124, 124, 130, 104, 36}) {
            ColumnConstraints col = new ColumnConstraints();
            col.setPrefWidth(ancho);
            col.setMinWidth(Region.USE_PREF_SIZE);
            grid.getColumnConstraints().add(col);
        }
        // Que quepa sin barra horizontal, también con la letra muy grande: si no, se sale el botón de quitar.
        double[] angostas = {124, 124, 124, 118, 92, 36};
        for (int i = 0; i < angostas.length; i++) {
            grid.getColumnConstraints().get(i).setMinWidth(angostas[i]);
        }
        grid.getColumnConstraints().getFirst().setHgrow(Priority.ALWAYS);
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(250);
        scroll.getStyleClass().add("scroll-surtido");
        Label vacio = Ui.texto("Escanea o escribe cada producto de la nota y pulsa «Agregar». Después pon cuánto llegó "
                + "y cuánto costó.",
                "campo-ayuda");

        Label total = Ui.texto("$0.00", "surtido-total");
        Label numProductos = Ui.texto("Sin productos", "surtido-detalle");
        // Lo que regaló el proveedor siempre reparte el costo: solo se explica, y solo si hubo regalo.
        VBox bloqueRegalo = new VBox(8, new Separator(),
                Ui.texto("Con el regalo, lo que pagas se reparte entre todo lo que llegó: cada uno te sale más barato.", "campo-ayuda"));
        bloqueRegalo.managedProperty().bind(bloqueRegalo.visibleProperty());
        VBox resumen = new VBox(8, Ui.texto("Total a pagar al proveedor", "surtido-etiqueta"), total, numProductos,
                bloqueRegalo);
        resumen.getStyleClass().add("surtido-resumen");
        resumen.setPrefWidth(276);
        resumen.setMinWidth(226);

        Runnable[] recalcular = new Runnable[1];
        Runnable[] redibujar = new Runnable[1];
        Runnable[] alCambiarLineas = {() -> { }};
        recalcular[0] = () -> {
            long suma = 0;
            for (Linea l : lineas) {
                long importe = l.importeCentavos();
                suma += importe;
                l.importe.setText(Dinero.formatear(importe));
                l.pagada.pseudoClassStateChanged(ERROR, !l.propuesta && l.enBlanco());
                l.entra.setText(entra(l));
                String cambio = cambioDeCosto(l.ultimoCosto, l.costo.centavosOCero());
                l.cambioCosto.setText(cambio);
                l.cambioCosto.setVisible(!cambio.isEmpty());
                l.cambioCosto.setManaged(!cambio.isEmpty());
                l.cambioCosto.getStyleClass().setAll("label", cambio.startsWith("Subió") ? "texto-aviso" : "texto-exito");
            }
            bloqueRegalo.setVisible(lineas.stream().anyMatch(l -> l.bonificada().signum() > 0));
            total.setText(Dinero.formatear(suma));
            numProductos.setText(lineas.isEmpty() ? "Sin productos" : lineas.size() == 1 ? "1 producto"
                    : lineas.size() + " productos");
        };
        redibujar[0] = () -> {
            grid.getChildren().clear();
            String[] titulos = {"Producto", "Compraste", "De regalo", "Costó cada uno", "Importe", ""};
            for (int i = 0; i < titulos.length; i++) {
                Label t = new Label(titulos[i]);
                t.getStyleClass().add("grid-surtido-encabezado");
                if ("De regalo".equals(titulos[i])) {
                    t.setTooltip(new Tooltip("Lo que el proveedor te regaló. Déjalo vacío si no hubo regalo."));
                }
                grid.add(t, i, 0);
            }
            int r = 1;
            for (Linea l : lineas) {
                Button quitar = Ui.boton(null, "mdi2t-trash-can-outline", "flat", "boton-icono", "danger");
                quitar.setAccessibleText("Quitar " + l.producto.nombre());
                quitar.setTooltip(new Tooltip("Quitar de la compra"));
                quitar.setOnAction(e -> {
                    lineas.remove(l);
                    d.marcarCambios();
                    redibujar[0].run();
                });
                Label nombre = Ui.texto(l.producto.nombre(), "celda-principal");
                Label presentacion = Ui.texto(l.presentacion == null ? Formatos.seVende(l.producto.unidad())
                        : Formatos.presentacion(l.presentacion, l.producto.unidad()), "celda-secundaria");
                l.importe.getStyleClass().setAll("celda-principal");
                l.entra.getStyleClass().setAll("celda-secundaria");
                l.entra.setWrapText(true);
                grid.addRow(r++, com.cremerias.puntoventa.ui.componentes.IconoCategoria.conIcono(l.producto.categoria(), l.producto.nombre(), new VBox(1, nombre, presentacion, l.entra, caducidad(l, d))),
                        conUnidad(l.pagada, l.unidad()),
                        conUnidad(l.bonificada, l.unidad()), conCambio(l), l.importe, quitar);
            }
            vacio.setVisible(lineas.isEmpty());
            vacio.setManaged(lineas.isEmpty());
            scroll.setVisible(!lineas.isEmpty());
            scroll.setManaged(!lineas.isEmpty());
            alCambiarLineas[0].run();
            recalcular[0].run();
        };

        java.util.function.BiFunction<ProductoCatalogo, Presentacion, Linea> agregarLinea = (p, pr) -> {
            Linea l = new Linea(p, pr);
            l.pideCaducidad = a.admin().caducidades().obligatorios().contains(p.id());
            for (TextField campo : List.of(l.pagada, l.bonificada)) {
                Campos.soloNumeros(campo, l.porPeso() ? 3 : 0);
                campo.setPrefColumnCount(5);
                campo.setAlignment(Pos.CENTER_RIGHT);
                campo.setPromptText("0");
                campo.textProperty().addListener((o, x, y) -> recalcular[0].run());
            }
            l.pagada.setAccessibleText("Cantidad pagada de " + p.nombre());
            l.pagada.getStyleClass().add("compra-pagada");
            l.bonificada.getStyleClass().add("compra-bonificada");
            l.costo.getStyleClass().add("compra-costo");
            l.bonificada.setAccessibleText("Cantidad bonificada de " + p.nombre());
            l.costo.setPromptText("0.00");
            l.costo.setPrefColumnCount(7);
            l.costo.setAccessibleText("Lo que costó cada uno de " + p.nombre());
            l.costo.textProperty().addListener((o, x, y) -> recalcular[0].run());
            // Propuesta: el costo de la última compra de este producto en esta presentación (casi siempre se repite).
            // Al corregir no se compara con la compra que está mal: «Bajó 90 %» asustaría justo por arreglarla.
            a.admin().compras().ultimoCosto(p.id(), pr == null ? null : pr.id(), mala == null ? null : mala.id())
                    .or(() -> mala != null ? Optional.empty()
                            : a.admin().compras().costoEnAlmacen(p.id(), pr == null ? BigDecimal.ONE : pr.factor())).ifPresent(costo -> {
                l.ultimoCosto = costo;
                l.costo.setCentavos(costo);
                l.costo.setTooltip(new Tooltip("Propuesto: el costo de la última compra. Cámbialo si subió o bajó."));
            });
            if (proveedor.getValue() == null) {
                a.admin().compras().ultimoProveedor(p.id()).flatMap(id -> proveedor.getItems().stream()
                        .filter(x -> x.id().equals(id)).findFirst()).ifPresent(x -> {
                            proveedor.setValue(x);
                            campoProveedor.ayuda("La última vez se le compró a " + x.nombre() + ". Cámbialo si es otro.");
                        });
            }
            lineas.add(l);
            return l;
        };
        Runnable accionAgregar = () -> {
            errorCaptura.setVisible(false);
            ProductoCatalogo p = SelectorProducto.valor(selector);
            if (p == null) {
                errorCaptura.setText(SelectorProducto.falta(selector));
                errorCaptura.setVisible(true);
                selector.requestFocus();
                return;
            }
            Presentacion pr = presentacionNueva.isVisible() ? presentacionNueva.getValue() : null;
            boolean repetida = lineas.stream().anyMatch(l -> l.producto.id().equals(p.id())
                    && (l.presentacion == null ? pr == null : pr != null && l.presentacion.id().equals(pr.id())));
            if (repetida) {
                // Ya está: se lleva a su cantidad y el buscador queda libre (antes estorbaba para registrar).
                selector.getEditor().clear();
                selector.setValue(null);
                errorCaptura.setText(p.nombre() + " ya está en la compra: cambia aquí cuánto llegó.");
                errorCaptura.setVisible(true);
                lineas.stream().filter(l -> l.producto.id().equals(p.id()) && (l.presentacion == null ? pr == null
                        : pr != null && l.presentacion.id().equals(pr.id()))).findFirst()
                        .ifPresent(l -> Platform.runLater(l.pagada::requestFocus));
                return;
            }
            Linea l = agregarLinea.apply(p, pr);
            d.marcarCambios();
            redibujar[0].run();
            selector.getEditor().clear();
            selector.setValue(null);
            Platform.runLater(l.pagada::requestFocus);
        };
        agregar.setOnAction(e -> accionAgregar.run());
        selector.valueProperty().addListener((o, x, p) -> {
            errorCaptura.setVisible(false);
            List<Presentacion> activas = p == null ? List.of()
                    : p.presentaciones().stream().filter(Presentacion::activo).toList();
            boolean varias = activas.size() > 1;
            presentacionNueva.setVisible(varias);
            presentacionNueva.setManaged(varias);
            Presentacion escaneada = SelectorProducto.presentacionEscaneada(selector);
            if (varias) {
                presentacionNueva.setItems(FXCollections.observableArrayList(activas));
                presentacionNueva.setValue(escaneada != null && activas.contains(escaneada) ? escaneada
                        : activas.contains(p.principal()) ? p.principal() : activas.getFirst());
            }
            // Con el lector la presentación ya se sabe por el código: se agrega directo y se pasa a la cantidad.
            if (escaneada != null) {
                Platform.runLater(() -> {
                    if (selector.getValue() != null) {
                        accionAgregar.run();
                    }
                });
            }
        });
        // Enter con la lista abierta: ya eligió el producto (o dice por qué no). Si viene en varias
        // presentaciones, primero se confirma cuál.
        selector.getEditor().setOnAction(e -> {
            boolean escrito = !selector.getEditor().getText().isBlank();
            if (SelectorProducto.valor(selector) == null ? escrito : !presentacionNueva.isVisible()) {
                accionAgregar.run();
            }
        });

        // Elegido con Enter en la lista: se agrega sin pedir otro Enter (la cantidad se escribía encima del nombre).
        selector.addEventFilter(javafx.scene.input.KeyEvent.KEY_RELEASED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER) {
                Platform.runLater(() -> {
                    if (selector.getValue() == null || selector.isShowing()) {
                        return;
                    }
                    if (presentacionNueva.isVisible()) {
                        presentacionNueva.requestFocus(); // viene en varias: otro Enter confirma cuál
                    } else {
                        accionAgregar.run();
                    }
                });
            }
        });
        presentacionNueva.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER && !presentacionNueva.isShowing()) {
                e.consume();
                accionAgregar.run();
            }
        });

        TextField notas = new TextField();
        notas.setPromptText("Notas de la compra (opcional)");
        // Producto que todavía no existe: se da de alta aquí mismo y queda elegido.
        Button productoNuevo = Ui.secundario("Producto nuevo", "mdi2p-plus-box-outline");
        productoNuevo.setMinWidth(Region.USE_PREF_SIZE);
        productoNuevo.setTooltip(new javafx.scene.control.Tooltip("Dar de alta un producto sin salir de la compra"));
        productoNuevo.setOnAction(x -> {
            // Lo que se escribió sin encontrarlo ya es su nombre (o su código de barras).
            DialogoProducto.nuevoSinSalir(a, selector.getValue() == null ? selector.getEditor().getText() : null, () -> {
                List<ProductoCatalogo> yaEstaban = SelectorProducto.todos(selector);
                a.admin().productos().listar().stream().filter(ProductoCatalogo::sePuedeSurtir)
                        .filter(n -> yaEstaban.stream().noneMatch(v -> v.id().equals(n.id())))
                        .findFirst().ifPresent(n -> SelectorProducto.agregarYElegir(selector, n));
            });
        });
        // Lo que quita más pasos: que la factura llene la compra, o repetir lo de la última vez.
        Button leerFactura = Ui.secundario("Leer factura", "mdi2f-file-document-outline");
        leerFactura.setMinWidth(Region.USE_PREF_SIZE);
        leerFactura.setTooltip(new Tooltip("Elige el XML de la factura del proveedor y la compra se llena sola"));
        VBox porDecir = new VBox(8);
        porDecir.getStyleClass().add("surtido-captura");
        porDecir.managedProperty().bind(porDecir.visibleProperty());
        porDecir.setVisible(false);
        String[] rfcLeido = {null};
        java.util.function.Consumer<FacturaXml.Factura> llenar = factura -> {
            rfcLeido[0] = factura.rfc();
            CompraService.Proveedor suyo = proveedor.getItems().stream()
                    .filter(p -> factura.rfc() != null && factura.rfc().equalsIgnoreCase(p.rfc())).findFirst()
                    .or(() -> proveedor.getItems().stream().filter(p -> factura.emisor() != null
                            && Texto.normalizar(p.nombre()).equals(Texto.normalizar(factura.emisor()))).findFirst())
                    .orElse(null);
            proveedor.setValue(suyo);
            documento.setText(factura.numero() == null ? null : "Factura " + factura.numero());
            if (factura.fecha() != null) {
                fechaDocumento.setValue(factura.fecha());
            }
            lineas.clear();
            porDecir.getChildren().clear();
            java.util.function.BiFunction<ProductoDeFactura, String, Linea> poner = (r, huella) -> {
                Linea l = agregarLinea.apply(r.producto(), r.presentacion());
                l.huella = huella;
                if (r.cantidad() != null) {
                    l.pagada.setText(r.cantidad().stripTrailingZeros().toPlainString());
                }
                if (r.costoCentavos() != null) {
                    l.costo.setCentavos(r.costoCentavos());
                    l.costo.setTooltip(new Tooltip("Lo que dice la factura, con impuestos y descuentos."));
                    if (r.cantidad() != null) {
                        l.importeFactura = r.importeCentavos();
                        l.pagadaFactura = r.cantidad();
                        l.costoFactura = r.costoCentavos();
                    }
                }
                return l;
            };
            for (FacturaXml.Concepto c : factura.conceptos()) {
                String huella = ProductoDeFactura.huella(factura.rfc(), c);
                Optional<ProductoDeFactura> es = a.ctx().preferencias().productoDeFactura(huella)
                        .flatMap(id -> SelectorProducto.todos(selector).stream().filter(p -> p.id().equals(id)).findFirst())
                        .map(p -> ProductoDeFactura.de(c, p))
                        .or(() -> ProductoDeFactura.encontrar(c, SelectorProducto.todos(selector)));
                if (es.isPresent()) {
                    poner.apply(es.get(), null).claveSat = c.claveSat();
                } else {
                    porDecir.getChildren().add(preguntar(a, c, SelectorProducto.todos(selector), (p, fila) -> {
                        porDecir.getChildren().remove(fila);
                        porDecir.setVisible(porDecir.getChildren().size() > 1);
                        if (p != null) {
                            poner.apply(ProductoDeFactura.de(c, p), huella).claveSat = c.claveSat();
                            redibujar[0].run();
                        }
                    }));
                }
            }
            int faltan = porDecir.getChildren().size();
            porDecir.setVisible(faltan > 0);
            if (faltan > 0) {
                porDecir.getChildren().addFirst(Ui.texto((faltan == 1 ? "Dinos qué producto es este renglón"
                        : "Dinos qué producto es cada uno de estos " + faltan + " renglones")
                        + " de la factura. Solo se pregunta la primera vez.", "campo-ayuda"));
            }
            d.marcarCambios();
            redibujar[0].run();
            if (!factura.enPesos()) {
                d.mostrarError("La factura está en " + factura.moneda() + ": revisa los costos, aquí van en pesos.");
            }
            if (suyo == null) {
                proveedor(a, null, factura.emisor(), factura.rfc(), elegirNuevo);
            }
        };
        leerFactura.setOnAction(x -> elegirFactura(d, factura -> {
            if (lineas.stream().allMatch(Linea::enBlanco)) {
                llenar.accept(factura);
            } else {
                com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(a.dialogos(),
                        "¿Cambiar lo que ya escribiste?", "La lista de productos se reemplaza por la de la factura.",
                        "Usar la factura", false, () -> llenar.accept(factura));
            }
        }));
        Button repetir = Ui.secundario("", "mdi2h-history");
        repetir.managedProperty().bind(repetir.visibleProperty());
        repetir.setVisible(false);
        Runnable ofrecerRepetir = () -> {
            List<CompraService.Comprado> antes = proveedor.getValue() == null || !lineas.isEmpty() ? List.of()
                    : a.admin().compras().ultimaCompra(proveedor.getValue().id()).stream()
                    .filter(x -> SelectorProducto.todos(selector).stream().anyMatch(p -> p.id().equals(x.productoId()))).toList();
            repetir.setVisible(!antes.isEmpty());
            repetir.setText("Poner lo de su última compra (" + Texto.plural(antes.size(), "producto", "productos") + ")");
            repetir.setOnAction(x -> {
                for (CompraService.Comprado c : antes) {
                    ProductoCatalogo p = SelectorProducto.todos(selector).stream()
                            .filter(y -> y.id().equals(c.productoId())).findFirst().orElseThrow();
                    Linea l = agregarLinea.apply(p, p.presentaciones().stream()
                            .filter(y -> y.activo() && y.id().equals(c.presentacionId())).findFirst().orElse(null));
                    l.propuesta = true;
                }
                d.marcarCambios();
                redibujar[0].run();
                Platform.runLater(lineas.getFirst().pagada::requestFocus);
            });
        };
        repetir.setTooltip(new Tooltip("Con su último costo. Escribe cuánto llegó; lo que dejes vacío no se registra."));
        proveedor.valueProperty().addListener((o, x, y) -> ofrecerRepetir.run());

        HBox captura = new HBox(8, selector, presentacionNueva, agregar, productoNuevo, leerFactura);
        captura.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(selector, Priority.ALWAYS);
        // Con la letra grande no cabe todo en un renglón: el buscador es lo que más se usa, los otros dos bajan.
        HBox aparte = new HBox(8);
        aparte.managedProperty().bind(aparte.visibleProperty());
        aparte.setVisible(false);
        captura.widthProperty().addListener((o, x, y) -> {
            boolean bajan = y.doubleValue() < CAPTURA_COMPLETA;
            if (bajan != aparte.isVisible()) {
                Platform.runLater(() -> {
                    (bajan ? captura : aparte).getChildren().removeAll(productoNuevo, leerFactura);
                    (bajan ? aparte : captura).getChildren().addAll(productoNuevo, leerFactura);
                    aparte.setVisible(bajan);
                });
            }
        });
        VBox bloqueCaptura = new VBox(6, captura, aparte, errorCaptura);
        bloqueCaptura.getStyleClass().add("surtido-captura");
        VBox izquierda = new VBox(12, cabecera, bloqueCaptura, porDecir, repetir, vacio, scroll, notas);
        HBox.setHgrow(izquierda, Priority.ALWAYS);
        izquierda.setMinWidth(0);
        d.setContenido(Dialogo.conResumen(izquierda, resumen, 1200));
        for (ProductoCatalogo p : iniciales) {
            // La misma presentación que propone el selector: la principal, si se vende en varias.
            List<Presentacion> activas = p.presentaciones().stream().filter(Presentacion::activo).toList();
            agregarLinea.apply(p, activas.size() <= 1 ? null
                    : activas.contains(p.principal()) ? p.principal() : activas.getFirst());
        }
        if (corrige != null) {
            llenar(corrige, a.admin().productos().listar(), proveedor, documento, fechaDocumento, notas, agregarLinea);
        }
        java.util.function.Supplier<List<Object>> loEscrito = () -> {
            List<Object> todo = new ArrayList<>(java.util.Arrays.asList(proveedor.getValue(), documento.getText(),
                    fechaDocumento.getValue(), notas.getText()));
            lineas.forEach(l -> todo.addAll(java.util.Arrays.asList(l.producto.id(), l.presentacion == null ? "" : l.presentacion.id(),
                    l.pagada().stripTrailingZeros(), l.bonificada().stripTrailingZeros(), l.costo.centavosOCero(), l.caduca.getValue())));
            return todo;
        };
        List<Object> comoEstaba = loEscrito.get();
        alCambiarLineas[0] = ofrecerRepetir;
        redibujar[0].run();

        // Un costo con un cero de más (o de menos) se guarda sin que nadie lo note y descuadra los precios:
        // si cambió mucho contra la última compra, se pregunta una vez.
        String[] costosRevisados = {null};
        String[] cantidadesRevisadas = {null};
        String[] documentoRevisado = {null};
        Runnable registrar = () -> {
            if (proveedor.getValue() == null) {
                campoProveedor.setError("Elige el proveedor.");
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
                d.mostrarError("Agrega al menos un producto a la compra.");
                return;
            }
            if (porDecir.isVisible()) {
                d.mostrarError("Falta decir qué producto son los renglones de la factura que se ven arriba. "
                        + "Si alguno no lo vas a registrar, quítalo con su «×».");
                return;
            }
            if (lineas.stream().allMatch(Linea::enBlanco)) {
                d.mostrarError("Escribe cuánto llegó de cada producto.");
                lineas.getFirst().pagada.requestFocus();
                return;
            }
            if (mala != null && loEscrito.get().equals(comoEstaba)) {
                d.mostrarError("Todavía no has cambiado nada.");
                return;
            }
            // De lo que se puso al repetir la última compra, lo que quedó en blanco esta vez no llegó.
            List<Linea> llegaron = lineas.stream().filter(l -> !l.propuesta || !l.enBlanco()).toList();
            for (Linea l : llegaron) {
                if (l.enBlanco()) {
                    d.mostrarError("Escribe cuánto llegó de " + l.producto.nombre() + ".");
                    l.pagada.requestFocus();
                    return;
                }
                if (l.pagada().signum() > 0 && (l.costo.getText() == null || l.costo.getText().isBlank())) {
                    d.mostrarError("Escribe el costo de " + l.producto.nombre() + " (puede ser 0).");
                    l.costo.requestFocus();
                    return;
                }
            }
            for (Linea l : llegaron) {
                if (l.pideCaducidad && l.caduca.getValue() == null) {
                    d.mostrarError("Falta cuándo caduca " + l.producto.nombre() + ".");
                    l.caduca.requestFocus();
                    return;
                }
                if (l.caduca.getValue() != null && l.caduca.getValue().isBefore(LocalDate.now())) {
                    d.mostrarError(l.producto.nombre() + ": esa fecha ya pasó. Revisa cuándo caduca.");
                    l.caduca.requestFocus();
                    return;
                }
            }
            String cantidades = llegaron.stream().map(l -> l.pagada.getText() + "+" + l.bonificada.getText())
                    .collect(java.util.stream.Collectors.joining(","));
            if (!cantidades.equals(cantidadesRevisadas[0])) {
                for (Linea l : llegaron) {
                    BigDecimal base = l.base(l.pagada().add(l.bonificada()));
                    if (base.compareTo(MUCHO) > 0) {
                        cantidadesRevisadas[0] = cantidades;
                        d.mostrarError("¿De verdad llegaron " + Cantidades.formatear(l.producto.unidad(), base) + " de "
                                + l.producto.nombre() + "? Si es correcto, pulsa «" + boton + "» otra vez.");
                        l.pagada.requestFocus();
                        return;
                    }
                }
            }
            String firma = lineas.stream().map(l -> l.producto.id() + ":" + l.costo.centavosOCero())
                    .collect(java.util.stream.Collectors.joining(","));
            if (!firma.equals(costosRevisados[0])) {
                for (Linea l : lineas) {
                    long nuevo = l.costo.centavosOCero();
                    Long antes = l.ultimoCosto;
                    if (antes == null || antes <= 0 || nuevo <= 0) {
                        continue;
                    }
                    if (nuevo >= antes * 3 || nuevo * 3 <= antes) {
                        costosRevisados[0] = firma;
                        d.mostrarError("¿Está bien el costo de " + l.producto.nombre() + "? Pusiste "
                                + Dinero.formatear(nuevo) + " y la última vez fue " + Dinero.formatear(antes)
                                + (nuevo > antes ? " (más del triple)." : " (menos de la tercera parte).")
                                + " Si es correcto, pulsa «" + boton + "» otra vez.");
                        l.costo.requestFocus();
                        return;
                    }
                }
            }
            CompraService.Proveedor elegido = proveedor.getValue();
            String doc = documento.getText();
            String notaRevisada = elegido.id() + ":" + doc;
            if (!notaRevisada.equals(documentoRevisado[0])) {
                Optional<CompraService.Resumen> repetida = a.admin().compras().conDocumento(elegido.id(), doc);
                if (repetida.isPresent() && (mala == null || !repetida.get().id().equals(mala.id()))) {
                    documentoRevisado[0] = notaRevisada;
                    d.mostrarError("«" + doc.strip() + "» de " + elegido.nombre() + " ya está registrada (folio "
                            + repetida.get().folio() + ", " + Formatos.fechaHora(repetida.get().fecha())
                            + "). Si es otra compra, pulsa «" + boton + "» otra vez.");
                    return;
                }
            }
            LocalDate fecha = fechaDocumento.getValue();
            String textoNotas = notas.getText();
            List<CompraService.Linea> datos = llegaron.stream().map(Linea::aRegistrar).toList();
            d.enviar(() -> mala == null
                            ? a.admin().compras().registrar(compraId, elegido, doc, fecha, datos, textoNotas, a.usuario())
                            : a.admin().compras().corregir(mala.id(), compraId, elegido, doc, fecha, datos, textoNotas, a.usuario()),
                    detalle -> {
                        d.cerrar();
                        // Un proveedor sin RFC se queda con el de su factura: la siguiente ya lo reconoce sola.
                        if (rfcLeido[0] != null && (elegido.rfc() == null || elegido.rfc().isBlank())) {
                            Cargador.ejecutar(() -> a.admin().compras().guardarProveedor(elegido.id(), elegido.nombre(),
                                    rfcLeido[0], elegido.telefono(), elegido.contacto(), elegido.notas(), a.usuario()),
                                    x -> { }, e -> { });
                        }
                        llegaron.stream().filter(l -> l.huella != null).forEach(l ->
                                a.ctx().preferencias().recordarProductoDeFactura(l.huella, l.producto.id()));
                        a.avisos().exito((mala == null ? "Compra registrada" : "Compra corregida") + " · Folio " + detalle.resumen().folio() + " · "
                                + Dinero.formatear(detalle.resumen().totalCentavos()));
                        a.refrescarContadores().run();
                        alTerminar.run();
                        if (decirQueSigue) {
                            SiguientePaso.trasCompra(a, datos.stream().collect(java.util.stream.Collectors.toMap(
                                    l -> l.producto().id(), l -> l.presentacion() == null ? l.cantidadPagada().add(l.cantidadBonificada())
                                            : l.cantidadPagada().add(l.cantidadBonificada()).multiply(l.presentacion().factor()),
                                    java.math.BigDecimal::add)));
                        }
                    });
        };
        proveedor.valueProperty().addListener((o, x, y) -> {
            campoProveedor.setError(null);
            campoProveedor.ayuda(null);
        });
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.separarBotones();
        d.agregarBoton(boton, "mdi2c-check", registrar, "accent", "large");
        d.setAlCancelar(d::cerrar);
        // Enter avanza como en una hoja: producto → Agregar → cuánto compraste → cuánto costó → el siguiente que falte, o
        // otro producto. El regalo se brinca (se llega con Tab o un clic): casi nunca hay, y quien seguía escribiendo el
        // costo metía 940 piezas regaladas sin darse cuenta. Registrar la compra siempre es con el botón (nunca por un Enter de más).
        d.setAlConfirmar(() -> {
            javafx.scene.Node foco = d.getScene() == null ? null : d.getScene().getFocusOwner();
            if (foco == selector.getEditor() || foco == selector || foco == presentacionNueva || foco == agregar) {
                boolean yaElegido = selector.getValue() != null;
                if (SelectorProducto.valor(selector) == null) {
                    if (!selector.getEditor().getText().isBlank()) {
                        accionAgregar.run(); // dice qué falta
                    }
                } else if (yaElegido || !presentacionNueva.isVisible()) {
                    accionAgregar.run();
                } else {
                    presentacionNueva.requestFocus();
                }
                return;
            }
            for (Linea l : lineas) {
                if (foco == l.pagada && l.enBlanco()) {
                    return; // falta cuánto llegó: si brincara al costo, ahí se escribiría la cantidad
                }
                if (foco == l.pagada || foco == l.bonificada) {
                    l.costo.requestFocus();
                    return;
                }
                if (foco == l.costo) {
                    lineas.stream().skip(lineas.indexOf(l) + 1L).filter(Linea::enBlanco).findFirst()
                            .ifPresentOrElse(x -> x.pagada.requestFocus(), selector::requestFocus);
                    return;
                }
            }
            selector.requestFocus();
        });
        d.setAlEscanear(codigo -> SelectorProducto.leer(selector, codigo));
        d.setFocoInicial(!proveedor.getItems().isEmpty() && proveedor.getValue() == null ? proveedor
                : lineas.isEmpty() ? selector : lineas.getFirst().pagada);
        d.vigilarCambios(proveedor, documento, fechaDocumento, notas);
        a.dialogos().mostrar(d);
    }

    /** Pone en la ventana lo que decía la compra que se va a corregir. */
    private static void llenar(CompraService.ParaCorregir corrige, List<ProductoCatalogo> productos,
                               ComboBox<CompraService.Proveedor> proveedor, TextField documento, DatePicker fechaDocumento,
                               TextField notas, java.util.function.BiFunction<ProductoCatalogo, Presentacion, Linea> agregarLinea) {
        CompraService.Resumen r = corrige.detalle().resumen();
        if (proveedor.getItems().stream().noneMatch(p -> p.id().equals(r.proveedorId()))) {
            // Lo deshabilitaron después: la compra sigue siendo suya.
            proveedor.getItems().add(new CompraService.Proveedor(r.proveedorId(), r.proveedor(), null, null, null, null, false));
        }
        proveedor.setValue(proveedor.getItems().stream().filter(p -> p.id().equals(r.proveedorId())).findFirst().orElse(null));
        documento.setText(r.documento());
        fechaDocumento.setValue(r.fechaDocumento());
        notas.setText(corrige.detalle().notas());
        for (CompraService.DetalleLinea x : corrige.detalle().lineas()) {
            ProductoCatalogo p = productos.stream().filter(y -> y.id().equals(x.productoId())).findFirst().orElse(null);
            if (p == null) {
                continue;
            }
            Presentacion como = p.presentaciones().stream().filter(y -> y.id().equals(x.presentacionId())
                    && y.factor().compareTo(x.factor()) == 0).findFirst().orElse(null);
            Linea l = agregarLinea.apply(p, como);
            // Si la caja de 12 ya se quitó o ahora trae 10, se abre por piezas: 5 cajas son 60, no 5.
            BigDecimal veces = como == null ? x.factor() : BigDecimal.ONE;
            BigDecimal pagada = x.cantidadPagada().multiply(veces);
            long costo = BigDecimal.valueOf(x.costoUnitarioCentavos()).divide(veces, 0, java.math.RoundingMode.HALF_UP).longValue();
            l.pagada.setText(pagada.stripTrailingZeros().toPlainString());
            if (x.cantidadBonificada().signum() > 0) {
                l.bonificada.setText(x.cantidadBonificada().multiply(veces).stripTrailingZeros().toPlainString());
            }
            l.costo.setCentavos(costo);
            l.costo.setTooltip(null);
            l.importeFactura = x.importeCentavos(); // mientras no se cambie ese renglón, su importe no se mueve ni un centavo
            l.pagadaFactura = pagada;
            l.costoFactura = costo;
            l.caduca.setValue(corrige.caducidades().get(x.loteId()));
        }
    }

    private static void elegirFactura(Dialogo d, java.util.function.Consumer<FacturaXml.Factura> alLeer) {
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Elige la factura del proveedor");
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("Factura (XML)", "*.xml", "*.XML"));
        java.io.File descargas = new java.io.File(System.getProperty("user.home"), "Downloads");
        if (descargas.isDirectory()) {
            fc.setInitialDirectory(descargas); // casi siempre llega por correo o WhatsApp
        }
        java.io.File archivo = fc.showOpenDialog(d.getScene().getWindow());
        if (archivo != null) {
            leerFactura(d, archivo.toPath(), alLeer);
        }
    }

    private static void leerFactura(Dialogo d, java.nio.file.Path archivo,
                                    java.util.function.Consumer<FacturaXml.Factura> alLeer) {
        Cargador.ejecutar(() -> FacturaXml.leer(archivo), alLeer, e -> d.mostrarError(e instanceof IllegalArgumentException
                ? e.getMessage() : "No se pudo abrir ese archivo."));
    }

    /** Un renglón de la factura que no se sabe qué producto es: se elige de la lista, se da de alta o se quita. */
    private static HBox preguntar(AdminContexto a, FacturaXml.Concepto c, List<ProductoCatalogo> productos,
                                  java.util.function.BiConsumer<ProductoCatalogo, HBox> alDecidir) {
        Label que = Ui.texto(c.descripcion() == null ? "Sin nombre" : c.descripcion(), "celda-principal");
        que.setWrapText(true);
        Label cuanto = Ui.texto((c.cantidad() == null ? "" : c.cantidad().stripTrailingZeros().toPlainString())
                + (c.costoCentavos() == null ? "" : " × " + Dinero.formatear(c.costoCentavos())), "celda-secundaria");
        VBox textos = new VBox(1, que, cuanto);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        ComboBox<ProductoCatalogo> cual = SelectorProducto.crear(productos);
        cual.setPromptText("¿Qué producto es?");
        cual.setPrefWidth(260);
        Button nuevo = Ui.secundario("Es nuevo", "mdi2p-plus");
        nuevo.setMinWidth(Region.USE_PREF_SIZE);
        nuevo.setTooltip(new Tooltip("Darlo de alta sin salir de la compra"));
        Button quitar = Ui.boton(null, "mdi2c-close", "flat", "boton-icono");
        quitar.setAccessibleText("No registrar " + c.descripcion());
        quitar.setTooltip(new Tooltip("No registrar este renglón"));
        HBox fila = new HBox(8, textos, cual, nuevo, quitar);
        fila.setAlignment(Pos.CENTER_LEFT);
        cual.valueProperty().addListener((o, x, p) -> {
            if (p != null) {
                Platform.runLater(() -> alDecidir.accept(p, fila));
            }
        });
        nuevo.setOnAction(e -> DialogoProducto.nuevoSinSalir(a, c.descripcion(), () ->
                a.admin().productos().listar().stream().filter(ProductoCatalogo::sePuedeSurtir)
                        .filter(n -> productos.stream().noneMatch(v -> v.id().equals(n.id()))).findFirst().ifPresent(n -> {
                            productos.add(n);
                            alDecidir.accept(n, fila);
                        })));
        quitar.setOnAction(e -> alDecidir.accept(null, fila));
        return fila;
    }

    /** Lo que entra al almacén y a qué costo (lo regalado reparte lo pagado). */
    private static String entra(Linea l) {
        BigDecimal pagada = l.base(l.pagada());
        BigDecimal bonificada = l.base(l.bonificada());
        BigDecimal recibida = pagada.add(bonificada);
        if (recibida.signum() <= 0) {
            return "—";
        }
        Unidad u = l.producto.unidad();
        String sufijo = Formatos.porUnidad(u);
        long importe = l.importeCentavos();
        return "Entran " + Cantidades.formatear(u, recibida) + " a " + Dinero.formatear(costoPor(importe, recibida)) + sufijo;
    }

    /** Si la fecha es opcional no ocupa lugar hasta que se pide; si el producto siempre la lleva, ya sale a la vista. */
    private static Node caducidad(Linea l, Dialogo d) {
        l.caduca.setEditable(false);
        l.caduca.setPromptText(l.pideCaducidad ? "¿Cuándo caduca?" : "Fecha");
        l.caduca.setPrefWidth(200);
        l.caduca.setAccessibleText("Cuándo caduca " + l.producto.nombre());
        javafx.scene.control.Hyperlink anotar = new javafx.scene.control.Hyperlink("Anotar caducidad");
        anotar.setWrapText(true);
        anotar.setAccessibleText("Anotar caducidad de " + l.producto.nombre());
        VBox caja = new VBox(l.caduca.getValue() == null && !l.pideCaducidad ? anotar : l.caduca);
        anotar.setOnAction(e -> {
            caja.getChildren().setAll(l.caduca);
            d.marcarCambios();
            l.caduca.requestFocus();
            // Ya acomodado en su lugar: si no, el calendario salía en otra parte.
            javafx.application.Platform.runLater(l.caduca::show);
        });
        return caja;
    }

    private static VBox conCambio(Linea l) {
        VBox caja = new VBox(2, l.costo, l.cambioCosto);
        l.cambioCosto.setMinHeight(Region.USE_PREF_SIZE);
        caja.setAlignment(Pos.CENTER_LEFT);
        return caja;
    }

    /** Cuánto cambió contra la última compra; vacío si es igual, no se ha escrito o es la primera. */
    static String cambioDeCosto(Long antes, long ahora) {
        if (antes == null || antes <= 0 || ahora <= 0 || antes == ahora) {
            return "";
        }
        long porcentaje = Math.round(Math.abs(ahora - antes) * 100.0 / antes);
        return (ahora > antes ? "Subió " : "Bajó ") + (porcentaje == 0 ? Dinero.formatear(Math.abs(ahora - antes))
                : porcentaje + " %") + "\nAntes " + Dinero.formatear(antes);
    }

    private static long costoPor(long importe, BigDecimal cantidad) {
        return cantidad.signum() <= 0 ? 0 : BigDecimal.valueOf(importe).divide(cantidad, 0, RoundingMode.HALF_UP).longValue();
    }

    private static Node conUnidad(TextField campo, String unidad) {
        Label u = new Label(unidad);
        u.getStyleClass().add("unidad-campo");
        u.setMinWidth(Region.USE_PREF_SIZE);
        HBox h = new HBox(6, campo, u);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    private static BigDecimal numero(String texto) {
        if (texto == null || texto.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(texto.strip());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    /** Alta o edición de un proveedor. */
    static void proveedor(AdminContexto a, CompraService.Proveedor p, Runnable alGuardar) {
        proveedor(a, p, null, null, alGuardar);
    }

    /** Con el nombre y el RFC que trae su factura ya escritos. */
    private static void proveedor(AdminContexto a, CompraService.Proveedor p, String nombreFactura, String rfcFactura,
                                  Runnable alGuardar) {
        boolean nuevo = p == null;
        Dialogo d = new Dialogo(nuevo ? "Nuevo proveedor" : "Editar proveedor", nuevo ? null : p.nombre(),
                "mdi2t-truck-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(540);
        TextField nombre = new TextField();
        nombre.setPromptText("Ej. Lácteos de la Sierra");
        nombre.setId("proveedor-nombre");
        Formulario.Campo campoNombre = Formulario.campo("Nombre", nombre);
        TextField rfc = new TextField();
        TextField telefono = new TextField();
        TextField contacto = new TextField();
        contacto.setPromptText("Persona con quien se trata");
        TextField notas = new TextField();
        if (p == null) {
            nombre.setText(nombreFactura);
            rfc.setText(rfcFactura);
        } else {
            nombre.setText(p.nombre());
            rfc.setText(p.rfc());
            telefono.setText(p.telefono());
            contacto.setText(p.contacto());
            notas.setText(p.notas());
        }
        nombre.textProperty().addListener((o, x, y) -> campoNombre.setError(null));
        com.cremerias.puntoventa.ui.componentes.NombreParecido.vigilar(nombre, campoNombre,
                () -> a.admin().compras().proveedores().stream().map(x -> x.nombre()).toList(),
                nuevo ? null : p.nombre(), "un proveedor");
        d.setContenido(campoNombre, Formulario.fila(Formulario.opcional("RFC", rfc), Formulario.opcional("Teléfono", telefono)),
                Formulario.opcional("Contacto", contacto), Formulario.opcional("Notas", notas));
        Runnable guardar = () -> {
            if (nombre.getText() == null || nombre.getText().isBlank()) {
                campoNombre.setError("Escribe el nombre del proveedor.");
                return;
            }
            String id = p == null ? null : p.id();
            String n = nombre.getText();
            String r = rfc.getText();
            String t = telefono.getText();
            String c = contacto.getText();
            String no = notas.getText();
            a.guardar(d, nuevo ? "Proveedor agregado: " + n.strip() : "Proveedor actualizado",
                    () -> a.admin().compras().guardarProveedor(id, n, r, t, c, no, a.usuario()), alGuardar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton(nuevo ? "Agregar proveedor" : "Guardar cambios", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(nombre);
        d.vigilarCambios(nombre, rfc, telefono, contacto, notas);
        a.dialogos().mostrar(d);
    }

    /** Cantidad capturada (gramos o piezas) en unidad base; vacío si no es válida. */
    static Optional<BigDecimal> base(ProductoCatalogo p, String texto) {
        return Cantidades.desdeCaptura(p.unidad(), texto).filter(c -> c.signum() > 0);
    }
}
