package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.model.Unidad;
import com.cremerias.puntoventa.util.Cantidades;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

/**
 * La unidad junto a un campo de captura: «pzas» o «g». Lo de granel se escribe en gramos, así que desde un
 * kilo dice además cuánto es («g = 5 kg»): un cero de más o de menos se nota al escribirlo. Con punto son kilos («1.5»).
 * Los mínimos y máximos se escriben siempre en kilos ({@link #enKilos}).
 */
public final class UnidadCaptura extends Label {

    /** Lugar para «g = 12 kg»: que el campo no se mueva mientras se escribe ni cambie de ancho entre renglones. */
    private static final double ANCHO_CON_KILOS = 66;

    private final TextField campo;
    private final boolean enKilos;
    private Unidad unidad;

    /** @param unidad la del producto; {@code null} si todavía no se elige (se muestra «pzas») */
    public UnidadCaptura(TextField campo, Unidad unidad) {
        this(campo, unidad, false);
    }

    /** Para mínimos y máximos: lo que va por kilo se escribe en kilos. */
    public static UnidadCaptura enKilos(TextField campo, Unidad unidad) {
        return new UnidadCaptura(campo, unidad, true);
    }

    private UnidadCaptura(TextField campo, Unidad unidad, boolean enKilos) {
        this.campo = campo;
        this.enKilos = enKilos;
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
        String escrito = campo.getText();
        boolean kilosSinPunto = enKilos && unidad == Unidad.KG && (escrito == null || !escrito.contains("."));
        setText(kilosSinPunto ? "kg" : Cantidades.unidadCaptura(unidad, escrito));
    }

    @Override
    protected double computePrefWidth(double alto) {
        return Math.max(unidad == Unidad.KG || enKilos ? ANCHO_CON_KILOS : 0, super.computePrefWidth(alto));
    }

    /** Nunca se recorta: si falta lugar, se encoge el campo. */
    @Override
    protected double computeMinWidth(double alto) {
        return computePrefWidth(alto);
    }
}
