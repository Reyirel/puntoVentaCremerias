package com.cremerias.puntoventa.service.admin;

import com.cremerias.puntoventa.db.Database;
import com.cremerias.puntoventa.security.PasswordHasher;

import java.time.Clock;

/** Servicios del panel del administrador (almacén central). */
public class Administracion {

    private final SucursalService sucursales;
    private final UsuarioService usuarios;
    private final ProductoAdminService productos;
    private final AlmacenService almacen;
    private final SurtidoService surtidos;
    private final OrdenService ordenes;
    private final LimitesService limites;
    private final SobranteTemporadaService sobrantesTemporada;
    private final CreditoService credito;
    private final PreciosService precios;
    private final CompraService compras;
    private final RecepcionSurtidoService recepciones;
    private final DevolucionSucursalService devolucionesSucursal;
    private final ComisionService comisiones;
    private final GastoService gastos;
    private final NominaService nomina;
    private final AlertaService alertas;
    private final AvisoRespaldosService avisoRespaldos;
    private final BitacoraService bitacora;
    private final PuestaEnMarchaService puestaEnMarcha;
    private final CompletarDatosService completar;
    private final HistoriaProductoService historia;
    private final PrecioEnTiendaService precioEnTienda;
    private final TrasladoService traslados;
    private final InventarioInicialService inventarioInicial;
    private final LlegadaSurtidoService llegadas;
    private final ConteoService conteos;
    private final AsistenciaService asistencia;
    private final ReportesService reportes;
    private final CaducidadService caducidades;
    private final CombustibleService combustible;
    private final ClaveSatService clavesSat;
    private final PaqueteService paquetes;
    private final ListaExcelService listaExcel;
    private final InicialExcelService inicialExcel;
    private final ControlService control;

    public Administracion(Database database, PasswordHasher hasher, Clock reloj, String dispositivoId) {
        this.sucursales = new SucursalService(database, dispositivoId);
        String almacenId = sucursales.almacen().map(s -> s.id()).orElse(null);
        this.usuarios = new UsuarioService(database, hasher, dispositivoId);
        this.productos = new ProductoAdminService(database, reloj, dispositivoId);
        this.almacen = new AlmacenService(database, dispositivoId, almacenId);
        this.precios = new PreciosService(database, dispositivoId, almacenId);
        this.surtidos = new SurtidoService(database, dispositivoId, almacen, precios);
        this.compras = new CompraService(database, dispositivoId, almacenId);
        this.recepciones = new RecepcionSurtidoService(database, dispositivoId, almacenId);
        this.devolucionesSucursal = new DevolucionSucursalService(database, dispositivoId, almacenId);
        this.ordenes = new OrdenService(database, dispositivoId);
        this.limites = new LimitesService(database, dispositivoId);
        this.credito = new CreditoService(database, dispositivoId);
        this.comisiones = new ComisionService(database, dispositivoId);
        this.gastos = new GastoService(database, dispositivoId);
        this.nomina = new NominaService(database, dispositivoId);
        this.alertas = new AlertaService(database, reloj, dispositivoId);
        this.avisoRespaldos = new AvisoRespaldosService(database, reloj, dispositivoId);
        this.bitacora = new BitacoraService(database);
        this.puestaEnMarcha = new PuestaEnMarchaService(database);
        this.completar = new CompletarDatosService(database, dispositivoId);
        this.historia = new HistoriaProductoService(database);
        this.precioEnTienda = new PrecioEnTiendaService(database, dispositivoId);
        this.traslados = new TrasladoService(database, devolucionesSucursal, surtidos);
        this.inventarioInicial = new InventarioInicialService(database, dispositivoId);
        this.llegadas = new LlegadaSurtidoService(database, dispositivoId, surtidos, recepciones);
        this.conteos = new ConteoService(database, reloj, dispositivoId);
        this.asistencia = new AsistenciaService(database, reloj);
        this.control = new ControlService(database);
        this.sobrantesTemporada = new SobranteTemporadaService(database, reloj, dispositivoId, productos);
        this.caducidades = new CaducidadService(database, dispositivoId);
        this.combustible = new CombustibleService(database, dispositivoId);
        this.clavesSat = new ClaveSatService(database, dispositivoId);
        this.paquetes = new PaqueteService(database, dispositivoId, almacenId);
        this.listaExcel = new ListaExcelService(database, sucursales, precioEnTienda, limites);
        this.inicialExcel = new InicialExcelService(productos, inventarioInicial, caducidades, precios);
        this.reportes = new ReportesService(database, sucursales, gastos, nomina);
    }

    public SucursalService sucursales() {
        return sucursales;
    }

    public UsuarioService usuarios() {
        return usuarios;
    }

    /** Lo que les falta a los productos (código de barras, categoría, costo) y cómo completarlo. */
    public CompletarDatosService completar() {
        return completar;
    }

    /** Todo lo que entró y salió de un producto en un lugar, con cuánto había antes y después. */
    public HistoriaProductoService historia() {
        return historia;
    }

    /** Cambiar el precio de lo que ya está en la tienda. */
    public PrecioEnTiendaService precioEnTienda() {
        return precioEnTienda;
    }

    /** Mandar mercancía de una tienda a otra. */
    public LlegadaSurtidoService llegadas() {
        return llegadas;
    }

    /** Lo que ya había antes de usar el sistema. */
    public InventarioInicialService inventarioInicial() {
        return inventarioInicial;
    }

    public TrasladoService traslados() {
        return traslados;
    }

    /** Qué toca contar hoy en cada lugar. */
    public ConteoService conteos() {
        return conteos;
    }

    /** A qué hora entró y salió cada quien. */
    public AsistenciaService asistencia() {
        return asistencia;
    }

    public ProductoAdminService productos() {
        return productos;
    }

    public AlmacenService almacen() {
        return almacen;
    }

    public SurtidoService surtidos() {
        return surtidos;
    }

    public OrdenService ordenes() {
        return ordenes;
    }

    public SubirProductosService subirProductos() {
        return new SubirProductosService(productos, limites);
    }

    /** Lo que ya había antes de usar el sistema, con una hoja de Excel. */
    public InicialExcelService inicialExcel() {
        return inicialExcel;
    }

    /** Precios, mínimos y máximos de muchos productos con una hoja de Excel. */
    public ListaExcelService listaExcel() {
        return listaExcel;
    }

    /** Cargas de gasolina de los camiones. */
    public CombustibleService combustible() {
        return combustible;
    }

    /** Lo que quedó de los productos de temporada que ya terminaron. */
    public SobranteTemporadaService sobrantesTemporada() {
        return sobrantesTemporada;
    }

    public LimitesService limites() {
        return limites;
    }

    public CreditoService credito() {
        return credito;
    }

    public PreciosService precios() {
        return precios;
    }

    public CompraService compras() {
        return compras;
    }

    public RecepcionSurtidoService recepciones() {
        return recepciones;
    }

    public DevolucionSucursalService devolucionesSucursal() {
        return devolucionesSucursal;
    }

    public ComisionService comisiones() {
        return comisiones;
    }

    public GastoService gastos() {
        return gastos;
    }

    /** Entregas que no cuadran, mercancía de sobra y comparación de proveedores. */
    public ControlService control() {
        return control;
    }

    public CaducidadService caducidades() {
        return caducidades;
    }

    public ClaveSatService clavesSat() {
        return clavesSat;
    }

    /** Productos que se arman con otros. */
    public PaqueteService paquetes() {
        return paquetes;
    }

    /** Comparar con el año pasado, mayoreo y cómo cerrará el mes. */
    public ReportesService reportes() {
        return reportes;
    }

    public NominaService nomina() {
        return nomina;
    }

    public AvisoRespaldosService avisoRespaldos() {
        return avisoRespaldos;
    }

    public AlertaService alertas() {
        return alertas;
    }

    public BitacoraService bitacora() {
        return bitacora;
    }

    public PuestaEnMarchaService puestaEnMarcha() {
        return puestaEnMarcha;
    }
}
