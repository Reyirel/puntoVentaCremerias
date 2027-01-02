package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.service.admin.CreditoService;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoTicket;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Crédito de cada sucursal con el almacén: cargos por lo que recibió (a precio interno),
 * abonos, notas de crédito (devoluciones, diferencias de entrega, cancelaciones), las notas que
 * siguen pendientes y la antigüedad del saldo.
 */
public class CreditoPagina extends Pagina {

    /** Movimiento con el saldo que dejó (se calcula en orden cronológico con los movimientos reales). */
    private record Linea(CreditoService.Movimiento movimiento, long saldoDespues, boolean quitado) {
    }

    private enum Vista { MOVIMIENTOS, PENDIENTES }

    /** Lo que se carga de la sucursal elegida. */
    private record DatosSucursal(List<CreditoService.Movimiento> movimientos, List<CreditoService.NotaPendiente> pendientes,
                                 CreditoService.Antiguedad antiguedad) {
    }

    private final Cargador carga = new Cargador();
    private final Cargador cargaMovimientos = new Cargador();
    private BarraHerramientas barra;
    private TablaDatos<CreditoService.Saldo> saldos;
    private TablaDatos<Linea> movimientos;
    private TablaDatos<CreditoService.NotaPendiente> pendientes;
    private Label antiguedad;
    private ResumenMetricas.Metrica metricaTotal;
    private ResumenMetricas.Metrica metricaConAdeudo;
    private Label titulo;
    private Label subtitulo;
    private Label saldo;
    private Label detalleSaldo;
    private Label sinAdeudo;
    private Button abonar;
    private VBox porConfirmar;
    private List<CreditoService.PagoPorConfirmar> pagos = List.of();
    private final Cargador cargaPagos = new Cargador();

    public CreditoPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Lo que deben";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Lo que deben",
                "Lo que cada sucursal le debe al almacén: sube cuando recibe sus surtidos y baja cuando paga.");
        ResumenMetricas resumen = new ResumenMetricas();
        metricaTotal = resumen.agregar("Total por cobrar").principal();
        metricaConAdeudo = resumen.agregar("Sucursales que deben");

        saldos = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        saldos.tabla().setAccessibleText("Lo que debe cada sucursal");
        saldos.setClave(s -> s.sucursal().id());
        saldos.dosLineas("Sucursal", s -> s.sucursal().nombre(), s -> s.sucursal().codigo()).flexible(150);
        saldos.nodo("Saldo", s -> {
            Label monto = new Label(Dinero.formatear(Math.abs(s.saldo())));
            monto.getStyleClass().add("celda-principal");
            VBox v = new VBox(3, monto);
            if (s.saldo() <= 0) { // aquí casi todas deben: la etiqueta solo dice lo distinto
                v.getChildren().add(Etiqueta.de(s.saldo() < 0 ? "A su favor" : "Al corriente", Etiqueta.Tono.EXITO));
            }
            v.setAlignment(Pos.CENTER_RIGHT);
            return v;
        }).ancho(130).numero().orden(Comparator.comparingLong(CreditoService.Saldo::saldo))
                .exportar(s -> Dinero.formatear(s.saldo()));
        saldos.setVacio(new EstadoVacio("mdi2s-storefront-outline", "No hay sucursales.", null).compacto());
        saldos.seleccionadoProperty().addListener((o, x, s) -> mostrar(s));
        saldos.setSinResultados(EstadoVacio.sinResultados("No encontramos esa sucursal.", () -> barra.limpiar()).compacto());
        barra = new BarraHerramientas();
        barra.buscador("Buscar sucursal");
        barra.setAlCambiar(this::filtrar);
        VBox panelSaldos = Ui.panelTabla(barra, saldos);
        panelSaldos.setPrefWidth(340);
        panelSaldos.setMinWidth(290); // en pantallas angostas cede la lista, no los movimientos
        panelSaldos.setMaxWidth(340);

        // Detalle de la sucursal elegida
        titulo = new Label("Elige una sucursal");
        titulo.getStyleClass().add("detalle-titulo");
        subtitulo = new Label();
        subtitulo.getStyleClass().add("detalle-subtitulo");
        saldo = new Label("—");
        saldo.getStyleClass().add("detalle-cifra");
        saldo.setMinWidth(Region.USE_PREF_SIZE); // la cantidad nunca se corta
        detalleSaldo = new Label();
        detalleSaldo.getStyleClass().add("campo-ayuda");
        detalleSaldo.setWrapText(true);
        detalleSaldo.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        Label etiquetaSaldo = new Label("Saldo pendiente");
        etiquetaSaldo.getStyleClass().add("dato-etiqueta");
        abonar = Ui.principal("Registrar abono", "mdi2c-cash-plus");
        abonar.setOnAction(e -> abonar(saldos.seleccionado()));
        abonar.setDisable(true);
        sinAdeudo = new Label("No debe nada.");
        sinAdeudo.getStyleClass().add("campo-ayuda");
        sinAdeudo.managedProperty().bind(sinAdeudo.visibleProperty());
        sinAdeudo.setVisible(false);
        VBox accion = new VBox(6, abonar, sinAdeudo);
        accion.setAlignment(Pos.TOP_RIGHT);
        accion.setMinWidth(Region.USE_PREF_SIZE);
        VBox textos = new VBox(2, titulo, subtitulo);
        VBox cifra = new VBox(2, etiquetaSaldo, saldo, detalleSaldo);
        HBox cabecera = new HBox(16, new VBox(14, textos, cifra), Ui.espacio(), accion);
        cabecera.setStyle("-fx-padding: 18 20 16 20;");

        movimientos = new TablaDatos<>(Diseno.Densidad.NORMAL);
        movimientos.tabla().setAccessibleText("Movimientos de la sucursal");
        movimientos.setClave(l -> l.movimiento().id());
        movimientos.fecha("Fecha", l -> l.movimiento().fecha(), Formatos.FECHA_CORTA,
                l -> Formatos.HORA.format(l.movimiento().fecha().atZone(java.time.ZoneId.systemDefault()))).ancho(108).minimo(106);
        movimientos.dosLineas("Movimiento", l -> l.movimiento().concepto().nombre()
                + (l.quitado() ? " (se quitó)" : ""), l -> l.movimiento().folio()).flexible(150).minimo(148);
        movimientos.formato("Monto", l -> l.movimiento().esCargo() ? l.movimiento().montoCentavos()
                        : -l.movimiento().montoCentavos(),
                (l, v) -> (v < 0 ? "−" : "+") + Dinero.formatear(Math.abs(v))).numero().ancho(114).minimo(110)
                .exportar(l -> Dinero.formatear(l.movimiento().esCargo() ? l.movimiento().montoCentavos()
                        : -l.movimiento().montoCentavos()))
                .ayuda("Los cargos suben el saldo (+) y los abonos lo bajan (−).");
        movimientos.dinero("Saldo", Linea::saldoDespues).ancho(112).minimo(110).ayuda("Saldo que quedó después del movimiento.");
        movimientos.nodo("Nota", this::notaConQuitar).flexible(160).minimo(70)
                .exportar(l -> l.movimiento().nota() == null ? "" : l.movimiento().nota());
        movimientos.texto("Registró", l -> l.movimiento().usuario()).ancho(150).oculta().siempreEnExcel();
        movimientos.setVacio(new EstadoVacio("mdi2c-credit-card-clock-outline", "Sin movimientos de crédito.",
                "Aparecen cuando recibe un surtido o al registrar abonos.").compacto());
        movimientos.setSinResultados(new EstadoVacio("mdi2c-credit-card-clock-outline", "Sin movimientos.", null));

        pendientes = new TablaDatos<>(Diseno.Densidad.NORMAL);
        pendientes.setClave(CreditoService.NotaPendiente::cargoId);
        pendientes.fecha("Fecha", CreditoService.NotaPendiente::fecha, Formatos.FECHA_CORTA).ancho(100);
        pendientes.texto("Surtido", CreditoService.NotaPendiente::folio).flexible(150);
        pendientes.dinero("Importe", CreditoService.NotaPendiente::importeCentavos).ancho(108);
        pendientes.dinero("Pagado", CreditoService.NotaPendiente::abonadoCentavos).ancho(108)
                .ayuda("Abonos y notas de crédito aplicados a esta nota (los abonos van primero a la más antigua).");
        pendientes.dinero("Pendiente", CreditoService.NotaPendiente::pendienteCentavos).ancho(108).clase("columna-fuerte");
        pendientes.etiqueta("Antigüedad", CreditoService.NotaPendiente::dias, d -> d + (d == 1 ? " día" : " días"),
                d -> d > 60 ? Etiqueta.Tono.PELIGRO : d > 30 ? Etiqueta.Tono.AVISO : Etiqueta.Tono.NEUTRO).ancho(104);
        pendientes.setVacio(new EstadoVacio("mdi2c-check-circle-outline", "Sin notas pendientes.",
                "Todos los surtidos que recibió esta sucursal están pagados.").compacto());
        Segmentado<Vista> vista = new Segmentado<Vista>().opcion(Vista.MOVIMIENTOS, "Movimientos")
                .opcion(Vista.PENDIENTES, "Notas pendientes");
        antiguedad = Ui.texto("", "campo-ayuda");
        Button excel = Ui.boton("Excel", "mdi2m-microsoft-excel", "flat", "small");
        excel.setAccessibleText("Exportar a Excel la cuenta de la sucursal");
        excel.setTooltip(new javafx.scene.control.Tooltip("Pasar a Excel lo que se ve de esta sucursal"));
        excel.setMinWidth(Region.USE_PREF_SIZE);
        excel.disableProperty().bind(saldos.seleccionadoProperty().isNull());
        excel.setOnAction(e -> {
            boolean notas = vista.valorProperty().getValue() == Vista.PENDIENTES;
            com.cremerias.puntoventa.ui.componentes.BarraHerramientas.exportar(excel, notas ? pendientes : movimientos,
                    (notas ? "Notas pendientes de " : "Cuenta de ") + saldos.seleccionado().sucursal().nombre(), debe());
        });
        Button pdf = Ui.boton("PDF", "mdi2f-file-pdf-box", "flat", "small");
        pdf.setAccessibleText("Guardar en PDF o imprimir la cuenta de la sucursal");
        pdf.setTooltip(new javafx.scene.control.Tooltip("Guardar en PDF o imprimir lo que se ve de esta sucursal"));
        pdf.setMinWidth(Region.USE_PREF_SIZE);
        pdf.disableProperty().bind(saldos.seleccionadoProperty().isNull());
        pdf.setOnAction(e -> {
            boolean notas = vista.valorProperty().getValue() == Vista.PENDIENTES;
            com.cremerias.puntoventa.ui.componentes.BarraHerramientas.pdf(pdf, notas ? pendientes : movimientos,
                    (notas ? "Notas pendientes de " : "Cuenta de ") + saldos.seleccionado().sucursal().nombre(), debe());
        });
        antiguedad.setWrapText(true);
        antiguedad.setMinHeight(Region.USE_PREF_SIZE);
        // En su propio renglón: junto a los botones, en una pantalla angosta quedaba en una columna de una palabra.
        antiguedad.managedProperty().bind(antiguedad.textProperty().isNotEmpty());
        HBox barraVista = new HBox(12, vista, Ui.espacio(), new HBox(excel, pdf));
        barraVista.setAlignment(Pos.CENTER_LEFT);
        barraVista.setStyle("-fx-padding: 0 20 12 20;");
        StackPane tablas = new StackPane(movimientos.tabla());
        vista.valorProperty().addListener((o, x, v) -> tablas.getChildren().setAll(v == Vista.PENDIENTES
                ? pendientes.tabla() : movimientos.tabla()));

        VBox.setMargin(antiguedad, new javafx.geometry.Insets(0, 20, 12, 20));
        VBox panelDetalle = new VBox(cabecera, barraVista, antiguedad, tablas);
        panelDetalle.getStyleClass().add("panel-tabla");
        VBox.setVgrow(tablas, Priority.ALWAYS);
        Diseno.recortarRedondeado(panelDetalle, Diseno.RADIO_PANEL);
        HBox.setHgrow(panelDetalle, Priority.ALWAYS);
        panelDetalle.setMinWidth(0);

        HBox cuerpo = new HBox(Diseno.ESPACIO_L, panelSaldos, panelDetalle);
        porConfirmar = new VBox(10);
        porConfirmar.setId("pagos-por-confirmar");
        porConfirmar.setVisible(false);
        porConfirmar.managedProperty().bind(porConfirmar.visibleProperty());
        pagina.getChildren().addAll(resumen, porConfirmar, cuerpo);
        return Ui.ajustable(pagina, cuerpo, 340);
    }

    @Override
    public void alMostrar() {
        cargaPagos.cargar(() -> a.admin().credito().porConfirmar(a.admin().sucursales().listar(), a.usuario()),
                this::pintarPagos, e -> pintarPagos(List.of()));
        saldos.cargando("Cargando saldos…");
        carga.cargar(() -> a.admin().credito().saldos(a.admin().sucursales().listar()), lista -> {
            // La que más debe, arriba.
            saldos.setDatos(lista.stream().sorted(Comparator.comparingLong(CreditoService.Saldo::saldo).reversed()).toList());
            long total = lista.stream().mapToLong(s -> Math.max(0, s.saldo())).sum();
            long conAdeudo = lista.stream().filter(s -> s.saldo() > 0).count();
            metricaTotal.setValor(Dinero.formatear(total))
                    .setContexto(total > 0 ? "Suma de los saldos pendientes" : "Ninguna sucursal debe al almacén");
            metricaConAdeudo.setValor(conAdeudo)
                    .setContexto("De " + Texto.plural(lista.size(), "sucursal", "sucursales"));
            if (saldos.seleccionado() == null && !saldos.visibles().isEmpty()) {
                CreditoService.Saldo inicial = saldos.visibles().getFirst();
                saldos.tabla().getSelectionModel().select(inicial);
            } else {
                mostrar(saldos.seleccionado());
            }
        }, e -> saldos.error("No se pudieron cargar los saldos.", AdminContexto.mensaje(e), this::alMostrar));
    }

    /** Lo que las tiendas ya sacaron de su caja para pagar: la sede solo dice si le llegó. */
    private void filtrar() {
        String t = barra.busqueda();
        saldos.setFiltro(s -> Texto.contiene(t, s.sucursal().nombre(), s.sucursal().codigo()));
        // Al quedar una sola, su cuenta se abre sin tener que tocarla.
        if (!t.isEmpty() && saldos.mostrados() == 1) {
            saldos.tabla().getSelectionModel().select(saldos.visibles().getFirst());
        }
    }

    private void pintarPagos(List<CreditoService.PagoPorConfirmar> lista) {
        pagos = lista;
        porConfirmar.getChildren().clear();
        porConfirmar.setVisible(!lista.isEmpty());
        for (CreditoService.PagoPorConfirmar p : lista) {
            Label que = new Label(p.sucursal().nombre() + " mandó " + Dinero.formatear(p.montoCentavos()));
            que.getStyleClass().add("celda-principal");
            Label cuando = Ui.texto("Lo sacó de su caja " + p.usuario() + " el "
                    + Formatos.FECHA_CORTA.format(p.fecha().atZone(java.time.ZoneId.systemDefault())), "campo-ayuda");
            VBox texto = new VBox(2, que, cuando);
            HBox.setHgrow(texto, Priority.ALWAYS);
            Button anotado = Ui.boton("Ya estaba anotado", null, "flat");
            anotado.setOnAction(e -> yaEstabaAnotado(p));
            Button recibido = Ui.principal("Ya lo recibí", "mdi2c-check");
            recibido.setOnAction(e -> cuantoLlego(p));
            HBox fila = new HBox(12, new org.kordamp.ikonli.javafx.FontIcon("mdi2c-cash-clock"), texto, anotado, recibido);
            fila.setAlignment(Pos.CENTER_LEFT);
            fila.getStyleClass().add("panel-tabla");
            fila.setStyle("-fx-padding: 12 16 12 16;");
            porConfirmar.getChildren().add(fila);
        }
    }

    private void yaEstabaAnotado(CreditoService.PagoPorConfirmar p) {
        a.enFondo("Listo: ese pago ya no se vuelve a abonar.", () -> a.admin().credito().descartar(p, a.usuario()),
                this::alMostrar);
    }

    /** La tienda ya no debe y llegó otro pago: solo quien tiene el dinero sabe si es otro o el que ya se anotó. */
    private void preguntarSiEsOtro(CreditoService.PagoPorConfirmar p, long llego, String porQue) {
        Dialogo d = new Dialogo("¿Es otro pago?", p.sucursal().nombre() + " ya no debe nada", "mdi2c-cash-clock",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(500);
        d.setContenido(Ui.texto("Si te llegaron otros " + Dinero.formatear(llego)
                        + ", pulsa «Es otro pago»: le quedan a favor para su próximo surtido.", "dialogo-texto"),
                Ui.texto("Si es el mismo dinero que ya habías anotado, pulsa «Ya estaba anotado»: se quita de la lista y su "
                        + "cuenta no cambia.", "dialogo-texto"));
        d.agregarBoton("Regresar", null, d::cerrar, "flat");
        d.agregarBoton("Ya estaba anotado", null, () -> {
            d.cerrar();
            yaEstabaAnotado(p);
        });
        d.agregarBoton("Es otro pago", "mdi2c-check", () -> {
            d.cerrar();
            confirmar(p, true, llego, porQue);
        }, "accent");
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);
    }

    /** Se cuenta antes de aceptarlo. Si llegó completo basta un Enter; si no, se dice cuánto y qué pasó. */
    private void cuantoLlego(CreditoService.PagoPorConfirmar p) {
        Dialogo d = new Dialogo("Dinero de " + p.sucursal().nombre(), "Lo sacó de su caja " + p.usuario(), "mdi2c-cash-check",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(500);
        CampoDinero llego = new CampoDinero().normal();
        llego.setCentavos(p.montoCentavos());
        Formulario.Campo campoLlego = Formulario.campo("¿Cuánto te llegó?", llego)
                .ayuda("De su caja salieron " + Dinero.formatear(p.montoCentavos()) + ". Cuéntalo antes de aceptar.");
        com.cremerias.puntoventa.ui.componentes.CampoMotivo motivo = new com.cremerias.puntoventa.ui.componentes.CampoMotivo(
                List.of("Contaron mal", "Se perdió en el camino", "Lo están revisando"));
        Formulario.Campo campoMotivo = Formulario.campo("¿Qué pasó con lo que faltó?", motivo);
        Runnable revisar = () -> {
            long falta = p.montoCentavos() - llego.centavosOCero();
            boolean falto = falta > 0 && llego.centavosOCero() > 0;
            campoLlego.setError(falta < 0 ? "De su caja solo salieron " + Dinero.formatear(p.montoCentavos()) + "." : null);
            campoMotivo.setVisible(falto);
            campoMotivo.setManaged(falto);
            campoMotivo.setError(null);
            if (falto) {
                campoMotivo.ayuda("Faltan " + Dinero.formatear(falta) + ": no se le abonan a la tienda.");
            }
        };
        llego.textProperty().addListener((o, x, y) -> revisar.run());
        revisar.run();
        d.setContenido(campoLlego, campoMotivo);
        Runnable aceptar = () -> {
            long cuanto = llego.centavosOCero();
            if (cuanto <= 0) {
                campoLlego.setError("Escribe cuánto te llegó.");
            } else if (cuanto < p.montoCentavos() && motivo.texto().isEmpty()) {
                campoMotivo.setError("Escribe qué pasó.");
                motivo.campo().requestFocus();
            } else if (cuanto <= p.montoCentavos()) {
                d.cerrar();
                confirmar(p, false, cuanto, motivo.texto());
            }
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Lo recibí", "mdi2c-check", aceptar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(aceptar);
        d.setFocoInicial(llego);
        a.dialogos().mostrar(d);
    }

    private void confirmar(CreditoService.PagoPorConfirmar p, boolean esOtro, long llego, String porQue) {
        try {
            CreditoService.Abono abono = a.admin().credito().confirmar(p, esOtro, llego, porQue, a.usuario());
            a.avisos().exito(p.sucursal().nombre() + (abono.saldoNuevo() < 0
                    ? " ya no debe nada y le quedan " + Dinero.formatear(-abono.saldoNuevo())
                    + " a favor: se descuentan de su próximo surtido."
                    : " queda debiendo " + Dinero.formatear(abono.saldoNuevo()) + "."));
        } catch (CreditoService.YaNoDebe e) {
            preguntarSiEsOtro(p, llego, porQue);
        } catch (RuntimeException e) {
            a.avisos().error(AdminContexto.mensaje(e));
        }
        alMostrar();
    }

    private void mostrar(CreditoService.Saldo s) {
        if (s == null) {
            titulo.setText("Elige una sucursal");
            subtitulo.setText("");
            saldo.setText("—");
            detalleSaldo.setText("");
            abonar.setDisable(true);
            sinAdeudo.setVisible(false);
            movimientos.setDatos(List.of());
            pendientes.setDatos(List.of());
            antiguedad.setText("");
            return;
        }
        titulo.setText(s.sucursal().nombre());
        subtitulo.setText("Código " + s.sucursal().codigo());
        saldo.setText(Dinero.saldo(s.saldo()));
        detalleSaldo.setText("Cargos " + Dinero.formatear(s.cargos()) + " · Abonos y notas de crédito "
                + Dinero.formatear(s.abonos()) + (s.enCamino() == 0 ? ""
                : "\nEn camino " + Dinero.formatear(s.enCamino()) + ": se cobra cuando lo reciba"));
        abonar.setDisable(s.saldo() <= 0);
        sinAdeudo.setText(s.saldo() < 0 ? "Lo que tiene a favor se descuenta de su próximo surtido."
                : "No debe nada.");
        sinAdeudo.setVisible(s.saldo() <= 0);
        movimientos.cargando("Cargando movimientos…");
        pendientes.cargando("Cargando notas…");
        String id = s.sucursal().id();
        LocalDate hoy = LocalDate.now();
        cargaMovimientos.cargar(() -> new DatosSucursal(a.admin().credito().movimientos(id),
                        a.admin().credito().notasPendientes(id, hoy), a.admin().credito().antiguedad(id, hoy)),
                datos -> {
                    movimientos.setDatos(conSaldo(datos.movimientos()));
                    pendientes.setDatos(datos.pendientes());
                    CreditoService.Antiguedad an = datos.antiguedad();
                    antiguedad.setText(deCuandoEs(an));
                },
                e -> {
                    movimientos.error("No se pudieron cargar los movimientos.", AdminContexto.mensaje(e), () -> mostrar(s));
                    pendientes.error("No se pudieron cargar las notas.", AdminContexto.mensaje(e), () -> mostrar(s));
                });
    }

    /** Saldo después de cada movimiento, recorriendo en orden cronológico. */
    private static List<Linea> conSaldo(List<CreditoService.Movimiento> lista) {
        List<CreditoService.Movimiento> cronologico = new ArrayList<>(lista);
        cronologico.sort(Comparator.comparing(CreditoService.Movimiento::fecha));
        Map<String, Long> saldoPorId = new HashMap<>();
        long acumulado = 0;
        for (CreditoService.Movimiento m : cronologico) {
            acumulado += m.esCargo() ? m.montoCentavos() : -m.montoCentavos();
            saldoPorId.put(m.id(), acumulado);
        }
        java.util.Set<String> quitados = CreditoService.quitados(lista);
        return lista.stream().map(m -> new Linea(m, saldoPorId.get(m.id()), quitados.contains(m.id()))).toList();
    }

    private Node notaConQuitar(Linea l) {
        String escrita = l.movimiento().nota();
        boolean conNota = escrita != null && !escrita.isBlank();
        Label nota = new Label(conNota ? escrita : "");
        nota.getStyleClass().add("celda-principal");
        Label quien = Ui.texto("Por " + l.movimiento().usuario(), "celda-secundaria");
        quien.setWrapText(false); // angosta partía el nombre a media palabra; completo sale al pasar el cursor
        for (Label x : List.of(nota, quien)) {
            x.setMinWidth(0);
            x.setTooltip(new javafx.scene.control.Tooltip(x.getText()));
        }
        VBox textos = conNota ? new VBox(1, nota, quien) : new VBox(quien);
        textos.setAlignment(Pos.CENTER_LEFT);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        Node quitar = botonQuitar(l);
        HBox fila = quitar == null ? new HBox(textos) : new HBox(6, textos, quitar);
        fila.setAlignment(Pos.CENTER_LEFT);
        return fila;
    }

    /** Solo los abonos se quitan: lo demás sale de un surtido o una devolución, y se corrige allá. */
    private Node botonQuitar(Linea l) {
        CreditoService.Movimiento m = l.movimiento();
        if (m.esCargo() || m.concepto() != CreditoService.Concepto.PAGO || l.quitado()) {
            return null;
        }
        Button quitar = Ui.boton("Quitar", null, "small", "flat");
        quitar.setAccessibleText("Quitar el abono " + m.folio());
        quitar.setTooltip(new javafx.scene.control.Tooltip("Si se anotó mal: la tienda vuelve a deber ese dinero"));
        quitar.setMinWidth(Region.USE_PREF_SIZE);
        String tienda = saldos.seleccionado().sucursal().nombre();
        quitar.setOnAction(e -> com.cremerias.puntoventa.ui.componentes.DialogoTexto.motivo(a.dialogos(),
                "Quitar el abono " + m.folio(), tienda + " vuelve a deber " + Dinero.formatear(m.montoCentavos())
                        + ". El abono se sigue viendo en su cuenta, con quién lo quitó."
                        + (m.referenciaId() == null ? "" : " El pago que salió de su caja vuelve a quedar por confirmar."),
                "mdi2c-cash-remove", "¿Por qué se quita?", "Ej. Era de otra tienda", "Quitar abono",
                List.of("Era de otra tienda", "Escribí mal la cantidad", "Estaba repetido"),
                motivo -> a.enFondo("Abono " + m.folio() + " quitado: " + tienda + " vuelve a deber "
                                + Dinero.formatear(m.montoCentavos()),
                        () -> a.admin().credito().quitarAbono(m.id(), motivo, a.usuario()), this::alMostrar)));
        return quitar;
    }

    private void abonar(CreditoService.Saldo s) {
        if (s == null || s.saldo() <= 0) {
            return;
        }
        Dialogo d = new Dialogo("Abono de " + s.sucursal().nombre(), "Código " + s.sucursal().codigo(),
                "mdi2c-cash-plus", Dialogo.Tono.ACENTO);
        d.setPrefWidth(500);
        CampoDinero monto = new CampoDinero().normal();
        monto.setPromptText("0.00");
        Formulario.Campo campoMonto = Formulario.campo("Monto del abono", monto)
                .ayuda("Saldo pendiente: " + Dinero.formatear(s.saldo()) + ". No puede ser mayor.");
        TextField nota = new TextField();
        nota.setPromptText("Ej. Transferencia, efectivo");
        Label despues = new Label(Dinero.formatear(s.saldo()));
        VBox resumen = Formulario.resumen("Saldo después del abono", despues);
        monto.textProperty().addListener((o, x, y) -> {
            campoMonto.setError(null);
            long restante = s.saldo() - monto.centavosOCero();
            // Un abono mayor que el saldo no se puede registrar: no se anticipa un saldo negativo.
            despues.setText(restante < 0 ? "—" : Dinero.formatear(restante));
            if (restante < 0) {
                campoMonto.setError("Es mayor que el saldo pendiente (" + Dinero.formatear(s.saldo()) + ").");
            }
        });
        // Lo más común: liquidar todo, o la mitad. Un clic en vez de teclear el monto.
        javafx.scene.control.Button todo = Ui.boton("Liquidar todo · " + Dinero.formatear(s.saldo()), "mdi2c-check-all", "small");
        todo.setOnAction(e -> {
            monto.setCentavos(s.saldo());
            monto.requestFocus();
        });
        javafx.scene.control.Button mitad = Ui.boton("La mitad · " + Dinero.formatear(s.saldo() / 2), null, "small", "flat");
        mitad.setOnAction(e -> {
            monto.setCentavos(s.saldo() / 2);
            monto.requestFocus();
        });
        mitad.setVisible(s.saldo() >= 2);
        mitad.setManaged(mitad.isVisible());
        javafx.scene.layout.HBox rapidos = new javafx.scene.layout.HBox(8, todo, mitad);
        // Cómo pagó: un clic llena la nota (se puede completar, ej. el número de transferencia).
        javafx.scene.layout.FlowPane formas = new javafx.scene.layout.FlowPane(6, 6);
        for (String forma : java.util.List.of("Efectivo", "Transferencia", "Depósito", "Cheque")) {
            javafx.scene.control.Button chip = Ui.boton(forma, null, "small");
            chip.setAccessibleText("Nota: " + forma);
            chip.setOnAction(e -> {
                nota.setText(forma + " ");
                nota.requestFocus();
                nota.end();
            });
            formas.getChildren().add(chip);
        }
        long enCamino = pagos.stream().filter(p -> p.sucursal().id().equals(s.sucursal().id()))
                .mapToLong(CreditoService.PagoPorConfirmar::montoCentavos).sum();
        Node yaMandado = Formulario.nota("mdi2c-cash-clock", "Ya mandó " + Dinero.formatear(enCamino)
                + " de su caja. Si es ese dinero, no lo anotes aquí: confírmalo con «Ya lo recibí».", "aviso");
        yaMandado.setVisible(enCamino > 0);
        yaMandado.setManaged(enCamino > 0);
        d.setContenido(yaMandado, campoMonto, rapidos, Formulario.opcional("Nota", nota), formas, resumen);
        long[] revisado = {0};
        Runnable guardar = () -> {
            long centavos = monto.centavosOCero();
            if (centavos <= 0) {
                campoMonto.setError("Escribe un monto mayor a cero.");
                return;
            }
            if (centavos > s.saldo()) {
                campoMonto.setError("Es mayor que el saldo pendiente (" + Dinero.formatear(s.saldo()) + ").");
                return;
            }
            var igual = revisado[0] == centavos ? java.util.Optional.<CreditoService.Movimiento>empty()
                    : a.admin().credito().abonoIgual(s.sucursal().id(), centavos, LocalDate.now());
            if (igual.isPresent()) {
                revisado[0] = centavos;
                d.mostrarError("Hoy ya anotaste un abono de " + Dinero.formatear(centavos) + " de " + s.sucursal().nombre()
                        + " (folio " + igual.get().folio() + ", " + Formatos.fechaHora(igual.get().fecha())
                        + "). Si es otro dinero, pulsa «Registrar abono» otra vez.");
                return;
            }
            String textoNota = nota.getText();
            d.enviar(() -> a.admin().credito().abonar(s.sucursal(), centavos, textoNota, a.usuario()), abono -> {
                d.cerrar();
                a.avisos().exito("Abono de " + Dinero.formatear(abono.montoCentavos()) + " registrado. "
                        + s.sucursal().nombre() + " queda con " + Dinero.formatear(abono.saldoNuevo())
                        + " · Folio " + abono.folio());
                alMostrar();
                DialogoTicket.mostrar(a.dialogos(), a.avisos(), "Abono " + abono.folio(),
                        s.sucursal().nombre() + " · " + Dinero.formatear(abono.montoCentavos()),
                        TicketTexto.lineasAbono(abono), null);
            });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Registrar abono", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(monto);
        d.vigilarCambios(monto, nota);
        a.dialogos().mostrar(d);
    }

    /** De cuándo es lo que debe: solo los plazos en los que de verdad hay deuda. */
    private static String deCuandoEs(CreditoService.Antiguedad an) {
        java.util.List<String> partes = new java.util.ArrayList<>();
        if (an.de0a30() != 0) {
            partes.add("Del último mes " + Dinero.formatear(an.de0a30()));
        }
        if (an.de31a60() != 0) {
            partes.add("de 1 a 2 meses " + Dinero.formatear(an.de31a60()));
        }
        if (an.de61a90() != 0) {
            partes.add("de 2 a 3 meses " + Dinero.formatear(an.de61a90()));
        }
        if (an.masDe90() != 0) {
            partes.add("de más de 3 meses " + Dinero.formatear(an.masDe90()));
        }
        return partes.isEmpty() ? "" : com.cremerias.puntoventa.ui.componentes.Texto.capitalizar(String.join(" · ", partes));
    }

    /** Lo que la sucursal debe hoy, para el encabezado de su estado de cuenta. */
    private String debe() {
        String cuanto = "Saldo de hoy: " + Dinero.saldo(saldos.seleccionado().saldo());
        return antiguedad.getText().isBlank() ? cuanto : cuanto + "  ·  " + antiguedad.getText();
    }
}
