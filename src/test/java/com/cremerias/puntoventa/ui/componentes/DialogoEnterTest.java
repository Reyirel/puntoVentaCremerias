package com.cremerias.puntoventa.ui.componentes;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** En la nómina Enter no hacía nada y todos los sueldos se escribían pegados en el primer campo. */
class DialogoEnterTest {

    @BeforeAll
    static void abrirJavaFx() throws InterruptedException {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException yaIniciado) {
            // otra prueba ya abrió JavaFX
        }
        // Si otra prueba acaba de «escanear», la ventana toma el primer Enter como el del lector (400 ms).
        Thread.sleep(450);
    }

    private static List<String> recorrer(boolean confirma) throws Exception {
        CompletableFuture<List<String>> pasos = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                List<String> paso = new ArrayList<>();
                Dialogo d = new Dialogo("Prueba", null, "mdi2c-check", Dialogo.Tono.ACENTO);
                TextField primero = campo("primero");
                TextField apagado = campo("apagado");
                apagado.setDisable(true);
                TextField oculto = campo("oculto");
                oculto.setVisible(false);
                TextField propio = campo("propio");
                TextField ultimo = campo("último");
                propio.setOnAction(e -> {
                    paso.add("su propio Enter");
                    ultimo.requestFocus();
                });
                d.setContenido(primero, apagado, new VBox(oculto, propio), ultimo);
                Button guardar = d.agregarBoton("Guardar", null, () -> paso.add("guardó"), "accent");
                guardar.setId("guardar");
                if (confirma) {
                    d.setAlConfirmar(() -> paso.add("confirmó"));
                }
                Scene escena = new Scene(d, 900, 600);
                d.applyCss();
                d.layout();
                primero.requestFocus();
                for (int i = 0; i < 4; i++) {
                    Node foco = escena.getFocusOwner();
                    Event.fireEvent(foco, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                    paso.add(escena.getFocusOwner().getId());
                }
                pasos.complete(paso);
            } catch (Throwable e) {
                pasos.completeExceptionally(e);
            }
        });
        return pasos.get(20, TimeUnit.SECONDS);
    }

    @Test
    void conUnObligatorioVacioEnterVaAEseYNoGuardaTodavia() throws Exception {
        CompletableFuture<List<String>> pasos = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                List<String> paso = new ArrayList<>();
                Dialogo d = new Dialogo("Prueba", null, "mdi2c-check", Dialogo.Tono.ACENTO);
                TextField nombre = campo("nombre");
                TextField notas = campo("notas");
                TextField clave = campo("clave");
                d.setContenido(Formulario.campo("Nombre", nombre), Formulario.opcional("Notas", notas), Formulario.campo("Clave", clave));
                d.setAlConfirmar(() -> paso.add("confirmó"));
                Scene escena = new Scene(d, 900, 600);
                d.applyCss();
                nombre.requestFocus();
                for (String escrito : List.of("Ana", "1234")) {
                    TextField foco = (TextField) escena.getFocusOwner();
                    foco.setText(escrito);
                    Event.fireEvent(foco, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                    paso.add(escena.getFocusOwner().getId());
                }
                clave.clear();
                Event.fireEvent(clave, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                pasos.complete(paso);
            } catch (Throwable e) {
                pasos.completeExceptionally(e);
            }
        });
        assertEquals(List.of("clave", "confirmó", "clave", "confirmó"), pasos.get(20, TimeUnit.SECONDS));
    }

    private static TextField campo(String id) {
        TextField t = new TextField();
        t.setId(id);
        return t;
    }

    @Test
    void enterPasaAlSiguienteCampoYDelUltimoAlBoton() throws Exception {
        assertEquals(List.of("propio", "su propio Enter", "último", "guardar", "guardó", "guardar"), recorrer(false));
    }

    @Test
    void siLaVentanaYaConfirmaConEnterSigueIgual() throws Exception {
        assertEquals(List.of("confirmó", "primero"), recorrer(true).subList(0, 2));
    }
}
