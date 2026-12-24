package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.service.VentaService;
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
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Ventas de todas las cajas: buscar una venta por su folio o cajero, ver su ticket y revisar las
 * canceladas. Lo mismo que «Ventas» del panel web, pero con los datos de esta computadora.
 */
public class VentasPagina extends Pagina {

    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private record Datos(List<VentaService.Registro> ventas, List<Sucursal> sucursales) {
    }

    private final Cargador carga = new Cargador();
    private DatePicker desde;
    private DatePicker hasta;
    private ComboBox<Sucursal> sucursal;
    private ToggleButton soloCanceladas;
    private BarraHerramientas barra;
    private TablaDatos<VentaService.Registro> tabla;
    private ResumenMetricas.Metrica metricaTotal;
    private ResumenMetricas.Metrica metricaTickets;
    private ResumenMetricas.Metrica metricaPromedio;
    private ResumenMetricas.Metrica metricaCanceladas;

    public VentasPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Ventas";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Ventas", "Todas las ventas de las cajas, con su ticket. Busca una venta por su folio "
                + "o por el cajero, y revisa las canceladas.");
        ResumenMetricas resumen = new ResumenMetricas();
        metricaTotal = resumen.agregar("Vendido").principal();
        metricaTickets = resumen.agregar("Tickets");
        metricaPromedio = resumen.agregar("Ticket promedio");
        metricaCanceladas = resumen.agregar("Canceladas");

        Pestanas pestanas = new Pestanas();
        var todas = pestanas.agregar("Todas");
        soloCanceladas = pestanas.agregar("Solo canceladas");
        pestanas.seleccionProperty().addListener((o, x, y) -> filtrar());
        metricaCanceladas.alPulsar("Ver solo las ventas canceladas", () -> soloCanceladas.setSelected(true));
        metricaTickets.alPulsar("Ver todas las ventas", () -> todas.setSelected(true));

        desde = new DatePicker(LocalDate.now());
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
        HBox periodo = new HBox(8, del, desde, al, hasta,
                com.cremerias.puntoventa.ui.componentes.AtajosPeriodo.crear(desde, hasta));
        periodo.setAlignment(Pos.CENTER_LEFT);

        barra = new BarraHerramientas();
        barra.buscador("Buscar folio, cajero o forma de pago");
        sucursal = barra.filtro("Sucursal", new ComboBox<>(), TODAS, s -> s.id() == null ? s.nombre()
                : Formatos.sucursal(s));
        sucursal.setValue(TODAS);
        sucursal.valueProperty().addListener((o, x, y) -> cargar());
        barra.agregar(periodo);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(VentaService.Registro::id);
        tabla.fecha("Fecha", VentaService.Registro::fecha, Formatos.FECHA_HORA).ancho(142);
        tabla.dosLineas("Folio", VentaService.Registro::folio, VentaService.Registro::sucursal).ancho(220);
        tabla.texto("Cajero", VentaService.Registro::cajero).flexible(170);
        tabla.texto("Pago", v -> v.metodos().isEmpty() ? "—" : v.metodos()).ancho(150);
        tabla.dinero("Total", VentaService.Registro::totalCentavos).ancho(120);
        tabla.etiqueta("Estado", VentaService.Registro::cancelada, c -> c ? "Cancelada" : "Completada",
                c -> c ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.EXITO).ancho(120);
        tabla.acciones(Accion.<VentaService.Registro>boton("mdi2r-receipt", "Ver ticket", this::verTicket));
        tabla.setVacio(new EstadoVacio("mdi2c-cash-register", "No hay ventas en estas fechas.",
                "Cambia el periodo con «Del» y «al», o con el botón de atajos."));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos ventas con estos filtros.", barra::limpiar));
        VBox zona = Ui.panelTabla(barra, tabla);

        javafx.scene.layout.VBox.setVgrow(zona, javafx.scene.layout.Priority.ALWAYS);
        pagina.getChildren().addAll(resumen, pestanas, zona);
        return Ui.ajustable(pagina, zona, 320);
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
            a.avisos().advertencia("El periodo no es válido: «del» es después de «al».");
            return;
        }
        Sucursal s = sucursal.getValue();
        String sucursalId = s == null ? null : s.id();
        tabla.cargando("Cargando ventas…");
        carga.cargar(() -> new Datos(a.ctx().ventas().listar(sucursalId, d, h, a.usuario()),
                a.admin().sucursales().activas()), datos -> {
            List<Sucursal> opciones = new ArrayList<>();
            opciones.add(TODAS);
            datos.sucursales().stream().filter(x -> !x.esAlmacen()).forEach(opciones::add);
            if (!opciones.equals(sucursal.getItems())) {
                Sucursal elegida = sucursal.getValue();
                sucursal.setItems(FXCollections.observableArrayList(opciones));
                sucursal.setValue(elegida == null || elegida.id() == null ? TODAS : opciones.stream()
                        .filter(x -> Objects.equals(x.id(), elegida.id())).findFirst().orElse(TODAS));
            }
            tabla.setDatos(datos.ventas());
            filtrar();
        }, e -> tabla.error("No se pudieron cargar las ventas.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        boolean canceladas = soloCanceladas.isSelected();
        tabla.setFiltro(v -> (!canceladas || v.cancelada()) && (t.isEmpty() || Texto.contiene(v.folio(), t)
                || Texto.contiene(v.cajero(), t) || Texto.contiene(v.metodos(), t) || Texto.contiene(v.sucursal(), t)));
        List<VentaService.Registro> todas = tabla.visibles();
        List<VentaService.Registro> validas = todas.stream().filter(v -> !v.cancelada()).toList();
        long total = validas.stream().mapToLong(VentaService.Registro::totalCentavos).sum();
        long canceladasN = todas.stream().filter(VentaService.Registro::cancelada).count();
        String fechas = Formatos.FECHA_CORTA.format(desde.getValue()) + " – " + Formatos.FECHA_CORTA.format(hasta.getValue());
        metricaTotal.setValor(Dinero.formatear(total)).setContexto(fechas);
        metricaTickets.setValor(String.valueOf(validas.size())).setContexto("Sin contar canceladas");
        metricaPromedio.setValor(validas.isEmpty() ? "—" : Dinero.formatear(total / validas.size()))
                .setContexto("Por cada ticket");
        metricaCanceladas.setValor(String.valueOf(canceladasN)).setContexto("Revisa el motivo en su ticket")
                .setTono(canceladasN > 0 ? Etiqueta.Tono.AVISO : null);
        barra.exportar(tabla, "Ventas");
        barra.setResultados(Texto.plural(tabla.mostrados(), "venta", "ventas"));
    }

    private void verTicket(VentaService.Registro v) {
        Cargador.ejecutar(() -> a.ctx().ventas().ticket(v.id()), (Ticket t) -> DialogoTicket.mostrar(a.dialogos(),
                a.avisos(), "Ticket " + t.folio(), v.sucursal() + " · " + (t.cancelada()
                        ? "Cancelada" + (v.motivoCancelacion() == null ? "" : ": " + v.motivoCancelacion())
                        : "Total " + Dinero.formatear(t.totalCentavos())), TicketTexto.lineasVenta(t), null),
                e -> a.avisos().error("No se pudo abrir el ticket: " + AdminContexto.mensaje(e)));
    }
}
