package com.cremerias.puntoventa.ui.componentes;

import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CargadorTest {

    @BeforeAll
    static void javafx() {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException yaEstaba) {
            // otra prueba ya lo arrancó
        }
        Platform.setImplicitExit(false);
    }

    @Test
    void unaPantallaNoEsperaALasQueConsultanLaNube() throws Exception {
        CountDownLatch nube = new CountDownLatch(1);
        CompletableFuture<String> ventas = new CompletableFuture<>();
        Platform.runLater(() -> {
            for (int i = 0; i < 6; i++) {
                new Cargador().cargar(() -> nube.await(30, TimeUnit.SECONDS), x -> { }, e -> { });
            }
            new Cargador().cargar(() -> "ventas", ventas::complete, ventas::completeExceptionally);
        });
        try {
            assertEquals("ventas", ventas.get(5, TimeUnit.SECONDS));
        } finally {
            nube.countDown();
        }
    }

    @Test
    void siFallaAlPintarSeDiceEnVezDeQuedarseCargando() throws Exception {
        CompletableFuture<Throwable> fallo = new CompletableFuture<>();
        Platform.runLater(() -> new Cargador().cargar(() -> 1, x -> {
            throw new IllegalStateException("no se pudo pintar");
        }, fallo::complete));
        assertEquals("no se pudo pintar", fallo.get(5, TimeUnit.SECONDS).getMessage());
    }
}
