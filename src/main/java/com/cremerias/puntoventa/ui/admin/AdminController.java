package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sesion;
import com.cremerias.puntoventa.ui.ConMenuLateral;
import com.cremerias.puntoventa.ui.Navegador;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.MenuLateral;
import com.cremerias.puntoventa.ui.tutorial.GuiaPantalla;
import javafx.application.Platform;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Panel del administrador (almacén central). El menú lateral va en el orden en que se hace el trabajo:
 * sucursales y su gente, productos, almacén y al final las cuentas. Cada página se crea una sola vez
 * (conserva filtros, selección y posición) y se recarga al mostrarse.
 * Los avisos y órdenes pendientes se revisan cada 30 s fuera del hilo de la interfaz.
 *
 * <p>Atajos del panel (no llegan a la caja): Ctrl+F busca en la página y F5 la recarga.
 */
public class AdminController implements ConMenuLateral {

    private record Opcion(String clave, Function<AdminContexto, Pagina> fabrica) {
    }

    /** Lo que cuentan los avisos del menú. */
    private record Conteos(int ordenes, int bloqueos, int sinVenta, int inventario) {
    }

    private final Navegador navegador;
    private final Sesion sesion;
    private final Map<String, Opcion> opciones = new LinkedHashMap<>();
    private final Map<String, Pagina> paginas = new LinkedHashMap<>();
    private final Cargador conteos = new Cargador();
    private final MenuLateral menu;
    private AdminContexto contexto;
    private String actual;
    private int ordenesAnteriores = -1;
    /** Por debajo de este ancho de ventana el menú queda solo con íconos. */
    private static final double ANCHO_MENU_COMPACTO = 1180;
    private boolean ventanaAngosta;
    private boolean ajusteAutomatico;
    private int bloqueosAnteriores = -1;

    @FXML private StackPane contenido;

    public AdminController(Navegador navegador) {
        this.navegador = navegador;
        this.sesion = navegador.contexto().sesionActual().obtener().orElseThrow();
        this.menu = new MenuLateral(navegador.contexto().nombreSucursal(sesion.usuario().sucursalId()));
    }

    @Override
    public MenuLateral menuLateral() {
        return menu;
    }

    @FXML
    private void initialize() {
        contexto = new AdminContexto(navegador, navegador.contexto(), navegador.contexto().admin(), sesion.usuario(),
                navegador.dialogos(), navegador.avisos(), this::recalcularAvisos, this::ir);

        // Lo último es con qué otras palabras se encuentra cada pantalla en «Ir a…» (Ctrl+K).
        opcion("avisos", "Inicio", "mdi2h-home-outline", AvisosPagina::new,
                "avisos, primeros pasos, qué sigue, por hacer, pendientes, productos sin venta, accesos bloqueados");
        // Arriba solo lo de todos los días; lo que se hace de vez en cuando, plegado al final.
        menu.grupo("Almacén");
        opcion("compras", "Compras", "mdi2c-cart-arrow-down", ComprasPagina::new,
                "mercancía nueva, entradas al almacén, costos, proveedores");
        opcion("almacen", "Inventario del almacén", "mdi2w-warehouse", AlmacenPagina::new,
                "lo que hay en el almacén, lotes, bodega");
        opcion("ordenes", "Órdenes de reabasto", "mdi2c-clipboard-list-outline", OrdenesPagina::new,
                "pedidos de las sucursales, faltantes, por surtir");
        opcion("surtidos", "Surtidos", "mdi2t-truck-delivery-outline", SurtidosPagina::new,
                "envíos, mandar mercancía, código QR, recepción");
        menu.grupo("Productos");
        opcion("productos", "Productos", "mdi2p-package-variant-closed", ProductosPagina::new,
                "catálogo, categorías, presentaciones, códigos de barras, temporada, dónde se vende");
        opcion("precios", "Cambiar precios", "mdi2p-percent-outline", PreciosPagina::new,
                "ganancia, utilidad, canales, mayoreo, descuentos");
        opcion("productos-sucursal", "Productos por sucursal", "mdi2v-view-list-outline", ProductosSucursalPagina::new,
                "existencias de una sucursal, límites, mínimos, máximos, rotación");
        menu.grupo("Ventas y dinero");
        opcion("ventas", "Ventas", "mdi2r-receipt-text-outline", VentasPagina::new,
                "tickets, canceladas");
        opcion("cortes", "Cortes de caja", "mdi2c-calculator-variant-outline", CortesPagina::new,
                "turnos, cajas abiertas, efectivo, sobrantes, faltantes, diferencias");
        opcion("gastos", "Gastos", "mdi2c-cash-minus", GastosPagina::new,
                "renta, luz, pagos");
        opcion("indicadores", "Indicadores", "mdi2c-chart-line", IndicadoresPagina::new,
                "metas, utilidad, ganancias, gráficas, comparación, KPI, análisis");
        // Lo que se hace de vez en cuando: plegado para que el menú no abrume.
        menu.grupo("Más tareas", true);
        opcion("devoluciones", "Devoluciones", "mdi2k-keyboard-return", DevolucionesPagina::new,
                "reembolsos, cambios, regresar mercancía al almacén");
        opcion("ajustes", "Ajustes de inventario", "mdi2c-clipboard-edit-outline", AjustesPagina::new,
                "mermas, conteo físico, contar con escáner, sobrantes, faltantes, caducidad, transformaciones");
        opcion("credito", "Crédito", "mdi2c-credit-card-clock-outline", CreditoPagina::new,
                "adeudos, abonos, deudas de las sucursales");
        opcion("nomina", "Nómina", "mdi2a-account-cash-outline", NominaPagina::new,
                "sueldos, salarios, comida, semanas");
        opcion("comisiones", "Comisiones", "mdi2h-hand-coin-outline", ComisionesPagina::new,
                "premios por vender, comisión");
        menu.grupo("Rutas", true);
        opcion("rutas", "Rutas y camiones", "mdi2m-map-marker-path", RutasPagina::new,
                "choferes, cargas, celular del chofer");
        opcion("distribuidores", "Distribuidores", "mdi2a-account-hard-hat-outline", DistribuidoresPagina::new,
                "choferes, encargados, almacenistas, PIN");
        opcion("descargas", "Descarga choferes", "mdi2c-cellphone-arrow-down", DescargaChoferesPagina::new,
                "aplicación del teléfono, celular, instalar");
        menu.grupo("Configuración", true);
        opcion("sucursales", "Sucursales", "mdi2s-storefront-outline", SucursalesPagina::new,
                "tiendas, cremerías, canal de precios");
        opcion("usuarios", "Usuarios y horarios", "mdi2a-account-group-outline", UsuariosPagina::new,
                "personal, empleados, cajeros, supervisores, roles, contraseñas, accesos");
        opcion("cajas", "Estado de las cajas", "mdi2m-monitor-dashboard", EstadoCajasPagina::new,
                "internet, conexión, computadoras, sin actualizar, versión");
        opcion("historial", "Historial", "mdi2h-history", HistorialPagina::new,
                "movimientos, quién lo hizo, bitácora");
        // Cada grupo queda como la persona lo dejó en esta caja.
        var prefs = navegador.contexto().preferencias();
        for (String g : menu.grupos()) {
            prefs.grupoPlegado(g).ifPresent(plegado -> menu.plegar(g, plegado, false));
        }
        menu.setAlPlegar(prefs::guardarGrupoPlegado);

        // Lo que más se hace, para llegar directo desde «Ir a…».
        atajo("Nueva sucursal", "sucursales#nueva");
        atajo("Nuevo usuario", "usuarios#nuevo");
        atajo("Nuevo producto", "productos#nuevo");
        atajo("Elegir qué vende una sucursal", "productos-sucursal#asignar");
        atajo("Mínimos y máximos", "productos-sucursal#limites");
        atajo("Nueva compra", "compras#nueva");
        atajo("Proveedores", "compras#proveedores");
        atajo("Nuevo surtido", "surtidos#nuevo");

        boolean preferencia = navegador.contexto().preferencias().menuCompacto();
        menu.compactoProperty().set(preferencia);
        menu.compactoProperty().addListener((o, a, b) -> {
            if (!ajusteAutomatico) {
                navegador.contexto().preferencias().guardarMenuCompacto(b);
            }
        });
        // En ventanas angostas (o con escalado alto) el menú se compacta solo, sin cambiar la preferencia.
        contenido.sceneProperty().addListener((o, a, escena) -> {
            if (escena != null) {
                escena.widthProperty().addListener((x, antes, ancho) -> ajustarMenu(ancho.doubleValue()));
                ajustarMenu(escena.getWidth());
            }
        });

        actualizarContadores();
        ir("avisos");

        contenido.addEventFilter(KeyEvent.KEY_PRESSED, this::atajos);
        Timeline revision = new Timeline(new KeyFrame(Duration.seconds(15), e -> actualizarContadores()));
        revision.setCycleCount(Timeline.INDEFINITE);
        revision.play();
        // Lo que llega de otras cajas (bloqueos, órdenes, diferencias) se ve al momento, sin esperar.
        javafx.beans.value.ChangeListener<Number> alRecibir = (o, x, y) -> actualizarContadores();
        contexto.ctx().sincronizador().recibidosProperty().addListener(alRecibir);
        contenido.sceneProperty().addListener((o, a, b) -> {
            if (b == null) {
                revision.stop();
                conteos.cancelar();
                contexto.ctx().sincronizador().recibidosProperty().removeListener(alRecibir);
            }
        });
    }

    private void ajustarMenu(double ancho) {
        boolean angosta = ancho > 0 && ancho < ANCHO_MENU_COMPACTO;
        if (angosta == ventanaAngosta) {
            return;
        }
        ventanaAngosta = angosta;
        ajusteAutomatico = true;
        menu.compactoProperty().set(angosta || navegador.contexto().preferencias().menuCompacto());
        ajusteAutomatico = false;
    }

    private void opcion(String clave, String titulo, String icono, Function<AdminContexto, Pagina> fabrica,
                        String otrasPalabras) {
        opciones.put(clave, new Opcion(clave, fabrica));
        menu.opcion(clave, titulo, icono, () -> ir(clave));
        menu.setPalabras(clave, otrasPalabras);
    }

    private void atajo(String texto, String destino) {
        menu.atajo(destino.substring(0, destino.indexOf('#')), texto, () -> ir(destino));
    }

    private void atajos(KeyEvent e) {
        if (navegador.dialogos().hayAbierto() || actual == null) {
            return;
        }
        Pagina pagina = paginas.get(actual);
        if (e.isShortcutDown() && e.getCode() == KeyCode.F) {
            TextField busqueda = pagina.busqueda();
            if (busqueda != null) {
                busqueda.requestFocus();
                busqueda.selectAll();
                e.consume();
            }
        } else if (e.getCode() == KeyCode.F5) {
            mostrar(pagina);
            e.consume();
        }
    }

    /**
     * Muestra una página; si la actual tiene cambios sin guardar, pregunta antes de salir. El destino puede
     * decir además qué abrir en ella: {@code "usuarios#nuevo"} (ver {@link Pagina#abrir}).
     */
    private void ir(String destino) {
        int corte = destino.indexOf('#');
        String clave = corte < 0 ? destino : destino.substring(0, corte);
        String seccion = corte < 0 ? null : destino.substring(corte + 1);
        if (clave.equals(actual)) {
            menu.seleccionar(clave);
            if (seccion != null) {
                paginas.get(clave).abrir(seccion);
            }
            return;
        }
        Pagina saliente = actual == null ? null : paginas.get(actual);
        if (saliente != null && saliente.cambiosPendientes()) {
            menu.seleccionar(actual);
            DialogoConfirmacion.mostrar(contexto.dialogos(), "¿Salir sin guardar?",
                    "Tienes cambios sin guardar en " + saliente.titulo() + ". Si sales ahora, se descartan.",
                    "Descartar y salir", true, () -> {
                        saliente.descartarCambios();
                        cambiarA(clave, seccion);
                    });
            return;
        }
        cambiarA(clave, seccion);
    }

    private void cambiarA(String clave, String seccion) {
        Opcion opcion = opciones.get(clave);
        actual = clave;
        menu.seleccionar(clave);
        Pagina pagina = paginas.computeIfAbsent(clave, k -> opcion.fabrica().apply(contexto));
        contenido.getChildren().setAll(pagina.vista());
        mostrar(pagina);
        if (seccion == null) {
            GuiaPantalla.entrar(pagina.claveGuia(clave));
        } else {
            pagina.abrir(seccion);
            GuiaPantalla.situar(pagina.claveGuia(clave));
        }
    }

    private void mostrar(Pagina pagina) {
        try {
            pagina.alMostrar();
        } catch (RuntimeException e) {
            contexto.avisos().error(AdminContexto.mensaje(e));
        }
    }

    /** Cuenta los pendientes en segundo plano y avisa de lo nuevo. */
    private static final long CADA_PESADOS_NS = java.util.concurrent.TimeUnit.MINUTES.toNanos(2);
    private boolean contando;
    private boolean otraVez;
    private volatile long pesadosEn;
    private volatile int sinVentaGuardado;
    private volatile int inventarioGuardado;

    /** El administrador acaba de hacer algo: las órdenes que resulten de eso no son noticia para él. */
    private boolean accionPropia;

    /** Recalcula todo al momento: lo usan las páginas cuando el administrador resuelve algo. */
    private void recalcularAvisos() {
        pesadosEn = 0;
        accionPropia = true;
        actualizarContadores();
    }

    private void actualizarContadores() {
        // Nunca dos revisiones a la vez: si llega otra petición mientras cuenta, se repite una vez al
        // terminar. Así no se ocupan los hilos con los que cargan las páginas.
        if (contando) {
            otraVez = true;
            return;
        }
        contando = true;
        boolean propia = accionPropia;
        accionPropia = false;
        conteos.cargar(() -> {
            // Órdenes y bloqueos se cuentan siempre (son los avisos urgentes y cuestan poco). Lo que
            // recorre todo el inventario se recalcula a lo más cada 2 minutos.
            long ahora = System.nanoTime();
            if (pesadosEn == 0 || ahora - pesadosEn > CADA_PESADOS_NS) {
                contexto.admin().productos().revisarTemporadas();
                sinVentaGuardado = contexto.admin().alertas().productosSinVenta().size();
                inventarioGuardado = contexto.ctx().reconciliacion().negativos(contexto.usuario()).size()
                        + contexto.admin().recepciones().diferencias(true, contexto.usuario()).size();
                pesadosEn = ahora;
            }
            return new Conteos(contexto.admin().ordenes().contarPendientes(),
                    contexto.ctx().auth().accesos().contarPendientes(),
                    sinVentaGuardado, inventarioGuardado);
        }, c -> {
            terminoDeContar();
            // Si cambió algo y se está viendo Avisos u Órdenes, la página se refresca sola.
            boolean cambio = c.ordenes() != ordenesAnteriores || c.bloqueos() != bloqueosAnteriores;
            if (cambio && ordenesAnteriores >= 0 && ("avisos".equals(actual) || "ordenes".equals(actual))) {
                Pagina vista = paginas.get(actual);
                if (vista != null) {
                    mostrar(vista);
                }
            }
            menu.setContador("ordenes", c.ordenes());
            menu.setContador("avisos", c.ordenes() + c.bloqueos() + c.sinVenta() + c.inventario());
            if (ordenesAnteriores >= 0 && c.ordenes() > ordenesAnteriores && !propia && !accionPropia) {
                contexto.avisos().conAccion("Una sucursal llegó a su mínimo y pidió mercancía.", "Ver órdenes",
                        () -> ir("ordenes"));
            }
            ordenesAnteriores = c.ordenes();
            if (bloqueosAnteriores >= 0 && c.bloqueos() > bloqueosAnteriores) {
                contexto.avisos().conAccion("Un empleado tiene el acceso bloqueado por horario.", "Ver",
                        () -> ir("avisos"));
            }
            bloqueosAnteriores = c.bloqueos();
        }, e -> {
            // Los contadores no deben interrumpir el trabajo.
            terminoDeContar();
        });
    }

    private void terminoDeContar() {
        contando = false;
        if (otraVez) {
            otraVez = false;
            Platform.runLater(this::actualizarContadores);
        }
    }
}
