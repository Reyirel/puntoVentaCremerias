package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.service.admin.ControlService.NoCuadro;
import com.cremerias.puntoventa.service.admin.ControlService.Que;
import com.cremerias.puntoventa.ui.componentes.AtajosPeriodo;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.scene.Node;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Qué faltó, llegó dañado o llegó de más en las entregas, y con quién se repite. */
public class DiferenciasPagina extends Pagina {

    private final Cargador carga = new Cargador();
    private final javafx.animation.PauseTransition alCambiarPeriodo =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(150));
    private DatePicker desde;
    private DatePicker hasta;
    private BarraHerramientas barra;
    private TablaDatos<NoCuadro> tabla;
    private ResumenMetricas.Metrica perdido;
    private ResumenMetricas.Metrica tienda;
    private ResumenMetricas.Metrica preparo;
    private ResumenMetricas.Metrica llevo;

    public DiferenciasPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Lo que no cuadró";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Lo que no cuadró", "Lo que faltó, llegó dañado o llegó de más al recibir en las tiendas.");
        ResumenMetricas resumen = new ResumenMetricas();
        perdido = resumen.agregar("Faltó (lo que costó)").principal();
        tienda = resumen.agregar("Donde más pasa");
        preparo = resumen.agregar("Quién lo preparó");
        llevo = resumen.agregar("Quién lo llevó");
        desde = new DatePicker(LocalDate.now().minusDays(6));
        hasta = new DatePicker(LocalDate.now());
        for (DatePicker p : List.of(desde, hasta)) {
            p.setEditable(false);
            p.setPrefWidth(150);
            p.valueProperty().addListener((o, x, y) -> alCambiarPeriodo.playFromStart());
        }
        alCambiarPeriodo.setOnFinished(e -> cargar());
        Label del = new Label("Del");
        Label al = new Label("al");
        del.getStyleClass().add("etiqueta-filtro");
        al.getStyleClass().add("etiqueta-filtro");
        barra = new BarraHerramientas();
        barra.buscador("Buscar producto, tienda o persona");
        barra.agregar(AtajosPeriodo.fila(del, desde, al, hasta));
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(NoCuadro::id);
        tabla.fecha("Se recibió", NoCuadro::fecha, Formatos.FECHA_HORA_CORTA).ancho(124);
        tabla.dosLineas("Producto", NoCuadro::producto, x -> x.sucursal() + " · " + x.surtidoFolio()).flexible(220);
        tabla.etiqueta("Qué pasó", NoCuadro::que, Que::nombre, q -> q.falto() ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.AVISO).ancho(128);
        tabla.cantidad("Cuánto", NoCuadro::cantidad, NoCuadro::unidad).ancho(104);
        tabla.formato("Costó", NoCuadro::costoCentavos, (x, v) -> v == 0 ? "—" : Dinero.formatear(v)).numero().ancho(124);
        tabla.dosLineas("Lo preparó", x -> alguien(x.preparo()), x -> "Lo llevó: " + alguien(x.llevo())).ancho(190);
        tabla.etiqueta("Se decidió", x -> x.decision() == null ? "" : x.decision(), v -> v.isEmpty() ? "Falta aclarar" : v,
                v -> v.isEmpty() ? Etiqueta.Tono.AVISO : Etiqueta.Tono.NEUTRO).ancho(190);
        tabla.setVacio(new EstadoVacio("mdi2c-check-circle-outline", "Todo llegó completo en estas fechas.", null).tono("exito"));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos nada con esa búsqueda.", () -> barra.limpiar()));
        tabla.setAlActivar(x -> {
            if (x.decision() == null) {
                a.irA().accept("surtidos#diferencias");
            }
        });
        tabla.acciones(Accion.<NoCuadro>boton("mdi2c-check", "Aclarar", x -> a.irA().accept("surtidos#diferencias"))
                .si(x -> x.decision() == null));
        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(resumen, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    private static String alguien(String nombre) {
        return nombre == null ? "Sin anotar" : nombre;
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        LocalDate d = desde.getValue();
        LocalDate h = hasta.getValue();
        if (d == null || h == null || h.isBefore(d)) {
            a.avisos().advertencia("Revisa las fechas: la primera debe ser antes de la segunda.");
            return;
        }
        tabla.cargando("Cargando entregas…");
        carga.cargar(() -> a.admin().control().noCuadro(a.usuario(), d, h), lista -> {
            tabla.setDatos(lista);
            long costo = lista.stream().mapToLong(NoCuadro::costoCentavos).sum();
            long faltan = lista.stream().filter(x -> x.que().falto()).count();
            perdido.setValor(Dinero.formatear(costo)).setTono(costo > 0 ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.NEUTRO)
                    .setContexto(Texto.plural(faltan, "producto", "productos"));
            masRepetido(tienda, lista, NoCuadro::sucursal);
            masRepetido(preparo, lista, NoCuadro::preparo);
            masRepetido(llevo, lista, NoCuadro::llevo);
            filtrar();
        }, e -> tabla.error("No se pudo cargar lo que no cuadró.", AdminContexto.mensaje(e), this::cargar));
    }

    private static void masRepetido(ResumenMetricas.Metrica metrica, List<NoCuadro> lista, Function<NoCuadro, String> quien) {
        lista.stream().filter(x -> quien.apply(x) != null).collect(Collectors.groupingBy(quien, Collectors.counting()))
                .entrySet().stream().max(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .ifPresentOrElse(e -> metrica.setValor(e.getKey()).setContexto(Texto.plural(e.getValue(), "vez", "veces")),
                        () -> metrica.setValor("—").setContexto(lista.isEmpty() ? "" : "Sin anotar"));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(x -> Texto.contiene(t, x.producto(), x.sucursal(), x.surtidoFolio(), x.preparo(), x.llevo(), x.recibio()));
        barra.exportar(tabla, "Lo que no cuadró");
        barra.setResultados(Texto.plural(tabla.mostrados(), "producto", "productos"));
    }
}
