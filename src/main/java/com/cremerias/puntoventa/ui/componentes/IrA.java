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
import java.util.List;

/**
 * «Ir a…» (Ctrl+K): salta a cualquier sección del menú escribiendo parte de su nombre o de su grupo
 * («surt» → Surtidos, «finanzas» → Crédito, Gastos…). Sin acentos ni mayúsculas que estorben;
 * flechas para elegir, Enter para ir, Esc para cerrar.
 */
public final class IrA {

    private IrA() {
    }

    public static void mostrar(Dialogos dialogos, List<MenuLateral.Destino> destinos) {
        Dialogo d = new Dialogo("Ir a…", "Escribe parte del nombre de la sección y presiona Enter.",
                "mdi2c-compass-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);

        CustomTextField buscar = new CustomTextField();
        buscar.setPromptText("Ej. surtidos, nómina, cortes…");
        buscar.setAccessibleText("Buscar sección");
        buscar.setLeft(new FontIcon("mdi2m-magnify"));
        buscar.getStyleClass().add("ir-a-buscar");

        ObservableList<MenuLateral.Destino> visibles = FXCollections.observableArrayList(destinos);
        ListView<MenuLateral.Destino> lista = new ListView<>(visibles);
        lista.getStyleClass().add("ir-a-lista");
        lista.setFixedCellSize(46);
        // La lista mide lo que muestra (hasta 8 renglones): sin hueco vacío cuando quedan pocos.
        lista.prefHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> 46.0 * Math.max(1, Math.min(8, visibles.size())) + 4, visibles));
        lista.setCellFactory(l -> new Celda());
        lista.setPlaceholder(new Label("Ninguna sección se llama así."));
        lista.getSelectionModel().selectFirst();

        Runnable ir = () -> {
            MenuLateral.Destino elegido = lista.getSelectionModel().getSelectedItem();
            if (elegido != null) {
                d.cerrar();
                elegido.ir().run();
            }
        };

        buscar.textProperty().addListener((o, a, texto) -> {
            String q = Texto.normalizar(texto == null ? "" : texto.trim());
            // Primero las que empiezan con lo escrito, luego las que lo contienen (nombre o grupo).
            visibles.setAll(destinos.stream()
                    .filter(x -> q.isEmpty() || Texto.contiene(x.texto(), q) || Texto.contiene(x.grupo(), q))
                    .sorted(Comparator.comparingInt(x -> q.isEmpty() ? 0 : Texto.empieza(x.texto(), q) ? 0
                            : Texto.contiene(x.texto(), q) ? 1 : 2))
                    .toList());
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

    private static final class Celda extends ListCell<MenuLateral.Destino> {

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
            icono.getStyleClass().add("ir-a-icono");
            Region espacio = new Region();
            HBox.setHgrow(espacio, Priority.ALWAYS);
            fila = new HBox(12, icono, new VBox(0, nombre, grupo), espacio, pendientes);
            fila.setAlignment(Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(MenuLateral.Destino d, boolean vacio) {
            super.updateItem(d, vacio);
            setText(null);
            if (vacio || d == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            icono.setIconLiteral(d.icono());
            nombre.setText(d.texto());
            grupo.setText(d.grupo().isBlank() ? "General" : d.grupo());
            pendientes.setText(d.pendientes());
            pendientes.setVisible(!d.pendientes().isBlank());
            setGraphic(fila);
            setAccessibleText(d.texto() + (d.pendientes().isBlank() ? "" : ", " + d.pendientes() + " pendientes"));
        }
    }
}
