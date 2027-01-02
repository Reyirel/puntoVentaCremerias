package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.AjusteService;
import com.cremerias.puntoventa.service.ReconciliacionService;
import com.cremerias.puntoventa.service.TransformacionService;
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
import com.cremerias.puntoventa.ui.componentes.Pestanas;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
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
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Ajustes de inventario con motivo y documento, transformaciones de un producto en otro y la
 * aviso de lo que se vendió de más (dos cajas sin conexión con las mismas últimas piezas).
 */
public class AjustesPagina extends Pagina {

    private static final Sucursal TODAS = new Sucursal(null, "", "Todos los lugares", null, null, true, false);

    private enum Direccion { ENTRA, SALE }

    private final Cargador carga = new Cargador();
    private ToggleButton pestanaAjustes;
    private ToggleButton pestanaTransformaciones;
    private Button principal;
    private DatePicker desde;
    private DatePicker hasta;
    private HBox periodo;
    private BarraHerramientas barraAjustes;
    private ComboBox<Sucursal> ubicacion;
    private TablaDatos<AjusteService.Ajuste> ajustes;
    private ResumenMetricas.Metrica metricaPerdida;
    private ResumenMetricas.Metrica metricaSobrante;
    private BarraHerramientas barraTransformaciones;
    private TablaDatos<TransformacionService.Transformacion> transformaciones;
    private VBox porContar;
    private List<Sucursal> ubicaciones = List.of();
    private List<ProductoCatalogo> productos = List.of();
    public AjustesPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Ajustes de inventario";
    }

    @Override
    public TextField busqueda() {
        return pestanaAjustes.isSelected() ? barraAjustes.campoBusqueda()
                : pestanaTransformaciones.isSelected() ? barraTransformaciones.campoBusqueda() : null;
    }

    @Override
    protected Node construir() {
        principal = Ui.principal("Nuevo ajuste", "mdi2p-plus");
        principal.setOnAction(e -> {
            if (pestanaTransformaciones.isSelected()) {
                transformar();
            } else {
                ajustar(null, null, null);
            }
        });
        principal.managedProperty().bind(principal.visibleProperty());
        Button hoy = Ui.boton("Qué contar hoy", "mdi2c-clipboard-check-outline");
        hoy.setOnAction(e -> DialogoConteo.deHoy(a, this::cargar));
        VBox pagina = Ui.pagina("Ajustes de inventario",
                "Corrige existencias con su motivo o convierte un producto en otro.", hoy, principal);
        Pestanas pestanas = new Pestanas();
        pestanaAjustes = pestanas.agregar("Ajustes");
        pestanaTransformaciones = pestanas.agregar("Convertir productos");

        desde = new DatePicker(LocalDate.now().minusDays(29));
        hasta = new DatePicker(LocalDate.now());
        for (DatePicker p : List.of(desde, hasta)) {
            p.setEditable(false);
            p.setPrefWidth(150);
            p.valueProperty().addListener((o, x, y) -> cargar());
        }
        Label del = new Label("Del");
        del.getStyleClass().add("etiqueta-filtro");
        Label al = new Label("al");
        al.getStyleClass().add("etiqueta-filtro");
        periodo = com.cremerias.puntoventa.ui.componentes.AtajosPeriodo.fila(del, desde, al, hasta);
        periodo.setAlignment(Pos.CENTER_LEFT);

        VBox vistaAjustes = construirAjustes();
        VBox vistaTransformaciones = construirTransformaciones();
        porContar = new VBox();
        porContar.getStyleClass().addAll("panel", "por-contar");
        porContar.managedProperty().bind(porContar.visibleProperty());
        porContar.setVisible(false);
        StackPane zona = new StackPane(vistaAjustes);
        pestanas.seleccionProperty().addListener((o, x, y) -> {
            zona.getChildren().setAll(pestanaAjustes.isSelected() ? vistaAjustes : vistaTransformaciones);
            if (periodo.getParent() instanceof javafx.scene.layout.Pane padre) {
                padre.getChildren().remove(periodo);
            }
            if (pestanaAjustes.isSelected()) {
                barraAjustes.agregar(periodo);
            } else if (pestanaTransformaciones.isSelected()) {
                barraTransformaciones.agregar(periodo);
            }
            principal.setText(pestanaTransformaciones.isSelected() ? "Convertir un producto" : "Nuevo ajuste");
        });
        barraAjustes.agregar(periodo);
        pagina.getChildren().addAll(porContar, pestanas, zona);
        return Ui.ajustable(pagina, zona, 320);
    }

    @Override
    public void abrir(String seccion) {
        if ("contar".equals(seccion)) {
            DialogoConteo.deHoy(a, this::cargar);
        }
    }

    // ------------------------------------------------------------------ ajustes

    private VBox construirAjustes() {
        ResumenMetricas resumen = new ResumenMetricas();
        metricaPerdida = resumen.agregar("Pérdidas (lo que costó)").principal();
        metricaSobrante = resumen.agregar("Sobrantes (lo que costó)");
        barraAjustes = new BarraHerramientas();
        barraAjustes.buscador("Buscar folio o producto");
        ubicacion = barraAjustes.filtro("Lugar", new ComboBox<>(), TODAS, s -> s.id() == null ? s.nombre()
                : Formatos.sucursal(s));
        ubicacion.setValue(TODAS);
        ubicacion.valueProperty().addListener((o, x, y) -> cargar());
        barraAjustes.setAlCambiar(this::filtrarAjustes);

        ajustes = new TablaDatos<>(Diseno.Densidad.NORMAL);
        ajustes.setClave(AjusteService.Ajuste::id);
        ajustes.fecha("Fecha", AjusteService.Ajuste::fecha, null).ancho(120);
        ajustes.dosLineas("Folio", AjusteService.Ajuste::folio, x -> x.documento() == null ? null : "Doc. " + x.documento())
                .ancho(156).minimo(156);
        ajustes.dosLineas("Producto", AjusteService.Ajuste::producto, AjusteService.Ajuste::sucursal).flexible(200);
        ajustes.etiqueta("Motivo", AjusteService.Ajuste::motivo, AjusteService.Motivo::nombre, AjustesPagina::tono).ancho(184);
        ajustes.formato("Cantidad", AjusteService.Ajuste::cantidad, (x, v) -> (v.signum() < 0 ? "−" : "+")
                + Cantidades.formatear(x.unidad(), v.abs())).numero().ancho(104);
        ajustes.formato("Costo", AjusteService.Ajuste::costoCentavos, (x, v) -> (v < 0 ? "−" : "+")
                + Dinero.formatear(Math.abs(v))).numero().ancho(112)
                .ayuda("Lo que costó la mercancía que salió o entró.");
        ajustes.textoLargo("Nota", x -> x.nota() == null ? "" : x.nota()).flexible(170);
        ajustes.texto("Registró", AjusteService.Ajuste::usuario).ancho(170).oculta();
        ajustes.acciones(Accion.<AjusteService.Ajuste>boton("mdi2u-undo", "Deshacer", this::deshacer));
        ajustes.setVacio(new EstadoVacio("mdi2c-clipboard-edit-outline", "No hay ajustes en estas fechas.",
                "Aquí queda lo que se echó a perder, faltó o sobró.")
                .accion("Nuevo ajuste", "mdi2p-plus", () -> ajustar(null, null, null)));
        ajustes.setSinResultados(EstadoVacio.sinResultados("No encontramos ajustes con estos filtros.", barraAjustes::limpiar));
        VBox panel = Ui.panelTabla(barraAjustes, ajustes);
        VBox.setVgrow(panel, Priority.ALWAYS);
        return new VBox(Diseno.ESPACIO_L, resumen, panel);
    }

    private static Etiqueta.Tono tono(AjusteService.Motivo m) {
        return switch (m) {
            case SOBRANTE -> Etiqueta.Tono.EXITO;
            // El rojo es para lo que nadie sabe dónde quedó; lo dañado o caducado ya tiene su explicación.
            case FALTANTE -> Etiqueta.Tono.PELIGRO;
            default -> Etiqueta.Tono.NEUTRO;
        };
    }

    private void filtrarAjustes() {
        String t = barraAjustes.busqueda();
        ajustes.setFiltro(x -> Texto.contiene(t, x.folio(), x.producto(), x.documento(), x.nota(), x.sucursal()));
        List<AjusteService.Ajuste> visibles = ajustes.visibles();
        long perdida = -visibles.stream().filter(x -> x.costoCentavos() < 0).mapToLong(AjusteService.Ajuste::costoCentavos).sum();
        long sobrante = visibles.stream().filter(x -> x.costoCentavos() > 0).mapToLong(AjusteService.Ajuste::costoCentavos).sum();
        metricaPerdida.setValor(Dinero.formatear(perdida)).setContexto("Faltantes, caducidad, daños y otras salidas")
                .setTono(perdida > 0 ? Etiqueta.Tono.PELIGRO : null);
        metricaSobrante.setValor(Dinero.formatear(sobrante)).setContexto(periodoTexto());
        barraAjustes.exportar(ajustes, "Ajustes de inventario");
        barraAjustes.setResultados(ajustes.cuantos("ajuste", "ajustes"));
    }

    private String periodoTexto() {
        return Formatos.periodo(desde.getValue(), hasta.getValue());
    }

    /** Ajuste nuevo; los parámetros (opcionales) llegan desde el aviso de lo que se vendió de más. */
    private void ajustar(Sucursal ubicacionFija, ProductoCatalogo productoFijo, AjusteService.Motivo motivoInicial) {
        nuevoAjuste(a, ubicaciones, productos, ubicacionFija, productoFijo, motivoInicial, this::cargar);
    }

    private void deshacer(AjusteService.Ajuste x) {
        boolean vuelve = x.cantidad().signum() < 0;
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Deshacer este ajuste?",
                (vuelve ? "Vuelven " : "Salen ") + Cantidades.formatear(x.unidad(), x.cantidad().abs()) + " de " + x.producto()
                        + (vuelve ? " a " : " de ") + x.sucursal() + (x.costoCentavos() < 0 ? " y ya no cuentan como pérdida." : "."),
                "Deshacer", false, () -> Cargador.ejecutar(() -> a.ctx().ajustes().deshacer(x.id(), a.usuario()), folio -> {
                    // Casi siempre se deshace para ponerlo bien: ya va con el lugar, el producto y el motivo.
                    a.avisos().conAccion("Ajuste deshecho: " + x.producto(), "Hacerlo bien", () -> ajustar(
                            ubicaciones.stream().filter(s -> s.id().equals(x.sucursalId())).findFirst().orElse(null),
                            productos.stream().filter(p -> p.id().equals(x.productoId())).findFirst().orElse(null), x.motivo()));
                    cargar();
                }, e -> a.avisos().error(AdminContexto.mensaje(e))));
    }

    /**
     * Diálogo de ajuste nuevo. Es la única forma de registrar mermas, caducidades y daños: el
     * inventario del almacén lo abre con el producto y el motivo ya elegidos.
     */
    static void nuevoAjuste(AdminContexto a, List<Sucursal> ubicaciones, List<ProductoCatalogo> productos,
                            Sucursal ubicacionFija, ProductoCatalogo productoFijo, AjusteService.Motivo motivoInicial,
                            Runnable alGuardar) {
        Dialogo d = new Dialogo("Nuevo ajuste de inventario",
                "Corrige la existencia de un producto con su motivo. Queda en el historial con lo que costó.",
                "mdi2c-clipboard-edit-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(600);
        String ajusteId = Ids.nuevo();
        ComboBox<Sucursal> lugar = new ComboBox<>(FXCollections.observableArrayList(ubicaciones));
        lugar.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(lugar);
        lugar.setMaxWidth(Double.MAX_VALUE);
        lugar.setValue(ubicacionFija != null ? ubicacionFija : ubicaciones.isEmpty() ? null : ubicaciones.getFirst());
        Formulario.Campo campoLugar = Formulario.campo("Lugar", lugar);
        // Con un solo lugar posible no hay nada que elegir: no se muestra.
        campoLugar.setVisible(ubicaciones.size() > 1);
        campoLugar.setManaged(ubicaciones.size() > 1);
        ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(productos);
        producto.setMaxWidth(Double.MAX_VALUE);
        producto.setId("ajuste-producto");
        if (productoFijo != null) {
            producto.setValue(productoFijo);
        }
        Formulario.Campo campoProducto = Formulario.campo("Producto", producto);
        ComboBox<AjusteService.Motivo> motivo = new ComboBox<>(FXCollections.observableArrayList(AjusteService.Motivo.values()));
        motivo.setMaxWidth(Double.MAX_VALUE);
        javafx.util.Callback<javafx.scene.control.ListView<AjusteService.Motivo>, javafx.scene.control.ListCell<AjusteService.Motivo>> celdasMotivo =
                l -> new javafx.scene.control.ListCell<>() {
                    @Override
                    protected void updateItem(AjusteService.Motivo m, boolean vacio) {
                        super.updateItem(m, vacio);
                        setText(vacio || m == null ? null : m.nombre());
                        setGraphic(vacio || m == null ? null : new org.kordamp.ikonli.javafx.FontIcon(iconoMotivo(m)));
                        setGraphicTextGap(8);
                    }
                };
        motivo.setCellFactory(celdasMotivo);
        motivo.setButtonCell(celdasMotivo.call(null));
        // Sin uno puesto: con Enter se registraba «Faltante físico» aunque fuera mercancía caducada o de más.
        motivo.setPromptText("Elige qué pasó");
        motivo.setValue(motivoInicial);
        Formulario.Campo campoMotivo = Formulario.campo("Motivo", motivo);
        Segmentado<Direccion> direccion = new Segmentado<Direccion>().opcion(Direccion.ENTRA, "Entra", "mdi2p-plus")
                .opcion(Direccion.SALE, "Sale", "mdi2m-minus");
        Formulario.Campo campoDireccion = Formulario.campo("La existencia", direccion);
        campoDireccion.managedProperty().bind(campoDireccion.visibleProperty());
        TextField cantidad = new TextField();
        cantidad.setId("ajuste-cantidad");
        Campos.soloNumeros(cantidad, 0);
        cantidad.setAlignment(Pos.CENTER_RIGHT);
        cantidad.setPromptText("0");
        UnidadCaptura unidad = new UnidadCaptura(cantidad, null);
        Formulario.Campo campoCantidad = Formulario.campo("Cantidad", Formulario.conUnidad(cantidad, unidad));
        TextField documento = new TextField();
        documento.setPromptText("Ej. Acta de conteo 12, nota de cortesía 45");
        Formulario.Campo campoDocumento = Formulario.campo("Documento de referencia", documento);
        // Solo se ve cuando el motivo lo pide; el resto de las veces solo estorbaba.
        campoDocumento.managedProperty().bind(campoDocumento.visibleProperty());
        TextField nota = new TextField();
        nota.setId("ajuste-nota");
        nota.setPromptText("Qué pasó");
        Formulario.Campo campoNota = Formulario.campo("Nota", nota);
        Label existencia = new Label("—");
        Label despues = Ui.texto("", "campo-ayuda");
        VBox resumen = Formulario.resumen("Existencia en la ubicación", existencia, despues);
        BigDecimal[] actual = {null};

        Runnable vista = () -> {
            AjusteService.Motivo m = motivo.getValue();
            campoDireccion.setVisible(m != null && m.signo() == 0);
            if (m != null && m.signo() != 0) {
                direccion.setValor(m.signo() > 0 ? Direccion.ENTRA : Direccion.SALE);
            }
            campoDocumento.setOpcional(m == null || !m.pideDocumento());
            campoDocumento.setVisible(m != null && m.pideDocumento());
            campoNota.setOpcional(m != AjusteService.Motivo.CORRECCION && m != AjusteService.Motivo.OTRO);
            ProductoCatalogo p = SelectorProducto.valor(producto);
            unidad.setUnidad(p == null ? null : p.unidad());
            if (p == null || actual[0] == null) {
                existencia.setText("—");
                despues.setText(p == null ? "Elige el producto para ver su existencia." : "");
                return;
            }
            existencia.setText(Cantidades.formatear(p.unidad(), actual[0]));
            Optional<BigDecimal> c = Cantidades.desdeCaptura(p.unidad(), cantidad.getText());
            if (m != null && c.isPresent() && c.get().signum() > 0) {
                BigDecimal nueva = direccion.getValor() == Direccion.ENTRA ? actual[0].add(c.get()) : actual[0].subtract(c.get());
                despues.setText("Queda en " + Cantidades.formatear(p.unidad(), nueva)
                        + (nueva.signum() < 0 ? " (no alcanza: no se puede sacar más de lo que hay)" : ""));
            } else {
                despues.setText("");
            }
        };
        Runnable cargarExistencia = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            Sucursal s = lugar.getValue();
            actual[0] = null;
            vista.run();
            if (p == null || s == null) {
                return;
            }
            Cargador.ejecutar(() -> a.admin().almacen().existencia(p.id(), s.id()), ex -> {
                // Si ya cambiaron de producto o de lugar, esta existencia es de lo anterior.
                if (p != SelectorProducto.valor(producto) || s != lugar.getValue()) {
                    return;
                }
                actual[0] = ex;
                vista.run();
            }, e -> vista.run());
        };
        producto.valueProperty().addListener((o, x, y) -> {
            campoProducto.setError(null);
            cargarExistencia.run();
        });
        lugar.valueProperty().addListener((o, x, y) -> cargarExistencia.run());
        motivo.valueProperty().addListener((o, x, y) -> {
            campoMotivo.setError(null);
            vista.run();
        });
        direccion.valorProperty().addListener((o, x, y) -> vista.run());
        cantidad.textProperty().addListener((o, x, y) -> {
            campoCantidad.setError(null);
            vista.run();
        });
        documento.textProperty().addListener((o, x, y) -> campoDocumento.setError(null));
        nota.textProperty().addListener((o, x, y) -> campoNota.setError(null));
        cargarExistencia.run();

        d.setContenido(Formulario.fila(campoLugar, campoMotivo), campoProducto,
                Formulario.fila(campoDireccion, campoCantidad), resumen, campoDocumento, campoNota);
        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable[] otraVez = new Runnable[1];
        BigDecimal[] revisada = {null};
        Runnable guardar = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            AjusteService.Motivo m = motivo.getValue();
            boolean valido = true;
            if (p == null) {
                campoProducto.setError(SelectorProducto.falta(producto));
                valido = false;
            }
            Optional<BigDecimal> c = p == null ? Optional.empty() : DialogoCompra.base(p, cantidad.getText());
            if (p != null && c.isEmpty()) {
                campoCantidad.setError("Escribe una cantidad mayor a cero.");
                valido = false;
            }
            if (m == null) {
                campoMotivo.setError("Elige qué pasó.");
                valido = false;
            }
            if (m != null && m.pideDocumento() && documento.getText().isBlank()) {
                campoDocumento.setError("Escribe el documento de la " + m.nombre().toLowerCase() + ".");
                valido = false;
            }
            if ((m == AjusteService.Motivo.CORRECCION || m == AjusteService.Motivo.OTRO) && nota.getText().isBlank()) {
                campoNota.setError("Explica el ajuste.");
                valido = false;
            }
            Sucursal s = lugar.getValue();
            if (!valido || s == null || m == null || peso.pregunta(p, cantidad.textProperty(), otraVez[0])) {
                return;
            }
            // Lo que sale no puede pasar de lo que hay; lo que entra no tiene tope, y un cero de más inventa mercancía.
            if (direccion.getValor() == Direccion.ENTRA && actual[0] != null && actual[0].signum() > 0
                    && c.get().compareTo(actual[0].multiply(BigDecimal.TEN)) >= 0 && !c.get().equals(revisada[0])) {
                revisada[0] = c.get();
                d.mostrarError("¿De verdad entran " + Cantidades.formatear(p.unidad(), c.get()) + " de " + p.nombre()
                        + "? Ahora hay " + Cantidades.formatear(p.unidad(), actual[0])
                        + ". Si está bien, pulsa «Registrar ajuste» otra vez.");
                cantidad.requestFocus();
                return;
            }
            BigDecimal conSigno = direccion.getValor() == Direccion.SALE ? c.get().negate() : c.get();
            String doc = documento.getText();
            String texto = nota.getText();
            a.guardar(d, "Ajuste registrado: " + p.nombre(), () -> a.ctx().ajustes().registrar(ajusteId, s, p, m, conSigno,
                    null, doc, texto, a.usuario()), alGuardar);
        };
        otraVez[0] = guardar;
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Registrar ajuste", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(SelectorProducto.enterSigue(producto, () -> cantidad, guardar));
        if (productoFijo == null) {
            d.setAlEscanear(codigo -> {
                cantidad.clear();
                SelectorProducto.leer(producto, codigo);
            });
        }
        d.setFocoInicial(productoFijo == null ? producto : cantidad);
        d.vigilarCambios(lugar, producto, motivo, direccion, cantidad, documento, nota);
        a.dialogos().mostrar(d);
    }

    // ------------------------------------------------------------------ transformaciones

    private VBox construirTransformaciones() {
        barraTransformaciones = new BarraHerramientas();
        barraTransformaciones.buscador("Buscar folio o producto");
        barraTransformaciones.setAlCambiar(this::filtrarTransformaciones);
        transformaciones = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        transformaciones.setClave(TransformacionService.Transformacion::id);
        transformaciones.fecha("Fecha", TransformacionService.Transformacion::fecha, null).ancho(120);
        transformaciones.dosLineas("Folio", TransformacionService.Transformacion::folio,
                TransformacionService.Transformacion::sucursal).ancho(184).minimo(176);
        transformaciones.dosLineas("Se usó", TransformacionService.Transformacion::origen,
                t -> Cantidades.formatear(t.unidadOrigen(), t.cantidadOrigen())).flexible(180);
        transformaciones.dosLineas("Se obtuvo", TransformacionService.Transformacion::destino,
                t -> Cantidades.formatear(t.unidadDestino(), t.cantidadDestino())).flexible(180);
        transformaciones.formato("Merma", TransformacionService.Transformacion::merma,
                (t, v) -> Cantidades.formatear(t.unidadOrigen(), v))
                .numero().ancho(136).ayuda("Lo consumido que no quedó en el producto nuevo.");
        transformaciones.formato("Costo", TransformacionService.Transformacion::costoCentavos,
                        (t, v) -> Dinero.formatear(v)).numero().ancho(120)
                .ayuda("Costo de lo consumido; pasa completo al producto nuevo (incluida la merma).");
        transformaciones.formato("Costo nuevo", TransformacionService.Transformacion::costoUnitarioDestino,
                (t, v) -> Dinero.formatear(v) + Formatos.porUnidad(t.unidadDestino())).numero().ancho(140);
        transformaciones.texto("Registró", TransformacionService.Transformacion::usuario).ancho(170).oculta();
        transformaciones.acciones(Accion.<TransformacionService.Transformacion>boton("mdi2u-undo", "Deshacer", this::deshacer));
        transformaciones.setVacio(new EstadoVacio("mdi2s-swap-horizontal", "No se ha convertido nada en estas fechas.",
                "Convierte un producto en otro (p. ej. queso entero en paquetes) con «Convertir un producto».")
                .accion("Convertir un producto", "mdi2p-plus", this::transformar));
        transformaciones.setSinResultados(EstadoVacio.sinResultados("No encontramos nada con esa búsqueda.",
                barraTransformaciones::limpiar));
        VBox panel = Ui.panelTabla(barraTransformaciones, transformaciones);
        VBox.setVgrow(panel, Priority.ALWAYS);
        return new VBox(panel);
    }

    private void filtrarTransformaciones() {
        String t = barraTransformaciones.busqueda();
        transformaciones.setFiltro(x -> Texto.contiene(t, x.folio(), x.origen(), x.destino()));
        barraTransformaciones.exportar(transformaciones, "Productos convertidos");
        barraTransformaciones.setResultados(transformaciones.cuantos("conversión", "conversiones"));
    }

    private void deshacer(TransformacionService.Transformacion t) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Deshacer esta conversión?",
                "Salen " + Cantidades.formatear(t.unidadDestino(), t.cantidadDestino()) + " de " + t.destino() + " y regresan "
                        + Cantidades.formatear(t.unidadOrigen(), t.cantidadOrigen()) + " de " + t.origen() + " a " + t.sucursal()
                        + ".", "Deshacer", false,
                () -> a.enFondo("Conversión deshecha", () -> a.ctx().transformaciones().deshacer(t, a.usuario()), this::cargar));
    }

    private void transformar() {
        Dialogo d = new Dialogo("Convertir un producto",
                "El producto de origen sale del inventario y el nuevo entra con todo su costo; la merma queda registrada.",
                "mdi2s-swap-horizontal", Dialogo.Tono.ACENTO);
        d.setPrefWidth(660);
        String id = Ids.nuevo();
        ComboBox<Sucursal> lugar = new ComboBox<>(FXCollections.observableArrayList(ubicaciones));
        lugar.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(lugar);
        lugar.setMaxWidth(Double.MAX_VALUE);
        lugar.setValue(ubicaciones.isEmpty() ? null : ubicaciones.getFirst());
        ComboBox<ProductoCatalogo> origen = SelectorProducto.crear(productos);
        origen.setMaxWidth(Double.MAX_VALUE);
        Formulario.Campo campoOrigen = Formulario.campo("Producto que se usa", origen);
        TextField cantidadOrigen = new TextField();
        UnidadCaptura unidadOrigen = new UnidadCaptura(cantidadOrigen, Unidad.KG);
        Formulario.Campo campoCantidadOrigen = Formulario.campo("Cantidad que se usa",
                Formulario.conUnidad(cantidadOrigen, unidadOrigen));
        ComboBox<ProductoCatalogo> destino = SelectorProducto.crear(productos);
        destino.setMaxWidth(Double.MAX_VALUE);
        Formulario.Campo campoDestino = Formulario.campo("Producto que se obtiene", destino);
        TextField cantidadDestino = new TextField();
        UnidadCaptura unidadDestino = new UnidadCaptura(cantidadDestino, Unidad.PZA);
        Formulario.Campo campoCantidadDestino = Formulario.campo("Cantidad que se obtiene",
                Formulario.conUnidad(cantidadDestino, unidadDestino));
        TextField equivalencia = new TextField();
        UnidadCaptura unidadEquivalencia = new UnidadCaptura(equivalencia, Unidad.KG);
        Formulario.Campo campoEquivalencia = Formulario.campo("Cada unidad obtenida lleva",
                Formulario.conUnidad(equivalencia, unidadEquivalencia)).ayuda("Del producto que se usa. Ej. un paquete de 500 g lleva 500 g.");
        for (TextField campo : List.of(cantidadOrigen, cantidadDestino, equivalencia)) {
            Campos.soloNumeros(campo, 0);
            campo.setAlignment(Pos.CENTER_RIGHT);
            campo.setPromptText("0");
        }
        Label merma = new Label("—");
        Label detalleMerma = Ui.texto("", "campo-ayuda");
        VBox resumen = Formulario.resumen("Merma del proceso", merma, detalleMerma);
        GridPane precios = new GridPane(12, 8);
        Map<String, CampoDinero> camposPrecio = new HashMap<>();
        VBox seccionPrecios = Formulario.seccionSeparada("Precio de venta en la sucursal",
                "Lo nuevo se vende con estos precios.", precios);
        seccionPrecios.managedProperty().bind(seccionPrecios.visibleProperty());
        TextField nota = new TextField();
        nota.setPromptText("Ej. Se rebanó para la vitrina");

        Runnable[] vista = new Runnable[1];
        vista[0] = () -> {
            ProductoCatalogo o = SelectorProducto.valor(origen);
            ProductoCatalogo dd = SelectorProducto.valor(destino);
            unidadOrigen.setUnidad(o == null ? Unidad.KG : o.unidad());
            unidadEquivalencia.setUnidad(o == null ? Unidad.KG : o.unidad());
            unidadDestino.setUnidad(dd == null ? Unidad.PZA : dd.unidad());
            campoEquivalencia.etiqueta().setText(dd != null && dd.unidad() == Unidad.KG ? "Cada kilo obtenido lleva"
                    : "Cada pieza obtenida lleva");
            Optional<BigDecimal> co = o == null ? Optional.empty() : Cantidades.desdeCaptura(o.unidad(), cantidadOrigen.getText());
            Optional<BigDecimal> cd = dd == null ? Optional.empty() : Cantidades.desdeCaptura(dd.unidad(), cantidadDestino.getText());
            Optional<BigDecimal> eq = equivalencia(o, dd, equivalencia.getText());
            if (co.isEmpty() || cd.isEmpty() || eq.isEmpty()) {
                merma.setText("—");
                detalleMerma.setText("Escribe las cantidades para calcularla.");
                return;
            }
            BigDecimal m = TransformacionService.merma(co.get(), cd.get(), eq.get());
            merma.setText(Cantidades.formatear(o.unidad(), m.max(BigDecimal.ZERO)));
            detalleMerma.setText(m.signum() < 0 ? "No alcanza: para " + Cantidades.formatear(dd.unidad(), cd.get())
                    + " se necesitan " + Cantidades.formatear(o.unidad(), cd.get().multiply(eq.get())) + "."
                    : "Se usan " + Cantidades.formatear(o.unidad(), co.get()) + " y quedan "
                    + Cantidades.formatear(o.unidad(), cd.get().multiply(eq.get()).setScale(3, RoundingMode.HALF_UP))
                    + " en el producto nuevo. Su costo absorbe la merma.");
        };
        String[] gramajePuesto = {null};
        ProductoCatalogo[] preciosDe = {null};
        Sucursal[] preciosEn = {null};
        Runnable alCambiarDestino = () -> {
            ProductoCatalogo dd = SelectorProducto.valor(destino);
            ProductoCatalogo o = SelectorProducto.valor(origen);
            Sucursal s = lugar.getValue();
            seccionPrecios.setVisible(dd != null && s != null && !s.esAlmacen());
            if (dd != null && o != null && o.unidad() == Unidad.KG && dd.unidad() == Unidad.PZA
                    && dd.gramajeGramos() != null && dd.gramajeGramos().signum() > 0
                    && (equivalencia.getText().isBlank() || equivalencia.getText().equals(gramajePuesto[0]))) {
                gramajePuesto[0] = dd.gramajeGramos().setScale(0, RoundingMode.HALF_UP).toPlainString();
                equivalencia.setText(gramajePuesto[0]);
                campoEquivalencia.setError(null);
            } else if (dd != null && o != null && o.unidad() == Unidad.KG && dd.unidad() == Unidad.KG
                    && equivalencia.getText().isBlank()) {
                gramajePuesto[0] = "1000"; // un kilo lleva un kilo
                equivalencia.setText(gramajePuesto[0]);
                campoEquivalencia.setError(null);
            } else if (dd != null && o != null && o.unidad() == Unidad.KG && dd.unidad() == Unidad.KG
                    && "1000".equals(gramajePuesto[0])) {
                // sigue siendo de kilo a kilo
            } else if (dd != null && gramajePuesto[0] != null && equivalencia.getText().equals(gramajePuesto[0])) {
                // Era el peso del producto anterior: con otro ya no sirve.
                gramajePuesto[0] = null;
                equivalencia.clear();
            }
            if (dd != null && dd == preciosDe[0] && s == preciosEn[0]) {
                vista[0].run(); // solo cambió el de origen: los precios ya escritos se quedan
                return;
            }
            preciosDe[0] = dd;
            preciosEn[0] = s;
            precios.getChildren().clear();
            camposPrecio.clear();
            if (dd == null || s == null || s.esAlmacen()) {
                vista[0].run();
                return;
            }
            Map<String, Long> sugeridos = a.admin().surtidos().preciosSugeridos(s.id(), dd.id());
            int fila = 0;
            for (Presentacion p : dd.presentaciones()) {
                if (!p.activo()) {
                    continue;
                }
                CampoDinero campo = new CampoDinero().normal();
                campo.setPrefColumnCount(8);
                Long sugerido = sugeridos.get(p.id());
                if (sugerido != null && sugerido > 0) {
                    campo.setCentavos(sugerido);
                }
                d.vigilarCambios(campo);
                camposPrecio.put(p.id(), campo);
                precios.addRow(fila++, Ui.texto(p.nombre(), "celda-principal"), campo);
            }
            vista[0].run();
        };
        origen.valueProperty().addListener((o, x, y) -> {
            campoOrigen.setError(null);
            alCambiarDestino.run();
        });
        destino.valueProperty().addListener((o, x, y) -> {
            campoDestino.setError(null);
            alCambiarDestino.run();
        });
        lugar.valueProperty().addListener((o, x, y) -> alCambiarDestino.run());
        for (TextField campo : List.of(cantidadOrigen, cantidadDestino, equivalencia)) {
            campo.textProperty().addListener((o, x, y) -> vista[0].run());
        }
        alCambiarDestino.run();

        d.setContenido(Formulario.campo("Lugar", lugar),
                Formulario.seccion(null, null, Formulario.fila(campoOrigen, campoCantidadOrigen),
                        Formulario.fila(campoDestino, campoCantidadDestino), campoEquivalencia),
                resumen, seccionPrecios, Formulario.opcional("Nota", nota));
        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable[] otraVez = new Runnable[1];
        Runnable guardar = () -> {
            ProductoCatalogo o = SelectorProducto.valor(origen);
            ProductoCatalogo dd = SelectorProducto.valor(destino);
            boolean valido = true;
            if (o == null) {
                campoOrigen.setError("Elige el producto que se usa.");
                valido = false;
            }
            if (dd == null) {
                campoDestino.setError("Elige el producto que se obtiene.");
                valido = false;
            }
            Optional<BigDecimal> co = o == null ? Optional.empty() : DialogoCompra.base(o, cantidadOrigen.getText());
            Optional<BigDecimal> cd = dd == null ? Optional.empty() : DialogoCompra.base(dd, cantidadDestino.getText());
            Optional<BigDecimal> eq = equivalencia(o, dd, equivalencia.getText());
            if (o != null && co.isEmpty()) {
                campoCantidadOrigen.setError("Escribe cuánto se usa.");
                valido = false;
            }
            if (dd != null && cd.isEmpty()) {
                campoCantidadDestino.setError("Escribe cuánto se obtiene.");
                valido = false;
            }
            if (eq.isEmpty()) {
                campoEquivalencia.setError("Escribe cuánto lleva cada unidad.");
                valido = false;
            }
            Sucursal s = lugar.getValue();
            if (!valido || s == null || peso.pregunta(List.of(
                    new com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito(o.nombre(), o, cantidadOrigen.textProperty()),
                    new com.cremerias.puntoventa.ui.componentes.KilosOGramos.Escrito(dd.nombre(), dd, cantidadDestino.textProperty())), otraVez[0])) {
                return;
            }
            Map<String, Long> preciosDestino = new HashMap<>();
            camposPrecio.forEach((k, v) -> preciosDestino.put(k, v.centavosOCero()));
            String texto = nota.getText();
            a.guardar(d, "Listo, se convirtió en " + dd.nombre(), () -> a.ctx().transformaciones().registrar(id, s, o,
                    co.get(), dd, cd.get(), eq.get(), preciosDestino, texto, a.usuario()), this::cargar);
        };
        otraVez[0] = guardar;
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Convertir", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(SelectorProducto.enterSigue(origen, () -> cantidadOrigen,
                SelectorProducto.enterSigue(destino, () -> cantidadDestino, guardar)));
        d.setFocoInicial(origen);
        d.vigilarCambios(lugar, origen, cantidadOrigen, destino, cantidadDestino, equivalencia, nota);
        a.dialogos().mostrar(d);
    }

    /** Unidades base del origen por unidad base del destino (gramos o piezas capturados). */
    private static Optional<BigDecimal> equivalencia(ProductoCatalogo origen, ProductoCatalogo destino, String texto) {
        if (origen == null || destino == null) {
            return Optional.empty();
        }
        return Cantidades.desdeCaptura(origen.unidad(), texto).filter(v -> v.signum() > 0).map(BigDecimal::stripTrailingZeros);
    }

    // ------------------------------------------------------------------ lo que se vendió de más

    /**
     * Dos cajas sin conexión vendieron las mismas últimas piezas. No se esconde ni se corrige solo: podría ser
     * mercancía perdida, así que se dice qué contar y con un botón se arregla.
     */
    private void pintarPorContar(List<ReconciliacionService.Negativo> faltan, int cuantos) {
        Label titulo = new Label(faltan.size() == 1 ? "Cuenta este producto" : "Cuenta estos " + faltan.size() + " productos");
        titulo.getStyleClass().add("panel-titulo");
        Label porque = new Label("Se vendió más de lo que había registrado.");
        porque.getStyleClass().add("panel-descripcion");
        porque.setWrapText(true);
        org.kordamp.ikonli.javafx.FontIcon icono = new org.kordamp.ikonli.javafx.FontIcon("mdi2a-alert-circle-outline");
        icono.getStyleClass().add("por-contar-icono");
        HBox encabezado = new HBox(icono, new VBox(1, titulo, porque));
        encabezado.getStyleClass().add("panel-encabezado");
        porContar.getChildren().setAll(encabezado);
        faltan.stream().limit(cuantos).map(this::renglonPorContar).forEach(porContar.getChildren()::add);
        if (faltan.size() > cuantos) {
            Button verTodos = Ui.boton("Ver los otros " + (faltan.size() - cuantos), "mdi2c-chevron-down", "flat");
            verTodos.setOnAction(e -> pintarPorContar(faltan, Integer.MAX_VALUE));
            porContar.getChildren().add(verTodos);
        }
    }

    private HBox renglonPorContar(ReconciliacionService.Negativo n) {
        Label producto = new Label(n.producto());
        producto.getStyleClass().add("por-contar-producto");
        Label detalle = new Label(n.sucursal() + " · " + (n.soloLotes() ? "se vendió más de lo que había sin caducar"
                : com.cremerias.puntoventa.util.Cantidades.formatear(n.unidad(), n.existencia().negate()) + " de más"));
        detalle.getStyleClass().add("panel-descripcion");
        detalle.setWrapText(true);
        VBox textos = new VBox(1, producto, detalle);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        Button boton = Ui.boton("Contar", "mdi2c-clipboard-edit-outline");
        boton.setMinWidth(Region.USE_PREF_SIZE);
        boton.setAccessibleText("Contar " + n.producto() + " en " + n.sucursal());
        boton.setOnAction(e -> contar(n));
        HBox renglon = new HBox(12, textos, boton);
        renglon.getStyleClass().add("por-contar-renglon");
        return renglon;
    }

    /** Solo pide cuánto hay: la resta la hace el sistema. */
    private void contar(ReconciliacionService.Negativo n) {
        Sucursal lugar = ubicaciones.stream().filter(s -> s.id().equals(n.sucursalId())).findFirst().orElse(null);
        ProductoCatalogo producto = productos.stream().filter(p -> p.id().equals(n.productoId())).findFirst().orElse(null);
        if (lugar == null || producto == null) {
            a.avisos().advertencia(n.producto() + " ya no está activo: actívalo en «Productos» para poder contarlo.");
            return;
        }
        Dialogo d = new Dialogo("¿Cuánto hay de " + n.producto() + "?",
                "Cuéntalo en " + n.sucursal() + ". Si ya no queda nada, escribe 0.", "mdi2c-clipboard-edit-outline",
                Dialogo.Tono.ACENTO);
        String ajusteId = Ids.nuevo();
        TextField cantidad = new TextField();
        cantidad.setId("contar-cantidad");
        Campos.soloNumeros(cantidad, 0);
        cantidad.setAlignment(Pos.CENTER_RIGHT);
        cantidad.setPromptText("0");
        Formulario.Campo campo = Formulario.campo("Hay",
                Formulario.conUnidad(cantidad, new UnidadCaptura(cantidad, producto.unidad())));
        cantidad.textProperty().addListener((o, x, y) -> campo.setError(null));
        d.setContenido(campo);
        var peso = new com.cremerias.puntoventa.ui.componentes.KilosOGramos(a.dialogos());
        Runnable[] otraVez = new Runnable[1];
        Runnable registrar = () -> {
            BigDecimal hay = Cantidades.desdeCaptura(producto.unidad(), cantidad.getText()).orElseThrow();
            a.guardar(d, "Listo: " + n.producto() + " quedó como lo contaste", () -> {
                BigDecimal registrada = a.admin().almacen().existencia(producto.id(), lugar.id());
                BigDecimal diferencia = hay.subtract(registrada);
                String folio = null;
                // Lo que falta sale de lotes que sí tienen: si el total alcanza, primero se acomodan.
                if (registrada.signum() >= 0) {
                    folio = a.ctx().reconciliacion().reacomodarLotes(lugar.id(), producto.id(), a.usuario());
                }
                if (diferencia.signum() != 0) {
                    folio = a.ctx().ajustes().registrar(ajusteId, lugar, producto, AjusteService.Motivo.CORRECCION,
                            diferencia, null, null, "Conteo: se había vendido de más sin conexión", a.usuario());
                    a.ctx().reconciliacion().reacomodarLotes(lugar.id(), producto.id(), a.usuario());
                }
                return folio;
            }, this::cargar);
        };
        Runnable guardar = () -> {
            Optional<BigDecimal> hay = Cantidades.desdeCaptura(producto.unidad(), cantidad.getText());
            if (hay.isEmpty()) {
                campo.setError("Escribe cuánto hay; si no queda nada, 0.");
                return;
            }
            if (peso.pregunta(producto, cantidad.textProperty(), otraVez[0])) {
                return;
            }
            d.ocupado(true);
            DialogoConteo.revisarCajas(a, lugar, () -> {
                d.ocupado(false);
                registrar.run();
            }, () -> d.ocupado(false));
        };
        otraVez[0] = guardar;
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(cantidad);
        d.vigilarCambios(cantidad);
        a.dialogos().mostrar(d);
    }

    // ------------------------------------------------------------------ carga

    private record Datos(List<Sucursal> ubicaciones, List<ProductoCatalogo> productos, List<AjusteService.Ajuste> ajustes,
                         List<TransformacionService.Transformacion> transformaciones,
                         List<ReconciliacionService.Negativo> negativos) {
    }

    @Override
    public void alMostrar() {
        cargar();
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
        Sucursal filtro = ubicacion.getValue();
        String sucursalId = filtro == null ? null : filtro.id();
        ajustes.cargando("Cargando ajustes…");
        carga.cargar(() -> new Datos(a.admin().sucursales().ubicaciones(),
                a.admin().productos().conMercanciaOActivos(),
                a.ctx().ajustes().listar(sucursalId, d, h, a.usuario()),
                a.ctx().transformaciones().listar(sucursalId, d, h, a.usuario()),
                a.ctx().reconciliacion().porContar(a.usuario())), datos -> {
            ubicaciones = datos.ubicaciones();
            productos = datos.productos();
            List<Sucursal> opciones = new ArrayList<>();
            opciones.add(TODAS);
            opciones.addAll(ubicaciones);
            if (!opciones.equals(ubicacion.getItems())) {
                Sucursal elegida = ubicacion.getValue();
                ubicacion.setItems(FXCollections.observableArrayList(opciones));
                ubicacion.setValue(elegida == null || elegida.id() == null ? TODAS : opciones.stream()
                        .filter(s -> Objects.equals(s.id(), elegida.id())).findFirst().orElse(TODAS));
            }
            ajustes.setDatos(datos.ajustes());
            transformaciones.setDatos(datos.transformaciones());
            // Solo sale cuando hay algo que contar.
            List<ReconciliacionService.Negativo> faltan = datos.negativos();
            pintarPorContar(faltan, 3);
            porContar.setVisible(!datos.negativos().isEmpty());
            filtrarAjustes();
            filtrarTransformaciones();
        }, e -> {
            if (ajustes.sinDatos()) {
                ajustes.error("No se pudieron cargar los ajustes.", AdminContexto.mensaje(e), this::cargar);
            } else {
                a.avisos().errorConAccion("No se pudieron actualizar los ajustes: " + AdminContexto.mensaje(e),
                        "Reintentar", this::cargar);
            }
        });
    }

    /** Ícono de cada motivo de ajuste: entra (+), sale (−), caducó, se dañó… */
    static String iconoMotivo(AjusteService.Motivo m) {
        return switch (m) {
            case SOBRANTE -> "mdi2p-plus-circle-outline";
            case FALTANTE -> "mdi2m-minus-circle-outline";
            case CADUCIDAD -> "mdi2c-calendar-remove-outline";
            case DANO -> "mdi2a-alert-octagon-outline";
            case CORRECCION -> "mdi2p-pencil-outline";
            case CORTESIA -> "mdi2g-gift-outline";
            case DEVOLUCION -> "mdi2k-keyboard-return";
            case OTRO -> "mdi2d-dots-horizontal-circle-outline";
        };
    }
}
