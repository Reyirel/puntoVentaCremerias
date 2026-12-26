package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;
import java.util.function.Function;

/** Pide un texto corto (nota, motivo...). */
public final class DialogoTexto {

    private DialogoTexto() {
    }

    public static void mostrar(Dialogos dialogos, String titulo, String subtitulo, String icono, String etiqueta,
                               String ejemplo, boolean requerido, String textoConfirmar, Consumer<String> alAceptar) {
        mostrar(dialogos, titulo, subtitulo, icono, etiqueta, ejemplo, requerido, textoConfirmar, texto -> null, alAceptar);
    }

    /**
     * Igual, pero antes de cerrar {@code revisar} puede decir por qué no sirve lo que se escribió: sale
     * bajo el campo y ahí mismo se corrige.
     */
    public static void mostrar(Dialogos dialogos, String titulo, String subtitulo, String icono, String etiqueta,
                               String ejemplo, boolean requerido, String textoConfirmar, Function<String, String> revisar,
                               Consumer<String> alAceptar) {
        mostrar(dialogos, titulo, subtitulo, icono, etiqueta, ejemplo, requerido, textoConfirmar, revisar, alAceptar,
                java.util.List.of());
    }

    /** Pide el motivo, que es obligatorio; los de siempre ({@code comunes}) se ponen con un clic. */
    public static void motivo(Dialogos dialogos, String titulo, String subtitulo, String icono, String etiqueta,
                              String ejemplo, String textoConfirmar, java.util.List<String> comunes, Consumer<String> alAceptar) {
        mostrar(dialogos, titulo, subtitulo, icono, etiqueta, ejemplo, true, textoConfirmar, texto -> null, alAceptar, comunes);
    }

    private static void mostrar(Dialogos dialogos, String titulo, String subtitulo, String icono, String etiqueta,
                                String ejemplo, boolean requerido, String textoConfirmar, Function<String, String> revisar,
                                Consumer<String> alAceptar, java.util.List<String> comunes) {
        Dialogo d = new Dialogo(titulo, subtitulo, icono, Dialogo.Tono.ACENTO);
        TextField campo = new TextField();
        campo.setPromptText(ejemplo);
        campo.getStyleClass().add("campo-grande");
        Label error = new Label();
        error.getStyleClass().add("texto-error");
        error.managedProperty().bind(error.visibleProperty());
        error.setVisible(false);
        error.setWrapText(true);
        campo.textProperty().addListener((o, a, b) -> error.setVisible(false));
        Label titulocampo = new Label(etiqueta);
        titulocampo.getStyleClass().add("campo-etiqueta");
        VBox contenido = new VBox(8, titulocampo, campo, error);
        if (!comunes.isEmpty()) {
            javafx.scene.layout.FlowPane chips = new javafx.scene.layout.FlowPane(6, 6);
            for (String c : comunes) {
                javafx.scene.control.Button chip = new javafx.scene.control.Button(c);
                chip.getStyleClass().addAll("small", "chip-motivo");
                chip.setAccessibleText("Motivo: " + c);
                chip.setOnAction(e -> {
                    campo.setText(c);
                    campo.requestFocus();
                    campo.end();
                });
                chips.getChildren().add(chip);
            }
            contenido.getChildren().add(chips);
        }
        d.setContenido(contenido);

        Runnable aceptar = () -> {
            String texto = campo.getText().strip();
            if (requerido && texto.isEmpty()) {
                error.setText("Este dato es obligatorio.");
                error.setVisible(true);
                campo.requestFocus();
                return;
            }
            String problema = revisar.apply(texto);
            if (problema != null) {
                error.setText(problema);
                error.setVisible(true);
                campo.requestFocus();
                campo.selectAll();
                return;
            }
            d.cerrar();
            alAceptar.accept(texto);
        };
        d.agregarBoton("Cancelar", null, d::cerrar, "flat");
        d.agregarBoton(textoConfirmar, null, aceptar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(aceptar);
        d.setFocoInicial(campo);
        dialogos.mostrar(d);
    }
}
