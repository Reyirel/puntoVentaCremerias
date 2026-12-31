package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.service.VentaService;
import com.cremerias.puntoventa.service.admin.ResumenDiaService;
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

    private record Datos(List<VentaService.Registro> ventas, long devuelto, long ganancia, List<Sucursal> sucursales,
                         ResumenDiaService.Camiones camiones) {
    }

    private final Cargador carga = new Cargador();
    /** Lo devuelto en estas fechas, de cualquier venta. */
    private long devueltoPeriodo;
    private long gananciaPeriodo;
    /** Lo de los choferes no es de ninguna caja: sin decirlo, parecía que faltaban ventas. */
    private final Label camiones = Ui.texto("", "campo-ayuda");
    private DatePicker desde;
    private DatePicker hasta;
    private ComboBox<Sucursal> sucursal;
    private ToggleButton soloCanceladas;
    private ToggleButton conPerdida;
    private BarraHerramientas barra;
    private TablaDatos<VentaService.Registro> tabla;
    private ResumenMetricas.Metrica metricaTotal;
    private ResumenMetricas.Metrica metricaGanancia;
    private ResumenMetricas.Metrica metricaTickets;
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
        metricaGanancia = resumen.agregar("Ganancia");
        metricaTickets = resumen.agregar("Tickets");
        metricaCanceladas = resumen.agregar("Canceladas");

        Pestanas pestanas = new Pestanas();
        var todas = pestanas.agregar("Todas");
        soloCanceladas = pestanas.agregar("Solo canceladas");
        conPerdida = pestanas.agregar("Con pérdida");
        pestanas.seleccionProperty().addListener((o, x, y) -> filtrar());
        metricaCanceladas.alPulsar("Ver solo las ventas canceladas", () -> soloCanceladas.setSelected(true));
        metricaGanancia.alPulsar("Ver las ventas con pérdida", () -> conPerdida.setSelected(true));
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
        HBox periodo = com.cremerias.puntoventa.ui.componentes.AtajosPeriodo.fila(del, desde, al, hasta);
        periodo.setAlignment(Pos.CENTER_LEFT);

        barra = new BarraHerramientas();
        barra.buscador("Buscar folio o cajero");
        sucursal = barra.filtro("Sucursal", new ComboBox<>(), TODAS, s -> s.id() == null ? s.nombre()
                : Formatos.sucursal(s));
        sucursal.setValue(TODAS);
        sucursal.valueProperty().addListener((o, x, y) -> cargar());
        barra.agregar(periodo);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(VentaService.Registro::id);
        tabla.fecha("Fecha", VentaService.Registro::fecha, Formatos.FECHA_HORA_CORTA).ancho(124);
        tabla.dosLineas("Folio", VentaService.Registro::folio, VentaService.Registro::sucursal).ancho(210).minimo(200);
        tabla.texto("Cajero", VentaService.Registro::cajero).flexible(150);
        tabla.texto("Pago", v -> v.metodos().isEmpty() ? "—" : v.metodos()).ancho(124);
        tabla.dinero("Total", VentaService.Registro::totalCentavos).ancho(104);
        tabla.formato("Ganancia", v -> v.gananciaCentavos() == null ? Long.MIN_VALUE : v.gananciaCentavos(),
                        (v, g) -> v.gananciaCentavos() == null ? (v.cancelada() ? "—" : "Sin costo") : Dinero.formatear(g))
                .numero().ancho(112).minimo(92).ayuda("Lo que quedó de la venta menos lo que costó la mercancía.");
        // En el Excel, sumar «Quedó» da lo mismo que la pantalla.
        tabla.dinero("Devuelto", VentaService.Registro::devueltoCentavos).ancho(104).oculta().siempreEnExcel();
        tabla.dinero("Quedó", VentaService.Registro::netoCentavos).ancho(104).oculta().siempreEnExcel();
        tabla.marcar("con-perdida", VentaService.Registro::conPerdida);
        tabla.etiqueta("Estado", VentaService.Registro::estado, c -> c,
                c -> switch (c) {
                    case "Cancelada" -> Etiqueta.Tono.PELIGRO;
                    case "Completada" -> Etiqueta.Tono.EXITO;
                    default -> Etiqueta.Tono.AVISO;
                }).ancho(140);
        tabla.acciones(Accion.<VentaService.Registro>boton("mdi2r-receipt-text-outline", "Ver ticket", this::verTicket));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos ventas con estos filtros.", barra::limpiar));
        VBox zona = Ui.panelTabla(barra, tabla);

        javafx.scene.layout.VBox.setVgrow(zona, javafx.scene.layout.Priority.ALWAYS);
        camiones.managedProperty().bind(camiones.visibleProperty());
        camiones.setVisible(false);
        pagina.getChildren().addAll(resumen, camiones, pestanas, zona);
        return Ui.ajustable(pagina, zona, 320);
    }

    @Override
    public void abrir(String seccion) {
        if ("hoy".equals(seccion)) {
            desde.setValue(LocalDate.now());
            hasta.setValue(LocalDate.now());
        }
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
        Sucursal s = sucursal.getValue();
        String sucursalId = s == null ? null : s.id();
        tabla.cargando("Cargando ventas…");
        carga.cargar(() -> new Datos(a.ctx().ventas().listar(sucursalId, d, h, a.usuario()),
                a.ctx().ventas().devueltoEn(sucursalId, d, h, a.usuario()),
                a.ctx().ventas().gananciaEn(sucursalId, d, h, a.usuario()), a.admin().sucursales().tiendas(),
                new ResumenDiaService(a.ctx().database()).camiones(d, h)), datos -> {
            List<Sucursal> opciones = new ArrayList<>();
            opciones.add(TODAS);
            datos.sucursales().stream().filter(x -> !x.esAlmacen()).forEach(opciones::add);
            if (!opciones.equals(sucursal.getItems())) {
                Sucursal elegida = sucursal.getValue();
                sucursal.setItems(FXCollections.observableArrayList(opciones));
                sucursal.setValue(elegida == null || elegida.id() == null ? TODAS : opciones.stream()
                        .filter(x -> Objects.equals(x.id(), elegida.id())).findFirst().orElse(TODAS));
            }
            devueltoPeriodo = datos.devuelto();
            gananciaPeriodo = datos.ganancia();
            camiones.setVisible(sucursalId == null && datos.camiones().tickets() > 0);
            camiones.setText("Aparte, los camiones vendieron " + Dinero.formatear(datos.camiones().ventas()) + " en "
                    + Texto.plural(datos.camiones().tickets(), "venta", "ventas") + ". Se ven en «Rutas y camiones».");
            tabla.setVacio(vacio(d));
            tabla.setDatos(datos.ventas());
            filtrar();
        }, e -> tabla.error("No se pudieron cargar las ventas.", AdminContexto.mensaje(e), this::cargar));
    }

    /** Sin ventas en un periodo corto se ofrece ver más días con un clic. */
    private EstadoVacio vacio(LocalDate primerDia) {
        LocalDate semana = LocalDate.now().minusDays(6);
        LocalDate mes = LocalDate.now().minusDays(29);
        LocalDate propuesto = primerDia.isAfter(semana) ? semana : primerDia.isAfter(mes) ? mes : null;
        EstadoVacio e = new EstadoVacio("mdi2c-cash-register", "No hay ventas en estas fechas.",
                propuesto == null ? "Elige otro periodo en el botón de fechas." : null);
        return propuesto == null ? e : e.accion(propuesto == semana ? "Ver los últimos 7 días" : "Ver los últimos 30 días",
                "mdi2c-calendar-range", () -> {
                    hasta.setValue(LocalDate.now());
                    desde.setValue(propuesto);
                });
    }

    private void filtrar() {
        String t = barra.busqueda();
        boolean canceladas = soloCanceladas.isSelected();
        boolean perdidas = conPerdida.isSelected();
        tabla.setFiltro(v -> (!canceladas || v.cancelada()) && (!perdidas || v.conPerdida()) && Texto.contiene(t, v.folio(), v.cajero(),
                        v.metodos(), v.sucursal(), v.estado()));
        // Que no haya canceladas ni pérdidas es buena noticia, no un filtro equivocado.
        tabla.setSinResultados(t.isEmpty() && (canceladas || perdidas)
                ? new EstadoVacio("mdi2c-check-circle-outline", perdidas ? "Ninguna venta dejó pérdida en estas fechas."
                        : "No se canceló ninguna venta en estas fechas.", null).tono("exito")
                : !t.isEmpty() && desde.getValue() != null && desde.getValue().isAfter(LocalDate.now().minusDays(29))
                ? new EstadoVacio("mdi2m-magnify", "No está en estas fechas.", "Puede ser de otro día.")
                        .accion("Buscar en los últimos 30 días", "mdi2c-calendar-search", () -> {
                            hasta.setValue(LocalDate.now());
                            desde.setValue(LocalDate.now().minusDays(29));
                        })
                : EstadoVacio.sinResultados("No encontramos ventas con estos filtros.", barra::limpiar));
        // Las tarjetas cuentan todo el periodo: ver solo las canceladas no debe dejar lo vendido en $0.
        List<VentaService.Registro> todas = tabla.datos().stream().filter(v -> Texto.contiene(t, v.folio(), v.cajero(),
                v.metodos(), v.sucursal(), v.estado())).toList();
        List<VentaService.Registro> validas = todas.stream().filter(v -> !v.cancelada()).toList();
        // Buscando algo solo se sabe lo devuelto de esas ventas; sin buscar, lo que se devolvió en estas fechas.
        long devuelto = t != null && !t.isBlank() ? validas.stream().mapToLong(VentaService.Registro::devueltoCentavos).sum()
                : devueltoPeriodo;
        long total = validas.stream().mapToLong(VentaService.Registro::totalCentavos).sum() - devuelto;
        long canceladasN = todas.stream().filter(VentaService.Registro::cancelada).count();
        metricaTotal.setValor(Dinero.formatear(total)).setContexto(devuelto == 0
                ? Formatos.periodo(desde.getValue(), hasta.getValue())
                : "Ya sin " + Dinero.formatear(devuelto) + " de devoluciones");
        List<VentaService.Registro> conCosto = validas.stream().filter(v -> v.gananciaCentavos() != null).toList();
        long ganancia = t != null && !t.isBlank()
                ? conCosto.stream().mapToLong(VentaService.Registro::gananciaCentavos).sum() : gananciaPeriodo;
        long perdidasN = tabla.datos().stream().filter(VentaService.Registro::conPerdida).count();
        long sinCosto = validas.size() - conCosto.size();
        Pestanas.setContador(conPerdida, (int) perdidasN, true);
        metricaGanancia.setValor(conCosto.isEmpty() && ganancia == 0 ? "—" : Dinero.formatear(ganancia))
                .setContexto(perdidasN > 0 ? Texto.plural(perdidasN, "venta con pérdida", "ventas con pérdida")
                        : sinCosto > 0 ? "Sin contar " + sinCosto + " sin costo" : "Sin restar gastos")
                .setTono(perdidasN > 0 ? Etiqueta.Tono.PELIGRO : null);
        // El promedio va como detalle de los tickets: tres números arriba se leen de un vistazo, cuatro no.
        metricaTickets.setValor(validas.size()).setContexto(validas.isEmpty() ? "Sin contar canceladas"
                : Dinero.formatear(total / validas.size()) + " cada uno");
        metricaCanceladas.setValor(canceladasN).setContexto("El ticket dice por qué")
                .setTono(canceladasN > 0 ? Etiqueta.Tono.AVISO : null);
        barra.exportar(tabla, "Ventas");
        barra.setResultados(tabla.cuantos("venta", "ventas"), validas.isEmpty() || tabla.visibles().stream().allMatch(VentaService.Registro::cancelada) ? "" : "Total "
                // Sin otro filtro, el mismo total de arriba.
                + Dinero.formatear(tabla.mostrados() == todas.size() ? total : tabla.visibles().stream()
                .filter(v -> !v.cancelada()).mapToLong(v -> v.totalCentavos() - v.devueltoCentavos()).sum()));
    }

    private void verTicket(VentaService.Registro v) {
        Cargador.ejecutar(() -> a.ctx().ventas().ticket(v.id()), (Ticket t) -> DialogoTicket.mostrar(a.dialogos(),
                a.avisos(), "Ticket " + t.folio(), v.sucursal() + " · " + (t.cancelada()
                        ? "Cancelada" + (v.motivoCancelacion() == null ? "" : ": " + v.motivoCancelacion())
                        : "Total " + Dinero.formatear(t.totalCentavos()) + (v.gananciaCentavos() == null ? ""
                                : v.conPerdida() ? " · se perdieron " + Dinero.formatear(-v.gananciaCentavos())
                                : " · ganancia " + Dinero.formatear(v.gananciaCentavos()))), TicketTexto.lineasCopia(t), null),
                e -> a.avisos().error("No se pudo abrir el ticket: " + AdminContexto.mensaje(e)));
    }
}
