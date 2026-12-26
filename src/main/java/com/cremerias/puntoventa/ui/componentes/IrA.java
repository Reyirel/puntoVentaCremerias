package com.cremerias.puntoventa.ui.componentes;

import atlantafx.base.controls.CustomTextField;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * «Ir a…» (Ctrl+K): salta a cualquier sección del menú escribiendo parte de su nombre, de su grupo o de lo
 * que hay ahí («surt» → Surtidos, «finanzas» → Crédito, Gastos…, «contraseñas» → Usuarios), y a lo que más
 * se hace («nuevo usuario», «asignar productos»). Sin acentos ni mayúsculas que estorben; flechas para elegir,
 * Enter para ir, Esc para cerrar.
 */
public final class IrA {

    /** Una sección encontrada y, si fue por otra palabra, cuál («mínimos y máximos»): así se entiende por qué sale. */
    record Resultado(MenuLateral.Destino destino, String palabra) {
    }

    private IrA() {
    }

    /** Primero las que empiezan con lo escrito, luego las que lo contienen, las de otra palabra y las del grupo. */
    static List<Resultado> buscar(List<MenuLateral.Destino> destinos, String texto) {
        String q = Texto.normalizar(texto);
        if (q.isEmpty()) {
            return destinos.stream().map(d -> new Resultado(d, null)).toList();
        }
        Map<Resultado, Integer> orden = new LinkedHashMap<>();
        for (MenuLateral.Destino d : destinos) {
            String palabra = palabra(d, q);
            if (Texto.empieza(d.texto(), q)) {
                orden.put(new Resultado(d, null), 0);
            } else if (Texto.contiene(d.texto(), q)) {
                orden.put(new Resultado(d, null), 1);
            } else if (palabra != null) {
                orden.put(new Resultado(d, palabra), 2);
            } else if (Texto.contiene(d.grupo(), q)) {
                orden.put(new Resultado(d, null), 3);
            }
        }
        return orden.keySet().stream().sorted(Comparator.comparingInt(orden::get)).toList();
    }

    /** La primera de sus otras palabras que empieza con lo escrito («max» → «mínimos y máximos»), o null. */
    private static String palabra(MenuLateral.Destino d, String q) {
        for (String p : d.palabras().split(",")) {
            String n = Texto.normalizar(p);
            if (!n.isEmpty() && (n.startsWith(q) || n.contains(" " + q))) {
                return p.strip();
            }
        }
        return null;
    }

    public static void mostrar(Dialogos dialogos, List<MenuLateral.Destino> destinos) {
        Dialogo d = new Dialogo("Ir a…", "Escribe a dónde quieres ir o qué quieres hacer, y presiona Enter.",
                "mdi2c-compass-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);

        CustomTextField buscar = new CustomTextField();
        buscar.setPromptText("Ej. surtidos, nuevo usuario, mínimos…");
        buscar.setAccessibleText("Buscar sección");
        buscar.setLeft(new FontIcon("mdi2m-magnify"));
        buscar.getStyleClass().add("ir-a-buscar");

        ObservableList<Resultado> visibles = FXCollections.observableArrayList(buscar(destinos, ""));
        ListView<Resultado> lista = new ListView<>(visibles);
        lista.getStyleClass().add("ir-a-lista");
        lista.setFixedCellSize(46);
        // La lista mide lo que muestra (hasta 8 renglones): sin hueco vacío cuando quedan pocos.
        lista.prefHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> 46.0 * Math.max(1, Math.min(8, visibles.size())) + 4, visibles));
        lista.setCellFactory(l -> new Celda());
        lista.setPlaceholder(new Label("No encontramos nada con esa palabra. Prueba con otra."));
        lista.getSelectionModel().selectFirst();

        Runnable ir = () -> {
            Resultado elegido = lista.getSelectionModel().getSelectedItem();
            if (elegido != null) {
                d.cerrar();
                elegido.destino().ir().run();
            }
        };

        buscar.textProperty().addListener((o, a, texto) -> {
            visibles.setAll(buscar(destinos, texto));
            lista.getSelectionModel().selectFirst();
            lista.scrollTo(0);
        });
        // Las flechas mueven la selección sin salir del campo de búsqueda.
        buscar.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            int i = lista.getSelectionModel().getSelectedIndex();
            if (e.getCode() == KeyCode.DOWN && i < visibles.size() - 1) {
                lista.getSelectionModel().select(i + 1);
                lista.scrollTo(Math.max(0, i - 5));
                e.consume();
            } else if (e.getCode() == KeyCode.UP && i > 0) {
                lista.getSelectionModel().select(i - 1);
                lista.scrollTo(Math.max(0, i - 2));
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER) {
                ir.run();
                e.consume();
            }
        });
        lista.setOnMouseClicked(e -> ir.run());
        lista.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                ir.run();
            }
        });

        d.setContenido(new VBox(10, buscar, lista));
        d.setAlConfirmar(ir);
        d.setAlCancelar(d::cerrar);
        d.setFocoInicial(buscar);
        dialogos.mostrar(d);
    }

    private static final class Celda extends ListCell<Resultado> {

        private final FontIcon icono = new FontIcon();
        private final Label nombre = new Label();
        private final Label grupo = new Label();
        private final Label pendientes = new Label();
        private final HBox fila;

        Celda() {
            nombre.getStyleClass().add("ir-a-nombre");
            grupo.getStyleClass().add("ir-a-grupo");
            pendientes.getStyleClass().add("ir-a-pendientes");
            pendientes.managedProperty().bind(pendientes.visibleProperty());
            grupo.managedProperty().bind(grupo.visibleProperty());
            icono.getStyleClass().add("ir-a-icono");
            Region espacio = new Region();
            HBox.setHgrow(espacio, Priority.ALWAYS);
            VBox textos = new VBox(0, nombre, grupo);
            textos.setAlignment(Pos.CENTER_LEFT);
            fila = new HBox(12, icono, textos, espacio, pendientes);
            fila.setAlignment(Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(Resultado r, boolean vacio) {
            super.updateItem(r, vacio);
            setText(null);
            if (vacio || r == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            MenuLateral.Destino d = r.destino();
            icono.setIconLiteral(d.icono());
            nombre.setText(d.texto());
            grupo.setText(String.join(" · ", Stream.of(d.grupo(), r.palabra() == null ? "" : r.palabra())
                    .filter(t -> !t.isBlank()).toList()));
            grupo.setVisible(!grupo.getText().isEmpty());
            pendientes.setText(d.pendientes());
            pendientes.setVisible(!d.pendientes().isBlank());
            setGraphic(fila);
            setAccessibleText(d.texto() + (d.pendientes().isBlank() ? "" : ", " + d.pendientes() + " pendientes"));
        }
    }
}
