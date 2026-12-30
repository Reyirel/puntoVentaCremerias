package com.cremerias.puntoventa.ui.componentes;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/**
 * Una venta abre tres ventanas. Si al cerrarse siguen escuchando a la pantalla principal, se quedan en la memoria, la
 * caja se hace lenta y al final se traba.
 */
class DialogoSeOlvidaTest {

    @BeforeAll
    static void abrirJavaFx() {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException yaIniciado) {
            // otra prueba ya abrió JavaFX
        }
    }

    @Test
    void soloEscuchaALaPrincipalMientrasEstaAbierta() throws Exception {
        CompletableFuture<int[]> oidos = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                TextField a = new TextField();
                TextField b = new TextField();
                StackPane raiz = new StackPane(a, b);
                new Scene(raiz, 1200, 700);
                StackPane ventana = new StackPane();
                int[] veces = new int[4];
                int[] cuando = {0};
                Dialogo.mientrasSeVe(ventana, Scene::focusOwnerProperty, (o, x, y) -> veces[cuando[0]]++);
                a.requestFocus();           // todavía no se abre
                cuando[0] = 1;
                raiz.getChildren().add(ventana);
                b.requestFocus();           // abierta
                cuando[0] = 2;
                raiz.getChildren().remove(ventana);
                a.requestFocus();           // cerrada
                cuando[0] = 3;
                raiz.getChildren().add(ventana);
                b.requestFocus();           // abierta otra vez: escucha una sola vez, no dos
                oidos.complete(veces);
            } catch (Throwable e) {
                oidos.completeExceptionally(e);
            }
        });
        assertArrayEquals(new int[]{0, 1, 0, 1}, oidos.get(10, TimeUnit.SECONDS));
    }
}
