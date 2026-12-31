package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.ToggleSwitch;
import com.cremerias.puntoventa.sync.PorEntrar;
import com.cremerias.puntoventa.model.AvisoSinVenta;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.repository.OrdenRepository;
import com.cremerias.puntoventa.service.AccesoService;
import com.cremerias.puntoventa.service.SinVentaService;
import com.cremerias.puntoventa.service.admin.AlertaService.Aviso;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Columnas;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.scene.layout.Region;
import com.cremerias.puntoventa.ui.componentes.Dialogo;

/**
 * Inicio del administrador: un saludo, «Por hacer» y lo que se hace todos los días.
 *
 * <p>«Por hacer» junta en tarjetas todo lo pendiente de las demás pantallas, cada una con su número
 * real, en una frase y con un clic a donde se resuelve; la primera dice «Empieza aquí». Antes eran
 * paneles apilados con listas, y lo urgente quedaba abajo de lo que solo era informativo. Mientras
 * falte algo para empezar a vender, arriba salen los {@link PrimerosPasos}. El plazo de «productos sin
 * venta» se cambia en una ventanita: era un ajuste en medio del inicio.
 */
public class AvisosPagina extends Pagina {

    /** Con esto de anticipación todavía da tiempo de que llegue el pedido. */
    private static final int DIAS_POR_ACABARSE = 3;

    /** Todo lo que se muestra, cargado de una vez fuera del hilo de la interfaz. */
    private record Pendientes(List<OrdenRepository.Orden> ordenes, List<AccesoService.Bloqueo> bloqueos,
                              List<SinVentaService.SinVenta> sinVenta, List<Sucursal> sucursales, int negativos,
                              int diferencias, int sinCodigo, int sinCategoria, int sinCosto,
                              int porAcabarse, int porCaducar,
                              List<com.cremerias.puntoventa.service.admin.ReportesService.PagoPendiente> pagos,
                              List<com.cremerias.puntoventa.service.admin.EscritosDosFormas> dosFormas,
                              int pagosTienda, int canceladosQueLlegaron, int deTemporada,
                              List<AccesoService.Bloqueo> rechazados, java.util.Set<Aviso> apagados,
                              List<com.cremerias.puntoventa.service.admin.AvisoRespaldosService.SinRespaldo> sinRespaldo,
                              List<com.cremerias.puntoventa.service.admin.InventarioInicialService.PorRevisar> inicialDistinto) {
        boolean ve(Aviso x) {
            return !apagados.contains(x);
        }
    }

    /** Lo del día que se revisa en la nube y en los cortes (igual que «Para revisar hoy» del panel web). */
    private record Hoy(int cortes, long faltante, int cajas, int envios, int sinCerrar, int choferes, List<String> dobles,
                       List<PorEntrar.Atorado> atorados) {
    }

    private final Cargador carga = new Cargador();
    private final Cargador cargaHoy = new Cargador();
    private PrimerosPasos primeros;
    private static final double ANCHO_COLUMNA = 300;
    private static final double ANCHO_COLUMNA_MAXIMO = 480;
    /** Una columna por grupo; mientras carga, si falló o si no hay nada pendiente, lo que se dice va solo. */
    private final VBox tarjetas = new VBox();
    private final Button elegirAvisos = Ui.boton("Elegir avisos", "mdi2b-bell-cog-outline", "flat", "small");
    private VBox porHacer;
    private VBox secciones;
    private VBox panelSinVenta;
    private TablaDatos<SinVentaService.SinVenta> tablaSinVenta;
    private Pendientes ultimos;
    private Hoy hoy = new Hoy(0, 0, 0, 0, 0, 0, List.of(), List.of());

    public AvisosPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Inicio";
    }

    @Override
    protected Node construir() {
        VBox pagina = new VBox(Diseno.ESPACIO_L);
        pagina.getStyleClass().add("pagina");
        pagina.getChildren().add(saludo());

        tablaSinVenta = new TablaDatos<>(Diseno.Densidad.COMPACTA);
        tablaSinVenta.setClave(s -> s.sucursalId() + "/" + s.productoId());
        tablaSinVenta.dosLineas("Producto", SinVentaService.SinVenta::producto,
                s -> s.sucursal()).flexible(220);
        tablaSinVenta.cantidad("Existencia", SinVentaService.SinVenta::existencia, SinVentaService.SinVenta::unidad).ancho(120);
        tablaSinVenta.formato("Sin venderse", SinVentaService.SinVenta::sinVender,
                (s, v) -> AvisoSinVenta.formatear(v)).ancho(140).clase("columna-fuerte");
        tablaSinVenta.fecha("Última venta", SinVentaService.SinVenta::ultimaVenta, null).ancho(150);
        tablaSinVenta.tabla().setPrefHeight(48 + 6 * 44);
        tablaSinVenta.acciones(TablaDatos.Accion.boton("mdi2t-tag-outline", "Cambiar precio", this::cambiarPrecio));
        Button plazo = Ui.boton("Cambiar cuándo avisar", "mdi2c-cog-outline", "flat", "small");
        plazo.setOnAction(e -> cambiarPlazo());
        VBox tabla = Ui.panelTabla(null, tablaSinVenta);
        tabla.getStyleClass().setAll();
        panelSinVenta = Ui.panel("Productos sin venta", "Llevan su plazo sin venderse en la sucursal: conviene ponerlos en oferta.",
                plazo, tabla);
        Diseno.recortarRedondeado(panelSinVenta, Diseno.RADIO_PANEL);
        panelSinVenta.setId("inicio-sin-venta");
        mostrar(panelSinVenta, false);

        Label tituloPorHacer = new Label("Por hacer");
        tituloPorHacer.getStyleClass().add("inicio-seccion");
        Label ayudaPorHacer = new Label("Lo que está pendiente. Da clic para resolverlo.");
        ayudaPorHacer.getStyleClass().add("inicio-seccion-ayuda");
        Region espacio = new Region();
        HBox.setHgrow(espacio, Priority.ALWAYS);
        ayudaPorHacer.setMinWidth(0);
        elegirAvisos.setMinWidth(Region.USE_PREF_SIZE);
        elegirAvisos.setOnAction(e -> elegirAvisos());
        HBox encabezado = new HBox(10, tituloPorHacer, ayudaPorHacer, espacio, elegirAvisos);
        encabezado.setAlignment(Pos.CENTER_LEFT);
        tarjetas.setId("por-hacer");
        tarjetas.getChildren().add(EstadoVacio.cargando("Revisando pendientes…"));
        porHacer = new VBox(10, encabezado, tarjetas);

        secciones = new VBox(Diseno.ESPACIO_L);
        primeros = new PrimerosPasos(a, this::alMostrar);
        pagina.getChildren().addAll(primeros.nodo(), porHacer, secciones, panelSinVenta, accionesRapidas());
        return Ui.desplazable(pagina);
    }

    /** Directo a su precio en esa tienda, sin buscarlo otra vez. */
    private void cambiarPrecio(SinVentaService.SinVenta s) {
        java.time.LocalDate dia = java.time.LocalDate.now();
        com.cremerias.puntoventa.ui.componentes.Cargador.ejecutar(() -> {
            var tiendas = a.admin().sucursales().activas();
            var tienda = tiendas.stream().filter(x -> x.id().equals(s.sucursalId())).findFirst().orElseThrow();
            var fila = a.ctx().inventarioSucursal().listarDetallado(a.usuario(), tienda, dia, dia).stream()
                    .filter(x -> x.fila().producto().id().equals(s.productoId()) && !x.fila().precios().isEmpty())
                    .findFirst();
            return java.util.Map.entry(tiendas, fila);
        }, r -> r.getValue().ifPresentOrElse(x -> DialogoPrecioEnTienda.mostrar(a, x, r.getKey(), this::alMostrar),
                () -> a.avisos().info(s.producto() + " todavía no tiene precio en " + s.sucursal() + ".")),
                e -> a.avisos().error("No se pudo abrir: " + AdminContexto.mensaje(e)));
    }

    /** «Buenos días, Ana» con la fecha: dice de un vistazo dónde está uno. */
    private Node saludo() {
        int hora = java.time.LocalTime.now().getHour();
        String parte = hora < 12 ? "Buenos días" : hora < 19 ? "Buenas tardes" : "Buenas noches";
        String nombre = a.usuario().nombreCompleto().trim().split("\\s+")[0];
        Label hola = new Label(parte + ", " + nombre);
        hola.getStyleClass().add("inicio-saludo");
        Label sub = new Label("Esto es lo que hay para hoy en tus cremerías.");
        sub.getStyleClass().add("inicio-saludo-sub");
        VBox textos = new VBox(2, hola, sub);
        HBox.setHgrow(textos, Priority.ALWAYS);
        java.time.LocalDate d = java.time.LocalDate.now();
        java.time.format.DateTimeFormatter larga = java.time.format.DateTimeFormatter.ofPattern("EEEE d 'de' MMMM",
                Locale.forLanguageTag("es-MX"));
        String hoyEs = larga.format(d);
        Label fecha = new Label(Character.toUpperCase(hoyEs.charAt(0)) + hoyEs.substring(1));
        fecha.getStyleClass().add("inicio-fecha");
        fecha.setMinWidth(Region.USE_PREF_SIZE);
        HBox h = new HBox(16, textos, fecha);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    /** Lo que se hace todos los días, a un clic, con lo que hace cada botón dicho abajo. */
    private Node accionesRapidas() {
        Label titulo = new Label("Lo de todos los días");
        titulo.getStyleClass().add("inicio-seccion");
        Columnas botones = new Columnas(250, 400, 12);
        botones.getChildren().addAll(
                accion("Qué pedir", "Lo que se va a acabar, por proveedor", "mdi2c-clipboard-list-outline",
                        () -> DialogoQuePedir.abrir(a)),
                accion("Nueva compra", "Lo que llegó del proveedor", "mdi2c-cart-arrow-down", "compras#nueva"),
                accion("Nuevo surtido", "Mandar mercancía a una tienda", "mdi2t-truck-delivery-outline", "surtidos#nuevo"),
                accion("Qué contar hoy", "Diez productos, en unos minutos", "mdi2c-clipboard-check-outline",
                        () -> DialogoConteo.deHoy(a, () -> { })),
                accion("Nuevo producto", "Darlo de alta una sola vez", "mdi2p-package-variant-plus", "productos#nuevo"),
                accion("Ventas de hoy", "Tickets de todas las sucursales", "mdi2r-receipt-text-outline", "ventas#hoy"),
                accion("Cortes de caja", "Cómo cerraron los cajeros", "mdi2c-calculator-variant-outline", "cortes#hoy"),
                accion("Resumen del día", "Listo para mandar por WhatsApp", "mdi2c-clipboard-text-outline",
                        () -> DialogoResumenDia.abrir(a)));
        return new VBox(10, titulo, botones);
    }

    private Button accion(String titulo, String detalle, String icono, String destino) {
        return accion(titulo, detalle, icono, () -> a.irA().accept(destino));
    }

    private Button accion(String titulo, String detalle, String icono, Runnable alPulsar) {
        FontIcon ico = new FontIcon(icono);
        ico.getStyleClass().add("accion-rapida-icono");
        Label t = new Label(titulo);
        t.getStyleClass().add("accion-rapida-titulo");
        Label d = new Label(detalle);
        d.getStyleClass().add("accion-rapida-detalle");
        d.setWrapText(true);
        d.setMinHeight(Region.USE_PREF_SIZE);
        VBox textos = new VBox(2, t, d);
        textos.setAlignment(Pos.CENTER_LEFT);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        HBox contenido = new HBox(12, ico, textos);
        contenido.setAlignment(Pos.CENTER_LEFT);
        Button b = new Columnas.Tarjeta(contenido);
        b.getStyleClass().setAll("button", "accion-rapida");
        b.setAccessibleText(titulo + ". " + detalle);
        b.setOnAction(e -> alPulsar.run());
        return b;
    }

    @Override
    public void alMostrar() {
        primeros.revisar();
        cargaHoy.cargar(this::revisarHoy, h -> {
            hoy = h;
            pintarPorHacer();
        }, e -> {
            hoy = new Hoy(0, 0, 0, 0, 0, 0, List.of(), List.of());
            pintarPorHacer();
        });
        carga.cargar(() -> {
            // Lo que revisa todas las tiendas va a la vez: una cosa tras otra, con decenas de tiendas tardaba segundos.
            var sinVenta = Cargador.aparte(() -> a.admin().alertas().productosSinVenta());
            var porAcabarse = Cargador.aparte(() -> new com.cremerias.puntoventa.service.admin.QueComprarService(
                    a.ctx().database()).sugerencias(DIAS_POR_ACABARSE).size());
            var porCaducar = Cargador.aparte(() -> a.admin().caducidades().porCaducar(a.usuario(), java.time.LocalDate.now(),
                    com.cremerias.puntoventa.service.admin.CaducidadService.DIAS_DE_AVISO));
            return new Pendientes(a.admin().ordenes().pendientes(), a.ctx().auth().accesos().pendientes(),
                sinVenta.get(), a.admin().sucursales().tiendas(),
                a.ctx().reconciliacion().porContar(a.usuario()).size(),
                a.admin().llegadas().porAclarar(a.usuario()),
                a.admin().completar().contarSinCodigo(), a.admin().completar().contarSinCategoria(),
                a.admin().completar().contarSinCosto(),
                porAcabarse.get(), porCaducar.get(),
                a.admin().reportes().pagosPendientes(a.usuario(), java.time.LocalDate.now()),
                com.cremerias.puntoventa.service.admin.EscritosDosFormas.buscar(a.admin().productos().listar()),
                a.admin().credito().porConfirmar(a.admin().sucursales().tiendas(), a.usuario()).size(),
                a.admin().recepciones().canceladosQueLlegaron().size(),
                (int) a.admin().sobrantesTemporada().listar(a.usuario()).stream().map(s -> s.producto().id()).distinct().count(),
                a.ctx().auth().accesos().rechazadosHoy(), a.admin().alertas().apagados(),
                a.admin().avisoRespaldos().pendientes(), a.admin().inventarioInicial().porRevisar());
        }, p -> {
                    ultimos = p;
                    pintar(p);
                },
                e -> tarjetas.getChildren().setAll(EstadoVacio.error("No se pudieron revisar los pendientes.",
                        AdminContexto.mensaje(e), this::alMostrar)));
    }

    /** Lo que se resuelve aquí mismo: dar acceso y ver qué productos no se venden. */
    private void pintar(Pendientes p) {
        List<Node> nodos = new ArrayList<>();
        if (!p.bloqueos().isEmpty()) {
            nodos.add(seccionBloqueos(p.bloqueos(), false));
        }
        if (!p.rechazados().isEmpty()) {
            nodos.add(seccionBloqueos(p.rechazados(), true));
        }
        secciones.getChildren().setAll(nodos);
        tablaSinVenta.setDatos(p.sinVenta());
        if (p.sinVenta().isEmpty() || !p.ve(Aviso.SIN_VENTA)) {
            mostrar(panelSinVenta, false);
        }
        pintarPorHacer();
    }

    /**
     * Los pendientes se agrupan por la clase de trabajo, no por la pantalla de donde salen: así se sabe qué
     * hacer primero y qué se hace con la nota en la mano.
     */
    private enum Grupo {
        URGENTE("Atiende primero", "Hay alguien esperando o dinero de por medio."),
        RAPIDO("Se arreglan en un momento", "Unos cuantos clics, sin salir de aquí."),
        CAPTURAR("Por capturar", "Ten a la mano la nota, la factura o el conteo."),
        SEGUIR("Para seguir de cerca", "No urge, pero conviene revisarlo.");

        final String titulo;
        final String ayuda;

        Grupo(String titulo, String ayuda) {
            this.titulo = titulo;
            this.ayuda = ayuda;
        }
    }

    /** Una tarjeta pendiente: su número, qué es, a dónde lleva y en qué grupo va. */
    private record Tarea(Grupo grupo, int numero, String texto, String accion, Runnable ir) {
    }

    /** Las tarjetas, en el orden en que conviene atenderlas: primero lo que tiene a alguien esperando. */
    private void pintarPorHacer() {
        Pendientes p = ultimos;
        if (p == null) {
            return;
        }
        elegirAvisos.setText(p.apagados().isEmpty() ? "Elegir avisos" : "Elegir avisos (" + p.apagados().size()
                + palabra(p.apagados().size(), " apagado)", " apagados)"));
        List<Tarea> t = new ArrayList<>();
        if (!p.bloqueos().isEmpty()) {
            t.add(new Tarea(Grupo.URGENTE, p.bloqueos().size(), palabra(p.bloqueos().size(), "persona quiere entrar fuera de su horario",
                    "personas quieren entrar fuera de su horario"), "Decidir", () -> enfocar(secciones)));
        }
        if (hoy.choferes() > 0) {
            t.add(new Tarea(Grupo.URGENTE, hoy.choferes(), palabra(hoy.choferes(),
                    "chofer espera tu permiso: su carga no va completa", "pedidos esperan tu permiso: su carga no va completa"),
                    "Contestar", () -> a.irA().accept("rutas#entregas")));
        }
        if (hoy.cortes() > 0) {
            t.add(new Tarea(Grupo.URGENTE, hoy.cortes(), palabra(hoy.cortes(), "corte no cuadró hoy", "cortes no cuadraron hoy")
                    + (hoy.faltante() < 0 ? " (faltan " + com.cremerias.puntoventa.util.Dinero.formatear(-hoy.faltante()) + ")" : ""),
                    "Ver por qué", () -> a.irA().accept("cortes#hoy")));
        }
        if (!hoy.dobles().isEmpty()) {
            t.add(new Tarea(Grupo.URGENTE, hoy.dobles().size(), palabra(hoy.dobles().size(), "cosa se hizo dos veces en cajas distintas",
                    "cosas se hicieron dos veces en cajas distintas"), "Ver cuáles", () -> verDobles(hoy.dobles())));
        }
        if (hoy.sinCerrar() > 0) {
            t.add(new Tarea(Grupo.URGENTE, hoy.sinCerrar(), palabra(hoy.sinCerrar(), "caja sigue abierta desde otro día: falta su corte",
                    "cajas siguen abiertas desde otro día: falta su corte"), "Ver cuáles", () -> a.irA().accept("cortes#hoy")));
        }
        if (!p.ordenes().isEmpty()) {
            t.add(new Tarea(Grupo.URGENTE, p.ordenes().size(), palabra(p.ordenes().size(), "sucursal pide mercancía",
                    "pedidos de mercancía de las sucursales"), "Surtir", () -> a.irA().accept("ordenes")));
        }
        if (p.pagosTienda() > 0) {
            t.add(new Tarea(Grupo.URGENTE, p.pagosTienda(), palabra(p.pagosTienda(),
                    "tienda mandó dinero: confirma si lo recibiste", "pagos de las tiendas: confirma si los recibiste"),
                    "Confirmar", () -> a.irA().accept("credito")));
        }
        if (p.diferencias() > 0) {
            t.add(new Tarea(Grupo.URGENTE, p.diferencias(), palabra(p.diferencias(), "cosa no llegó bien en un surtido",
                    "cosas no llegaron bien en los surtidos"), "Aclarar", () -> a.irA().accept("surtidos#diferencias")));
        }
        if (p.canceladosQueLlegaron() > 0) {
            t.add(new Tarea(Grupo.URGENTE, p.canceladosQueLlegaron(), palabra(p.canceladosQueLlegaron(),
                    "surtido cancelado que la tienda sí recibió", "surtidos cancelados que la tienda sí recibió"),
                    "Ver qué hacer", () -> a.irA().accept("surtidos")));
        }
        if (p.negativos() > 0) {
            t.add(new Tarea(Grupo.URGENTE, p.negativos(), palabra(p.negativos(), "producto se vendió de más: hay que contarlo",
                    "productos se vendieron de más: hay que contarlos"), "Contar", () -> a.irA().accept("ajustes")));
        }
        if (!p.inicialDistinto().isEmpty()) {
            t.add(new Tarea(Grupo.URGENTE, p.inicialDistinto().size(), palabra(p.inicialDistinto().size(),
                    "producto se capturó con dos cantidades distintas", "productos se capturaron con dos cantidades distintas"),
                    "Ver cuáles", () -> verInicialDistinto(p.inicialDistinto())));
        }
        if (p.porCaducar() > 0) {
            t.add(new Tarea(Grupo.URGENTE, p.porCaducar(), palabra(p.porCaducar(),
                    "producto ya caducó o caduca en estos 7 días", "productos ya caducaron o caducan en estos 7 días"),
                    "Ver cuáles", () -> a.irA().accept("caducidades")));
        }
        if (p.deTemporada() > 0 && p.ve(Aviso.TEMPORADA)) {
            t.add(new Tarea(Grupo.RAPIDO, p.deTemporada(), palabra(p.deTemporada(),
                    "producto de temporada ya terminó y todavía queda", "productos de temporada ya terminaron y todavía quedan"),
                    "Decidir qué hacer", () -> a.irA().accept("sobra#temporada")));
        }
        if (hoy.cajas() > 0) {
            t.add(new Tarea(Grupo.URGENTE, hoy.cajas(), palabra(hoy.cajas(), "caja sin conexión o con errores",
                    "cajas sin conexión o con errores"), "Ver cajas", () -> a.irA().accept("cajas")));
        }
        if (!hoy.atorados().isEmpty()) {
            int cuantos = hoy.atorados().stream().mapToInt(PorEntrar.Atorado::cuantos).sum();
            t.add(new Tarea(Grupo.URGENTE, cuantos, palabra(cuantos, "cambio de otra computadora no ha podido entrar aquí",
                    "cambios de otras computadoras no han podido entrar aquí"), "Ver cuáles", () -> verAtorados(hoy.atorados())));
        }
        if (!p.sinRespaldo().isEmpty()) {
            t.add(new Tarea(Grupo.URGENTE, p.sinRespaldo().size(), palabra(p.sinRespaldo().size(),
                    "caja lleva días sin guardar su respaldo", "cajas llevan días sin guardar su respaldo"), "Ver qué hacer",
                    () -> verSinRespaldo(p.sinRespaldo())));
        }
        if (hoy.envios() > 0) {
            t.add(new Tarea(Grupo.URGENTE, hoy.envios(), palabra(hoy.envios(), "venta de un camión no se pudo registrar",
                    "ventas de los camiones no se pudieron registrar"), "Revisar", () -> a.irA().accept("rutas")));
        }
        if (p.porAcabarse() > 0 && p.ve(Aviso.POR_ACABARSE)) {
            t.add(new Tarea(Grupo.RAPIDO, p.porAcabarse(), palabra(p.porAcabarse(),
                    "producto se acaba en menos de " + DIAS_POR_ACABARSE + " días",
                    "productos se acaban en menos de " + DIAS_POR_ACABARSE + " días"), "Ver qué pedir",
                    () -> DialogoQuePedir.abrir(a)));
        }
        if (p.sinCodigo() > 0 && p.ve(Aviso.SIN_CODIGO)) {
            t.add(new Tarea(Grupo.RAPIDO, p.sinCodigo(), palabra(p.sinCodigo(),
                    "producto por pieza sin código de barras: no se puede escanear",
                    "productos por pieza sin código de barras: no se pueden escanear"), "Escanear sus códigos",
                    () -> DialogoCompletarDatos.abrir(a, DialogoCompletarDatos.Que.CODIGO, this::alMostrar)));
        }
        if (p.sinCategoria() > 0 && p.ve(Aviso.SIN_CATEGORIA)) {
            t.add(new Tarea(Grupo.RAPIDO, p.sinCategoria(), palabra(p.sinCategoria(),
                    "producto sin categoría: no sale en los botones de la caja",
                    "productos sin categoría: no salen en los botones de la caja"), "Ponerles categoría",
                    () -> DialogoCompletarDatos.abrir(a, DialogoCompletarDatos.Que.CATEGORIA, this::alMostrar)));
        }
        if (!p.dosFormas().isEmpty() && p.ve(Aviso.DOS_FORMAS)) {
            t.add(new Tarea(Grupo.RAPIDO, p.dosFormas().size(), palabra(p.dosFormas().size(),
                    "marca o categoría está escrita de dos formas",
                    "marcas o categorías están escritas de dos formas"), "Juntarlas",
                    () -> DialogoJuntarEscritos.abrir(a, p.dosFormas(), this::alMostrar)));
        }
        if (!p.pagos().isEmpty() && p.ve(Aviso.PAGOS_DEL_MES)) {
            t.add(new Tarea(Grupo.CAPTURAR, p.pagos().size(), palabra(p.pagos().size(),
                    "pago de cada mes sin registrar (renta, luz…)",
                    "pagos de cada mes sin registrar (renta, luz…)"), "Registrarlos",
                    () -> DialogoPagosFijos.abrir(a, p.pagos(), java.time.YearMonth.now(), this::alMostrar)));
        }
        if (p.sinCosto() > 0 && p.ve(Aviso.SIN_COSTO)) {
            t.add(new Tarea(Grupo.CAPTURAR, p.sinCosto(), palabra(p.sinCosto(),
                    "producto sin compra registrada: no se sabe cuánto se gana",
                    "productos sin compra registrada: no se sabe cuánto se gana"), "Registrar su compra",
                    () -> a.irA().accept("compras#nueva")));
        }
        if (!p.sinVenta().isEmpty() && p.ve(Aviso.SIN_VENTA)) {
            t.add(new Tarea(Grupo.SEGUIR, p.sinVenta().size(), palabra(p.sinVenta().size(), "producto no se vende desde hace días",
                    "productos no se venden desde hace días"), "Ver cuáles", () -> {
                        mostrar(panelSinVenta, true);
                        enfocar(panelSinVenta);
                    }));
        }
        if (t.isEmpty()) {
            Node alDia = todoAlDia();
            // Mientras falten «Primeros pasos» no está todo al día: eso es lo que hay que hacer.
            alDia.visibleProperty().bind(primeros.nodo().visibleProperty().not());
            alDia.managedProperty().bind(alDia.visibleProperty());
            tarjetas.getChildren().setAll(alDia);
            // Tampoco el título, que quedaría sobre un hueco.
            porHacer.visibleProperty().bind(primeros.nodo().visibleProperty().not());
            porHacer.managedProperty().bind(porHacer.visibleProperty());
            return;
        }
        porHacer.visibleProperty().unbind();
        porHacer.managedProperty().unbind();
        mostrar(porHacer, true);
        // Una columna por grupo, en su orden; la primera tarjeta de todas dice «Empieza aquí».
        List<Node> columnas = new ArrayList<>();
        boolean primera = true;
        for (Grupo g : Grupo.values()) {
            List<Tarea> delGrupo = t.stream().filter(x -> x.grupo() == g).toList();
            if (delGrupo.isEmpty()) {
                continue;
            }
            Label titulo = new Label(g.titulo);
            titulo.getStyleClass().add("por-hacer-grupo");
            Label ayuda = new Label(g.ayuda);
            ayuda.getStyleClass().add("por-hacer-grupo-ayuda");
            ayuda.setWrapText(true);
            Region marca = new Region();
            marca.getStyleClass().add("por-hacer-marca");
            HBox encabezadoGrupo = new HBox(8, marca, titulo);
            encabezadoGrupo.setAlignment(Pos.CENTER_LEFT);
            VBox columna = new VBox(8, encabezadoGrupo, ayuda);
            columna.getStyleClass().addAll("por-hacer-columna", "grupo-" + g.name().toLowerCase());
            for (Tarea x : delGrupo) {
                columna.getChildren().add(tarjeta(x, primera));
                primera = false;
            }
            columnas.add(columna);
        }
        Columnas reparto = new Columnas(ANCHO_COLUMNA, ANCHO_COLUMNA_MAXIMO, 16);
        reparto.getChildren().setAll(columnas);
        tarjetas.getChildren().setAll(reparto);
    }

    private void verInicialDistinto(List<com.cremerias.puntoventa.service.admin.InventarioInicialService.PorRevisar> lista) {
        verYContar("Se capturó en dos computadoras", "«Lo que ya tenía» quedó con una sola de las dos cantidades",
                lista.stream().map(x -> x.detalle()).toList(),
                "El aviso se quita solo cuando cuentes ese lugar o ajustes el producto.");
    }

    private void verDobles(List<String> lista) {
        verYContar("Se hizo dos veces", "Dos cajas trabajaron sin internet y no supieron una de la otra", lista,
                "Pregunta en la tienda qué pasó y cuenta esos productos. El aviso se quita solo a los 15 días.");
    }

    private void verAtorados(List<PorEntrar.Atorado> lista) {
        Dialogo d = new Dialogo("No ha podido entrar aquí", "Llegó de otra computadora hace más de un día. Mientras no "
                + "entre, en esta los números pueden no estar completos", "mdi2c-cloud-alert", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(560);
        VBox renglones = new VBox(10);
        lista.forEach(x -> renglones.getChildren().add(Ui.texto(com.cremerias.puntoventa.ui.componentes.DialogoCambiosSinSubir
                .que(x.tabla(), x.cuantos()) + ", desde el " + Formatos.fechaHora(x.desde()), "dialogo-texto")));
        Label nota = new Label("No se perdió: está guardado en la nube y se intenta solo cada vez. Revisa que esta "
                + "computadora tenga la última versión del sistema. Si mañana sigue, manda una foto de esta ventana a "
                + "quien te ayuda con el sistema.");
        nota.getStyleClass().add("texto-secundario");
        nota.setWrapText(true);
        d.setContenido(renglones, nota);
        Button listo = d.agregarBoton("Entendido", null, d::cerrar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(listo::fire);
        a.dialogos().mostrar(d);
    }

    private void verYContar(String titulo, String subtitulo, List<String> lista, String queHacer) {
        Dialogo d = new Dialogo(titulo, subtitulo, "mdi2c-counter", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(560);
        VBox renglones = new VBox(14);
        for (String x : lista) {
            Label detalle = new Label(x + ".");
            detalle.getStyleClass().add("dialogo-texto");
            detalle.setWrapText(true);
            renglones.getChildren().add(detalle);
        }
        Label nota = new Label(queHacer);
        nota.getStyleClass().add("texto-secundario");
        nota.setWrapText(true);
        javafx.scene.control.ScrollPane deslizar = new javafx.scene.control.ScrollPane(renglones);
        deslizar.setFitToWidth(true);
        deslizar.setMaxHeight(320);
        d.setContenido(deslizar, nota);
        d.agregarBoton("Cerrar", null, d::cerrar, "flat");
        Runnable contar = () -> {
            d.cerrar();
            a.irA().accept("ajustes");
        };
        d.agregarBoton("Ir a contar", "mdi2c-counter", contar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(contar);
        a.dialogos().mostrar(d);
    }

    private void verSinRespaldo(List<com.cremerias.puntoventa.service.admin.AvisoRespaldosService.SinRespaldo> cajas) {
        Dialogo d = new Dialogo("Cajas sin respaldo", "El respaldo es la copia que se usa si una computadora se daña",
                "mdi2c-content-save-alert-outline", Dialogo.Tono.ADVERTENCIA);
        d.setPrefWidth(560);
        VBox lista = new VBox(14);
        for (var x : cajas) {
            Label caja = new Label((x.sucursal() == null ? "" : x.sucursal() + " · ") + x.caja());
            caja.getStyleClass().add("celda-principal");
            Label detalle = new Label(x.detalle());
            detalle.getStyleClass().add("dialogo-texto");
            detalle.setWrapText(true);
            lista.getChildren().add(new VBox(2, caja, detalle));
        }
        Label nota = new Label("Se puede seguir vendiendo. El aviso se quita solo cuando esa caja vuelva a guardar su respaldo.");
        nota.getStyleClass().add("texto-secundario");
        nota.setWrapText(true);
        d.setContenido(lista, nota);
        d.agregarBoton("Entendido", null, d::cerrar, "accent");
        d.setAlConfirmar(d::cerrar);
        a.dialogos().mostrar(d);
    }

    /** Solo la palabra, en singular o plural: el número ya va grande en la tarjeta. */
    private static String palabra(int n, String singular, String plural) {
        return n == 1 ? singular : plural;
    }

    private static Node tarjeta(Tarea t, boolean primera) {
        Label numero = new Label(t.numero() > 999 ? "999+" : String.valueOf(t.numero()));
        numero.getStyleClass().add("por-hacer-numero");
        numero.setMinWidth(t.numero() < 100 ? 36 : Region.USE_PREF_SIZE); // «99…» en vez de «999+» no dice nada
        Label texto = new Label(t.texto());
        texto.getStyleClass().add("por-hacer-texto");
        texto.setWrapText(true);
        texto.setMinHeight(Region.USE_PREF_SIZE);
        Label ir = new Label(t.accion() + " →");
        ir.getStyleClass().add("por-hacer-accion");
        VBox textos = new VBox(3);
        if (primera) {
            Label empieza = new Label("Empieza aquí");
            empieza.getStyleClass().add("por-hacer-empieza");
            textos.getChildren().add(empieza);
        }
        textos.getChildren().addAll(texto, ir);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        HBox contenido = new HBox(14, numero, textos);
        contenido.setAlignment(Pos.CENTER_LEFT);
        Button b = new Columnas.Tarjeta(contenido);
        b.getStyleClass().setAll("button", "por-hacer-tarjeta");
        if (primera) {
            b.getStyleClass().add("primera");
        }
        b.setAccessibleText(t.numero() + " " + t.texto() + ". " + t.accion());
        b.setOnAction(e -> t.ir().run());
        return b;
    }

    private static void mostrar(Node n, boolean ver) {
        n.setVisible(ver);
        n.setManaged(ver);
    }

    /** Lleva la vista hasta lo que se resuelve en esta misma pantalla. */
    private static void enfocar(Node n) {
        javafx.application.Platform.runLater(() -> {
            for (Node p = n.getParent(); p != null; p = p.getParent()) {
                if (p instanceof javafx.scene.control.ScrollPane sp) {
                    double alto = sp.getContent().getBoundsInLocal().getHeight() - sp.getViewportBounds().getHeight();
                    if (alto > 0) {
                        double y = n.localToScene(0, 0).getY() - sp.getContent().localToScene(0, 0).getY();
                        sp.setVvalue(Math.min(1, Math.max(0, (y - 12) / alto)));
                    }
                    return;
                }
            }
        });
    }

    /** Cada fuente por separado: si una no responde (sin internet), las demás sí se muestran. */
    private Hoy revisarHoy() {
        int cortes = 0;
        long faltante = 0;
        try {
            for (var c : a.ctx().caja().cortesDelDia(null, java.time.LocalDate.now())) {
                if (c.diferencia() != 0) {
                    cortes++;
                    faltante += Math.min(0, c.diferencia());
                }
            }
        } catch (RuntimeException e) {
            cortes = -1;
        }
        int sinCerrar = -1;
        try {
            java.time.Instant inicioDeHoy = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant();
            sinCerrar = (int) a.ctx().caja().abiertosDeSucursal(null).stream()
                    .filter(r -> r.turno().abiertoEn().isBefore(inicioDeHoy)).count();
        } catch (RuntimeException e) {
            // Sin ese dato no se muestra.
        }
        int cajas = -1;
        int envios = -1;
        try {
            cajas = (int) a.ctx().sincronizador().estadoCajas().stream()
                    .filter(c -> c.activa() && (c.conexion() == com.cremerias.puntoventa.sync.EstadoCajas.Conexion.DESCONECTADA
                            || c.rechazados() > 0))
                    .count();
        } catch (Exception e) {
            // Sin internet o caja solo local: no se muestra.
        }
        try {
            envios = RutasDatos.enviosConError(a.ctx().sincronizador().nube()).size();
        } catch (Exception e) {
            // La nube aún no tiene rutas o no hay internet.
        }
        int choferes = -1;
        try {
            choferes = (int) RutasDatos.pedidos(a.ctx().sincronizador().nube(), 7).stream()
                    .filter(RutasDatos.Pedido::esperaPermiso).count();
        } catch (Exception e) {
            // Igual: sin nube no se sabe.
        }
        List<String> dobles = new ArrayList<>();
        try {
            dobles.addAll(a.ctx().devoluciones().regresadasDosVeces());
            dobles.addAll(a.admin().recepciones().recibidosDosVeces());
        } catch (RuntimeException e) {
            // Sin ese dato no se muestra.
        }
        List<PorEntrar.Atorado> atorados = List.of();
        try {
            atorados = PorEntrar.deMasDeUnDia(a.ctx().database(), java.time.Instant.now());
        } catch (RuntimeException e) {
            // Sin ese dato no se muestra.
        }
        return new Hoy(cortes, faltante, cajas, envios, sinCerrar, choferes, dobles, atorados);
    }

    private Node todoAlDia() {
        Label titulo = new Label("Todo al día");
        titulo.getStyleClass().add("panel-titulo");
        Label texto = new Label("No hay pedidos por surtir, cortes que no cuadren ni nadie esperando acceso.");
        texto.getStyleClass().add("panel-descripcion");
        texto.setWrapText(true);
        VBox textos = new VBox(2, titulo, texto);
        HBox.setHgrow(textos, Priority.ALWAYS);
        HBox h = new HBox(14, new FontIcon("mdi2c-check-circle-outline"), textos);
        h.getStyleClass().add("todo-al-dia");
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    /** @param rechazados a los que hoy se les dijo que no: quedan a la vista por si cambias de idea */
    private Node seccionBloqueos(List<AccesoService.Bloqueo> bloqueos, boolean rechazados) {
        VBox lista = new VBox();
        for (AccesoService.Bloqueo b : bloqueos) {
            Label nombre = new Label(b.usuario());
            nombre.getStyleClass().add("tarea-titulo");
            Label detalle = new Label(b.sucursal() + " · " + b.motivo().descripcion() + " (" + b.detalle() + ") · "
                    + Formatos.cuando(b.fecha()) + (b.caja().isEmpty() ? "" : " · " + b.caja())
                    + (b.turnoAbierto() ? " · Tiene su caja abierta, sin corte" : "")
                    + (rechazados && !b.rechazo().isBlank() ? " · Le dijiste: «" + b.rechazo() + "»" : ""));
            detalle.getStyleClass().add("tarea-detalle");
            detalle.setWrapText(true);
            VBox textos = new VBox(2, nombre, detalle);
            textos.setMinWidth(0);
            HBox.setHgrow(textos, Priority.ALWAYS);
            Button dar = Ui.boton("Dar acceso", "mdi2a-account-check-outline", "accent", "small");
            dar.setOnAction(e -> darAcceso(b));
            HBox fila = new HBox(12, textos);
            if (!rechazados) {
                Button no = Ui.boton("No dejar entrar", "mdi2a-account-cancel-outline", "small");
                no.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                no.setOnAction(e -> noDejarEntrar(b));
                fila.getChildren().add(no);
            }
            dar.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            fila.getChildren().add(dar);
            fila.getStyleClass().add("tarea");
            fila.setAlignment(Pos.CENTER_LEFT);
            lista.getChildren().add(fila);
        }
        if (rechazados) {
            VBox panel = Ui.panel("Hoy no los dejaste entrar · " + bloqueos.size(),
                    "Mañana pueden entrar a su hora. Si cambias de idea, pulsa «Dar acceso».", null, lista);
            quitarRelleno(panel);
            return panel;
        }
        VBox panel = Ui.panel("Accesos bloqueados por horario · " + bloqueos.size(),
                "El sistema no los dejó entrar porque intentaron fuera de su horario. Si está bien que trabajen, "
                        + "pulsa «Dar acceso»: podrán entrar una vez. Si no, pulsa "
                        + "«No dejar entrar». Solo tú decides.", null, lista);
        quitarRelleno(panel);
        return panel;
    }

    /** Las listas van de borde a borde del panel. */
    private static void quitarRelleno(VBox panel) {
        if (panel.getChildren().size() > 1 && panel.getChildren().get(1) instanceof VBox cuerpo) {
            cuerpo.setStyle("-fx-padding: 0 0 4 0;");
        }
    }

    private void noDejarEntrar(AccesoService.Bloqueo b) {
        Dialogo d = new Dialogo("No dejar entrar a " + b.usuario(),
                "Hoy no podrá entrar. Mañana entra a su hora, sin pedirte permiso.",
                "mdi2a-account-cancel-outline", Dialogo.Tono.ACENTO);
        TextField porque = new TextField();
        porque.setId("rechazo-motivo");
        porque.setPromptText("Ej. Hoy ya hay quien cubra el turno");
        d.setContenido(com.cremerias.puntoventa.ui.componentes.Formulario.opcional("¿Por qué?", porque)
                .ayuda("Lo va a leer cuando intente entrar."));
        d.agregarBoton("Regresar", null, d::cerrar, "flat");
        Runnable guardar = () -> a.guardar(d, "Listo: " + b.usuario() + " no entra hoy",
                () -> a.ctx().auth().accesos().rechazar(b.id(), porque.getText(), a.usuario()), () -> {
                    a.ctx().sincronizador().revisarAhora();
                    alMostrar();
                });
        d.agregarBoton("No dejar entrar", null, guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(porque);
        a.dialogos().mostrar(d);
    }

    private void darAcceso(AccesoService.Bloqueo b) {
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Dar acceso a " + b.usuario() + "?",
                b.motivo().descripcion() + " (" + b.detalle() + ").\n\nPodrá entrar una sola vez: que vuelva a "
                        + "escribir su usuario y contraseña. Si mañana vuelve a llegar fuera de horario, se "
                        + "bloquea de nuevo.",
                "Dar acceso", false,
                () -> a.enFondo("Listo: " + b.usuario() + " ya puede entrar (que vuelva a intentarlo)",
                        () -> a.ctx().auth().accesos().autorizar(b.id(), a.usuario()), () -> {
                            a.ctx().sincronizador().revisarAhora();
                            alMostrar();
                        }));
    }

    /** El plazo de «productos sin venta» de cada sucursal, en una ventanita (antes ocupaba el inicio). */
    private void elegirAvisos() {
        if (ultimos == null) {
            return;
        }
        Dialogo d = new Dialogo("Elegir avisos", "Apaga los que no quieras ver en «Por hacer».", "mdi2b-bell-cog-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(500);
        java.util.Map<Aviso, ToggleSwitch> llaves = new java.util.EnumMap<>(Aviso.class);
        VBox lista = new VBox(12);
        for (Aviso x : Aviso.values()) {
            ToggleSwitch llave = new ToggleSwitch(x.toString());
            llave.setLabelPosition(javafx.geometry.HorizontalDirection.RIGHT);
            llave.setSelected(ultimos.ve(x));
            llaves.put(x, llave);
            lista.getChildren().add(llave);
        }
        Label ayuda = Ui.texto("Lo urgente siempre avisa: quien no pudo entrar, cortes, pedidos, pagos de las tiendas, surtidos que no llegaron "
                + "bien, choferes y lo que va a caducar. Vale para todas tus computadoras.", "campo-ayuda");
        ayuda.setWrapText(true);
        d.setContenido(lista, ayuda);
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        Button guardar = d.agregarBoton("Guardar", "mdi2c-check", () -> {
            java.util.Set<Aviso> apagados = java.util.EnumSet.noneOf(Aviso.class);
            llaves.forEach((x, llave) -> {
                if (!llave.isSelected()) {
                    apagados.add(x);
                }
            });
            d.enviar(() -> {
                a.admin().alertas().guardarApagados(apagados, a.usuario());
                return null;
            }, r -> {
                d.cerrar();
                a.avisos().exito(apagados.isEmpty() ? "Todos los avisos están encendidos"
                        : Texto.plural(apagados.size(), "aviso apagado", "avisos apagados"));
                a.refrescarContadores().run();
                alMostrar();
            });
        }, "accent");
        d.setAlConfirmar(guardar::fire);
        d.setAlCancelar(d::cerrar);
        d.vigilarCambios(llaves.values().toArray(Node[]::new));
        a.dialogos().mostrar(d);
    }

    private void cambiarPlazo() {
        List<Sucursal> sucursales = ultimos == null ? List.of() : ultimos.sucursales();
        if (sucursales.isEmpty()) {
            a.avisos().info("Primero da de alta una sucursal.");
            return;
        }
        Dialogo d = new Dialogo("Cuándo avisar de productos sin venta",
                "Si un producto con existencia no se vende en estos días, sale en «Por hacer».",
                "mdi2c-cog-outline", Dialogo.Tono.ACENTO);
        ComboBox<Sucursal> sucursal = new ComboBox<>(FXCollections.observableArrayList(sucursales));
        sucursal.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setMaxWidth(Double.MAX_VALUE);
        TextField dias = new TextField();
        Campos.soloNumeros(dias, 0);
        dias.setPrefColumnCount(4);
        dias.setAlignment(Pos.CENTER_RIGHT);
        dias.setAccessibleText("Días sin venta");
        sucursal.valueProperty().addListener((o, x, s) -> {
            if (s != null) {
                Cargador.ejecutar(() -> a.admin().alertas().diasSinVenta(s.id()), v -> dias.setText(String.valueOf(v)),
                        e -> d.mostrarError("No se pudo leer el plazo: " + AdminContexto.mensaje(e)));
            }
        });
        sucursal.setValue(sucursales.getFirst());
        Label ayuda = Ui.texto("Los productos con aviso propio (se pone en el producto) usan su plazo.", "campo-ayuda");
        ayuda.setWrapText(true);
        d.setContenido(Ui.campo("Sucursal", sucursal), Ui.campo("Días sin venderse", dias), ayuda);
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        Button guardar = d.agregarBoton("Guardar", "mdi2c-check", () -> {
            Sucursal s = sucursal.getValue();
            int valor = dias.getText().isBlank() ? 0 : Integer.parseInt(dias.getText());
            d.enviar(() -> {
                a.admin().alertas().guardarDiasSinVenta(s, valor, a.usuario());
                return null;
            }, r -> {
                d.cerrar();
                a.avisos().exito("Listo: en " + s.nombre() + " se avisará a los " + Texto.plural(valor, "día", "días"));
                alMostrar();
            });
        }, "accent");
        d.setAlConfirmar(guardar::fire);
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(dias);
        a.dialogos().mostrar(d);
    }
}
