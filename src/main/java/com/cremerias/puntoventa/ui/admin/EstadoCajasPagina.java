package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.sync.ErrorNube;
import com.cremerias.puntoventa.sync.EstadoCajas.Caja;
import com.cremerias.puntoventa.sync.EstadoCajas.Conexion;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.VersionApp;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Cómo está cada computadora de la empresa: si se conecta, cuánto tiene por subir a la nube y si
 * tiene la versión más nueva. Con varias cajas por sucursal es la forma de saber cuál revisar.
 */
public class EstadoCajasPagina extends Pagina {

    /** Filtro rápido de la lista. */
    private enum Ver {
        TODAS("Todas las cajas"), REVISAR("Por revisar"), DESCONECTADAS("Desconectadas"), PENDIENTES("Con cambios por subir"),
        DESACTUALIZADAS("Sin actualizar");

        final String texto;

        Ver(String texto) {
            this.texto = texto;
        }
    }

    private final Cargador carga = new Cargador();
    private BarraHerramientas barra;
    private TablaDatos<Caja> tabla;
    private ComboBox<Ver> ver;
    private ComboBox<String> sucursal;
    private ResumenMetricas resumen;
    private ResumenMetricas.Metrica metricaEnLinea;
    private ResumenMetricas.Metrica metricaDesconectadas;
    private ResumenMetricas.Metrica metricaPendientes;
    private ResumenMetricas.Metrica metricaVersion;
    /** La versión más nueva entre todas las cajas (y esta): las demás están sin actualizar. */
    private String versionMasNueva = VersionApp.actual();

    public EstadoCajasPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Estado de las cajas";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    /**
     * Publica en la nube que salió una versión nueva de la caja. Cada caja con una anterior lo ve abajo y
     * sabe que hay que instalarla; no se instala sola.
     */
    private void avisarVersionNueva() {
        com.cremerias.puntoventa.ui.componentes.Dialogo d = new com.cremerias.puntoventa.ui.componentes.Dialogo(
                "Avisar de una versión nueva", "Las cajas con una versión anterior lo verán abajo, junto a su versión",
                "mdi2a-arrow-up-circle-outline", com.cremerias.puntoventa.ui.componentes.Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);
        TextField version = new TextField(VersionApp.actual());
        javafx.scene.control.TextArea notas = new javafx.scene.control.TextArea();
        notas.setPromptText("Ej. Ahora se pueden marcar varios productos y ver la historia de cada uno.");
        notas.setPrefRowCount(3);
        notas.setWrapText(true);
        com.cremerias.puntoventa.ui.componentes.Formulario.Campo campoVersion =
                com.cremerias.puntoventa.ui.componentes.Formulario.campo("Versión nueva", version)
                        .ayuda("La que tiene esta computadora: " + VersionApp.actual() + ". Números separados por puntos.");
        d.setContenido(campoVersion, com.cremerias.puntoventa.ui.componentes.Formulario.opcional("Qué trae", notas));
        Runnable publicar = () -> {
            String v = version.getText().strip();
            if (!v.matches("\\d+(\\.\\d+){0,3}")) {
                campoVersion.setError("Por ejemplo 1.2.0");
                return;
            }
            ConexionNube.guardar(a, d, sesion -> {
                sesion.subir(com.cremerias.puntoventa.sync.VersionNueva.BUCKET,
                        com.cremerias.puntoventa.sync.VersionNueva.RUTA,
                        com.cremerias.puntoventa.sync.VersionNueva.aJson(v, notas.getText()), "application/json");
                return true;
            }, x -> {
                d.cerrar();
                a.avisos().exito("Listo: las cajas con una versión anterior a la " + v + " ya lo ven.");
            });
        };
        version.textProperty().addListener((o, x, y) -> campoVersion.setError(null));
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        d.agregarBoton("Avisar", "mdi2a-arrow-up-circle-outline", publicar, "accent");
        d.setAlConfirmar(publicar);
        d.setFocoInicial(version);
        a.dialogos().mostrar(d);
    }

    @Override
    protected Node construir() {
        Button actualizar = Ui.secundario("Actualizar", "mdi2r-refresh");
        actualizar.setOnAction(e -> cargar());
        Button avisarVersion = Ui.secundario("Avisar de versión nueva", "mdi2a-arrow-up-circle-outline");
        avisarVersion.setTooltip(new javafx.scene.control.Tooltip(
                "Las cajas con una versión anterior lo verán abajo, junto a su versión"));
        avisarVersion.setOnAction(e -> avisarVersionNueva());
        VBox pagina = Ui.pagina("Estado de las cajas",
                "Cada computadora avisa a la nube cada minuto: cuál está desconectada, atrasada o sin actualizar.",
                actualizar, avisarVersion);

        resumen = new ResumenMetricas();
        // Sin cajas que contar (o sin nube) los números no dicen nada.
        resumen.setVisible(false);
        resumen.setManaged(false);
        metricaEnLinea = resumen.agregar("En línea").principal();
        metricaDesconectadas = resumen.agregar("Desconectadas");
        metricaPendientes = resumen.agregar("Con cambios por subir");
        metricaVersion = resumen.agregar("Sin actualizar");

        barra = new BarraHerramientas();
        barra.buscador("Buscar caja, sucursal o cajero");
        ver = barra.filtro("Estado", new ComboBox<>(FXCollections.observableArrayList(Ver.values())), Ver.TODAS, v -> v.texto);
        sucursal = barra.filtro("Sucursal", new ComboBox<>(FXCollections.observableArrayList(TODAS)), TODAS, s -> s);
        ver.setValue(Ver.TODAS);
        metricaEnLinea.alPulsar("Ver todas las cajas", () -> ver.setValue(Ver.TODAS));
        metricaDesconectadas.alPulsar("Ver solo las cajas desconectadas", () -> ver.setValue(Ver.DESCONECTADAS));
        metricaPendientes.alPulsar("Ver solo las cajas con cambios por subir", () -> ver.setValue(Ver.PENDIENTES));
        metricaVersion.alPulsar("Ver solo las cajas sin actualizar", () -> ver.setValue(Ver.DESACTUALIZADAS));
        sucursal.setValue(TODAS);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        tabla.setClave(Caja::id);
        tabla.dosLineas("Caja", Caja::nombre, c -> c.sucursal() == null ? "Sin sucursal" : c.sucursal()).flexible(170);
        tabla.etiqueta("Conexión", Caja::conexion, c -> c.texto, EstadoCajasPagina::tono).ancho(180)
                .ayuda("En línea: avisó en los últimos 3 minutos. Desconectada: lleva más de una hora sin avisar "
                        + "(puede estar apagada o sin internet; sus ventas se suben solas al volver). Sin avisos todavía: "
                        + "aún no tiene la versión nueva (aun así puede subir y bajar bien) o nunca se ha conectado.");
        tabla.formato("Último aviso", c -> c.ultimoContacto() == null ? null : c.ultimoContacto(),
                (c, v) -> hace(c)).ancho(130).minimo(112);
        tabla.dosLineas("Por subir", EstadoCajasPagina::porSubir,
                c -> c.rechazados() > 0 ? Texto.plural(c.rechazados(), "rechazado", "rechazados") : null).ancho(150)
                .ayuda("Cambios que la caja tenía guardados sin subir a la nube en su último aviso. "
                        + "«Rechazados» son los que la nube no aceptó: en esa caja, toca la nube con número para ver por qué.");
        tabla.etiqueta("Versión", c -> c.version() == null ? "" : c.version(),
                v -> v.isEmpty() ? "—" : v + (viejaFrenteALaNueva(v) ? " · sin actualizar" : ""),
                v -> v.isEmpty() || !VersionApp.esValida(v) ? Etiqueta.Tono.NEUTRO
                        : viejaFrenteALaNueva(v) ? Etiqueta.Tono.AVISO : Etiqueta.Tono.EXITO)
                .ancho(176);
        tabla.dosLineas("Turno abierto", c -> c.turnoDe() == null ? "—" : c.turnoDe(),
                c -> c.turnoDesde() == null ? null
                        : "Desde " + Formatos.FECHA_HORA_CORTA.format(c.turnoDesde().atZone(ZoneId.systemDefault())))
                .ancho(210).minimo(160);
        tabla.marcar("atenuada", c -> !c.activa());
        tabla.acciones(TablaDatos.Accion.<Caja>menu("mdi2m-monitor-off", c -> "Quitar esta computadora", this::quitar)
                .si(c -> c.activa() && !c.id().equals(a.ctx().caja().dispositivoId())).peligrosa());
        tabla.setVacio(new EstadoVacio("mdi2m-monitor-dashboard", "Aún no hay cajas en la nube.",
                "Cada computadora aparece aquí cuando se vincula con la nube."));
        tabla.setSinResultados(EstadoVacio.sinResultados("Ninguna caja coincide con los filtros.", barra::limpiar));

        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(resumen, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    /** Una computadora que se vendió, se perdió o ya no se usa: deja de poder entrar a la nube. */
    private void quitar(Caja c) {
        String porSubir = c.pendientes() > 0
                ? "Tiene " + Texto.plural(c.pendientes(), "cambio", "cambios") + " sin subir: ya no van a llegar. " : "";
        DialogoConfirmacion.mostrar(a.dialogos(), "¿Quitar «" + c.nombre() + "»?",
                porSubir + "Esa computadora ya no recibirá ni subirá nada. Lo que ya subió no se borra. Para volver a usarla, "
                        + "un administrador entra en ella con su usuario y contraseña.",
                "Quitar", true, () -> ConexionNube.guardar(a, null, s -> {
                    s.cambiar("dispositivo", c.id(),
                            com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("activo", false));
                    return true;
                }, x -> {
                    a.avisos().exito("«" + c.nombre() + "» ya no se conecta a la nube.");
                    cargar();
                }));
    }

    private static final String TODAS = "Todas las sucursales";

    @Override
    public void alMostrar() {
        cargar();
    }

    private void cargar() {
        tabla.cargando("Consultando las cajas en la nube…");
        carga.cargar(() -> a.ctx().sincronizador().estadoCajas(), this::mostrar,
                e -> ConexionNube.errorEnTabla(a, tabla, "No se pudo consultar el estado de las cajas.", explicar(e), e, this::cargar));
    }

    /** Muestra la lista que respondió la nube. */
    void mostrar(List<Caja> lista) {
        // Solo cuentan las versiones válidas (una caja abierta de prueba no marca a las demás como viejas).
        versionMasNueva = java.util.stream.Stream.concat(lista.stream().map(Caja::version),
                        java.util.stream.Stream.of(VersionApp.actual()))
                .filter(VersionApp::esValida).max(VersionApp::comparar).orElse(VersionApp.actual());
        List<String> sucursales = lista.stream().map(Caja::sucursal).filter(Objects::nonNull).distinct().sorted(Texto.ORDEN).toList();
        String elegida = sucursal.getValue();
        sucursal.getItems().setAll(TODAS);
        sucursal.getItems().addAll(sucursales);
        sucursal.setValue(sucursales.contains(elegida) ? elegida : TODAS);
        tabla.setDatos(lista.stream().sorted(Comparator.comparing((Caja c) -> prioridad(c))
                .thenComparing(c -> c.sucursal() == null ? "" : c.sucursal(), Texto.ORDEN)
                .thenComparing(c -> c.nombre() == null ? "" : c.nombre(), Texto.ORDEN)).toList());
        actualizarResumen(lista);
        filtrar();
    }

    /** Lo que hay que revisar sale primero. */
    private int prioridad(Caja c) {
        if (!c.activa()) {
            return 5;
        }
        if (c.conexion() == Conexion.DESCONECTADA || c.rechazados() > 0) {
            return 0;
        }
        if (c.conexion() == Conexion.NUNCA || c.conexion() == Conexion.RECIENTE) {
            return 1;
        }
        return c.pendientes() > 0 || desactualizada(c) ? 2 : 3;
    }

    private boolean viejaFrenteALaNueva(String v) {
        return VersionApp.esValida(v) && VersionApp.esValida(versionMasNueva) && VersionApp.comparar(v, versionMasNueva) < 0;
    }

    private boolean desactualizada(Caja c) {
        return VersionApp.esValida(c.version()) && VersionApp.esValida(versionMasNueva)
                && VersionApp.comparar(c.version(), versionMasNueva) < 0;
    }

    private void actualizarResumen(List<Caja> lista) {
        resumen.setVisible(!lista.isEmpty());
        resumen.setManaged(!lista.isEmpty());
        List<Caja> activas = lista.stream().filter(Caja::activa).toList();
        long enLinea = activas.stream().filter(c -> c.conexion() == Conexion.EN_LINEA).count();
        long desconectadas = activas.stream()
                .filter(c -> c.conexion() == Conexion.DESCONECTADA || c.conexion() == Conexion.NUNCA).count();
        long conPendientes = activas.stream().filter(c -> c.pendientes() > 0).count();
        long rechazos = activas.stream().filter(c -> c.rechazados() > 0).count();
        long viejas = activas.stream().filter(this::desactualizada).count();
        metricaEnLinea.setValor(enLinea + " de " + activas.size())
                .setContexto(activas.isEmpty() ? "Sin cajas activas" : "Avisaron en los últimos 3 minutos");
        metricaDesconectadas.setValor(desconectadas)
                .setContexto(desconectadas == 0 ? "Todas se han conectado en la última hora"
                        : "Más de una hora sin avisar, o sin la versión nueva")
                .setTono(desconectadas > 0 ? Etiqueta.Tono.AVISO : null);
        metricaPendientes.setValor(conPendientes)
                .setContexto(rechazos > 0 ? Texto.plural(rechazos, "caja", "cajas") + " con cambios rechazados"
                        : "Se suben solos al haber internet")
                .setTono(rechazos > 0 ? Etiqueta.Tono.PELIGRO : null);
        metricaVersion.setValor(viejas)
                .setContexto("La más nueva: " + versionMasNueva)
                .setTono(viejas > 0 ? Etiqueta.Tono.AVISO : null);
    }

    private void filtrar() {
        String t = barra.busqueda();
        Ver v = ver.getValue() == null ? Ver.TODAS : ver.getValue();
        String s = sucursal.getValue() == null ? TODAS : sucursal.getValue();
        tabla.setFiltro(c -> Texto.contiene(t, c.nombre(), c.sucursal(), c.turnoDe())
                && (TODAS.equals(s) || s.equals(c.sucursal()))
                && switch (v) {
                    case TODAS -> true;
                    case REVISAR -> c.activa() && prioridad(c) <= 2;
                    case DESCONECTADAS -> c.activa()
                            && (c.conexion() == Conexion.DESCONECTADA || c.conexion() == Conexion.NUNCA);
                    case PENDIENTES -> c.pendientes() > 0 || c.rechazados() > 0;
                    case DESACTUALIZADAS -> c.activa() && desactualizada(c);
                });
        barra.exportar(tabla, "Estado de las cajas");
        barra.setResultados(tabla.cuantos("caja", "cajas"));
    }

    private static Etiqueta.Tono tono(Conexion c) {
        return switch (c) {
            case EN_LINEA -> Etiqueta.Tono.EXITO;
            case RECIENTE -> Etiqueta.Tono.INFO;
            case DESCONECTADA -> Etiqueta.Tono.PELIGRO;
            case NUNCA -> Etiqueta.Tono.AVISO;
            case DESHABILITADA -> Etiqueta.Tono.NEUTRO;
        };
    }

    /** "Hace 2 min", "hace 3 h", "hace 4 días". */
    static String hace(Caja c) {
        if (c.ultimoContacto() == null) {
            return "Nunca";
        }
        Duration d = c.sinAviso();
        if (d.toMinutes() < 1) {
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

    static String porSubir(Caja c) {
        if (c.ultimoContacto() == null) {
            return "—";
        }
        return c.pendientes() == 0 ? "Al día" : Texto.plural(c.pendientes(), "cambio", "cambios");
    }

    private static String explicar(Throwable e) {
        if (e instanceof IllegalStateException) {
            return "Esta computadora trabaja solo local: el estado de las cajas se consulta desde una caja "
                    + "del almacén conectada a la nube.";
        }
        if (e instanceof IOException) {
            return "No hay conexión con la nube. Revisa el internet de esta computadora e intenta de nuevo.";
        }
        if (e instanceof ErrorNube n && (n.estado() == 401 || n.estado() == 403)) {
            return "Solo una caja del almacén central puede ver el estado de todas las cajas.";
        }
        if (e instanceof ErrorNube n && n.estado() == 404) {
            return "La nube todavía no tiene lo necesario para esta pantalla. Avisa a quien les da soporte.";
        }
        return AdminContexto.mensaje(e);
    }
}
