package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.control.Label;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Etiqueta de estado: texto corto con un icono que ayuda a reconocerlo. El texto siempre dice el estado; el icono
 * y el color solo lo refuerzan (nunca son la única señal).
 *
 * <p>En las listas solo lleva cuadro de color lo que falta o necesita atención: lo que ya está bien queda con su
 * palomita y lo normal como texto, para que resalte lo que hay que atender.
 */
public final class Etiqueta {

    public enum Tono {
        EXITO("exito"), AVISO("aviso"), PELIGRO("peligro"), INFO("info"), NEUTRO("neutro"), ACENTO("acento");

        private final String clase;

        Tono(String clase) {
            this.clase = clase;
        }

        public String clase() {
            return clase;
        }
    }

    private static final String[] CLASES = {"exito", "aviso", "peligro", "info", "neutro", "acento", "tachado"};

    /** Las que llevan el icono de su estado; las demás traen el suyo o ninguno. */
    private static final String CON_FIGURA = "etiqueta.figura";

    private Etiqueta() {
    }

    public static Label de(String texto, Tono tono) {
        Label l = new Label();
        l.getStyleClass().addAll("etiqueta", "de-estado");
        l.getProperties().put(CON_FIGURA, Boolean.TRUE);
        aplicar(l, texto, tono);
        return l;
    }

    /** Con un ícono propio en lugar del de su tono (para estados que se reconocen mejor con un símbolo). */
    public static Label conIcono(String texto, String icono, Tono tono) {
        Label l = new Label();
        l.getStyleClass().addAll("etiqueta", "de-estado");
        l.setGraphic(new FontIcon(icono));
        aplicar(l, texto, tono);
        return l;
    }

    /** Sin ícono (presentaciones, categorías). */
    public static Label simple(String texto, Tono tono) {
        Label l = new Label();
        l.getStyleClass().add("etiqueta");
        aplicar(l, texto, tono);
        return l;
    }

    /** Cambia texto y tono de una etiqueta existente (celdas que se reciclan). */
    public static void aplicar(Label etiqueta, String texto, Tono tono) {
        etiqueta.setText(texto);
        etiqueta.getStyleClass().removeAll(CLASES);
        etiqueta.getStyleClass().add(tono.clase());
        etiqueta.setMinWidth(Label.USE_PREF_SIZE);
        if (etiqueta.getProperties().containsKey(CON_FIGURA)) {
            String figura = figura(texto, tono);
            if (figura == null) {
                etiqueta.setGraphic(null);
            } else if (etiqueta.getGraphic() instanceof FontIcon icono) {
                icono.setIconLiteral(figura);
            } else {
                etiqueta.setGraphic(new FontIcon(figura));
            }
        }
    }

    /** El icono de un estado, o {@code null}: una cantidad («+12 %», «$350.00») se entiende sola. */
    static String figura(String texto, Tono tono) {
        if (texto == null || texto.isEmpty() || !Character.isLetter(texto.charAt(0))) {
            return null;
        }
        if (texto.equals("Por recibir") || texto.startsWith("Viene en camino") || texto.equals("En camino")
                || texto.equals("En ruta")) {
            return "mdi2t-truck-outline";
        }
        return switch (tono) {
            case EXITO -> "mdi2c-check";
            case AVISO, PELIGRO -> "mdi2a-alert-circle-outline";
            case INFO, NEUTRO, ACENTO -> null;
        };
    }

    /** Presentación inactiva o dato que ya no aplica. */
    public static Label tachada(String texto) {
        Label l = simple(texto, Tono.NEUTRO);
        l.getStyleClass().add("tachado");
        return l;
    }
}
