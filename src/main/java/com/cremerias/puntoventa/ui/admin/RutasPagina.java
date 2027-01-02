package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.App;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.sync.Nube;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Chequeo;
import com.cremerias.puntoventa.ui.admin.RutasDatos.DetalleChequeo;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Envio;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Jornada;
import com.cremerias.puntoventa.ui.admin.RutasDatos.MermaRuta;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Pedido;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Punto;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Respuesta;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Ruta;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Telefono;
import com.cremerias.puntoventa.ui.admin.RutasDatos.VentaRuta;
import com.cremerias.puntoventa.ui.admin.RutasDatos.Vehiculo;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.DialogoTexto;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Los camiones de venta en ruta, igual que en el panel web: jornadas del día (ventas, chequeo,
 * liquidación), pedidos a sucursales, rutas con sus teléfonos, vehículos y la plantilla del chequeo.
 */
public class RutasPagina extends Pagina {

    enum Vista {
        JORNADAS, PEDIDOS, RUTAS, VEHICULOS, GASOLINA, CHEQUEO
    }

    private Segmentado<Vista> vista;
    private final StackPane contenido = new StackPane();
    private PrimerosPasosRutas primeros;
    private final Jornadas jornadas = new Jornadas();
    private final Pedidos pedidos = new Pedidos();
    private final Rutas rutas = new Rutas();
    private final Vehiculos vehiculos = new Vehiculos();
    private GasolinaVista gasolina;
    private final Plantilla plantilla = new Plantilla();
    /** Lo último que respondió la nube (para combos de los formularios). */
    private List<Ruta> listaRutas = List.of();
    private List<Vehiculo> listaVehiculos = List.of();

    public RutasPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Rutas";
    }

    @Override
    public TextField busqueda() {
        return switch (vista.getValor()) {
            case JORNADAS -> jornadas.barra.campoBusqueda();
            case PEDIDOS -> pedidos.barra.campoBusqueda();
            case RUTAS -> rutas.barra.campoBusqueda();
            case VEHICULOS -> vehiculos.barra.campoBusqueda();
            case GASOLINA -> gasolina.barra().campoBusqueda();
            case CHEQUEO -> null;
        };
    }

    @Override
    protected Node construir() {
        Button actualizar = Ui.secundario("Actualizar", "mdi2r-refresh");
        actualizar.setOnAction(e -> cargar());
        VBox pagina = Ui.pagina("Rutas",
                "Los camiones que venden en la calle: qué vendió cada uno, su chequeo, sus pedidos y sus teléfonos.",
                actualizar);
        gasolina = new GasolinaVista(a, () -> RutasDatos.vehiculos(nube()).stream().filter(Vehiculo::activo)
                .map(v -> new GasolinaVista.Camion(v.id(), v.nombre(), v.km())).toList());
        vista = new Segmentado<>();
        vista.opcion(Vista.JORNADAS, "Jornadas", "mdi2r-receipt-text-outline")
                .opcion(Vista.PEDIDOS, "Entregas", "mdi2s-storefront-outline")
                .opcion(Vista.RUTAS, "Rutas", "mdi2m-map-marker-path")
                .opcion(Vista.VEHICULOS, "Vehículos", "mdi2t-truck-outline")
                .opcion(Vista.GASOLINA, "Gasolina", "mdi2g-gas-station-outline")
                .opcion(Vista.CHEQUEO, "Chequeo", "mdi2c-clipboard-check-outline");
        vista.getStyleClass().add("rutas-vistas");
        vista.setValor(Vista.JORNADAS);
        vista.valorProperty().addListener((o, x, y) -> {
            if (y != null) {
                mostrarVista(y);
            }
        });
        VBox.setVgrow(contenido, Priority.ALWAYS);
        primeros = new PrimerosPasosRutas(a, v -> vista.setValor(v), this::cargar);
        pagina.getChildren().addAll(primeros.nodo(), vista, contenido);
        poner(Vista.JORNADAS); // se consulta en alMostrar: aquí también, se pedía todo dos veces
        Node raiz = Ui.ajustable(pagina, contenido, 420);
        // Lo de arriba (buscador, resumen, avisos) nunca se aprieta: si no cabe, la página se desplaza.
        contenido.setMinHeight(Region.USE_COMPUTED_SIZE);
        refrescarSolo(raiz, this::cargar);
        return raiz;
    }

    private void mostrarVista(Vista v) {
        poner(v);
        cargarVista(v);
    }

    private void poner(Vista v) {
        Node nodo = switch (v) {
            case JORNADAS -> jornadas.nodo();
            case PEDIDOS -> pedidos.nodo();
            case RUTAS -> rutas.nodo();
            case VEHICULOS -> vehiculos.nodo();
            case GASOLINA -> gasolina.nodo();
            case CHEQUEO -> plantilla.nodo();
        };
        if (nodo instanceof VBox caja) {
            for (Node h : caja.getChildren()) {
                if (h instanceof Region r) {
                    boolean crece = VBox.getVgrow(r) == Priority.ALWAYS;
                    r.setMinHeight(crece ? 320 : Region.USE_PREF_SIZE);
                }
            }
        }
        contenido.getChildren().setAll(nodo);
    }

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        if (vista != null) {
            cargarVista(vista.getValor());
        }
        if (primeros != null) {
            try {
                primeros.revisar(nube());
            } catch (IllegalStateException sinNube) {
                // Solo local: la vista ya muestra el aviso.
            }
        }
    }

    @Override
    public void abrir(String seccion) {
        if ("entregas".equals(seccion)) {
            vista.setValor(Vista.PEDIDOS);
        }
    }

    private void cargarVista(Vista v) {
        switch (v) {
            case JORNADAS -> jornadas.cargar();
            case PEDIDOS -> pedidos.cargar();
            case RUTAS -> rutas.cargar();
            case VEHICULOS -> vehiculos.cargar();
            case GASOLINA -> gasolina.cargar();
            case CHEQUEO -> plantilla.cargar();
        }
    }

    /**
     * Mientras la página está a la vista (y sin ninguna ventana abierta encima) vuelve a consultar la
     * nube cada 20 segundos: lo que suben los teléfonos aparece sin pulsar «Actualizar».
     */
    public static void refrescarSolo(Node raiz, Runnable cargar) {
        javafx.animation.Timeline t = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                javafx.util.Duration.seconds(20), e -> {
                    if (raiz.getScene() != null && raiz.isVisible() && !hayVentana(raiz)) {
                        cargar.run();
                    }
                }));
        t.setCycleCount(javafx.animation.Animation.INDEFINITE);
        raiz.sceneProperty().addListener((o, x, y) -> {
            if (y == null) {
                t.stop();
            } else {
                t.play();
            }
        });
    }

    private static boolean hayVentana(Node raiz) {
        return raiz.getScene().getRoot().lookupAll(".dialogo").stream().anyMatch(Node::isVisible);
    }

    /** Sin conexión con la nube no hay nada que ver en ninguna pestaña: solo queda el aviso con su botón. */
    private void fallo(TablaDatos<?> tabla, String titulo, Throwable e, Runnable reintentar) {
        Node conectar = ConexionNube.porConectar(a, e);
        if (conectar != null && vista.getValor() == Vista.GASOLINA) {
            return; // La gasolina se anota sin conexión: el aviso de otra vista que tardó no la tapa.
        }
        if (conectar != null) {
            contenido.getChildren().setAll(conectar);
            return;
        }
        tabla.error(titulo, ConexionNube.explicar(e), reintentar);
    }

    /** La conexión de la caja con la nube (para leer). */
    private Nube nube() {
        return a.ctx().sincronizador().nube();
    }

    private static String hace(Instant cuando) {
        if (cuando == null) {
            return "Nunca";
        }
        Duration d = Duration.between(cuando, Instant.now());
        if (d.isNegative() || d.toMinutes() < 1) {
            return "Ahora";
        }
        if (d.toHours() < 1) {
            return "Hace " + d.toMinutes() + " min";
        }
        if (d.toDays() < 1) {
            return "Hace " + d.toHours() + " h";
        }
        return "Hace " + Texto.plural(d.toDays(), "día", "días");
    }

    private static String fechaHora(Instant i) {
        return i == null ? "—" : Formatos.fechaHora(i);
    }

    private static String dinero(Long c) {
        return c == null ? "—" : Dinero.formatear(c);
    }

    // =================================================================== Jornadas

    /** Periodo de las jornadas. */
    private enum Periodo {
        HOY("Hoy", 0), SIETE("Últimos 7 días", 6), TREINTA("Últimos 30 días", 29);

        final String texto;
        final int diasAtras;

        Periodo(String texto, int diasAtras) {
            this.texto = texto;
            this.diasAtras = diasAtras;
        }
    }

    private static final Ruta TODAS_LAS_RUTAS = new Ruta(null, "Todas las rutas", null, true, null, null, List.of());

    /** Un folio de venta trae números y no espacios («RNORTE-000123»); «ruta 3» o un nombre, no. */
    static boolean pareceFolio(String t) {
        return t.length() >= 4 && t.chars().anyMatch(Character::isDigit) && t.chars().noneMatch(Character::isWhitespace);
    }

    private final class Jornadas {
        final Cargador carga = new Cargador();
        final Cargador cargaEnvios = new Cargador();
        BarraHerramientas barra;
        TablaDatos<Jornada> tabla;
        ComboBox<Periodo> periodo;
        ComboBox<Ruta> ruta;
        ResumenMetricas resumen;
        boolean buscandoFolio;
        /** Se está rehaciendo la lista de rutas: no es que la persona eligiera otra. */
        boolean poniendoRutas;
        ResumenMetricas.Metrica enRuta;
        ResumenMetricas.Metrica vendido;
        ResumenMetricas.Metrica chequeos;
        ResumenMetricas.Metrica aCargo;
        TablaDatos<Envio> envios;
        VBox panelEnvios;
        Label tituloEnvios;
        Button verEnvios;
        Button reintentarTodos;
        /** Si son muchos empiezan cerrados: la lista de jornadas es lo principal y no debe quedar fuera de la vista. */
        boolean enviosAcomodados;
        VBox nodo;

        Node nodo() {
            if (nodo != null) {
                return nodo;
            }
            resumen = new ResumenMetricas();
            enRuta = resumen.agregar("En ruta ahora").principal();
            vendido = resumen.agregar("Vendido");
            chequeos = resumen.agregar("Chequeos");
            aCargo = resumen.agregar("A cargo de choferes");
            aCargo.setContexto("Efectivo que el chofer no entregó al cerrar");

            // Envíos con error (lo que subió un teléfono y no se pudo registrar).
            envios = new TablaDatos<>(Diseno.Densidad.COMPACTA);
            envios.setClave(Envio::id);
            envios.dosLineas("Qué pasó", e -> RutasDatos.explicarEnvio(e.error())[0],
                    e -> "Qué hacer: " + RutasDatos.explicarEnvio(e.error())[1]).flexible(320);
            envios.dosLineas("Envío", e -> RutasDatos.tipoEnvio(e.tipo()) + (e.ruta() == null ? "" : " · " + e.ruta()),
                    e -> fechaHora(e.creado()) + " · " + Texto.plural(e.intentos(), "intento", "intentos")).ancho(210);
            envios.acciones(Accion.boton("mdi2r-refresh", "Reintentar", this::reintentar));
            VBox.setVgrow(envios.tabla(), Priority.NEVER);
            envios.tabla().managedProperty().bind(envios.tabla().visibleProperty());
            verEnvios = Ui.boton("Ver cuáles", null, "flat");
            verEnvios.setOnAction(e -> mostrarEnvios(!envios.tabla().isVisible()));
            verEnvios.managedProperty().bind(verEnvios.visibleProperty());
            reintentarTodos = Ui.secundario("Reintentar todos", "mdi2r-refresh");
            reintentarTodos.setOnAction(e -> reintentarTodos());
            reintentarTodos.managedProperty().bind(reintentarTodos.visibleProperty());
            HBox queHacer = new HBox(8, verEnvios, reintentarTodos);
            queHacer.setAlignment(Pos.CENTER_RIGHT);
            panelEnvios = Ui.panel("Envíos de los camiones con error",
                    "Lo que subió un teléfono y la nube no pudo registrar. Está guardado: corrige lo que dice y pulsa Reintentar.",
                    queHacer, envios.tabla());
            tituloEnvios = (Label) panelEnvios.lookup(".panel-titulo");
            panelEnvios.getStyleClass().add("panel-aviso");
            panelEnvios.setVisible(false);
            panelEnvios.setManaged(false);

            barra = new BarraHerramientas();
            // El mismo buscador encuentra una venta por su folio (el del ticket o el código del teléfono): el lector
            // termina con Enter.
            var buscador = barra.buscador("Buscar ruta, chofer o folio de venta");
            buscador.setOnAction(e -> {
                String q = buscador.getText().strip();
                if (!buscandoFolio && pareceFolio(q)) {
                    buscarFolio(q);
                }
            });
            periodo = barra.filtro("Periodo", new ComboBox<>(FXCollections.observableArrayList(Periodo.values())),
                    Periodo.HOY, p -> p.texto);
            periodo.setValue(Periodo.HOY);
            ruta = barra.filtro("Ruta", new ComboBox<>(FXCollections.observableArrayList(TODAS_LAS_RUTAS)),
                    TODAS_LAS_RUTAS, Ruta::nombre);
            ruta.setValue(TODAS_LAS_RUTAS);
            periodo.valueProperty().addListener((o, x, y) -> cargar());
            ruta.valueProperty().addListener((o, x, y) -> {
                if (!poniendoRutas) {
                    cargar();
                }
            });
            barra.setAlCambiar(this::filtrar);

            tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
            tabla.setClave(Jornada::id);
            tabla.dosLineas("Ruta", Jornada::ruta, j -> j.vehiculo() == null ? "Sin camión" : j.vehiculo()).flexible(130);
            tabla.dosLineas("Chofer", j -> j.chofer() == null ? "—" : j.chofer(), j -> "Salió " + fechaHora(j.salida()))
                    .flexible(205);
            tabla.etiqueta("Estado", j -> j.enRuta() ? "En ruta" : "Cerrada", v -> v,
                    v -> "En ruta".equals(v) ? Etiqueta.Tono.AVISO : Etiqueta.Tono.NEUTRO).ancho(110);
            tabla.dinero("Vendido", Jornada::vendido).ancho(110);
            tabla.numero("Ventas", Jornada::ventas, n -> String.valueOf(n)).ancho(80).minimo(70);
            tabla.etiqueta("Chequeo", Jornada::chequeo, v -> v, v -> v.startsWith("Bien") ? Etiqueta.Tono.EXITO
                    : v.startsWith("Falla") ? Etiqueta.Tono.PELIGRO
                    : v.startsWith("Sin") ? Etiqueta.Tono.NEUTRO : Etiqueta.Tono.AVISO).ancho(150);
            tabla.formato("A cargo", j -> j.aCargo() == null ? -1L : j.aCargo(),
                    (j, v) -> j.aCargo() == null ? "—" : j.aCargo() == 0 ? "Nada" : Dinero.formatear(j.aCargo()))
                    .ancho(110).minimo(90).ayuda("Al cerrar, el efectivo que el chofer debía entregar y no entregó.");
            tabla.formato("Ubicación", j -> j.ultimaUbicacion() == null ? Instant.EPOCH : j.ultimaUbicacion(),
                    (j, v) -> j.ultimaUbicacion() == null ? "Sin señal" : hace(j.ultimaUbicacion())).ancho(110).minimo(106);
            tabla.acciones(
                    Accion.<Jornada>boton("mdi2m-map-marker-outline", "Ver en el mapa", j -> abrirMapa(j))
                            .si(j -> j.lat() != null && j.lng() != null),
                    Accion.<Jornada>boton("mdi2e-eye-outline", "Ver ventas, chequeo y dinero entregado", j -> detalle(j, null)));
            tabla.setAlActivar(j -> detalle(j, null));
            tabla.setVacio(new EstadoVacio("mdi2t-truck-outline", "Sin jornadas en este periodo.",
                    "Cada camión aparece aquí en cuanto el chofer inicia su día en la app. Prueba con otro periodo."));
            tabla.setSinResultados(EstadoVacio.sinResultados("Ninguna jornada coincide.", barra::limpiar)
                    .accion("Buscar una venta con ese folio", "mdi2m-magnify", () -> buscarFolio(buscador.getText().strip())));

            VBox panel = Ui.panelTabla(barra, tabla);
            VBox.setVgrow(panel, Priority.ALWAYS);
            nodo = new VBox(Diseno.ESPACIO_M, resumen, panelEnvios, panel);
            return nodo;
        }

        private static List<String> nombres(List<Ruta> rutas) {
            return rutas.stream().map(x -> x.sucursalId() + "|" + x.nombre()).toList();
        }

        private void buscarFolio(String folio) {
            if (folio.isEmpty() || buscandoFolio) {
                return;
            }
            buscandoFolio = true;
            Cargador.ejecutar(() -> RutasDatos.buscarFolio(nube(), folio), lista -> {
                buscandoFolio = false;
                if (!lista.isEmpty()) {
                    barra.campoBusqueda().clear();
                }
                mostrarHallazgos(folio, lista);
            }, e -> {
                buscandoFolio = false;
                a.avisos().error(ConexionNube.explicar(e));
            });
        }

        void cargar() {
            nodo();
            if (tabla.total() == 0) {
                tabla.cargando("Consultando las jornadas en la nube…");
            }
            Periodo p = periodo.getValue() == null ? Periodo.HOY : periodo.getValue();
            ZoneId zona = ZoneId.systemDefault();
            Instant desde = LocalDate.now(zona).minusDays(p.diasAtras).atStartOfDay(zona).toInstant();
            Instant hasta = LocalDate.now(zona).plusDays(1).atStartOfDay(zona).toInstant();
            String sucursal = ruta.getValue() == null ? null : ruta.getValue().sucursalId();
            carga.cargar(() -> new Object[]{RutasDatos.jornadas(nube(), desde, hasta, sucursal), RutasDatos.rutas(nube())},
                    r -> {
                        @SuppressWarnings("unchecked") List<Jornada> lista = (List<Jornada>) r[0];
                        @SuppressWarnings("unchecked") List<Ruta> rs = (List<Ruta>) r[1];
                        listaRutas = rs;
                        Ruta elegida = ruta.getValue();
                        List<Ruta> opciones = new ArrayList<>();
                        opciones.add(TODAS_LAS_RUTAS);
                        opciones.addAll(rs);
                        // Solo si cambiaron las rutas: sus teléfonos avisan a cada rato, y rehacer la lista por eso volvía a
                        // consultar todo; con muchos camiones no paraba nunca.
                        if (!nombres(ruta.getItems()).equals(nombres(opciones))) {
                            poniendoRutas = true;
                            try {
                                ruta.getItems().setAll(opciones);
                                ruta.setValue(rs.stream().filter(x -> elegida != null && x.sucursalId() != null
                                        && x.sucursalId().equals(elegida.sucursalId())).findFirst().orElse(TODAS_LAS_RUTAS));
                            } finally {
                                poniendoRutas = false;
                            }
                            // La que estaba elegida ya no existe: lo que se ve era solo de esa.
                            if (elegida != null && elegida.sucursalId() != null && ruta.getValue() == TODAS_LAS_RUTAS) {
                                cargar();
                            }
                        }
                        tabla.setDatos(lista);
                        // Sin rutas todavía, puros ceros no dicen nada: arriba está lo que sigue para empezar.
                        boolean empezando = lista.isEmpty() && rs.isEmpty();
                        resumen.setVisible(!empezando);
                        resumen.setManaged(!empezando);
                        if (empezando) {
                            tabla.setVacio(new EstadoVacio("mdi2m-map-marker-path", "Todavía no hay rutas.",
                                    "Aquí sale cada camión en cuanto el chofer empieza su día."));
                        }
                        resumir(lista);
                        filtrar();
                    },
                    e -> fallo(tabla, "No se pudieron consultar las jornadas.", e, this::cargar));
            cargaEnvios.cargar(() -> RutasDatos.enviosConError(nube()), lista -> {
                envios.setDatos(lista);
                // Solo lo que hay (hasta 3 renglones a la vista): la lista de jornadas es lo principal.
                double alto = 46 + Math.min(Math.max(lista.size(), 1), 3) * envios.tabla().getFixedCellSize();
                envios.tabla().setMinHeight(alto);
                envios.tabla().setPrefHeight(alto);
                envios.tabla().setMaxHeight(alto);
                boolean hay = !lista.isEmpty();
                boolean muchos = lista.size() > 3;
                tituloEnvios.setText(lista.size() >= RutasDatos.MAX_ENVIOS
                        ? "Hay " + RutasDatos.MAX_ENVIOS + " o más envíos de los camiones con error"
                        : Texto.plural(lista.size(), "envío de los camiones con error", "envíos de los camiones con error"));
                verEnvios.setVisible(muchos);
                reintentarTodos.setVisible(lista.size() > 1);
                if (!muchos || !enviosAcomodados) {
                    mostrarEnvios(!muchos);
                }
                enviosAcomodados = muchos;
                panelEnvios.setVisible(hay);
                panelEnvios.setManaged(hay);
            }, e -> {
                panelEnvios.setVisible(false);
                panelEnvios.setManaged(false);
            });
        }

        /** Lo mismo que el mapa y el panel: 15 minutos sin ubicación. Una jornada de más de 18 h ya es olvido de cerrarla. */
        private static boolean sinSenal(Jornada j, Instant ahora) {
            return j.enRuta() && Duration.between(j.salida(), ahora).toHours() < 18
                    && (j.ultimaUbicacion() == null || Duration.between(j.ultimaUbicacion(), ahora).toMinutes() > 15);
        }

        private void resumir(List<Jornada> lista) {
            long ahora = lista.stream().filter(Jornada::enRuta).count();
            long sinSenal = lista.stream().filter(j -> sinSenal(j, Instant.now())).count();
            enRuta.setValor(ahora)
                    .setContexto(ahora == 0 ? "Ningún camión en la calle" : sinSenal > 0
                            ? sinSenal + " sin señal" : "Todos con ubicación")
                    .setTono(sinSenal > 0 ? Etiqueta.Tono.AVISO : null);
            long total = lista.stream().mapToLong(Jornada::vendido).sum();
            int ventas = lista.stream().mapToInt(Jornada::ventas).sum();
            long merma = lista.stream().mapToLong(Jornada::merma).sum();
            vendido.setValor(Dinero.formatear(total))
                    .setContexto(Texto.plural(ventas, "venta", "ventas") + (merma > 0 ? " · merma " + Dinero.formatear(merma) : ""));
            long criticos = lista.stream().filter(j -> "FALLA_CRITICA".equals(j.chequeoResultado())).count();
            long fallas = lista.stream().filter(j -> "CON_FALLAS".equals(j.chequeoResultado())).count();
            long sin = lista.stream().filter(j -> j.chequeoResultado() == null).count();
            chequeos.setValor(Texto.numero(lista.size() - criticos - fallas - sin) + " bien")
                    .setContexto(criticos + fallas + sin == 0 ? (lista.isEmpty() ? "—" : "Todos bien")
                            : String.join(", ", new ArrayList<>(List.of(
                                    criticos > 0 ? criticos + " grave" : "",
                                    fallas > 0 ? fallas + " con fallas" : "",
                                    sin > 0 ? sin + " sin revisar" : "")).stream().filter(s -> !s.isEmpty()).toList()))
                    .setTono(criticos > 0 ? Etiqueta.Tono.PELIGRO : fallas + sin > 0 ? Etiqueta.Tono.AVISO : null);
            long cargo = lista.stream().mapToLong(j -> j.aCargo() == null ? 0 : j.aCargo()).sum();
            long conCargo = lista.stream().filter(j -> j.aCargo() != null && j.aCargo() > 0).count();
            aCargo.setValor(Dinero.formatear(cargo))
                    .setContexto(conCargo == 0 ? "Todo entregado" : Texto.plural(conCargo, "jornada", "jornadas"))
                    .setTono(cargo > 0 ? Etiqueta.Tono.PELIGRO : null);
        }

        private void filtrar() {
            String t = barra.busqueda();
            tabla.setFiltro(j -> Texto.contiene(t, j.ruta(), j.vehiculo(), j.chofer()));
            barra.exportar(tabla, "Jornadas de ruta");
            barra.setResultados(tabla.cuantos("jornada", "jornadas"));
        }

        private void mostrarEnvios(boolean si) {
            envios.tabla().setVisible(si);
            verEnvios.setText(si ? "Ocultar" : "Ver cuáles");
        }

        /** Después de corregir la causa (un producto que faltaba, un chofer dado de baja) casi siempre se arreglan juntos. */
        private void reintentarTodos() {
            List<Envio> lista = List.copyOf(envios.datos());
            ConexionNube.guardar(a, null, s -> {
                Platform.runLater(() -> reintentando(true));
                try {
                    int listos = 0;
                    // Primero los más viejos: una cancelación no pasa si su venta todavía no está.
                    for (Envio x : lista.reversed()) {
                        if ("PROCESADO".equals(RutasDatos.reprocesar(s, x.id())[0])) {
                            listos++;
                        }
                    }
                    return listos;
                } finally {
                    // También si se fue el internet a la mitad: los que sí pasaron ya no deben salir en la lista.
                    Platform.runLater(() -> {
                        reintentando(false);
                        cargar();
                    });
                }
            }, listos -> {
                int faltan = lista.size() - listos;
                if (faltan == 0) {
                    a.avisos().exito(Texto.plural(listos, "envío quedó registrado.", "envíos quedaron registrados."));
                } else {
                    a.avisos().advertencia((listos == 0 ? "Ninguno se pudo registrar todavía. " : Texto.plural(listos,
                            "quedó registrado", "quedaron registrados") + " y " + Texto.plural(faltan, "sigue", "siguen")
                            + " con error. ") + "Mira qué dice cada uno y corrígelo.");
                    mostrarEnvios(true); // son los que hay que leer
                }
            });
        }

        private void reintentando(boolean si) {
            reintentarTodos.setDisable(si);
            reintentarTodos.setText(si ? "Reintentando…" : "Reintentar todos");
        }

        private void reintentar(Envio envio) {
            ConexionNube.guardar(a, null, s -> RutasDatos.reprocesar(s, envio.id()), r -> {
                if ("PROCESADO".equals(r[0])) {
                    a.avisos().exito("Listo: el envío ya quedó registrado.");
                } else {
                    a.avisos().error("Sigue sin poder registrarse: " + RutasDatos.explicarEnvio(r[1])[0]);
                }
                cargar();
            });
        }

        private void mostrarHallazgos(String folio, List<VentaRuta> lista) {
            if (lista.isEmpty()) {
                a.avisos().info("No hay ninguna venta de ruta con el folio «" + folio + "».");
                return;
            }
            if (lista.size() == 1) {
                abrirJornadaDe(lista.get(0));
                return;
            }
            Dialogo d = new Dialogo("Ventas con ese folio", folio, "mdi2m-magnify", Dialogo.Tono.INFO);
            VBox filas = new VBox(6);
            for (VentaRuta v : lista) {
                Button b = Ui.boton(v.folio() + " · " + Dinero.formatear(v.total()) + (v.cancelada() ? " · Cancelada" : "")
                        + " · " + fechaHora(v.fecha()), "mdi2r-receipt-text-outline", "flat");
                b.setMaxWidth(Double.MAX_VALUE);
                b.setOnAction(e -> {
                    d.cerrar();
                    abrirJornadaDe(v);
                });
                filas.getChildren().add(b);
            }
            d.setContenido(filas);
            d.agregarBoton("Cerrar", null, d::cerrar, "flat");
            d.setAlCancelar(d::cerrar);
            a.dialogos().mostrar(d);
        }

        /** {@code v.id()} trae la jornada de la venta (ver {@link RutasDatos#buscarFolio}). */
        private void abrirJornadaDe(VentaRuta v) {
            Cargador.ejecutar(() -> RutasDatos.jornada(nube(), v.id()), j -> {
                if (j == null) {
                    a.avisos().error("No se encontró la jornada de esa venta.");
                } else {
                    detalle(j, v.folio());
                }
            }, e -> a.avisos().error(ConexionNube.explicar(e)));
        }
    }

    private void abrirMapa(Jornada j) {
        App.abrirEnlace(String.format(Locale.ROOT, "https://www.google.com/maps/search/?api=1&query=%.6f,%.6f", j.lat(), j.lng()));
    }

    /** Ventas, merma, chequeo y liquidación de una jornada. {@code resaltar}: folio buscado. */
    private void detalle(Jornada j, String resaltar) {
        Dialogo d = new Dialogo(j.ruta() + (j.vehiculo() == null ? "" : " · " + j.vehiculo()),
                (j.chofer() == null ? "Sin chofer" : j.chofer()) + " · salió " + fechaHora(j.salida())
                        + (j.enRuta() ? " · en ruta" : " · cerró " + fechaHora(j.cierre())),
                "mdi2t-truck-outline", Dialogo.Tono.INFO);
        d.setPrefWidth(860);

        // Liquidación
        HBox liquidacion = new HBox(Diseno.ESPACIO_M,
                dato("Fondo", Dinero.formatear(j.fondo())),
                dato("Vendido", Dinero.formatear(j.vendido()) + " · " + Texto.plural(j.ventas(), "venta", "ventas")),
                dato("Efectivo esperado", dinero(j.efectivoEsperado())),
                dato("Entregó", dinero(j.contado())),
                dato(j.diferencia() == null || j.diferencia() == 0 ? "Diferencia" : j.diferencia() < 0 ? "Faltó" : "Sobró",
                        j.diferencia() == null ? "—" : j.diferencia() == 0 ? "Cuadró" : Dinero.formatear(Math.abs(j.diferencia()))),
                dato("Kilómetros", j.kmSalida() == null ? "—"
                        : j.kmSalida() + (j.kmCierre() == null ? " → …" : " → " + j.kmCierre()
                        + (j.kmCierre() < j.kmSalida() ? " (revisa los km)"
                        : " (" + (j.kmCierre() - j.kmSalida()) + " km)"))));
        liquidacion.getStyleClass().add("rutas-liquidacion");

        // Ventas
        TablaDatos<VentaRuta> ventas = new TablaDatos<>(Diseno.Densidad.COMPACTA);
        ventas.setClave(VentaRuta::id);
        ventas.texto("Folio", VentaRuta::folio).ancho(160);
        ventas.fecha("Hora", VentaRuta::fecha, Formatos.HORA).ancho(70);
        ventas.dinero("Total", VentaRuta::total).ancho(100);
        ventas.texto("Pago", VentaRuta::metodoTexto).ancho(110);
        ventas.etiqueta("Estado", v -> v.cancelada() ? "Cancelada" : "Completada", v -> v,
                v -> "Cancelada".equals(v) ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.EXITO).ancho(110);
        ventas.texto("Motivo", v -> v.motivo() == null ? "" : v.motivo()).flexible(120);
        ventas.marcar("resaltada", v -> resaltar != null && resaltar.equalsIgnoreCase(v.folio()));
        ventas.acciones(Accion.boton("mdi2c-cancel", "Cancelar esta venta", (VentaRuta v) -> cancelarVenta(v, d, j))
                .si(v -> !v.cancelada()).peligrosa());
        ventas.setVacio(new EstadoVacio("mdi2r-receipt-text-outline", "Sin ventas todavía.", null));
        ventas.tabla().setPrefHeight(230);
        ventas.cargando("Cargando ventas…");

        // Merma
        TablaDatos<MermaRuta> mermas = new TablaDatos<>(Diseno.Densidad.COMPACTA);
        mermas.texto("Producto", MermaRuta::descripcion).flexible(180);
        mermas.texto("Cantidad", MermaRuta::cantidad).ancho(110);
        mermas.texto("Motivo", m -> m.deshecha() ? "Deshecha: fue un error" : m.motivo() == null ? "" : m.motivo()).flexible(120);
        mermas.dinero("A precio de venta", MermaRuta::importe).ancho(130);
        mermas.acciones(Accion.boton("mdi2u-undo-variant", "Deshacer: el chofer la apuntó por error",
                (MermaRuta m) -> deshacerMerma(m, d)).si(m -> !m.deshecha()));
        mermas.setVacio(new EstadoVacio("mdi2t-trash-can-outline", "Sin merma.", null));
        mermas.tabla().setPrefHeight(130);

        // Chequeo
        VBox chequeo = new VBox(6);
        chequeo.getChildren().add(Ui.texto(j.chequeoId() == null ? "El chofer no hizo el chequeo al salir."
                : "Cargando el chequeo…", "campo-ayuda"));

        d.setContenido(liquidacion,
                Formulario.seccion("Ventas", "Si una venta se hizo por error, cancélala aquí: la mercancía regresa al camión.",
                        ventas.tabla()),
                Formulario.seccionSeparada("Merma", "Lo que el chofer reportó como dañado o caducado. Si la apuntó por error, deshazla: la mercancía regresa al camión.",
                        mermas.tabla()),
                Formulario.seccionSeparada("Chequeo del vehículo", null, chequeo));
        d.agregarBoton("Cerrar", null, d::cerrar, "flat");
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);

        Cargador.ejecutar(() -> new Object[]{RutasDatos.ventas(nube(), j.id()), mermasDe(j.id()),
                        j.chequeoId() == null ? null : RutasDatos.chequeo(nube(), j.chequeoId())},
                r -> {
                    @SuppressWarnings("unchecked") List<VentaRuta> vs = (List<VentaRuta>) r[0];
                    @SuppressWarnings("unchecked") List<MermaRuta> ms = (List<MermaRuta>) r[1];
                    ventas.setDatos(vs);
                    mermas.setDatos(ms);
                    if (r[2] instanceof DetalleChequeo c) {
                        pintarChequeo(chequeo, c);
                    }
                },
                e -> ConexionNube.errorEnTabla(a, ventas, "No se pudo cargar la jornada.", e, null));
    }

    private void pintarChequeo(VBox caja, DetalleChequeo c) {
        caja.getChildren().clear();
        String resultado = c.resultado() == null ? "" : switch (c.resultado()) {
            case "BIEN" -> "Todo bien";
            case "FALLA_CRITICA" -> "Con falla crítica";
            default -> "Con fallas";
        };
        caja.getChildren().add(Ui.texto(resultado + " · " + fechaHora(c.fecha())
                + (c.km() == null ? "" : " · " + c.km() + " km")
                + (c.quien() == null ? "" : " · lo hizo " + c.quien()), "campo-etiqueta"));
        for (Respuesta r : c.respuestas()) {
            String estado = r.estado() == null ? "" : switch (r.estado()) {
                case "BIEN" -> "Bien";
                case "MAL" -> "Mal";
                default -> "No aplica";
            };
            Label chip = Ui.chip(estado, "MAL".equals(r.estado()) ? (r.critico() ? "peligro" : "advertencia")
                    : "BIEN".equals(r.estado()) ? "exito" : "neutral");
            Label punto = new Label(r.punto() + (r.critico() ? " (crítico)" : "")
                    + (r.comentario() == null || r.comentario().isBlank() ? "" : " — " + r.comentario()));
            punto.setWrapText(true);
            HBox.setHgrow(punto, Priority.ALWAYS);
            HBox fila = new HBox(8, chip, punto);
            fila.setAlignment(Pos.CENTER_LEFT);
            if (r.foto() != null) {
                Button foto = Ui.boton("Ver foto", "mdi2i-image-outline", "flat", "small");
                foto.setOnAction(e -> ConexionNube.guardar(a, null, s -> s.urlFirmada("chequeos", r.foto()), App::abrirEnlace));
                fila.getChildren().add(foto);
            }
            caja.getChildren().add(fila);
        }
        if (c.notas() != null && !c.notas().isBlank()) {
            caja.getChildren().add(Ui.texto("Notas: " + c.notas(), "campo-ayuda"));
        }
    }

    /** Las mermas de la nube, con las que aquí ya se deshicieron marcadas. */
    private List<MermaRuta> mermasDe(String jornadaId) throws java.io.IOException, com.cremerias.puntoventa.sync.ErrorNube {
        List<MermaRuta> lista = RutasDatos.mermas(nube(), jornadaId);
        java.util.Set<String> deshechas = a.ctx().ajustes().mermasDeshechas(lista.stream().map(MermaRuta::id).toList());
        return lista.stream().map(m -> deshechas.contains(m.id()) ? m.yaDeshecha() : m).toList();
    }

    private void deshacerMerma(MermaRuta m, Dialogo detalle) {
        com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(a.dialogos(),
                "¿Deshacer la merma de " + m.descripcion() + "?", "Vuelven " + m.cantidad()
                        + " al camión y deja de contar como pérdida. Si la cantidad era otra, el chofer la apunta de nuevo.",
                "Deshacer", false, () -> Cargador.ejecutar(() -> a.ctx().ajustes().deshacerMerma(m.id(), a.usuario()), folio -> {
                    a.avisos().exito("Merma deshecha: " + m.cantidad() + " de " + m.descripcion() + " volvieron al camión.");
                    detalle.cerrar();
                }, e -> a.avisos().error(AdminContexto.mensaje(e))));
    }

    private void cancelarVenta(VentaRuta v, Dialogo detalle, Jornada j) {
        DialogoTexto.motivo(a.dialogos(), "Cancelar la venta " + v.folio(), Dinero.formatear(v.total()),
                "mdi2c-cancel", "¿Por qué se cancela?", "Ej. Se cobró dos veces", "Cancelar venta",
                java.util.List.of("El cliente no se lo llevó", "Se cobró dos veces", "Producto equivocado", "Ya no lo quiso"), motivo ->
                        ConexionNube.guardar(a, null, s -> RutasDatos.cancelarVenta(s, v.id(), motivo), r -> {
                            a.avisos().exito("Venta " + v.folio() + " cancelada: la mercancía regresó al camión.");
                            detalle.cerrar();
                            jornadas.cargar();
                        }));
    }

    private static VBox dato(String etiqueta, String valor) {
        Label e = new Label(etiqueta);
        e.getStyleClass().add("campo-ayuda");
        Label v = new Label(valor);
        v.getStyleClass().add("campo-etiqueta");
        VBox b = new VBox(2, e, v);
        HBox.setHgrow(b, Priority.ALWAYS);
        return b;
    }

    // =================================================================== Pedidos

    private enum Dias {
        SIETE("Últimos 7 días", 7), TREINTA("Últimos 30 días", 30);

        final String texto;
        final int dias;

        Dias(String texto, int dias) {
            this.texto = texto;
            this.dias = dias;
        }
    }

    private final class Pedidos {
        final Cargador carga = new Cargador();
        BarraHerramientas barra;
        TablaDatos<Pedido> tabla;
        ComboBox<Dias> dias;
        ResumenMetricas.Metrica enAlmacen;
        ResumenMetricas.Metrica enCamino;
        ResumenMetricas.Metrica recibidos;
        ResumenMetricas.Metrica conDiferencias;
        VBox nodo;

        Node nodo() {
            if (nodo != null) {
                return nodo;
            }
            ResumenMetricas resumen = new ResumenMetricas();
            enAlmacen = resumen.agregar("En el almacén").principal();
            enCamino = resumen.agregar("En camino");
            recibidos = resumen.agregar("Recibidos");
            conDiferencias = resumen.agregar("Con diferencias");
            barra = new BarraHerramientas();
            barra.buscador("Buscar folio, sucursal o camión");
            dias = barra.filtro("Periodo", new ComboBox<>(FXCollections.observableArrayList(Dias.values())), Dias.SIETE,
                    x -> x.texto);
            dias.setValue(Dias.SIETE);
            dias.valueProperty().addListener((o, x, y) -> cargar());
            barra.setAlCambiar(this::filtrar);
            tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
            tabla.setClave(Pedido::id);
            tabla.dosLineas("Pedido", Pedido::folio, p -> fechaHora(p.fecha())).ancho(170);
            tabla.dosLineas("Para", Pedido::para, p -> Texto.plural(p.productos(), "producto", "productos"))
                    .flexible(160);
            tabla.texto("Lo lleva", p -> p.ruta() == null ? "Aún en el almacén" : p.ruta()).flexible(140);
            tabla.etiqueta("Estado", Pedido::estado, v -> v, v -> v.contains("diferencias") ? Etiqueta.Tono.PELIGRO
                    : v.startsWith("Recibido") || v.startsWith("Ya la") ? Etiqueta.Tono.EXITO
                    : v.startsWith("En camino") ? Etiqueta.Tono.INFO
                    : v.startsWith("En el almacén") ? Etiqueta.Tono.NEUTRO : Etiqueta.Tono.AVISO).ancho(200);
            tabla.nodo("", this::boton).ancho(150).minimo(150);
            tabla.setVacio(new EstadoVacio("mdi2p-package-variant-closed", "No hay entregas.",
                    "Cuando el almacén surta una sucursal o un camión desde la caja, aparecerá aquí."));
            tabla.setSinResultados(EstadoVacio.sinResultados("Ningún pedido coincide.", barra::limpiar));
            VBox panel = Ui.panelTabla(barra, tabla);
            VBox.setVgrow(panel, Priority.ALWAYS);
            nodo = new VBox(Diseno.ESPACIO_M,
                    Formulario.nota("mdi2i-information-outline", "Lo que preparó el almacén para las sucursales y "
                            + "para vender en los camiones: quién lo lleva, si el chofer ya lo contó y si la sucursal ya lo recibió.", "info"),
                    resumen, panel);
            return nodo;
        }

        void cargar() {
            nodo();
            if (tabla.total() == 0) {
                tabla.cargando("Consultando los pedidos…");
            }
            int d = dias.getValue() == null ? 7 : dias.getValue().dias;
            carga.cargar(() -> RutasDatos.pedidos(nube(), d), lista -> {
                tabla.setDatos(lista);
                enAlmacen.setValor(lista.stream().filter(p -> p.ruta() == null && p.recibido() == null).count());
                long esperan = lista.stream().filter(Pedido::esperaPermiso).count();
                enCamino.setValor(lista.stream().filter(p -> p.ruta() != null && p.recibido() == null).count())
                        .setTono(esperan > 0 ? Etiqueta.Tono.AVISO : null)
                        .setContexto(esperan > 0 ? Texto.plural(esperan, "espera", "esperan") + " tu permiso" : null);
                recibidos.setValor(lista.stream().filter(p -> p.recibido() != null).count());
                long dif = lista.stream().filter(Pedido::conDiferencia).count();
                conDiferencias.setValor(dif).setTono(dif > 0 ? Etiqueta.Tono.PELIGRO : null)
                        .setContexto(dif > 0 ? "Revísalas en «Lo que no cuadró»" : "Todo llegó completo");
                filtrar();
            }, e -> fallo(tabla, "No se pudieron consultar los pedidos.", e, this::cargar));
        }

        private void filtrar() {
            String t = barra.busqueda();
            tabla.setFiltro(p -> Texto.contiene(t, p.folio(), p.para(), p.ruta()));
            barra.setResultados(tabla.cuantos("entrega", "entregas"));
        }

        /** Solo lo que toca hacer con ese pedido; si no hay nada, no sale botón. */
        private Node boton(Pedido p) {
            Button b;
            if (p.esperaPermiso()) {
                b = Ui.boton("Contestar", "mdi2t-truck-check-outline", "accent", "small");
                b.setOnAction(e -> contestar(p));
            } else if (p.loTraeDeRegreso()) {
                b = Ui.boton("Ya regresó", "mdi2k-keyboard-return", "small");
                b.setOnAction(e -> SurtidosPagina.cancelar(a, p.id(), p.folio(), p.sucursal(),
                        "Regresó al almacén: " + p.noSeEntrego().toLowerCase(), this::cargar));
            } else if (p.carga() != null && !p.carga().distinto().isEmpty()) {
                b = Ui.boton("Ver qué lleva", "mdi2e-eye-outline", "flat", "small");
                b.setOnAction(e -> verCarga(p));
            } else {
                return new HBox();
            }
            HBox caja = new HBox(b);
            caja.setAlignment(Pos.CENTER_RIGHT);
            return caja;
        }

        /** El chofer no sale con diferencias hasta que aquí se le diga que sí. */
        private void contestar(Pedido p) {
            Dialogo d = new Dialogo("¿Sale así?", p.folio() + " · " + p.para() + " · " + p.carga().chofer(),
                    "mdi2t-truck-check-outline", Dialogo.Tono.ADVERTENCIA);
            d.setPrefWidth(560);
            TextField nota = new TextField();
            nota.setPromptText("Ej. Falta uno, búscalo en el refrigerador");
            d.setContenido(loDistinto(p.carga()), Formulario.nota("mdi2i-information-outline",
                            p.paraVender() ? "Si sale así, al camión solo se le cuenta lo que lleva. Lo que falta lo aclaras en «Surtir sucursales»."
                                    : "Si sale así, lo que no lleva se queda en el almacén. Cuando la tienda reciba, lo aclaras en «Surtir sucursales».",
                            "info"), Formulario.opcional("Dile algo al chofer", nota));
            d.agregarBoton("Cerrar", null, d::cancelar, "flat");
            d.separarBotones();
            d.agregarBoton("Que la cuente otra vez", null, () -> decidir(d, p, false, nota.getText()));
            Button si = d.agregarBoton("Que salga así", "mdi2c-check", () -> decidir(d, p, true, nota.getText()), "accent");
            d.setAlCancelar(d::cerrar);
            d.setFocoInicial(si);
            d.vigilarCambios(nota);
            a.dialogos().mostrar(d);
        }

        private void decidir(Dialogo d, Pedido p, boolean si, String nota) {
            ConexionNube.guardar(a, d, s -> {
                RutasDatos.decidirCarga(s, p.carga().id(), si, nota == null || nota.isBlank() ? null : nota.strip());
                return true;
            }, r -> {
                d.cerrar();
                a.avisos().exito(si ? "Listo: el chofer ya puede salir con " + p.folio() + "."
                        : "Listo: el chofer la cuenta otra vez.");
                cargar();
            });
        }

        private void verCarga(Pedido p) {
            Dialogo d = new Dialogo("Lo que lleva distinto", p.folio() + " · " + p.para() + " · " + p.carga().chofer(),
                    "mdi2t-truck-outline", Dialogo.Tono.INFO);
            d.setPrefWidth(520);
            d.setContenido(loDistinto(p.carga()));
            Button cerrar = d.agregarBoton("Cerrar", null, d::cerrar, "accent");
            d.setAlCancelar(d::cerrar);
            d.setFocoInicial(cerrar);
            a.dialogos().mostrar(d);
        }

        private static VBox loDistinto(RutasDatos.Carga carga) {
            VBox lista = new VBox(6);
            for (RutasDatos.VaDistinto v : carga.distinto()) {
                Label renglon = Ui.texto(v.texto(), "campo-etiqueta");
                renglon.setWrapText(true);
                lista.getChildren().add(renglon);
            }
            return lista;
        }
    }

    // =================================================================== Rutas

    private final class Rutas {
        final Cargador carga = new Cargador();
        BarraHerramientas barra;
        TablaDatos<Ruta> tabla;
        VBox nodo;

        Node nodo() {
            if (nodo != null) {
                return nodo;
            }
            barra = new BarraHerramientas();
            barra.buscador("Buscar ruta o prefijo");
            Button agregar = Ui.principal("Agregar ruta", "mdi2p-plus");
            agregar.setOnAction(e -> editarRuta(null));
            barra.agregarDerecha(agregar);
            barra.setAlCambiar(this::filtrar);
            tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
            tabla.setClave(Ruta::sucursalId);
            tabla.dosLineas("Ruta", Ruta::nombre, r -> "Folios " + r.prefijo() + "-…").flexible(170);
            tabla.texto("Camión de siempre", r -> r.vehiculo() == null ? "Sin asignar" : r.vehiculo()).flexible(160);
            tabla.dosLineas("Teléfonos", r -> r.telefonos().isEmpty() ? "Ninguno"
                            : Texto.plural(r.telefonos().stream().filter(Telefono::activo).count(), "activo", "activos"),
                    r -> r.telefonos().stream().map(Telefono::ultimoContacto).filter(x -> x != null)
                            .max(Instant::compareTo).map(x -> "Último envío: " + hace(x)).orElse(null)).ancho(170);
            tabla.etiqueta("Estado", r -> r.activo() ? "Activa" : "Desactivada", v -> v,
                    v -> "Activa".equals(v) ? Etiqueta.Tono.EXITO : Etiqueta.Tono.NEUTRO).ancho(120);
            tabla.acciones(
                    Accion.boton("mdi2c-cellphone-cog", "Celular de esta ruta: cuenta y teléfonos", this::telefonos),
                    Accion.boton("mdi2p-pencil-outline", "Editar ruta", r -> editarRuta(r)));
            tabla.setAlActivar(r -> editarRuta(r));
            tabla.setVacio(new EstadoVacio("mdi2m-map-marker-path", "Aún no tienes rutas.",
                    "Crea la primera: su nombre, un prefijo para los folios (RNORTE) y el camión con el que sale."));
            tabla.setSinResultados(EstadoVacio.sinResultados("Ninguna ruta coincide.", barra::limpiar));
            VBox panel = Ui.panelTabla(barra, tabla);
            VBox.setVgrow(panel, Priority.ALWAYS);
            nodo = new VBox(Diseno.ESPACIO_M,
                    Formulario.nota("mdi2i-information-outline", "Cada ruta es como una sucursal sobre ruedas: tiene su "
                            + "inventario y sus folios. Para que su teléfono entre, ponle correo y contraseña con el "
                            + "celular de su renglón.", "info"),
                    panel);
            return nodo;
        }

        void cargar() {
            nodo();
            if (tabla.total() == 0) {
                tabla.cargando("Consultando las rutas…");
            }
            carga.cargar(() -> new Object[]{RutasDatos.rutas(nube()), RutasDatos.vehiculos(nube())}, r -> {
                @SuppressWarnings("unchecked") List<Ruta> rs = (List<Ruta>) r[0];
                @SuppressWarnings("unchecked") List<Vehiculo> vs = (List<Vehiculo>) r[1];
                listaRutas = rs;
                listaVehiculos = vs;
                tabla.setDatos(rs);
                filtrar();
            }, e -> fallo(tabla, "No se pudieron consultar las rutas.", e, this::cargar));
        }

        private void filtrar() {
            String t = barra.busqueda();
            tabla.setFiltro(r -> Texto.contiene(t, r.nombre(), r.prefijo()));
            barra.setResultados(tabla.cuantos("ruta", "rutas"));
        }

        private void telefonos(Ruta r) {
            Dialogo d = new Dialogo("Celular de " + r.nombre(), "Con qué entra a la app y qué teléfonos la usan",
                    "mdi2c-cellphone-cog", Dialogo.Tono.INFO);
            d.setPrefWidth(620);
            VBox lista = new VBox(8);
            Button cuenta = Ui.principal("Correo y contraseña del celular", "mdi2k-key-outline");
            cuenta.setOnAction(e -> {
                String falta = AltasSinCaja.faltaParaCelular(a, r.sucursalId());
                if (falta != null) {
                    d.mostrarError(falta);
                    return;
                }
                d.cerrar();
                AltasSinCaja.cuentaDelTelefono(a, r.sucursalId(), r.nombre());
            });
            lista.getChildren().add(cuenta);
            if (r.telefonos().isEmpty()) {
                lista.getChildren().add(Ui.texto("Todavía ningún teléfono ha entrado. Ponle correo y contraseña, instala la "
                        + "app (App del teléfono) y entra con ellos: el teléfono aparece aquí solo.", "campo-ayuda"));
            }
            for (Telefono t : r.telefonos()) {
                Label nombre = new Label((t.nombre() == null ? "Teléfono " + t.terminal() : t.nombre())
                        + (t.cuenta() == null ? "" : " · cuenta " + t.cuenta()));
                nombre.getStyleClass().add("campo-etiqueta");
                Label info = new Label("Terminal " + t.terminal() + " · último envío: " + hace(t.ultimoContacto()));
                info.getStyleClass().add("campo-ayuda");
                VBox textos = new VBox(2, nombre, info);
                HBox.setHgrow(textos, Priority.ALWAYS);
                Button cambiar = t.activo() ? Ui.boton("Dar de baja", "mdi2c-cellphone-off", "flat", "danger")
                        : Ui.secundario("Reactivar", "mdi2c-cellphone-check");
                cambiar.setOnAction(e -> {
                    Runnable hacer = () -> ConexionNube.guardar(a, d, s -> {
                        RutasDatos.cambiarTelefono(s, t.id(), !t.activo());
                        return true;
                    }, x -> {
                        a.avisos().exito(t.activo() ? "Teléfono dado de baja: ya no puede subir nada."
                                : "Teléfono reactivado.");
                        d.cerrar();
                        cargar();
                    });
                    if (t.activo()) {
                        DialogoConfirmacion.mostrar(a.dialogos(), "¿Dar de baja este teléfono?",
                                "Ya no podrá subir ventas. Úsalo si se perdió o se lo robaron.", "Dar de baja", true, hacer);
                    } else {
                        hacer.run();
                    }
                });
                HBox fila = new HBox(10, textos, cambiar);
                fila.setAlignment(Pos.CENTER_LEFT);
                lista.getChildren().add(fila);
            }
            d.setContenido(lista);
            d.agregarBoton("Cerrar", null, d::cerrar, "flat");
            d.setAlCancelar(d::cerrar);
            a.dialogos().mostrar(d);
        }
    }

    /** Alta o cambio de una ruta. Sin {@code r} crea una ruta nueva o convierte una tienda sin cajas. */
    private void editarRuta(Ruta r) {
        boolean nueva = r == null;
        Dialogo d = new Dialogo(nueva ? "Agregar ruta" : "Editar " + r.nombre(),
                nueva ? "Un camión que vende en la calle" : "Folios " + r.prefijo(), "mdi2m-map-marker-path",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        RadioButton opNueva = new RadioButton("Ruta nueva");
        RadioButton opTienda = new RadioButton("Convertir una tienda que ya existe");
        ToggleGroup grupo = new ToggleGroup();
        opNueva.setToggleGroup(grupo);
        opTienda.setToggleGroup(grupo);
        opNueva.setSelected(true);
        ComboBox<Sucursal> tienda = new ComboBox<>();
        tienda.setConverter(Combos.de(Sucursal::nombre));
        tienda.setPromptText("Elige la tienda");
        tienda.setMaxWidth(Double.MAX_VALUE);
        Formulario.Campo campoTienda = Formulario.campo("Tienda", tienda)
                .ayuda("Solo aparecen las tiendas sin computadoras de caja: una tienda con cajas no puede ser ruta.");
        campoTienda.setVisible(false);
        campoTienda.setManaged(false);
        TextField nombre = new TextField(nueva ? "" : r.nombre());
        nombre.setPromptText("Ej. Ruta Norte");
        TextField prefijo = new TextField(nueva ? "" : r.prefijo());
        prefijo.setPromptText("Ej. RNORTE");
        prefijo.textProperty().addListener((o, x, y) -> {
            if (y != null && !y.equals(y.toUpperCase(Locale.ROOT))) {
                prefijo.setText(y.toUpperCase(Locale.ROOT));
            }
        });
        if (nueva) {
            // Sale del nombre («Ruta Norte» → RNORTE) mientras no lo escriban a mano.
            String[] puesto = {""};
            nombre.textProperty().addListener((o, x, y) -> {
                if (prefijo.getText().equals(puesto[0])) {
                    puesto[0] = prefijoPara(y, listaRutas.stream().map(Ruta::prefijo).toList());
                    prefijo.setText(puesto[0]);
                }
            });
        }
        List<Vehiculo> opcionesVehiculo = new ArrayList<>();
        opcionesVehiculo.add(null);
        opcionesVehiculo.addAll(listaVehiculos.stream().filter(Vehiculo::activo).toList());
        ComboBox<Vehiculo> vehiculo = new ComboBox<>(FXCollections.observableArrayList(opcionesVehiculo));
        vehiculo.setConverter(Combos.de(v -> v == null ? "Sin asignar" : v.nombre()));
        vehiculo.setMaxWidth(Double.MAX_VALUE);
        vehiculo.setValue(nueva ? null : opcionesVehiculo.stream()
                .filter(v -> v != null && v.id().equals(r.vehiculoId())).findFirst().orElse(null));
        CheckBox activa = new CheckBox("Ruta activa (sus teléfonos pueden subir ventas)");
        activa.setSelected(nueva || r.activo());
        Formulario.Campo campoNombre = Formulario.campo("Nombre", nombre);
        Formulario.Campo campoPrefijo = Formulario.campo("Prefijo de los folios", prefijo)
                .ayuda("Unas letras cortas al inicio de cada ticket del camión (RNORTE-1-25). No se puede repetir.");
        VBox tipo = new VBox(6, opNueva, opTienda);
        if (nueva) {
            // Las tiendas que no tienen cajas activas (las de la caja son locales; las cajas, de la nube).
            Set<String> yaRutas = new HashSet<>();
            listaRutas.forEach(x -> yaRutas.add(x.sucursalId()));
            Cargador.ejecutar(() -> a.ctx().sincronizador().estadoCajas(), cajas -> {
                Set<String> conCajas = new HashSet<>();
                cajas.stream().filter(c -> c.activa() && c.sucursalId() != null).forEach(c -> conCajas.add(c.sucursalId()));
                tienda.getItems().setAll(a.admin().sucursales().tiendas().stream()
                        .filter(s -> !conCajas.contains(s.id()) && !yaRutas.contains(s.id())).toList());
                opTienda.setDisable(tienda.getItems().isEmpty());
            }, e -> opTienda.setDisable(true));
            grupo.selectedToggleProperty().addListener((o, x, y) -> {
                boolean convertir = y == opTienda;
                campoTienda.setVisible(convertir);
                campoTienda.setManaged(convertir);
                campoNombre.setVisible(!convertir);
                campoNombre.setManaged(!convertir);
            });
        }
        List<Node> partes = new ArrayList<>();
        if (nueva) {
            partes.add(Formulario.campo("¿Qué vas a crear?", tipo));
            partes.add(campoTienda);
        }
        partes.add(campoNombre);
        partes.add(Formulario.fila(campoPrefijo, Formulario.campo("Camión de siempre", vehiculo)
                .ayuda("Cada día el chofer elige con qué camión sale.")));
        partes.add(activa);
        d.setContenido(partes.toArray(Node[]::new));
        Runnable guardar = () -> {
            boolean convertir = nueva && opTienda.isSelected();
            if (convertir && tienda.getValue() == null) {
                campoTienda.setError("Elige la tienda.");
                return;
            }
            if (!convertir && nombre.getText().isBlank()) {
                campoNombre.setError("Escribe el nombre.");
                return;
            }
            if (!prefijo.getText().strip().matches("[A-Z0-9]{2,10}")) {
                campoPrefijo.setError("De 2 a 10 letras o números, sin espacios.");
                return;
            }
            String id = nueva ? (convertir ? tienda.getValue().id() : null) : r.sucursalId();
            String nom = convertir ? tienda.getValue().nombre() : nombre.getText().strip();
            Vehiculo v = vehiculo.getValue();
            ConexionNube.guardar(a, d, s -> {
                RutasDatos.guardarRuta(s, id, nom, prefijo.getText().strip(), v == null ? null : v.id(), activa.isSelected());
                return true;
            }, x -> {
                d.cerrar();
                a.ctx().sincronizador().revisarAhora(); // para que la ruta ya salga al agregar a su chofer
                a.avisos().exito(nueva ? "Ruta «" + nom + "» creada. Ahora ponle correo y contraseña con el celular de su renglón."
                        : "Ruta guardada.");
                RutasPagina.this.cargar(); // también «Para que salga tu primer camión»
            });
        };
        nombre.textProperty().addListener((o, x, y) -> campoNombre.setError(null));
        prefijo.textProperty().addListener((o, x, y) -> campoPrefijo.setError(null));
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton(nueva ? "Crear ruta" : "Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(nueva ? nombre : prefijo);
        d.vigilarCambios(d.cuerpo());
        a.dialogos().mostrar(d);
    }

    // =================================================================== Vehículos

    private final class Vehiculos {
        final Cargador carga = new Cargador();
        BarraHerramientas barra;
        TablaDatos<Vehiculo> tabla;
        VBox nodo;

        Node nodo() {
            if (nodo != null) {
                return nodo;
            }
            barra = new BarraHerramientas();
            barra.buscador("Buscar número, placas o modelo");
            Button agregar = Ui.principal("Agregar vehículo", "mdi2p-plus");
            agregar.setOnAction(e -> editarVehiculo(null));
            barra.agregarDerecha(agregar);
            barra.setAlCambiar(this::filtrar);
            tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
            tabla.setClave(Vehiculo::id);
            tabla.dosLineas("Vehículo", Vehiculo::numero, v -> v.placas() == null ? "Sin placas" : "Placas " + v.placas())
                    .flexible(150);
            tabla.texto("Marca y modelo", v -> v.descripcion().isEmpty() ? "—" : v.descripcion()).flexible(150);
            tabla.formato("Kilometraje", v -> v.km() == null ? -1 : v.km(),
                    (v, k) -> v.km() == null ? "—" : String.format(Locale.forLanguageTag("es-MX"), "%,d km", v.km()))
                    .ancho(120);
            tabla.dosLineas("Último chequeo", v -> v.ultimoChequeo() == null ? "Nunca" : resultadoChequeo(v.ultimoResultado()),
                    v -> v.ultimoChequeo() == null ? null : fechaHora(v.ultimoChequeo())).ancho(170);
            tabla.etiqueta("Estado", v -> v.activo() ? "Activo" : "Fuera de servicio", x -> x,
                    x -> "Activo".equals(x) ? Etiqueta.Tono.EXITO : Etiqueta.Tono.NEUTRO).ancho(140);
            tabla.acciones(Accion.boton("mdi2p-pencil-outline", "Editar vehículo", v -> editarVehiculo(v)));
            tabla.setAlActivar(v -> editarVehiculo(v));
            tabla.setVacio(new EstadoVacio("mdi2t-truck-outline", "Aún no tienes vehículos.",
                    "Da de alta cada camión con su número económico, placas y kilometraje. Luego crea las rutas."));
            tabla.setSinResultados(EstadoVacio.sinResultados("Ningún vehículo coincide.", barra::limpiar));
            VBox panel = Ui.panelTabla(barra, tabla);
            VBox.setVgrow(panel, Priority.ALWAYS);
            nodo = new VBox(Diseno.ESPACIO_M, panel);
            return nodo;
        }

        void cargar() {
            nodo();
            if (tabla.total() == 0) {
                tabla.cargando("Consultando los vehículos…");
            }
            carga.cargar(() -> RutasDatos.vehiculos(nube()), vs -> {
                listaVehiculos = vs;
                tabla.setDatos(vs);
                filtrar();
            }, e -> fallo(tabla, "No se pudieron consultar los vehículos.", e, this::cargar));
        }

        private void filtrar() {
            String t = barra.busqueda();
            tabla.setFiltro(v -> Texto.contiene(t, v.numero(), v.placas(), v.descripcion()));
            barra.setResultados(tabla.cuantos("vehículo", "vehículos"));
        }
    }

    private static String resultadoChequeo(String r) {
        return r == null ? "—" : switch (r) {
            case "BIEN" -> "Todo bien";
            case "FALLA_CRITICA" -> "Falla crítica";
            default -> "Con fallas";
        };
    }

    private void editarVehiculo(Vehiculo v) {
        boolean nuevo = v == null;
        Dialogo d = new Dialogo(nuevo ? "Agregar vehículo" : "Editar " + v.numero(), "Un camión de reparto",
                "mdi2t-truck-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(580);
        TextField numero = new TextField(nuevo ? "" : v.numero());
        numero.setPromptText("Ej. C-07");
        TextField placas = new TextField(nuevo || v.placas() == null ? "" : v.placas());
        placas.setPromptText("Ej. HGB-123-A");
        TextField marca = new TextField(nuevo || v.marca() == null ? "" : v.marca());
        marca.setPromptText("Ej. Nissan");
        TextField modelo = new TextField(nuevo || v.modelo() == null ? "" : v.modelo());
        modelo.setPromptText("Ej. NP300");
        TextField anio = new TextField(nuevo || v.anio() == null ? "" : String.valueOf(v.anio()));
        anio.setPromptText("Ej. 2021");
        TextField km = new TextField(nuevo || v.km() == null ? "" : String.valueOf(v.km()));
        km.setPromptText("Ej. 85000");
        for (TextField t : List.of(anio, km)) {
            t.textProperty().addListener((o, x, y) -> {
                if (y != null && !y.matches("\\d{0,7}")) {
                    t.setText(x);
                }
            });
        }
        TextArea notas = new TextArea(nuevo || v.notas() == null ? "" : v.notas());
        notas.setPromptText("Ej. Le toca afinación en marzo");
        notas.setPrefRowCount(2);
        notas.setWrapText(true);
        CheckBox activo = new CheckBox("En servicio (puede salir a ruta)");
        activo.setSelected(nuevo || v.activo());
        Formulario.Campo campoNumero = Formulario.campo("Número económico", numero);
        Formulario.Campo campoPlacas = Formulario.campo("Placas", placas);
        Formulario.Campo campoAnio = Formulario.opcional("Año", anio);
        d.setContenido(Formulario.fila(campoNumero, campoPlacas),
                Formulario.fila(Formulario.opcional("Marca", marca), Formulario.opcional("Modelo", modelo),
                        campoAnio),
                Formulario.campo("Kilometraje actual", km).ayuda("El teléfono lo actualiza en cada chequeo."),
                Formulario.opcional("Notas", notas), activo);
        Runnable guardar = () -> {
            if (numero.getText().isBlank()) {
                campoNumero.setError("Escribe el número económico.");
                return;
            }
            if (placas.getText().isBlank()) {
                campoPlacas.setError("Escribe las placas.");
                return;
            }
            Integer a1 = anio.getText().isBlank() ? null : Integer.valueOf(anio.getText());
            int esteAnio = java.time.Year.now().getValue();
            if (a1 != null && (a1 < 1980 || a1 > esteAnio + 1)) {
                campoAnio.setError("Escribe el año completo, por ejemplo 2021.");
                return;
            }
            Integer k = km.getText().isBlank() ? null : Integer.valueOf(km.getText());
            ConexionNube.guardar(a, d, s -> {
                RutasDatos.guardarVehiculo(s, nuevo ? null : v.id(), numero.getText().strip(), placas.getText().strip().toUpperCase(java.util.Locale.ROOT),
                        marca.getText(), modelo.getText(), a1, k, notas.getText(), activo.isSelected());
                return true;
            }, x -> {
                d.cerrar();
                a.avisos().exito(nuevo ? "Vehículo agregado." : "Vehículo guardado.");
                RutasPagina.this.cargar();
            });
        };
        numero.textProperty().addListener((o, x, y) -> campoNumero.setError(null));
        placas.textProperty().addListener((o, x, y) -> campoPlacas.setError(null));
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton(nuevo ? "Agregar vehículo" : "Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(numero);
        d.vigilarCambios(d.cuerpo());
        a.dialogos().mostrar(d);
    }

    // =================================================================== Chequeo

    private final class Plantilla {
        final Cargador carga = new Cargador();
        TablaDatos<Punto> tabla;
        CheckBox bloquea;
        boolean pintando;
        VBox nodo;

        Node nodo() {
            if (nodo != null) {
                return nodo;
            }
            bloquea = new CheckBox("No dejar salir al camión si un punto crítico está mal");
            bloquea.getStyleClass().add("campo-etiqueta");
            bloquea.selectedProperty().addListener((o, x, y) -> {
                if (pintando) {
                    return;
                }
                ConexionNube.guardar(a, null, s -> {
                    RutasDatos.configurarChequeo(s, y);
                    return true;
                }, r -> a.avisos().exito(y ? "Listo: con una falla crítica el teléfono no deja salir."
                        : "Listo: el teléfono avisa de las fallas pero deja salir."));
            });
            Label ayuda = Ui.texto("El chofer revisa estos puntos cada mañana en el teléfono antes de salir. Si activas "
                    + "esta opción, con una falla en un punto crítico (frenos, llantas…) la app no le deja iniciar el día.",
                    "campo-ayuda");
            Button agregar = Ui.principal("Agregar punto", "mdi2p-plus");
            agregar.setOnAction(e -> editarPunto(null));
            tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
            tabla.setClave(Punto::id);
            tabla.numero("Orden", Punto::orden, n -> String.valueOf(n)).ancho(80);
            tabla.dosLineas("Punto", Punto::nombre, Punto::descripcion).flexible(220);
            tabla.etiqueta("Crítico", p -> p.critico() ? "Crítico" : "Normal", x -> x,
                    x -> "Crítico".equals(x) ? Etiqueta.Tono.PELIGRO : Etiqueta.Tono.NEUTRO).ancho(110);
            tabla.etiqueta("Estado", p -> p.activo() ? "Se revisa" : "Ya no se revisa", x -> x,
                    x -> "Se revisa".equals(x) ? Etiqueta.Tono.EXITO : Etiqueta.Tono.NEUTRO).ancho(150);
            tabla.acciones(Accion.boton("mdi2p-pencil-outline", "Editar punto", p -> editarPunto(p)));
            tabla.setAlActivar(p -> editarPunto(p));
            tabla.setVacio(new EstadoVacio("mdi2c-clipboard-check-outline", "Sin puntos de chequeo.",
                    "Agrega lo que el chofer debe revisar: frenos, llantas, luces, aceite, refrigeración…"));
            VBox panel = Ui.panelTabla(null, tabla);
            VBox.setVgrow(panel, Priority.ALWAYS);
            VBox config = Ui.panel("Chequeo al salir", null, agregar, bloquea, ayuda);
            nodo = new VBox(Diseno.ESPACIO_M, config, panel);
            return nodo;
        }

        void cargar() {
            nodo();
            if (tabla.total() == 0) {
                tabla.cargando("Consultando el chequeo…");
            }
            carga.cargar(() -> RutasDatos.puntosChequeo(nube()), (Chequeo c) -> {
                pintando = true;
                bloquea.setSelected(c.bloqueaSalida());
                pintando = false;
                tabla.setDatos(c.puntos());
            }, e -> fallo(tabla, "No se pudo consultar el chequeo.", e, this::cargar));
        }
    }

    private void editarPunto(Punto p) {
        boolean nuevo = p == null;
        Dialogo d = new Dialogo(nuevo ? "Agregar punto de chequeo" : "Editar punto", "Lo que el chofer revisa al salir",
                "mdi2c-clipboard-check-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);
        TextField nombre = new TextField(nuevo ? "" : p.nombre());
        nombre.setPromptText("Ej. Frenos");
        TextField descripcion = new TextField(nuevo || p.descripcion() == null ? "" : p.descripcion());
        descripcion.setPromptText("Ej. El pedal no se va hasta el fondo");
        CheckBox critico = new CheckBox("Es crítico (si está mal, es peligroso salir)");
        critico.setSelected(!nuevo && p.critico());
        CheckBox activo = new CheckBox("Se revisa (desmárcalo para quitarlo de la lista)");
        activo.setSelected(nuevo || p.activo());
        Formulario.Campo campoNombre = Formulario.campo("Qué se revisa", nombre);
        d.setContenido(campoNombre, Formulario.opcional("Cómo revisarlo", descripcion)
                .ayuda("Aparece debajo del punto en el teléfono."), critico, activo);
        Runnable guardar = () -> {
            if (nombre.getText().isBlank()) {
                campoNombre.setError("Escribe qué se revisa.");
                return;
            }
            ConexionNube.guardar(a, d, s -> {
                RutasDatos.guardarPunto(s, nuevo ? null : p.id(), nombre.getText().strip(), descripcion.getText(),
                        critico.isSelected(), nuevo ? null : p.orden(), activo.isSelected());
                return true;
            }, x -> {
                d.cerrar();
                a.avisos().exito(!activo.isSelected() ? "«" + nombre.getText().strip() + "» ya no se revisa en el teléfono."
                        : nuevo ? "«" + nombre.getText().strip() + "» agregado: el chofer lo revisará al salir."
                        : "Punto de chequeo guardado.");
                plantilla.cargar();
            });
        };
        nombre.textProperty().addListener((o, x, y) -> campoNombre.setError(null));
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(nombre);
        d.vigilarCambios(d.cuerpo());
        a.dialogos().mostrar(d);
    }

    /** «Ruta Norte» → RNORTE; si ya lo usa otra ruta, RNORTE2. */
    static String prefijoPara(String nombre, List<String> usados) {
        String limpio = java.text.Normalizer.normalize(nombre == null ? "" : nombre, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9 ]", " ").strip();
        if (limpio.isEmpty()) {
            return "";
        }
        String[] palabras = limpio.split("\\s+");
        String base = palabras.length == 1 ? palabras[0] : palabras[0].charAt(0) + palabras[palabras.length - 1];
        base = base.substring(0, Math.min(8, base.length()));
        String prefijo = base;
        for (int i = 2; usados.contains(prefijo); i++) {
            prefijo = base + i;
        }
        return prefijo;
    }
}
