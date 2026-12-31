package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.Cantidades;
import com.cremerias.puntoventa.util.Dinero;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.TableColumnHeader;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Tabla administrativa: {@link TableView} virtualizada con filtro ({@link FilteredList}) y orden
 * por columna ({@link SortedList}) sobre valores reales (importes en centavos, cantidades, fechas),
 * no sobre el texto ya formateado.
 *
 * <ul>
 *   <li>Las columnas conservan su ancho; si no caben, aparece desplazamiento horizontal en lugar de
 *       encogerlas hasta volverlas ilegibles. Las columnas «flexibles» se reparten el espacio que sobra.</li>
 *   <li>Al recargar los datos se conservan la selección (por clave) y la posición de desplazamiento.</li>
 *   <li>Sin datos se muestra un estado claro: cargando, sin registros, sin resultados para los
 *       filtros o error con «Reintentar».</li>
 *   <li>Las celdas se reciclan: cada una limpia texto, gráfico, ayuda y estilos al reutilizarse.</li>
 * </ul>
 */
public class TablaDatos<T> {

    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String ANCHO_BASE = "tabla.anchoBase";
    /** Las columnas se encogen hasta este porcentaje de su ancho antes de desplazar la tabla de lado. */
    private static final double ENCOGIMIENTO_MAXIMO = 0.65;
    /** Los números casi no se encogen: «−$9…» engaña, y un nombre recortado no. */
    private static final double ENCOGIMIENTO_NUMERO = 0.88;
    /** En un monitor chico, también las columnas flexibles bajan de su mínimo hasta este porcentaje. */
    private static final double ENCOGIMIENTO_FLEXIBLE = 0.6;
    /** Lo que pide la tabla a su contenedor; el espacio de verdad se lo da la página. */
    private static final double ANCHO_PEDIDO = 400;
    /** Lo que mide la columna de acciones cuando sus botones van sin nombre. */
    private static final String ANCHO_COMPACTO = "tabla.anchoCompacto";

    /** Acción de una fila (botón de ícono o entrada del menú «Más acciones»). */
    public record Accion<T>(String icono, Function<T, String> texto, Consumer<T> ejecutar, Predicate<T> visible,
                            boolean peligro, boolean enMenu) {

        public static <T> Accion<T> boton(String icono, String texto, Consumer<T> ejecutar) {
            return new Accion<>(icono, x -> texto, ejecutar, x -> true, false, false);
        }

        public static <T> Accion<T> menu(String icono, Function<T, String> texto, Consumer<T> ejecutar) {
            return new Accion<>(icono, texto, ejecutar, x -> true, false, true);
        }

        public Accion<T> si(Predicate<T> condicion) {
            return new Accion<>(icono, texto, ejecutar, condicion, peligro, enMenu);
        }

        public Accion<T> peligrosa() {
            return new Accion<>(icono, texto, ejecutar, visible, true, enMenu);
        }
    }

    private record Marca<T>(PseudoClass clase, Predicate<T> cuando) {
    }

    private enum Estado { CARGANDO, DATOS, ERROR }

    private final ObservableList<T> fuente = FXCollections.observableArrayList();
    /** Clave en las propiedades de cada columna con el texto que se exporta a Excel. */
    private static final String EXPORTAR = "tabla-datos.exportar";
    /** La columna sale en el Excel aunque esté oculta (en la pantalla su dato va junto con el de otra). */
    private static final String SIEMPRE_EN_EXCEL = "tabla-datos.siempre-en-excel";
    private static final String SIN_ENCOGER = "tabla-datos.sin-encoger";
    /** Lo que ocupa la cifra o la fecha más larga que se ha visto en la columna: nunca queda más angosta. */
    private static final String ANCHO_CIFRA = "tabla-datos.ancho-cifra";
    /** Un texto así de ancho ya no es una cifra: ese sí puede acortarse. */
    private static final double CIFRA_MAXIMA = 200;
    /** Un nombre en menos espacio que esto se escribe en dos renglones en vez de cortarse. */
    private static final double NOMBRE_ANGOSTO = 250;
    private static final double RENGLON = 17;
    /** Más letras que esto ya no es un nombre sino una nota: esa no hace crecer la fila. */
    private static final int NOMBRE_LARGO = 40;
    private static final DateTimeFormatter FECHA_EXPORTAR = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final FilteredList<T> filtrados = new FilteredList<>(fuente, x -> true);
    private final SortedList<T> ordenados = new SortedList<>(filtrados);
    private final TableView<T> tabla = new TableView<>(ordenados);
    private final ReadOnlyObjectWrapper<T> seleccionado = new ReadOnlyObjectWrapper<>();
    private final List<Marca<T>> marcas = new ArrayList<>();
    private Function<T, ?> clave = Function.identity();
    private Predicate<T> filtro = x -> true;
    private Consumer<T> alActivar;
    /** Columnas que se reparten el espacio que sobra, con el ancho mínimo de cada una. */
    private final Map<TableColumn<T, ?>, Double> flexibles = new LinkedHashMap<>();
    private boolean recreacionPendiente;
    private boolean ajustando;
    private boolean ajustePendiente;
    private final Diseno.Densidad densidad;
    private final javafx.beans.property.BooleanProperty filasAltas = new javafx.beans.property.SimpleBooleanProperty();
    /** No cabe todo: los botones de la fila se quedan solo con su dibujo para no salirse de la pantalla. */
    private final javafx.beans.property.BooleanProperty compacta = new javafx.beans.property.SimpleBooleanProperty();
    private ScrollBar barraVertical;
    private Estado estado = Estado.CARGANDO;
    private Node nodoCargando = EstadoVacio.cargando("Cargando…");
    private Node nodoVacio = new EstadoVacio("mdi2t-tray-remove", "Sin registros", null);
    private Node nodoSinResultados = EstadoVacio.sinResultados("No hay resultados con estos filtros.", null);
    private Node nodoError;

    public TablaDatos(Diseno.Densidad densidad) {
        this.densidad = densidad;
        tabla.getStyleClass().add("tabla-datos");
        tabla.setFixedCellSize(densidad.alto());
        tabla.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        // Sin un mínimo propio, la tabla usa la altura que ya tenía: al faltar lugar (una ventana más chica,
        // la barra de «cambios sin guardar») no se encogería y empujaría lo demás fuera de la pantalla.
        tabla.setMinHeight(40 + 2.0 * densidad.alto());
        // Ancho propio fijo: si no, la tabla pide lo que miden sus columnas y las columnas se acomodan a la tabla.
        // Con Windows al 125 % ese círculo no se detenía (1233.6, 1234.4, 1233.6…) y la pantalla temblaba.
        tabla.setPrefWidth(ANCHO_PEDIDO);
        tabla.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);
        ordenados.comparatorProperty().bind(tabla.comparatorProperty());
        tabla.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> seleccionado.set(b));
        tabla.setRowFactory(t -> new Fila());
        tabla.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && alActivar != null && seleccionado.get() != null) {
                alActivar.accept(seleccionado.get());
                e.consume();
            } else if (e.isShortcutDown() && e.getCode() == KeyCode.C && e.getTarget() == tabla) {
                copiar();
                e.consume();
            }
        });
        fuente.addListener((javafx.collections.ListChangeListener<T>) c -> actualizarPlaceholder());
        filtrados.addListener((javafx.collections.ListChangeListener<T>) c -> actualizarPlaceholder());
        tabla.widthProperty().addListener((o, a, b) -> {
            if (b.doubleValue() > a.doubleValue() + 40) {
                filasNormales();
            }
            ajustarFlexibles();
        });
        tabla.skinProperty().addListener((o, a, b) -> Platform.runLater(this::alCrearSkin));
        actualizarPlaceholder();
    }

    // ------------------------------------------------------------------ datos

    public TableView<T> tabla() {
        return tabla;
    }

    /** Clave estable de cada registro (id) para conservar la selección al recargar. */
    public void setClave(Function<T, ?> clave) {
        this.clave = clave;
    }

    /** Reemplaza los datos conservando la fila seleccionada y la posición. */
    public void setDatos(List<T> datos) {
        T antes = seleccionado.get();
        Object claveAntes = antes == null ? null : clave.apply(antes);
        int primera = primeraFilaVisible();
        estado = Estado.DATOS;
        fuente.setAll(datos);
        if (claveAntes != null) {
            for (int i = 0; i < ordenados.size(); i++) {
                if (Objects.equals(clave.apply(ordenados.get(i)), claveAntes)) {
                    tabla.getSelectionModel().clearAndSelect(i);
                    break;
                }
            }
        }
        if (primera > 0 && !ordenados.isEmpty()) {
            tabla.scrollTo(Math.min(primera, ordenados.size() - 1));
        }
        actualizarPlaceholder();
    }

    public List<T> datos() {
        return List.copyOf(fuente);
    }

    /** Filas que pasan el filtro, en el orden en que se ven. */
    public List<T> visibles() {
        return List.copyOf(ordenados);
    }

    /** Para columnas armadas a mano (campos editables): el texto con que salen al exportar. */
    public static <T> void exportarColumna(TableColumn<T, ?> columna, Function<T, String> texto) {
        columna.getProperties().put(EXPORTAR, texto);
    }

    /** ¿Hay columnas que se puedan exportar y filas a la vista? */
    public boolean exportable() {
        return !ordenados.isEmpty() && tabla.getVisibleLeafColumns().stream().anyMatch(c -> c.getProperties().containsKey(EXPORTAR));
    }

    /**
     * Lo que se ve (filtrado y en el orden actual) para Excel: primero los títulos y luego cada fila, con las
     * columnas visibles (y las de {@link Columna#siempreEnExcel()}), los importes como número y las fechas
     * «aaaa-mm-dd hh:mm».
     */
    @SuppressWarnings("unchecked")
    public List<List<String>> paraExcel() {
        return filas(true);
    }

    /** Lo mismo, solo con las columnas que se ven: en papel el ancho no sobra. */
    public List<List<String>> paraImprimir() {
        return filas(false).stream().map(f -> f.stream().map(TablaDatos::fechaLegible).toList()).toList();
    }

    /** «2026-12-27 11:35» → «27/12/2026 11:35». */
    private static String fechaLegible(String v) {
        return v.matches("\\d{4}-\\d{2}-\\d{2}( \\d{2}:\\d{2})?")
                ? v.substring(8, 10) + "/" + v.substring(5, 7) + "/" + v.substring(0, 4) + v.substring(10) : v;
    }

    @SuppressWarnings("unchecked")
    private List<List<String>> filas(boolean conOcultas) {
        List<TableColumn<T, ?>> columnas = tabla.getColumns().stream().filter(c -> c.getProperties().containsKey(EXPORTAR)
                && (c.isVisible() || conOcultas && c.getProperties().containsKey(SIEMPRE_EN_EXCEL))).toList();
        List<List<String>> filas = new ArrayList<>();
        filas.add(columnas.stream().map(TableColumn::getText).toList());
        for (T fila : ordenados) {
            List<String> valores = new ArrayList<>();
            for (TableColumn<T, ?> c : columnas) {
                String v;
                try {
                    v = ((Function<T, String>) c.getProperties().get(EXPORTAR)).apply(fila);
                } catch (RuntimeException e) {
                    v = null; // un dato que no se puede leer no detiene todo el archivo
                }
                valores.add(v == null ? "" : v);
            }
            filas.add(valores);
        }
        return filas;
    }

    public int total() {
        return fuente.size();
    }

    public int mostrados() {
        return filtrados.size();
    }

    /** Para el contador de la barra: «43 productos» o, con búsqueda o filtros, «3 de 43 productos». */
    public String cuantos(String uno, String varios) {
        String todos = Texto.plural(total(), uno, varios);
        return mostrados() == total() ? todos : Texto.numero(mostrados()) + " de " + todos;
    }

    public void setFiltro(Predicate<T> filtro) {
        this.filtro = filtro;
        refiltrar();
    }

    /** Vuelve a aplicar el filtro (cuando cambió algo de lo que depende). */
    public void refiltrar() {
        Predicate<T> p = filtro;
        filtrados.setPredicate(x -> p.test(x));
        actualizarPlaceholder();
    }

    /** Muestra «cargando» solo si aún no hay datos (al recargar se quedan los anteriores). */
    public void cargando(String mensaje) {
        if (estado == Estado.CARGANDO || fuente.isEmpty()) {
            nodoCargando = EstadoVacio.cargando(mensaje);
            estado = Estado.CARGANDO;
            actualizarPlaceholder();
        }
    }

    /** Error de carga. Si ya había datos se conservan (la página avisa aparte). */
    public void error(String titulo, String detalle, Runnable reintentar) {
        nodoError = EstadoVacio.error(titulo, detalle, reintentar);
        estado = Estado.ERROR;
        actualizarPlaceholder();
    }

    /** Error que se arregla con un botón propio (no con reintentar). */
    public void error(EstadoVacio nodo) {
        nodoError = nodo;
        estado = Estado.ERROR;
        actualizarPlaceholder();
    }

    public boolean sinDatos() {
        return fuente.isEmpty();
    }

    public void setVacio(Node vacio) {
        this.nodoVacio = vacio;
        actualizarPlaceholder();
    }

    public void setSinResultados(Node sinResultados) {
        this.nodoSinResultados = sinResultados;
        actualizarPlaceholder();
    }

    private void actualizarPlaceholder() {
        Node p;
        if (fuente.isEmpty()) {
            p = estado == Estado.CARGANDO ? nodoCargando : estado == Estado.ERROR && nodoError != null ? nodoError : nodoVacio;
        } else {
            p = nodoSinResultados;
        }
        if (tabla.getPlaceholder() != p) {
            tabla.setPlaceholder(p);
        }
    }

    // ------------------------------------------------------------------ selección

    public ReadOnlyObjectProperty<T> seleccionadoProperty() {
        return seleccionado.getReadOnlyProperty();
    }

    public T seleccionado() {
        return seleccionado.get();
    }

    /** Selecciona el registro con esa clave y lo deja a la vista. Falso si no está entre los que se ven. */
    public boolean seleccionar(Object claveBuscada) {
        for (int i = 0; i < ordenados.size(); i++) {
            if (Objects.equals(clave.apply(ordenados.get(i)), claveBuscada)) {
                tabla.getSelectionModel().clearAndSelect(i);
                tabla.scrollTo(Math.max(0, i - 3));
                return true;
            }
        }
        return false;
    }

    /** Lo que copia Ctrl+C: el primer dato del renglón elegido (su folio o su nombre), o null. */
    @SuppressWarnings("unchecked")
    String paraCopiar() {
        if (seleccionado.get() == null) {
            return null;
        }
        for (TableColumn<T, ?> c : tabla.getColumns()) {
            if (c.isVisible() && c.getProperties().get(EXPORTAR) instanceof Function<?, ?> f) {
                String v = ((Function<T, String>) f).apply(seleccionado.get());
                return v == null || v.isBlank() || v.equals("—") ? null : v;
            }
        }
        return null;
    }

    private void copiar() {
        String texto = paraCopiar();
        if (texto != null) {
            javafx.scene.input.ClipboardContent c = new javafx.scene.input.ClipboardContent();
            c.putString(texto);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            Avisos.de(tabla).ifPresent(a -> a.infoUnico("copiado", "Copiado: " + texto));
        }
    }

    /** Clic en una fila o Enter: abre su detalle (los botones de la fila no lo disparan). */
    public void setAlActivar(Consumer<T> accion) {
        this.alActivar = accion;
    }

    /** Marca filas con una pseudoclase CSS (p. ej. {@code :modificada}). */
    public void marcar(String pseudoclase, Predicate<T> cuando) {
        marcas.add(new Marca<>(PseudoClass.getPseudoClass(pseudoclase), cuando));
    }

    /** Vuelve a dibujar las filas visibles (marcas o datos calculados que cambiaron). */
    public void redibujar() {
        tabla.refresh();
    }

    private final class Fila extends TableRow<T> {

        Fila() {
            setOnMouseClicked(e -> {
                if (e.getButton() != MouseButton.PRIMARY || isEmpty() || getItem() == null || alActivar == null) {
                    return;
                }
                for (Node n = (Node) e.getTarget(); n != null && n != this; n = n.getParent()) {
                    if (n instanceof ButtonBase || n instanceof javafx.scene.control.TextInputControl) {
                        return;
                    }
                }
                alActivar.accept(getItem());
            });
        }

        @Override
        protected void updateItem(T item, boolean vacio) {
            super.updateItem(item, vacio);
            for (Marca<T> m : marcas) {
                pseudoClassStateChanged(m.clase(), !vacio && item != null && m.cuando().test(item));
            }
        }
    }

    // ------------------------------------------------------------------ anchos

    private void alCrearSkin() {
        for (Node n : tabla.lookupAll(".scroll-bar")) {
            if (n instanceof ScrollBar sb && sb.getOrientation() == Orientation.VERTICAL && barraVertical == null) {
                barraVertical = sb;
                sb.visibleProperty().addListener((o, a, b) -> ajustarFlexibles());
                // Recién aparecida mide 0 y toma su ancho después: sin esto la tabla se pasaba por lo que mide la barra.
                sb.widthProperty().addListener((o, a, b) -> ajustarFlexibles());
            }
        }
        instalarAyudasEncabezado();
        ajustarFlexibles();
    }

    /**
     * El espacio sobrante se reparte entre las columnas flexibles. Si falta espacio, primero se encogen las
     * demás columnas (hasta {@link #ENCOGIMIENTO_MAXIMO} de su ancho) para que las acciones de la
     * fila, que van al final, sigan a la vista; luego los botones pierden su nombre y las flexibles bajan de su
     * mínimo. Solo si aún no cabe, la tabla se desplaza de lado.
     */
    private void ajustarFlexibles() {
        List<TableColumn<T, ?>> elasticas = flexibles.keySet().stream().filter(TableColumn::isVisible).toList();
        if (elasticas.isEmpty() || tabla.getWidth() <= 0 || ajustando) {
            return;
        }
        ajustando = true;
        boolean encogio = false;
        try {
            double disponible = tabla.getWidth() - tabla.snappedLeftInset() - tabla.snappedRightInset()
                    - (barraVertical != null && barraVertical.isVisible() ? barraVertical.getWidth() : 0) - 3;
            // Las columnas propias, no getVisibleLeafColumns(): esa lista se actualiza después de que
            // avisa el cambio de visibilidad y contaría la columna recién mostrada como oculta.
            double minimos = elasticas.stream().mapToDouble(flexibles::get).sum();
            double base = 0;
            double encogible = 0;
            for (TableColumn<T, ?> c : tabla.getColumns()) {
                if (c.isVisible() && !flexibles.containsKey(c)) {
                    base += anchoBase(c);
                    encogible += anchoBase(c) - limiteEncogido(c);
                }
            }
            double faltante = base + minimos - disponible;
            double ahorro = tabla.getColumns().stream().filter(TableColumn::isVisible)
                    .filter(c -> c.getProperties().get(ANCHO_COMPACTO) instanceof Double)
                    .mapToDouble(c -> anchoBase(c) - (Double) c.getProperties().get(ANCHO_COMPACTO)).sum();
            boolean sinNombres = ahorro > 0 && faltante > encogible;
            compacta.set(sinNombres);
            if (sinNombres) {
                faltante -= ahorro;
            }
            double aunFalta = Math.max(0, faltante - encogible);
            double menos = minimos <= 0 ? 0 : Math.min(1 - ENCOGIMIENTO_FLEXIBLE, aunFalta / minimos);
            minimos *= 1 - menos;
            double proporcion = faltante <= 0 || encogible <= 0 ? 0 : Math.min(1, faltante / encogible);
            double otras = 0;
            for (TableColumn<T, ?> c : tabla.getColumns()) {
                if (c.isVisible() && !flexibles.containsKey(c)) {
                    double ancho = sinNombres && c.getProperties().get(ANCHO_COMPACTO) instanceof Double corto ? corto
                            : Math.floor(anchoBase(c) - (anchoBase(c) - limiteEncogido(c)) * proporcion);
                    if (Math.abs(c.getPrefWidth() - ancho) > 0.5) {
                        encogio |= ancho < c.getPrefWidth();
                        c.setPrefWidth(ancho);
                    }
                    otras += ancho;
                }
            }
            double sobra = Math.max(0, Math.floor(disponible - otras - minimos));
            for (int i = 0; i < elasticas.size(); i++) {
                // A partes iguales; lo que no se divide exacto se lo queda la última.
                double parte = i == elasticas.size() - 1 ? sobra : Math.floor(sobra / (elasticas.size() - i));
                sobra -= parte;
                TableColumn<T, ?> c = elasticas.get(i);
                double ancho = Math.floor(flexibles.get(c) * (1 - menos)) + parte;
                if (Math.abs(c.getPrefWidth() - ancho) > 0.5) {
                    encogio |= ancho < c.getPrefWidth();
                    c.setPrefWidth(ancho);
                }
            }
        } finally {
            ajustando = false;
        }
        if (encogio) {
            recrearFilasLuego(); // si no, queda una barra de lado que no recorre nada
        }
    }

    /** Ancho pedido por la página (o por el usuario al arrastrar el borde), antes de encoger. */
    private static double anchoBase(TableColumn<?, ?> c) {
        double base = c.getProperties().get(ANCHO_BASE) instanceof Double d ? d : c.getPrefWidth();
        return Math.max(base, anchoCifra(c));
    }

    private static double anchoCifra(TableColumn<?, ?> c) {
        return c.getProperties().get(ANCHO_CIFRA) instanceof Double d ? d : 0;
    }

    /**
     * Un importe o una fecha a medias («$3,696,644…») engaña: si no cabe, la columna se ensancha y el
     * espacio lo ceden los nombres. Se mide al acomodar la celda, cuando ya tiene su letra.
     */
    private void cuidarCifra(TableCell<T, ?> celda, javafx.scene.control.Labeled... textos) {
        TableColumn<T, ?> c = celda.getTableColumn();
        if (c == null || !c.isResizable()) {
            return;
        }
        double ancho = 0;
        for (javafx.scene.control.Labeled l : textos) {
            if (l.isVisible() && l.getText() != null) {
                ancho = Math.max(ancho, anchoTexto(l));
            }
        }
        ancho = Math.ceil(ancho + celda.snappedLeftInset() + celda.snappedRightInset()) + 2;
        if (ancho > c.getWidth() && ancho > anchoCifra(c) && ancho <= CIFRA_MAXIMA) {
            c.getProperties().put(ANCHO_CIFRA, ancho);
            ajustarLuego();
        }
    }

    private static double anchoTexto(javafx.scene.control.Labeled l) {
        javafx.scene.text.Text t = new javafx.scene.text.Text(l.getText());
        t.setFont(l.getFont());
        return t.getLayoutBounds().getWidth();
    }

    private void ajustarLuego() {
        if (!ajustePendiente) {
            ajustePendiente = true;
            Platform.runLater(() -> {
                ajustePendiente = false;
                ajustarFlexibles();
            });
        }
    }

    /** Filas más altas mientras haya nombres que no caben en un renglón; al ensanchar la tabla se vuelve a medir. */
    private void filasNormales() {
        filasAltas.set(false);
        tabla.setFixedCellSize(densidad.alto());
    }

    /** Crece solo lo que piden los renglones del nombre (dos o tres) más el de abajo: así caben más filas. */
    private void pedirRenglones(double renglones, int debajo) {
        if (renglones <= 1) {
            return;
        }
        // Las palabras no se parten: cada renglón deja un poco sin usar.
        double pide = Math.min(3, Math.ceil(Math.max(2, renglones * 1.15)));
        double alto = Math.max(densidad.alto(), RENGLON * (pide + debajo) + 9);
        if (!filasAltas.get() || alto > tabla.getFixedCellSize()) {
            Platform.runLater(() -> {
                filasAltas.set(true);
                tabla.setFixedCellSize(Math.max(alto, tabla.getFixedCellSize()));
            });
        }
    }

    /** Lo más que se encoge una columna; las de ancho fijo (acciones) no se encogen. */
    private static double limiteEncogido(TableColumn<?, ?> c) {
        double base = anchoBase(c);
        // Las etiquetas de estado no se encogen: recortadas («Recibido con dif…») ya no se entienden.
        if (!c.isResizable() || Boolean.TRUE.equals(c.getProperties().get(SIN_ENCOGER))) {
            return base;
        }
        double cifra = anchoCifra(c);
        double hasta = c.getStyleClass().contains("columna-numero") ? ENCOGIMIENTO_NUMERO : ENCOGIMIENTO_MAXIMO;
        return Math.min(base, Math.max(cifra, Math.max(c.getMinWidth(), base * hasta)));
    }

    /**
     * El flujo virtual recuerda el ancho máximo que llegaron a tener las filas; al ocultar columnas
     * quedaría una barra horizontal sin nada que desplazar. Se recrean las filas una vez, después
     * de todos los cambios de visibilidad del mismo momento.
     */
    private void recrearFilasLuego() {
        if (recreacionPendiente) {
            return;
        }
        recreacionPendiente = true;
        Platform.runLater(() -> {
            recreacionPendiente = false;
            tabla.refresh();
        });
    }

    /**
     * Ancho que piden las columnas visibles (las flexibles con su mínimo), más el lugar de la barra
     * vertical: debajo de esto la tabla se desplaza de lado.
     */
    public double anchoNecesario() {
        double total = 16;
        for (TableColumn<T, ?> c : tabla.getColumns()) {
            if (c.isVisible()) {
                Double minimo = flexibles.get(c);
                total += minimo != null ? minimo : anchoBase(c);
            }
        }
        return total;
    }

    private void instalarAyudasEncabezado() {
        for (Node n : tabla.lookupAll(".column-header")) {
            if (!(n instanceof TableColumnHeader h) || h.getTableColumn() == null) {
                continue;
            }
            String titulo = h.getTableColumn().getText();
            Object ayuda = h.getTableColumn().getProperties().get("ayuda");
            // Si la columna se encoge, el título se recorta («Prod…»): la ayuda siempre trae el nombre completo.
            String texto = ayuda instanceof String a ? (titulo == null || titulo.isBlank() ? a : titulo + ": " + a)
                    : titulo;
            if (texto != null && !texto.isBlank()) {
                Tooltip t = new Tooltip(texto);
                t.setWrapText(true);
                t.setMaxWidth(360);
                Tooltip.install(h, t);
            }
        }
    }

    private int primeraFilaVisible() {
        if (tabla.lookup(".virtual-flow") instanceof VirtualFlow<?> flujo && flujo.getFirstVisibleCell() != null) {
            return flujo.getFirstVisibleCell().getIndex();
        }
        return -1;
    }

    // ------------------------------------------------------------------ columnas

    /** Ajustes de una columna: ancho, alineación, orden, ayuda. */
    public final class Columna<V> {

        private final TableColumn<T, V> columna;

        private Columna(TableColumn<T, V> columna) {
            this.columna = columna;
            columna.setPrefWidth(120);
            columna.setMinWidth(56);
            columna.getProperties().put(ANCHO_BASE, 120.0);
            // Cualquier cambio de ancho que no hace el ajuste automático (la página o el usuario al
            // arrastrar el borde) es el nuevo ancho deseado.
            columna.prefWidthProperty().addListener((o, a, b) -> {
                if (!ajustando && !flexibles.containsKey(columna)) {
                    columna.getProperties().put(ANCHO_BASE, b.doubleValue());
                }
            });
            columna.widthProperty().addListener((o, a, b) -> {
                if (!flexibles.containsKey(columna)) {
                    ajustarFlexibles();
                }
            });
            columna.visibleProperty().addListener((o, a, b) -> {
                ajustarFlexibles();
                recrearFilasLuego();
            });
            tabla.getColumns().add(columna);
        }

        public Columna<V> ancho(double ancho) {
            if (ancho < columna.getMinWidth()) {
                columna.setMinWidth(ancho); // si no, se quedaría en su mínimo y la tabla se pasaría de ancho
            }
            columna.setPrefWidth(ancho);
            return this;
        }

        public Columna<V> minimo(double minimo) {
            columna.setMinWidth(minimo);
            return this;
        }

        /** Toma el espacio libre de la tabla (normalmente el nombre). Si hay varias, se lo reparten. */
        public Columna<V> flexible(double minimo) {
            flexibles.put(columna, minimo);
            columna.setMinWidth(Math.floor(minimo * ENCOGIMIENTO_FLEXIBLE));
            return this;
        }

        public Columna<V> numero() {
            columna.getStyleClass().add("columna-numero");
            return this;
        }

        public Columna<V> clase(String clase) {
            columna.getStyleClass().add(clase);
            if ("columna-fuerte".equals(clase) && columna.getMinWidth() >= 96) {
                columna.setMinWidth(106); // en negrita ocupa más: «$2,420.00» salía cortado
            }
            return this;
        }

        public Columna<V> orden(Comparator<V> comparador) {
            columna.setComparator(comparador);
            columna.setSortable(true);
            return this;
        }

        /** Ayuda al pasar el mouse sobre el encabezado (no sustituye un título claro). */
        public Columna<V> ayuda(String texto) {
            columna.getProperties().put("ayuda", texto);
            return this;
        }

        /** Oculta al inicio; se puede mostrar desde el menú de columnas de la tabla. */
        public Columna<V> oculta() {
            columna.setVisible(false);
            tabla.setTableMenuButtonVisible(true);
            return this;
        }

        /** Sale en el Excel aunque esté oculta: su dato ya se ve junto con el de otra columna. */
        public Columna<V> siempreEnExcel() {
            columna.getProperties().put(SIEMPRE_EN_EXCEL, Boolean.TRUE);
            return this;
        }

        /** Texto con que la columna sale al exportar (las columnas de nodos no se exportan si no se indica). */
        public Columna<V> exportar(Function<T, String> texto) {
            exportarColumna(columna, texto);
            return this;
        }

        public TableColumn<T, V> columna() {
            return columna;
        }
    }

    /** Columna que arma la página con su propia celda: su ancho se reparte igual que el de las demás. */
    public <V> Columna<V> agregar(TableColumn<T, V> columna) {
        return new Columna<>(columna);
    }

    /** Texto simple. Ordena alfabéticamente en español. */
    public Columna<String> texto(String titulo, Function<T, String> valor) {
        TableColumn<T, String> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(valor.apply(f.getValue())));
        c.setComparator(Texto.ORDEN);
        c.setCellFactory(col -> new CeldaTexto<>(Function.identity(), null, false));
        return new Columna<>(c).exportar(valor);
    }

    /** Texto principal con una línea secundaria debajo; muestra el texto completo al pasar el mouse. */
    public Columna<String> dosLineas(String titulo, Function<T, String> principal, Function<T, String> secundaria) {
        TableColumn<T, String> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(principal.apply(f.getValue())));
        c.setComparator(Texto.ORDEN);
        c.setCellFactory(col -> new CeldaTexto<>(Function.identity(), secundaria, true));
        return new Columna<>(c).exportar(f -> {
            String a = principal.apply(f);
            String b = secundaria == null ? null : secundaria.apply(f);
            return b == null || b.isBlank() ? a : (a == null ? "" : a) + " · " + b;
        });
    }

    /**
     * Producto con el ícono de su categoría a la izquierda: nombre arriba y detalle abajo.
     * El ícono ayuda a ubicar el producto de un vistazo; el texto exportado no cambia.
     */
    public Columna<String> producto(String titulo, Function<T, String> principal, Function<T, String> secundaria,
                                    Function<T, String> categoria) {
        Columna<String> col = dosLineas(titulo, principal, secundaria);
        col.columna().setCellFactory(c -> new CeldaTexto<>(Function.identity(), secundaria, true, categoria));
        return col;
    }

    /** Texto con un ícono a la izquierda (categorías de gasto, tipos…): se reconoce de un vistazo. */
    public Columna<String> textoConIcono(String titulo, Function<T, String> valor, Function<T, String> icono) {
        TableColumn<T, String> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(valor.apply(f.getValue())));
        c.setComparator(Texto.ORDEN);
        c.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String v, boolean vacio) {
                super.updateItem(v, vacio);
                T fila = vacio ? null : fila(this);
                if (vacio || v == null || fila == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                setText(v);
                String nombre = icono.apply(fila);
                FontIcon i = nombre == null ? null : new FontIcon(nombre);
                if (i != null) {
                    i.getStyleClass().add("icono-celda");
                }
                setGraphic(i);
                setGraphicTextGap(8);
            }
        });
        return new Columna<>(c).exportar(valor);
    }

    /** Texto largo que puede recortarse: el completo aparece en la ayuda. */
    public Columna<String> textoLargo(String titulo, Function<T, String> valor) {
        TableColumn<T, String> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(valor.apply(f.getValue())));
        c.setComparator(Texto.ORDEN);
        c.setCellFactory(col -> new CeldaTexto<>(Function.identity(), null, true));
        return new Columna<>(c).exportar(valor);
    }

    /** Importe en centavos: alineado a la derecha y ordenado como número. */
    public Columna<Long> dinero(String titulo, Function<T, Long> centavos) {
        TableColumn<T, Long> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(centavos.apply(f.getValue())));
        c.setCellFactory(col -> new CeldaFormato<>(v -> v == null ? "—" : Dinero.formatear(v)));
        // Un importe recortado («$277.…») engaña: no se encoge de más.
        return new Columna<>(c).numero().ancho(120).minimo(96).exportar(f -> {
            Long v = centavos.apply(f);
            return v == null ? "" : Dinero.formatear(v);
        });
    }

    /** Cantidad con su unidad: ordena primero por unidad (piezas, kilos) y luego por cantidad. */
    public record Cantidad(Unidad unidad, BigDecimal valor) implements Comparable<Cantidad> {

        @Override
        public int compareTo(Cantidad otra) {
            int u = unidad.compareTo(otra.unidad);
            return u != 0 ? u : valor.compareTo(otra.valor);
        }

        @Override
        public String toString() {
            return Cantidades.formatear(unidad, valor);
        }
    }

    /** Cantidad en unidad base con su unidad visible ("1,250 g", "12 pzas"). */
    public Columna<Cantidad> cantidad(String titulo, Function<T, BigDecimal> cantidad, Function<T, Unidad> unidad) {
        TableColumn<T, Cantidad> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> {
            BigDecimal v = cantidad.apply(f.getValue());
            return new ReadOnlyObjectWrapper<>(v == null ? null : new Cantidad(unidad.apply(f.getValue()), v));
        });
        c.setComparator(Comparator.nullsFirst(Comparator.naturalOrder()));
        c.setCellFactory(col -> new CeldaFormato<>(v -> v == null ? "—" : v.toString()));
        return new Columna<>(c).numero().ancho(120).exportar(f -> {
            BigDecimal v = cantidad.apply(f);
            return v == null ? "" : Cantidades.formatear(unidad.apply(f), v);
        });
    }

    /** Cantidad con una línea secundaria debajo (ej. la existencia y su mínimo); ordena por la cantidad. */
    public Columna<Cantidad> cantidad(String titulo, Function<T, BigDecimal> cantidad, Function<T, Unidad> unidad,
                                      Function<T, String> secundaria) {
        Columna<Cantidad> columna = cantidad(titulo, cantidad, unidad);
        columna.columna().setCellFactory(col -> new CeldaTexto<>(Cantidad::toString, secundaria, false));
        return columna;
    }

    /**
     * Valor que se ordena por sí mismo y se muestra con ayuda de la fila (ej. costo "$98.90 / kg",
     * que ordena por centavos y toma la unidad del producto).
     */
    public <V extends Comparable<V>> Columna<V> formato(String titulo, Function<T, V> valor,
                                                       java.util.function.BiFunction<T, V, String> formato) {
        TableColumn<T, V> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(valor.apply(f.getValue())));
        c.setComparator(Comparator.nullsFirst(Comparator.naturalOrder()));
        c.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void layoutChildren() {
                super.layoutChildren();
                if (!isEmpty()) {
                    cuidarCifra(this, this);
                }
            }

            @Override
            protected void updateItem(V v, boolean vacio) {
                super.updateItem(v, vacio);
                setGraphic(null);
                T fila = vacio ? null : fila(this);
                setText(fila == null ? null : formato.apply(fila, v));
            }
        });
        return new Columna<>(c).exportar(f -> formato.apply(f, valor.apply(f)));
    }

    /** Número cualquiera (conteos, porcentajes) alineado a la derecha y ordenado como número. */
    public <N extends Number & Comparable<N>> Columna<N> numero(String titulo, Function<T, N> valor,
                                                                Function<N, String> formato) {
        TableColumn<T, N> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(valor.apply(f.getValue())));
        c.setCellFactory(col -> new CeldaFormato<>(v -> v == null ? "—" : formato.apply(v)));
        return new Columna<>(c).numero().ancho(96).exportar(f -> {
            N v = valor.apply(f);
            return v == null ? "" : formato.apply(v);
        });
    }

    /** Fecha y hora; ordena cronológicamente. */
    public Columna<Instant> fecha(String titulo, Function<T, Instant> valor, DateTimeFormatter formato) {
        TableColumn<T, Instant> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(valor.apply(f.getValue())));
        DateTimeFormatter fmt = formato == null ? FECHA_HORA : formato;
        c.setCellFactory(col -> new CeldaFormato<>(v -> v == null ? "—" : fmt.format(v.atZone(ZoneId.systemDefault()))));
        c.setComparator(Comparator.nullsFirst(Comparator.naturalOrder()));
        c.getProperties().put(SIN_ENCOGER, true); // «25/12/2026…» no dice la hora
        return new Columna<>(c).ancho(140).exportar(f -> {
            Instant v = valor.apply(f);
            return v == null ? "" : FECHA_EXPORTAR.format(v.atZone(ZoneId.systemDefault()));
        });
    }

    /** Fecha con una línea secundaria debajo (ej. el día y, abajo, la hora); ordena cronológicamente. */
    public Columna<Instant> fecha(String titulo, Function<T, Instant> valor, DateTimeFormatter formato,
                                  Function<T, String> secundaria) {
        Columna<Instant> columna = fecha(titulo, valor, formato);
        DateTimeFormatter fmt = formato == null ? FECHA_HORA : formato;
        columna.columna().setCellFactory(col -> new CeldaTexto<>(v -> fmt.format(v.atZone(ZoneId.systemDefault())),
                secundaria, false));
        return columna;
    }

    /** Etiqueta de estado; ordena por el valor (enumeración, texto) que la produce. */
    public <V extends Comparable<V>> Columna<V> etiqueta(String titulo, Function<T, V> valor, Function<V, String> texto,
                                                        Function<V, Etiqueta.Tono> tono) {
        TableColumn<T, V> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(valor.apply(f.getValue())));
        c.setComparator(Comparator.nullsFirst(Comparator.naturalOrder()));
        c.setCellFactory(col -> new TableCell<>() {
            private final Label etiqueta = Etiqueta.de("", Etiqueta.Tono.NEUTRO);

            @Override
            protected void updateItem(V v, boolean vacio) {
                super.updateItem(v, vacio);
                setText(null);
                if (vacio || v == null || texto.apply(v) == null) {
                    setGraphic(null);
                    return;
                }
                Etiqueta.aplicar(etiqueta, texto.apply(v), tono.apply(v));
                setGraphic(etiqueta);
            }
        });
        c.getProperties().put(SIN_ENCOGER, Boolean.TRUE);
        return new Columna<>(c).ancho(140).exportar(f -> {
            V v = valor.apply(f);
            return v == null || texto.apply(v) == null ? "" : texto.apply(v);
        });
    }

    /**
     * Celda con un nodo propio (varias etiquetas, etc.). Para contenidos que cambian poco: el nodo
     * se crea al mostrar cada fila y el anterior se descarta (no lleva escuchas que lo retengan).
     */
    public Columna<T> nodo(String titulo, Function<T, Node> fabrica) {
        TableColumn<T, T> c = new TableColumn<>(titulo);
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(f.getValue()));
        c.setSortable(false);
        c.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(T item, boolean vacio) {
                super.updateItem(item, vacio);
                setText(null);
                setGraphic(vacio || item == null ? null : fabrica.apply(item));
            }
        });
        return new Columna<>(c);
    }

    /** Acciones de la fila: botones de ícono con nombre accesible y, si hay, un menú «Más acciones». */
    @SafeVarargs
    public final Columna<T> acciones(Accion<T>... acciones) {
        TableColumn<T, T> c = new TableColumn<>("");
        c.setCellValueFactory(f -> new ReadOnlyObjectWrapper<>(f.getValue()));
        c.setSortable(false);
        c.setReorderable(false);
        c.setResizable(false);
        c.setCellFactory(col -> new CeldaAcciones(List.of(acciones)));
        long botones = java.util.Arrays.stream(acciones).filter(a -> !a.enMenu()).count();
        boolean hayMenu = java.util.Arrays.stream(acciones).anyMatch(Accion::enMenu);
        double ancho = 14 + 34 * (botones + (hayMenu ? 1 : 0));
        String nombre = nombrePrincipal(List.of(acciones));
        double compacto = ancho;
        if (nombre != null) {
            c.getProperties().put(ANCHO_COMPACTO, compacto);
            ancho += 16 + nombre.length() * 7.2;
        }
        Columna<T> columna = new Columna<>(c).clase("columna-acciones");
        columna.ancho(ancho).minimo(compacto);
        return columna;
    }

    /**
     * La acción principal de la fila (la primera, si no es peligrosa) lleva su nombre escrito y no solo
     * el ícono: quien empieza no tiene que adivinar qué hace cada dibujito.
     */
    private static <T> String nombrePrincipal(List<Accion<T>> acciones) {
        for (Accion<T> a : acciones) {
            if (a.enMenu()) {
                continue;
            }
            if (a.peligro()) {
                return null;
            }
            try {
                String t = a.texto().apply(null);
                return t == null || t.isBlank() || t.length() > 18 ? null : t;
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    private static <T> T fila(TableCell<T, ?> celda) {
        int i = celda.getIndex();
        List<T> items = celda.getTableView() == null ? List.of() : celda.getTableView().getItems();
        return i >= 0 && i < items.size() ? items.get(i) : null;
    }

    /** Texto con línea secundaria opcional; las etiquetas se crean una vez por celda. */
    private final class CeldaTexto<V> extends TableCell<T, V> {

        private final Function<V, String> texto;
        private final Function<T, String> secundaria;
        private final boolean ayuda;
        private final Label principal = new Label();
        private final Label segunda = new Label();
        private final VBox caja = new VBox(1, principal, segunda);
        private final Tooltip tooltip = new Tooltip();
        private final Function<T, String> categoria;
        private final HBox conIcono = new HBox();

        CeldaTexto(Function<V, String> texto, Function<T, String> secundaria, boolean ayuda) {
            this(texto, secundaria, ayuda, null);
        }

        CeldaTexto(Function<V, String> texto, Function<T, String> secundaria, boolean ayuda,
                   Function<T, String> categoria) {
            this.categoria = categoria;
            conIcono.getStyleClass().add("celda-con-icono");
            conIcono.setMinWidth(0);
            principal.wrapTextProperty().bind(filasAltas);
            HBox.setHgrow(caja, javafx.scene.layout.Priority.ALWAYS);
            this.texto = texto;
            this.secundaria = secundaria;
            this.ayuda = ayuda;
            principal.getStyleClass().add("celda-principal");
            segunda.getStyleClass().add("celda-secundaria");
            segunda.managedProperty().bind(segunda.visibleProperty());
            caja.setAlignment(Pos.CENTER_LEFT);
            caja.setMinWidth(0);
            principal.setMinWidth(0);
            segunda.setMinWidth(0);
            tooltip.setWrapText(true);
            tooltip.setMaxWidth(420);
            // Un nombre o una descripción que no cabe usa el segundo renglón de la fila antes de cortarse.
            setWrapText(true);
        }

        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            if (isEmpty() || getTableColumn() == null) {
                return;
            }
            boolean cifra = getStyleClass().contains("columna-numero")
                    || Boolean.TRUE.equals(getTableColumn().getProperties().get(SIN_ENCOGER));
            if (cifra) {
                cuidarCifra(this, secundaria == null ? new javafx.scene.control.Labeled[]{this}
                        : new javafx.scene.control.Labeled[]{principal, segunda});
            } else if (secundaria != null && getGraphic() != null) {
                double renglones = caja.getWidth() <= 0 || caja.getWidth() >= NOMBRE_ANGOSTO ? 1
                        : anchoTexto(principal) / caja.getWidth();
                pedirRenglones(renglones, 1);
                if (filasAltas.get()) { // el nombre usa todo el alto de la fila
                    ((Region) getGraphic()).resizeRelocate(snappedLeftInset(), 0,
                            getWidth() - snappedLeftInset() - snappedRightInset(), getHeight());
                }
            } else if (secundaria == null && !ayuda && getText() != null && getText().length() <= NOMBRE_LARGO) {
                double ancho = getWidth() - snappedLeftInset() - snappedRightInset();
                pedirRenglones(ancho <= 0 ? 1 : anchoTexto(this) / ancho, 0);
            }
        }

        @Override
        protected void updateItem(V valor, boolean vacio) {
            super.updateItem(valor, vacio);
            if (vacio || valor == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
                return;
            }
            String t = texto.apply(valor);
            if (secundaria == null) {
                setText(t);
                setGraphic(null);
            } else {
                T fila = fila(this);
                String s = fila == null ? null : secundaria.apply(fila);
                principal.setText(t);
                segunda.setText(s == null ? "" : s);
                segunda.setVisible(s != null && !s.isBlank());
                caja.setAlignment(getStyleClass().contains("columna-numero") ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                setText(null);
                if (categoria == null) {
                    setGraphic(caja);
                } else {
                    conIcono.getChildren().setAll(IconoCategoria.crear(fila == null ? null : categoria.apply(fila), t, 30),
                            caja);
                    setGraphic(conIcono);
                }
                t = s == null || s.isBlank() ? t : t + "\n" + s;
            }
            if (ayuda && t != null && !t.isBlank()) {
                tooltip.setText(t);
                setTooltip(tooltip);
            } else {
                setTooltip(null);
            }
        }
    }

    /** Valor formateado como texto (importes, números, fechas). */
    private final class CeldaFormato<V> extends TableCell<T, V> {

        private final Function<V, String> formato;

        CeldaFormato(Function<V, String> formato) {
            this.formato = formato;
        }

        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            if (!isEmpty()) {
                cuidarCifra(this, this);
            }
        }

        @Override
        protected void updateItem(V valor, boolean vacio) {
            super.updateItem(valor, vacio);
            setGraphic(null);
            setText(vacio ? null : formato.apply(valor));
        }
    }

    /** Botones creados una vez; en cada fila solo cambia cuáles se ven y su descripción. */
    private final class CeldaAcciones extends TableCell<T, T> {

        private final List<Accion<T>> acciones;
        private final List<Button> botones = new ArrayList<>();
        private final List<MenuItem> entradas = new ArrayList<>();
        private final HBox caja = new HBox(2);
        private MenuButton mas;

        CeldaAcciones(List<Accion<T>> acciones) {
            this.acciones = acciones;
            caja.getStyleClass().add("acciones-fila");
            caja.setAlignment(Pos.CENTER_RIGHT);
            String nombre = nombrePrincipal(acciones);
            for (Accion<T> a : acciones) {
                if (a.enMenu()) {
                    if (mas == null) {
                        mas = new MenuButton(null, new FontIcon("mdi2d-dots-horizontal"));
                        mas.getStyleClass().addAll("flat", "boton-icono", "boton-mas");
                        mas.setAccessibleText("Más acciones");
                        mas.setTooltip(new Tooltip("Más acciones"));
                        mas.setOnShowing(e -> prepararMenu());
                    }
                    MenuItem m = new MenuItem();
                    m.setGraphic(new FontIcon(a.icono()));
                    if (a.peligro()) {
                        m.getStyleClass().add("peligro");
                    }
                    m.setOnAction(e -> {
                        T item = getItem();
                        if (item != null) {
                            a.ejecutar().accept(item);
                        }
                    });
                    entradas.add(m);
                    mas.getItems().add(m);
                } else {
                    Button b = new Button(null, new FontIcon(a.icono()));
                    b.getStyleClass().addAll("flat", "boton-icono");
                    if (a.peligro()) {
                        b.getStyleClass().add("danger");
                    }
                    if (nombre != null && botones.isEmpty()) {
                        b.setText(nombre);
                        b.getStyleClass().remove("boton-icono");
                        b.getStyleClass().add("boton-fila-nombre");
                        b.contentDisplayProperty().bind(javafx.beans.binding.Bindings.when(compacta)
                                .then(ContentDisplay.GRAPHIC_ONLY).otherwise(ContentDisplay.LEFT));
                        b.setMinWidth(Region.USE_PREF_SIZE);
                    } else {
                        b.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                    }
                    b.setTooltip(new Tooltip());
                    b.managedProperty().bind(b.visibleProperty());
                    b.setOnAction(e -> {
                        T item = getItem();
                        if (item != null) {
                            a.ejecutar().accept(item);
                        }
                    });
                    botones.add(b);
                    caja.getChildren().add(b);
                }
            }
            if (mas != null) {
                caja.getChildren().add(mas);
                mas.setMinSize(32, 32);
                mas.setPrefSize(32, 32);
                mas.setMaxSize(32, 32);
            }
            caja.setMinWidth(Region.USE_PREF_SIZE);
        }

        private void prepararMenu() {
            T item = getItem();
            int i = 0;
            for (Accion<T> a : acciones) {
                if (a.enMenu()) {
                    MenuItem m = entradas.get(i++);
                    m.setText(item == null ? "" : a.texto().apply(item));
                    m.setVisible(item != null && a.visible().test(item));
                }
            }
        }

        @Override
        protected void updateItem(T item, boolean vacio) {
            super.updateItem(item, vacio);
            setText(null);
            if (vacio || item == null) {
                setGraphic(null);
                return;
            }
            int i = 0;
            for (Accion<T> a : acciones) {
                if (!a.enMenu()) {
                    Button b = botones.get(i++);
                    String texto = a.texto().apply(item);
                    b.setVisible(a.visible().test(item));
                    b.setAccessibleText(texto);
                    b.getTooltip().setText(texto);
                }
            }
            if (mas != null) {
                boolean alguna = acciones.stream().anyMatch(a -> a.enMenu() && a.visible().test(item));
                mas.setVisible(alguna);
            }
            setGraphic(caja);
        }
    }
}
