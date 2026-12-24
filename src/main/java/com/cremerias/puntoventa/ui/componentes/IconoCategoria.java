package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.layout.StackPane;
import org.kordamp.ikonli.javafx.FontIcon;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * Ícono con color para cada categoría de producto: ayuda a ubicar un producto de un vistazo
 * en la caja y en las listas (los quesos siempre con el mismo dibujo y color).
 *
 * <p>El dibujo sale del nombre de la categoría (queso, crema, leche, embutidos…); una categoría
 * que no se reconoce lleva un ícono genérico, pero siempre con el mismo color, para que se
 * distinga de las demás.</p>
 */
public final class IconoCategoria {

    /** Número de tonos definidos en app.css (.icono-categoria.tono-0 … tono-7). */
    static final int TONOS = 8;

    private record Regla(String icono, int tono, List<String> palabras) {
    }

    private static final List<Regla> REGLAS = List.of(
            // Quesos antes que todo: «Panela» empieza como «pan».
            new Regla("mdi2c-cheese", 0, List.of("queso", "quesillo", "panela", "oaxaca", "manchego", "asadero")),
            // Productos concretos primero (el nombre «Chiles jalapeños» gana a la categoría «Abarrotes»).
            new Regla("mdi2c-chili-mild", 4, List.of("chile", "jalapeno", "chipotle")),
            new Regla("mdi2w-water", 5, List.of("agua")),
            new Regla("mdi2c-coffee-outline", 3, List.of("cafe", "chocolate", "atole")),
            new Regla("mdi2g-glass-wine", 1, List.of("rompope", "vino", "licor")),
            new Regla("mdi2f-fruit-grapes-outline", 2, List.of("aceituna", "uva", "pasa")),
            new Regla("mdi2r-rice", 3, List.of("arroz")),
            new Regla("mdi2p-pot-steam", 4, List.of("frijol", "sopa", "consome")),
            new Regla("mdi2b-bottle-tonic-outline", 3, List.of("aceite", "vinagre")),
            new Regla("mdi2b-baguette", 3, List.of("bolillo", "telera", "concha", "pan", "panaderia", "tortilla", "tostada")),
            new Regla("mdi2c-cup", 1, List.of("crema", "nata", "jocoque")),
            new Regla("mdi2c-cow", 2, List.of("leche", "lacteo", "lactea")),
            new Regla("mdi2s-spoon-sugar", 3, List.of("yogur", "yoghurt", "postre", "gelatina", "flan", "cajeta")),
            new Regla("mdi2c-cube-outline", 1, List.of("mantequilla", "margarina", "manteca")),
            new Regla("mdi2s-sausage", 4, List.of("embutido", "jamon", "salchicha", "chorizo", "salami", "tocino", "carne", "pollo")),
            new Regla("mdi2e-egg", 1, List.of("huevo")),
            new Regla("mdi2b-bottle-soda", 5, List.of("bebida", "refresco", "jugo", "soda")),
            new Regla("mdi2c-cookie", 3, List.of("galleta", "botana", "dulceria", "golosina", "snack", "cereal")),
            new Regla("mdi2s-soy-sauce", 4, List.of("enlatado", "lata", "conserva", "abarrote", "salsa")),
            new Regla("mdi2f-food-apple", 2, List.of("fruta", "verdura", "legumbre")),
            new Regla("mdi2s-spray-bottle", 5, List.of("limpieza", "jabon", "detergente", "higiene", "cloro")),
            new Regla("mdi2p-pencil", 6, List.of("papeleria", "papel", "oficina")),
            new Regla("mdi2l-laptop", 7, List.of("tecnologia", "electronica", "accesorio")),
            new Regla("mdi2p-package-variant", 6, List.of("desechable", "empaque", "bolsa", "envase")));

    private static final String GENERICO = "mdi2s-shape-outline";

    private IconoCategoria() {
    }

    /** Nombre del ícono de Ikonli para la categoría. */
    public static String icono(String categoria) {
        return icono(categoria, null);
    }

    /**
     * Ícono para un producto: si su nombre se reconoce (bolillo, huevo, chiles…) lleva su propio
     * dibujo; si no, el de su categoría.
     */
    public static String icono(String categoria, String producto) {
        Regla r = regla(producto);
        if (r == null) {
            r = regla(categoria);
        }
        return r == null ? GENERICO : r.icono();
    }

    /** Tono (0 … 7) de la categoría: fijo para cada nombre. */
    public static int tono(String categoria) {
        Regla r = regla(categoria);
        if (r != null) {
            return r.tono();
        }
        String n = normalizar(categoria);
        return n.isEmpty() ? 6 : Math.floorMod(n.hashCode(), TONOS);
    }

    /** Recuadro de color con el ícono, del tamaño indicado (28 en tablas, 40 en la caja). */
    public static StackPane crear(String categoria, double tamano) {
        return crear(categoria, null, tamano);
    }

    /** Recuadro del producto: dibujo según su nombre (o su categoría) y color de su categoría. */
    public static StackPane crear(String categoria, String producto, double tamano) {
        FontIcon icono = new FontIcon(icono(categoria, producto));
        icono.setIconSize((int) Math.round(tamano * 0.5));
        StackPane caja = new StackPane(icono);
        boolean sinCategoria = categoria == null || categoria.isBlank();
        Regla porNombre = regla(producto);
        int tono = sinCategoria && porNombre != null ? porNombre.tono() : tono(categoria);
        caja.getStyleClass().addAll("icono-categoria", "tono-" + tono);
        caja.setMinSize(tamano, tamano);
        caja.setPrefSize(tamano, tamano);
        caja.setMaxSize(tamano, tamano);
        caja.setFocusTraversable(false);
        // El nombre de la categoría ya se lee en el texto de al lado: el ícono es decorativo.
        caja.setAccessibleText(categoria == null || categoria.isBlank() ? "Sin categoría" : categoria);
        return caja;
    }

    /** El ícono del producto a la izquierda de su contenido (nombre y detalle), para renglones de captura. */
    public static javafx.scene.layout.HBox conIcono(String categoria, String producto, javafx.scene.Node contenido) {
        javafx.scene.layout.HBox fila = new javafx.scene.layout.HBox(10, crear(categoria, producto, 30), contenido);
        fila.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        fila.setMinWidth(0);
        if (contenido instanceof javafx.scene.layout.Region r) {
            r.setMinWidth(0);
            javafx.scene.layout.HBox.setHgrow(r, javafx.scene.layout.Priority.ALWAYS);
        }
        return fila;
    }

    /**
     * Pone el ícono junto a cada categoría de una lista desplegable. La opción «todas» (si se
     * indica) va sin ícono. En una lista editable solo cambia la lista, no el campo de texto.
     */
    public static void enLista(javafx.scene.control.ComboBox<String> combo, String todas) {
        javafx.util.Callback<javafx.scene.control.ListView<String>, javafx.scene.control.ListCell<String>> celdas =
                l -> new javafx.scene.control.ListCell<>() {
                    @Override
                    protected void updateItem(String c, boolean vacio) {
                        super.updateItem(c, vacio);
                        setText(vacio || c == null ? null : c);
                        setGraphic(vacio || c == null || c.equals(todas) ? null : crear(c, 22));
                        setGraphicTextGap(8);
                    }
                };
        combo.setCellFactory(celdas);
        if (!combo.isEditable()) {
            combo.setButtonCell(celdas.call(null));
        }
    }

    private static Regla regla(String categoria) {
        String n = normalizar(categoria);
        if (n.isEmpty()) {
            return null;
        }
        // Se compara el inicio de cada palabra: «pan» reconoce «Pan dulce» pero no «Panela» ni «Champaña».
        String[] palabras = n.split("[^a-z0-9]+");
        for (Regla r : REGLAS) {
            for (String p : r.palabras()) {
                for (String w : palabras) {
                    if (w.startsWith(p)) {
                        return r;
                    }
                }
            }
        }
        return null;
    }

    private static String normalizar(String s) {
        if (s == null) {
            return "";
        }
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).trim();
    }
}
