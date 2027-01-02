package com.cremerias.puntoventa.ui.componentes;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.control.DatePicker;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class CalendarioSkinTest {

    /** «Anotar caducidad» abre el calendario de un campo que acaba de aparecer: fallaba y quedaba sin calendario. */
    @Test
    void seAbreAunqueElCampoTodaviaNoSeDibuje() throws Exception {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException yaEstaba) {
            // otra prueba lo encendió
        } catch (UnsupportedOperationException | LinkageError sinPantalla) {
            Assumptions.abort("sin pantalla");
        }
        CompletableFuture<Object> piel = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                DatePicker fecha = new DatePicker();
                fecha.show();
                fecha.setSkin(new CalendarioSkin(fecha));
                piel.complete(fecha.getSkin());
            } catch (Throwable e) {
                piel.completeExceptionally(e);
            }
        });
        assertInstanceOf(CalendarioSkin.class, piel.get(20, TimeUnit.SECONDS));
    }
}
