package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

/**
 * La unidad junto a un campo de captura: «pzas» o «g». Lo de granel se escribe en gramos, así que desde un
 * kilo dice además cuánto es («g = 5 kg»): un cero de más o de menos se nota al escribirlo. Con punto son kilos («1.5»).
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
        aceptar();
        campo.textProperty().addListener((o, x, y) -> pintar());
        pintar();
    }

    public void setUnidad(Unidad unidad) {
        this.unidad = unidad;
        aceptar();
        pintar();
        requestLayout();
    }

    /** Solo lo que va por kilo lleva punto. Antes se ignoraba y «1.5» se quedaba en 15. */
    private void aceptar() {
        if (unidad != Unidad.KG && campo.getText() != null && campo.getText().contains(".")) {
            campo.clear(); // eran kilos de otro producto
        }
        Campos.filtro(campo, unidad == Unidad.KG ? 3 : 0);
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
