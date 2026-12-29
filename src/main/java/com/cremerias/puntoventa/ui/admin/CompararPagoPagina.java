package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.ComisionService.Pago;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.stream.IntStream;

/** Lo que se le paga hoy a cada quien contra pagarle solo una parte de la ganancia. No cambia ningún pago. */
public class CompararPagoPagina extends Pagina {

    private final Cargador carga = new Cargador();
    private ComboBox<YearMonth> mes;
    private TextField porcentaje;
    private boolean elegido;
    private BarraHerramientas barra;
    private TablaDatos<Pago> tabla;
    private ResumenMetricas.Metrica hoy;
    private ResumenMetricas.Metrica solo;
    private ResumenMetricas.Metrica igual;

    public CompararPagoPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Sueldo o comisión";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Sueldo o comisión", "Compara lo que pagas hoy con pagar solo una parte de la ganancia. "
                + "Es para decidir: no cambia ningún pago.");
        ResumenMetricas resumen = new ResumenMetricas();
        hoy = resumen.agregar("Pagas hoy").principal();
        solo = resumen.agregar("Solo con comisión");
        igual = resumen.agregar("Para pagar lo mismo");
        mes = new ComboBox<>(FXCollections.observableArrayList(
                IntStream.rangeClosed(0, 11).mapToObj(i -> YearMonth.now().minusMonths(i)).toList()));
        // El mes en curso todavía no tiene todas sus ventas ni sueldos.
        mes.setValue(YearMonth.now().minusMonths(1));
        mes.setConverter(Combos.mes());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(mes);
        mes.setAccessibleText("Mes");
        mes.valueProperty().addListener((o, x, y) -> cargar());
        porcentaje = new TextField("5");
        porcentaje.setId("pago-porcentaje");
        Campos.soloNumeros(porcentaje, 0);
        porcentaje.setPrefColumnCount(4);
        porcentaje.setAlignment(Pos.CENTER_RIGHT);
        porcentaje.setAccessibleText("Porcentaje de la ganancia");
        porcentaje.textProperty().addListener((o, x, y) -> pintar());
        Label antes = new Label("Pagar");
        Label despues = new Label("% de la ganancia");
        antes.getStyleClass().add("etiqueta-filtro");
        despues.getStyleClass().add("etiqueta-filtro");
        HBox prueba = new HBox(6, antes, porcentaje, despues);
        prueba.setAlignment(Pos.CENTER_LEFT);
        barra = new BarraHerramientas();
        barra.buscador("Buscar empleado");
        barra.agregar(mes);
        barra.agregar(prueba);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(Pago::usuarioId);
        tabla.dosLineas("Empleado", Pago::nombre, p -> "Sueldo " + Dinero.formatear(p.sueldo())
                + " · comisión " + Dinero.formatear(p.comision())).flexible(260);
        tabla.dinero("Ganancia que dejó", Pago::ganancia).ancho(150).ayuda("Precio menos costo. No cuenta lo que entró sin costo.");
        tabla.dinero("Sueldo", Pago::sueldo).ancho(116).oculta().siempreEnExcel()
                .ayuda("Sueldo y comida de las semanas que empiezan en el mes.");
        tabla.dinero("Comisión", Pago::comision).ancho(116).oculta().siempreEnExcel();
        tabla.dinero("Pagas hoy", Pago::total).ancho(120).clase("columna-fuerte");
        tabla.dinero("Solo comisión", this::simulado).ancho(126).clase("columna-fuerte");
        tabla.texto("Pagarías", p -> {
            long d = simulado(p) - p.total();
            return d == 0 ? "Lo mismo" : Dinero.formatear(Math.abs(d)) + (d > 0 ? " más" : " menos");
        }).ancho(140);
        tabla.setVacio(new EstadoVacio("mdi2s-scale-balance", "No hay ventas ni sueldos en ese mes.", "Elige otro mes."));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos a nadie con ese nombre.", () -> barra.limpiar()));
        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(resumen, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    private BigDecimal pct() {
        try {
            return new BigDecimal(porcentaje.getText().strip());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private long simulado(Pago p) {
        return p.conPorcentaje(pct());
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
        tabla.cargando("Comparando pagos…");
        carga.cargar(() -> a.admin().comisiones().compararPagos(m, a.usuario()), lista -> {
            // Recién empezado el negocio, el mes pasado está vacío: se enseña el que sí tiene ventas.
            if (lista.isEmpty() && !elegido && !m.equals(YearMonth.now())) {
                elegido = true;
                mes.setValue(YearMonth.now());
                return;
            }
            elegido = true;
            tabla.setDatos(lista);
            pintar();
        }, e -> tabla.error("No se pudieron comparar los pagos.", AdminContexto.mensaje(e), this::cargar));
    }

    private void pintar() {
        long pagado = tabla.datos().stream().mapToLong(Pago::total).sum();
        long comision = tabla.datos().stream().mapToLong(this::simulado).sum();
        long ganancia = tabla.datos().stream().mapToLong(p -> Math.max(0, p.ganancia())).sum();
        long sinSueldo = tabla.datos().stream().filter(p -> p.sueldo() == 0).count();
        hoy.setValor(Dinero.formatear(pagado)).setContexto(sinSueldo > 0 ? "Falta el sueldo de "
                        + Texto.plural(sinSueldo, "persona", "personas") : "Sueldos y comisiones")
                .setTono(sinSueldo > 0 ? Etiqueta.Tono.AVISO : Etiqueta.Tono.NEUTRO);
        long d = comision - pagado;
        solo.setValor(Dinero.formatear(comision)).setContexto(d == 0 ? "Lo mismo que hoy"
                : Dinero.formatear(Math.abs(d)) + (d > 0 ? " más que hoy" : " menos que hoy"));
        igual.setValor(ganancia <= 0 || pagado == 0 ? "—" : String.format(java.util.Locale.US, "%.1f %%", pagado * 100.0 / ganancia))
                .setContexto("De la ganancia");
        tabla.tabla().refresh();
        filtrar();
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(p -> Texto.contiene(t, p.nombre()));
        barra.exportar(tabla, "Sueldo o comisión");
        barra.setResultados(Texto.plural(tabla.mostrados(), "empleado", "empleados"));
    }
}
