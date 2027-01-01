package com.cremerias.puntoventa.ui.admin;

import javafx.scene.control.TextField;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.service.admin.ReportesService;
import com.cremerias.puntoventa.service.admin.ReportesService.Comparacion;
import com.cremerias.puntoventa.service.admin.ReportesService.Contra;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.EnPalabras;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.IntStream;

/** Cuánto creció cada tienda contra el año pasado o contra el mes pasado, en dinero y en kilos. */
public class CompararPagina extends Pagina {

    private final Cargador carga = new Cargador();
    private ComboBox<YearMonth> mes;
    private Segmentado<Contra> contra;
    private BarraHerramientas barra;
    private TablaDatos<Comparacion> tabla;
    private ResumenMetricas.Metrica ahora;
    private ResumenMetricas.Metrica cambio;
    private ResumenMetricas.Metrica meta;

    public CompararPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Comparar";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Comparar", "Si cada tienda vende más o menos que antes. El mes que va corriendo se "
                + "compara hasta el mismo día y hora.");
        ResumenMetricas resumen = new ResumenMetricas();
        ahora = resumen.agregar("Vendido").principal();
        cambio = resumen.agregar("Cambio");
        meta = resumen.agregar("Para crecer " + ReportesService.CRECIMIENTO_ANUAL + " %");

        mes = new ComboBox<>(FXCollections.observableArrayList(
                IntStream.rangeClosed(0, 11).mapToObj(i -> YearMonth.now().minusMonths(i)).toList()));
        mes.setValue(YearMonth.now());
        mes.setConverter(Combos.mes());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(mes);
        mes.setAccessibleText("Mes");
        mes.valueProperty().addListener((o, x, y) -> cargar());
        contra = new Segmentado<Contra>().opcion(Contra.ANIO_PASADO, "Contra el año pasado")
                .opcion(Contra.MES_PASADO, "Contra el mes pasado");
        contra.valorProperty().addListener((o, x, y) -> cargar());
        barra = new BarraHerramientas();
        barra.buscador("Buscar sucursal");
        barra.setAlCambiar(this::filtrar);
        barra.agregar(mes);
        barra.agregar(contra);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(c -> c.sucursal().id());
        tabla.texto("Sucursal", c -> c.sucursal().nombre()).flexible(170);
        tabla.dinero("Vendido", Comparacion::ahora).ancho(130).clase("columna-fuerte");
        tabla.formato("Antes", Comparacion::antes, (c, v) -> v == 0 ? "—" : Dinero.formatear(v)).numero().ancho(130).ayuda("Hasta el mismo día, si el mes va corriendo.");
        tabla.etiqueta("Cambio", c -> c.cambioPct() == null ? Double.NEGATIVE_INFINITY : c.cambioPct(),
                CompararPagina::porcentaje, CompararPagina::tono).ancho(124);
        tabla.cantidad("Kilos", c -> kilos(c.gramosAhora()), c -> Unidad.KG).ancho(126);
        tabla.etiqueta("Cambio en kilos", c -> c.cambioKilosPct() == null ? Double.NEGATIVE_INFINITY : c.cambioKilosPct(),
                CompararPagina::porcentaje, CompararPagina::tono).ancho(140)
                .ayuda("Los kilos no cambian cuando suben los precios: dicen si de verdad se vende más.");
        tabla.acciones(Accion.<Comparacion>boton("mdi2t-target", "Usar +" + ReportesService.CRECIMIENTO_ANUAL
                + " % como meta", this::ponerMeta).si(c -> contra.getValor() == Contra.ANIO_PASADO
                && c.antesCompleto() > 0 && YearMonth.now().equals(mes.getValue())));
        tabla.setVacio(new EstadoVacio("mdi2s-storefront-outline", "No hay sucursales.", "Dalas de alta en «Sucursales»."));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos esa sucursal.", () -> barra.limpiar()));
        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(resumen, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    private static BigDecimal kilos(BigDecimal gramos) {
        return gramos.movePointLeft(3).setScale(1, java.math.RoundingMode.HALF_UP);
    }

    static String porcentaje(double v) {
        return v == Double.NEGATIVE_INFINITY ? "Sin datos" : String.format(java.util.Locale.US, "%+.1f %%", v);
    }

    private static Etiqueta.Tono tono(double v) {
        return v == Double.NEGATIVE_INFINITY || Math.abs(v) < 0.05 ? Etiqueta.Tono.NEUTRO
                : v > 0 ? Etiqueta.Tono.EXITO : Etiqueta.Tono.PELIGRO;
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        YearMonth m = mes.getValue();
        Contra c = contra.getValor();
        if (m == null || c == null) {
            return;
        }
        tabla.cargando("Comparando…");
        carga.cargar(() -> a.admin().reportes().comparar(a.usuario(), m, c, LocalDateTime.now()),
                lista -> pintar(lista, m, c),
                e -> tabla.error("No se pudo comparar.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(c -> Texto.contiene(t, c.sucursal().nombre(), c.sucursal().codigo()));
        barra.setResultados(tabla.cuantos("sucursal", "sucursales"), "Vendido "
                + Dinero.formatear(tabla.visibles().stream().mapToLong(Comparacion::ahora).sum()));
    }

    private boolean primera = true;

    private void pintar(List<Comparacion> lista, YearMonth m, Contra c) {
        if (primera) {
            primera = false;
            if (c == Contra.ANIO_PASADO && lista.stream().allMatch(x -> x.antes() == 0)) {
                contra.setValor(Contra.MES_PASADO); // el primer año todavía no hay con qué comparar
                return;
            }
        }
        // La que va peor, arriba; sin datos, al final.
        tabla.setDatos(lista.stream().sorted(java.util.Comparator.comparing(Comparacion::cambioPct,
                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))).toList());
        filtrar();
        barra.exportar(tabla, "Comparar");
        long hoy = lista.stream().mapToLong(Comparacion::ahora).sum();
        long otro = lista.stream().mapToLong(Comparacion::antes).sum();
        long completo = lista.stream().mapToLong(Comparacion::antesCompleto).sum();
        YearMonth anterior = c == Contra.ANIO_PASADO ? m.minusYears(1) : m.minusMonths(1);
        String nombre = EnPalabras.mes(anterior.getYear(), anterior.getMonthValue());
        ahora.setValor(Dinero.formatear(hoy)).setContexto(Cantidades.formatear(Unidad.KG,
                kilos(lista.stream().map(Comparacion::gramosAhora).reduce(BigDecimal.ZERO, BigDecimal::add))));
        if (otro <= 0) {
            cambio.setValor("Sin datos").setTono(Etiqueta.Tono.NEUTRO).setContexto(completo > 0
                    ? "A estas alturas de " + nombre + " todavía no se vendía" : "No hay de " + nombre);
        } else {
            // Solo las que ya vendían entonces: con las nuevas el cambio salía enorme sin que nadie vendiera más.
            long mismas = lista.stream().filter(x -> x.antes() > 0).mapToLong(Comparacion::ahora).sum();
            long nuevas = lista.stream().filter(x -> x.antes() == 0 && x.ahora() > 0).count();
            double pct = (mismas - otro) * 100.0 / otro;
            cambio.setValor(porcentaje(pct)).setTono(tono(pct)).setContexto(Dinero.formatear(Math.abs(mismas - otro))
                    + (mismas >= otro ? " más" : " menos")
                    + (nuevas == 0 ? "" : " · sin contar " + Texto.plural(nuevas, "tienda nueva", "tiendas nuevas")));
        }
        boolean conMeta = c == Contra.ANIO_PASADO;
        meta.setVisible(conMeta);
        meta.setManaged(conMeta);
        long hayQueVender = lista.stream().mapToLong(Comparacion::metaCrecimiento).sum();
        meta.setValor(completo > 0 ? Dinero.formatear(hayQueVender) : "—").setContexto(completo <= 0
                ? "Falta un año de ventas" : hoy >= hayQueVender ? "Ya lo lograste"
                : "Faltan " + Dinero.formatear(hayQueVender - hoy));
    }

    private void ponerMeta(Comparacion c) {
        YearMonth m = mes.getValue();
        String deMes = EnPalabras.mes(m.getYear(), m.getMonthValue());
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Usar esta meta en " + c.sucursal().nombre() + "?",
                "La meta de venta de " + deMes + " será " + Dinero.formatear(c.metaCrecimiento()) + ": lo que se vendió hace "
                        + "un año (" + Dinero.formatear(c.antesCompleto()) + ") más " + ReportesService.CRECIMIENTO_ANUAL
                        + " %. Si ya había una meta de venta, se cambia por esta.",
                "Usar esta meta", false, () -> a.enFondo("Meta de " + c.sucursal().nombre() + " guardada", () -> {
                    var indicadores = a.ctx().indicadores();
                    // Las otras metas (kilos, artículos por ticket y ganancia) se quedan como estaban.
                    var actual = indicadores.metaCapturada(a.usuario(), c.sucursal().id(), m.getYear(), m.getMonthValue());
                    return indicadores.guardarMeta(a.usuario(), c.sucursal().id(), m.getYear(), m.getMonthValue(),
                            c.metaCrecimiento(), actual.flatMap(x -> x.kilosGramos()).orElse(null),
                            actual.flatMap(x -> x.articulosTicket()).orElse(null),
                            actual.flatMap(x -> x.utilidadPct()).orElse(null));
                }, this::cargar));
    }
}
