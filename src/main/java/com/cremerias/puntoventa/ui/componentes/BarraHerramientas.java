package com.cremerias.puntoventa.ui.componentes;

import atlantafx.base.controls.CustomTextField;
import javafx.beans.Observable;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Barra de búsqueda y filtros de una tabla. Los filtros frecuentes quedan a la vista; los demás
 * van en «Más filtros». El que está quitando algo se ve pintado; solo los que quedan escondidos en «Más filtros»
 * se dicen además con una etiqueta. «Limpiar» los quita todos (también lo usa el estado «sin resultados»).
 */
public class BarraHerramientas extends VBox {

    /** Un filtro que la barra sabe describir y limpiar. */
    private record Filtro(String nombre, BooleanSupplier activo, Supplier<String> valor, Runnable limpiar,
                          boolean adicional) {
    }

    private final HBox principal = new HBox(8);
    private final FlowPane izquierda = new FlowPane(8, 8);
    private final HBox derecha = new HBox(12);
    private final FlowPane adicionales = new FlowPane();
    private final FlowPane activos = new FlowPane();
    private final Label resultados = new Label();
    private String total = "";
    private static final java.time.format.DateTimeFormatter DIA = java.time.format.DateTimeFormatter.ofPattern("d/MM/yyyy");
    /** Controles sueltos (fechas, sucursal…) que dicen de qué es la tabla. */
    private final List<Node> contexto = new ArrayList<>();
    private final List<Filtro> filtros = new ArrayList<>();
    private final Label contadorAdicionales = new Label();
    private ToggleButton masFiltros;
    private final Button limpiarTodo = new Button("Limpiar");
    private CustomTextField buscador;
    private Runnable alCambiar = () -> { };
    private Runnable alEscanear = () -> { };
    private boolean limpiando;
    private Button botonExportar;
    private TablaDatos<?> tablaExportar;
    private String nombreExportar = "tabla";

    public BarraHerramientas() {
        getStyleClass().add("barra-herramientas");
        setSpacing(0);
        izquierda.setAlignment(Pos.CENTER_LEFT);
        izquierda.setPrefWrapLength(320);
        derecha.setAlignment(Pos.CENTER_RIGHT);
        derecha.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(izquierda, Priority.ALWAYS);
        // Si los filtros ocupan dos renglones, lo de la derecha se queda a la altura del primero.
        principal.setAlignment(Pos.TOP_LEFT);
        derecha.setMinHeight(36);
        principal.setFillHeight(false);
        principal.getChildren().addAll(izquierda, derecha);

        resultados.getStyleClass().add("texto-resultados");
        resultados.setMinWidth(Region.USE_PREF_SIZE);
        // Vacío no aparta lugar: Excel y PDF quedan en la orilla, como en las demás pantallas.
        resultados.managedProperty().bind(resultados.textProperty().isNotEmpty());
        derecha.getChildren().add(resultados);

        adicionales.getStyleClass().add("filtros-adicionales");
        adicionales.setHgap(12);
        adicionales.setVgap(8);
        adicionales.managedProperty().bind(adicionales.visibleProperty());
        adicionales.setVisible(false);

        activos.getStyleClass().add("filtros-activos");
        activos.setHgap(6);
        activos.setVgap(6);
        activos.managedProperty().bind(activos.visibleProperty());
        activos.setVisible(false);

        limpiarTodo.getStyleClass().addAll("flat", "accent", "small");
        limpiarTodo.setMinWidth(Region.USE_PREF_SIZE);
        limpiarTodo.setMinHeight(36);
        limpiarTodo.setAccessibleText("Limpiar filtros");
        limpiarTodo.setTooltip(new Tooltip("Quita los filtros y enseña todo otra vez"));
        limpiarTodo.setOnAction(e -> limpiar());

        getChildren().addAll(principal, adicionales, activos);
        // Con el detalle abierto la barra queda angosta: el total baja a su propio renglón en vez de cortarse.
        setMinWidth(0);
        widthProperty().addListener((o, a, b) -> acomodar());
        derecha.widthProperty().addListener((o, a, b) -> acomodar());
        izquierda.heightProperty().addListener((o, a, b) -> javafx.application.Platform.runLater(this::acomodar));
        resultados.textProperty().addListener((o, a, b) -> javafx.application.Platform.runLater(this::acomodar));
    }

    private static final double MINIMO_BUSCADOR = 170;
    private double anchoBuscador;

    /** Si por poco no caben los filtros en un renglón, cede el buscador: dos renglones quitan lugar a la lista. */
    private void ajustarBuscador() {
        if (buscador == null || getWidth() <= 0) {
            return;
        }
        double libre = getWidth() - snappedLeftInset() - snappedRightInset() - 2
                - (principal.getChildren().contains(derecha) ? derecha.prefWidth(-1) + principal.getSpacing() : 0);
        double otros = izquierda.getChildren().stream().filter(n -> n != buscador && n.isManaged())
                .mapToDouble(n -> n.prefWidth(-1) + izquierda.getHgap()).sum();
        double cabe = libre - otros;
        double ancho = cabe >= MINIMO_BUSCADOR ? Math.min(anchoBuscador, Math.floor(cabe)) : anchoBuscador;
        if (ancho != buscador.getPrefWidth()) {
            buscador.setPrefWidth(ancho);
            // Encogido, el texto de ayuda salía cortado: se queda en «Buscar» y completo al pasar el cursor.
            boolean cabeLaAyuda = ancho >= anchoBuscador;
            buscador.setPromptText(cabeLaAyuda ? buscador.getAccessibleText() : "Buscar");
            buscador.setTooltip(cabeLaAyuda ? null : new Tooltip(buscador.getAccessibleText()));
        }
    }

    private void acomodar() {
        if (getWidth() <= 0) {
            return;
        }
        ponerDerecha();
        ajustarBuscador();
    }

    private void ponerDerecha() {
        boolean abajo = getWidth() - snappedLeftInset() - snappedRightInset() - derecha.prefWidth(-1)
                < izquierda.minWidth(-1) + principal.getSpacing();
        if (abajo == getChildren().contains(derecha)) {
            return;
        }
        if (abajo) {
            principal.getChildren().remove(derecha);
            getChildren().add(1, derecha);
            VBox.setMargin(derecha, new javafx.geometry.Insets(8, 0, 0, 0));
        } else {
            getChildren().remove(derecha);
            principal.getChildren().add(derecha);
        }
    }

    /** Se llama cada vez que cambia la búsqueda o algún filtro. */
    public void setAlCambiar(Runnable accion) {
        this.alCambiar = accion;
    }

    /** Campo de búsqueda con lupa y botón para borrar. Esc lo limpia. */
    public CustomTextField buscador(String ayuda) {
        buscador = new CustomTextField();
        buscador.setPromptText(ayuda);
        // Si el texto de ayuda no cabe, el lector de pantalla lo dice completo.
        buscador.setAccessibleText(ayuda);
        buscador.getStyleClass().add("campo-busqueda-admin");
        buscador.setLeft(new FontIcon("mdi2m-magnify"));
        Button borrar = new Button(null, new FontIcon("mdi2c-close"));
        borrar.getStyleClass().addAll("flat", "boton-icono", "boton-limpiar-busqueda");
        borrar.setFocusTraversable(false);
        borrar.setAccessibleText("Borrar búsqueda");
        borrar.setTooltip(new Tooltip("Borrar búsqueda (Esc)"));
        borrar.setOnAction(e -> buscador.clear());
        borrar.visibleProperty().bind(buscador.textProperty().isNotEmpty());
        borrar.setPrefSize(26, 26);
        borrar.setMinSize(26, 26);
        borrar.setMaxSize(26, 26);
        buscador.setRight(borrar);
        buscador.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE && !buscador.getText().isEmpty()) {
                buscador.clear();
                e.consume();
            }
        });
        buscador.textProperty().addListener((o, a, b) -> cambio());
        alEscanear(buscador, codigo -> {
            alEscanear.run();
            return false;
        });
        // Que los filtros quepan en un renglón: así se ven más filas de la tabla.
        int largo = ayuda == null ? 0 : ayuda.length();
        anchoBuscador = Math.max(220, Math.min(340, 96 + largo * 7.4));
        buscador.setPrefWidth(anchoBuscador);
        buscador.setMinWidth(MINIMO_BUSCADOR);
        izquierda.getChildren().addFirst(buscador);
        filtros.add(new Filtro("Búsqueda", () -> !buscador.getText().isBlank(), () -> buscador.getText().strip(),
                buscador::clear, false));
        return buscador;
    }

    /**
     * Escanear otro producto sin borrar el anterior: se busca solo el nuevo, no los dos códigos pegados.
     *
     * @param alLeer recibe el código; si regresa verdadero, el Enter del lector ya no hace nada más
     */
    public static void alEscanear(TextField campo, java.util.function.Predicate<String> alLeer) {
        LecturaSuelta lectura = new LecturaSuelta(250); // la lista se filtra con cada letra y eso tarda
        BooleanSupplier leer = () -> {
            String leido = lectura.tomar(System.currentTimeMillis());
            String codigo = leido == null ? "" : leido.replaceFirst("^.*\\D", ""); // sin lo que se acababa de teclear
            if (codigo.length() < 6) {
                return false;
            }
            String solo = LecturaSuelta.soloElCodigo(campo.getText(), codigo);
            if (!solo.equals(campo.getText())) {
                campo.setText(solo);
                campo.end();
            }
            return alLeer.test(campo.getText());
        };
        javafx.animation.PauseTransition sinEnter = new javafx.animation.PauseTransition(javafx.util.Duration.millis(250));
        sinEnter.setOnFinished(e -> leer.getAsBoolean());
        campo.addEventFilter(javafx.scene.input.KeyEvent.KEY_TYPED, e -> {
            lectura.tecla(e.getCharacter(), System.currentTimeMillis());
            sinEnter.playFromStart();
        });
        campo.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER) {
                sinEnter.stop();
                if (leer.getAsBoolean()) {
                    e.consume();
                }
            }
        });
    }

    /** Después de buscar un código escaneado: por ejemplo, pasar el cursor a lo que se va a escribir de ese producto. */
    public void setAlEscanear(Runnable accion) {
        this.alEscanear = accion;
    }

    /** Busca un código que se leyó con el cursor en otro lado. */
    public void buscarCodigo(String codigo) {
        buscador.setText(codigo);
        buscador.requestFocus();
        buscador.end();
        alEscanear.run();
    }

    public TextField campoBusqueda() {
        return buscador;
    }

    /** Texto de búsqueda normalizado (sin espacios a los lados, en minúsculas y sin acentos). */
    public String busqueda() {
        return buscador == null ? "" : Texto.normalizar(buscador.getText());
    }

    /**
     * Filtro visible en la barra. {@code todos} es la opción que no filtra (ej. "Todas las
     * categorías"); con cualquier otra la lista se ve pintada.
     */
    public <T> ComboBox<T> filtro(String nombre, ComboBox<T> combo, T todos, Function<T, String> texto) {
        configurarCombo(combo, texto);
        if ("Sucursal".equals(nombre) || "Lugar".equals(nombre)) {
            combo.setPrefWidth(ANCHO_SUCURSAL); // crecía hasta el nombre más largo
        }
        // Sin etiqueta visible (el valor «Todas las sucursales» la sustituye): el lector de pantalla dice el filtro.
        combo.setAccessibleText("Filtrar por " + nombre.toLowerCase());
        combo.valueProperty().addListener((o, a, b) -> cambio());
        marcarPuesto(combo, todos);
        izquierda.getChildren().add(combo);
        filtros.add(new Filtro(nombre, () -> combo.getValue() != null && !Objects.equals(combo.getValue(), todos),
                () -> texto.apply(combo.getValue()), () -> combo.setValue(todos), false));
        return combo;
    }

    /** Control libre en la barra (segmentado, fechas...) sin etiqueta de filtro activo. */
    public void agregar(Node control) {
        izquierda.getChildren().add(control);
        contexto.add(control);
    }

    /**
     * Botón «Exportar a Excel» para la tabla de la barra: guarda lo que se ve (con los filtros y el
     * orden actuales) en un archivo de Excel que se guarda solo. Se puede llamar varias veces (p. ej. al
     * cambiar de pestaña): el botón se agrega una sola vez y exporta la última tabla indicada.
     */
    public void exportar(TablaDatos<?> tabla, String nombre) {
        tablaExportar = tabla;
        nombreExportar = nombre;
        tabla.tabla().setAccessibleText(nombre);
        if (botonExportar != null) {
            return;
        }
        botonExportar = new Button("Excel", new org.kordamp.ikonli.javafx.FontIcon("mdi2m-microsoft-excel"));
        botonExportar.getStyleClass().addAll("flat", "small");
        botonExportar.setAccessibleText("Exportar a Excel");
        botonExportar.setTooltip(new javafx.scene.control.Tooltip("Exportar a Excel lo que se ve en la tabla (con los filtros aplicados)"));
        botonExportar.setOnAction(e -> exportarAhora());
        Button pdf = new Button("PDF", new FontIcon("mdi2f-file-pdf-box"));
        pdf.getStyleClass().addAll("flat", "small");
        pdf.setAccessibleText("Guardar en PDF o imprimir");
        pdf.setTooltip(new Tooltip("Guardar en PDF o imprimir lo que se ve en la tabla (con los filtros aplicados)"));
        pdf.setOnAction(e -> pdf(this, tablaExportar, nombreExportar, detalle()));
        HBox botones = new HBox(botonExportar, pdf);
        botones.setAlignment(Pos.CENTER_RIGHT);
        agregarDerecha(botones);
    }

    /** De qué es lo que se ve: el periodo, los filtros y cuántos son. Sin esto, la hoja suelta no dice nada. */
    private String detalle() {
        List<String> partes = new ArrayList<>();
        contexto.stream().filter(Node::isVisible).map(BarraHerramientas::elegido).filter(t -> !t.isBlank()).forEach(partes::add);
        filtros.stream().filter(f -> f.activo().getAsBoolean())
                .forEach(f -> partes.add(f.nombre().isBlank() ? f.valor().get() : f.nombre() + ": " + f.valor().get()));
        if (!resultados.getText().isBlank()) {
            partes.add(resultados.getText() + (total.isEmpty() ? "" : " · " + total));
        }
        return String.join("  ·  ", partes);
    }

    /** Lo elegido en un control de la barra: «27/12/2026», «Del 1/12/2026 al 27/12/2026», «Cremería Centro». */
    @SuppressWarnings("unchecked")
    private static String elegido(Node control) {
        if (control instanceof ComboBox<?> c) {
            ComboBox<Object> combo = (ComboBox<Object>) c;
            return combo.getValue() == null ? "" : combo.getConverter() == null ? combo.getValue().toString()
                    : combo.getConverter().toString(combo.getValue());
        }
        if (control instanceof ToggleButton t) {
            return t.isSelected() ? t.getText() == null ? "" : t.getText() : "";
        }
        if (!(control instanceof javafx.scene.layout.Pane p)) {
            return "";
        }
        List<java.time.LocalDate> fechas = p.getChildren().stream().filter(javafx.scene.control.DatePicker.class::isInstance)
                .map(n -> ((javafx.scene.control.DatePicker) n).getValue()).filter(Objects::nonNull).toList();
        if (!fechas.isEmpty()) {
            String desde = DIA.format(fechas.getFirst());
            String hasta = DIA.format(fechas.getLast());
            return desde.equals(hasta) ? desde : "Del " + desde + " al " + hasta;
        }
        return String.join(" ", p.getChildren().stream().map(BarraHerramientas::elegido).filter(t -> !t.isBlank()).toList());
    }

    private void exportarAhora() {
        exportar(this, tablaExportar, nombreExportar, detalle());
    }

    /** Lo mismo que el botón «Excel» de la barra, para una tabla que no tiene barra. */
    public static void exportar(Node desde, TablaDatos<?> tabla, String nombre, String detalle) {
        Avisos avisos = Avisos.de(desde).orElse(null);
        if (tabla == null || !tabla.exportable()) {
            if (avisos != null) {
                avisos.info("No hay filas para exportar con estos filtros.");
            }
            return;
        }
        List<List<String>> filas = tabla.paraExcel();
        String que = nombre + " · " + Texto.plural(tabla.mostrados(), "fila", "filas");
        Cargador.ejecutar(() -> {
            java.nio.file.Path archivo = ArchivoListo.nuevo(nombre, "xlsx");
            com.cremerias.puntoventa.util.HojaExcel.reporte(archivo, nombre, detalle, filas);
            return archivo;
        }, archivo -> Dialogos.de(desde).ifPresent(d -> ArchivoListo.mostrar(d, archivo, que)), e -> {
            if (avisos != null) {
                avisos.error("No se pudo guardar el archivo. Revisa que haya espacio en la computadora.");
            }
        });
    }

    /** Lo que se ve, en hojas: queda guardado en PDF y desde ahí también se imprime. */
    public static void pdf(Node desde, TablaDatos<?> tabla, String nombre, String detalle) {
        Avisos avisos = Avisos.de(desde).orElse(null);
        if (tabla == null || !tabla.exportable()) {
            if (avisos != null) {
                avisos.info("No hay nada que sacar con estos filtros.");
            }
            return;
        }
        List<List<String>> filas = tabla.paraImprimir();
        String que = nombre + " · " + Texto.plural(tabla.mostrados(), "fila", "filas");
        Cargador.ejecutar(() -> {
            java.nio.file.Path archivo = ArchivoListo.nuevo(nombre, "pdf");
            ListaImpresa.pdf(archivo, nombre, detalle, filas);
            return archivo;
        }, archivo -> Dialogos.de(desde).ifPresent(d -> ArchivoListo.mostrar(d, archivo, que,
                ventana -> ListaImpresa.imprimir(nombre, detalle, filas, ventana))), e -> {
            if (avisos != null) {
                avisos.error("No se pudo guardar el PDF. Revisa que haya espacio en la computadora.");
            }
        });
    }

    /** Cada sistema abre un archivo con su propio comando. */
    public static List<String> ordenAbrir(String sistema, String ruta) {
        if (sistema.startsWith("Windows")) {
            return List.of("cmd", "/c", "start", "", ruta);
        }
        return List.of(sistema.startsWith("Mac") ? "open" : "xdg-open", ruta);
    }

    /** Botones o datos a la derecha, antes del conteo de resultados. */
    public void agregarDerecha(Node control) {
        derecha.getChildren().add(derecha.getChildren().size() - 1, control);
    }

    /** Filtro dentro de «Más filtros», con su etiqueta. */
    public void filtroAdicional(String nombre, Node control, BooleanSupplier activo, Supplier<String> valor,
                                Runnable limpiar, Observable... cambia) {
        asegurarMasFiltros();
        Label etiqueta = new Label(nombre);
        etiqueta.setLabelFor(control);
        etiqueta.getStyleClass().add("etiqueta-filtro");
        etiqueta.managedProperty().bind(etiqueta.visibleProperty());
        etiqueta.setVisible(!nombre.isBlank());
        HBox campo = new HBox(8, etiqueta, control);
        campo.setAlignment(Pos.CENTER_LEFT);
        adicionales.getChildren().add(campo);
        for (Observable o : cambia) {
            o.addListener(x -> cambio());
        }
        filtros.add(new Filtro(nombre, activo, valor, limpiar, true));
    }

    /** Combo dentro de «Más filtros». */
    public <T> ComboBox<T> filtroAdicional(String nombre, ComboBox<T> combo, T todos, Function<T, String> texto) {
        configurarCombo(combo, texto);
        marcarPuesto(combo, todos);
        filtroAdicional(nombre, combo, () -> combo.getValue() != null && !Objects.equals(combo.getValue(), todos),
                () -> texto.apply(combo.getValue()), () -> combo.setValue(todos), combo.valueProperty());
        return combo;
    }

    private static final javafx.css.PseudoClass PUESTO = javafx.css.PseudoClass.getPseudoClass("puesto");

    /** El filtro que sí está quitando algo se ve pintado: así se nota por qué faltan renglones. */
    private static <T> void marcarPuesto(ComboBox<T> combo, T todos) {
        Runnable pintar = () -> combo.pseudoClassStateChanged(PUESTO,
                combo.getValue() != null && !Objects.equals(combo.getValue(), todos));
        combo.valueProperty().addListener((o, x, y) -> pintar.run());
        pintar.run();
    }

    private void asegurarMasFiltros() {
        if (masFiltros != null) {
            return;
        }
        contadorAdicionales.getStyleClass().add("contador-filtros");
        contadorAdicionales.managedProperty().bind(contadorAdicionales.visibleProperty());
        contadorAdicionales.setVisible(false);
        masFiltros = new ToggleButton("Más filtros", new FontIcon("mdi2t-tune-variant"));
        masFiltros.getStyleClass().add("boton-filtros");
        HBox contenido = new HBox(6, new Label("Más filtros"), contadorAdicionales);
        contenido.setAlignment(Pos.CENTER_LEFT);
        masFiltros.setText(null);
        masFiltros.setGraphic(new HBox(8, new FontIcon("mdi2t-tune-variant"), contenido));
        ((HBox) masFiltros.getGraphic()).setAlignment(Pos.CENTER_LEFT);
        masFiltros.setMinWidth(Region.USE_PREF_SIZE);
        masFiltros.setAccessibleText("Más filtros");
        adicionales.visibleProperty().bind(masFiltros.selectedProperty());
        masFiltros.selectedProperty().addListener((o, a, b) -> actualizarActivos());
        izquierda.getChildren().add(masFiltros);
    }

    /** Las listas de tiendas, igual de anchas en todas las pantallas. */
    public static final double ANCHO_SUCURSAL = 204;

    private <T> void configurarCombo(ComboBox<T> combo, Function<T, String> texto) {
        TeclearEnLista.en(combo);
        combo.setConverter(new StringConverter<>() {
            @Override
            public String toString(T valor) {
                return valor == null ? "" : texto.apply(valor);
            }

            @Override
            public T fromString(String s) {
                return combo.getValue();
            }
        });
        combo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean vacio) {
                super.updateItem(item, vacio);
                setText(vacio || item == null ? combo.getPromptText() : texto.apply(item));
            }
        });
        combo.setMinWidth(Region.USE_PREF_SIZE);
    }

    public void setResultados(String texto) {
        setResultados(texto, "");
    }

    /** @param total cuánto suma la lista: solo sale en el PDF y el Excel, porque en la pantalla ya está arriba */
    public void setResultados(String texto, String total) {
        this.total = total;
        resultados.setText(texto);
    }

    /** Quita todos los filtros (y la búsqueda). */
    public void limpiar() {
        limpiando = true;
        try {
            filtros.forEach(f -> f.limpiar().run());
        } finally {
            limpiando = false;
        }
        cambio();
    }

    private void cambio() {
        if (limpiando) {
            return;
        }
        actualizarActivos();
        alCambiar.run();
    }

    private void actualizarActivos() {
        activos.getChildren().clear();
        int adicionalesActivos = 0;
        boolean hay = false;
        for (Filtro f : filtros) {
            if (!f.activo().getAsBoolean()) {
                continue;
            }
            if (f.adicional()) {
                adicionalesActivos++;
            }
            if (f.nombre().equals("Búsqueda")) {
                continue; // la búsqueda ya está a la vista en su campo, con su propia tacha
            }
            hay = true;
            if (!f.adicional() || masFiltros.isSelected()) {
                continue; // su lista ya se ve pintada: decirlo otra vez abajo gastaba un renglón
            }
            Label texto = new Label(f.nombre().isBlank() ? f.valor().get() : f.nombre() + ": " + f.valor().get());
            Button quitar = new Button(null, new FontIcon("mdi2c-close"));
            quitar.setAccessibleText("Quitar filtro " + f.nombre());
            quitar.setTooltip(new Tooltip("Quitar filtro"));
            quitar.setOnAction(e -> f.limpiar().run());
            HBox chip = new HBox(4, texto, quitar);
            chip.getStyleClass().add("chip-filtro");
            chip.setAlignment(Pos.CENTER_LEFT);
            activos.getChildren().add(chip);
        }
        if (hay != izquierda.getChildren().contains(limpiarTodo)) {
            if (hay) {
                izquierda.getChildren().add(limpiarTodo);
            } else {
                izquierda.getChildren().remove(limpiarTodo);
            }
            acomodar();
        }
        activos.setVisible(!activos.getChildren().isEmpty());
        contadorAdicionales.setText(String.valueOf(adicionalesActivos));
        contadorAdicionales.setVisible(adicionalesActivos > 0);
    }
}
