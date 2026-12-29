package com.cremerias.puntoventa.ui.componentes;

import javafx.application.Platform;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** El primer número que se escribe al abrir una ventana no se pierde (1.25 kg entraba como .25). */
class PrimerNumeroTest {

    @BeforeAll
    static void abrirJavaFx() {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException yaIniciado) {
            // otra prueba ya abrió JavaFX
        }
    }

    /** Entra el cursor, se escribe la primera tecla enseguida y las demás un instante después. */
    private static String escribir(String tenia, String primera, String resto) throws Exception {
        CompletableFuture<String> quedo = new CompletableFuture<>();
        Platform.runLater(() -> {
            TextField campo = new TextField(tenia);
            Campos.seleccionar(campo);
            campo.replaceSelection(primera);
            Platform.runLater(() -> {
                campo.replaceSelection(resto);
                quedo.complete(campo.getText());
            });
        });
        return quedo.get(10, TimeUnit.SECONDS);
    }

    @Test
    void elPrimerNumeroNoSeBorra() throws Exception {
        assertEquals("1.25", escribir("", "1", ".25"));
    }

    @Test
    void loQueYaTeniaSeReemplaza() throws Exception {
        assertEquals("160", escribir("132.00", "1", "60"));
        assertEquals("160", escribir("132.00", "", "160"));
    }
}
