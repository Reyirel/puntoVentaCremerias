package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.Presentacion;
import com.cremerias.puntoventa.model.ProductoCatalogo;
import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.IconoCategoria;
import com.cremerias.puntoventa.ui.componentes.Texto;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * ComboBox de productos que filtra mientras se escribe (sin importar acentos), por nombre, clave,
 * código de inventario o código de barras de cualquier presentación.
 * <ul>
 *   <li>La lista resalta el producto que tomará Enter: empieza en el que mejor coincide.</li>
 *   <li>Al cambiar de campo sin elegir de la lista basta con lo que lo distinga: «panela» es «Queso
 *       panela» si no hay otra ({@link #buscar}).</li>
 *   <li>Escribir encima de un producto ya elegido busca otro; lo escrito nunca se borra solo.</li>
 *   <li>Con el lector, un código que es de un solo producto lo elige sin abrir la lista.</li>
 * </ul>
 */
public final class SelectorProducto {

    /** Todos los productos entre los que se busca (en {@code combo.getProperties()}). */
    private static final String TODOS = "selector.todos";

    /** Clave de la presentación cuyo código se escaneó (en {@code combo.getProperties()}). */
    static final String PRESENTACION_ESCANEADA = "selector.presentacionEscaneada";

    /** Qué hacer al leer un código con el lector (en {@code combo.getProperties()}). */
    private static final String AL_LEER = "selector.alLeer";

    private SelectorProducto() {
    }

    public static ComboBox<ProductoCatalogo> crear(List<ProductoCatalogo> productos) {
        List<ProductoCatalogo> todos = new ArrayList<>(productos);
        ComboBox<ProductoCatalogo> combo = new ComboBox<>(FXCollections.observableArrayList(todos));
        combo.getProperties().put(TODOS, todos);
        combo.setEditable(true);
        combo.setPromptText("Escribe o escanea un producto");
        combo.setVisibleRowCount(12);
        combo.setConverter(new StringConverter<>() {
            @Override
            public String toString(ProductoCatalogo p) {
                return p == null ? "" : p.nombre();
            }

            @Override
            public ProductoCatalogo fromString(String texto) {
                return esElElegido(combo, texto) ? combo.getValue() : buscar(todos, texto);
            }
        });
        combo.setCellFactory(l -> new Opcion());
        Label ninguno = new Label("No hay ningún producto con ese nombre o código.");
        ninguno.getStyleClass().add("campo-ayuda");
        combo.setPlaceholder(ninguno);

        boolean[] ajustando = new boolean[1];
        combo.getEditor().textProperty().addListener((o, antes, texto) -> {
            if (!ajustando[0] && !esElElegido(combo, texto)) {
                Platform.runLater(() -> alEscribir(combo, todos, ajustando));
            }
        });
        // Con un producto ya elegido, la lista se abre completa: es para cambiarlo por otro.
        combo.setOnShowing(e -> {
            if (combo.getValue() != null && combo.getItems().size() < todos.size()) {
                combo.setItems(FXCollections.observableArrayList(todos));
            }
        });
        combo.setOnShown(e -> ubicar(combo));
        // Sin producto elegido, al soltar Enter el ComboBox borraría lo escrito.
        combo.addEventFilter(KeyEvent.KEY_RELEASED, e -> {
            if (e.getCode() == KeyCode.ENTER && combo.getValue() == null) {
                e.consume();
            }
        });
        return combo;
    }

    private static boolean esElElegido(ComboBox<ProductoCatalogo> combo, String texto) {
        return combo.getValue() != null && combo.getValue().nombre().equals(texto);
    }

    private static void alEscribir(ComboBox<ProductoCatalogo> combo, List<ProductoCatalogo> todos, boolean[] ajustando) {
        TextField campo = combo.getEditor();
        String texto = campo.getText();
        if (esElElegido(combo, texto)) {
            return;
        }
        if (combo.getValue() != null) {
            // Se escribe otro encima: el anterior deja de estar elegido (eso vacía el campo) y lo escrito se queda.
            int cursor = campo.getCaretPosition();
            ajustando[0] = true;
            combo.setValue(null);
            campo.setText(texto);
            campo.positionCaret(cursor);
            ajustando[0] = false;
        }
        String t = Texto.normalizar(texto);
        // Un código de barras exacto (el lector lo escribe completo de golpe) que es de un solo
        // producto: se elige solo. Las claves cortas no, para no interrumpir a quien teclea "201".
        List<ProductoCatalogo> exactos = t.length() < 6 ? List.of()
                : todos.stream().filter(p -> porCodigoBarras(p, t)).toList();
        String codigo = exactos.isEmpty() ? codigoPegado(todos, t) : t;
        if (exactos.isEmpty() && codigo != null) {
            exactos = todos.stream().filter(p -> porCodigoBarras(p, codigo)).toList();
        }
        if (exactos.size() == 1) {
            combo.hide();
            elegir(combo, exactos.getFirst(), codigo);
            campo.setText(exactos.getFirst().nombre());
            campo.end();
            Dialogo.codigoLeido();
            if (combo.getProperties().get(AL_LEER) instanceof Runnable seguir) {
                Platform.runLater(seguir);
            }
            return;
        }
        // Lista nueva en cada cambio: filtrar la misma le cambia al ComboBox el producto elegido por posición.
        combo.setItems(FXCollections.observableArrayList(sugerencias(todos, t)));
        ubicar(combo);
        if (!t.isEmpty() && !combo.isShowing() && combo.isFocused()) {
            combo.show();
        }
    }

    /**
     * La lista se coloca en el producto elegido o, si no hay, en el primero, que queda resaltado: es el
     * que tomará Enter mientras no se elija otro con las flechas o el mouse.
     */
    private static void ubicar(ComboBox<ProductoCatalogo> combo) {
        if (!combo.getItems().isEmpty() && combo.getSkin() instanceof ComboBoxListViewSkin<?> piel
                && piel.getPopupContent() instanceof ListView<?> lista) {
            int elegido = combo.getValue() == null ? -1 : combo.getItems().indexOf(combo.getValue());
            if (elegido < 0) {
                lista.getFocusModel().focus(0);
            }
            lista.scrollTo(Math.max(0, elegido - 2));
        }
    }

    /** Lo deja elegido y, si lo escrito es el código de una de sus presentaciones (la caja de 12), la recuerda. */
    private static void elegir(ComboBox<ProductoCatalogo> combo, ProductoCatalogo producto, String escrito) {
        combo.getProperties().put(PRESENTACION_ESCANEADA, producto.presentaciones().stream()
                .filter(pr -> pr.codigoBarras() != null && pr.codigoBarras().equalsIgnoreCase(escrito))
                .findFirst().orElse(null));
        combo.setValue(producto);
    }

    /** Agrega un producto recién dado de alta y lo deja elegido. */
    static void agregarYElegir(ComboBox<ProductoCatalogo> combo, ProductoCatalogo nuevo) {
        todos(combo).add(nuevo);
        combo.getItems().add(nuevo);
        combo.setValue(nuevo);
        combo.getEditor().setText(nuevo.nombre());
    }

    /** Los productos entre los que busca este selector. */
    @SuppressWarnings("unchecked")
    static List<ProductoCatalogo> todos(ComboBox<ProductoCatalogo> combo) {
        return (List<ProductoCatalogo>) combo.getProperties().get(TODOS);
    }

    /** Presentación del último código escaneado, si el producto se eligió así; la consume (una vez). */
    static Presentacion presentacionEscaneada(ComboBox<ProductoCatalogo> combo) {
        Object pr = combo.getProperties().remove(PRESENTACION_ESCANEADA);
        return pr instanceof Presentacion p ? p : null;
    }

    /** Producto elegido, o el que se entiende de lo escrito (que entonces queda elegido). */
    public static ProductoCatalogo valor(ComboBox<ProductoCatalogo> combo) {
        if (combo.getValue() == null) {
            String texto = combo.getEditor().getText();
            ProductoCatalogo escrito = buscar(todos(combo), texto);
            if (escrito != null) {
                elegir(combo, escrito, texto.strip());
            }
        }
        return combo.getValue();
    }

    /**
     * El producto del que se trata lo escrito: su nombre completo, su clave o su código, o una parte del
     * nombre que solo tenga él. Si puede ser más de uno, ninguno: se elige de la lista.
     */
    static ProductoCatalogo buscar(List<ProductoCatalogo> productos, String texto) {
        List<ProductoCatalogo> posibles = posibles(productos, texto);
        return posibles.size() == 1 ? posibles.getFirst() : null;
    }

    private static List<ProductoCatalogo> posibles(List<ProductoCatalogo> productos, String texto) {
        String t = Texto.normalizar(texto);
        if (t.isEmpty()) {
            return List.of();
        }
        String codigo = codigoPegado(productos, t);
        return Stream.<Predicate<ProductoCatalogo>>of(p -> Texto.normalizar(p.nombre()).equals(t), p -> porCodigo(p, t),
                        p -> porNombre(p, t), p -> codigo != null && porCodigoBarras(p, codigo))
                .map(regla -> productos.stream().filter(regla).toList())
                .filter(encontrados -> !encontrados.isEmpty())
                .findFirst().orElse(List.of());
    }

    /**
     * Lo que se ofrece al escribir: primero el del código, luego los que empiezan así, luego los que tienen
     * una palabra que empieza así («leche» → «Leche entera» antes que «Dulce de leche») y al final el resto.
     */
    static List<ProductoCatalogo> sugerencias(List<ProductoCatalogo> productos, String texto) {
        String t = Texto.normalizar(texto);
        if (t.isEmpty()) {
            return List.copyOf(productos);
        }
        return productos.stream().filter(p -> porCodigo(p, t) || porNombre(p, t))
                .sorted(Comparator.comparingInt(p -> {
                    String nombre = Texto.normalizar(p.nombre());
                    return porCodigo(p, t) ? 0 : nombre.startsWith(t) ? 1 : nombre.contains(" " + t) ? 2 : 3;
                })).toList();
    }

    /** Al escanear el producto se pasa a la cantidad; y si se escanea estando en la cantidad, es otro producto. */
    static void alLeer(Dialogo d, ComboBox<ProductoCatalogo> combo, TextField cantidad) {
        enterSigue(combo, () -> cantidad, () -> { });
        d.setAlEscanear(codigo -> {
            // Ya había escrito cuánto del anterior: primero se agrega ese, para que no se pierda ni pase al nuevo.
            if (combo.getValue() != null && !cantidad.getText().isBlank() && cantidad.getOnAction() != null) {
                cantidad.fireEvent(new javafx.event.ActionEvent());
                if (combo.getValue() != null) {
                    return; // no se pudo agregar: la ventana ya dice por qué
                }
            }
            cantidad.clear();
            leer(combo, codigo);
        });
    }

    /** Al escanear en {@code combo}, el cursor pasa a otro campo que no es de cantidad. */
    static void alLeer(ComboBox<ProductoCatalogo> combo, javafx.scene.Node siguiente) {
        combo.getProperties().put(AL_LEER, (Runnable) siguiente::requestFocus);
    }

    /** Como si el código se hubiera escaneado con el cursor en el producto. */
    static void leer(ComboBox<ProductoCatalogo> combo, String codigo) {
        combo.requestFocus();
        combo.getEditor().setText(codigo);
        combo.getEditor().end();
        // Si había otro elegido, el Enter del lector elige este antes que el buscador y el cursor no pasaba al que sigue.
        Platform.runLater(() -> {
            if (valor(combo) != null && combo.getProperties().get(AL_LEER) instanceof Runnable seguir) {
                seguir.run();
            }
        });
    }

    /**
     * Al escanear o con Enter, del producto se pasa a lo que sigue si está vacío: el cursor se quedaba en el producto y
     * la cantidad se pegaba a su nombre.
     */
    static Runnable enterSigue(ComboBox<ProductoCatalogo> combo,
                               java.util.function.Supplier<? extends javafx.scene.control.TextInputControl> siguiente,
                               Runnable guardar) {
        java.util.function.BooleanSupplier seguir = () -> {
            var campo = siguiente.get();
            boolean aqui = combo.isFocused() || combo.getEditor().isFocused();
            if (!aqui || valor(combo) == null || campo.getText() != null && !campo.getText().isBlank()) {
                return false;
            }
            combo.hide();
            campo.requestFocus();
            return true;
        };
        combo.getProperties().put(AL_LEER, (Runnable) seguir::getAsBoolean);
        return () -> {
            if (!seguir.getAsBoolean()) {
                guardar.run();
            }
        };
    }

    /** Hay algo elegido o escrito que todavía no se agrega a la lista: no se debe perder al registrar. */
    public static boolean pendiente(ComboBox<ProductoCatalogo> combo) {
        String texto = combo.getEditor().getText();
        return combo.getValue() != null || texto != null && !texto.isBlank();
    }

    /** Qué decir cuando falta el producto: no es lo mismo no haber escrito nada que escribir algo que tienen varios. */
    public static String falta(ComboBox<ProductoCatalogo> combo) {
        return falta(todos(combo), combo.getEditor().getText());
    }

    static String falta(List<ProductoCatalogo> productos, String texto) {
        if (texto == null || texto.isBlank()) {
            return "Elige el producto.";
        }
        int cuantos = posibles(productos, texto).size();
        return cuantos == 0 ? "No hay ningún producto con «" + texto.strip() + "»."
                : "Hay " + cuantos + " productos con «" + texto.strip() + "»: elige uno de la lista.";
    }

    /** El texto es la clave, el código de inventario o el código de barras de una presentación. */
    private static boolean porCodigo(ProductoCatalogo p, String t) {
        return (p.clave() != null && p.clave().equalsIgnoreCase(t))
                || (p.codigoInventario() != null && p.codigoInventario().equalsIgnoreCase(t)) || porCodigoBarras(p, t);
    }

    /** Sus palabras en cualquier orden, y también la marca: «lala entera» es «Leche entera» de Lala. */
    private static boolean porNombre(ProductoCatalogo p, String t) {
        return Texto.contiene(t, p.nombre(), p.marca());
    }

    /**
     * El código que el lector escribió detrás de lo que ya había en el campo: «Leche entera7501234000093». Lo de antes
     * debe ser un nombre completo o no terminar en número: si no, sería parte de otro código más largo.
     */
    private static String codigoPegado(List<ProductoCatalogo> productos, String t) {
        int desde = t.length();
        while (desde > 0 && Character.isDigit(t.charAt(desde - 1))) {
            desde--;
        }
        if (desde == 0 || t.length() - desde < 8) {
            return null;
        }
        String suelto = t.substring(desde);
        if (productos.stream().anyMatch(p -> porCodigoBarras(p, suelto))) {
            return suelto;
        }
        return productos.stream().map(p -> Texto.normalizar(p.nombre()))
                .filter(n -> !n.isEmpty() && t.startsWith(n) && t.length() - n.length() >= 8).map(n -> t.substring(n.length()))
                .filter(resto -> productos.stream().anyMatch(p -> porCodigoBarras(p, resto))).findFirst().orElse(null);
    }

    private static boolean porCodigoBarras(ProductoCatalogo p, String t) {
        return p.presentaciones() != null && p.presentaciones().stream()
                .anyMatch(pr -> pr.codigoBarras() != null && pr.codigoBarras().equalsIgnoreCase(t));
    }

    /**
     * Cada opción con el ícono de su categoría y, debajo, la categoría y la clave: se distinguen de un
     * vistazo «Queso Oaxaca 1 kg» y «Queso Oaxaca a granel».
     */
    private static final class Opcion extends ListCell<ProductoCatalogo> {

        private final Label nombre = new Label();
        private final Label detalle = new Label();
        private final VBox textos = new VBox(1, nombre, detalle);

        private Opcion() {
            getStyleClass().add("opcion-producto");
            nombre.getStyleClass().add("celda-principal");
            detalle.getStyleClass().add("celda-secundaria");
        }

        @Override
        protected void updateItem(ProductoCatalogo p, boolean vacio) {
            super.updateItem(p, vacio);
            setText(null);
            if (vacio || p == null) {
                setGraphic(null);
                return;
            }
            nombre.setText(p.nombre());
            String d = Stream.of(p.categoria(), p.clave() == null ? null : "Clave " + p.clave(),
                            p.unidad() == Unidad.KG ? "a granel" : null,
                            p.porEmpezar(LocalDate.now()) ? "empieza el " + Formatos.FECHA_CORTA.format(p.temporada().desde()) : null)
                    .filter(v -> v != null && !v.isBlank())
                    .collect(Collectors.joining(" · "));
            detalle.setText(d);
            detalle.setVisible(!d.isEmpty());
            detalle.setManaged(!d.isEmpty());
            HBox fila = new HBox(10, IconoCategoria.crear(p.categoria(), p.nombre(), 28), textos);
            fila.setAlignment(Pos.CENTER_LEFT);
            setGraphic(fila);
        }
    }
}
