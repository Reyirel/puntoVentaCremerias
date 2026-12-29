package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Sucursal;
import com.cremerias.puntoventa.repository.BitacoraRepository;
import com.cremerias.puntoventa.repository.HistorialRepository.Grupo;
import com.cremerias.puntoventa.repository.HistorialRepository.Llevaba;
import com.cremerias.puntoventa.repository.HistorialRepository.Suceso;
import com.cremerias.puntoventa.service.admin.BitacoraService;
import com.cremerias.puntoventa.ui.Fuentes;
import com.cremerias.puntoventa.ui.componentes.BarraHerramientas;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Diseno;
import com.cremerias.puntoventa.ui.componentes.EstadoVacio;
import com.cremerias.puntoventa.ui.componentes.MaestroDetalle;
import com.cremerias.puntoventa.ui.componentes.PanelDetalle;
import com.cremerias.puntoventa.ui.componentes.Pestanas;
import com.cremerias.puntoventa.ui.componentes.TablaDatos;
import com.cremerias.puntoventa.ui.componentes.Texto;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Todo lo que pasó en el sistema: ventas, mercancía, precios, personas y dinero. Al tocar un renglón se ve quién fue,
 * desde qué caja, qué productos llevaba y, si fue un cambio, qué decía antes.
 */
public class HistorialPagina extends Pagina {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("EEE d MMM", Formatos.ES);
    private static final DateTimeFormatter DIA_Y_ANIO = DateTimeFormatter.ofPattern("d MMM yyyy", Formatos.ES);
    private static final DateTimeFormatter COMPLETA = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM yyyy, HH:mm:ss", Formatos.ES);
    private static final DateTimeFormatter PARA_EXCEL = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final int LIMITE = 2000;
    private static final int MAS_COSAS = 10;
    private static final Sucursal TODAS = new Sucursal(null, "", "Todas las sucursales", null, null, true, false);

    private final Cargador carga = new Cargador();
    private final Cargador cargaSucursales = new Cargador();
    private final Cargador cargaDetalle = new Cargador();
    private final PauseTransition espera = new PauseTransition(Duration.millis(350));
    private final Map<ToggleButton, Grupo> grupos = new LinkedHashMap<>();
    private Pestanas pestanas;
    private BarraHerramientas barra;
    private DatePicker desde;
    private DatePicker hasta;
    private ComboBox<Sucursal> sucursal;
    private TablaDatos<Suceso> tabla;
    private PanelDetalle detalle;
    private MaestroDetalle maestro;

    public HistorialPagina(AdminContexto a) {
        super(a);
    }

    @Override
    public String titulo() {
        return "Historial";
    }

    @Override
    public TextField busqueda() {
        return barra.campoBusqueda();
    }

    @Override
    protected Node construir() {
        VBox pagina = Ui.pagina("Historial", "Todo lo que pasó: quién, cuándo y desde dónde. Toca un renglón para ver sus detalles.");

        // De qué fue, a la vista: antes era una lista de casi cuarenta opciones.
        pestanas = new Pestanas();
        pestanas.agregar("Todo");
        for (Grupo g : Grupo.values()) {
            grupos.put(pestanas.agregar(g.nombre()), g);
        }
        pestanas.seleccionProperty().addListener((o, x, y) -> {
            if (maestro != null && maestro.estaAbierto()) {
                maestro.cerrar(); // lo abierto era de la otra pestaña
            }
            cargar();
        });

        desde = new DatePicker(LocalDate.now().minusDays(6));
        hasta = new DatePicker(LocalDate.now());
        for (DatePicker p : List.of(desde, hasta)) {
            p.setEditable(false);
            p.setPrefWidth(150);
            p.valueProperty().addListener((o, x, y) -> cargar());
        }
        Label del = new Label("Del");
        Label al = new Label("al");
        del.getStyleClass().add("etiqueta-filtro");
        al.getStyleClass().add("etiqueta-filtro");
        HBox periodo = com.cremerias.puntoventa.ui.componentes.AtajosPeriodo.fila(del, desde, al, hasta);
        periodo.setAlignment(Pos.CENTER_LEFT);

        barra = new BarraHerramientas();
        barra.buscador("Persona, folio o producto");
        barra.agregar(periodo);
        sucursal = barra.filtro("Sucursal", new ComboBox<>(FXCollections.observableArrayList(TODAS)), TODAS,
                s -> s.id() == null ? s.nombre() : Formatos.sucursal(s));
        sucursal.setValue(TODAS);
        // La búsqueda consulta la base: espera a que se termine de escribir.
        espera.setOnFinished(e -> cargar());
        barra.setAlCambiar(espera::playFromStart);

        tabla = new TablaDatos<>(Diseno.Densidad.NORMAL);
        tabla.setClave(Suceso::id);
        tabla.dosLineas("Cuándo", s -> dia(s.fecha()), s -> HORA.format(local(s.fecha()))).ancho(112).minimo(104)
                .exportar(s -> PARA_EXCEL.format(local(s.fecha()))).columna()
                .setSortable(false); // ya viene de lo más nuevo a lo más viejo; por nombre de día no tendría sentido
        tabla.nodo("Qué pasó", HistorialPagina::quePaso).ancho(250).minimo(214)
                .exportar(s -> s.titulo() + (s.folio() == null ? "" : " · " + s.folio()));
        tabla.textoLargo("Detalle", Suceso::detalle).flexible(280);
        tabla.dosLineas("Quién", Suceso::usuario, Suceso::lugar).ancho(210).minimo(184);
        tabla.setVacio(new EstadoVacio("mdi2h-history", "No pasó nada de esto en estas fechas.",
                "Elige más días u otra pestaña."));
        tabla.setSinResultados(new EstadoVacio("mdi2h-history", "No pasó nada de esto en estas fechas.", null));
        tabla.setAlActivar(s -> {
            mostrarDetalle(s);
            maestro.abrir();
        });
        tabla.seleccionadoProperty().addListener((o, x, s) -> {
            if (s != null && maestro.estaAbierto()) {
                mostrarDetalle(s);
            }
        });
        barra.exportar(tabla, "Historial");

        detalle = new PanelDetalle();
        maestro = new MaestroDetalle(Ui.panelTabla(barra, tabla), detalle, 700);
        maestro.setAlCerrar(() -> tabla.tabla().requestFocus());
        pagina.getChildren().addAll(pestanas, maestro);
        return Ui.ajustable(pagina, maestro, 320);
    }

    @Override
    public void alMostrar() {
        cargaSucursales.cargar(() -> a.admin().sucursales().listar(), lista -> {
            List<Sucursal> opciones = new ArrayList<>(List.of(TODAS));
            opciones.addAll(lista);
            Sucursal elegida = sucursal.getValue();
            if (!opciones.equals(sucursal.getItems())) {
                sucursal.setItems(FXCollections.observableArrayList(opciones));
                sucursal.setValue(elegida != null && opciones.contains(elegida) ? elegida : TODAS);
            }
        }, e -> {
            // Sin la lista se ve todo; el filtro se llena la próxima vez que se abra.
        });
        cargar();
    }

    private void cargar() {
        LocalDate d = desde.getValue();
        LocalDate h = hasta.getValue();
        if (tabla == null || d == null || h == null) {
            return;
        }
        if (d.isAfter(h)) {
            a.avisos().advertencia("Revisa las fechas: la primera es después de la segunda.");
            return;
        }
        Grupo grupo = pestanas.seleccionProperty().get() instanceof ToggleButton b ? grupos.get(b) : null;
        String lugar = sucursal.getValue() == null ? null : sucursal.getValue().id();
        String texto = barra.campoBusqueda().getText();
        tabla.cargando("Buscando en el historial…");
        carga.cargar(() -> a.admin().bitacora().todo(d, h, texto, grupo, lugar, LIMITE), lista -> {
            tabla.setDatos(lista);
            barra.setResultados(lista.size() >= LIMITE ? "Las 2,000 más nuevas" : Texto.plural(lista.size(), "acción", "acciones"));
            if (maestro.estaAbierto() && tabla.seleccionado() != null) {
                mostrarDetalle(tabla.seleccionado());
            }
        }, e -> tabla.error("No se pudo consultar el historial.", AdminContexto.mensaje(e), this::cargar));
    }

    private static LocalDateTime local(Instant instante) {
        return LocalDateTime.ofInstant(instante, ZoneId.systemDefault());
    }

    /** «Hoy», «Ayer», «sáb 26 dic» o, si ya fue otro año, «26 dic 2025». */
    static String dia(Instant instante) {
        LocalDate fecha = local(instante).toLocalDate();
        LocalDate hoy = LocalDate.now();
        return fecha.equals(hoy) ? "Hoy" : fecha.equals(hoy.minusDays(1)) ? "Ayer"
                : (fecha.getYear() == hoy.getYear() ? DIA : DIA_Y_ANIO).format(fecha).replace(".", "");
    }

    private static String icono(Suceso s) {
        return switch (s.codigo()) {
            case "VENTA" -> "mdi2s-shopping-outline";
            case "VENTA_RUTA" -> "mdi2t-truck-outline";
            case "VENTA_CANCELADA" -> "mdi2c-close-circle-outline";
            case "ENTRO", "ACCESO_AUTORIZADO" -> "mdi2l-login";
            case "SALIO" -> "mdi2l-logout";
            case "NO_ENTRO", "ACCESO_BLOQUEADO", "ACCESO_RECHAZADO" -> "mdi2l-lock-outline";
            default -> s.grupo().icono();
        };
    }

    private static Node quePaso(Suceso s) {
        Label titulo = new Label(s.titulo());
        titulo.getStyleClass().add("celda-principal");
        VBox textos = new VBox(1, titulo);
        textos.setAlignment(Pos.CENTER_LEFT);
        textos.setMinWidth(0);
        HBox.setHgrow(textos, Priority.ALWAYS);
        if (s.folio() != null) {
            Label folio = new Label(s.folio());
            folio.getStyleClass().add("celda-secundaria");
            textos.getChildren().add(folio);
        }
        HBox fila = new HBox(new FontIcon(icono(s)), textos);
        fila.getStyleClass().add("suceso");
        if (s.malo()) {
            fila.getStyleClass().add("peligro");
        }
        return fila;
    }

    // ------------------------------------------------------------------ detalle

    private void mostrarDetalle(Suceso s) {
        detalle.setTitulo(s.titulo(), Texto.capitalizar(COMPLETA.format(local(s.fecha()))));
        detalle.setEtiquetas();
        detalle.setAcciones();
        List<Node> fijos = new ArrayList<>();
        if (!s.detalle().isBlank()) {
            fijos.add(PanelDetalle.seccion("Qué pasó", parrafo(s.detalle())));
        }
        List<Node> quien = new ArrayList<>(List.of(PanelDetalle.dato("Persona", s.usuario()), PanelDetalle.dato("Lugar", s.lugar())));
        if (s.caja() != null && !s.caja().isBlank()) {
            quien.add(PanelDetalle.dato("Computadora", s.caja()));
        }
        if (s.folio() != null) {
            quien.add(PanelDetalle.dato("Folio", s.folio()));
        }
        fijos.add(PanelDetalle.seccion("Quién y desde dónde", quien.toArray(Node[]::new)));
        // Lo técnico queda guardado: solo sirve cuando ayuda alguien de soporte.
        javafx.scene.control.TitledPane soporte = new javafx.scene.control.TitledPane("Datos para soporte", new VBox(8,
                campo("Tabla", s.entidad()), campo("Registro", s.entidadId()), campo("Acción", s.id())));
        soporte.setExpanded(false);
        soporte.getStyleClass().add("panel-soporte");
        soporte.setAnimated(false);
        pintar(fijos, List.of(PanelDetalle.seccion("Más detalles", Ui.texto("Buscando…", "texto-secundario"))), soporte);
        cargaDetalle.cargar(() -> a.admin().bitacora().detalle(s), x -> pintar(fijos, masDetalles(s, x), soporte),
                e -> pintar(fijos, List.of(PanelDetalle.seccion("Más detalles",
                        Ui.texto("No se pudieron consultar.", "texto-secundario"))), soporte));
    }

    private void pintar(List<Node> fijos, List<Node> mas, Node soporte) {
        List<Node> todo = new ArrayList<>(fijos);
        todo.addAll(mas);
        todo.add(soporte);
        detalle.setContenido(todo.toArray(Node[]::new));
    }

    private static List<Node> masDetalles(Suceso s, BitacoraService.Detalle x) {
        List<Node> secciones = new ArrayList<>();
        List<String> cambios = queCambio(x.antes(), s.detalle());
        if (!cambios.isEmpty()) {
            secciones.add(PanelDetalle.seccion("Qué cambió", PanelDetalle.dato("Antes", cambios.get(0)),
                    PanelDetalle.dato("Ahora", cambios.get(1))));
        }
        if (!x.llevaba().isEmpty()) {
            secciones.add(PanelDetalle.seccion("Productos (" + x.llevaba().size() + ")",
                    PanelDetalle.lista(x.llevaba().stream().map(HistorialPagina::producto).toList())));
        }
        List<Node> otras = x.despues().stream().filter(r -> !s.id().endsWith(":" + r.id())).limit(MAS_COSAS)
                .map(HistorialPagina::renglon).toList();
        if (!otras.isEmpty()) {
            secciones.add(PanelDetalle.seccion("Qué más le pasó", new VBox(10, otras.toArray(Node[]::new))));
        }
        return secciones;
    }

    /**
     * Lo que dejó de decir y lo que dice ahora, de dos descripciones hechas de partes («Crema · 1 presentación · 350 g»).
     *
     * @return antes y ahora; vacío si no hablan de lo mismo o no cambió nada de lo que se anota
     */
    static List<String> queCambio(String antes, String ahora) {
        if (antes == null || ahora == null) {
            return List.of();
        }
        List<String> viejas = Arrays.asList(antes.split(" · "));
        List<String> nuevas = Arrays.asList(ahora.split(" · "));
        if (viejas.size() < 2 || nuevas.size() < 2 || viejas.stream().noneMatch(nuevas::contains)) {
            return List.of();
        }
        String quitadas = String.join(" · ", viejas.stream().filter(p -> !nuevas.contains(p)).toList());
        String puestas = String.join(" · ", nuevas.stream().filter(p -> !viejas.contains(p)).toList());
        return quitadas.isEmpty() && puestas.isEmpty() ? List.of()
                : List.of(quitadas.isEmpty() ? "No lo decía" : quitadas, puestas.isEmpty() ? "Se quitó" : puestas);
    }

    private static Node producto(Llevaba p) {
        return PanelDetalle.filaLista(p.producto(), p.importe() == null ? null : Cantidades.formatear(p.unidad(), p.cantidad()),
                p.importe() == null ? Cantidades.formatear(p.unidad(), p.cantidad()) : Dinero.formatear(p.importe()), null);
    }

    private static Label parrafo(String texto) {
        Label l = new Label(texto);
        l.setWrapText(true);
        l.getStyleClass().add("dialogo-texto");
        return l;
    }

    /** «Hace cuánto y quién» arriba; abajo, qué pasó. */
    private static Node renglon(BitacoraRepository.Registro r) {
        Label que = new Label(r.accion().descripcion() + ": " + r.descripcion());
        que.setWrapText(true);
        return new VBox(1, Ui.texto(Formatos.fechaHora(r.fecha()) + " · " + r.usuario(), "texto-secundario"), que);
    }

    /** Valor seleccionable para copiarlo (ids). */
    private static Node campo(String etiqueta, String valor) {
        TextField t = new TextField(valor == null ? "—" : valor);
        t.setEditable(false);
        t.getStyleClass().addAll("campo-solo-lectura", "texto-id");
        Fuentes.deAnchoFijo(t);
        t.setAccessibleText(etiqueta);
        Label l = new Label(etiqueta);
        l.getStyleClass().add("dato-etiqueta");
        return new VBox(4, l, t);
    }
}
