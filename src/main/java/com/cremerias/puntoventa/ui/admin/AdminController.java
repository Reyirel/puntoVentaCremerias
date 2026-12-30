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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Panel del administrador (almacén central). El menú lateral deja a la vista lo de todos los días
 * (almacén, productos, ventas y cortes) y junta lo demás en «Más opciones». Cada página se crea una sola vez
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

    /** Las pestañas de cada opción que junta varias pantallas, por la clave de la opción. */
    private final Map<String, com.cremerias.puntoventa.ui.componentes.Pestanas> franjas = new java.util.HashMap<>();
    private final Map<String, javafx.scene.control.ToggleButton> pestanas = new java.util.HashMap<>();
    private final Map<String, String> opcionDe = new java.util.HashMap<>();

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
        navegador.setSePierdeAlSalir(() -> {
            Pagina abierta = actual == null ? null : paginas.get(actual);
            return abierta == null || !abierta.cambiosPendientes() ? null
                    : "Tienes cambios sin guardar en " + abierta.titulo() + ". Si sales ahora, se pierden.";
        });
        contexto = new AdminContexto(navegador, navegador.contexto(), navegador.contexto().admin(), sesion.usuario(),
                navegador.dialogos(), navegador.avisos(), this::recalcularAvisos, this::ir);
        GuiaPantalla.navegarCon(this::ir);

        // Lo último es con qué otras palabras se encuentra cada pantalla en «Ir a…» (Ctrl+K).
        opcion("avisos", "Inicio", "mdi2h-home-outline", AvisosPagina::new,
                "avisos, primeros pasos, qué sigue, por hacer, pendientes, productos sin venta, accesos bloqueados");
        // Lo que es de lo mismo va en una sola opción, con pestañas arriba (ver junto): el menú se lee de un vistazo.
        menu.grupo("Almacén");
        opcion("compras", "Compras", "mdi2c-cart-arrow-down", ComprasPagina::new,
                "mercancía nueva, entradas al almacén, costos, proveedores");
        opcion("almacen", "Inventario del almacén", "mdi2w-warehouse", AlmacenPagina::new,
                "lo que hay en el almacén, lotes, bodega");
        junto("almacen", "almacen", "Lo que hay", null, "");
        junto("almacen", "caducidades", "Caducidades", CaducidadesPagina::new,
                "caduca, vence, echar a perder, vencido, fecha de caducidad");
        junto("almacen", "paquetes", "Paquetes", PaquetesPagina::new,
                "armar, despensa, charola, combo, kit, productos compuestos, componentes");
        opcion("surtidos", "Surtir sucursales", "mdi2t-truck-delivery-outline", SurtidosPagina::new,
                "surtidos, envíos, mandar mercancía, código QR, recepción");
        junto("surtidos", "surtidos", "Lo que se mandó", null, "");
        junto("surtidos", "ordenes", "Lo que piden", OrdenesPagina::new,
                "órdenes de reabasto, pedidos de las sucursales, faltantes, por surtir");
        junto("surtidos", "credito", "Lo que deben", CreditoPagina::new,
                "crédito, adeudos, abonos, deudas de las sucursales");
        junto("surtidos", "sobra", "Lo que sobra", DeSobraPagina::new,
                "temporada terminada, exceso, arriba del máximo, de más, dinero parado, mandar a otra tienda");
        junto("surtidos", "no-cuadro", "Lo que no cuadró", DiferenciasPagina::new,
                "diferencias de la semana, faltantes, sobrantes, quién preparó, quién llevó");
        opcion("rutas", "Rutas y camiones", "mdi2m-map-marker-path", RutasPagina::new,
                "cargas, celular del chofer, vehículos, chequeo, gasolina, combustible");
        junto("rutas", "rutas", "Rutas y camiones", null, "");
        junto("rutas", "distribuidores", "Choferes", DistribuidoresPagina::new,
                "distribuidores, encargados, almacenistas, PIN");
        junto("rutas", "descargas", "App del teléfono", DescargaChoferesPagina::new,
                "descarga choferes, aplicación del teléfono, celular, instalar");
        menu.grupo("Productos");
        opcion("productos", "Productos", "mdi2p-package-variant-closed", ProductosPagina::new,
                "catálogo, categorías, presentaciones, códigos de barras, temporada, dónde se vende");
        opcion("productos-sucursal", "Productos por sucursal", "mdi2v-view-list-outline", ProductosSucursalPagina::new,
                "cambiar precio, subir precio, existencias de una sucursal, límites, mínimos, máximos, rotación");
        menu.grupo("Ventas y dinero");
        opcion("ventas", "Ventas", "mdi2r-receipt-text-outline", VentasPagina::new,
                "tickets, canceladas");
        junto("ventas", "ventas", "Ventas", null, "");
        junto("ventas", "devoluciones", "Devoluciones", DevolucionesPagina::new,
                "reembolsos, cambios, regresar mercancía al almacén");
        opcion("cortes", "Cortes de caja", "mdi2c-calculator-variant-outline", CortesPagina::new,
                "turnos, cajas abiertas, efectivo, sobrantes, faltantes, diferencias");
        // Lo que no es de todos los días: plegado, para que a la vista queden solo nueve opciones. Nada se quita:
        // se abre con un clic, y «Ir a…» y los botones de Inicio llegan directo.
        menu.grupoGuardado("Más opciones", "mdi2d-dots-horizontal");
        opcion("precios", "Ganancias y promociones", "mdi2p-percent-outline", PreciosPagina::new,
                "ganancia, utilidad, canales, mayoreo, descuentos, promociones, ofertas");
        opcion("ajustes", "Ajustes de inventario", "mdi2c-clipboard-edit-outline", AjustesPagina::new,
                "mermas, conteo físico, contar con escáner, sobrantes, faltantes, caducidad, transformaciones");
        opcion("gastos", "Gastos y sueldos", "mdi2c-cash-minus", GastosPagina::new,
                "renta, luz, pagos");
        junto("gastos", "gastos", "Gastos", null, "");
        junto("gastos", "nomina", "Nómina", NominaPagina::new,
                "sueldos, salarios, comida, semanas");
        junto("gastos", "comisiones", "Comisiones", ComisionesPagina::new,
                "premios por vender, comisión");
        junto("gastos", "pago", "Sueldo o comisión", CompararPagoPagina::new,
                "comparar pago fijo y variable, cuánto pagar");
        soloAlUsarla("pago"); // se abre con el botón de «Comisiones» o desde «Ir a…»
        opcion("indicadores", "Indicadores", "mdi2c-chart-line", IndicadoresPagina::new,
                "metas, utilidad, ganancias, gráficas, comparación, KPI, análisis");
        junto("indicadores", "indicadores", "Cómo va", null, "");
        junto("indicadores", "comparar", "Comparar", CompararPagina::new,
                "año pasado, mes pasado, crecimiento, crecer, kilos");
        junto("indicadores", "quien-gana", "Quién gana", QuienGanaPagina::new,
                "ganancia del almacén, ganancia de cada tienda, utilidad por sucursal, separar");
        junto("indicadores", "cierre", "Fin de mes", CierreMesPagina::new,
                "proyección, pronóstico, va a alcanzar, faltará dinero, cierre del mes");
        junto("indicadores", "mayoreo", "Ventas de mayoreo", MayoreoPagina::new,
                "ventas por volumen, descuentos por cantidad");
        opcion("sucursales", "Sucursales", "mdi2s-storefront-outline", SucursalesPagina::new,
                "tiendas, cremerías, canal de precios");
        opcion("usuarios", "Usuarios y horarios", "mdi2a-account-group-outline", UsuariosPagina::new,
                "personal, empleados, cajeros, supervisores, roles, contraseñas, accesos");
        junto("usuarios", "usuarios", "Usuarios y horarios", null, "");
        junto("usuarios", "asistencia", "Entradas y retardos", AsistenciaPagina::new,
                "asistencia, faltas, puntualidad, llegó tarde, checador, días trabajados");
        opcion("cajas", "Estado de las cajas", "mdi2m-monitor-dashboard", EstadoCajasPagina::new,
                "internet, conexión, computadoras, sin actualizar, versión");
        opcion("historial", "Historial", "mdi2h-history", HistorialPagina::new,
                "movimientos, quién lo hizo, bitácora");
        // «Más opciones» queda como la persona lo dejó en esta caja.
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
        atajo("Cambiar el precio en una sucursal", "productos-sucursal#precios");
        atajo("Cambiar precios, mínimos y máximos con Excel", "productos-sucursal#excel");
        atajo("Nueva compra", "compras#nueva");
        atajo("Proveedores", "compras#proveedores");
        atajo("Inventario inicial: lo que ya tenía", "almacen#inicial");
        atajo("Nuevo surtido", "surtidos#nuevo");
        atajo("Mandar de una sucursal a otra", "surtidos#tiendas");
        atajo("Qué contar hoy", "ajustes#contar");

        menu.setRegistros(this::registros);

        boolean preferencia = navegador.contexto().preferencias().menuCompacto();
        menu.compactoProperty().set(preferencia);
        menu.compactoProperty().addListener((o, a, b) -> {
            if (!ajusteAutomatico) {
                navegador.contexto().preferencias().guardarMenuCompacto(b);
            }
        });
        // En ventanas angostas (o con escalado alto) el menú se compacta solo, sin cambiar la preferencia.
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

        actualizarContadores();
        ir("avisos");

        // En toda la ventana: después de tocar el menú, Ctrl+F y F5 tienen que seguir sirviendo.
        javafx.event.EventHandler<KeyEvent> atajos = this::atajos;
        contenido.sceneProperty().addListener((o, antes, escena) -> {
            if (antes != null) {
                antes.removeEventFilter(KeyEvent.KEY_PRESSED, atajos);
            }
            if (escena != null) {
                escena.addEventFilter(KeyEvent.KEY_PRESSED, atajos);
            }
        });
        if (contenido.getScene() != null) {
            contenido.getScene().addEventFilter(KeyEvent.KEY_PRESSED, atajos);
        }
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

    /**
     * Pantallas de lo mismo bajo una sola opción del menú: se cambia entre ellas con las pestañas de arriba.
     * Cada una conserva su clave, así que los destinos ({@code "ordenes"}), la guía y «Ir a…» no cambian.
     *
     * @param fabrica null para la que ya es la opción del menú
     */
    private void junto(String opcion, String clave, String pestana, Function<AdminContexto, Pagina> fabrica,
                       String otrasPalabras) {
        com.cremerias.puntoventa.ui.componentes.Pestanas franja = franjas.computeIfAbsent(opcion, k -> {
            var nueva = new com.cremerias.puntoventa.ui.componentes.Pestanas();
            nueva.getStyleClass().add("franja-pantallas");
            return nueva;
        });
        javafx.scene.control.ToggleButton boton = franja.agregar(pestana);
        boton.setId("junto-" + clave);
        boton.setOnAction(e -> ir(clave));
        pestanas.put(clave, boton);
        opcionDe.put(clave, opcion);
        if (fabrica != null) {
            opciones.put(clave, new Opcion(clave, fabrica));
            menu.atajo(opcion, pestana, otrasPalabras, () -> ir(clave));
        }
    }

    /** Una pantalla de vez en cuando: su pestaña solo se ve mientras está abierta, para que la franja quede corta. */
    private void soloAlUsarla(String clave) {
        javafx.scene.control.ToggleButton pestana = pestanas.get(clave);
        pestana.visibleProperty().bind(pestana.selectedProperty());
        pestana.managedProperty().bind(pestana.visibleProperty());
    }

    /** Marca en el menú la opción de la pantalla y, si es de varias, su pestaña. */
    private void marcar(String clave) {
        menu.seleccionar(opcionDe.getOrDefault(clave, clave));
        javafx.scene.control.ToggleButton pestana = pestanas.get(clave);
        if (pestana != null) {
            pestana.setSelected(true);
        }
    }

    /** Lo que «Ir a…» encuentra por su nombre o su código: abre su pantalla con ese renglón ya elegido. */
    private List<MenuLateral.Destino> registros() {
        List<MenuLateral.Destino> lista = new ArrayList<>();
        contexto.admin().productos().listar().forEach(p -> lista.add(registro("productos", p.id(), p.nombre(),
                "Producto", "mdi2p-package-variant-closed", Stream.concat(
                        Stream.of(dato("Marca", p.marca()), dato("Clave", p.clave()), dato("Inventario", p.codigoInventario())),
                        p.presentaciones().stream().map(x -> dato("Código", x.codigoBarras()))))));
        contexto.admin().sucursales().listar().forEach(s -> lista.add(registro("sucursales", s.id(), s.nombre(),
                "Sucursal", "mdi2s-storefront-outline", Stream.of(dato("Dirección", s.direccion())))));
        contexto.admin().usuarios().listar().forEach(f -> lista.add(registro("usuarios", f.usuario().id(),
                f.usuario().nombreCompleto(), f.usuario().rol().nombre(), "mdi2a-account-outline",
                Stream.of(dato("Usuario", f.usuario().usuario())))));
        contexto.admin().compras().proveedores().forEach(p -> lista.add(registro("compras", p.id(), p.nombre(),
                "Proveedor", "mdi2t-truck-outline", Stream.of(dato("RFC", p.rfc()), dato("Contacto", p.contacto()),
                        dato("Teléfono", p.telefono())))));
        return lista;
    }

    private static String dato(String nombre, String valor) {
        return valor == null || valor.isBlank() ? "" : nombre + " " + valor.replace(',', ' ');
    }

    private MenuLateral.Destino registro(String pantalla, String id, String nombre, String tipo, String icono,
                                         Stream<String> datos) {
        return new MenuLateral.Destino(pantalla + "#ver:" + id, nombre, tipo, icono, "",
                datos.filter(d -> !d.isEmpty()).distinct().collect(Collectors.joining(",")),
                () -> ir(pantalla + "#ver:" + id));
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
            marcar(clave);
            if (seccion != null) {
                paginas.get(clave).abrir(seccion);
            }
            return;
        }
        Pagina saliente = actual == null ? null : paginas.get(actual);
        if (saliente != null && saliente.cambiosPendientes()) {
            marcar(actual);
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
        marcar(clave);
        Pagina pagina = paginas.computeIfAbsent(clave, k -> opcion.fabrica().apply(contexto));
        var franja = franjas.get(opcionDe.getOrDefault(clave, clave));
        if (franja == null) {
            contenido.getChildren().setAll(pagina.vista());
        } else {
            javafx.scene.layout.VBox conFranja = new javafx.scene.layout.VBox(franja, pagina.vista());
            javafx.scene.layout.VBox.setVgrow(pagina.vista(), javafx.scene.layout.Priority.ALWAYS);
            contenido.getChildren().setAll(conFranja);
        }
        mostrar(pagina);
        com.cremerias.puntoventa.ui.componentes.Diseno.llegar(pagina.vista());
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
                inventarioGuardado = contexto.ctx().reconciliacion().porContar(contexto.usuario()).size()
                        + contexto.admin().llegadas().porAclarar(contexto.usuario());
                pesadosEn = ahora;
            }
            return new Conteos(contexto.admin().ordenes().contarPendientes(),
                    contexto.ctx().auth().accesos().contarPendientes(),
                    contexto.admin().alertas().apagados().contains(
                            com.cremerias.puntoventa.service.admin.AlertaService.Aviso.SIN_VENTA) ? 0 : sinVentaGuardado,
                    inventarioGuardado);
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
            menu.setContador("surtidos", c.ordenes());
            com.cremerias.puntoventa.ui.componentes.Pestanas.setContador(pestanas.get("ordenes"), c.ordenes(), true);
            menu.setContador("avisos", c.ordenes() + c.bloqueos() + c.sinVenta() + c.inventario());
            if (ordenesAnteriores >= 0 && c.ordenes() > ordenesAnteriores && !propia && !accionPropia) {
                contexto.avisos().conAccion("Una sucursal llegó a su mínimo y pidió mercancía.", "Ver qué piden",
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
