package com.cremerias.puntoventa.ui.admin;

import javafx.scene.control.TextField;
import com.cremerias.puntoventa.service.admin.ReportesService.Cierre;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Si al terminar el mes va a alcanzar: la venta al ritmo de ahora menos gastos, sueldos y mermas. */
public class CierreMesPagina extends Pagina {

    private final Cargador carga = new Cargador();
    private BarraHerramientas barra;
    private TablaDatos<Cierre> tabla;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;
    private ResumenMetricas.Metrica venta;
    private ResumenMetricas.Metrica pagos;
    private ResumenMetricas.Metrica queda;

    public CierreMesPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Fin de mes";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Fin de mes", "Cómo terminará el mes si se sigue vendiendo como en las últimas 4 semanas. "
                + "Es un cálculo: toca una sucursal para ver de dónde sale.");
        ResumenMetricas resumen = new ResumenMetricas();
        venta = resumen.agregar("Se venderá");
        pagos = resumen.agregar("Falta pagar");
        queda = resumen.agregar("Te quedará").principal();

        barra = new BarraHerramientas();
        barra.buscador("Buscar sucursal");
        barra.setAlCambiar(this::filtrar);
        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(c -> c.sucursal().id());
        tabla.dosLineas("Sucursal", c -> c.sucursal().nombre(), CierreMesPagina::confianza).flexible(200);
        var vendido = tabla.dinero("Lleva vendido", Cierre::vendido).ancho(130);
        tabla.dinero("Venderá", Cierre::venta).ancho(130);
        var gana = tabla.dinero("Ganará", Cierre::ganancia).ancho(130).ayuda("La venta menos lo que costó la mercancía.");
        var gastos = tabla.dinero("Lo que sale", CierreMesPagina::pagos).ancho(130)
                .ayuda("Gastos, sueldos y pérdidas (merma, dañado, faltante): lo ya registrado y lo que falta por pagar.");
        tabla.etiqueta("Le quedará", Cierre::queda, Dinero::formatear,
                v -> v < 0 ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.EXITO).ancho(140);
        tabla.setVacio(new EstadoVacio("mdi2s-storefront-outline", "No hay sucursales.", "Dalas de alta en «Sucursales»."));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos esa sucursal.", () -> barra.limpiar()));
        tabla.setAlActivar(c -> {
            mostrar(c);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, c) -> {
            if (c != null && maestro.estaAbierto()) {
                mostrar(c);
            }
        });
        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 560);
        maestro.setAlCerrar(() -> tabla.tabla().requestFocus());
        maestro.setAnchoCompleto(tabla.anchoNecesario());
        maestro.tablaReducidaProperty().addListener((o, x, reducida) -> {
            vendido.columna().setVisible(!reducida);
            gana.columna().setVisible(!reducida);
            gastos.columna().setVisible(!reducida);
        });
        pagina.getChildren().addAll(resumen, maestro);
        return Ui.ajustable(pagina, maestro, 320);
    }

    private static String confianza(Cierre c) {
        if (c.sucursal().esAlmacen()) {
            return "Solo lo que sale";
        }
        if (c.dias() == 0) {
            return "Sin ventas para calcular";
        }
        if (c.sinSueldos()) {
            return "Falta contar los sueldos";
        }
        return c.pocosDias() ? "Aproximado: solo " + Texto.plural(c.dias(), "día", "días") + " de ventas" : null;
    }

    private static long pagos(Cierre c) {
        return c.gastos() + c.gastosPorPagar() + c.nomina() + c.nominaPorPagar() + c.mermas();
    }

    @Override
    public void alMostrar() {
        tabla.cargando("Calculando…");
        carga.cargar(() -> a.admin().reportes().cierreDelMes(a.usuario(), LocalDate.now()), this::pintar,
                e -> tabla.error("No se pudo calcular el fin de mes.", AdminContexto.mensaje(e), this::alMostrar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(c -> Texto.contiene(t, c.sucursal().nombre(), c.sucursal().codigo()));
        barra.setResultados(tabla.cuantos("sucursal", "sucursales"), "Quedará "
                + Dinero.formatear(tabla.visibles().stream().mapToLong(Cierre::queda).sum()));
    }

    private void pintar(List<Cierre> lista) {
        // Primero las que no alcanzan.
        tabla.setDatos(lista.stream().sorted(java.util.Comparator.comparingLong(Cierre::queda)).toList());
        filtrar();
        barra.exportar(tabla, "Fin de mes");
        long total = lista.stream().mapToLong(Cierre::queda).sum();
        long faltaGastos = lista.stream().mapToLong(Cierre::gastosPorPagar).sum();
        long faltaNomina = lista.stream().mapToLong(Cierre::nominaPorPagar).sum();
        venta.setValor(Dinero.formatear(lista.stream().mapToLong(Cierre::venta).sum()))
                .setContexto("Llevas " + Dinero.formatear(lista.stream().mapToLong(Cierre::vendido).sum()));
        pagos.setValor(Dinero.formatear(faltaGastos + faltaNomina)).setContexto("Gastos y sueldos");
        boolean sinSueldos = lista.stream().anyMatch(Cierre::sinSueldos);
        long mal = lista.stream().filter(c -> c.queda() < 0 && !c.sucursal().esAlmacen()).count();
        queda.setValor(Dinero.formatear(total)).setTono(total < 0 ? Etiqueta.Tono.PELIGRO : sinSueldos || mal > 0 ? Etiqueta.Tono.AVISO : Etiqueta.Tono.EXITO)
                .setContexto(mal > 0 ? "En " + Texto.plural(mal, "tienda", "tiendas") + " no alcanza"
                        : sinSueldos ? "Falta contar sueldos" : "Ya con todo pagado");
        if (maestro.estaAbierto()) {
            if (tabla.seleccionado() != null) {
                mostrar(tabla.seleccionado());
            } else {
                maestro.cerrar();
            }
        }
    }

    private void mostrar(Cierre c) {
        detalle.setTitulo(c.sucursal().nombre(), "Al terminar el mes");
        detalle.setEtiquetas(c.queda() < 0 ? Etiqueta.de("No alcanza", Etiqueta.Tono.PELIGRO)
                : c.sinSueldos() ? Etiqueta.de("Faltan los sueldos", Etiqueta.Tono.AVISO)
                : Etiqueta.de("Alcanza", Etiqueta.Tono.EXITO));
        List<Node> partes = new ArrayList<>();
        if (c.queda() < 0) {
            Long extra = c.ventaExtraPorDia();
            partes.add(Ui.texto("Van a faltar " + Dinero.formatear(-c.queda()) + "." + (extra == null || c.sucursal().esAlmacen() ? ""
                    : " Para cubrirlo habría que vender " + Dinero.formatear(extra) + " más cada día que queda del mes."),
                    "texto-secundario"));
        }
        if (c.sinSueldos()) {
            partes.add(Ui.texto("No hay sueldos capturados en los últimos dos meses, así que le quedará menos de lo que "
                    + "dice aquí. Captúralos en «Gastos y sueldos», «Nómina».", "texto-secundario"));
        }
        if (!c.sucursal().esAlmacen()) {
            partes.add(PanelDetalle.seccion("Lo que entra",
                    PanelDetalle.dato("Lleva vendido", Dinero.formatear(c.vendido())),
                    PanelDetalle.dato("Terminará vendiendo", Dinero.formatear(c.venta())),
                    PanelDetalle.dato("De cada $100 gana", Dinero.formatear(Math.round(c.margen() * 10_000))),
                    PanelDetalle.dato("Ganancia del mes", Dinero.formatear(c.ganancia()))));
        }
        partes.add(PanelDetalle.seccion("Lo que sale",
                PanelDetalle.dato("Gastos registrados", Dinero.formatear(c.gastos())),
                PanelDetalle.dato("Gastos fijos que faltan", Dinero.formatear(c.gastosPorPagar())),
                PanelDetalle.dato("Sueldos registrados", Dinero.formatear(c.nomina())),
                PanelDetalle.dato("Sueldos que faltan", Dinero.formatear(c.nominaPorPagar())),
                PanelDetalle.dato("Pérdidas hasta hoy", Dinero.formatear(c.mermas()))));
        partes.add(PanelDetalle.seccion("Resultado", PanelDetalle.dato("Le quedará", Dinero.formatear(c.queda()))));
        partes.add(Ui.texto("Lo que falta se toma de los gastos fijos del mes pasado y de la última semana de nómina. No "
                + "incluye comisiones ni el dinero para comprar más mercancía.", "texto-secundario"));
        detalle.setContenido(partes.toArray(Node[]::new));
    }
}
