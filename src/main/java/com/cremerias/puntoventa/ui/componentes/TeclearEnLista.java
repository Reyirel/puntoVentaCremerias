package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.PauseTransition;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;

/**
 * Lista desplegable cómoda: una palomita marca la elegida y, en una larga (45 tiendas y rutas), teclear «men» salta a
 * «La Merced de Mendoza» sin buscar a ojo.
 */
public final class TeclearEnLista {

    private static final String PUESTO = "teclearEnLista";

    private TeclearEnLista() {
    }

    public static <T> void en(ComboBox<T> lista) {
        if (lista.isEditable() || lista.getProperties().putIfAbsent(PUESTO, Boolean.TRUE) != null) {
            return;
        }
        if (lista.getCellFactory() == null) {
            lista.setCellFactory(l -> new Opcion<>(lista));
        }
        StringBuilder escrito = new StringBuilder();
        PauseTransition olvidar = new PauseTransition(Duration.seconds(1.2));
        olvidar.setOnFinished(e -> escrito.setLength(0));
        // Se elige al dejar de teclear: con cada letra se volvería a cargar la pantalla.
        PauseTransition elegir = new PauseTransition(Duration.millis(300));
        elegir.setOnFinished(e -> {
            int i = buscar(lista.getItems().stream().map(t -> lista.getConverter() == null ? String.valueOf(t)
                    : lista.getConverter().toString(t)).toList(), escrito.toString());
            if (i >= 0) {
                lista.getSelectionModel().select(i);
            }
        });
        lista.addEventFilter(KeyEvent.KEY_TYPED, e -> {
            String letra = Texto.normalizar(e.getCharacter());
            if (letra.isBlank() || !Character.isLetterOrDigit(letra.charAt(0)) || e.isControlDown() || e.isAltDown()) {
                return;
            }
            escrito.append(letra);
            olvidar.playFromStart();
            elegir.playFromStart();
        });
        // Enter justo después de teclear cuenta con lo escrito.
        lista.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && !escrito.isEmpty()) {
                elegir.stop();
                elegir.getOnFinished().handle(null);
                escrito.setLength(0);
            }
        });
    }

    /** Un renglón de la lista: el texto empieza donde el del control y la palomita va al final, a la derecha. */
    private static final class Opcion<T> extends ListCell<T> {
        private static final javafx.css.PseudoClass ELEGIDA = javafx.css.PseudoClass.getPseudoClass("elegida");
        private final ComboBox<T> lista;
        private final FontIcon palomita = new FontIcon("mdi2c-check");

        Opcion(ComboBox<T> lista) {
            this.lista = lista;
            getStyleClass().add("opcion-lista");
            setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
            // «Todas las tiendas» suele ser un valor vacío y JavaFX no lo da por elegido: se compara el valor.
            lista.valueProperty().addListener((o, a, b) -> marcar());
        }

        @Override
        protected void updateItem(T valor, boolean vacio) {
            super.updateItem(valor, vacio);
            setText(vacio ? null : lista.getConverter() == null ? String.valueOf(valor)
                    : lista.getConverter().toString(valor));
            setGraphic(vacio ? null : palomita);
            marcar();
        }

        private void marcar() {
            boolean elegida = !isEmpty() && java.util.Objects.equals(getItem(), lista.getValue());
            palomita.setVisible(elegida);
            pseudoClassStateChanged(ELEGIDA, elegida);
        }

        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            if (getGraphic() != null) {
                palomita.setLayoutX(getWidth() - snappedRightInset() - palomita.getLayoutBounds().getMaxX());
            }
        }
    }

    /** La primera con una palabra que empiece así; si no hay, la primera que lo tenga en medio; -1 si ninguna. */
    static int buscar(List<String> opciones, String escrito) {
        String busca = Texto.normalizar(escrito);
        if (busca.isBlank()) {
            return -1;
        }
        int enMedio = -1;
        for (int i = 0; i < opciones.size(); i++) {
            String o = Texto.normalizar(opciones.get(i));
            for (String palabra : o.split("[^\\p{L}\\d]+")) {
                if (palabra.startsWith(busca)) {
                    return i;
                }
            }
            if (enMedio < 0 && o.contains(busca)) {
                enMedio = i;
            }
        }
        return enMedio;
    }
}
