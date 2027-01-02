package com.cremerias.puntoventa.ui.admin;

import atlantafx.base.controls.ToggleSwitch;
import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.ComisionService;
import com.cremerias.puntoventa.service.admin.UsuarioService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.CampoMasa;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Pestanas;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import com.cremerias.puntoventa.util.Masa;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Reglas de comisión y comisiones ganadas por los empleados. */
public class ComisionesPagina extends Pagina {

    /** Desde este porcentaje de la ganancia se pregunta si no sobra un cero. */
    private static final BigDecimal MUCHA_COMISION = BigDecimal.valueOf(30);

    private final Cargador carga = new Cargador();
    private final Cargador calculo = new Cargador();
    private Pestanas pestanas;
    private ToggleButton pestanaReglas;
    private ToggleButton pestanaGanadas;
    private ToggleButton pestanaAvance;
    private TablaDatos<ComisionService.Avance> avances;
    private VBox vistaAvance;
    private final com.cremerias.puntoventa.ui.componentes.Cargador cargaAvance = new com.cremerias.puntoventa.ui.componentes.Cargador();
    private BarraHerramientas barraReglas;
    private TablaDatos<ComisionService.Regla> reglas;
    private TablaDatos<ComisionService.Ganada> ganadas;
    private Button pagarTodo;
    private Runnable filtrarGanadas;
    private DatePicker desde;
    private DatePicker hasta;
    private ResumenMetricas totales;
    private VBox vistaReglas;
    private VBox vistaGanadas;
    private StackPane zona;

    public ComisionesPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Comisiones";
    }

    @Override
    public TextField busqueda() {
        return pestanaReglas.isSelected() ? barraReglas.campoBusqueda() : null;
    }

    @Override
    protected Node construir() {
        Button nueva = Ui.principal("Nueva comisión", "mdi2p-plus");
        nueva.setOnAction(e -> formulario(null));
        // De vez en cuando: por eso va aquí y no en una pestaña fija.
        Button comparar = Ui.boton("Sueldo o comisión", "mdi2s-scale-balance");
        comparar.setTooltip(new javafx.scene.control.Tooltip("Compara lo que pagas hoy con pagar solo una parte de la ganancia"));
        comparar.setOnAction(e -> a.irA().accept("pago"));
        VBox pagina = Ui.pagina("Comisiones",
                "Premios por llegar a una meta, por cada cantidad vendida o por lo que se gana.", comparar, nueva);
        pestanas = new Pestanas();
        pestanaReglas = pestanas.agregar("Cómo se calculan");
        pestanaAvance = pestanas.agregar("Cuánto les falta");
        pestanaGanadas = pestanas.agregar("Comisiones ganadas");

        barraReglas = new BarraHerramientas();
        barraReglas.buscador("Buscar comisión");
        barraReglas.setAlCambiar(this::filtrar);
        reglas = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        reglas.setClave(ComisionService.Regla::id);
        reglas.dosLineas("Comisión", ComisionService.Regla::nombre, r -> r.tipo().nombre()).flexible(250);
        reglas.dosLineas("Condición", ComisionService.Regla::descripcion,
                        r -> r.periodo().nombre() + (r.fechas().isEmpty() ? "" : " · " + r.fechas())).flexible(330)
                .exportar(ComisionService.Regla::descripcion);
        reglas.texto("Periodo", r -> r.periodo().nombre()).ancho(110).oculta().siempreEnExcel();
        reglas.dosLineas("Aplica a", r -> r.usuario() == null ? "Todos los empleados" : r.usuario(),
                r -> r.sucursal() == null ? "Todas" : r.sucursal()).ancho(196).minimo(170);
        reglas.texto("Fechas", r -> r.fechas().isEmpty() ? "Siempre" : r.fechas()).ancho(110).oculta().siempreEnExcel();
        reglas.etiqueta("Estado", ComisionesPagina::estado, v -> List.of("Activa", "Aún no empieza", "Terminó", "Inactiva").get(v),
                v -> v == 0 ? Etiqueta.Tono.EXITO : v == 1 ? Etiqueta.Tono.INFO : Etiqueta.Tono.NEUTRO).ancho(116);
        reglas.acciones(
                Accion.<ComisionService.Regla>boton("mdi2p-pencil-outline", "Editar", this::formulario),
                Accion.<ComisionService.Regla>boton("mdi2t-trash-can-outline", "Eliminar", this::eliminar).peligrosa());
        reglas.marcar("atenuada", r -> estado(r) > 1);
        reglas.setVacio(new EstadoVacio("mdi2h-hand-coin-outline", "No hay comisiones.",
                "Crea la primera con «Nueva comisión».").accion("Nueva comisión", "mdi2p-plus", () -> formulario(null)));
        reglas.setSinResultados(EstadoVacio.sinResultados("No encontramos comisiones con esa búsqueda.", barraReglas::limpiar));
        reglas.setAlActivar(this::formulario);
        vistaReglas = Ui.panelTabla(barraReglas, reglas);

        desde = new DatePicker(LocalDate.now().withDayOfMonth(1));
        hasta = new DatePicker(LocalDate.now());
        desde.setEditable(false);
        hasta.setEditable(false);
        desde.setPrefWidth(150);
        hasta.setPrefWidth(150);
        for (DatePicker p : List.of(desde, hasta)) {
            p.valueProperty().addListener((o, x, y) -> alCambiarPeriodo.playFromStart());
        }
        alCambiarPeriodo.setOnFinished(e -> calcular());
        Label del = new Label("Del");
        Label al = new Label("al");
        del.getStyleClass().add("etiqueta-filtro");
        al.getStyleClass().add("etiqueta-filtro");
        BarraHerramientas barraGanadas = new BarraHerramientas();
        HBox periodo = com.cremerias.puntoventa.ui.componentes.AtajosPeriodo.fila(del, desde, al, hasta);
        periodo.setAlignment(Pos.CENTER_LEFT);
        barraGanadas.agregar(periodo);
        barraGanadas.buscador("Buscar empleado o comisión");
        pagarTodo = Ui.boton("Marcar todo pagado", "mdi2c-cash-check");
        pagarTodo.setTooltip(new javafx.scene.control.Tooltip(
                "Las que ves en la lista, ya terminaron y faltan de pagar. Lo pagado ya no cambia."));
        pagarTodo.setOnAction(e -> pagar(ganadas.visibles().stream().filter(g -> g.porPagar(LocalDate.now())).toList()));
        pagarTodo.setDisable(true);
        barraGanadas.agregar(pagarTodo);
        ganadas = new TablaDatos<>(Diseno.Densidad.NORMAL);
        ganadas.texto("Empleado", ComisionService.Ganada::usuario).ancho(170);
        ganadas.dosLineas("Por qué", ComisionService.Ganada::nombre, ComisionService.Ganada::condicion).flexible(200);
        ganadas.texto("Periodo", ComisionService.Ganada::periodo).ancho(190)
                .ayuda("Una semana partida entre dos meses se paga completa en el mes en que termina.");
        ganadas.texto("Logrado", ComisionService.Ganada::logrado).ancho(110);
        ganadas.dinero("Ganó", ComisionService.Ganada::comisionCentavos).ancho(120).clase("columna-fuerte");
        ganadas.dosLineas("Estado", g -> g.pagada() ? "Pagada" : g.porPagar(LocalDate.now()) ? "Por pagar" : "En curso",
                ComisionesPagina::diferencia).ancho(170).minimo(170)
                .ayuda("Lo pagado ya no cambia. Si después entró una venta o regresaron algo, aquí dice cuánto cambiaría.");
        ganadas.setAlActivar(this::deDonde);
        ganadas.acciones(
                Accion.<ComisionService.Ganada>boton("mdi2c-cash-check", "Ya pagué", g -> pagar(List.of(g)))
                        .si(g -> g.porPagar(LocalDate.now())),
                Accion.<ComisionService.Ganada>boton("mdi2r-receipt-text-outline", "De qué ventas salió", this::deDonde),
                Accion.<ComisionService.Ganada>boton("mdi2u-undo", "Quitar pagado", this::quitarPagado)
                        .si(ComisionService.Ganada::pagada));
        ganadas.setVacio(new EstadoVacio("mdi2c-calculator-variant-outline", "Todavía no hay comisiones que mostrar.",
                "Se calcula con las ventas registradas de cada empleado."));
        ganadas.setSinResultados(EstadoVacio.sinResultados("No encontramos comisiones con esa búsqueda.", barraGanadas::limpiar));
        ganadas.setDatos(List.of());
        // «Marcar todo pagado» paga solo lo que se ve.
        filtrarGanadas = () -> {
            String t = barraGanadas.busqueda();
            ganadas.setFiltro(g -> com.cremerias.puntoventa.ui.componentes.Texto.contiene(t, g.usuario(), g.nombre()));
            pagarTodo.setDisable(ganadas.visibles().stream().noneMatch(g -> g.porPagar(LocalDate.now())));
        };
        barraGanadas.setAlCambiar(filtrarGanadas);
        totales = new ResumenMetricas();
        totales.managedProperty().bind(totales.visibleProperty());
        totales.setVisible(false);
        VBox panelGanadas = Ui.panelTabla(barraGanadas, ganadas);
        VBox.setVgrow(panelGanadas, javafx.scene.layout.Priority.ALWAYS);
        vistaGanadas = new VBox(Diseno.ESPACIO_L, totales, panelGanadas);

        vistaAvance = construirAvance();

        zona = new StackPane(vistaReglas);
        pestanas.seleccionProperty().addListener((o, x, y) -> {
            zona.getChildren().setAll(pestanaReglas.isSelected() ? vistaReglas
                    : pestanaAvance.isSelected() ? vistaAvance : vistaGanadas);
            if (pestanaAvance.isSelected()) {
                verAvance();
            }
            if (pestanaGanadas.isSelected()) {
                calcular();
            }
        });
        pagina.getChildren().addAll(pestanas, zona);
        return Ui.ajustable(pagina, zona, 320);
    }

    private VBox construirAvance() {
        BarraHerramientas barra = new BarraHerramientas();
        barra.agregar(Ui.texto("Las metas de hoy, de esta semana y de este mes, con lo vendido hasta ahora.", "campo-ayuda"));
        avances = new TablaDatos<>(Diseno.Densidad.AMPLIA);
        barra.buscador("Buscar empleado o meta");
        barra.setAlCambiar(() -> avances.setFiltro(x -> com.cremerias.puntoventa.ui.componentes.Texto.contiene(barra.busqueda(),
                x.usuario(), x.regla().nombre())));
        avances.setSinResultados(EstadoVacio.sinResultados("No encontramos metas con esa búsqueda.", barra::limpiar));
        barra.exportar(avances, "Avance de las metas");
        avances.texto("Quién", ComisionService.Avance::usuario).flexible(160);
        avances.dosLineas("Meta", x -> x.regla().nombre(), x -> x.regla().descripcion()).flexible(230);
        avances.texto("Periodo", ComisionService.Avance::periodo).ancho(190);
        avances.texto("Lleva", ComisionService.Avance::lleva).ancho(118);
        avances.texto("Le falta", x -> x.cumplida() ? "Ya la cumplió" : x.falta()).ancho(124).clase("columna-fuerte");
        avances.nodo("Avance", x -> {
            javafx.scene.control.ProgressBar progreso = new javafx.scene.control.ProgressBar(x.parte());
            progreso.setPrefWidth(90);
            int porciento = porciento(x);
            progreso.setAccessibleText(porciento + " %");
            HBox fila = new HBox(8, progreso, Ui.texto(porciento + " %", "celda-secundaria"));
            fila.setAlignment(Pos.CENTER_LEFT);
            return fila;
        }).ancho(156).minimo(156).orden(java.util.Comparator.comparingDouble(ComisionService.Avance::parte))
                .exportar(x -> porciento(x) + " %");
        avances.setVacio(new EstadoVacio("mdi2t-target", "No hay metas activas.",
                "Crea una con «Nueva comisión» y elige «Meta de venta» o «Meta de producto»."));
        return Ui.panelTabla(barra, avances);
    }

    /** 0 activa, 1 aún no empieza, 2 ya terminó, 3 inactiva. */
    private static int estado(ComisionService.Regla r) {
        LocalDate hoy = LocalDate.now();
        return !r.activo() ? 3 : r.valeEn(hoy) ? 0 : r.desde() != null && hoy.isBefore(r.desde()) ? 1 : 2;
    }

    /** Hacia abajo: 99.6 % todavía no es la meta. */
    private static int porciento(ComisionService.Avance x) {
        return (int) Math.floor(x.parte() * 100);
    }

    private void verAvance() {
        avances.cargando("Viendo cómo van…");
        cargaAvance.cargar(() -> a.admin().comisiones().avances(a.usuario()), avances::setDatos,
                e -> avances.error("No se pudo ver el avance.", AdminContexto.mensaje(e), this::verAvance));
    }

    /** {@code "ganadas"}: en la pestaña «Comisiones ganadas». */
    @Override
    public void abrir(String seccion) {
        if ("ganadas".equals(seccion)) {
            pestanaGanadas.setSelected(true);
        }
    }

    @Override
    public void alMostrar() {
        if (pestanaAvance.isSelected()) {
            verAvance();
        }
        reglas.cargando("Cargando comisiones…");
        carga.cargar(() -> a.admin().comisiones().reglas(), lista -> {
            reglas.setDatos(lista);
            Pestanas.setContador(pestanaReglas, lista.size(), false);
            filtrar();
        }, e -> reglas.error("No se pudieron cargar las comisiones.", AdminContexto.mensaje(e), this::alMostrar));
    }

    private void filtrar() {
        String t = barraReglas.busqueda();
        reglas.setFiltro(r -> Texto.contiene(t, r.nombre(), r.producto(), r.usuario(), r.sucursal()));
        long activas = reglas.datos().stream().filter(r -> estado(r) == 0).count();
        barraReglas.exportar(reglas, "Comisiones");
        barraReglas.setResultados(reglas.cuantos("comisión", "comisiones") + " · " + activas
                + (activas == 1 ? " activa" : " activas"));
    }

    /** «Este mes» cambia las dos fechas de un jalón: se espera a la segunda para calcular una sola vez. */
    private final javafx.animation.PauseTransition alCambiarPeriodo =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(150));

    private void calcular() {
        LocalDate d = desde.getValue();
        LocalDate h = hasta.getValue();
        if (d == null || h == null || h.isBefore(d)) {
            a.avisos().advertencia("Revisa las fechas: la primera debe ser antes de la segunda.");
            return;
        }
        ganadas.setDatos(List.of());
        ganadas.cargando("Calculando comisiones…");
        calculo.cargar(() -> a.admin().comisiones().calcular(d, h), lista -> {
            ganadas.setVacio(new EstadoVacio("mdi2c-calculator-variant-outline", "Nadie alcanzó comisión en estas fechas.",
                    "Revisa el periodo o las comisiones activas."));
            ganadas.setDatos(lista);
            Pestanas.setContador(pestanaGanadas, lista.size(), false);
            totales.limpiar();
            if (!lista.isEmpty()) {
                LocalDate hoy = LocalDate.now();
                totales.agregar("Falta pagar").principal().setValor(sumar(lista, g -> g.porPagar(hoy)));
                totales.agregar("Ya pagado").setValor(sumar(lista, ComisionService.Ganada::pagada));
            }
            totales.setVisible(!lista.isEmpty());
            filtrarGanadas.run();
        }, e -> ganadas.error("No se pudieron calcular las comisiones.", AdminContexto.mensaje(e), this::calcular));
    }

    private static String sumar(List<ComisionService.Ganada> lista, java.util.function.Predicate<ComisionService.Ganada> cuales) {
        return Dinero.formatear(lista.stream().filter(cuales).mapToLong(ComisionService.Ganada::comisionCentavos).sum());
    }

    /** Lo pagado no se mueve, pero quien paga debe saber si hoy saldría otra cantidad. */
    private static String diferencia(ComisionService.Ganada g) {
        return g.diferencia() == 0 ? null
                : "Hoy serían " + Dinero.formatear(Math.abs(g.diferencia())) + (g.diferencia() > 0 ? " más" : " menos");
    }

    private void pagar(List<ComisionService.Ganada> lista) {
        String que = lista.size() == 1 ? lista.getFirst().usuario() : Texto.plural(lista.size(), "comisión", "comisiones");
        a.enFondoConDeshacer("Pagado: " + que + ", " + sumar(lista, g -> true),
                () -> a.admin().comisiones().pagar(lista, a.usuario()), this::calcular,
                "Vuelve a estar por pagar: " + que, () -> a.admin().comisiones().quitarPagado(lista, a.usuario()));
    }

    /** Los tickets que sumaron para esa comisión: con eso se le explica a quien pregunta por qué le tocó eso. */
    private void deDonde(ComisionService.Ganada g) {
        if (g.regla() == null) {
            a.avisos().info("Esa comisión ya se eliminó: se conserva lo que se pagó, pero no de qué ventas salió.");
            return;
        }
        Dialogo d = new Dialogo("De qué ventas salió", g.usuario() + " · " + g.nombre() + " · " + g.periodo(),
                "mdi2r-receipt-text-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(760);
        TablaDatos<ComisionService.Aporte> tabla = new TablaDatos<>(Diseno.Densidad.COMPACTA);
        tabla.setClave(ComisionService.Aporte::ventaId);
        tabla.dosLineas("Ticket", ComisionService.Aporte::folio, ComisionService.Aporte::sucursal).flexible(210);
        tabla.fecha("Fecha", ComisionService.Aporte::fecha, null).ancho(150);
        tabla.dinero("Total del ticket", ComisionService.Aporte::total).ancho(150).minimo(146);
        tabla.texto("Sumó", ComisionService.Aporte::cuanto).ancho(110).clase("columna-fuerte");
        tabla.acciones(Accion.<ComisionService.Aporte>boton("mdi2e-eye-outline", "Ver el ticket", this::verTicket));
        tabla.setAlActivar(this::verTicket);
        tabla.setVacio(new EstadoVacio("mdi2r-receipt-text-outline", "Ya no hay ventas que cuenten.",
                "Se cancelaron o el cliente las regresó."));
        BarraHerramientas barra = new BarraHerramientas();
        VBox panel = Ui.panelTabla(barra, tabla);
        d.ajustarAlto(panel, 300, 220, 420);
        Label resumen = Ui.texto(g.condicion() + ".", "campo-ayuda");
        d.setContenido(resumen, panel);
        d.agregarBoton("Cerrar", null, d::cerrar);
        d.setAlCancelar(d::cerrar);
        a.dialogos().mostrar(d);
        tabla.cargando("Buscando sus ventas…");
        Cargador.ejecutar(() -> a.admin().comisiones().deDonde(g, a.usuario()), x -> {
            tabla.setDatos(x.ventas());
            barra.exportar(tabla, "Ventas de la comisión de " + g.usuario());
            barra.setResultados(Texto.plural(x.ventas().size(), "ticket", "tickets") + " · suman " + x.suma());
            resumen.setText(g.condicion() + ". Le tocan " + Dinero.formatear(g.comisionCentavos()) + "."
                    + (g.diferencia() == 0 ? "" : " Estas son las ventas de hoy; se pagó con lo que había ese día: " + g.logrado() + "."));
        }, e -> tabla.error("No se pudieron cargar las ventas.", AdminContexto.mensaje(e), null));
    }

    private void verTicket(ComisionService.Aporte x) {
        Cargador.ejecutar(() -> a.ctx().ventas().ticket(x.ventaId()), t -> com.cremerias.puntoventa.ui.componentes.DialogoTicket
                .mostrar(a.dialogos(), a.avisos(), "Ticket " + t.folio(), x.sucursal() + " · Total "
                        + Dinero.formatear(t.totalCentavos()), com.cremerias.puntoventa.ui.componentes.TicketTexto.lineasCopia(t), null),
                e -> a.avisos().error("No se pudo abrir el ticket: " + AdminContexto.mensaje(e)));
    }

    private void quitarPagado(ComisionService.Ganada g) {
        com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(a.dialogos(), "¿Quitar el pago de " + g.usuario() + "?",
                "Su comisión vuelve a salir como por pagar. Úsalo solo si la marcaste por error.",
                "Quitar pagado", false, () -> a.enFondo("Vuelve a estar por pagar: " + g.usuario(),
                        () -> a.admin().comisiones().quitarPagado(List.of(g), a.usuario()), this::calcular));
    }

    /** Sin preguntar: el aviso trae «Deshacer» y queda en el historial. */
    private void eliminar(ComisionService.Regla r) {
        long[] perdido = new long[1];
        a.enFondoConDeshacer(() -> "Comisión eliminada: " + r.nombre() + quedaba(perdido[0]),
                () -> {
                    perdido[0] = a.admin().comisiones().sePerderia(r);
                    return a.admin().comisiones().eliminar(r, a.usuario());
                }, this::alMostrar,
                "Comisión recuperada: " + r.nombre(), () -> a.admin().comisiones().restaurar(r, a.usuario()));
    }

    /** Borrarla quita de la lista lo que ya ganaron: se dice cuánto y cómo no perderlo. */
    private static String quedaba(long centavos) {
        return centavos <= 0 ? "" : ". Quedaban " + Dinero.formatear(centavos) + " por pagar que ya no salen. Toca «Deshacer»"
                + " y ponle fecha en «Hasta»: así se quedan para pagarlos.";
    }

    private void guardar(Dialogo d, ComisionService.Regla antes, ComisionService.Regla regla) {
        List<ComisionService.Regla> otras = a.admin().comisiones().tambienPagan(antes, regla);
        if (otras.isEmpty()) {
            guardar(d, antes, regla, otras);
        } else {
            preguntarSiSeJuntan(d, antes, regla, otras);
        }
    }

    /** @param sinJuntar las otras por lo mismo: con esta, a cada persona se le paga solo la mejor */
    private void guardar(Dialogo d, ComisionService.Regla antes, ComisionService.Regla regla, List<ComisionService.Regla> sinJuntar) {
        a.guardar(d, () -> (antes == null ? "Comisión creada: " : "Comisión actualizada: ") + regla.nombre(),
                () -> a.admin().comisiones().guardar(regla, sinJuntar, a.usuario()), this::alMostrar);
    }

    /** Una meta para todos y otra para una persona, por lo mismo: se pagaban las dos sin que nadie lo hubiera decidido. */
    private void preguntarSiSeJuntan(Dialogo d, ComisionService.Regla antes, ComisionService.Regla regla, List<ComisionService.Regla> otras) {
        Dialogo p = new Dialogo("¿Se pagan todas?", null, "mdi2h-hand-coin-outline", Dialogo.Tono.ACENTO);
        p.setPrefWidth(540);
        p.setContenido(Ui.texto((otras.size() == 1 ? "Ya hay otra comisión por lo mismo: " : "Ya hay otras comisiones por lo mismo: ")
                + String.join(", ", otras.stream().limit(4).map(o -> "«" + o.nombre() + "»").toList()) + (otras.size() > 4 ? "…" : "")
                + ". A quien le toque más de una, ¿qué se le paga?", "dialogo-texto"));
        p.agregarBoton("Regresar", null, p::cerrar, "flat");
        p.agregarBoton("Todas", null, () -> {
            p.cerrar();
            guardar(d, antes, regla, List.of());
        });
        p.setFocoInicial(p.agregarBoton("Solo la que más le deje", "mdi2c-check", () -> {
            p.cerrar();
            guardar(d, antes, regla, otras);
        }, "accent"));
        p.setAlCancelar(p::cerrar);
        a.dialogos().mostrar(p);
    }

    private void formulario(ComisionService.Regla r) {
        boolean nueva = r == null;
        Dialogo d = new Dialogo(nueva ? "Nueva comisión" : "Editar comisión", nueva ? null : r.nombre(),
                "mdi2h-hand-coin-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(660);
        TextField nombre = new TextField(nueva ? "" : r.nombre());
        nombre.setPromptText("Ej. Comisión de quesos");
        ComboBox<ComisionService.Tipo> tipo = new ComboBox<>(FXCollections.observableArrayList(
                ComisionService.Tipo.POR_GANANCIA, ComisionService.Tipo.POR_CANTIDAD, ComisionService.Tipo.META_CANTIDAD,
                ComisionService.Tipo.META_TOTAL));
        tipo.setValue(nueva ? ComisionService.Tipo.POR_GANANCIA : r.tipo());
        if (!nueva) {
            // Por ganancia se guarda aparte: una comisión hecha no se cambia de una clase a la otra.
            boolean esPorGanancia = r.tipo() == ComisionService.Tipo.POR_GANANCIA;
            tipo.getItems().removeIf(t -> (t == ComisionService.Tipo.POR_GANANCIA) != esPorGanancia);
        }
        TextField porcentaje = new TextField(nueva || r.porcentaje() == null ? ""
                : r.porcentaje().stripTrailingZeros().toPlainString());
        Campos.soloNumeros(porcentaje, 2);
        porcentaje.setAlignment(Pos.CENTER_RIGHT);
        porcentaje.setPromptText("Ej. 5");
        var todoLoQueVenda = new com.cremerias.puntoventa.repository.ProductoRepository.Categoria(null, "Todos los productos");
        List<com.cremerias.puntoventa.repository.ProductoRepository.Categoria> categorias = new ArrayList<>();
        categorias.add(todoLoQueVenda);
        categorias.addAll(a.admin().productos().categorias());
        ComboBox<com.cremerias.puntoventa.repository.ProductoRepository.Categoria> categoria =
                new ComboBox<>(FXCollections.observableArrayList(categorias));
        categoria.setConverter(Combos.de(com.cremerias.puntoventa.repository.ProductoRepository.Categoria::nombre));
        categoria.setValue(nueva || r.categoriaId() == null ? todoLoQueVenda
                : categorias.stream().filter(k -> r.categoriaId().equals(k.id())).findFirst().orElse(todoLoQueVenda));
        List<ProductoCatalogo> productos = a.admin().productos().listar().stream().filter(ProductoCatalogo::activo).toList();
        ComboBox<ProductoCatalogo> producto = SelectorProducto.crear(productos);
        if (!nueva && r.productoId() != null) {
            productos.stream().filter(p -> p.id().equals(r.productoId())).findFirst().ifPresent(producto::setValue);
        }
        ComboBox<ComisionService.Medida> medida = new ComboBox<>(
                FXCollections.observableArrayList(ComisionService.Medida.values()));
        medida.setValue(nueva ? ComisionService.Medida.UNIDADES : r.medida());
        CampoMasa gramos = new CampoMasa();
        TextField cantidad = new TextField();
        Campos.soloNumeros(cantidad, 0);
        cantidad.setAlignment(Pos.CENTER_RIGHT);
        HBox piezas = Formulario.conUnidad(cantidad, "pzas");
        CampoDinero importeMeta = new CampoDinero().normal();
        CampoDinero comision = new CampoDinero().normal();
        ComboBox<ComisionService.Periodo> periodo = new ComboBox<>(FXCollections.observableArrayList(ComisionService.Periodo.values()));
        periodo.setValue(nueva ? ComisionService.Periodo.SEMANAL : r.periodo());
        boolean yaSePago = !nueva && a.admin().comisiones().tienePagos(r);
        periodo.setDisable(yaSePago);
        Label ayudaPeriodo = Ui.texto("Ya tiene pagos: se puede cambiar cuánto se paga, pero no por qué producto, a quién ni cada cuándo. "
                + "Para eso, ponle fecha en «Hasta» y crea una nueva que empiece al día siguiente.", "campo-ayuda");
        ayudaPeriodo.setWrapText(true);
        ayudaPeriodo.setVisible(yaSePago);
        ayudaPeriodo.setManaged(yaSePago);

        Usuario todos = new Usuario(null, null, "Todos los empleados", "", "", Rol.CAJERO, true, false, 0, null, null);
        List<Usuario> empleados = new ArrayList<>();
        empleados.add(todos);
        a.admin().usuarios().listar().stream().map(UsuarioService.Fila::usuario)
                .filter(u -> u.rol() != Rol.ADMINISTRADOR).forEach(empleados::add);
        ComboBox<Usuario> empleado = new ComboBox<>(FXCollections.observableArrayList(empleados));
        empleado.setConverter(Combos.usuario());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(empleado);
        empleado.setValue(nueva || r.usuarioId() == null ? todos
                : empleados.stream().filter(u -> r.usuarioId().equals(u.id())).findFirst().orElse(todos));
        Sucursal todas = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);
        List<Sucursal> sucursales = new ArrayList<>();
        sucursales.add(todas);
        sucursales.addAll(a.admin().sucursales().listar());
        ComboBox<Sucursal> sucursal = new ComboBox<>(FXCollections.observableArrayList(sucursales));
        sucursal.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setValue(nueva || r.sucursalId() == null ? todas
                : sucursales.stream().filter(s -> r.sucursalId().equals(s.id())).findFirst().orElse(todas));
        // Para terminarla solo hay una forma: la fecha en «Hasta». Este interruptor sale nada más en las que ya se habían apagado.
        ToggleSwitch activa = new ToggleSwitch("Comisión activa");
        activa.setSelected(nueva || r.activo());

        boolean conFechas = !nueva && !r.fechas().isEmpty();
        ToggleSwitch soloFechas = new ToggleSwitch("Vale solo en unas fechas");
        soloFechas.setSelected(conFechas);
        // A una que ya existe no se le pone «hoy» solo: dejaría fuera lo que ya ganaron y falta pagar.
        DatePicker valeDesde = new DatePicker(nueva ? LocalDate.now() : r.desde());
        DatePicker valeHasta = new DatePicker(nueva ? null : r.hasta());
        valeDesde.setId("comision-desde");
        valeHasta.setId("comision-hasta");
        valeDesde.setPromptText("Desde siempre");
        valeHasta.setPromptText("Sin fecha final");
        for (DatePicker p : List.of(valeDesde, valeHasta)) {
            p.setEditable(false);
            p.setMaxWidth(Double.MAX_VALUE);
        }
        VBox bloqueFechas = new VBox(6, Formulario.fila(Formulario.campo("Desde", valeDesde), Formulario.campo("Hasta", valeHasta)),
                Ui.texto("Solo cuentan las ventas de esos días. Lo que ya ganaron se queda para pagarlo.", "campo-ayuda"));
        bloqueFechas.visibleProperty().bind(soloFechas.selectedProperty());
        bloqueFechas.managedProperty().bind(bloqueFechas.visibleProperty());

        // Lo que casi nunca se usa va al final y apagado.
        ComisionService.Extras antes = nueva ? ComisionService.Extras.NINGUNO : r.extras();
        ToggleSwitch enEquipo = new ToggleSwitch("La ganan entre todos los de la tienda");
        enEquipo.setSelected(antes.reparto() != null);
        ComboBox<ComisionService.Reparto> reparto = new ComboBox<>(FXCollections.observableArrayList(ComisionService.Reparto.values()));
        reparto.setValue(antes.reparto() == null ? ComisionService.Reparto.IGUAL : antes.reparto());
        ToggleSwitch conTope = new ToggleSwitch("Ponerle un tope");
        conTope.setSelected(antes.topeCentavos() > 0);
        CampoDinero tope = new CampoDinero().normal();
        if (antes.topeCentavos() > 0) {
            tope.setCentavos(antes.topeCentavos());
        }
        ToggleSwitch soloLaMejor = new ToggleSwitch("No se junta con otras");
        soloLaMejor.setSelected(antes.soloLaMejor());
        Formulario.Campo campoTope = Formulario.campo("Lo más que se le paga a cada quien en el periodo", tope);
        tope.textProperty().addListener((o, x, y) -> campoTope.setError(null));
        VBox bloqueEquipo = new VBox(6, Formulario.campo("Cómo se reparte", reparto),
                Ui.texto("Se suma lo que venden todos en la tienda y el premio se divide entre quienes vendieron ahí. "
                        + "Cada tienda lleva su propia cuenta.", "campo-ayuda"));
        Label ayudaMejor = Ui.texto("Si alguien gana varias comisiones con esto encendido en el mismo periodo, solo se le paga la que "
                + "más le deja. Enciéndelo en todas las que no quieras pagar juntas.", "campo-ayuda");
        ayudaMejor.setWrapText(true);
        for (var par : java.util.Map.of(enEquipo, bloqueEquipo, conTope, campoTope, soloLaMejor, ayudaMejor).entrySet()) {
            Node n = par.getValue();
            n.visibleProperty().bind(par.getKey().selectedProperty());
            n.managedProperty().bind(n.visibleProperty());
        }
        empleado.disableProperty().bind(enEquipo.selectedProperty());
        enEquipo.selectedProperty().addListener((o, x, si) -> {
            if (si) {
                empleado.setValue(todos);
            }
        });
        // Solo sale en los productos que se venden de varias formas (pieza, caja de 12…).
        Presentacion cualquiera = new Presentacion(null, null, "Todo lo que venda de este producto", false, BigDecimal.ONE, null, false, true, null);
        ComboBox<Presentacion> presentacion = new ComboBox<>(FXCollections.observableArrayList(cualquiera));
        presentacion.setConverter(Combos.de(Presentacion::nombre));
        presentacion.setValue(cualquiera);
        presentacion.setMaxWidth(Double.MAX_VALUE);
        Runnable llenarPresentaciones = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            List<Presentacion> suyas = p == null ? List.of() : p.presentaciones().stream()
                    .filter(k -> k.activo() || k.id().equals(antes.presentacionId())).toList();
            List<Presentacion> opciones = new ArrayList<>(List.of(cualquiera));
            if (suyas.size() > 1 || suyas.stream().anyMatch(k -> k.id().equals(antes.presentacionId()))) {
                opciones.addAll(suyas);
            }
            if (!opciones.equals(presentacion.getItems())) {
                presentacion.getItems().setAll(opciones);
                presentacion.setValue(opciones.stream().filter(k -> k.id() != null && k.id().equals(antes.presentacionId()))
                        .findFirst().orElse(cualquiera));
            }
        };
        llenarPresentaciones.run();

        Formulario.Campo campoNombre = Formulario.opcional("Nombre", nombre);
        Formulario.Campo campoCantidad = Formulario.campo("Cantidad", new VBox());
        VBox contenedorCantidad = (VBox) campoCantidad.getChildren().get(1);
        Formulario.Campo campoProducto = Formulario.campo("Producto", producto);
        ToggleSwitch todoJunto = new ToggleSwitch("Sumar los kilos de todo lo que venda");
        todoJunto.setSelected(!nueva && r.tipo() == ComisionService.Tipo.META_CANTIDAD && r.productoId() == null);
        todoJunto.managedProperty().bind(todoJunto.visibleProperty());
        campoProducto.managedProperty().bind(campoProducto.visibleProperty());
        Formulario.Campo campoMedida = Formulario.campo("Medir en", medida);
        campoMedida.managedProperty().bind(campoMedida.visibleProperty());
        Formulario.Campo campoPresentacion = Formulario.campo("Qué cuenta", presentacion);
        campoPresentacion.managedProperty().bind(campoPresentacion.visibleProperty());
        VBox bloqueProducto = new VBox(12, todoJunto, campoProducto, campoPresentacion, Formulario.fila(campoMedida, campoCantidad));
        Formulario.Campo campoImporte = Formulario.campo("Importe vendido para ganar la comisión", importeMeta);
        VBox bloqueImporte = new VBox(12, campoImporte);
        Formulario.Campo campoComision = Formulario.campo("Comisión", comision);
        Formulario.Campo campoPorcentaje = Formulario.campo("Porcentaje de la ganancia", Formulario.conUnidad(porcentaje, "%"));
        porcentaje.textProperty().addListener((o, x, y) -> campoPorcentaje.setError(null));
        VBox bloqueGanancia = new VBox(12, Formulario.fila(campoPorcentaje, Formulario.campo("De qué productos", categoria)));
        // Explicación sencilla del tipo elegido, con un ejemplo
        Label explicacionTitulo = Ui.texto("", "explicacion-regla-titulo");
        Label explicacionTexto = Ui.texto("", "explicacion-regla-texto");
        Label explicacionEjemplo = Ui.texto("", "explicacion-regla-ejemplo");
        VBox explicacion = new VBox(6, explicacionTitulo, explicacionTexto, explicacionEjemplo);
        explicacion.getStyleClass().add("explicacion-regla");
        Runnable actualizar = () -> {
            ProductoCatalogo p = SelectorProducto.valor(producto);
            Unidad u = p == null ? Unidad.PZA : p.unidad();
            boolean puedeTodo = tipo.getValue() == ComisionService.Tipo.META_CANTIDAD;
            boolean todo = puedeTodo && todoJunto.isSelected();
            todoJunto.setVisible(puedeTodo);
            campoProducto.setVisible(!todo);
            Presentacion elegida = presentacion.getValue();
            boolean porPresentacion = !todo && elegida != null && elegida.id() != null;
            campoPresentacion.setVisible(!todo && presentacion.getItems().size() > 1);
            if (porPresentacion && medida.getValue() != ComisionService.Medida.UNIDADES) {
                medida.setValue(ComisionService.Medida.UNIDADES);
            } else if (!porPresentacion && u == Unidad.KG && medida.getValue() == ComisionService.Medida.UNIDADES) {
                medida.setValue(ComisionService.Medida.GRAMOS);
            }
            campoMedida.setVisible(!todo && !porPresentacion);
            ((Label) piezas.getChildren().get(1)).setText(porPresentacion ? "× " + elegida.nombre() : "pzas");
            if (todo && medida.getValue() != ComisionService.Medida.GRAMOS) {
                medida.setValue(ComisionService.Medida.GRAMOS);
            }
            boolean enGramos = medida.getValue() == ComisionService.Medida.GRAMOS;
            contenedorCantidad.getChildren().setAll(enGramos ? gramos : piezas);
            // «1 kg por kilo» no dice nada: en lo que se pesa solo se explica si su kilo se puso con otro peso.
            boolean kiloCompleto = u == Unidad.KG && p != null && p.gramajeNeto() != null
                    && p.gramajeNeto().compareTo(Masa.KG.aGramos(BigDecimal.ONE)) == 0;
            campoCantidad.ayuda(todo ? "Lo que se vende por pieza suma lo que pesa; si no tiene su peso, no cuenta." : !enGramos || p == null || kiloCompleto ? null
                    : p.gramajeGramos() == null ? "Falta cuánto pesa este producto: escríbelo en «Productos»."
                    : "Cuenta lo que pesa lo vendido: " + Masa.formatear(p.gramajeNeto())
                    + (u == Unidad.KG ? " por kilo" : " por pieza") + ".");
            boolean total = tipo.getValue() == ComisionService.Tipo.META_TOTAL;
            boolean porGanancia = tipo.getValue() == ComisionService.Tipo.POR_GANANCIA;
            for (Node n : List.of(bloqueGanancia, campoComision)) {
                n.setVisible((n == bloqueGanancia) == porGanancia);
                n.setManaged((n == bloqueGanancia) == porGanancia);
            }
            bloqueProducto.setVisible(!total && !porGanancia);
            bloqueProducto.setManaged(!total && !porGanancia);
            bloqueImporte.setVisible(total);
            bloqueImporte.setManaged(total);
            String enElPeriodo = switch (periodo.getValue()) {
                case DIARIO -> "en el día";
                case SEMANAL -> "en la semana";
                case MENSUAL -> "en el mes";
            };
            switch (tipo.getValue()) {
                case META_CANTIDAD -> {
                    explicacionTitulo.setText("Un premio si llega a la meta");
                    explicacionTexto.setText("Se paga una sola vez cuando el empleado vende la cantidad que pongas. "
                            + "Si vende de más, el premio es el mismo.");
                    explicacionEjemplo.setText("Ejemplo: «Si vendes 10 leches " + enElPeriodo + ", ganas $50».\n"
                            + "•  Vende 7 leches → $0 (no llegó)\n"
                            + "•  Vende 10 leches → $50\n"
                            + "•  Vende 30 leches → $50 (el premio no crece)");
                    if (todo) {
                        explicacionTexto.setText("Se paga una sola vez cuando el empleado junta los kilos que pongas, "
                                + "sumando todo lo que vendió.");
                        explicacionEjemplo.setText("Ejemplo: «Si vendes 100 kg " + enElPeriodo + ", ganas $200».\n"
                                + "•  Vende 60 kg de queso y 30 kg de jamón → $0 (lleva 90)\n"
                                + "•  Vende 60 kg de queso y 45 kg de jamón → $200");
                    }
                }
                case POR_CANTIDAD -> {
                    explicacionTitulo.setText("Se paga cada vez que junta la cantidad");
                    explicacionTexto.setText("Se paga la comisión por cada vez que el empleado junta la cantidad que "
                            + "pongas. Entre más vende, más gana.");
                    explicacionEjemplo.setText("Ejemplo: «Por cada 10 leches que vendas " + enElPeriodo
                            + ", ganas $50».\n"
                            + "•  Vende 7 leches → $0 (aún no junta 10)\n"
                            + "•  Vende 10 leches → $50 (juntó 10 una vez)\n"
                            + "•  Vende 30 leches → $150 (juntó 10 tres veces)");
                }
                case POR_GANANCIA -> {
                    explicacionTitulo.setText("Una parte de lo que se gana");
                    explicacionTexto.setText("La ganancia es el precio menos lo que costó la mercancía, sin contar lo que "
                            + "devolvieron. Lo que entró sin costo no suma. Todavía no descuenta renta, sueldos ni otros gastos.");
                    explicacionEjemplo.setText("Ejemplo: «El 5 % de lo que se gana en quesos " + enElPeriodo + "».\n"
                            + "•  Vende $5,000 de quesos que costaron $4,000 → se ganaron $1,000 → le tocan $50\n"
                            + "•  Si vende con pérdida → $0\n"
                            + "Si haces una para todos los productos y otra para quesos, en los quesos se pagan las dos.");
                }
                case META_TOTAL -> {
                    explicacionTitulo.setText("Un premio si llega a cierto importe vendido");
                    explicacionTexto.setText("Se paga una sola vez cuando el empleado vende en total, de cualquier "
                            + "producto, el importe que pongas. Si vende de más, el premio es el mismo.");
                    explicacionEjemplo.setText("Ejemplo: «Si vendes $5,000 " + enElPeriodo + ", ganas $100».\n"
                            + "•  Vende $3,000 → $0 (no llegó)\n"
                            + "•  Vende $5,000 → $100\n"
                            + "•  Vende $9,000 → $100 (el premio no crece)");
                }
            }
        };
        tipo.valueProperty().addListener((o, x, y) -> {
            actualizar.run();
        });
        periodo.valueProperty().addListener((o, x, y) -> actualizar.run());
        todoJunto.selectedProperty().addListener((o, x, si) -> {
            if (si && gramos.gramos().isEmpty()) {
                gramos.selectorUnidad().setValue(Masa.KG);
            }
            actualizar.run();
        });
        medida.valueProperty().addListener((o, x, y) -> actualizar.run());
        Unidad[] unidadElegida = {nueva ? null : r.unidad()};
        producto.valueProperty().addListener((o, x, y) -> {
            campoProducto.setError(null);
            llenarPresentaciones.run();
            // Cada producto empieza en lo suyo: lo que se pesa, en kilos; lo demás, por pieza («10» son 10 leches,
            // no 10 gramos). Lo que ya se eligió a mano se respeta mientras no cambie de unidad.
            ProductoCatalogo p = SelectorProducto.valor(producto);
            if (p != null && p.unidad() != unidadElegida[0]) {
                unidadElegida[0] = p.unidad();
                boolean seVendePorKilo = p.unidad() == Unidad.KG;
                medida.setValue(seVendePorKilo ? ComisionService.Medida.GRAMOS : ComisionService.Medida.UNIDADES);
                if (seVendePorKilo && gramos.gramos().isEmpty()) {
                    gramos.selectorUnidad().setValue(Masa.KG);
                }
            }
            actualizar.run();
        });
        presentacion.valueProperty().addListener((o, x, y) -> actualizar.run());
        nombre.textProperty().addListener((o, x, y) -> campoNombre.setError(null));
        comision.textProperty().addListener((o, x, y) -> campoComision.setError(null));
        if (!nueva) {
            if (r.tipo() == ComisionService.Tipo.META_TOTAL) {
                importeMeta.setCentavos(r.importeMetaCentavos());
            } else if (r.medida() == ComisionService.Medida.GRAMOS) {
                gramos.setGramos(r.cantidadMeta());
            } else if (r.unidad() != null) {
                cantidad.setText(Cantidades.aCaptura(antes.presentacionId() != null ? Unidad.PZA : r.unidad(), r.cantidadMeta()));
            }
            comision.setCentavos(r.comisionCentavos());
        }
        actualizar.run();
        VBox masOpciones = new VBox(10, soloFechas, bloqueFechas, enEquipo, bloqueEquipo, conTope, campoTope, soloLaMejor, ayudaMejor);
        Button verMas = Ui.masOpciones("Más opciones: fechas, en equipo, con tope", masOpciones,
                conFechas || enEquipo.isSelected() || conTope.isSelected() || soloLaMejor.isSelected());
        d.setContenido(Formulario.campo("Tipo", tipo), explicacion,
                Formulario.seccionSeparada("Condición", null, bloqueProducto, bloqueImporte, bloqueGanancia,
                        Formulario.fila(campoComision, Formulario.campo("Periodo", periodo)), ayudaPeriodo),
                Formulario.seccionSeparada("A quién aplica", null,
                        Formulario.fila(Formulario.campo("Empleado", empleado), Formulario.campo("Sucursal", sucursal)),
                        campoNombre, activa),
                verMas, masOpciones);
        BigDecimal[] revisada = new BigDecimal[1];
        Runnable guardar = () -> {
            LocalDate empieza = soloFechas.isSelected() ? valeDesde.getValue() : null;
            LocalDate termina = soloFechas.isSelected() ? valeHasta.getValue() : null;
            if (soloFechas.isSelected() && empieza == null && termina == null) {
                d.mostrarError("Elige desde o hasta qué día vale, o apaga «Vale solo en unas fechas».");
                return;
            }
            if (conTope.isSelected() && tope.centavosOCero() <= 0) {
                campoTope.setError("Escribe el tope o apágalo.");
                return;
            }
            boolean cuentaPresentacion = campoPresentacion.isVisible() && presentacion.getValue() != null
                    && presentacion.getValue().id() != null && (tipo.getValue() == ComisionService.Tipo.META_CANTIDAD
                    || tipo.getValue() == ComisionService.Tipo.POR_CANTIDAD);
            var extras = new ComisionService.Extras(cuentaPresentacion ? presentacion.getValue().id() : null,
                    cuentaPresentacion ? presentacion.getValue().nombre() : null, enEquipo.isSelected() ? reparto.getValue() : null,
                    conTope.isSelected() ? tope.centavosOCero() : 0, soloLaMejor.isSelected());
            if (tipo.getValue() == ComisionService.Tipo.POR_GANANCIA) {
                BigDecimal parte = porcentaje.getText() == null || porcentaje.getText().replaceAll("[.,\\s]", "").isEmpty() ? BigDecimal.ZERO
                        : new BigDecimal(porcentaje.getText().strip().replace(',', '.'));
                if (parte.signum() <= 0 || parte.compareTo(BigDecimal.valueOf(100)) > 0) {
                    campoPorcentaje.setError("Escribe un porcentaje mayor a 0 y hasta 100.");
                    return;
                }
                // 50 por 5: se iría la mitad de la ganancia en comisiones y se nota hasta el día de pagar.
                boolean cambio = nueva || r.porcentaje() == null || parte.compareTo(r.porcentaje()) != 0;
                if (cambio && parte.compareTo(MUCHA_COMISION) >= 0 && !parte.equals(revisada[0])) {
                    revisada[0] = parte;
                    d.mostrarError("¿Está bien el porcentaje? De cada $100.00 de ganancia, "
                            + Dinero.formatear(parte.movePointRight(2).longValue()) + " serían de comisión. Si es correcto, pulsa «"
                            + (nueva ? "Crear comisión" : "Guardar cambios") + "» otra vez.");
                    porcentaje.requestFocus();
                    return;
                }
                var k = categoria.getValue();
                String suNombre = nombre.getText() != null && !nombre.getText().isBlank() ? nombre.getText().strip()
                        : "Por ganancia: " + (k.id() == null ? "todos los productos" : k.nombre());
                var regla = ComisionService.Regla.porGanancia(nueva ? null : r.id(), nueva ? null : r.folio(), suNombre,
                        parte, k.id(), k.id() == null ? null : k.nombre(), periodo.getValue(), empleado.getValue().id(),
                        null, sucursal.getValue().id(), null, activa.isSelected()).conFechas(empieza, termina).con(extras);
                guardar(d, r, regla);
                return;
            }
            boolean valido = true;
            boolean todo = tipo.getValue() == ComisionService.Tipo.META_CANTIDAD && todoJunto.isSelected();
            ProductoCatalogo p = todo ? null : SelectorProducto.valor(producto);
            if (tipo.getValue() != ComisionService.Tipo.META_TOTAL && !todo && p == null) {
                campoProducto.setError(SelectorProducto.falta(producto));
                valido = false;
            }
            if (comision.centavosOCero() <= 0) {
                campoComision.setError("Escribe cuánto se paga.");
                valido = false;
            }
            if (!valido) {
                com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
            }
            BigDecimal meta = medida.getValue() == ComisionService.Medida.GRAMOS ? gramos.gramos().orElse(null)
                    : p == null ? null : Cantidades.desdeCaptura(cuentaPresentacion ? Unidad.PZA : p.unidad(), cantidad.getText()).orElse(null);
            // Sin nombre se le pone solo: «Meta de producto: Queso Oaxaca».
            String llamada = nombre.getText() != null && !nombre.getText().isBlank() ? nombre.getText().strip()
                    : todo ? "Kilos vendidos" : tipo.getValue().nombre() + (p == null || tipo.getValue() == ComisionService.Tipo.META_TOTAL ? ""
                    : ": " + p.nombre());
            var regla = new ComisionService.Regla(nueva ? null : r.id(), nueva ? null : r.folio(), llamada,
                    tipo.getValue(), medida.getValue(), p == null ? null : p.id(), p == null ? null : p.nombre(),
                    p == null ? null : p.unidad(), meta, importeMeta.centavosOCero(), comision.centavosOCero(),
                    periodo.getValue(), empleado.getValue().id(), null, sucursal.getValue().id(), null, activa.isSelected())
                    .conFechas(empieza, termina).con(extras);
            guardar(d, r, regla);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton(nueva ? "Crear comisión" : "Guardar cambios", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        // Lo único que hay que escribir va primero; el nombre se pone solo.
        d.setFocoInicial(nueva ? porcentaje : nombre);
        boolean apagada = !nueva && !r.activo();
        activa.setVisible(apagada);
        activa.setManaged(apagada);
        d.vigilarCambios(nombre, tipo, todoJunto, producto, medida, gramos, cantidad, importeMeta, comision, porcentaje, categoria, periodo, empleado,
                sucursal, activa, soloFechas, valeDesde, valeHasta, presentacion, enEquipo, reparto, conTope, tope, soloLaMejor);
        a.dialogos().mostrar(d);
    }
}
