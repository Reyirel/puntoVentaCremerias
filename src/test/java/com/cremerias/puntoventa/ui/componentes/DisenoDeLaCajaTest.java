package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Ticket;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lo que se corrigió en la pantalla de la caja después de la tercera ronda de probadores. */
class DisenoDeLaCajaTest {

    @BeforeAll
    static void abrirJavaFx() {
        try {
            javafx.application.Platform.startup(() -> { });
        } catch (IllegalStateException yaIniciado) {
            // otra prueba ya abrió JavaFX
        }
    }

    private static KeyEvent enter(javafx.event.EventType<KeyEvent> tipo) {
        return new KeyEvent(tipo, "", "", KeyCode.ENTER, false, false, false, false);
    }

    @Test
    void unEnterSostenidoCuentaUnaSolaVezHastaQueSeSuelta() {
        Dialogos d = new Dialogos(new StackPane());
        assertFalse(d.enterSostenido(enter(KeyEvent.KEY_PRESSED), 1_000));
        assertTrue(d.enterSostenido(enter(KeyEvent.KEY_PRESSED), 1_500), "Windows empieza a repetir");
        assertTrue(d.enterSostenido(enter(KeyEvent.KEY_PRESSED), 1_530));
        assertTrue(d.enterSostenido(enter(KeyEvent.KEY_PRESSED), 2_700), "sigue apretado aunque pase mucho tiempo");
        assertFalse(d.enterSostenido(enter(KeyEvent.KEY_RELEASED), 2_750));
        assertFalse(d.enterSostenido(enter(KeyEvent.KEY_PRESSED), 2_800), "ya se soltó: es otro Enter");
        assertFalse(d.enterSostenido(enter(KeyEvent.KEY_PRESSED), 9_000), "si no se supo que se soltó, no se queda sordo");
    }

    @Test
    void unNombreLargoSeParteYNoEncogeElTicket() {
        String cajero = "María Guadalupe de los Ángeles Hernández Villaseñor Montes de Oca";
        Ticket t = new Ticket("1", "V-1", Instant.now(), "Centro", cajero, List.of(), 1000, List.of(), 0,
                BigDecimal.ONE, false);
        List<TicketTexto.Linea> lineas = TicketTexto.lineasVenta(t);
        assertTrue(lineas.stream().allMatch(l -> l.texto().length() <= TicketTexto.ANCHO));
        String junto = String.join(" ", lineas.stream().map(l -> l.texto().strip()).toList());
        assertTrue(junto.contains("Cajero: " + cajero), junto);
    }

    @Test
    void losCamposTomanElNombreDeSuLetrero() {
        PasswordField clave = new PasswordField();
        TextField conAyuda = new TextField();
        conAyuda.setPromptText("Referencia (opcional)");
        TextField soloCeros = new TextField();
        soloCeros.setPromptText("0.00");
        TextField propio = new TextField();
        propio.setAccessibleText("Piezas");
        Accesibilidad.recorrer(new VBox(new VBox(new Label("Contraseña"), clave), new VBox(conAyuda),
                new VBox(soloCeros), new VBox(new Label("Otro"), propio)));
        assertEquals("Contraseña", Accesibilidad.nombreDe(clave));
        assertEquals("Referencia (opcional)", Accesibilidad.nombreDe(conAyuda));
        assertEquals("", Accesibilidad.nombreDe(soloCeros), "«0.00» no es un nombre");
        assertEquals("Piezas", Accesibilidad.nombreDe(propio));
        assertNull(propio.getAccessibleText(), "Windows lo leería en lugar de lo escrito");
    }
}
