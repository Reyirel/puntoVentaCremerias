package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.admin.ReportesService.Mayoreo;
import com.cremerias.puntoventa.service.admin.ReportesService.ReporteMayoreo;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** Qué se vende a precio de mayoreo, cuánto se deja de cobrar y cuánto se gana con eso. */
public class MayoreoPagina extends Pagina {

    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private final Cargador carga = new Cargador();
    private ComboBox<Sucursal> sucursal;
    private ComboBox<YearMonth> mes;
    private BarraHerramientas barra;
    private TablaDatos<Mayoreo> tabla;
    private ResumenMetricas.Metrica vendido;
    private ResumenMetricas.Metrica descuento;
    private ResumenMetricas.Metrica ganancia;
    private boolean cambiandoOpciones;

    public MayoreoPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Ventas de mayoreo";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Ventas de mayoreo", "Lo que se vendió a precio de mayoreo, ya sin lo que regresaron los clientes.");
        ResumenMetricas resumen = new ResumenMetricas();
        vendido = resumen.agregar("Vendido a mayoreo").principal();
        descuento = resumen.agregar("Descuento que diste");
        ganancia = resumen.agregar("Ganancia");

        sucursal = new ComboBox<>(FXCollections.observableArrayList(TODAS));
        sucursal.setConverter(Combos.sucursal());
        sucursal.setAccessibleText("Sucursal");
        sucursal.setPrefWidth(BarraHerramientas.ANCHO_SUCURSAL);
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setValue(TODAS);
        sucursal.valueProperty().addListener((o, x, y) -> {
            if (!cambiandoOpciones) {
                cargar();
            }
        });
        mes = new ComboBox<>(FXCollections.observableArrayList(
                IntStream.rangeClosed(0, 11).mapToObj(i -> YearMonth.now().minusMonths(i)).toList()));
        mes.setValue(YearMonth.now());
        mes.setConverter(Combos.mes());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(mes);
        mes.setAccessibleText("Mes");
        mes.valueProperty().addListener((o, x, y) -> cargar());
        barra = new BarraHerramientas();
        barra.agregar(sucursal);
        barra.agregar(mes);
        barra.buscador("Buscar producto");
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(Mayoreo::productoId);
        tabla.texto("Producto", Mayoreo::producto).flexible(220);
        tabla.numero("Ventas", m -> (long) m.tickets(), Texto::numero).ancho(90);
        tabla.cantidad("Cantidad", Mayoreo::cantidad, Mayoreo::unidad).ancho(126);
        tabla.dinero("Vendido", Mayoreo::importe).ancho(130).clase("columna-fuerte");
        tabla.dinero("Descuento", Mayoreo::descuento).ancho(124)
                .ayuda("Lo que dejaste de cobrar por no venderlo a precio normal.");
        tabla.etiqueta("Ganancia", m -> m.ganancia() == null ? Long.MIN_VALUE : m.ganancia(),
                v -> v == Long.MIN_VALUE ? "Sin costo" : Dinero.formatear(v),
                v -> v == Long.MIN_VALUE ? Etiqueta.Tono.NEUTRO : v < 0 ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.EXITO)
                .ancho(130).ayuda("Lo cobrado menos lo que costó. No descuenta gastos ni sueldos.");
        tabla.setVacio(new EstadoVacio("mdi2t-tag-multiple-outline", "No hubo ventas de mayoreo en este mes.",
                "Los precios por cantidad se ponen en «Ganancias y promociones», en la pestaña de mayoreo."));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos ese producto.", () -> barra.limpiar()));
        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(resumen, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        String id = sucursal.getValue() == null ? null : sucursal.getValue().id();
        YearMonth m = mes.getValue();
        if (m == null) {
            return;
        }
        record Datos(List<Sucursal> tiendas, ReporteMayoreo reporte) {
        }
        tabla.cargando("Cargando mayoreo…");
        carga.cargar(() -> new Datos(a.admin().sucursales().tiendas(), a.admin().reportes().mayoreo(a.usuario(), id, m)), d -> {
            List<Sucursal> opciones = new ArrayList<>(List.of(TODAS));
            opciones.addAll(d.tiendas());
            cambiandoOpciones = true;
            sucursal.setItems(FXCollections.observableArrayList(opciones));
            sucursal.setValue(opciones.stream().filter(s -> id != null && id.equals(s.id())).findFirst().orElse(TODAS));
            cambiandoOpciones = false;
            pintar(d.reporte());
        }, e -> tabla.error("No se pudo cargar el mayoreo.", AdminContexto.mensaje(e), this::cargar));
    }

    private void pintar(ReporteMayoreo r) {
        tabla.setDatos(r.productos());
        filtrar();
        long importe = r.importe();
        vendido.setValor(Dinero.formatear(importe)).setContexto(r.ventaTotal() <= 0 ? "Sin ventas en el mes"
                : String.format(java.util.Locale.US, "%.1f %% de todo lo vendido", importe * 100.0 / r.ventaTotal()));
        descuento.setValor(Dinero.formatear(r.productos().stream().mapToLong(Mayoreo::descuento).sum()))
                .setContexto("Contra el precio normal");
        long sinCosto = r.productos().stream().filter(m -> m.ganancia() == null).count();
        long total = r.productos().stream().filter(m -> m.ganancia() != null).mapToLong(Mayoreo::ganancia).sum();
        ganancia.setValor(Dinero.formatear(total)).setTono(total < 0 ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.NEUTRO)
                .setContexto(sinCosto == 0 ? "Precio menos costo"
                        : "Sin contar " + Texto.plural(sinCosto, "producto sin costo", "productos sin costo"));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(m -> Texto.contiene(t, m.producto()));
        barra.exportar(tabla, "Mayoreo");
        barra.setResultados(Texto.plural(tabla.mostrados(), "producto", "productos"));
    }
}
