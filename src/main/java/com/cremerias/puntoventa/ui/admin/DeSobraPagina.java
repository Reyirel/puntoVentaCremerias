package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.service.admin.ControlService.DeSobra;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

/** Lo que pasa del máximo de cada tienda y a cuál conviene mandarlo. */
public class DeSobraPagina extends Pagina {

    private final Cargador carga = new Cargador();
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
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Lo que sobra", "Productos arriba del máximo de su tienda. Mándalos a donde sí hacen falta.");
        barra = new BarraHerramientas();
        barra.buscador("Buscar producto o tienda");
        barra.setAlCambiar(this::filtrar);
        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(x -> x.sucursalId() + x.productoId());
        tabla.dosLineas("Producto", DeSobra::producto, DeSobra::sucursal).flexible(220);
        tabla.cantidad("Hay", DeSobra::hay, DeSobra::unidad).ancho(104);
        tabla.cantidad("Su máximo", DeSobra::maximo, DeSobra::unidad).ancho(110);
        tabla.cantidad("Sobran", DeSobra::sobra, DeSobra::unidad).ancho(110).clase("columna-fuerte");
        tabla.dinero("Dinero parado", DeSobra::costoCentavos).ancho(130).ayuda("Lo que costó lo que sobra.");
        tabla.dosLineas("Conviene mandar a", x -> x.destino() == null ? "Ninguna lo necesita" : x.destino(),
                x -> x.destino() == null ? null : "Le caben " + Cantidades.formatear(x.unidad(), x.mandar())).ancho(190);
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
        pagina.getChildren().add(panel);
        return Ui.ajustable(pagina, panel, 320);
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
        barra.setResultados(Texto.plural(tabla.mostrados(), "producto", "productos") + " · "
                + Dinero.formatear(tabla.visibles().stream().mapToLong(DeSobra::costoCentavos).sum()));
    }
}
