package com.cremerias.puntoventa.ui.componentes;

import javafx.application.Platform;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;

import java.util.Objects;
import java.util.regex.Pattern;

/** Ayudas para campos de captura numérica. */
public final class Campos {

    private static final String DE_NUMEROS = "campos.deNumeros";

    private Campos() {
    }

    /** Si el campo solo acepta números (cantidades, dinero): ahí nunca va un código de barras. */
    static boolean deNumeros(javafx.scene.Node campo) {
        return campo instanceof TextField && campo.hasProperties() && campo.getProperties().containsKey(DE_NUMEROS);
    }

    /** Solo permite números con hasta {@code decimales} decimales. */
    public static void soloNumeros(TextField campo, int decimales) {
        filtro(campo, decimales);
        seleccionarAlEnfocar(campo);
    }

    /** Cambia cuántos decimales acepta un campo que ya es de números. */
    static void filtro(TextField campo, int decimales) {
        Pattern patron = decimales == 0
                ? Pattern.compile("\\d{0,9}")
                : Pattern.compile("\\d{0,9}(\\.\\d{0," + decimales + "})?");
        campo.getProperties().put(DE_NUMEROS, Boolean.TRUE);
        campo.setTextFormatter(new TextFormatter<>(cambio -> {
            cambio.setText(numero(cambio.getText(), decimales));
            return patron.matcher(cambio.getControlNewText()).matches() ? cambio : null;
        }));
    }

    /**
     * Lo tecleado o pegado, como número. La coma vale como punto: antes se ignoraba y «2,5» kilos se
     * quedaban en 25. Al pegar «$1,250.50» se quitan el signo y la coma de los miles.
     */
    static String numero(String texto, int decimales) {
        if (texto == null || texto.isEmpty()) {
            return texto;
        }
        String t = texto.replaceAll("[$\\s]", "");
        if (t.matches("\\d{1,3}(,\\d{3})+(\\.\\d*)?")) {
            return t.replace(",", "");
        }
        return decimales == 0 ? t : t.replace(',', '.');
    }

    /** Al entrar se selecciona lo que ya tenía, para escribir encima sin borrar. */
    public static void seleccionarAlEnfocar(TextField campo) {
        campo.focusedProperty().addListener((o, antes, ahora) -> {
            if (ahora) {
                seleccionar(campo);
            }
        });
    }

    /**
     * Selecciona todo ahora y otra vez enseguida (un clic quita la selección). Si en ese instante ya se escribió algo,
     * no lo toca: quedaba seleccionado y el segundo número borraba al primero (1.25 kg entraba como .25).
     */
    public static void seleccionar(TextField campo) {
        campo.selectAll();
        String tenia = campo.getText();
        Platform.runLater(() -> {
            if (Objects.equals(tenia, campo.getText())) {
                campo.selectAll();
            }
        });
    }
}
