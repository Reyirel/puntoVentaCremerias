package com.cremerias.puntoventa.ui.componentes;

import javafx.application.Platform;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ayudas para campos de captura numérica. */
public final class Campos {

    private static final String DE_NUMEROS = "campos.deNumeros";

    /** Un nombre no termina en tantos números: eso lo escribió el lector. */
    private static final Pattern CON_CODIGO = Pattern.compile("^(.*?)(\\d{8,14})$");

    private Campos() {
    }

    /** Un código escaneado con el cursor en el nombre va a {@code alLeer} y el nombre se queda como estaba. */
    public static void sinCodigos(TextField nombre, Consumer<String> alLeer) {
        String[] antes = {nombre.getText()};
        nombre.textProperty().addListener((o, x, y) -> {
            // Con el nombre seleccionado, el lector escribe encima: se guarda lo último que no eran puros números.
            if (y != null && !y.isBlank() && !y.matches("\\d+")) {
                antes[0] = y;
            } else if (y == null || y.isEmpty()) {
                antes[0] = "";
            }
        });
        Runnable apartar = () -> {
            Matcher m = CON_CODIGO.matcher(nombre.getText() == null ? "" : nombre.getText().strip());
            if (!m.matches()) {
                return;
            }
            String resto = m.group(1).isBlank() ? antes[0] : m.group(1).strip();
            nombre.setText(resto == null ? "" : resto);
            nombre.end();
            Dialogo.codigoLeido();
            alLeer.accept(m.group(2));
        };
        nombre.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && CON_CODIGO.matcher(nombre.getText().strip()).matches()) {
                e.consume();
                apartar.run();
            }
        });
        nombre.focusedProperty().addListener((o, x, enfocado) -> {
            if (!enfocado) {
                apartar.run();
            }
        });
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
