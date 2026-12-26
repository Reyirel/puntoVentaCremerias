package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

/**
 * La unidad junto a un campo de captura: «pzas» o «g». Lo de granel se escribe en gramos, así que desde un
 * kilo dice además cuánto es («g = 5 kg»): un cero de más o de menos se nota al escribirlo.
 */
public final class UnidadCaptura extends Label {

    /** Lugar para «g = 12 kg»: que el campo no se mueva mientras se escribe. */
    private static final double ANCHO_CON_KILOS = 66;

    private final TextField campo;
    private Unidad unidad;

    /** @param unidad la del producto; {@code null} si todavía no se elige (se muestra «pzas») */
    public UnidadCaptura(TextField campo, Unidad unidad) {
        this.campo = campo;
        this.unidad = unidad;
        getStyleClass().add("unidad-campo");
        campo.textProperty().addListener((o, x, y) -> pintar());
        pintar();
    }

    public void setUnidad(Unidad unidad) {
        this.unidad = unidad;
        pintar();
        requestLayout();
    }

    private void pintar() {
        setText(Cantidades.unidadCaptura(unidad, campo.getText()));
    }

    @Override
    protected double computePrefWidth(double alto) {
        return Math.max(unidad == Unidad.KG ? ANCHO_CON_KILOS : 0, super.computePrefWidth(alto));
    }

    /** Nunca se recorta: si falta lugar, se encoge el campo. */
    @Override
    protected double computeMinWidth(double alto) {
        return computePrefWidth(alto);
    }
}
