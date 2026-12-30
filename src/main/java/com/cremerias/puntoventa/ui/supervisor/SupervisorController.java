package com.cremerias.puntoventa.ui.supervisor;

import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.service.InventarioSucursalService.Bajo;
import com.cremerias.puntoventa.ui.ConMenuLateral;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.ui.admin.AdminContexto;
import com.cremerias.puntoventa.ui.admin.DevolucionesPagina;
import com.cremerias.puntoventa.ui.admin.Pagina;
import com.cremerias.puntoventa.ui.caja.CajaController;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.IndicadoresVista;
import com.cremerias.puntoventa.ui.componentes.MenuLateral;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Panel del supervisor: puede vender como un cajero, hacer el corte de las cajas de su sucursal,
 * confirmar los surtidos que llegan, ajustar el inventario de su sucursal, consultar sus
 * devoluciones y consultar (sin editar) los productos de su sucursal.
 * Las vistas se crean una sola vez para no perder la venta en curso al cambiar de sección.
 */
public class SupervisorController implements ConMenuLateral {

    private final Navegador navegador;
    private final Sesion sesion;
    private final MenuLateral menu;
    private Navegador.Vista<CajaController> vistaCaja;
    private Navegador.Vista<CortesController> vistaCortes;
    private ProductosVista vistaProductos;
    private IndicadoresVista vistaIndicadores;
    private RecepcionVista vistaRecepcion;
    private Pagina paginaDevoluciones;
    private int bloqueosAnteriores = -1;
    private final Cargador conteos = new Cargador();
    private boolean contando;
    private boolean otraVez;
    /** Productos en su mínimo de los que ya se avisó; nulo hasta la primera revisión. */
    private Set<String> minimosAvisados;

    private static final double ANCHO_MENU_COMPACTO = 1180;
    private boolean ventanaAngosta;

    @FXML private StackPane contenido;

    public SupervisorController(Navegador navegador) {
        this.navegador = navegador;
        this.sesion = navegador.contexto().sesionActual().obtener().orElseThrow();
        this.menu = new MenuLateral(navegador.contexto().nombreSucursal(sesion.usuario().sucursalId()));
        menu.getStyleClass().add("pocas");
    }

    /** Se compacta o se abre solo al cruzar el ancho; mientras tanto, como lo deje la persona. */
    private void ajustarMenu(double ancho) {
        boolean angosta = ancho > 0 && ancho < ANCHO_MENU_COMPACTO;
        if (angosta != ventanaAngosta) {
            ventanaAngosta = angosta;
            menu.compactoProperty().set(angosta);
        }
    }

    @Override
    public MenuLateral menuLateral() {
        return menu;
    }

    @FXML
    private void initialize() {
        menu.opcion("caja", "Caja", "mdi2c-cash-register", this::onCaja);
        menu.setDetalle("caja", "Vender y cobrar", false);
        menu.setPalabras("caja", "vender, cobrar, retiros de efectivo, tickets del turno");
        menu.opcion("cortes", "Cortes de caja", "mdi2c-calculator-variant-outline", this::onCortes);
        menu.setDetalle("cortes", "De tu sucursal", false);
        menu.setPalabras("cortes", "turnos, cajas abiertas, efectivo, contar");
        menu.opcion("recepcion", "Recepción", "mdi2t-truck-check-outline", this::onRecepcion);
        menu.setDetalle("recepcion", "Surtidos que llegan", false);
        menu.setPalabras("recepcion", "surtidos, recibir mercancía, código QR");
        menu.opcion("devoluciones", "Devoluciones", "mdi2k-keyboard-return", this::onDevoluciones);
        menu.setDetalle("devoluciones", "De tus clientes", false);
        menu.setPalabras("devoluciones", "reembolsos, cambios");
        menu.atajo("devoluciones", "Devolución de un cliente", this::devolverEnCaja);
        menu.opcion("productos", "Productos", "mdi2p-package-variant-closed", this::onProductos);
        menu.setDetalle("productos", "Existencias y precios", false);
        menu.setPalabras("productos", "existencias, precios, mínimos y máximos, agotados");
        menu.opcion("indicadores", "Indicadores", "mdi2c-chart-line", this::onIndicadores);
        menu.setDetalle("indicadores", "De tu sucursal", false);
        menu.setPalabras("indicadores", "metas, ventas, gráficas, KPI");

        // En la caja los avisos quedan arriba del botón de cobrar; en las demás vistas, en la esquina.
        contenido.getChildren().addListener((ListChangeListener<Node>) c ->
                acomodarAvisos(vistaCaja != null && contenido.getChildren().contains(vistaCaja.nodo())));
        // Al cobrar en la caja se revisa enseguida si algún producto llegó a su mínimo.
        contenido.addEventHandler(CajaController.VENTA_REGISTRADA, e -> actualizarContador());
        // El aviso de mínimos espera a que el panel esté en pantalla (al mostrarlo se limpian los avisos).
        Platform.runLater(this::actualizarContador);
        actualizarContador();
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.navegarCon(this::ir);
        onCaja();

        // Con el menú completo, en una pantalla chica no se veían ni el importe ni el botón de quitar de la venta.
        // Lo que cabe contando el tamaño de la letra; el ancho de la ventana no cambia al agrandarla.
        javafx.beans.value.ChangeListener<Number> alCambiarAncho = (x, antes, ancho) -> ajustarMenu(ancho.doubleValue());
        contenido.sceneProperty().addListener((o, a, escena) -> {
            if (escena != null) {
                navegador.anchoUtilProperty().addListener(alCambiarAncho);
                ajustarMenu(navegador.anchoUtilProperty().get());
            } else {
                navegador.anchoUtilProperty().removeListener(alCambiarAncho);
            }
        });

        // Los productos para ofertar cambian con el tiempo, no solo al navegar.
        Timeline revision = new Timeline(new KeyFrame(Duration.seconds(15), e -> actualizarContador()));
        revision.setCycleCount(Timeline.INDEFINITE);
        revision.play();
        // Lo que llega de la nube (un bloqueo por horario, un surtido) se ve al momento.
        javafx.beans.value.ChangeListener<Number> alRecibir = (o, x, y) -> actualizarContador();
        navegador.contexto().sincronizador().recibidosProperty().addListener(alRecibir);
        contenido.sceneProperty().addListener((o, a, b) -> {
            if (b == null) {
                revision.stop();
                navegador.contexto().sincronizador().recibidosProperty().removeListener(alRecibir);
                conteos.cancelar();
            }
        });
    }

    /** A dónde llevan las guías por tarea. */
    /** Uno a la vez solo en la caja, para no tapar «Cobrar»: en lo demás quitaba el «Recibido» antes de leerlo. */
    private void acomodarAvisos(boolean enCaja) {
        navegador.avisos().setMargenInferior(enCaja ? 185 : 24);
        navegador.avisos().setUnoALaVez(enCaja);
    }

    private void ir(String clave) {
        switch (clave) {
            case "caja" -> onCaja();
            case "cortes" -> onCortes();
            case "recepcion" -> onRecepcion();
            case "devoluciones" -> onDevoluciones();
            case "productos" -> onProductos();
            case "indicadores" -> onIndicadores();
            default -> throw new IllegalArgumentException(clave);
        }
    }

    private void onCaja() {
        menu.seleccionar("caja");
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.entrar("sup.caja");
        if (vistaCaja == null) {
            vistaCaja = navegador.cargarVista("caja-view.fxml");
        }
        contenido.getChildren().setAll(vistaCaja.nodo());
        actualizarContador();
    }

    private void onCortes() {
        menu.seleccionar("cortes");
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.entrar("sup.cortes");
        if (vistaCortes == null) {
            vistaCortes = navegador.cargarVista("supervisor/cortes-view.fxml");
            vistaCortes.controlador().setAlCambiar(this::actualizarContador);
        } else {
            vistaCortes.controlador().actualizar();
        }
        contenido.getChildren().setAll(vistaCortes.nodo());
        com.cremerias.puntoventa.ui.componentes.Diseno.llegar(vistaCortes.nodo());
    }

    private void onProductos() {
        menu.seleccionar("productos");
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.entrar("sup.productos");
        if (vistaProductos == null) {
            vistaProductos = new ProductosVista(navegador);
        }
        vistaProductos.actualizar();
        contenido.getChildren().setAll(vistaProductos.nodo());
        com.cremerias.puntoventa.ui.componentes.Diseno.llegar(vistaProductos.nodo());
        actualizarContador();
    }

    private void onRecepcion() {
        menu.seleccionar("recepcion");
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.entrar("sup.recepcion");
        if (vistaRecepcion == null) {
            vistaRecepcion = new RecepcionVista(navegador, this::actualizarContador);
        }
        vistaRecepcion.actualizar();
        contenido.getChildren().setAll(vistaRecepcion.nodo());
        com.cremerias.puntoventa.ui.componentes.Diseno.llegar(vistaRecepcion.nodo());
        actualizarContador();
    }

    private void onDevoluciones() {
        menu.seleccionar("devoluciones");
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.entrar("sup.devoluciones");
        if (paginaDevoluciones == null) {
            // La de un cliente se hace sobre su ticket, en la caja: el botón lleva ahí con la ventana abierta.
            paginaDevoluciones = new DevolucionesPagina(contextoSucursal(), sucursal(), this::devolverEnCaja);
        }
        mostrar(paginaDevoluciones);
    }

    private void devolverEnCaja() {
        onCaja();
        vistaCaja.controlador().devolucion();
    }

    private void mostrar(Pagina pagina) {
        contenido.getChildren().setAll(pagina.vista());
        com.cremerias.puntoventa.ui.componentes.Diseno.llegar(pagina.vista());
        try {
            pagina.alMostrar();
        } catch (RuntimeException e) {
            navegador.avisos().error(AdminContexto.mensaje(e));
        }
    }

    /** Las páginas compartidas con el administrador, limitadas a la sucursal del supervisor. */
    private AdminContexto contextoSucursal() {
        return new AdminContexto(navegador, navegador.contexto(), navegador.contexto().admin(), sesion.usuario(),
                navegador.dialogos(), navegador.avisos(), this::actualizarContador, clave -> { });
    }

    private com.cremerias.puntoventa.model.Sucursal sucursal() {
        String id = sesion.usuario().sucursalId();
        return navegador.contexto().admin().sucursales().listar().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Tu usuario no tiene una sucursal asignada."));
    }

    private void onIndicadores() {
        menu.seleccionar("indicadores");
        com.cremerias.puntoventa.ui.tutorial.GuiaPantalla.entrar("sup.indicadores");
        if (vistaIndicadores == null) {
            // sin selector de sucursal: siempre la propia del supervisor, también validado en el servicio.
            vistaIndicadores = new IndicadoresVista(navegador.contexto().indicadores(), sesion.usuario(), null,
                    navegador.contexto()::nombreSucursal, navegador.dialogos(), navegador.avisos());
        }
        vistaIndicadores.actualizar();
        contenido.getChildren().setAll(vistaIndicadores.nodo());
        com.cremerias.puntoventa.ui.componentes.Diseno.llegar(vistaIndicadores.nodo());
    }

    private record Conteos(int abiertas, int bloqueos, int porRecibir, List<Bajo> bajos) {
    }

    /**
     * Cuenta en segundo plano para no congelar la pantalla (corre cada 15 s, al llegar algo de la nube y
     * después de cada venta). Nunca dos a la vez: si piden otra mientras cuenta, se repite una vez al final.
     */
    private void actualizarContador() {
        if (contando) {
            otraVez = true;
            return;
        }
        contando = true;
        String sucursal = sesion.usuario().sucursalId();
        var ctx = navegador.contexto();
        conteos.cargar(() -> sucursal == null ? new Conteos(0, 0, 0, List.of()) : new Conteos(
                ctx.caja().abiertosDeSucursal(sucursal).size(),
                ctx.auth().accesos().pendientesDeSucursal(sucursal).size(),
                ctx.admin().recepciones().pendientes(sucursal, sesion.usuario()).size(),
                ctx.inventarioSucursal().enMinimo(sucursal)), c -> {
            terminoDeContar();
            menu.setContador("cortes", c.abiertas());
            menu.setContador("productos", c.bajos().size());
            menu.setContador("recepcion", c.porRecibir());
            menu.setDetalle("recepcion", c.porRecibir() == 0 ? "Surtidos que llegan"
                    : c.porRecibir() == 1 ? "1 surtido por recibir" : c.porRecibir() + " por recibir",
                    c.porRecibir() > 0);
            if (bloqueosAnteriores >= 0 && c.bloqueos() > bloqueosAnteriores) {
                navegador.avisos().info("Un empleado de tu sucursal quiso entrar fuera de su horario. "
                        + "El administrador ya tiene el aviso: solo él puede darle acceso.");
            }
            bloqueosAnteriores = c.bloqueos();
            revisarMinimos(c.bajos());
        }, e -> terminoDeContar());
    }

    private void terminoDeContar() {
        contando = false;
        if (otraVez) {
            otraVez = false;
            Platform.runLater(this::actualizarContador);
        }
    }

    private void revisarMinimos(List<Bajo> bajos) {
        menu.setDetalle("productos", bajos.isEmpty() ? "Existencias y precios" : bajos.size() == 1 ? "1 se está acabando"
                        : bajos.size() + " se están acabando",
                !bajos.isEmpty());
        if (contenido.getScene() == null) {
            return;
        }

        boolean primeraVez = minimosAvisados == null;
        List<Bajo> nuevos = bajos.stream()
                .filter(b -> primeraVez || !minimosAvisados.contains(b.productoId()))
                .toList();
        // Al surtirse sale de la lista; si vuelve a bajar a su mínimo se avisa otra vez.
        minimosAvisados = bajos.stream().map(Bajo::productoId).collect(Collectors.toSet());
        if (nuevos.isEmpty()) {
            return;
        }
        String mensaje;
        if (primeraVez) {
            mensaje = nuevos.size() == 1
                    ? "«" + nuevos.getFirst().nombre() + "» se está acabando: " + detalle(nuevos.getFirst())
                    : nuevos.size() + " productos se están acabando. Revisa cuáles ya se pidieron.";
        } else {
            mensaje = nuevos.size() == 1
                    ? "«" + nuevos.getFirst().nombre() + "» se está acabando: " + detalle(nuevos.getFirst())
                    : nuevos.size() + " productos más se están acabando. Revisa cuáles ya se pidieron.";
        }
        navegador.avisos().conAccion(mensaje, "Ver", this::onProductos);
    }

    /** "quedan 8 pzas (mínimo 10). Ya se pidió al administrador (ORD-…)." */
    private static String detalle(Bajo b) {
        String queda = b.agotado() ? "ya no queda" : "quedan " + Cantidades.formatear(b.unidad(), b.existencia());
        String orden = b.ordenPendiente() != null
                ? " Ya se le pidió al administrador (" + b.ordenPendiente() + ")."
                : " Pídeselo al administrador.";
        return queda + " (mínimo " + Cantidades.formatear(b.unidad(), b.minimo()) + ")." + orden;
    }
}
