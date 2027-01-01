package com.cremerias.puntoventa.ui.componentes;

import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.util.Duration;

import java.util.function.Consumer;

/**
 * Un código de barras leído con el cursor en un campo de números: el campo queda como estaba y el código se usa aparte.
 * Sin esto, escanear dos productos seguidos dejaba el segundo código como cantidad del primero (750,123,400 piezas).
 */
public final class LectorEnNumeros {

    /** Lo más que tarda el lector entre letra y letra; ocho números así de seguidos no los escribe una persona. */
    private static final long ENTRE_LETRAS_MS = 100;
    private static final int LARGO_DE_CODIGO = 8;
    private static final double ENTER_TARDE_MS = 250;

    private final Node raiz;
    private final Consumer<String> alLeer;
    private final StringBuilder leido = new StringBuilder();
    private final PauseTransition sinEnter = new PauseTransition(Duration.millis(ENTER_TARDE_MS));
    private TextField campo;
    private String antes;
    private long ultima;

    /** @param raiz lo que contiene los campos; hay que llamar a {@link #enter} cuando se pulsa Enter en él */
    LectorEnNumeros(Node raiz, Consumer<String> alLeer) {
        this.raiz = raiz;
        this.alLeer = alLeer;
        raiz.addEventFilter(KeyEvent.KEY_TYPED, this::letra);
        sinEnter.setOnFinished(e -> enter()); // hay lectores que no mandan Enter
    }

    /** Para una pantalla: vigila también el Enter. */
    public static void en(Node raiz, Consumer<String> alLeer) {
        LectorEnNumeros lector = new LectorEnNumeros(raiz, alLeer);
        raiz.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER && lector.enter()) {
                e.consume();
            }
        });
    }

    private void letra(KeyEvent e) {
        String letra = e.getCharacter();
        Node foco = raiz.getScene() == null ? null : raiz.getScene().getFocusOwner();
        if (!Campos.deNumeros(foco) || letra == null || letra.length() != 1 || Character.isISOControl(letra.charAt(0))) {
            return;
        }
        long ahora = System.currentTimeMillis();
        if (foco != campo || ahora - ultima > ENTRE_LETRAS_MS) {
            campo = (TextField) foco;
            antes = campo.getText();
            leido.setLength(0);
        }
        ultima = ahora;
        leido.append(letra);
        sinEnter.playFromStart();
    }

    /** @return si lo último que entró al campo de números era un código */
    boolean enter() {
        sinEnter.stop();
        TextField donde = campo;
        String codigo = leido.toString();
        campo = null;
        leido.setLength(0);
        if (donde == null || codigo.length() < LARGO_DE_CODIGO) {
            return false;
        }
        donde.setText(antes);
        alLeer.accept(codigo);
        return true;
    }
}
