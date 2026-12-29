package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.CategoriaGasto;
import com.cremerias.puntoventa.model.Gasto;
import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.model.TipoGasto;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.CampoDinero;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.Etiqueta;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.ResumenMetricas;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.TablaDatos.Accion;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Dinero;
import javafx.collections.FXCollections;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.stream.IntStream;

/** Gastos fijos y variables de cada sucursal (renta, servicios, nómina patronal, etc.). */
public class GastosPagina extends Pagina {

    private enum Tipo { TODOS, FIJOS, VARIABLES }

    private final Cargador carga = new Cargador();
    private BarraHerramientas barra;
    private Button repetir;
    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private ComboBox<Sucursal> sucursal;
    private final java.util.Map<String, String> nombres = new java.util.HashMap<>();
    private javafx.scene.control.TableColumn<Gasto, ?> columnaSucursal;
    private javafx.scene.control.TableColumn<Gasto, ?> columnaTipo;
    private ComboBox<YearMonth> mes;
    private Segmentado<Tipo> tipo;
    private Button nuevo;
    private TablaDatos<Gasto> tabla;
    private ResumenMetricas.Metrica metricaTotal;

    public GastosPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Gastos";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        nuevo = Ui.principal("Nuevo gasto", "mdi2p-plus");
        nuevo.setOnAction(e -> formulario(null));
        nuevo.setDisable(true);
        repetir = Ui.secundario("Fijos del mes pasado", "mdi2c-calendar-sync-outline");
        repetir.setOnAction(e -> repetirFijos());
        repetir.setDisable(true);
        repetir.setTooltip(new javafx.scene.control.Tooltip("Registra de una vez la renta, la luz y los demás gastos fijos del mes pasado"));
        VBox pagina = Ui.pagina("Gastos", "Gastos fijos y variables de cada sucursal. Se restan para calcular lo que ganaste.",
                repetir, nuevo);

        ResumenMetricas resumen = new ResumenMetricas();
        metricaTotal = resumen.agregar("Total del mes").principal();

        sucursal = new ComboBox<>();
        sucursal.setConverter(Combos.de(x -> x.id() == null ? x.nombre() : Formatos.sucursal(x)));
        sucursal.setPromptText("Elige la sucursal");
        sucursal.setAccessibleText("Sucursal");
        sucursal.setPrefWidth(BarraHerramientas.ANCHO_SUCURSAL);
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(sucursal);
        sucursal.valueProperty().addListener((o, x, y) -> cargar());
        mes = new ComboBox<>(FXCollections.observableArrayList(
                IntStream.rangeClosed(0, 11).mapToObj(i -> YearMonth.now().minusMonths(i)).toList()));
        mes.setValue(YearMonth.now());
        mes.setConverter(Combos.mes());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(mes);
        mes.setAccessibleText("Mes");
        mes.valueProperty().addListener((o, x, y) -> cargar());
        tipo = new Segmentado<Tipo>().opcion(Tipo.TODOS, "Todos").opcion(Tipo.FIJOS, "Fijos").opcion(Tipo.VARIABLES, "Variables");
        tipo.valorProperty().addListener((o, x, y) -> filtrar());

        barra = new BarraHerramientas();
        barra.agregar(sucursal);
        barra.agregar(mes);
        barra.buscador("Buscar gasto");
        barra.agregar(tipo);
        barra.setAlCambiar(this::filtrar);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(Gasto::id);
        tabla.fecha("Fecha", Gasto::fecha, Formatos.FECHA).ancho(116);
        tabla.dosLineas("Concepto", Gasto::concepto, Gasto::nota).flexible(220);
        columnaSucursal = tabla.texto("Sucursal", g -> nombres.getOrDefault(g.sucursalId(), "—")).ancho(240).columna();
        tabla.textoConIcono("Categoría", g -> g.categoria().nombre(), g -> icono(g.categoria())).ancho(200);
        columnaTipo = tabla.etiqueta("Tipo", Gasto::tipo, TipoGasto::nombre,
                t -> Etiqueta.Tono.NEUTRO).ancho(116).columna();
        tabla.dinero("Monto", Gasto::montoCentavos).ancho(130).clase("columna-fuerte");
        tabla.texto("Registró", Gasto::usuario).ancho(200);
        tabla.acciones(
                Accion.<Gasto>boton("mdi2p-pencil-outline", "Editar", this::formulario),
                Accion.<Gasto>boton("mdi2t-trash-can-outline", "Eliminar", this::eliminar).peligrosa());
        tabla.setVacio(new EstadoVacio("mdi2c-cash-minus", "No hay gastos en este mes.",
                "Registra la renta, los servicios y demás gastos para saber cuánto te queda.")
                .accion("Nuevo gasto", "mdi2p-plus", () -> formulario(null)));
        tabla.setSinResultados(EstadoVacio.sinResultados("No encontramos gastos con estos filtros.", () -> {
            tipo.setValor(Tipo.TODOS);
            barra.limpiar();
        }));
        tabla.setAlActivar(this::formulario);

        VBox panel = Ui.panelTabla(barra, tabla);
        pagina.getChildren().addAll(resumen, panel);
        return Ui.ajustable(pagina, panel, 300);
    }

    @Override
    public void alMostrar() {
        Cargador.ejecutar(() -> {
            var lugares = new java.util.ArrayList<>(a.admin().sucursales().listar());
            a.admin().sucursales().almacen().ifPresent(lugares::add); // el almacén también paga renta y luz
            return lugares;
        }, lista -> {
            nombres.clear();
            lista.forEach(s -> nombres.put(s.id(), s.nombre()));
            Sucursal actual = sucursal.getValue();
            lista.addFirst(TODAS);
            sucursal.setItems(FXCollections.observableArrayList(lista));
            Sucursal elegida = actual == null ? TODAS : lista.stream()
                    .filter(s -> java.util.Objects.equals(s.id(), actual.id())).findFirst().orElse(TODAS);
            if (sucursal.getValue() == elegida) {
                cargar();
            } else {
                sucursal.setValue(elegida);
            }
        }, e -> tabla.error("No se pudieron cargar las sucursales.", AdminContexto.mensaje(e), this::alMostrar));
    }

    private void cargar() {
        nuevo.setDisable(sucursal.getValue() == null);
        repetir.setDisable(sucursal.getValue() == null);
        Sucursal s = sucursal.getValue();
        YearMonth m = mes.getValue();
        if (s == null || m == null) {
            return;
        }
        // Con todas las tiendas hace falta el lugar: fijo o variable ya se elige arriba.
        columnaSucursal.setVisible(s.id() == null);
        columnaTipo.setVisible(s.id() != null);
        tabla.cargando("Cargando gastos…");
        carga.cargar(() -> a.admin().gastos().listar(a.usuario(), s.id(), m), lista -> {
            tabla.setDatos(lista);
            long fijos = lista.stream().filter(g -> g.tipo() == TipoGasto.FIJO).mapToLong(Gasto::montoCentavos).sum();
            long variables = lista.stream().filter(g -> g.tipo() == TipoGasto.VARIABLE).mapToLong(Gasto::montoCentavos).sum();
            String periodo = Combos.mes().toString(m) + " · " + s.nombre();
            metricaTotal.setValor(Dinero.formatear(fijos + variables)).setContexto("Fijos " + Dinero.formatear(fijos) + " · Variables "
                    + Dinero.formatear(variables) + " · " + periodo);
            filtrar();
        }, e -> tabla.error("No se pudieron cargar los gastos.", AdminContexto.mensaje(e), this::cargar));
    }

    private void filtrar() {
        String t = barra.busqueda();
        Tipo ti = tipo.getValor();
        tabla.setFiltro(g -> Texto.contiene(t, g.concepto(), g.categoria().nombre(), g.nota())
                && (ti == Tipo.TODOS || (ti == Tipo.FIJOS) == (g.tipo() == TipoGasto.FIJO)));
        long suma = tabla.visibles().stream().mapToLong(Gasto::montoCentavos).sum();
        barra.exportar(tabla, "Gastos");        barra.setResultados((tabla.mostrados() == tabla.total() ? "" : Texto.numero(tabla.mostrados()) + " de ")
                + Texto.plural(tabla.total(), "gasto", "gastos")
                + (tabla.mostrados() == tabla.total() ? "" : " · " + Dinero.formatear(suma)));
    }

    /** Los gastos fijos del mes pasado que faltan en este, para registrarlos de un clic (se puede quitar alguno). */
    /** Lo que normalmente es cada categoría: la renta y los seguros se pagan igual cada mes; la luz cambia. */
    static TipoGasto tipoPara(CategoriaGasto c) {
        return switch (c) {
            case RENTA, INTERNET, SEGURO_LOCAL, IMSS_INFONAVIT, IMPUESTO_NOMINA -> TipoGasto.FIJO;
            default -> TipoGasto.VARIABLE;
        };
    }

    private void repetirFijos() {
        Sucursal s = sucursal.getValue();
        YearMonth m = mes.getValue();
        if (s == null || m == null) {
            return;
        }
        Cargador.ejecutar(() -> java.util.stream.Stream.concat(a.admin().gastos().fijosPorRepetir(a.usuario(), s.id(), m).stream(),
                a.admin().gastos().salteados(a.usuario(), s.id(), m).stream()).toList(), fijos -> {
            String nombreMes = m.getMonth().getDisplayName(java.time.format.TextStyle.FULL, new java.util.Locale("es", "MX"));
            if (fijos.isEmpty()) {
                a.avisos().info("No hay gastos fijos del mes pasado que falten en " + nombreMes + ".");
                return;
            }
            DialogoPagosFijos.abrir(a, fijos.stream().map(g -> new com.cremerias.puntoventa.service.admin.ReportesService
                    .PagoPendiente(g, nombres.getOrDefault(g.sucursalId(), "")))
                    .toList(), m, this::cargar);
        }, e -> a.avisos().error(AdminContexto.mensaje(e)));
    }

    /** Sin preguntar: el aviso trae «Deshacer» y queda en el historial. */
    private void eliminar(Gasto g) {
        a.enFondoConDeshacer("Gasto eliminado: " + g.concepto(),
                () -> a.admin().gastos().eliminar(g, a.usuario()), this::cargar,
                "Gasto recuperado: " + g.concepto(), () -> a.admin().gastos().restaurar(g, a.usuario()));
    }

    /** Lo último que se usó al registrar: el siguiente gasto nuevo arranca igual (se capturan por tandas). */
    /** Dentro del mes que se está viendo: con la de hoy, el gasto de un mes pasado se guardaría en otro. */
    static LocalDate fechaPara(YearMonth visto, LocalDate ultima, LocalDate hoy) {
        LocalDate propuesta = ultima != null ? ultima : hoy;
        if (visto == null || YearMonth.from(propuesta).equals(visto)) {
            return propuesta;
        }
        return YearMonth.from(hoy).equals(visto) ? hoy : visto.atEndOfMonth();
    }

    private LocalDate ultimaFecha;
    /** Se pulsó «Registrar y agregar otro»: los recibos de una tanda son del mismo día aunque se vea otro mes. */
    private boolean seguido;
    private CategoriaGasto ultimaCategoria;
    private TipoGasto ultimoTipo;
    private Sucursal ultimaSucursal;

    private void formulario(Gasto g) {
        boolean nuevoGasto = g == null;
        Sucursal s = sucursal.getValue();
        if (s == null) {
            return;
        }
        // Viendo todas, el gasto nuevo pregunta de cuál es; al corregir se queda en la suya.
        boolean preguntar = nuevoGasto && s.id() == null;
        ComboBox<Sucursal> donde = new ComboBox<>(FXCollections.observableArrayList(
                sucursal.getItems().stream().filter(x -> x.id() != null && x.activo()).toList()));
        donde.setConverter(Combos.sucursal());
        com.cremerias.puntoventa.ui.componentes.TeclearEnLista.en(donde);
        donde.setPromptText("Elige de cuál es");
        donde.setMaxWidth(Double.MAX_VALUE);
        donde.setValue(!preguntar ? null : donde.getItems().size() == 1 ? donde.getItems().getFirst()
                : ultimaSucursal == null ? null : donde.getItems().stream()
                        .filter(x -> x.id().equals(ultimaSucursal.id())).findFirst().orElse(null));
        Formulario.Campo campoDonde = Formulario.campo("Sucursal", donde);
        campoDonde.setVisible(preguntar);
        campoDonde.setManaged(preguntar);
        java.util.function.Supplier<String> suya = () -> !nuevoGasto ? g.sucursalId() : !preguntar ? s.id()
                : donde.getValue() == null ? null : donde.getValue().id();
        Dialogo d = new Dialogo(nuevoGasto ? "Nuevo gasto" : "Editar gasto", preguntar ? null
                : nuevoGasto ? Formatos.sucursal(s) : nombres.get(g.sucursalId()), "mdi2c-cash-minus",
                Dialogo.Tono.ACENTO);
        d.setPrefWidth(560);
        DatePicker fecha = new DatePicker(nuevoGasto && seguido && ultimaFecha != null ? ultimaFecha : nuevoGasto ? fechaPara(mes.getValue(), ultimaFecha, LocalDate.now())
                : g.fecha().atZone(ZoneId.systemDefault()).toLocalDate());
        fecha.setEditable(false);
        ComboBox<CategoriaGasto> categoria = new ComboBox<>(FXCollections.observableArrayList(CategoriaGasto.values()));
        javafx.util.Callback<javafx.scene.control.ListView<CategoriaGasto>, javafx.scene.control.ListCell<CategoriaGasto>> celdas =
                l -> new javafx.scene.control.ListCell<>() {
                    @Override
                    protected void updateItem(CategoriaGasto c, boolean vacio) {
                        super.updateItem(c, vacio);
                        setText(vacio || c == null ? null : c.nombre());
                        setGraphic(vacio || c == null ? null : new org.kordamp.ikonli.javafx.FontIcon(icono(c)));
                        setGraphicTextGap(8);
                    }
                };
        categoria.setCellFactory(celdas);
        categoria.setButtonCell(celdas.call(null));
        categoria.setValue(nuevoGasto ? (ultimaCategoria != null ? ultimaCategoria : CategoriaGasto.RENTA) : g.categoria());
        Segmentado<TipoGasto> tipoGasto = new Segmentado<TipoGasto>()
                .opcion(TipoGasto.FIJO, "Fijo").opcion(TipoGasto.VARIABLE, "Variable");
        tipoGasto.setValor(nuevoGasto ? (ultimoTipo != null ? ultimoTipo : TipoGasto.FIJO) : g.tipo());
        TextField concepto = new TextField(nuevoGasto ? "" : g.concepto());
        concepto.setPromptText("Ej. Renta de octubre");
        CampoDinero monto = new CampoDinero().normal();
        monto.setPromptText("0.00");
        if (!nuevoGasto) {
            monto.setCentavos(g.montoCentavos());
        }
        TextField nota = new TextField(nuevoGasto || g.nota() == null ? "" : g.nota());
        Formulario.Campo campoConcepto = Formulario.campo("Concepto", concepto);
        Formulario.Campo campoMonto = Formulario.campo("Monto", monto);
        Formulario.Campo campoTipo = Formulario.campo("Tipo", tipoGasto)
                .ayuda("Se elige solo con la categoría. Fijo: se paga igual cada mes (renta). Variable: cambia (luz).");
        concepto.textProperty().addListener((o, x, y) -> campoConcepto.setError(null));
        monto.textProperty().addListener((o, x, y) -> campoMonto.setError(null));
        // En uno nuevo lo decide la categoría; solo se pregunta al corregir o en gastos indirectos, que pueden ser de los dos.
        campoTipo.visibleProperty().bind(categoria.valueProperty().map(c -> !nuevoGasto || c == CategoriaGasto.INDIRECTOS));
        campoTipo.managedProperty().bind(campoTipo.visibleProperty());
        if (nuevoGasto) {
            // Menos que escribir: la categoría ya dice si es fijo y el concepto sale solo («Renta de diciembre»).
            String[] puesto = {null};
            Runnable proponer = () -> {
                CategoriaGasto c = categoria.getValue();
                if (c == null) {
                    return;
                }
                tipoGasto.setValor(tipoPara(c));
                LocalDate dia = fecha.getValue() == null ? LocalDate.now() : fecha.getValue();
                String propuesto = c.nombre() + " de " + dia.getMonth().getDisplayName(java.time.format.TextStyle.FULL,
                        java.util.Locale.forLanguageTag("es-MX"));
                String actual = concepto.getText() == null ? "" : concepto.getText();
                if (actual.isBlank() || actual.equals(puesto[0])) {
                    concepto.setText(propuesto);
                    puesto[0] = propuesto;
                }
                if (suya.get() == null) {
                    campoMonto.ayuda("");
                    return;
                }
                var ultimo = a.admin().gastos().listar(a.usuario(), suya.get(), java.time.YearMonth.from(dia).minusMonths(1))
                        .stream().filter(x -> x.categoria() == c && x.montoCentavos() > 0)
                        .max(java.util.Comparator.comparing(x -> x.fecha() == null ? Instant.EPOCH : x.fecha()));
                campoMonto.ayuda(ultimo.map(x -> "El mes pasado fue de " + Dinero.formatear(x.montoCentavos()) + ".")
                        .orElse(""));
            };
            categoria.valueProperty().addListener((o, x, y) -> proponer.run());
            fecha.valueProperty().addListener((o, x, y) -> proponer.run());
            donde.valueProperty().addListener((o, x, y) -> {
                campoDonde.setError(null);
                proponer.run();
            });
            proponer.run();
        }
        d.setContenido(campoDonde, Formulario.fila(Formulario.campo("Fecha", fecha), Formulario.campo("Categoría", categoria)),
                campoTipo, campoConcepto, campoMonto, Formulario.opcional("Nota", nota));
        boolean[] duplicadoAvisado = {false};
        java.util.function.Consumer<Boolean> guardarYSeguir = otro -> {
            boolean valido = true;
            if (suya.get() == null) {
                campoDonde.setError("Elige de qué sucursal es.");
                valido = false;
            }
            if (concepto.getText() == null || concepto.getText().isBlank()) {
                campoConcepto.setError("Escribe el concepto del gasto.");
                valido = false;
            }
            if (monto.centavosOCero() <= 0) {
                campoMonto.setError("Escribe un monto mayor a cero.");
                valido = false;
            }
            if (!valido) {
                com.cremerias.puntoventa.ui.componentes.Formulario.irAlPrimerError(d);
                return;
            }
            if (nuevoGasto && !duplicadoAvisado[0]) {
                // Error común: registrar dos veces el mismo gasto (la renta, la luz). Se avisa una vez.
                java.time.LocalDate dia = fecha.getValue() == null ? java.time.LocalDate.now() : fecha.getValue();
                String buscado = Texto.normalizar(concepto.getText());
                long importe = monto.centavosOCero();
                var igual = a.admin().gastos().listar(a.usuario(), suya.get(), java.time.YearMonth.from(dia)).stream()
                        .filter(x -> x.montoCentavos() == importe && Texto.normalizar(x.concepto()).equals(buscado))
                        .findFirst();
                if (igual.isPresent()) {
                    duplicadoAvisado[0] = true;
                    d.mostrarError("Este mes ya hay un gasto «" + igual.get().concepto().strip() + "» de "
                            + Dinero.formatear(importe) + " (folio " + igual.get().folio() + "). Si es otro distinto, "
                            + "pulsa «Registrar gasto» otra vez.");
                    return;
                }
                // Un cero de más: mucho más que el último gasto de la misma categoría (este mes o el pasado).
                java.time.YearMonth mes = java.time.YearMonth.from(dia);
                var anteriores = new java.util.ArrayList<>(a.admin().gastos().listar(a.usuario(), suya.get(), mes));
                anteriores.addAll(a.admin().gastos().listar(a.usuario(), suya.get(), mes.minusMonths(1)));
                var parecido = anteriores.stream().filter(x -> x.categoria() == categoria.getValue() && x.montoCentavos() > 0)
                        .max(java.util.Comparator.comparing(x -> x.fecha() == null ? Instant.EPOCH : x.fecha()));
                if (parecido.isPresent() && importe >= parecido.get().montoCentavos() * 5) {
                    duplicadoAvisado[0] = true;
                    d.mostrarError("¿Está bien el monto? Pusiste " + Dinero.formatear(importe) + " y el último gasto de "
                            + categoria.getValue().nombre().toLowerCase() + " fue de "
                            + Dinero.formatear(parecido.get().montoCentavos()) + ". Si es correcto, pulsa «Registrar gasto» otra vez.");
                    campoMonto.setError(null);
                    return;
                }
            }
            Instant instante = fecha.getValue() == null ? null : fecha.getValue().atStartOfDay(ZoneId.systemDefault()).toInstant();
            Gasto aGuardar = new Gasto(nuevoGasto ? null : g.id(), nuevoGasto ? null : g.folio(), suya.get(), instante,
                    categoria.getValue(), tipoGasto.getValor(), concepto.getText(), monto.centavosOCero(),
                    nota.getText().isBlank() ? null : nota.getText(), nuevoGasto ? null : g.usuarioId(),
                    nuevoGasto ? null : g.usuario());
            if (nuevoGasto) {
                ultimaFecha = fecha.getValue();
                ultimaCategoria = categoria.getValue();
                ultimoTipo = tipoGasto.getValor();
                ultimaSucursal = donde.getValue() == null ? ultimaSucursal : donde.getValue();
            }
            a.guardar(d, (nuevoGasto ? "Gasto registrado: " : "Gasto actualizado: ") + concepto.getText().strip(),
                    () -> a.admin().gastos().guardar(aGuardar, a.usuario()), () -> {
                        cargar();
                        if (otro) {
                            seguido = true;
                            formulario(null);
                            seguido = false;
                        }
                    });
        };
        Runnable guardar = () -> guardarYSeguir.accept(false);
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        if (nuevoGasto) {
            d.agregarBoton("Registrar y agregar otro", "mdi2p-plus", () -> guardarYSeguir.accept(true), "");
        }
        d.agregarBoton(nuevoGasto ? "Registrar gasto" : "Guardar cambios", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        // Con el concepto ya puesto solo falta el monto.
        d.setFocoInicial(preguntar && donde.getValue() == null ? donde : nuevoGasto && !concepto.getText().isBlank() ? monto : concepto);
        d.vigilarCambios(donde, fecha, categoria, tipoGasto, concepto, monto, nota);
        a.dialogos().mostrar(d);
    }

    /** Ícono de cada categoría de gasto, para reconocerla sin leer. */
    static String icono(CategoriaGasto c) {
        return switch (c) {
            case RENTA -> "mdi2h-home-city-outline";
            case ELECTRICIDAD -> "mdi2f-flash-outline";
            case INTERNET -> "mdi2w-wifi";
            case SEGURO_LOCAL -> "mdi2s-shield-check-outline";
            case IMSS_INFONAVIT -> "mdi2h-hospital-box-outline";
            case IMPUESTO_NOMINA -> "mdi2b-bank-outline";
            case TRANSPORTE -> "mdi2t-truck-outline";
            case PUBLICIDAD -> "mdi2b-bullhorn-outline";
            case INDIRECTOS -> "mdi2d-dots-horizontal-circle-outline";
        };
    }
}
