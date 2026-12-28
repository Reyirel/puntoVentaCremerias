package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.util.List;

/** «¿Por qué?» dentro de un formulario: se escribe, o se pone con un clic uno de los de siempre. */
public final class CampoMotivo extends VBox {

    /** Los motivos de siempre para cambiar un precio de venta. */
    public static final List<String> DE_PRECIO = List.of("Subió el costo", "Bajó el costo", "Estaba mal", "Para que se venda");

    private final TextField campo = new TextField();

    public CampoMotivo(List<String> comunes) {
        super(6);
        FlowPane chips = new FlowPane(6, 6);
        for (String c : comunes) {
            Button chip = new Button(c);
            chip.getStyleClass().addAll("small", "chip-motivo");
            chip.setAccessibleText("Motivo: " + c);
            chip.setOnAction(e -> {
                campo.setText(c);
                campo.requestFocus();
                campo.end();
            });
            chips.getChildren().add(chip);
        }
        campo.setAccessibleText("Por qué");
        getChildren().addAll(campo, chips);
    }

    public TextField campo() {
        return campo;
    }

    /** Sin espacios de más; vacío si no se ha escrito nada. */
    public String texto() {
        return campo.getText() == null ? "" : campo.getText().strip();
    }
}
