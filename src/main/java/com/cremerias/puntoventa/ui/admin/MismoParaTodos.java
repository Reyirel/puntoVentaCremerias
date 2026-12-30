package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.ui.componentes.Campos;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.math.BigDecimal;
import java.util.function.BiConsumer;

/** Un solo mínimo y máximo para varios renglones: se escribe una vez y se pone en todos. */
final class MismoParaTodos extends HBox {

    private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

    private final TextField minimo = campo("Mínimo para todos");
    private final TextField maximo = campo("Máximo para todos");

    /**
     * @param unidad  en qué se escribe («pzas», «kg» o «piezas o kilos»)
     * @param conPunto si acepta decimales: solo tienen sentido en kilos
     * @param alPoner recibe el mínimo y el máximo tal como se escribieron (vacío = 0)
     */
    MismoParaTodos(String texto, String unidad, boolean conPunto, BiConsumer<String, String> alPoner) {
        super(8);
        Campos.soloNumeros(minimo, conPunto ? 3 : 0);
        Campos.soloNumeros(maximo, conPunto ? 3 : 0);
        setAlignment(Pos.CENTER_LEFT);
        Label etiqueta = new Label(texto);
        etiqueta.getStyleClass().add("etiqueta-filtro");
        etiqueta.setMinWidth(Region.USE_PREF_SIZE);
        Label sufijo = new Label(unidad);
        sufijo.getStyleClass().add("unidad-campo");
        sufijo.setMinWidth(Region.USE_PREF_SIZE);
        Button poner = Ui.boton("Poner a todos", "mdi2a-arrow-expand-down", "small");
        poner.setMinWidth(Region.USE_PREF_SIZE);
        poner.setOnAction(e -> {
            if (minimo.getText().isBlank() && maximo.getText().isBlank()) {
                minimo.requestFocus(); // vacíos borraban lo que ya estaba escrito en todos
                return;
            }
            boolean alReves = new BigDecimal(texto(maximo)).compareTo(new BigDecimal(texto(minimo))) < 0;
            maximo.pseudoClassStateChanged(ERROR, alReves);
            if (alReves) {
                maximo.requestFocus();
                return;
            }
            alPoner.accept(texto(minimo), texto(maximo));
        });
        maximo.textProperty().addListener((o, x, y) -> maximo.pseudoClassStateChanged(ERROR, false));
        getChildren().addAll(etiqueta, etiqueta("mínimo"), minimo, etiqueta("máximo"), maximo, sufijo, poner);
    }

    private static TextField campo(String descripcion) {
        TextField t = new TextField();
        t.setPrefColumnCount(4);
        t.setAlignment(Pos.CENTER_RIGHT);
        t.setPromptText("0");
        t.setAccessibleText(descripcion);
        return t;
    }

    private static Label etiqueta(String texto) {
        Label l = new Label(texto);
        l.getStyleClass().add("etiqueta-filtro");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    private static String texto(TextField t) {
        return t.getText() == null || t.getText().isBlank() || t.getText().equals(".") ? "0" : t.getText().strip();
    }
}
