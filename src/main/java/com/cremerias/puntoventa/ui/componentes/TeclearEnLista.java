package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.PauseTransition;
import javafx.scene.control.ComboBox;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.util.Duration;

import java.util.List;

/** En una lista larga (45 tiendas y rutas), teclear «men» salta a «La Merced de Mendoza» sin buscar a ojo. */
public final class TeclearEnLista {

    private static final String PUESTO = "teclearEnLista";

    private TeclearEnLista() {
    }

    public static <T> void en(ComboBox<T> lista) {
        if (lista.isEditable() || lista.getProperties().putIfAbsent(PUESTO, Boolean.TRUE) != null) {
            return;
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
