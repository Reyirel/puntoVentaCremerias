package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.service.AjusteService;
import com.cremerias.puntoventa.service.admin.CaducidadService.Entrada;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Ids;
import javafx.scene.Node;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.time.LocalDate;

/** Qué se va a echar a perder y dónde está, a tiempo para venderlo o moverlo. */
public class CaducidadesPagina extends Pagina {

    private enum Ver { PRONTO, CON_FECHA, SIN_FECHA }

    private static final int PRONTO = 30;

    private final Cargador carga = new Cargador();
    private BarraHerramientas barra;
    private Segmentado<Ver> ver;
    private TablaDatos<Entrada> tabla;

    public CaducidadesPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Caducidades";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Caducidades", "Lo que está por caducar en el almacén y en las tiendas. La fecha se anota al "
                + "registrar la compra y sigue a la mercancía cuando la surtes.");
        ver = new Segmentado<Ver>().opcion(Ver.PRONTO, "Próximos " + PRONTO + " días").opcion(Ver.CON_FECHA, "Todo con fecha")
                .opcion(Ver.SIN_FECHA, "Sin fecha");
        ver.valorProperty().addListener((o, x, y) -> filtrar());
        barra = new BarraHerramientas();
        barra.buscador("Buscar producto o lugar");
        barra.agregar(ver);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(Entrada::loteId);
        tabla.dosLineas("Producto", Entrada::producto, Entrada::lugar).flexible(220);
        tabla.cantidad("Quedan", Entrada::cantidad, Entrada::unidad).ancho(116);
        tabla.dinero("Costó", Entrada::costoCentavos).ancho(120).ayuda("Lo que se perdería si no se vende.");
        tabla.formato("Entró", Entrada::ingreso, (e, v) -> Formatos.fechaCorta(v)).ancho(120).minimo(100);
        tabla.formato("Caduca", Entrada::caduca, (e, v) -> v == null ? "—" : Formatos.FECHA_CORTA.format(v)).ancho(120).minimo(100);
        tabla.etiqueta("Le quedan", e -> e.caduca() == null ? Long.MAX_VALUE : e.dias(LocalDate.now()), CaducidadesPagina::dias,
                v -> v == Long.MAX_VALUE ? Etiqueta.Tono.NEUTRO : v <= 0 ? Etiqueta.Tono.PELIGRO
                        : v <= 7 ? Etiqueta.Tono.AVISO : Etiqueta.Tono.EXITO).ancho(130);
        tabla.acciones(new Accion<Entrada>("mdi2c-calendar-edit", e -> e != null && e.caduca() == null ? "Anotar la fecha"
                        : "Cambiar la fecha", this::fecha, e -> true, false, false),
                Accion.<Entrada>boton("mdi2t-trash-can-outline", "Sacar del inventario", this::sacar)
                        .si(e -> e.caduca() != null && e.dias(LocalDate.now()) <= 0).peligrosa());
        tabla.setAlActivar(this::fecha);
        tabla.setVacio(new EstadoVacio("mdi2c-calendar-clock", "No hay mercancía.", "Registra una compra para empezar."));
        tabla.setSinResultados(vacio);
        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().add(panel);
        return Ui.ajustable(pagina, panel, 320);
    }

    private static String dias(long v) {
        return v == Long.MAX_VALUE ? "Sin fecha" : v < 0 ? "Ya caducó" : v == 0 ? "Caduca hoy" : Texto.plural(v, "día", "días");
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    /** Lo que sí caduca: en «Sin fecha» no se mezcla con lo que no lleva. */
    private java.util.Set<String> conFecha = java.util.Set.of();

    private void cargar() {
        tabla.cargando("Cargando caducidades…");
        java.util.List<java.util.Set<String>> llevan = new java.util.ArrayList<>();
        carga.cargar(() -> {
            llevan.add(a.admin().caducidades().obligatorios());
            return a.admin().caducidades().listar(a.usuario());
        }, lista -> {
            conFecha = java.util.stream.Stream.concat(lista.stream().filter(e -> e.caduca() != null).map(Entrada::productoId),
                    llevan.getFirst().stream()).collect(java.util.stream.Collectors.toSet());
            tabla.setDatos(lista);
            filtrar();
        }, e -> tabla.error("No se pudieron cargar las caducidades.", AdminContexto.mensaje(e), this::cargar));
    }

    private final EstadoVacio vacio = new EstadoVacio("mdi2c-calendar-check-outline", "Nada en esta lista.", "");

    private void filtrar() {
        String t = barra.busqueda();
        Ver v = ver.getValor();
        if (!t.isEmpty()) {
            vacio.setTextos("No encontramos eso en esta lista.", "Revisa cómo está escrito o busca en las otras dos.");
        } else if (v == Ver.SIN_FECHA) {
            vacio.setTextos("A nada le falta su fecha.", "Si quieres ponerle fecha a otro producto, busca su nombre aquí.");
        } else if (v == Ver.CON_FECHA) {
            vacio.setTextos("Todavía no hay mercancía con fecha.", "Se anota al registrar la compra, o aquí en «Sin fecha».");
        } else {
            vacio.setTextos("Nada caduca en los próximos " + PRONTO + " días.", "Aquí aparece lo que hay que vender primero.");
        }
        LocalDate limite = LocalDate.now().plusDays(PRONTO);
        tabla.setFiltro(e -> Texto.contiene(t, e.producto(), e.lugar(), e.folio())
                && (v == Ver.SIN_FECHA ? e.caduca() == null && (!t.isEmpty() || conFecha.contains(e.productoId())) : e.caduca() != null
                && (v == Ver.CON_FECHA || !e.caduca().isAfter(limite))));
        barra.exportar(tabla, "Caducidades");
        barra.setResultados(tabla.cuantos("entrada", "entradas") + (v == Ver.SIN_FECHA ? "" : " · "
                + Dinero.formatear(tabla.visibles().stream().mapToLong(Entrada::costoCentavos).sum())));
    }

    private void fecha(Entrada e) {
        Dialogo d = new Dialogo("¿Cuándo caduca?", e.producto() + " · " + Cantidades.formatear(e.unidad(), e.cantidad())
                + " en " + e.lugar(), "mdi2c-calendar-edit", Dialogo.Tono.ACENTO);
        d.setPrefWidth(440);
        DatePicker fecha = new DatePicker(e.caduca());
        fecha.setEditable(false);
        fecha.setMaxWidth(Double.MAX_VALUE);
        fecha.setPromptText("Elige la fecha");
        d.setContenido(Formulario.campo("Fecha que trae el producto", fecha));
        Runnable guardar = () -> {
            if (fecha.getValue() == null) {
                d.mostrarError("Elige la fecha.");
                return;
            }
            poner(d, e, fecha.getValue());
        };
        if (e.caduca() != null) {
            d.agregarBoton("Quitar la fecha", null, () -> poner(d, e, null), "flat", "danger");
        }
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(fecha);
        a.dialogos().mostrar(d);
    }

    private void poner(Dialogo d, Entrada e, LocalDate fecha) {
        d.enviar(() -> {
            a.admin().caducidades().poner(a.usuario(), e.loteId(), fecha);
            return null;
        }, x -> {
            d.cerrar();
            a.avisos().exito(fecha == null ? "Se quitó la fecha de " + e.producto()
                    : e.producto() + " caduca el " + Formatos.FECHA_CORTA.format(fecha));
            cargar();
        });
    }

    private void sacar(Entrada e) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Sacar lo caducado del inventario?",
                Cantidades.formatear(e.unidad(), e.cantidad()) + " de " + e.producto() + " en " + e.lugar() + ". Se pierden "
                        + Dinero.formatear(e.costoCentavos()) + ". Queda registrado como caducidad en «Ajustes de inventario».",
                "Sacar del inventario", true, () -> {
                    String ajuste = Ids.nuevo();
                    a.enFondoConDeshacer("Se sacó " + e.producto() + " de " + e.lugar(), () -> {
                        ProductoCatalogo p = a.admin().productos().listar().stream().filter(x -> x.id().equals(e.productoId()))
                                .findFirst().orElseThrow(() -> new IllegalStateException("Ese producto ya no existe."));
                        Sucursal s = java.util.stream.Stream.concat(a.admin().sucursales().almacen().stream(),
                                        a.admin().sucursales().listar().stream()).filter(x -> x.id().equals(e.lugarId()))
                                .findFirst().orElseThrow(() -> new IllegalStateException("Esa sucursal ya no existe."));
                        return a.ctx().ajustes().registrar(ajuste, s, p, AjusteService.Motivo.CADUCIDAD, e.cantidad().negate(),
                                e.loteId(), null, "Caducó el " + Formatos.FECHA_CORTA.format(e.caduca()), a.usuario());
                    }, this::cargar, e.producto() + " volvió al inventario",
                            () -> a.ctx().ajustes().deshacer(ajuste, a.usuario()));
                });
    }
}
