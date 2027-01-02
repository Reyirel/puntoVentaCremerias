package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.ControlService.DeSobra;
import com.cremerias.puntoventa.service.admin.SobranteTemporadaService.Sobrante;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;

/** Lo que pasa del máximo de cada tienda y a cuál conviene mandarlo. */
public class DeSobraPagina extends Pagina {

    private enum Ver { MAXIMO, TEMPORADA }

    private final Cargador carga = new Cargador();
    private final Cargador cargaTemporada = new Cargador();
    private Segmentado<Ver> ver;
    private BarraHerramientas barraTemporada;
    private TablaDatos<Sobrante> temporada;
    private BarraHerramientas barra;
    private TablaDatos<DeSobra> tabla;

    public DeSobraPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Lo que sobra";
    }

    @Override
    public TextField busqueda() {
        return ver.getValor() == Ver.TEMPORADA ? barraTemporada.campoBusqueda() : barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Lo que sobra", "Lo que pasa del máximo de su tienda y lo que quedó de una temporada que ya terminó.");
        barra = new BarraHerramientas();
        barra.buscador("Buscar producto o tienda");
        barra.setAlCambiar(this::filtrar);
        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(x -> x.sucursalId() + x.productoId());
        tabla.dosLineas("Producto", DeSobra::producto, DeSobra::sucursal).flexible(200).minimo(130);
        tabla.cantidad("Hay", DeSobra::hay, DeSobra::unidad).ancho(104);
        tabla.cantidad("Su máximo", DeSobra::maximo, DeSobra::unidad).ancho(110);
        tabla.cantidad("Sobran", DeSobra::sobra, DeSobra::unidad).ancho(110).clase("columna-fuerte");
        tabla.dinero("Dinero parado", DeSobra::costoCentavos).ancho(130).ayuda("Lo que costó lo que sobra.");
        tabla.dosLineas("Conviene mandar a", x -> x.destino() == null ? "Ninguna lo necesita" : x.destino(),
                x -> x.destino() == null ? null : "Le caben " + Cantidades.formatear(x.unidad(), x.mandar())).ancho(190).minimo(146);
        tabla.acciones(Accion.<DeSobra>boton("mdi2s-swap-horizontal", "Mandar…", this::mandar).si(x -> x.destino() != null));
        tabla.setAlActivar(x -> {
            if (x.destino() != null) {
                mandar(x);
            }
        });
        tabla.setVacio(new EstadoVacio("mdi2c-check-circle-outline", "Ninguna tienda pasa de su máximo.",
                "Solo cuenta lo que ya tiene mínimo y máximo.").tono("exito")
                .accion("Ver mínimos y máximos", "mdi2t-tune-vertical", () -> a.irA().accept("productos-sucursal#limites")));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos nada con esa búsqueda.", () -> barra.limpiar()));
        VBox panel = Ui.panelTabla(barra, tabla);
        VBox panelTemporada = construirTemporada();
        StackPane zona = new StackPane(panel);
        ver = new Segmentado<Ver>().opcion(Ver.MAXIMO, "Arriba de su máximo", "mdi2t-trending-up")
                .opcion(Ver.TEMPORADA, "Quedó de temporada", "mdi2c-calendar-range");
        ver.valorProperty().addListener((o, x, y) -> {
            zona.getChildren().setAll(y == Ver.TEMPORADA ? panelTemporada : panel);
            cargar();
        });
        HBox arriba = new HBox(ver);
        pagina.getChildren().addAll(arriba, zona);
        return Ui.ajustable(pagina, zona, 320);
    }

    /** {@code "temporada"}: lo que quedó de las temporadas que ya terminaron. */
    @Override
    public void abrir(String seccion) {
        if ("temporada".equals(seccion)) {
            ver.setValor(Ver.TEMPORADA);
        } else if ("maximo".equals(seccion)) {
            ver.setValor(Ver.MAXIMO);
        }
    }

    private VBox construirTemporada() {
        barraTemporada = new BarraHerramientas();
        barraTemporada.buscador("Buscar producto o tienda");
        barraTemporada.setAlCambiar(this::filtrarTemporada);
        temporada = new TablaDatos<>(Diseno.Densidad.NORMAL);
        temporada.setClave(s -> s.lugar().id() + s.producto().id());
        temporada.dosLineas("Producto", s -> s.producto().nombre(), s -> s.lugar().nombre()).flexible(200);
        temporada.formato("Terminó", Sobrante::termino, (s, v) -> Formatos.FECHA_CORTA.format(v)).ancho(120);
        temporada.cantidad("Quedan", Sobrante::cantidad, s -> s.producto().unidad()).ancho(110).clase("columna-fuerte");
        temporada.dinero("Costó", Sobrante::costoCentavos).ancho(120).ayuda("Lo que se pierde si se tira.");
        temporada.acciones(Accion.<Sobrante>boton("mdi2c-calendar-plus", "Vender más días…", this::venderMas),
                Accion.<Sobrante>menu("mdi2k-keyboard-return", s -> "Regresar al almacén…", this::regresar)
                        .si(s -> !s.lugar().esAlmacen()),
                Accion.<Sobrante>menu("mdi2t-trash-can-outline", s -> "Dar de baja…", this::darDeBaja).peligrosa());
        temporada.setAlActivar(this::venderMas);
        temporada.setVacio(new EstadoVacio("mdi2c-calendar-check-outline", "No quedó nada de temporadas pasadas.",
                "Cuando termine una y quede mercancía, aquí decides qué hacer con ella.").tono("exito"));
        temporada.setSinResultados(EstadoVacio.sinResultados("No encontramos nada con esa búsqueda.",
                () -> barraTemporada.limpiar()));
        return Ui.panelTabla(barraTemporada, temporada);
    }

    private void venderMas(Sobrante s) {
        String nombre = s.producto().nombre();
        Dialogo d = new Dialogo("Vender unos días más", nombre + " vuelve a venderse en todas las tiendas para que se acabe.",
                "mdi2c-calendar-plus", Dialogo.Tono.ACENTO);
        d.setPrefWidth(460);
        DatePicker hasta = new DatePicker(LocalDate.now().plusDays(7));
        hasta.setEditable(false);
        hasta.setMaxWidth(Double.MAX_VALUE);
        d.setContenido(Formulario.campo("Hasta qué día", hasta), Ui.texto("Después se apaga solo otra vez. Si una tienda llega "
                + "a su mínimo lo va a pedir: tú decides si se lo mandas."
                + (s.producto().temporada().repite() ? " La próxima temporada también terminará en esta nueva fecha." : ""),
                "campo-ayuda"));
        Runnable guardar = () -> a.guardar(d, nombre + " se vende hasta el " + (hasta.getValue() == null ? ""
                        : Formatos.FECHA_CORTA.format(hasta.getValue())),
                () -> a.admin().sobrantesTemporada().venderHasta(s.producto(), hasta.getValue(), a.usuario()), this::cargar);
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Vender hasta ese día", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(hasta);
        a.dialogos().mostrar(d);
    }

    private void regresar(Sobrante s) {
        DialogoDevolucionSucursal.mostrar(a, new DialogoDevolucionSucursal.Propuesta(s.lugar().id(), s.producto(), s.cantidad(),
                "Terminó la temporada"), this::cargar);
    }

    private void darDeBaja(Sobrante s) {
        String ajuste = Ids.nuevo();
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Dar de baja lo que quedó?",
                Cantidades.formatear(s.producto().unidad(), s.cantidad()) + " de " + s.producto().nombre() + " en "
                        + s.lugar().nombre() + ". Se pierden " + Dinero.formatear(s.costoCentavos())
                        + " y bajan la ganancia. Queda en «Ajustes de inventario» como producto dañado, con la nota de que sobró "
                        + "de la temporada.", "Dar de baja", true,
                () -> a.enFondoConDeshacer("Se dio de baja " + s.producto().nombre() + " de " + s.lugar().nombre(),
                        () -> a.admin().sobrantesTemporada().darDeBaja(ajuste, s, a.usuario()), this::cargar,
                        s.producto().nombre() + " volvió al inventario",
                        () -> a.ctx().ajustes().deshacer(ajuste, a.usuario())));
    }

    private void cargarTemporada() {
        temporada.cargando("Buscando lo que quedó…");
        cargaTemporada.cargar(() -> a.admin().sobrantesTemporada().listar(a.usuario()), lista -> {
            temporada.setDatos(lista);
            filtrarTemporada();
        }, e -> temporada.error("No se pudo cargar lo que quedó.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrarTemporada() {
        String t = barraTemporada.busqueda();
        temporada.setFiltro(s -> Texto.contiene(t, s.producto().nombre(), s.lugar().nombre()));
        barraTemporada.exportar(temporada, "Quedó de temporada");
        barraTemporada.setResultados(temporada.cuantos("renglón", "renglones") + " · "
                + Dinero.formatear(temporada.visibles().stream().mapToLong(Sobrante::costoCentavos).sum()));
    }

    private void mandar(DeSobra x) {
        DialogoTraslado.mostrar(a, new DialogoTraslado.Propuesta(x.sucursalId(), x.destinoId(), x.productoId(), x.mandar()),
                this::cargar);
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        if (ver.getValor() == Ver.TEMPORADA) {
            cargarTemporada();
            return;
        }
        tabla.cargando("Buscando lo que sobra…");
        carga.cargar(() -> a.admin().control().deSobra(a.usuario()), lista -> {
            tabla.setDatos(lista);
            filtrar();
        }, e -> tabla.error("No se pudo cargar lo que sobra.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(x -> Texto.contiene(t, x.producto(), x.sucursal(), x.destino()));
        barra.exportar(tabla, "Lo que sobra");
        barra.setResultados(tabla.cuantos("producto", "productos") + " · "
                + Dinero.formatear(tabla.visibles().stream().mapToLong(DeSobra::costoCentavos).sum()));
    }
}
