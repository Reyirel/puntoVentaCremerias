package com.cremerias.puntoventa.ui.componentes;

import javafx.application.Platform;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElegirUnoTest {

    @Test
    void empiezaSinElegirYUnSegundoClicNoLoQuita() throws Exception {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException yaIniciado) {
            // otra prueba ya abrió JavaFX
        }
        CompletableFuture<Void> fin = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                ElegirUno<String> e = new ElegirUno<>(t -> t, t -> "mdi2s-storefront-outline");
                e.setOpciones(List.of("Centro", "Norte"));
                assertNull(e.getValor());
                ToggleButton norte = (ToggleButton) e.getChildren().get(1);
                norte.fire();
                assertEquals("Norte", e.getValor());
                norte.fire();
                assertEquals("Norte", e.getValor());
                assertTrue(norte.isSelected());
                e.setOpciones(List.of("Centro"));
                assertNull(e.getValor());
                fin.complete(null);
            } catch (Throwable t) {
                fin.completeExceptionally(t);
            }
        });
        fin.get(20, TimeUnit.SECONDS);
    }
}
