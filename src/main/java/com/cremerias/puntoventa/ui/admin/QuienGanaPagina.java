package com.cremerias.puntoventa.ui.admin;

import javafx.scene.control.TextField;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.service.admin.ReportesService.Reparto;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.VBox;

import java.time.YearMonth;
import java.util.List;
import java.util.stream.IntStream;

/** La ganancia del mes, separada: cuánto es del almacén y cuánto de cada tienda. */
public class QuienGanaPagina extends Pagina {

    private final Cargador carga = new Cargador();
    private ComboBox<YearMonth> mes;
    private BarraHerramientas barra;
    private TablaDatos<Reparto> tabla;
    private ResumenMetricas.Metrica juntos;
    private ResumenMetricas.Metrica almacen;
    private ResumenMetricas.Metrica tiendas;

    public QuienGanaPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Quién gana";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Quién gana", "Cuánto de la ganancia es del almacén y cuánto de cada tienda y ruta, antes de gastos "
                + "y sueldos. Lo que se perdió ya está descontado.");
        ResumenMetricas resumen = new ResumenMetricas();
        juntos = resumen.agregar("Ganancia total").principal();
        almacen = resumen.agregar("Es del almacén");
        tiendas = resumen.agregar("Es de tiendas y rutas");

        mes = new ComboBox<>(FXCollections.observableArrayList(
                IntStream.rangeClosed(0, 11).mapToObj(i -> YearMonth.now().minusMonths(i)).toList()));
        mes.setValue(YearMonth.now());
        mes.setConverter(Combos.mes());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(mes);
        mes.setAccessibleText("Mes");
        mes.valueProperty().addListener((o, x, y) -> cargar());
        barra = new BarraHerramientas();
        barra.buscador("Buscar sucursal");
        barra.setAlCambiar(this::filtrar);
        barra.agregar(mes);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(r -> r.sucursal().id());
        tabla.texto("Sucursal", r -> r.sucursal().nombre()).flexible(170);
        tabla.dinero("Vendió", Reparto::venta).ancho(140);
        tabla.dinero("Ganó la sucursal", Reparto::tienda).ancho(150)
                .ayuda("Lo vendido menos lo que le cobró el almacén y lo que se le perdió.");
        tabla.dinero("Ganó el almacén", Reparto::almacen).ancho(156)
                .ayuda("Lo que le cobró a la tienda menos lo que le costó, de lo que ya se vendió.");
        tabla.dinero("Total", Reparto::ganancia).ancho(140).clase("columna-fuerte");
        tabla.setVacio(new EstadoVacio("mdi2s-storefront-outline", "No hay sucursales.", "Dalas de alta en «Sucursales»."));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos esa sucursal.", () -> barra.limpiar()));
        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(resumen, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        YearMonth m = mes.getValue();
        if (m == null) {
            return;
        }
        tabla.cargando("Calculando…");
        carga.cargar(() -> a.admin().reportes().quienGana(a.usuario(), m), this::pintar,
                e -> tabla.error("No se pudo calcular.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(r -> Texto.contiene(t, r.sucursal().nombre(), r.sucursal().codigo()));
        barra.setResultados(tabla.cuantos("sucursal", "sucursales"), "Ganancia "
                + Dinero.formatear(tabla.visibles().stream().mapToLong(Reparto::ganancia).sum()));
    }

    private void pintar(List<Reparto> lista) {
        tabla.setDatos(lista.stream().sorted(java.util.Comparator.comparingLong(Reparto::ganancia).reversed()).toList());
        filtrar();
        barra.exportar(tabla, "Quién gana");
        long recibido = lista.stream().mapToLong(Reparto::recibido).sum();
        juntos.setValor(Dinero.formatear(lista.stream().mapToLong(Reparto::ganancia).sum()))
                .setContexto("De " + Dinero.formatear(lista.stream().mapToLong(Reparto::venta).sum()) + " vendidos");
        long delAlmacen = lista.stream().mapToLong(Reparto::almacen).sum();
        // En $0 parece un error: es que no le sube nada a lo que manda.
        almacen.setValor(Dinero.formatear(delAlmacen)).setContexto(delAlmacen == 0 && recibido == 0
                ? "Entrega a lo que le costó" : "En lo que entregó: " + Dinero.formatear(recibido));
        tiendas.setValor(Dinero.formatear(lista.stream().mapToLong(Reparto::tienda).sum()))
                .setContexto("De lo que ya vendieron");
    }
}
