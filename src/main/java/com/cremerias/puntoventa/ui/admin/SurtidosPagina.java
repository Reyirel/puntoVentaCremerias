package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.ToggleSwitch;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.LlegadaSurtidoService;
import com.cremerias.puntoventa.service.admin.RecepcionSurtidoService;
import com.cremerias.puntoventa.service.admin.SurtidoService;
import com.cremerias.puntoventa.ui.componentes.UnaSolaComputadora;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoTicket;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.ui.componentes.Texto;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Surtidos enviados del almacén a las sucursales: consulta, detalle, ticket, estado de la
 * recepción, cancelación de lo que no se ha recibido y aclaración de diferencias.
 */
public class SurtidosPagina extends Pagina {

    private enum Llegada {
        TODAS("Todos"), POR_RECIBIR("Por recibir");

        private final String texto;

        Llegada(String texto) {
            this.texto = texto;
        }
    }

    private enum Pago {
        TODOS("Todas las formas de pago"), EFECTIVO("De contado"), CREDITO("Crédito");

        final String texto;

        Pago(String texto) {
            this.texto = texto;
        }
    }

    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private final Cargador carga = new Cargador();
    private final Cargador cargaDetalle = new Cargador();
    private final Map<String, Sucursal> sucursales = new HashMap<>();
    private Map<String, RecepcionSurtidoService.Estado> estados = Map.of();
    /** Cancelados que la tienda recibió sin internet, sin saber de la cancelación. */
    private java.util.Set<String> canceladosQueLlegaron = java.util.Set.of();
    private Button diferencias;
    private BarraHerramientas barra;
    private DatePicker desde;
    private DatePicker hasta;
    private ComboBox<Sucursal> sucursal;
    private ComboBox<Pago> pago;
    private ComboBox<Llegada> llegada;
    private TablaDatos<SurtidoService.Resumen> tabla;
    private ResumenMetricas.Metrica metricaCosto;
    private ResumenMetricas.Metrica metricaPorRecibir;
    private ResumenMetricas.Metrica metricaCredito;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;

    public SurtidosPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Surtidos";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        Button nuevo = Ui.principal("Nuevo surtido", "mdi2t-truck-delivery-outline");
        nuevo.setOnAction(e -> DialogoSurtido.nuevo(a, this::cargar));
        Button tiendas = Ui.boton("De tienda a tienda", "mdi2s-swap-horizontal");
        tiendas.setOnAction(e -> DialogoTraslado.mostrar(a, this::cargar));
        diferencias = Ui.secundario("Lo que no llegó bien", "mdi2a-alert-circle-outline");
        // Solo aparece cuando una sucursal recibió de menos o algo dañado: si no hay nada, no estorba.
        diferencias.setTooltip(new javafx.scene.control.Tooltip("Lo que las sucursales recibieron de menos, dañado o de más"));
        diferencias.managedProperty().bind(diferencias.visibleProperty());
        diferencias.setVisible(false);
        diferencias.setOnAction(e -> diferencias());
        VBox pagina = Ui.pagina("Surtir sucursales",
                "Lo que sale del almacén a cada tienda.", diferencias, tiendas, nuevo);

        ResumenMetricas resumen = new ResumenMetricas();
        metricaPorRecibir = resumen.agregar("Por recibir en las tiendas").principal();
        metricaCredito = resumen.agregar("A crédito");
        metricaCosto = resumen.agregar("Costó lo enviado");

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
        HBox periodo = com.cremerias.puntoventa.ui.componentes.AtajosPeriodo.fila(del, desde, al, hasta);
        periodo.setAlignment(Pos.CENTER_LEFT);

        barra = new BarraHerramientas();
        barra.buscador("Folio o sucursal");
        barra.agregar(periodo);
        sucursal = barra.filtro("Sucursal", new ComboBox<>(), TODAS, s -> s.id() == null ? s.nombre() : Formatos.sucursal(s));
        sucursal.setPrefWidth(204);
        sucursal.valueProperty().addListener((o, x, y) -> cargar());
        pago = barra.filtroAdicional("Pago", new ComboBox<>(FXCollections.observableArrayList(Pago.values())), Pago.TODOS, p -> p.texto);
        pago.setValue(Pago.TODOS);
        llegada = barra.filtroAdicional("Recepción", new ComboBox<>(FXCollections.observableArrayList(Llegada.values())),
                Llegada.TODAS, x -> x.texto);
        llegada.setValue(Llegada.TODAS);
        // Tocar el número filtra la lista; tocarlo otra vez la deja como estaba.
        metricaPorRecibir.alPulsar("Ver solo lo que falta por recibir", () -> llegada.setValue(
                llegada.getValue() == Llegada.POR_RECIBIR ? Llegada.TODAS : Llegada.POR_RECIBIR));
        metricaCredito.alPulsar("Ver solo los surtidos a crédito", () -> pago.setValue(
                pago.getValue() == Pago.CREDITO ? Pago.TODOS : Pago.CREDITO));
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(SurtidoService.Resumen::id);
        tabla.fecha("Fecha", SurtidoService.Resumen::fecha, null).ancho(112);
        tabla.dosLineas("Folio", SurtidoService.Resumen::folio,
                SurtidoService.Resumen::pedidos).ancho(164).minimo(160);
        tabla.dosLineas("Destino", SurtidoService.Resumen::sucursal, s -> (codigo(s.sucursalId()) == null ? "" : codigo(s.sucursalId()) + " · ")
                + Texto.plural(s.productos(), "producto", "productos")).flexible(205)
                .exportar(s -> s.sucursal() + (codigo(s.sucursalId()) == null ? "" : " · " + codigo(s.sucursalId())));
        var columnaPago = tabla.etiqueta("Pago", SurtidoService.Resumen::formaPago, f -> f.nombre(),
                f -> Etiqueta.Tono.NEUTRO).ancho(98);
        var columnaEstado = tabla.etiqueta("Recepción", this::estado, e -> switch (e) {
                    case CON_DIFERENCIA -> "Con diferencia";
                    case ACLARADO -> "Aclarado";
                    default -> e.nombre();
                },
                SurtidosPagina::tono).ancho(136);
        tabla.marcar("con-perdida", s -> canceladosQueLlegaron.contains(s.id()));
        var columnaProductos = tabla.numero("Productos", SurtidoService.Resumen::productos, String::valueOf).ancho(92).oculta().siempreEnExcel()
                .ayuda("Cuántos productos distintos lleva el surtido.");
        tabla.dinero("Costo", SurtidoService.Resumen::costoCentavos).ancho(116).minimo(104)
                .ayuda("Lo que sale del almacén, a lo que costó.");
        var columnaInterno = tabla.dinero("Cargo", SurtidoService.Resumen::internoCentavos).ancho(104).oculta()
                .ayuda("Lo que la sucursal le debe al almacén: lo que costó más tu ganancia.");
        var columnaVenta = tabla.dinero("Valor de venta", SurtidoService.Resumen::ventaCentavos).ancho(132)
                .ayuda("Lo que vale a los precios que se fijaron en la sucursal.").oculta();
        var columnaUsuario = tabla.texto("Surtió", SurtidoService.Resumen::usuario).ancho(170).oculta();
        var columnaAcciones = tabla.acciones(
                Accion.<SurtidoService.Resumen>boton("mdi2e-eye-outline", "Ver detalle", s -> {
                    tabla.tabla().getSelectionModel().select(s);
                    mostrarDetalle(s);
                    maestro.abrir();
                }),
                Accion.<SurtidoService.Resumen>menu("mdi2p-printer-outline", s -> "Ticket para imprimir", this::ticket),
                Accion.<SurtidoService.Resumen>menu("mdi2q-qrcode", s -> "QR del pedido (para el chofer)", this::qrPedido)
                        .si(s -> estado(s) != RecepcionSurtidoService.Estado.CANCELADO),
                Accion.<SurtidoService.Resumen>menu("mdi2a-account-switch-outline", s -> "Quién lo preparó y quién lo llevó",
                        s -> EncargadosSurtido.editar(a, s, this::cargar)),
                Accion.<SurtidoService.Resumen>menu("mdi2p-pencil-outline", s -> "Corregir…", this::corregir)
                        .si(s -> estado(s) == RecepcionSurtidoService.Estado.ENVIADO),
                Accion.<SurtidoService.Resumen>menu("mdi2r-repeat", s -> "Surtir lo mismo otra vez",
                        this::repetir)
                        .si(s -> estado(s) != RecepcionSurtidoService.Estado.CANCELADO),
                Accion.<SurtidoService.Resumen>menu("mdi2k-keyboard-return", s -> "Regresar mercancía al almacén…",
                        s -> DialogoDevolucionSucursal.mostrar(a, new DialogoDevolucionSucursal.Propuesta(s.sucursalId(), null,
                                null, null), this::cargar))
                        .si(s -> estado(s) != RecepcionSurtidoService.Estado.CANCELADO
                                && estado(s) != RecepcionSurtidoService.Estado.ENVIADO),
                Accion.<SurtidoService.Resumen>menu("mdi2c-cancel", s -> "Cancelar surtido", this::cancelar)
                        .si(s -> estado(s) == RecepcionSurtidoService.Estado.ENVIADO).peligrosa());
        tabla.marcar("atenuada", s -> estado(s) == RecepcionSurtidoService.Estado.CANCELADO && !canceladosQueLlegaron.contains(s.id()));
        tabla.setVacio(new EstadoVacio("mdi2t-truck-delivery-outline", "No hay surtidos en estas fechas.",
                "Cambia las fechas, o manda mercancía a una tienda:")
                .pasos("Elige la tienda", "Escanea lo que subes al camión", "La tienda confirma que llegó")
                .accion("Nuevo surtido", "mdi2p-plus", () -> DialogoSurtido.nuevo(a, this::cargar)));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos surtidos con estos filtros.", barra::limpiar));
        tabla.setAlActivar(s -> {
            mostrarDetalle(s);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, s) -> {
            if (s != null && maestro.estaAbierto()) {
                mostrarDetalle(s);
            }
        });

        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 660);
        maestro.setAlCerrar(() -> {
            cargaDetalle.cancelar();
            tabla.tabla().requestFocus();
        });
        // Si con el detalle acoplado no cabe todo, la tabla deja lo que el panel ya muestra
        // (pago, productos, valor de venta, quién surtió, acciones).
        maestro.setAnchoCompleto(tabla.anchoNecesario());
        maestro.tablaReducidaProperty().addListener((o, x, reducida) -> {
            columnaPago.columna().setVisible(!reducida);
            columnaEstado.columna().setVisible(!reducida);
            if (reducida) {
                // Las que están ocultas de inicio solo se esconden; al volver, quedan como el usuario las dejó.
                columnaProductos.columna().setVisible(false);
                columnaInterno.columna().setVisible(false);
                columnaVenta.columna().setVisible(false);
                columnaUsuario.columna().setVisible(false);
            }
            columnaAcciones.columna().setVisible(!reducida);
        });
        pagina.getChildren().addAll(resumen, maestro);
        return Ui.ajustable(pagina, maestro, 320);
    }

    private RecepcionSurtidoService.Estado estado(SurtidoService.Resumen s) {
        return estados.getOrDefault(s.id(), RecepcionSurtidoService.Estado.ENVIADO);
    }

    private static Etiqueta.Tono tono(RecepcionSurtidoService.Estado e) {
        return switch (e) {
            case ENVIADO -> Etiqueta.Tono.INFO;
            case RECIBIDO -> Etiqueta.Tono.EXITO;
            case CON_DIFERENCIA -> Etiqueta.Tono.AVISO;
            case ACLARADO -> Etiqueta.Tono.NEUTRO;
            case CANCELADO -> Etiqueta.Tono.PELIGRO;
        };
    }

    private String codigo(String sucursalId) {
        Sucursal s = sucursalId == null ? null : sucursales.get(sucursalId);
        return s == null || s.codigo() == null ? null : s.codigo();
    }

    @Override
    public void abrir(String seccion) {
        if ("nuevo".equals(seccion)) {
            DialogoSurtido.nuevo(a, this::cargar);
        } else if ("tiendas".equals(seccion)) {
            DialogoTraslado.mostrar(a, this::cargar);
        } else if ("diferencias".equals(seccion)) {
            diferencias();
        }
    }

    @Override
    public void alMostrar() {
        Cargador.ejecutar(() -> a.admin().sucursales().listar(), lista -> {
            sucursales.clear();
            lista.forEach(s -> sucursales.put(s.id(), s));
            Sucursal actual = sucursal.getValue();
            List<Sucursal> opciones = new ArrayList<>();
            opciones.add(TODAS);
            opciones.addAll(lista);
            sucursal.setItems(FXCollections.observableArrayList(opciones));
            Sucursal elegida = actual == null || actual.id() == null ? TODAS
                    : opciones.stream().filter(s -> actual.id().equals(s.id())).findFirst().orElse(TODAS);
            if (sucursal.getValue() == elegida) {
                cargar();
            } else {
                sucursal.setValue(elegida);
            }
        }, e -> tabla.error("No se pudieron cargar las sucursales.", AdminContexto.mensaje(e), this::alMostrar));
    }

    private void cargar() {
        LocalDate d = desde.getValue();
        LocalDate h = hasta.getValue();
        Sucursal s = sucursal.getValue();
        if (d == null || h == null || s == null) {
            return;
        }
        if (d.isAfter(h)) {
            a.avisos().advertencia("Revisa las fechas: la primera es después de la segunda.");
            return;
        }
        tabla.cargando("Cargando surtidos…");
        carga.cargar(() -> {
            List<SurtidoService.Resumen> lista = a.admin().surtidos().listar(d, h, s.id());
            return new Carga(lista, a.admin().recepciones().estados(lista.stream().map(SurtidoService.Resumen::id).toList()),
                    a.admin().llegadas().porAclarar(a.usuario()), a.admin().recepciones().canceladosQueLlegaron());
        }, carga -> {
            canceladosQueLlegaron = carga.canceladosQueLlegaron();
            List<SurtidoService.Resumen> lista = carga.lista();
            estados = carga.estados();
            diferencias.setText("Lo que no llegó bien (" + carga.diferenciasPendientes() + ")");
            diferencias.setVisible(carga.diferenciasPendientes() > 0);
            diferencias.getStyleClass().remove("warning");
            if (carga.diferenciasPendientes() > 0) {
                diferencias.getStyleClass().add("warning");
            }
            tabla.setDatos(lista);
            filtrar();
            if (maestro.estaAbierto() && tabla.seleccionado() != null) {
                mostrarDetalle(tabla.seleccionado());
            }
        }, e -> {
            if (tabla.sinDatos()) {
                tabla.error("No se pudieron cargar los surtidos.", AdminContexto.mensaje(e), this::cargar);
            } else {
                a.avisos().errorConAccion("No se pudieron actualizar los surtidos: " + AdminContexto.mensaje(e),
                        "Reintentar", this::cargar);
            }
        });
    }

    private void filtrar() {
        String t = barra.busqueda();
        Pago p = pago.getValue() == null ? Pago.TODOS : pago.getValue();
        tabla.setFiltro(s -> Texto.contiene(t, s.folio(), s.sucursal(), s.usuario(), s.ordenFolio())
                && (p == Pago.TODOS || (p == Pago.CREDITO) == (s.formaPago() == SurtidoService.FormaPago.CREDITO))
                && (llegada.getValue() != Llegada.POR_RECIBIR || estado(s) == RecepcionSurtidoService.Estado.ENVIADO));
        // Lo cancelado se ve en la lista, pero ni se envió ni se cobra.
        List<SurtidoService.Resumen> visibles = tabla.visibles().stream()
                .filter(s -> estado(s) != RecepcionSurtidoService.Estado.CANCELADO).toList();
        long costo = visibles.stream().mapToLong(SurtidoService.Resumen::costoCentavos).sum();
        List<SurtidoService.Resumen> credito = visibles.stream()
                .filter(s -> s.formaPago() == SurtidoService.FormaPago.CREDITO).toList();
        metricaCosto.setValor(Dinero.formatear(costo)).setContexto(periodoTexto());
        long porRecibir = visibles.stream().filter(x -> estado(x) == RecepcionSurtidoService.Estado.ENVIADO).count();
        metricaPorRecibir.setValor(porRecibir)
                .setContexto(visibles.isEmpty() ? "Sin surtidos" : porRecibir == 0 ? "Todo llegó" : "de " + Texto.plural(visibles.size(), "surtido", "surtidos"));
        metricaCredito.setValor(Dinero.formatear(credito.stream().mapToLong(SurtidoService.Resumen::internoCentavos).sum()))
                .setContexto(Texto.plural(credito.size(), "surtido", "surtidos") + " a crédito");
        barra.exportar(tabla, "Surtidos");
        barra.setResultados(tabla.cuantos("surtido", "surtidos"), "Costó " + Dinero.formatear(costo));
    }

    private String periodoTexto() {
        return Formatos.periodo(desde.getValue(), hasta.getValue());
    }

    private void mostrarDetalle(SurtidoService.Resumen s) {
        String destino = s.sucursal() + (codigo(s.sucursalId()) == null ? "" : " (" + codigo(s.sucursalId()) + ")");
        detalle.setTitulo("Surtido " + s.folio(), destino + " · " + Formatos.fechaHora(s.fecha()));
        List<Node> etiquetas = new ArrayList<>();
        etiquetas.add(Etiqueta.de(s.formaPago().nombre(), Etiqueta.Tono.NEUTRO));
        etiquetas.add(Etiqueta.de(estado(s).nombre(), tono(estado(s))));
        if (s.pedidos() != null) {
            etiquetas.add(Etiqueta.simple((s.pedidos().equals(s.ordenFolio()) ? "Pedido " : "De ") + s.pedidos(), Etiqueta.Tono.NEUTRO));
        }
        detalle.setEtiquetas(etiquetas.toArray(Node[]::new));
        VBox cifras = new VBox(6,
                PanelDetalle.cifra("Lo que costó", Dinero.formatear(s.costoCentavos()), null),
                PanelDetalle.dato(estado(s) == RecepcionSurtidoService.Estado.ENVIADO ? "Se le cobra al recibirlo"
                        : "Precio para la sucursal", Dinero.formatear(s.internoCentavos())),
                PanelDetalle.dato("A precio de venta", Dinero.formatear(s.ventaCentavos())),
                PanelDetalle.dato("Productos", String.valueOf(s.productos())),
                PanelDetalle.dato("Surtió", s.usuario()));
        VBox lineas = PanelDetalle.seccion("Productos enviados", Ui.texto("Cargando…", "texto-secundario"));
        boolean llegoCancelado = canceladosQueLlegaron.contains(s.id());
        if (llegoCancelado) {
            detalle.setContenido(Formulario.nota("mdi2a-alert-outline", "Se canceló, pero la tienda lo recibió: estaba sin "
                    + "internet y no se enteró. Tiene la mercancía y el sistema no se la cuenta. Si se la queda, surte lo mismo "
                    + "otra vez para que le cuente; si la regresa, no hagas nada.", "peligro"), cifras, lineas);
        } else {
            detalle.setContenido(cifras, lineas);
        }
        // Mientras va en camino lo que más se necesita es el QR para el chofer; ya recibido, el ticket.
        RecepcionSurtidoService.Estado estado = estado(s);
        boolean enCamino = estado == RecepcionSurtidoService.Estado.ENVIADO;
        Button ticket = enCamino ? Ui.boton("Ticket", "mdi2p-printer-outline")
                : Ui.principal("Ver ticket", "mdi2p-printer-outline");
        ticket.setOnAction(e -> ticket(s));
        List<Node> acciones = new ArrayList<>();
        if (estado != RecepcionSurtidoService.Estado.CANCELADO) {
            Button qr = enCamino ? Ui.principal("QR para el chofer", "mdi2q-qrcode")
                    : Ui.boton("Ver QR", "mdi2q-qrcode");
            qr.setOnAction(e -> qrPedido(s));
            qr.setAccessibleText("Ver otra vez el QR del pedido " + s.folio() + " para que el chofer lo escanee");
            acciones.add(qr);
        }
        acciones.add(enCamino ? 1 : 0, ticket);
        if (llegoCancelado) {
            Button otraVez = Ui.principal("Surtir lo mismo otra vez", "mdi2r-repeat");
            otraVez.setOnAction(e -> repetir(s));
            acciones.add(0, otraVez);
        }
        if (enCamino) {
            Button corregir = Ui.boton("Corregir", "mdi2p-pencil-outline");
            corregir.setOnAction(e -> corregir(s));
            acciones.add(corregir);
            Button cancelar = Ui.boton("Cancelar", "mdi2c-cancel", "flat", "danger");
            cancelar.setOnAction(e -> cancelar(s));
            acciones.add(cancelar);
        }
        detalle.setAcciones(acciones.toArray(Node[]::new));
        cargaDetalle.cargar(() -> a.admin().surtidos().detalle(s.id()), d -> {
            if (d.encargados().preparo() != null) {
                cifras.getChildren().add(PanelDetalle.dato("Lo preparó", d.encargados().preparo()));
            }
            if (d.encargados().llevo() != null) {
                cifras.getChildren().add(PanelDetalle.dato(enCamino ? "Lo lleva" : "Lo llevó", d.encargados().llevo()));
            }
            if (!enCamino && estado != RecepcionSurtidoService.Estado.CANCELADO) {
                cifras.getChildren().add(com.cremerias.puntoventa.ui.componentes.FotosSurtido.botonVer(a.ctx(), a.dialogos(), a.usuario(),
                        s.id(), s.folio()));
            }
            List<Node> filas = new ArrayList<>();
            for (SurtidoService.DetalleLinea l : d.lineas()) {
                String precios = l.precios().entrySet().stream()
                        .map(e -> e.getKey() + " " + Dinero.formatear(e.getValue())).collect(Collectors.joining(" · "));
                filas.add(PanelDetalle.filaLista(l.producto(),
                        Cantidades.formatear(l.unidad(), l.cantidad()) + (precios.isBlank() ? "" : " · " + precios),
                        Dinero.formatear(l.costoCentavos()), null));
            }
            List<Node> contenido = new ArrayList<>();
            contenido.add(lineas.getChildren().getFirst());
            contenido.add(filas.isEmpty() ? Ui.texto("Sin productos.", "texto-secundario") : PanelDetalle.lista(filas));
            if (d.notas() != null && !d.notas().isBlank()) {
                contenido.add(Ui.texto("Notas: " + d.notas(), "campo-ayuda"));
            }
            contenido.add(PanelDetalle.dato("Lo que debe la sucursal hoy", Dinero.saldo(d.saldoCredito())));
            lineas.getChildren().setAll(contenido);
        }, e -> lineas.getChildren().set(1, Ui.texto("No se pudo cargar el detalle: " + AdminContexto.mensaje(e),
                "texto-error")));
    }

    private record Carga(List<SurtidoService.Resumen> lista, Map<String, RecepcionSurtidoService.Estado> estados,
                         int diferenciasPendientes, java.util.Set<String> canceladosQueLlegaron) {
    }

    // ------------------------------------------------------------------ cancelar, diferencias y devoluciones

    private void cancelar(SurtidoService.Resumen s) {
        cancelar(a, s.id(), s.folio(), s.sucursal() + " · " + Dinero.formatear(s.costoCentavos()), null, this::cargar);
    }

    /** Mandado con algo mal: se cancela y se abre igual, para cambiar solo eso. */
    private void corregir(SurtidoService.Resumen s) {
        cancelar(a, s.id(), s.folio(), s.sucursal() + " · " + Dinero.formatear(s.costoCentavos()), "Se capturó mal", true, () -> {
            cargar();
            a.admin().recepciones().idDeLaQueLoMando(s.id()).ifPresentOrElse(
                    tienda -> DialogoTraslado.repetir(a, tienda, s, this::cargar), () -> DialogoSurtido.corregir(a, s, this::cargar));
        });
    }

    /** Lo que mandó una tienda vuelve a salir de ella, no del almacén. */
    private void repetir(SurtidoService.Resumen s) {
        a.admin().recepciones().idDeLaQueLoMando(s.id()).ifPresentOrElse(
                tienda -> DialogoTraslado.repetir(a, tienda, s, this::cargar), () -> DialogoSurtido.repetir(a, s, this::cargar));
    }

    /** Cancela un surtido que la sucursal no ha recibido ni tocado: todo regresa a los lotes del almacén. */
    static void cancelar(AdminContexto a, String surtidoId, String folio, String detalle, String motivoPropuesto,
                         Runnable despues) {
        cancelar(a, surtidoId, folio, detalle, motivoPropuesto, false, despues);
    }

    private static void cancelar(AdminContexto a, String surtidoId, String folio, String detalle, String motivoPropuesto,
                                 boolean corregir, Runnable despues) {
        Dialogo d = new Dialogo((corregir ? "Corregir" : "Cancelar") + " el surtido " + folio, detalle,
                corregir ? "mdi2p-pencil-outline" : "mdi2c-cancel", corregir ? Dialogo.Tono.ACENTO : Dialogo.Tono.PELIGRO);
        d.setPrefWidth(540);
        TextField motivo = new TextField();
        motivo.setPromptText("Ej. Se capturó a la sucursal equivocada");
        motivo.setText(motivoPropuesto);
        Formulario.Campo campoMotivo = Formulario.campo("Motivo", motivo);
        motivo.textProperty().addListener((o, x, y) -> campoMotivo.setError(null));
        if (corregir) {
            d.setContenido(Formulario.nota("mdi2i-information-outline", "Este surtido se cancela y se abre otro con lo mismo, para "
                    + "que cambies lo que está mal. No se manda nada hasta que lo confirmes. Si el chofer ya escaneó el QR, "
                    + "enséñale el nuevo.", "aviso"));
        } else {
            d.setContenido(Formulario.nota("mdi2a-alert-outline", "La mercancía sale de la sucursal y regresa a "
                        + "donde salió: al almacén o a la tienda que la mandó. Lo que se le cobró a la sucursal también se cancela."
                        + " Solo se puede si la sucursal no lo ha recibido ni vendido.", "peligro"), campoMotivo);
        }
        String cancelacionId = Ids.nuevo();
        Runnable confirmar = () -> {
            if (motivo.getText() == null || motivo.getText().isBlank()) {
                campoMotivo.setError("Escribe por qué se cancela.");
                return;
            }
            String texto = motivo.getText();
            // La tienda lo puede estar recibiendo en este momento: el primero que lo aparta en la nube se queda con él.
            d.enviar(() -> {
                a.admin().recepciones().revisarCancelacion(surtidoId, a.usuario());
                var apartado = a.ctx().sincronizador().apartar(com.cremerias.puntoventa.sync.Apartados.RECEPCION_SURTIDO, surtidoId);
                return apartado.puedeRegistrar() || apartado.estado() == com.cremerias.puntoventa.sync.Apartados.Apartado.Estado.SIN_COMPROBAR
                        && a.admin().recepciones().sinSubir(surtidoId) ? null : apartado;
            }, apartado -> {
                if (apartado == null) {
                    a.guardar(d, corregir ? "Cambia lo que está mal y mándalo otra vez" : "Surtido " + folio + " cancelado",
                            () -> a.admin().recepciones().cancelar(cancelacionId, surtidoId, texto, a.usuario()), despues);
                } else if (apartado.estado() == com.cremerias.puntoventa.sync.Apartados.Apartado.Estado.DE_OTRA_CAJA) {
                    d.mostrarError("La tienda ya lo recibió o lo está recibiendo (" + apartado.otraCaja()
                            + "). En unos segundos se actualiza la lista; para regresar mercancía registra una devolución. "
                            + "Si esa computadora se descompuso, que la tienda lo reciba en otra y luego registra la devolución.");
                    a.ctx().sincronizador().revisarAhora();
                } else {
                    d.mostrarError("Para cancelarlo se necesita internet: la tienda ya lo pudo haber recibido. "
                            + "Inténtalo cuando vuelva la conexión.");
                }
            });
        };
        d.agregarBoton("Regresar", null, d::cancelar, "flat");
        if (corregir) {
            d.agregarBoton("Abrirlo para corregir", "mdi2p-pencil-outline", confirmar, "accent");
        } else {
            d.agregarBoton("Cancelar surtido", "mdi2c-cancel", confirmar, "danger");
        }
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(confirmar);
        if (!corregir) {
            d.setFocoInicial(motivo);
            d.vigilarCambios(motivo);
        }
        a.dialogos().mostrar(d);
    }

    /** Diferencias que reportaron las sucursales al recibir; el administrador decide qué pasó. */
    private void diferencias() {
        Dialogo d = new Dialogo("Lo que no llegó bien", "Lo que la tienda anotó al recibir. Decide qué pasó con cada cosa.",
                "mdi2a-alert-circle-outline", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(1060);
        TablaDatos<RecepcionSurtidoService.Diferencia> lista = new TablaDatos<>(Diseno.Densidad.NORMAL);
        lista.setClave(RecepcionSurtidoService.Diferencia::recepcionDetalleId);
        lista.dosLineas("Surtido", RecepcionSurtidoService.Diferencia::surtidoFolio, RecepcionSurtidoService.Diferencia::sucursal)
                .ancho(186).minimo(160);
        lista.texto("Producto", RecepcionSurtidoService.Diferencia::producto).flexible(170);
        lista.cantidad("Cantidad", RecepcionSurtidoService.Diferencia::cantidad, RecepcionSurtidoService.Diferencia::unidad)
                .ancho(92);
        lista.etiqueta("Motivo", RecepcionSurtidoService.Diferencia::motivo, RecepcionSurtidoService.Motivo::nombre,
                m -> m == RecepcionSurtidoService.Motivo.DANADO ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.AVISO).ancho(128);
        lista.dinero("Al costo", RecepcionSurtidoService.Diferencia::costoCentavos).ancho(90);
        lista.dinero("Cargo", RecepcionSurtidoService.Diferencia::internoCentavos).ancho(90)
                .ayuda("Lo que se le cobró a la sucursal por esa cantidad.");
        lista.etiqueta("Estado", x -> x.aclarada() ? 1 : 0, v -> v == 0 ? "Por aclarar" : "Aclarada",
                v -> v == 0 ? Etiqueta.Tono.AVISO : Etiqueta.Tono.NEUTRO).ancho(118);
        lista.nodo("", x -> {
            if (x.aclarada()) {
                return Ui.texto(x.decision() == null ? "" : x.decision().nombre(), "texto-secundario");
            }
            Button aclarar = Ui.boton("Aclarar", "mdi2c-check-decagram-outline", "accent", "small");
            aclarar.setOnAction(e -> aclarar(x, () -> {
                d.cerrar();
                diferencias();
            }));
            HBox h = new HBox(aclarar);
            h.setAlignment(Pos.CENTER_RIGHT);
            return h;
        }).ancho(130).minimo(130);
        lista.setVacio(new EstadoVacio("mdi2c-check-circle-outline", "No hay diferencias de entrega.",
                "Cuando una sucursal reciba menos de lo enviado, aparecerá aquí.").compacto());
        lista.tabla().setPrefHeight(260);
        // Si solo hubo de más, la tabla vacía de lo que faltó estorba.
        boolean[] hayDeMenos = {true};
        VBox deMas = new VBox();
        deMas.managedProperty().bind(deMas.visibleProperty());
        deMas.setVisible(false);
        VBox panel = new VBox(lista.tabla());
        VBox deMenos = Formulario.seccion("No llegó o llegó dañado", null, panel);
        deMenos.managedProperty().bind(deMenos.visibleProperty());
        Runnable acomodar = () -> deMenos.setVisible(hayDeMenos[0] || !deMas.isVisible());
        lista.cargando("Cargando diferencias…");
        Cargador.ejecutar(() -> a.admin().recepciones().diferencias(false, a.usuario()), x -> {
                    lista.setDatos(x);
                    hayDeMenos[0] = !x.isEmpty();
                    acomodar.run();
                },
                e -> lista.error("No se pudieron cargar las diferencias.", AdminContexto.mensaje(e), null));
        panel.getStyleClass().add("panel-tabla");
        Diseno.recortarRedondeado(panel, Diseno.RADIO_PANEL);
        d.setContenido(deMas, deMenos);
        Cargador.ejecutar(() -> a.admin().llegadas().sobrantes(false, a.usuario()), x -> {
            if (!x.isEmpty()) {
                deMas.getChildren().setAll(deMas(x, d));
                deMas.setVisible(true);
                acomodar.run();
            }
        }, e -> d.mostrarError("No se pudo cargar lo que llegó de más: " + AdminContexto.mensaje(e)));
        d.agregarBoton("Cerrar", null, d::cerrar);
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(d::cerrar);
        a.dialogos().mostrar(d);
    }

    private Node deMas(List<LlegadaSurtidoService.Sobrante> sobrantes, Dialogo d) {
        List<Node> filas = new ArrayList<>();
        for (LlegadaSurtidoService.Sobrante x : sobrantes) {
            Node lado;
            if (x.aclarado()) {
                lado = Etiqueta.simple(x.decision().nombre(), Etiqueta.Tono.NEUTRO);
            } else {
                Button decidir = Ui.boton("Aclarar", "mdi2c-check-decagram-outline", "accent", "small");
                decidir.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                decidir.setOnAction(e -> decidir(x, () -> {
                    d.cerrar();
                    diferencias();
                }));
                lado = decidir;
            }
            filas.add(PanelDetalle.filaLista(x.producto(), x.surtidoFolio() + " · " + x.sucursal() + " · "
                            + (x.noVenia() ? "No venía en el surtido" : "Llegó de más"),
                    Cantidades.formatear(x.unidad(), x.cantidad()), lado));
        }
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(PanelDetalle.lista(filas));
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(javafx.scene.control.ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPrefViewportHeight(Math.min(200, 58.0 * filas.size()));
        return Formulario.seccion("Llegó de más o no venía", null, scroll);
    }

    private void decidir(LlegadaSurtidoService.Sobrante x, Runnable despues) {
        Dialogo d = new Dialogo("¿Qué se hace con esto?", x.surtidoFolio() + " · " + x.sucursal() + " · " + x.producto() + " · "
                + Cantidades.formatear(x.unidad(), x.cantidad()), "mdi2c-check-decagram-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(580);
        Segmentado<LlegadaSurtidoService.Decision> decision = new Segmentado<>();
        for (LlegadaSurtidoService.Decision y : LlegadaSurtidoService.Decision.values()) {
            decision.opcion(y, y.nombre());
        }
        String seQueda = "Sale del almacén y entra a la tienda con el precio que ya tiene ahí."
                + (x.credito() ? " Se le carga a su crédito." : "");
        Label ayuda = Ui.texto(seQueda, "campo-ayuda");
        ayuda.setWrapText(true);
        decision.valorProperty().addListener((o, v, y) -> {
            d.limpiarError();
            ayuda.setText(y == LlegadaSurtidoService.Decision.SE_QUEDA ? seQueda
                    : "Dile a la tienda que lo regrese. En el sistema nunca salió del almacén: no se mueve nada.");
        });
        TextField nota = new TextField();
        nota.setPromptText("Ej. Se cargó por error en lugar de la crema");
        d.setContenido(new VBox(6, decision, ayuda), com.cremerias.puntoventa.ui.componentes.FotosSurtido.botonVer(a.ctx(),
                a.dialogos(), a.usuario(), x.surtidoId(), x.surtidoFolio()), Formulario.opcional("Nota", nota));
        Runnable guardar = () -> {
            LlegadaSurtidoService.Decision elegida = decision.getValor();
            String texto = nota.getText();
            UnaSolaComputadora.revisar(a.ctx().sincronizador(), a.dialogos(), d, List.of(com.cremerias.puntoventa.sync.Apartados.deMas(x.id())), () -> false,
                    "Guardar", "la mercancía y la deuda de la tienda se cuentan doble",
                    () -> a.guardar(d, elegida == LlegadaSurtidoService.Decision.SE_QUEDA ? x.producto() + " ya está en " + x.sucursal()
                    : "Queda anotado que regresa al almacén", () -> {
                var producto = a.admin().productos().listar().stream().filter(p -> p.id().equals(x.productoId())).findFirst()
                        .orElseThrow(() -> new IllegalStateException("Ese producto ya no está en el catálogo."));
                var tienda = a.admin().sucursales().listar().stream().filter(s -> s.id().equals(x.sucursalId())).findFirst()
                        .orElseThrow(() -> new IllegalStateException("Esa sucursal ya no existe."));
                a.admin().llegadas().aclarar(x, tienda, producto, elegida, texto, a.usuario());
                return null;
            }, () -> {
                cargar();
                despues.run();
            }));
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.vigilarCambios(decision, nota);
        a.dialogos().mostrar(d);
    }

    private void aclarar(RecepcionSurtidoService.Diferencia dif, Runnable despues) {
        boolean danado = dif.motivo() == RecepcionSurtidoService.Motivo.DANADO;
        Dialogo d = new Dialogo("Aclarar diferencia", dif.surtidoFolio() + " · " + dif.producto() + " · "
                + (danado ? "llegaron dañados " : "no llegaron ") + Cantidades.formatear(dif.unidad(), dif.cantidad()),
                "mdi2c-check-decagram-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(640);
        Segmentado<RecepcionSurtidoService.Decision> decision = new Segmentado<>();
        // Si lo mandó otra tienda, lo que no llegó regresa con ella y no al almacén.
        String tienda = a.admin().recepciones().tiendaQueLoMando(dif.surtidoId()).orElse(null);
        for (RecepcionSurtidoService.Decision x : RecepcionSurtidoService.Decision.values()) {
            decision.opcion(x, tienda != null && x == RecepcionSurtidoService.Decision.REINGRESO_ALMACEN
                    ? "Se quedó en " + tienda : danado && x == RecepcionSurtidoService.Decision.SI_LLEGO ? "Sí llegó bien" : x.nombre());
        }
        String regresa = tienda == null ? "La mercancía vuelve a la existencia del almacén (al costo con que salió)."
                : "La mercancía vuelve a la existencia de " + tienda + ".";
        Label ayuda = Ui.texto("", "campo-ayuda");
        decision.valorProperty().addListener((o, x, y) -> ayuda.setText(y == RecepcionSurtidoService.Decision.REINGRESO_ALMACEN
                ? regresa : y == RecepcionSurtidoService.Decision.SI_LLEGO ? "Entra al inventario de " + dif.sucursal()
                + (dif.internoCentavos() > 0 && !dif.cobradaAlSalir() ? " y lo debe: " + Dinero.formatear(dif.internoCentavos()) + "."
                : ".") : "La mercancía se perdió: no regresa a ningún inventario y baja la ganancia, al costo."));
        ayuda.setText(regresa);
        if (danado) {
            // Lo dañado en el traslado normalmente no se puede volver a vender.
            decision.setValor(RecepcionSurtidoService.Decision.PERDIDA);
        }
        ToggleSwitch pagaTienda = new ToggleSwitch("Que lo pague la tienda: " + Dinero.formatear(dif.internoCentavos()));
        Label ayudaPaga = Ui.texto("Apagado, la tienda solo debe lo que recibió bien y la pérdida es de la sede.", "campo-ayuda");
        VBox bloquePaga = new VBox(6, pagaTienda, ayudaPaga);
        // Lo que regresó al almacén no se le cobra a nadie.
        bloquePaga.visibleProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(() -> dif.internoCentavos() > 0
                && decision.getValor() == RecepcionSurtidoService.Decision.PERDIDA, decision.valorProperty()));
        bloquePaga.managedProperty().bind(bloquePaga.visibleProperty());
        TextField nota = new TextField();
        nota.setPromptText(danado ? "Ej. Se rompió la caja en el camino" : "Ej. Se quedó en la camioneta");
        // Si lo llevó un chofer, ayuda saber qué contó al salir. Sin internet no sale nada.
        Label chofer = Ui.texto("", "campo-ayuda");
        chofer.setWrapText(true);
        chofer.visibleProperty().bind(chofer.textProperty().isNotEmpty());
        chofer.managedProperty().bind(chofer.visibleProperty());
        Cargador.ejecutar(() -> RutasDatos.loQueCargo(a.ctx().sincronizador().nube(), dif.surtidoId(), dif.producto()),
                x -> chofer.setText(x == null ? "" : x), e -> { });
        d.setContenido(chofer, Formulario.campo("¿Qué pasó?", new VBox(6, decision, ayuda)), bloquePaga,
                com.cremerias.puntoventa.ui.componentes.FotosSurtido.botonVer(a.ctx(), a.dialogos(), a.usuario(),
                        dif.surtidoId(), dif.surtidoFolio()),
                Formulario.opcional("Nota", nota));
        String aclaracionId = Ids.nuevo();
        Runnable guardar = () -> {
            RecepcionSurtidoService.Decision decisionElegida = decision.getValor();
            boolean absorbeCentral = !bloquePaga.isVisible() || !pagaTienda.isSelected();
            String texto = nota.getText();
            UnaSolaComputadora.revisar(a.ctx().sincronizador(), a.dialogos(), d, List.of(com.cremerias.puntoventa.sync.Apartados.diferencia(
                    dif.recepcionDetalleId())), () -> false, "Aclarar", "la mercancía o la deuda de la tienda se cuenta doble",
                    () -> a.guardar(d, "Diferencia aclarada", () -> a.admin().recepciones().aclarar(aclaracionId, dif, decisionElegida,
                    absorbeCentral, texto, a.usuario()), () -> {
                cargar();
                despues.run();
            }));
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Aclarar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.vigilarCambios(decision, pagaTienda, nota);
        a.dialogos().mostrar(d);
    }

    /** El QR del pedido de un surtido ya registrado (si el chofer llega después). */
    private void qrPedido(SurtidoService.Resumen s) {
        java.util.Map<String, com.cremerias.puntoventa.model.ProductoCatalogo> porId = new java.util.HashMap<>();
        a.admin().productos().listar().forEach(p -> porId.put(p.id(), p));
        java.util.List<SurtidoService.Linea> lineas = new java.util.ArrayList<>();
        for (SurtidoService.CantidadSurtida c : a.admin().surtidos().cantidades(s.id())) {
            var p = porId.get(c.productoId());
            if (p != null) {
                lineas.add(new SurtidoService.Linea(p, c.cantidad(), java.util.Map.of()));
            }
        }
        com.cremerias.puntoventa.ui.componentes.DialogoQrPedido.mostrar(a.dialogos(),
                "Surtido " + s.folio() + " · " + s.sucursal(), lineas, null);
    }

    private void ticket(SurtidoService.Resumen s) {
        Cargador.ejecutar(() -> a.admin().surtidos().detalle(s.id()),
                d -> DialogoTicket.mostrar(a.dialogos(), a.avisos(), "Surtido " + s.folio(),
                        s.sucursal() + " · " + Dinero.formatear(s.costoCentavos()), TicketTexto.lineasSurtido(d), null),
                e -> a.avisos().error("No se pudo preparar el ticket: " + AdminContexto.mensaje(e)));
    }
}
