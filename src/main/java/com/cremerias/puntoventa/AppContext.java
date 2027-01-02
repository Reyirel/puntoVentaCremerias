package com.cremerias.puntoventa;

import com.cremerias.puntoventa.repository.ConfigLocalRepository;
import com.cremerias.puntoventa.sync.Nube;
import com.cremerias.puntoventa.sync.DatosPorDecidir;
import com.cremerias.puntoventa.config.AppPaths;
import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.db.Migraciones;
import com.cremerias.puntoventa.db.Respaldos;
import com.cremerias.puntoventa.repository.DispositivoRepository;
import com.cremerias.puntoventa.repository.SesionRepository;
import com.cremerias.puntoventa.repository.SucursalRepository;
import com.cremerias.puntoventa.repository.UsuarioRepository;
import com.cremerias.puntoventa.util.HoraConfiable;
import com.cremerias.puntoventa.security.PasswordHasher;
import com.cremerias.puntoventa.service.AjusteService;
import com.cremerias.puntoventa.service.AuthService;
import com.cremerias.puntoventa.service.CajaService;
import com.cremerias.puntoventa.service.CatalogoService;
import com.cremerias.puntoventa.service.IndicadoresService;
import com.cremerias.puntoventa.service.InventarioSucursalService;
import com.cremerias.puntoventa.service.VentaEsperaService;
import com.cremerias.puntoventa.service.VentaService;
import com.cremerias.puntoventa.service.admin.Administracion;
import com.cremerias.puntoventa.service.DatosIniciales;
import com.cremerias.puntoventa.service.DevolucionService;
import com.cremerias.puntoventa.service.PreferenciasService;
import com.cremerias.puntoventa.service.ReconciliacionService;
import com.cremerias.puntoventa.service.SesionActual;
import com.cremerias.puntoventa.service.SinVentaService;
import com.cremerias.puntoventa.service.TransformacionService;
import com.cremerias.puntoventa.sync.CajaNueva;
import com.cremerias.puntoventa.sync.ClienteSupabase;
import com.cremerias.puntoventa.sync.ConexionCaja;
import com.cremerias.puntoventa.sync.ConfigNube;
import com.cremerias.puntoventa.sync.ErrorNube;
import com.cremerias.puntoventa.sync.ProyectoNube;
import com.cremerias.puntoventa.sync.Sincronizador;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Arma los servicios de la aplicación (inyección de dependencias manual). */
public final class AppContext implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AppContext.class);

    private final Database database;
    private final AuthService auth;
    private final PreferenciasService preferencias;
    private final SesionActual sesionActual = new SesionActual();
    private final ScheduledExecutorService respaldoDiario = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread hilo = new Thread(r, "respaldo-diario");
        hilo.setDaemon(true);
        return hilo;
    });
    private final Sincronizador sincronizador;
    private final CatalogoService catalogo;
    private final CajaService caja;
    private final VentaService ventas;
    private final com.cremerias.puntoventa.service.UltimasPiezas ultimasPiezas;
    private final VentaEsperaService ventasEspera;
    private final InventarioSucursalService inventarioSucursal;
    private final SinVentaService sinVenta;
    private final AjusteService ajustes;
    private final TransformacionService transformaciones;
    private final DevolucionService devoluciones;
    private final ReconciliacionService reconciliacion;
    private final IndicadoresService indicadores;
    private final Administracion administracion;
    /** Proyecto con el que esta computadora se puede conectar a la nube; nulo si ya está conectada. */
    private final ProyectoNube porConectar;

    private AppContext(Database database, AuthService auth, PreferenciasService preferencias,
                       Sincronizador sincronizador, CatalogoService catalogo, CajaService caja,
                       Administracion administracion, ProyectoNube porConectar) {
        this.porConectar = porConectar;
        this.database = database;
        this.auth = auth;
        this.preferencias = preferencias;
        this.sincronizador = sincronizador;
        sincronizador.siAlguienTrabaja(() -> sesionActual.obtener().isPresent());
        this.catalogo = catalogo;
        this.caja = caja;
        this.ventas = new VentaService(database, caja.dispositivoId());
        this.ultimasPiezas = new com.cremerias.puntoventa.service.UltimasPiezas(database, caja.dispositivoId());
        this.ventasEspera = new VentaEsperaService(database);
        this.inventarioSucursal = new InventarioSucursalService(database);
        this.sinVenta = new SinVentaService(database, Clock.systemDefaultZone());
        this.ajustes = new AjusteService(database, caja.dispositivoId());
        this.transformaciones = new TransformacionService(database, caja.dispositivoId());
        this.devoluciones = new DevolucionService(database, caja.dispositivoId());
        this.reconciliacion = new ReconciliacionService(database, caja.dispositivoId());
        this.indicadores = new IndicadoresService(database, caja.dispositivoId(), administracion.gastos(),
                administracion.nomina(), administracion.credito());
        this.administracion = administracion;
    }

    public static AppContext iniciar() {
        return iniciar(false);
    }

    private static volatile boolean seguirConDano;
    private static volatile java.time.LocalDateTime respaldoTerminado;

    /** De cuándo es el respaldo que se terminó de poner al abrir, o nulo. */
    public static java.time.LocalDateTime respaldoTerminado() {
        return respaldoTerminado;
    }

    /** La persona decidió seguir por ahora con la base dañada (para que suba lo que falta). */
    public static void seguirConDano() {
        seguirConDano = true;
    }

    /** @param reemplazarConLaNube la caja se acaba de conectar: lo que tenga se cambia por lo de la nube */
    private static AppContext iniciar(boolean reemplazarConLaNube) {
        AppPaths.crearDirectorios();
        try {
            Respaldos.terminarRestauracion(AppPaths.baseDeDatos(), AppPaths.respaldos()).ifPresent(f -> respaldoTerminado = f);
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo terminar de poner el respaldo. Cierra otros programas y vuelve a abrir la caja.", e);
        }
        Database database = new Database(AppPaths.baseDeDatos());
        log.info("Base de datos local: {}", database.archivo());

        Respaldos respaldos = new Respaldos(database, AppPaths.respaldos());
        Migraciones migraciones = new Migraciones(database);
        if (Files.exists(database.archivo())) {
            if (!seguirConDano) {
                try {
                    respaldos.revisarAlAbrir();
                } catch (IOException e) {
                    log.warn("No se pudo quitar la señal de base dañada", e);
                }
            }
            if (migraciones.hayPorAplicar()) {
                respaldos.respaldarAntesDeActualizar();
            } else if (!respaldos.esGrande()) {
                respaldos.respaldarSiCorresponde();
            }
        }
        migraciones.aplicar();

        boolean soloLocal = AppPaths.soloLocal();
        ClienteSupabase nube = soloLocal ? null
                : ConfigNube.cargar(AppPaths.configNube()).map(ClienteSupabase::new).orElse(null);
        ProyectoNube porConectar = null;
        if (soloLocal) {
            log.info("Caja de prueba solo local: no se conecta a la nube");
        } else if (nube == null) {
            porConectar = ProyectoNube.incluido().orElse(null);
            log.info(porConectar == null
                    ? "Sin conexión con la nube configurada ({}): la caja trabaja solo en local"
                    : "Caja sin conectar a la nube ({}): se conecta cuando entre un usuario de la nube", AppPaths.configNube());
        } else {
            log.info("Caja conectada a la nube: {}", nube.config());
            try {
                // Caja recién instalada (o recién conectada): toma los datos de la nube en vez de
                // crear los de ejemplo.
                if (reemplazarConLaNube) {
                    CajaNueva.reemplazarConLaNube(database, nube);
                } else {
                    CajaNueva.prepararDesdeNube(database, nube);
                }
            } catch (IOException | ErrorNube e) {
                log.error("No se pudieron bajar los datos de la nube; configuración en {}", AppPaths.configNube(), e);
                throw new IllegalStateException("No se pudieron bajar los datos de la nube. Revisa el internet y vuelve a "
                        + "abrir el programa.", e);
            }
            Optional<ProyectoNube> proyecto = ProyectoNube.incluido();
            if (proyecto.isPresent() && !CajaNueva.recibioDatosDeLaNube(database)) {
                // Con esta cuenta la caja nunca ha recibido nada (se creó a mano y no puede ver la
                // nube, o la caja tiene datos propios): así no sincronizaría nunca. Queda como una
                // caja sin conectar: al entrar un administrador de la nube se conecta con su propia
                // cuenta y sus datos se cambian por los de la nube.
                log.warn("La caja nunca ha recibido datos de la nube con la cuenta {}: se vuelve a conectar cuando"
                        + " entre un usuario de la nube", nube.config().correo());
                porConectar = proyecto.get();
                nube = null;
            }
        }

        PasswordHasher hasher = new PasswordHasher();
        // Una caja nueva espera a que entre un usuario de la nube, que trae los datos de verdad: nunca se crean
        // usuarios ni catálogo de ejemplo. Un programa armado sin su nube no arranca.
        // La caja de prueba arranca limpia: solo el administrador, sin sucursales ni catálogo de ejemplo.
        if (soloLocal) {
            new DatosIniciales(database, hasher).sembrarSoloAdministrador();
        } else if (nube == null && porConectar == null && database.con(c -> new UsuarioRepository().contar(c)) == 0) {
            throw new IllegalStateException("A este programa le falta la conexión con la nube y no se puede usar."
                    + " Instálalo otra vez con el instalador de la sede principal.");
        }
        // Las entradas y salidas del personal van con la hora de verdad aunque alguien mueva la de Windows.
        HoraConfiable hora = nube == null ? new HoraConfiable() : nube.hora();
        try {
            database.con(c -> new ConfigLocalRepository().obtener(c, ConfigLocalRepository.HORA_BUENA))
                    .map(com.cremerias.puntoventa.util.Tiempo::leer).ifPresent(hora::recordar);
        } catch (java.time.DateTimeException e) {
            log.warn("La última hora guardada no se puede leer; se toma la de la nube cuando conteste", e);
        }
        Clock relojBueno = hora.corregido(Clock.systemDefaultZone());
        String dispositivoId = database.enTransaccion(c -> {
            // Esta terminal es una caja de sucursal (no el almacén).
            String sucursal = sucursalPrincipal(c).orElse(null);
            String id = new DispositivoRepository().obtenerOCrear(c, sucursal);
            int huerfanas = new SesionRepository().cerrarHuerfanas(c, id, relojBueno.instant());
            if (huerfanas > 0) {
                log.warn("Se cerraron {} sesiones que quedaron abiertas (cierre inesperado)", huerfanas);
            }
            return id;
        });

        AuthService auth = new AuthService(database, hasher, relojBueno, dispositivoId);
        Sincronizador sincronizador = new Sincronizador(database, dispositivoId, nube, porConectar != null);
        sincronizador.iniciar();
        // Sin sucursal todavía: la caja carga el catálogo de la sucursal de quien entra.
        CatalogoService catalogo = new CatalogoService(database, null);
        Clock reloj = Clock.systemDefaultZone();
        Administracion administracion = new Administracion(database, hasher, reloj, dispositivoId);
        try {
            administracion.productos().revisarTemporadas();
        } catch (RuntimeException e) {
            // Una revisión fallida no debe impedir que la app arranque.
            log.warn("No se pudieron revisar las temporadas de productos", e);
        }
        AppContext nuevo = new AppContext(database, auth, new PreferenciasService(database), sincronizador, catalogo,
                new CajaService(database, dispositivoId), administracion, porConectar);
        // Muchas cajas nunca se apagan: el respaldo diario no puede depender de que alguien abra el programa.
        Runnable avisar = () -> administracion.avisoRespaldos().revisar(respaldos.ultimo(), respaldos.causa());
        nuevo.respaldoDiario.schedule(() -> {
            if (respaldos.esGrande()) {
                // No se hizo al abrir para no hacer esperar: se hace ya que la persona está trabajando.
                respaldos.respaldarSiCorresponde();
            }
            avisar.run();
        }, 3, TimeUnit.MINUTES);
        nuevo.respaldoDiario.scheduleWithFixedDelay(() -> {
            respaldos.respaldarSiCorresponde();
            avisar.run();
        }, 1, 1, TimeUnit.HOURS);
        database.reusarLecturas();
        return nuevo;
    }

    /**
     * El proyecto de la nube de esta computadora (para las funciones que no usan la cuenta de la caja,
     * como crear cuentas de la app). Vacío en la caja de prueba o sin nube configurada.
     */
    public Optional<ProyectoNube> proyectoNube() {
        if (AppPaths.soloLocal()) {
            return Optional.empty();
        }
        return ConfigNube.cargar(AppPaths.configNube())
                .map(c -> new ProyectoNube(c.url(), c.clavePublica()))
                .or(ProyectoNube::incluido);
    }

    /** Esta computadora todavía no está conectada a la nube, pero se puede conectar sola. */
    public boolean porConectarALaNube() {
        return proyectoPorConectar() != null;
    }

    /**
     * El proyecto con el que se puede conectar esta caja: el de una caja sin conectar o, si la nube
     * ya no acepta la cuenta de la caja (se borró al limpiar la base), el que trae la aplicación.
     */
    private ProyectoNube proyectoPorConectar() {
        if (porConectar != null) {
            return porConectar;
        }
        if (sincronizador != null && sincronizador.cuentaDeCajaRechazada()) {
            return ProyectoNube.incluido().orElse(null);
        }
        return null;
    }

    /**
     * Conecta esta computadora a la nube con un usuario de la nube: Supabase crea y registra la cuenta
     * de la caja y se guarda {@code supabase.properties}. Una computadora que nunca se conectó cambia
     * sus datos por los de la nube (los que hubiera quedan antes en una copia en
     * {@link AppPaths#reserva()}); una que ya sincronizaba y perdió su cuenta los conserva y sube
     * lo pendiente.
     *
     * <p>Si el usuario o la contraseña no sirven, no cambia nada. Si funciona, cierra este contexto
     * y devuelve el nuevo.
     *
     * @param conservar lo que decidió el administrador con los datos de antes: {@code true} los junta con los
     *                  de la nube, {@code false} empieza con los de la nube, {@code null} todavía no decide
     * @throws DatosPorDecidir si la nube no conoce esta computadora, hay datos de antes y nadie ha decidido
     */
    public AppContext conectarALaNube(String usuario, char[] contrasena, Boolean conservar) throws IOException, ErrorNube {
        ProyectoNube proyecto = proyectoPorConectar();
        if (proyecto == null) {
            throw new IllegalStateException("Esta caja ya está conectada a la nube o no trae el proyecto de Supabase");
        }
        return conectar(proyecto, usuario, contrasena, conservar);
    }

    /** Marca de que falta decidir: al segundo intento la nube ya conoce la caja y no volvería a preguntar. */
    static final String POR_DECIDIR = "nube.datos_por_decidir";

    AppContext conectar(ProyectoNube proyecto, String usuario, char[] contrasena, Boolean elegido)
            throws IOException, ErrorNube {
        String cajaId = caja.dispositivoId();
        String nombre = database.con(c -> {
            try (var ps = c.prepareStatement("SELECT nombre FROM dispositivo WHERE id = ?")) {
                ps.setString(1, cajaId);
                try (var rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString(1) : "Caja";
                }
            }
        });
        // Una caja que ya sincronizaba y solo perdió su cuenta conserva sus datos: lo que no ha subido
        // (ventas, usuarios nuevos…) se sube con la cuenta nueva. Si la nube no conoce la caja (se rehízo
        // o se limpió), lo de aquí se mezclaría con lo de la empresa: lo decide un administrador. Solo una computadora que nunca se conectó cambia sus datos por los de la nube, con
        // una copia antes.
        boolean reconexion = porConectar == null;
        ConexionCaja.Conexion conexion = ConexionCaja.conectarCaja(proyecto, usuario, contrasena, cajaId, nombre);
        ConfigNube config = conexion.config();
        ConfigLocalRepository local = new ConfigLocalRepository();
        boolean porDecidir = reconexion && (database.con(c -> local.obtener(c, POR_DECIDIR)).isPresent()
                || !conexion.yaRegistrada() && CajaNueva.recibioDatosDeLaNube(database));
        if (porDecidir) {
            database.enTransaccion(c -> {
                local.guardar(c, POR_DECIDIR, "1");
                return null;
            });
            boolean administrador = esAdministrador(new ClienteSupabase(config), usuario);
            if (!administrador || elegido == null) {
                throw new DatosPorDecidir(administrador, loQueHay());
            }
        }
        boolean conservar = porDecidir ? elegido : reconexion && conexion.yaRegistrada();
        if (porDecidir || !conservar) {
            CajaNueva.guardarCopiaSiTieneDatos(database, AppPaths.reserva());
        }
        if (porDecidir) {
            database.enTransaccion(c -> {
                local.eliminar(c, POR_DECIDIR);
                return null;
            });
        }
        close();
        config.guardar(AppPaths.configNube());
        log.info("Caja {} conectada a la nube con la cuenta {}{}", nombre, config.correo(),
                conservar ? " (conserva sus datos)" : "");
        AppContext nuevo = iniciar(!conservar);
        if (conservar) {
            // Quien la conectó puede no estar en esta computadora todavía, o tener aquí su contraseña
            // anterior: se espera a que bajen los usuarios para que pueda entrar de una vez.
            nuevo.sincronizador().esperarPrimeraRevision(java.time.Duration.ofSeconds(25));
        }
        return nuevo;
    }

    private static boolean esAdministrador(Nube nube, String usuario) throws IOException, ErrorNube {
        for (var u : nube.consultar("usuarios?select=usuario,rol,activo,eliminado_en&rol=eq.ADMINISTRADOR")) {
            if (u.path("usuario").asText().equalsIgnoreCase(usuario.strip()) && u.path("activo").asBoolean()
                    && !u.hasNonNull("eliminado_en")) {
                return true;
            }
        }
        return false;
    }

    private String loQueHay() {
        return database.con(c -> {
            try (var st = c.createStatement(); var rs = st.executeQuery("SELECT (SELECT COUNT(*) FROM productos),"
                    + " (SELECT COUNT(*) FROM compras), (SELECT COUNT(*) FROM ventas)")) {
                rs.next();
                return cuantos(rs.getInt(1), "producto") + ", " + cuantos(rs.getInt(2), "compra") + " y "
                        + cuantos(rs.getInt(3), "venta");
            }
        });
    }

    private static String cuantos(int n, String que) {
        return n + " " + que + (n == 1 ? "" : "s");
    }

    private static Optional<String> sucursalPrincipal(java.sql.Connection c) throws java.sql.SQLException {
        try (var ps = c.prepareStatement("SELECT id FROM sucursales WHERE eliminado_en IS NULL AND es_almacen = 0 AND tipo <> 'RUTA' ORDER BY creado_en LIMIT 1");
             var rs = ps.executeQuery()) {
            return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
        }
    }

    public Database database() {
        return database;
    }

    public AuthService auth() {
        return auth;
    }

    public PreferenciasService preferencias() {
        return preferencias;
    }

    public SesionActual sesionActual() {
        return sesionActual;
    }

    public Sincronizador sincronizador() {
        return sincronizador;
    }

    public CatalogoService catalogo() {
        return catalogo;
    }

    public CajaService caja() {
        return caja;
    }

    public VentaService ventas() {
        return ventas;
    }

    /** De qué queda tan poco que otra caja pudo vender lo mismo. */
    public com.cremerias.puntoventa.service.UltimasPiezas ultimasPiezas() {
        return ultimasPiezas;
    }

    public VentaEsperaService ventasEspera() {
        return ventasEspera;
    }

    public InventarioSucursalService inventarioSucursal() {
        return inventarioSucursal;
    }

    /** Ajustes de inventario del almacén y de las sucursales. */
    public AjusteService ajustes() {
        return ajustes;
    }

    /** Transformaciones de un producto en otro con existencia propia. */
    public TransformacionService transformaciones() {
        return transformaciones;
    }

    /** Devoluciones y cambios de clientes sobre un ticket. */
    public DevolucionService devoluciones() {
        return devoluciones;
    }

    /** Existencias negativas por ventas sin conexión en varias cajas y su reacomodo. */
    public ReconciliacionService reconciliacion() {
        return reconciliacion;
    }

    /** Varios guardados como uno solo: o quedan todos, o ninguno. */
    public <T> T todoJunto(java.util.function.Supplier<T> guardados) {
        return database.todoJunto(guardados);
    }

    /** Productos que llevan su plazo sin venderse (avisos para ofertarlos). */
    public SinVentaService sinVenta() {
        return sinVenta;
    }

    /** Venta, costo, utilidad y avance de meta por sucursal (módulo Indicadores). */
    public IndicadoresService indicadores() {
        return indicadores;
    }

    public Administracion admin() {
        return administracion;
    }

    public String nombreSucursal(String sucursalId) {
        return database.con(c -> new SucursalRepository().nombre(c, sucursalId)).orElse("Sin sucursal");
    }

    @Override
    public void close() {
        respaldoDiario.shutdown();
        sesionActual.obtener().ifPresent(s -> auth.cerrarSesion(s, "CIERRE_APLICACION"));
        sincronizador.close();
        database.soltar();
    }
}
