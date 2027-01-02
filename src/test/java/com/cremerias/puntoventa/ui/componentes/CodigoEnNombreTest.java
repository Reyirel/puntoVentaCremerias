package com.cremerias.puntoventa.ui.componentes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Escanear con el cursor en el nombre dejaba el código como nombre del producto. */
class CodigoEnNombreTest {

    private final List<String> leidos = new ArrayList<>();
    private TextField nombre;

    private void escanear(boolean encima, String codigo) {
        String base = encima ? "" : nombre.getText();
        for (int i = 1; i <= codigo.length(); i++) {
            nombre.setText(base + codigo.substring(0, i));
        }
        enter();
    }

    private void enter() {
        Event.fireEvent(nombre, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
    }

    private void enPantalla(Runnable prueba) throws Exception {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException yaEstaba) {
            // otra prueba lo encendió
        } catch (UnsupportedOperationException | LinkageError sinPantalla) {
            Assumptions.abort("sin pantalla");
        }
        CompletableFuture<Void> fin = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                nombre = new TextField();
                Campos.sinCodigos(nombre, leidos::add);
                prueba.run();
                fin.complete(null);
            } catch (Throwable e) {
                fin.completeExceptionally(e);
            }
        });
        fin.get(20, TimeUnit.SECONDS);
    }

    @Test
    void elCodigoSeApartaYElNombreSeQueda() throws Exception {
        enPantalla(() -> {
            nombre.setText("Despensa básica");
            escanear(false, "7501234000093");
            assertEquals("Despensa básica", nombre.getText());
            escanear(true, "7501234000109");
            assertEquals("Despensa básica", nombre.getText());
            nombre.setText("");
            escanear(false, "75012340");
            assertEquals("", nombre.getText());
            assertEquals(List.of("7501234000093", "7501234000109", "75012340"), leidos);
        });
    }

    @Test
    void unNombreConNumerosNoEsUnCodigo() throws Exception {
        enPantalla(() -> {
            nombre.setText("Leche 1000");
            enter();
            assertEquals("Leche 1000", nombre.getText());
            assertEquals(List.of(), leidos);
        });
    }
}
