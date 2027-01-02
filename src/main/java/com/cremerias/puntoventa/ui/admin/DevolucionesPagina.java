package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.DevolucionService;
import com.cremerias.puntoventa.service.admin.DevolucionSucursalService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoTicket;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Pestanas;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.TicketTexto;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Devoluciones: las de clientes (se hacen en las cajas; aquí se consultan) y las de las sucursales al
 * almacén, que se registran aquí. El supervisor la usa con su sucursal fija y solo ve las de sus clientes.
 */
public class DevolucionesPagina extends Pagina {

    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private record Datos(List<DevolucionService.Resumen> clientes, List<DevolucionSucursalService.Resumen> sucursales,
                         List<Sucursal> lista) {
    }

    private final Cargador carga = new Cargador();
    private ToggleButton pestanaClientes;
    private ToggleButton pestanaSucursales;
    private DatePicker desde;
    private DatePicker hasta;
    private ComboBox<Sucursal> sucursal;
    private BarraHerramientas barraClientes;
    private BarraHerramientas barraSucursales;
    private TablaDatos<DevolucionService.Resumen> clientes;
    private TablaDatos<DevolucionSucursalService.Resumen> sucursales;
    private ResumenMetricas.Metrica metricaReembolsado;
    private ResumenMetricas.Metrica metricaPerdida;
    private ResumenMetricas.Metrica metricaSucursales;
    private HBox periodo;
    /** Sucursal del supervisor; {@code null} = administrador. */
    private final Sucursal fija;
    /** Abre la devolución de un cliente en la caja del supervisor (se hace sobre su ticket). */
    private final Runnable enCaja;

    public DevolucionesPagina(AdminContexto a) {
        this(a, null, null);
    }

    public DevolucionesPagina(AdminContexto a, Sucursal fija, Runnable enCaja) {
        super(a);
        this.fija = fija;
        this.enCaja = enCaja;
    }

    @Override
    public String titulo() {
        return "Devoluciones";
    }

    @Override
    public TextField busqueda() {
        return (pestanaClientes.isSelected() ? barraClientes : barraSucursales).campoBusqueda();
    }

    @Override
    protected Node construir() {
        Button nueva = Ui.principal(fija == null ? "Devolución de sucursal" : "Devolución de un cliente",
                "mdi2k-keyboard-return");
        nueva.setOnAction(e -> {
            if (fija == null) {
                DialogoDevolucionSucursal.mostrar(a, this::alRegistrar);
            } else {
                enCaja.run();
            }
        });
        VBox pagina = Ui.pagina("Devoluciones", fija == null
                ? "Lo que regresaron los clientes en las cajas y lo que las sucursales devolvieron al almacén."
                : "Lo que regresaron los clientes de " + fija.nombre() + ".", nueva);
        ResumenMetricas resumen = new ResumenMetricas();
        metricaReembolsado = resumen.agregar("Reembolsado a clientes").principal();
        metricaPerdida = resumen.agregar("No vendible (lo que costó)");
        metricaSucursales = resumen.agregar("De sucursales al almacén");

        Pestanas pestanas = new Pestanas();
        pestanaClientes = pestanas.agregar("De clientes");
        pestanaSucursales = pestanas.agregar("De sucursales al almacén");
        if (fija != null) {
            pestanas.setVisible(false);
            pestanas.setManaged(false);
            pestanaSucursales.setDisable(true);
            ResumenMetricas.quitar(metricaSucursales);
            // Lo que costó la mercancía solo lo ve la sede principal.
            ResumenMetricas.quitar(metricaPerdida);
        }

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

        barraClientes = new BarraHerramientas();
        barraClientes.buscador("Buscar folio, ticket o motivo");
        sucursal = barraClientes.filtro("Sucursal", new ComboBox<>(), TODAS, s -> s.id() == null ? s.nombre()
                : Formatos.sucursal(s));
        sucursal.setValue(TODAS);
        sucursal.valueProperty().addListener((o, x, y) -> cargar());
        if (fija != null) {
            sucursal.setVisible(false);
            sucursal.setManaged(false);
        }
        barraClientes.agregar(periodo);
        barraClientes.setAlCambiar(this::filtrar);
        clientes = new TablaDatos<>(Diseno.Densidad.NORMAL);
        clientes.setClave(DevolucionService.Resumen::id);
        clientes.fecha("Fecha", DevolucionService.Resumen::fecha, null).ancho(120);
        if (fija == null) {
            clientes.texto("Folio", DevolucionService.Resumen::folio).ancho(162).minimo(162);
            clientes.dosLineas("Sucursal", DevolucionService.Resumen::sucursal, d -> "Ticket " + d.ventaFolio()).flexible(206)
                    .exportar(DevolucionService.Resumen::sucursal);
            clientes.texto("Ticket", DevolucionService.Resumen::ventaFolio).ancho(190).oculta().siempreEnExcel();
        } else {
            clientes.dosLineas("Folio", DevolucionService.Resumen::folio, d -> "Ticket " + d.ventaFolio()).ancho(210).minimo(210);
        }
        clientes.etiqueta("Tipo", DevolucionService.Resumen::tipo, t -> t == DevolucionService.Tipo.CAMBIO ? "Cambio"
                : "Devolución", t -> Etiqueta.Tono.NEUTRO).ancho(128).minimo(124);
        clientes.dosLineas("Reembolso", d -> Dinero.formatear(d.reembolsoCentavos()), d -> d.metodo() == DevolucionService.Metodo.EFECTIVO ? "Efectivo"
                : d.metodo().nombre()).ancho(110).minimo(104);
        if (fija == null) {
            clientes.dinero("No vendible", DevolucionService.Resumen::costoNoVendibleCentavos).ancho(112).minimo(110)
                    .ayuda("Costo de lo que regresó dañado o caducado (no vuelve a venderse).");
        }
        clientes.dosLineas("Motivo", DevolucionService.Resumen::motivo, d -> "Atendió " + d.usuario()
                + (d.autorizo() == null || d.autorizo().equals(d.usuario()) ? "" : " · autorizó " + d.autorizo())).flexible(180);
        clientes.acciones(Accion.<DevolucionService.Resumen>boton("mdi2p-printer-outline", "Comprobante", this::comprobante));
        clientes.setVacio(new EstadoVacio("mdi2k-keyboard-return", "No hay devoluciones de clientes en estas fechas.",
                fija == null ? "Se registran en la caja con F7 o desde «Ventas del turno»."
                        : "Cuando un cliente regrese algo, regístralo con «Devolución de un cliente»."));
        clientes.setSinResultados(EstadoVacio.sinResultados("No encontramos devoluciones con estos filtros.",
                barraClientes::limpiar));
        VBox vistaClientes = Ui.panelTabla(barraClientes, clientes);

        barraSucursales = new BarraHerramientas();
        barraSucursales.buscador("Buscar folio, sucursal o motivo");
        barraSucursales.setAlCambiar(this::filtrar);
        sucursales = new TablaDatos<>(Diseno.Densidad.NORMAL);
        sucursales.setClave(DevolucionSucursalService.Resumen::id);
        sucursales.fecha("Fecha", DevolucionSucursalService.Resumen::fecha, null).ancho(120);
        sucursales.texto("Folio", DevolucionSucursalService.Resumen::folio).ancho(162).minimo(162);
        sucursales.texto("Sucursal", DevolucionSucursalService.Resumen::sucursal).ancho(180);
        sucursales.numero("Productos", DevolucionSucursalService.Resumen::productos, String::valueOf).ancho(96);
        sucursales.dinero("Lo que costó", DevolucionSucursalService.Resumen::costoCentavos).ancho(120);
        sucursales.dinero("Nota de crédito", DevolucionSucursalService.Resumen::notaCreditoCentavos).ancho(140)
                .ayuda("Lo que se le descontó de su deuda.");
        sucursales.dosLineas("Motivo", DevolucionSucursalService.Resumen::motivo, d -> "Registró " + d.usuario())
                .flexible(220);
        sucursales.acciones(Accion.<DevolucionSucursalService.Resumen>boton("mdi2u-undo", "Deshacer", this::deshacer)
                .si(DevolucionSucursalService.Resumen::sePuedeDeshacer));
        sucursales.setVacio(new EstadoVacio("mdi2k-keyboard-return", "No hay devoluciones de sucursales en estas fechas.",
                "Cuando una regrese mercancía, regístrala con «Devolución de sucursal»."));
        sucursales.setSinResultados(EstadoVacio.sinResultados("No encontramos devoluciones con esa búsqueda.",
                barraSucursales::limpiar));
        VBox vistaSucursales = Ui.panelTabla(barraSucursales, sucursales);

        StackPane zona = new StackPane(vistaClientes);
        pestanas.seleccionProperty().addListener((o, x, y) -> {
            zona.getChildren().setAll(pestanaClientes.isSelected() ? vistaClientes : vistaSucursales);
            if (periodo.getParent() instanceof javafx.scene.layout.Pane padre) {
                padre.getChildren().remove(periodo);
            }
            (pestanaClientes.isSelected() ? barraClientes : barraSucursales).agregar(periodo);
        });
        VBox.setVgrow(zona, Priority.ALWAYS);
        pagina.getChildren().addAll(resumen, pestanas, zona);
        return Ui.ajustable(pagina, zona, 320);
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    /** Recién registrada: se ve en su pestaña. */
    private void alRegistrar() {
        pestanaSucursales.setSelected(true);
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
        Sucursal s = fija != null ? fija : sucursal.getValue();
        String sucursalId = s == null ? null : s.id();
        clientes.cargando("Cargando devoluciones…");
        sucursales.cargando("Cargando devoluciones…");
        carga.cargar(() -> new Datos(a.ctx().devoluciones().listar(sucursalId, d, h, a.usuario()),
                fija != null ? List.of() : a.admin().devolucionesSucursal().listar(d, h, null, a.usuario()), // su pestaña no enseña el filtro: van todas
                fija != null ? List.of(fija) : a.admin().sucursales().activas()), datos -> {
            List<Sucursal> opciones = new ArrayList<>();
            opciones.add(TODAS);
            datos.lista().stream().filter(x -> !x.esAlmacen()).forEach(opciones::add);
            if (fija == null && !opciones.equals(sucursal.getItems())) {
                Sucursal elegida = sucursal.getValue();
                sucursal.setItems(FXCollections.observableArrayList(opciones));
                sucursal.setValue(elegida == null || elegida.id() == null ? TODAS : opciones.stream()
                        .filter(x -> Objects.equals(x.id(), elegida.id())).findFirst().orElse(TODAS));
            }
            clientes.setDatos(datos.clientes());
            sucursales.setDatos(datos.sucursales());
            filtrar();
        }, e -> {
            clientes.error("No se pudieron cargar las devoluciones.", AdminContexto.mensaje(e), this::cargar);
            sucursales.error("No se pudieron cargar las devoluciones.", AdminContexto.mensaje(e), this::cargar);
        });
    }

    private void filtrar() {
        String t = barraClientes.busqueda();
        clientes.setFiltro(d -> Texto.contiene(t, d.folio(), d.ventaFolio(), d.motivo(), d.usuario(), d.sucursal()));
        String ts = barraSucursales.busqueda();
        sucursales.setFiltro(d -> Texto.contiene(ts, d.folio(), d.sucursal(), d.motivo()));
        List<DevolucionService.Resumen> visibles = clientes.visibles();
        metricaReembolsado.setValor(Dinero.formatear(visibles.stream().mapToLong(DevolucionService.Resumen::reembolsoCentavos)
                .sum())).setContexto(Formatos.periodo(desde.getValue(), hasta.getValue()));
        long perdida = visibles.stream().mapToLong(DevolucionService.Resumen::costoNoVendibleCentavos).sum();
        metricaPerdida.setValor(Dinero.formatear(perdida)).setContexto("Dañado o caducado")
                .setTono(perdida > 0 ? Etiqueta.Tono.AVISO : null);
        metricaSucursales.setValor(Dinero.formatear(sucursales.visibles().stream()
                        .mapToLong(DevolucionSucursalService.Resumen::costoCentavos).sum()))
                .setContexto(Texto.plural(sucursales.visibles().size(), "devolución", "devoluciones") + " (lo que costó)");
        barraClientes.exportar(clientes, "Devoluciones de clientes");
        barraClientes.setResultados(clientes.cuantos("devolución", "devoluciones"));
        barraSucursales.exportar(sucursales, "Devoluciones de sucursales");
        barraSucursales.setResultados(sucursales.cuantos("devolución", "devoluciones"));
    }

    private void deshacer(DevolucionSucursalService.Resumen d) {
        com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(a.dialogos(), "¿Deshacer esta devolución?",
                "La mercancía sale del almacén y vuelve a " + d.sucursal() + (d.notaCreditoCentavos() > 0
                        ? ", que otra vez debe " + Dinero.formatear(d.notaCreditoCentavos()) + "." : "."), "Deshacer", false,
                () -> a.enFondo("Devolución deshecha", () -> a.admin().devolucionesSucursal().deshacer(d.id(), a.usuario()),
                        this::cargar));
    }

    private void comprobante(DevolucionService.Resumen d) {
        Cargador.ejecutar(() -> a.ctx().devoluciones().comprobante(d.id()),
                r -> DialogoTicket.mostrar(a.dialogos(), a.avisos(), "Comprobante " + r.folio(),
                        d.sucursal() + " · " + Dinero.formatear(r.reembolsoCentavos()),
                        TicketTexto.lineasDevolucion(r, d.sucursal()), null),
                e -> a.avisos().error("No se pudo preparar el comprobante: " + AdminContexto.mensaje(e)));
    }
}
