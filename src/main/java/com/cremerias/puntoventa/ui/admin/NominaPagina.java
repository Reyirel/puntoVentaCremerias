package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Nomina;
import com.cremerias.puntoventa.model.Rol;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.Usuario;
import com.cremerias.puntoventa.service.admin.AsistenciaService;
import com.cremerias.puntoventa.service.admin.NominaService;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** Sueldo y comida de cada empleado por semana, por sucursal. */
public class NominaPagina extends Pagina {

    private static final DateTimeFormatter SEMANA = DateTimeFormatter.ofPattern("d MMM yyyy", Formatos.ES);

    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private final Cargador carga = new Cargador();
    private java.util.Map<String, String> nombres = java.util.Map.of();
    private TablaDatos<Nomina>.Columna<String> columnaSucursal;
    private BarraHerramientas barra;
    private ComboBox<Sucursal> sucursal;
    private ComboBox<YearMonth> mes;
    private Button capturar;
    private Button semanaCompleta;
    private Button pagarTodo;
    private TablaDatos<Nomina> tabla;
    private ResumenMetricas.Metrica metricaTotal;
    private ResumenMetricas.Metrica metricaFalta;
    private ResumenMetricas.Metrica metricaSalario;
    private ResumenMetricas.Metrica metricaComida;

    public NominaPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Nómina";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        capturar = Ui.boton("Solo un empleado", "mdi2a-account-outline");
        capturar.setOnAction(e -> formulario(null));
        capturar.setDisable(true);
        semanaCompleta = Ui.principal("Capturar la semana", "mdi2t-table-edit");
        semanaCompleta.setTooltip(new javafx.scene.control.Tooltip(
                "Cada sucursal en una sola pantalla, con lo de su semana anterior ya escrito; al guardar sigue la que falta"));
        semanaCompleta.setOnAction(e -> semanaCompleta());
        semanaCompleta.setDisable(true);
        VBox pagina = Ui.pagina("Nómina", "Sueldo y comida de cada empleado por semana (de lunes a domingo).",
                capturar, semanaCompleta);

        ResumenMetricas resumen = new ResumenMetricas();
        metricaTotal = resumen.agregar("Total del mes").principal();
        metricaFalta = resumen.agregar("Falta pagar");
        metricaSalario = resumen.agregar("Sueldos");
        metricaComida = resumen.agregar("Comida");

        sucursal = new ComboBox<>();
        sucursal.setConverter(Combos.de(x -> x.id() == null ? x.nombre() : Formatos.sucursal(x)));
        sucursal.setPrefWidth(BarraHerramientas.ANCHO_SUCURSAL);
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.setPromptText("Elige la sucursal");
        sucursal.setAccessibleText("Sucursal");
        sucursal.valueProperty().addListener((o, x, y) -> cargar());
        mes = new ComboBox<>(FXCollections.observableArrayList(
                IntStream.rangeClosed(0, 11).mapToObj(i -> YearMonth.now().minusMonths(i)).toList()));
        mes.setValue(mesDeLaSemana(LocalDate.now()));
        mes.setConverter(Combos.mes());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(mes);
        mes.setAccessibleText("Mes");
        mes.valueProperty().addListener((o, x, y) -> cargar());

        barra = new BarraHerramientas();
        barra.agregar(sucursal);
        barra.agregar(mes);
        barra.buscador("Buscar empleado");
        barra.setAlCambiar(this::filtrar);
        pagarTodo = Ui.boton("Marcar todo pagado", "mdi2c-cash-check");
        pagarTodo.setTooltip(new javafx.scene.control.Tooltip("Las semanas por pagar que ves en la lista. Lo pagado ya no se puede cambiar."));
        pagarTodo.setOnAction(e -> pagar(porPagar()));
        pagarTodo.setDisable(true);
        barra.agregarDerecha(pagarTodo);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(n -> n.sucursalId() + "/" + n.usuarioId() + "/" + n.semanaInicio());
        tabla.texto("Empleado", Nomina::usuario).flexible(200);
        columnaSucursal = tabla.texto("Sucursal", n -> nombres.getOrDefault(n.sucursalId(), "")).ancho(180);
        tabla.formato("Semana del", Nomina::semanaInicio, (n, v) -> SEMANA.format(v)).ancho(150).minimo(108);
        tabla.dinero("Sueldo", Nomina::salarioCentavos).ancho(116);
        tabla.dinero("Comida", Nomina::comidaCentavos).ancho(110);
        tabla.dinero("Total", Nomina::total).ancho(116).clase("columna-fuerte");
        tabla.etiqueta("Estado", n -> n.pagada() ? 1 : 0, v -> v == 1 ? "Pagada" : "Por pagar",
                v -> v == 1 ? Etiqueta.Tono.EXITO : Etiqueta.Tono.AVISO).ancho(116);
        tabla.acciones(Accion.<Nomina>boton("mdi2c-cash-check", "Ya pagué", n -> pagar(List.of(n))).si(n -> !n.pagada()),
                Accion.<Nomina>boton("mdi2p-pencil-outline", "Editar", this::formulario).si(n -> !n.pagada()),
                Accion.<Nomina>boton("mdi2u-undo", "Quitar pagado", this::quitarPagado).si(Nomina::pagada));
        tabla.setVacio(sinCapturar());
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos a ese empleado en la nómina del mes.", barra::limpiar));
        tabla.setAlActivar(n -> {
            if (n.pagada()) {
                a.avisos().info("Esa semana ya está pagada. Para corregirla, primero usa «Quitar pagado».");
            } else {
                formulario(n);
            }
        });

        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(resumen, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    @Override
    public void alMostrar() {
        Cargador.ejecutar(() -> a.admin().sucursales().listar(), lista -> {
            Sucursal actual = sucursal.getValue();
            nombres = lista.stream().collect(java.util.stream.Collectors.toMap(Sucursal::id, Sucursal::nombre));
            List<Sucursal> opciones = new java.util.ArrayList<>(lista);
            if (lista.size() > 1) {
                opciones.addFirst(TODAS);
            }
            sucursal.setItems(FXCollections.observableArrayList(opciones));
            Sucursal elegida = opciones.stream().filter(s -> actual != null && java.util.Objects.equals(s.id(), actual.id()))
                    .findFirst().orElse(opciones.isEmpty() ? null : opciones.getFirst());
            if (sucursal.getValue() == elegida) {
                cargar();
            } else {
                sucursal.setValue(elegida);
            }
        }, e -> tabla.error("No se pudieron cargar las sucursales.", AdminContexto.mensaje(e), this::alMostrar));
    }

    private EstadoVacio sinCapturar() {
        return new EstadoVacio("mdi2a-account-cash-outline", "No hay nómina capturada en este mes.",
                "Captura el sueldo y la comida de todos los empleados de la semana, en una sola pantalla.")
                .accion("Capturar la semana", "mdi2t-table-edit", this::semanaCompleta);
    }

    private void cargar() {
        capturar.setDisable(sucursal.getValue() == null);
        semanaCompleta.setDisable(sucursal.getValue() == null);
        Sucursal s = sucursal.getValue();
        YearMonth m = mes.getValue();
        if (s == null || m == null) {
            if (s == null) {
                tabla.setVacio(new EstadoVacio("mdi2s-storefront-outline", "Primero crea una sucursal.",
                        "Se da de alta en «Sucursales»; después se captura el sueldo de su gente."));
                tabla.setDatos(List.of());
            }
            return;
        }
        tabla.setVacio(sinCapturar()); // pudo quedarse diciendo «Primero crea una sucursal»
        columnaSucursal.columna().setVisible(s.id() == null);
        tabla.cargando("Cargando nómina…");
        carga.cargar(() -> a.admin().nomina().listar(a.usuario(), s.id(), m), lista -> {
            // Lo que falta pagar, arriba.
            tabla.setDatos(lista.stream().sorted(java.util.Comparator.comparing((Nomina n) -> n.pagada() || n.total() <= 0)).toList());
            long salario = lista.stream().mapToLong(Nomina::salarioCentavos).sum();
            long comida = lista.stream().mapToLong(Nomina::comidaCentavos).sum();
            long empleados = lista.stream().map(Nomina::usuarioId).distinct().count();
            metricaTotal.setValor(Dinero.formatear(salario + comida))
                    .setContexto(Texto.plural(empleados, "empleado", "empleados"));
            List<Nomina> faltan = lista.stream().filter(n -> !n.pagada() && n.total() > 0).toList();
            metricaFalta.setValor(Dinero.formatear(faltan.stream().mapToLong(Nomina::total).sum()))
                    .setContexto(!lista.isEmpty() && faltan.isEmpty() ? "Todo pagado" : s.id() != null || faltan.isEmpty() ? null
                            : "En " + Texto.plural(faltan.stream().map(Nomina::sucursalId).distinct().count(), "sucursal", "sucursales"))
                    .setTono(faltan.isEmpty() ? Etiqueta.Tono.NEUTRO : Etiqueta.Tono.AVISO);
            metricaSalario.setValor(Dinero.formatear(salario)).setContexto(null);
            metricaComida.setValor(Dinero.formatear(comida)).setContexto(null);
            filtrar();
        }, e -> tabla.error("No se pudo cargar la nómina.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        tabla.setFiltro(n -> Texto.contiene(t, n.usuario(), nombres.get(n.sucursalId())));
        pagarTodo.setDisable(porPagar().isEmpty());
        barra.exportar(tabla, "Nómina");
        barra.setResultados(tabla.cuantos("registro", "registros")
                + (t.isBlank() ? "" : " · " + Dinero.formatear(tabla.visibles().stream().mapToLong(Nomina::total).sum())));
    }

    /** Lo que se ve en la lista, falta pagar y ya empezó. */
    private List<Nomina> porPagar() {
        return tabla.visibles().stream().filter(n -> !n.pagada() && n.total() > 0
                && !n.semanaInicio().isAfter(LocalDate.now())).toList();
    }

    /** Sin preguntar: el aviso dice cuánto fue y trae «Deshacer». */
    private void pagar(List<Nomina> semanas) {
        String cuanto = Dinero.formatear(semanas.stream().mapToLong(Nomina::total).sum());
        String que = semanas.size() == 1 ? semanas.getFirst().usuario() : Texto.plural(semanas.size(), "semana", "semanas");
        a.enFondoConDeshacer("Pagado: " + que + ", " + cuanto, () -> a.admin().nomina().pagar(a.usuario(), semanas), this::cargar,
                "Vuelve a estar por pagar: " + que, () -> a.admin().nomina().quitarPagado(a.usuario(), semanas));
    }

    private void quitarPagado(Nomina n) {
        com.cremerias.puntoventa.ui.componentes.DialogoConfirmacion.mostrar(a.dialogos(), "¿Quitar el pago de " + n.usuario() + "?",
                "Sus " + Dinero.formatear(n.total()) + " vuelven a salir como por pagar. Úsalo solo si lo marcaste por error.",
                "Quitar pagado", false, () -> a.enFondo("Ya se puede corregir la semana de " + n.usuario() + ".",
                        () -> a.admin().nomina().quitarPagado(a.usuario(), List.of(n)), this::cargar));
    }

    private List<Usuario> empleadosDeSucursal(String sucursalId) {
        return a.admin().usuarios().listar().stream()
                .map(f -> f.usuario())
                .filter(u -> u.rol() != Rol.ADMINISTRADOR && u.sucursalId() != null
                        && (sucursalId == null || sucursalId.equals(u.sucursalId())))
                .toList();
    }

    private void formulario(Nomina n) {
        boolean nueva = n == null;
        Sucursal s = sucursal.getValue();
        if (s == null) {
            return;
        }
        // Viendo todas, la sucursal es la de cada empleado.
        java.util.function.Function<Usuario, String> lugar = u -> !nueva ? n.sucursalId() : s.id() != null ? s.id() : u.sucursalId();
        List<Usuario> empleados = new java.util.ArrayList<>(empleadosDeSucursal(nueva ? s.id() : n.sucursalId()));
        if (!nueva && empleados.stream().noneMatch(u -> u.id().equals(n.usuarioId()))) {
            // Ya cambió de sucursal: su pago de aquí también se puede corregir.
            a.admin().usuarios().listar().stream().map(f -> f.usuario()).filter(u -> u.id().equals(n.usuarioId()))
                    .findFirst().ifPresent(empleados::add);
        }
        List<LocalDate> semanas = NominaService.semanasDelMes(mes.getValue());

        Dialogo d = new Dialogo(nueva ? "Nómina de un empleado" : "Editar nómina",
                nueva ? s.id() == null ? s.nombre() : Formatos.sucursal(s) : nombres.getOrDefault(n.sucursalId(), ""), "mdi2a-account-cash-outline",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        ComboBox<Usuario> empleado = new ComboBox<>(FXCollections.observableArrayList(empleados));
        empleado.setConverter(Combos.de(u -> u.nombreCompleto() + (nueva && s.id() == null
                ? " · " + nombres.getOrDefault(u.sucursalId(), "") : "")));
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(empleado);
        ComboBox<LocalDate> semana = new ComboBox<>(FXCollections.observableArrayList(semanas));
        semana.setConverter(Combos.de(f -> "Semana del " + SEMANA.format(f)));
        CampoDinero salario = new CampoDinero().normal();
        CampoDinero comida = new CampoDinero().normal();
        Label total = new Label("$0.00");
        Formulario.Campo campoEmpleado = Formulario.campo("Empleado", empleado);
        Label existente = Ui.texto("", "campo-ayuda");
        existente.managedProperty().bind(existente.visibleProperty());
        existente.setVisible(false);

        Runnable sumar = () -> total.setText(Dinero.formatear(salario.centavosOCero() + comida.centavosOCero()));
        salario.textProperty().addListener((o, x, y) -> sumar.run());
        comida.textProperty().addListener((o, x, y) -> sumar.run());

        Runnable precargar = () -> {
            Usuario u = empleado.getValue();
            LocalDate sem = semana.getValue();
            if (u == null || sem == null) {
                return;
            }
            Optional<Nomina> ya = a.admin().nomina().capturada(a.usuario(), lugar.apply(u), u.id(), sem);
            poner(salario, ya.map(Nomina::salarioCentavos).orElse(0L));
            poner(comida, ya.map(Nomina::comidaCentavos).orElse(0L));
            boolean pagada = ya.isPresent() && ya.get().pagada();
            salario.setDisable(pagada);
            comida.setDisable(pagada);
            existente.setText(pagada ? "Esa semana ya está pagada y no se cambia."
                    : ya.isPresent() ? "Esa semana ya estaba capturada: al guardar se reemplaza." : "");
            existente.setVisible(ya.isPresent());
        };

        if (nueva) {
            empleado.valueProperty().addListener((o, x, y) -> {
                campoEmpleado.setError(null);
                precargar.run();
            });
            semana.valueProperty().addListener((o, x, y) -> precargar.run());
            if (!empleados.isEmpty()) {
                empleado.setValue(empleados.getFirst());
            }
            if (!semanas.isEmpty()) {
                semana.setValue(semanaDeHoy(semanas));
            }
        } else {
            empleados.stream().filter(u -> u.id().equals(n.usuarioId())).findFirst().ifPresent(empleado::setValue);
            semana.setValue(n.semanaInicio());
            empleado.setDisable(true);
            semana.setDisable(true);
            salario.setCentavos(n.salarioCentavos());
            comida.setCentavos(n.comidaCentavos());
        }
        sumar.run();
        if (empleados.isEmpty()) {
            campoEmpleado.setError("Esta sucursal no tiene empleados: dalos de alta en Usuarios y horarios.");
        }
        d.setContenido(Formulario.fila(campoEmpleado, Formulario.campo("Semana", semana)), existente,
                Formulario.fila(Formulario.campo("Sueldo", salario), Formulario.campo("Comida", comida)),
                Formulario.resumen("Total de la semana", total));

        String[] revisado = {null};
        Runnable guardar = () -> {
            Usuario u = empleado.getValue();
            LocalDate sem = semana.getValue();
            if (u == null) {
                campoEmpleado.setError("Elige al empleado.");
                return;
            }
            long sal = salario.centavosOCero();
            long com = comida.centavosOCero();
            if (nueva && sal + com == 0) {
                d.mostrarError("Escribe el sueldo o la comida.");
                return;
            }
            Optional<String> raro = a.admin().nomina().sueldoRaro(a.usuario(), lugar.apply(u), u, sem, sal);
            if (raro.isPresent() && !(u.id() + sal).equals(revisado[0])) {
                revisado[0] = u.id() + sal;
                d.mostrarError(raro.get() + " Si es correcto, pulsa «Guardar» otra vez.");
                salario.requestFocus();
                return;
            }
            a.guardar(d, (nueva ? "Nómina capturada: " : "Nómina actualizada: ") + u.nombreCompleto(),
                    () -> a.admin().nomina().guardar(a.usuario(), lugar.apply(u), u.id(), sem, sal, com), this::cargar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(salario);
        d.vigilarCambios(empleado, semana, salario, comida);
        a.dialogos().mostrar(d);
    }

    /** La semana en la que estamos; en un mes pasado, la última, y en uno que no llega, la primera. */
    /** El mes donde empezó esta semana: el viernes 2 se paga la semana del lunes 29, no una que no ha empezado. */
    static YearMonth mesDeLaSemana(LocalDate hoy) {
        return YearMonth.from(hoy.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)));
    }

    private static LocalDate semanaDeHoy(List<LocalDate> semanas) {
        LocalDate hoy = LocalDate.now();
        return semanas.stream().filter(f -> !f.isAfter(hoy)).reduce((x, y) -> y).orElse(semanas.getFirst());
    }

    /**
     * La semana de todos los empleados de la sucursal en una sola pantalla. Cada renglón viene con lo
     * ya capturado esa semana o, si no hay, con lo de su semana anterior: casi siempre solo se revisa
     * y se guarda. Lo que dejes en blanco no se guarda.
     */
    private void semanaCompleta() {
        Sucursal s = sucursal.getValue();
        if (s == null) {
            return;
        }
        if (s.id() != null) {
            semanaCompleta(s, null, 0);
            return;
        }
        LocalDate sem = semanaDeHoy(NominaService.semanasDelMes(mes.getValue()));
        sinCapturar(sem, faltan -> {
            if (faltan.isEmpty()) {
                a.avisos().info("Ya está capturada la semana del " + SEMANA.format(sem) + " en todas las sucursales. "
                        + "Para otra semana o para corregir, elige la sucursal.");
            } else {
                semanaCompleta(faltan.getFirst(), sem, faltan.size() - 1);
            }
        });
    }

    /** Las sucursales con empleados a las que no se les ha capturado nada de esa semana. */
    private void sinCapturar(LocalDate sem, java.util.function.Consumer<List<Sucursal>> alSaber) {
        List<Sucursal> lugares = sucursal.getItems().stream().filter(x -> x.id() != null).toList();
        Cargador.ejecutar(() -> lugares.stream().filter(Sucursal::activo).filter(x -> {
            List<Usuario> suyos = empleadosDeSucursal(x.id()).stream().filter(Usuario::activo).toList();
            return !suyos.isEmpty() && suyos.stream().noneMatch(u ->
                    a.admin().nomina().capturada(a.usuario(), x.id(), u.id(), sem).isPresent());
        }).toList(), alSaber::accept, e -> a.avisos().error("No se pudo ver qué sucursales faltan: " + AdminContexto.mensaje(e)));
    }

    /** Al guardar una tienda sigue la que falta: de corrido si se están viendo todas, o se ofrece si se eligió una. */
    private void siguiente(LocalDate sem) {
        sinCapturar(sem, faltan -> {
            if (faltan.isEmpty()) {
                return;
            }
            Sucursal x = faltan.getFirst();
            if (sucursal.getValue() == null || sucursal.getValue().id() == null) {
                semanaCompleta(x, sem, faltan.size() - 1);
            } else {
                a.avisos().conAccion("Falta la semana de " + x.nombre() + ".", "Capturarla", () -> {
                    sucursal.setValue(x);
                    semanaCompleta(x, sem, faltan.size() - 1);
                });
            }
        });
    }

    /** @param despues cuántas sucursales faltan después de esta */
    private void semanaCompleta(Sucursal s, LocalDate propuesta, int despues) {
        List<Usuario> empleados = empleadosDeSucursal(s.id()).stream().filter(Usuario::activo).toList();
        List<LocalDate> semanas = NominaService.semanasDelMes(mes.getValue());
        Dialogo d = new Dialogo("Capturar la semana", Formatos.sucursal(s) + (despues == 0 ? ""
                : (despues == 1 ? " · después falta " : " · después faltan ") + Texto.plural(despues, "sucursal", "sucursales")), "mdi2t-table-edit", Dialogo.Tono.ACENTO);
        d.setPrefWidth(800);
        if (empleados.isEmpty() || semanas.isEmpty()) {
            d.setContenido(Ui.texto("Esta sucursal no tiene empleados activos: dalos de alta en Usuarios y horarios.", "campo-ayuda"));
            d.agregarBoton("Cerrar", null, d::cerrar);
            d.setAlCancelar(d::cerrar);
            a.dialogos().mostrar(d);
            return;
        }
        ComboBox<LocalDate> semana = new ComboBox<>(FXCollections.observableArrayList(semanas));
        semana.setConverter(Combos.de(f -> "Semana del " + SEMANA.format(f)));
        semana.setValue(propuesta != null && semanas.contains(propuesta) ? propuesta : semanaDeHoy(semanas));

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane(12, 8);
        for (double ancho : new double[]{180, 124, 116, 84, 164}) {
            javafx.scene.layout.ColumnConstraints col = new javafx.scene.layout.ColumnConstraints();
            col.setPrefWidth(ancho);
            col.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            grid.getColumnConstraints().add(col);
        }
        grid.getColumnConstraints().getFirst().setMinWidth(150);
        grid.getColumnConstraints().getFirst().setHgrow(javafx.scene.layout.Priority.ALWAYS);
        String[] titulos = {"Empleado", "Sueldo", "Comida", "Total", ""};
        for (int i = 0; i < titulos.length; i++) {
            grid.add(Ui.texto(titulos[i], "grid-surtido-encabezado"), i, 0);
        }
        java.util.Map<Usuario, CampoDinero[]> campos = new java.util.LinkedHashMap<>();
        java.util.Map<Usuario, DiasDeLaSemana> dias = new java.util.HashMap<>();
        Label totalSemana = new Label("$0.00");
        Runnable sumarTodo = () -> totalSemana.setText(Dinero.formatear(campos.values().stream()
                .mapToLong(c -> c[0].centavosOCero() + c[1].centavosOCero()).sum()));
        int r = 1;
        for (Usuario u : empleados) {
            CampoDinero sal = new CampoDinero().normal();
            CampoDinero com = new CampoDinero().normal();
            sal.setAccessibleText("Sueldo de " + u.nombreCompleto());
            com.setAccessibleText("Comida de " + u.nombreCompleto());
            Label total = new Label();
            Runnable sumar = () -> {
                total.setText(Dinero.formatear(sal.centavosOCero() + com.centavosOCero()));
                sumarTodo.run();
            };
            sal.textProperty().addListener((o, x, y) -> sumar.run());
            com.textProperty().addListener((o, x, y) -> sumar.run());
            Label nombre = Ui.texto(u.nombreCompleto(), "celda-principal");
            Label rol = Ui.texto(u.rol() == Rol.SUPERVISOR ? "Supervisor" : "Cajero", "celda-secundaria");
            DiasDeLaSemana susDias = new DiasDeLaSemana(sal);
            grid.addRow(r++, new VBox(1, nombre, rol, susDias.texto), sal, com, total, susDias.descontar);
            dias.put(u, susDias);
            campos.put(u, new CampoDinero[]{sal, com});
        }
        Label origen = Ui.texto("", "campo-ayuda");
        origen.setWrapText(true);
        boolean[] precargando = {false};
        java.util.Set<String> capturados = new java.util.HashSet<>();
        java.util.Set<String> pagados = new java.util.HashSet<>();
        Runnable precargar = () -> {
            LocalDate sem = semana.getValue();
            if (sem == null) {
                return;
            }
            precargando[0] = true;
            java.util.Map<LocalDate, java.util.Map<String, AsistenciaService.Persona>> entradas = new java.util.HashMap<>();
            java.util.function.BiFunction<LocalDate, String, AsistenciaService.Persona> deLaSemana = (lunes, id) ->
                    entradas.computeIfAbsent(lunes, k -> a.admin().asistencia().personas(a.usuario(), s.id(), k, k.plusDays(6))
                            .stream().collect(java.util.stream.Collectors.toMap(AsistenciaService.Persona::usuarioId, p -> p)))
                            .get(id);
            capturados.clear();
            pagados.clear();
            int yaCapturados = 0;
            int copiados = 0;
            for (var e : campos.entrySet()) {
                Optional<Nomina> ya = a.admin().nomina().capturada(a.usuario(), s.id(), e.getKey().id(), sem);
                String id = e.getKey().id();
                Optional<Nomina> base = ya.isPresent() ? ya : a.admin().nomina().propuesta(a.usuario(), s.id(), id, sem,
                        lunes -> deLaSemana.apply(lunes, id) != null && deLaSemana.apply(lunes, id).faltas() > 0);
                boolean pagada = ya.isPresent() && ya.get().pagada();
                e.getValue()[0].setDisable(pagada);
                e.getValue()[1].setDisable(pagada);
                if (pagada) {
                    pagados.add(id);
                } else if (ya.isPresent()) {
                    yaCapturados++;
                    capturados.add(id);
                } else if (base.isPresent()) {
                    copiados++;
                }
                // En blanco si nunca se le ha pagado: un 0 escrito estorba al teclear.
                poner(e.getValue()[0], base.map(Nomina::salarioCentavos).orElse(0L));
                poner(e.getValue()[1], base.map(Nomina::comidaCentavos).orElse(0L));
                dias.get(e.getKey()).poner(deLaSemana.apply(sem, id), ya.isPresent());
            }
            String texto = (pagados.isEmpty() ? "" : Texto.plural(pagados.size(), "empleado ya está pagado y no se cambia. ",
                    "empleados ya están pagados y no se cambian. ")) + (yaCapturados > 0 ? Texto.plural(yaCapturados, "empleado ya estaba capturado", "empleados ya estaban capturados")
                    + " (al guardar se reemplaza). " : "")
                    + (copiados > 0 ? Texto.plural(copiados, "renglón viene", "renglones vienen")
                    + " con su último sueldo completo: corrige lo que cambió. " : "")
                    + "Lo que dejes en blanco no se guarda.";
            origen.setText(texto);
            precargando[0] = false;
        };
        // Con algo ya escrito no se cambia de semana: lo reemplazaba sin avisar.
        campos.values().forEach(c -> List.of(c[0], c[1]).forEach(campo -> campo.textProperty().addListener((o, x, y) -> {
            if (!precargando[0]) {
                if (!semana.isDisabled()) {
                    semana.setDisable(true);
                    origen.setText(origen.getText() + " Para ver otra semana, primero guarda o cancela esta.");
                }
            }
        })));
        semana.valueProperty().addListener((o, x, y) -> precargar.run());
        precargar.run();
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(Math.min(360, 62.0 * empleados.size() + 40));
        d.setContenido(Formulario.campo("Semana", semana), origen, scroll, Formulario.resumen("Total de la semana", totalSemana));

        java.util.Set<String> revisados = new java.util.HashSet<>();
        Runnable guardar = () -> {
            LocalDate sem = semana.getValue();
            // A quien ya estaba capturado y se dejó en blanco se le guarda en cero: si no, seguiría contando.
            var aGuardar = campos.entrySet().stream().filter(e -> !pagados.contains(e.getKey().id()))
                    .filter(e -> e.getValue()[0].centavosOCero() + e.getValue()[1].centavosOCero() > 0
                            || capturados.contains(e.getKey().id())).toList();
            if (aGuardar.isEmpty()) {
                d.mostrarError(pagados.size() == campos.size() ? "Esta semana ya está pagada para todos."
                        : "Escribe el sueldo o la comida de al menos un empleado.");
                return;
            }
            for (var e : aGuardar) {
                long sal = e.getValue()[0].centavosOCero();
                Optional<String> raro = a.admin().nomina().sueldoRaro(a.usuario(), s.id(), e.getKey(), sem, sal);
                if (raro.isPresent() && revisados.add(e.getKey().id() + sal)) {
                    d.mostrarError(raro.get() + " Si es correcto, pulsa «Guardar la semana» otra vez.");
                    e.getValue()[0].requestFocus();
                    return;
                }
            }
            a.guardar(d, "Nómina de la semana guardada: " + Texto.plural(aGuardar.size(), "empleado", "empleados"), () -> a.ctx().todoJunto(() -> {
                for (var e : aGuardar) {
                    a.admin().nomina().guardar(a.usuario(), s.id(), e.getKey().id(), sem,
                            e.getValue()[0].centavosOCero(), e.getValue()[1].centavosOCero());
                }
                return null;
            }), () -> {
                cargar();
                siguiente(sem);
            });
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar la semana", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        campos.values().stream().filter(c -> !c[0].isDisabled()).findFirst().ifPresent(c -> d.setFocoInicial(c[0]));
        d.vigilarCambios(semana, grid);
        a.dialogos().mostrar(d);
    }

    /**
     * Lo que trabajó en la semana, junto a su sueldo. Las faltas no se descuentan solas: pudo ser un permiso, una
     * incapacidad o que otra persona dejó abierta su sesión. Quien paga decide.
     */
    private static final class DiasDeLaSemana {

        private final Label texto = Ui.texto("", "celda-secundaria");
        private final Button descontar = Ui.secundario("", null);
        private final CampoDinero sueldo;
        private int tocaban;
        private int faltas;
        /** El sueldo sin descuento, mientras está descontado. */
        private Long completo;

        DiasDeLaSemana(CampoDinero sueldo) {
            this.sueldo = sueldo;
            texto.managedProperty().bind(texto.visibleProperty());
            descontar.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            descontar.setOnAction(e -> alternar());
            sueldo.textProperty().addListener((o, x, y) -> descontar.setDisable(completo == null && sueldo.centavosOCero() == 0));
        }

        void poner(AsistenciaService.Persona p, boolean yaPagada) {
            tocaban = p == null ? 0 : p.diasDeTrabajo();
            faltas = p == null ? 0 : p.faltas();
            completo = null;
            texto.setVisible(p != null && (p.vino() > 0 || faltas > 0));
            texto.setText(p == null ? "" : "Vino " + Texto.plural(p.vino(), "día", "días")
                    + (faltas == 0 ? "" : " · faltó " + faltas + " de " + tocaban));
            // Lo que ya se pagó pudo guardarse con el descuento hecho: no se descuenta dos veces.
            descontar.setVisible(faltas > 0 && !yaPagada);
            descontar.setDisable(sueldo.centavosOCero() == 0);
            rotular();
        }

        private void alternar() {
            if (completo == null) {
                completo = sueldo.centavosOCero();
                sueldo.setCentavos(AsistenciaService.sinFaltas(completo, tocaban, faltas));
            } else {
                long antes = completo;
                completo = null;
                sueldo.setCentavos(antes);
            }
            rotular();
        }

        private void rotular() {
            descontar.setText(completo != null ? "Pagar completo"
                    : "Descontar " + Texto.plural(faltas, "falta", "faltas"));
        }
    }

    private static void poner(CampoDinero campo, long centavos) {
        if (centavos == 0) {
            campo.clear();
        } else {
            campo.setCentavos(centavos);
        }
    }
}
