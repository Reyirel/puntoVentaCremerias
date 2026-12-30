package com.cremerias.puntoventa.ui.componentes;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

import java.util.List;

/**
 * Columnas iguales que se reparten el ancho; las que no caben bajan al siguiente renglón. Cuántas caben y qué alto
 * ocupan sale de la misma cuenta: con un FlowPane y Windows al 125 %, el redondeo bajaba la última sin apartarle lugar,
 * quedaba encimada y la pantalla parpadeaba corrigiéndose sin parar.
 */
public final class Columnas extends Pane {

    private final double minimo;
    private final double maximo;
    private final double hueco;

    public Columnas(double minimo, double maximo, double hueco) {
        this.minimo = minimo;
        this.maximo = maximo;
        this.hueco = hueco;
        setMinWidth(0);
    }

    /** Cuántas caben por renglón. */
    static int caben(double libre, int cuantas, double minimo, double hueco) {
        return (int) Math.max(1, Math.min(cuantas, (libre + hueco) / (minimo + hueco)));
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefWidth(double alto) {
        int n = getManagedChildren().size();
        return n * maximo + Math.max(0, n - 1) * hueco;
    }

    @Override
    protected double computeMinHeight(double ancho) {
        return computePrefHeight(ancho);
    }

    @Override
    protected double computePrefHeight(double ancho) {
        return acomodar(ancho < 0 ? prefWidth(-1) : ancho, false);
    }

    @Override
    protected void layoutChildren() {
        acomodar(getWidth(), true);
    }

    private double acomodar(double libre, boolean poner) {
        List<Node> hijos = getManagedChildren();
        if (hijos.isEmpty()) {
            return 0;
        }
        int caben = caben(libre, hijos.size(), minimo, hueco);
        double ancho = Math.max(0, Math.min(maximo, Math.floor((libre - hueco * (caben - 1)) / caben)));
        double y = 0;
        for (int i = 0; i < hijos.size(); i += caben) {
            List<Node> renglon = hijos.subList(i, Math.min(hijos.size(), i + caben));
            double alto = 0;
            for (Node n : renglon) {
                alto = Math.max(alto, Math.ceil(Math.max(n.minHeight(ancho), n.prefHeight(ancho))));
            }
            if (poner) {
                double x = 0;
                for (Node n : renglon) {
                    n.resizeRelocate(x, y, ancho, alto);
                    x += ancho + hueco;
                }
            }
            y += alto + hueco;
        }
        return y - hueco;
    }

    /** Un botón cuyo contenido usa todo el ancho y baja de renglón (el de JavaFX lo deja del ancho que pida). */
    public static final class Tarjeta extends Button {

        private final Region contenido;

        public Tarjeta(Region contenido) {
            super(null, contenido);
            this.contenido = contenido;
            setMinWidth(0);
            setMinHeight(USE_PREF_SIZE);
            setMaxWidth(Double.MAX_VALUE);
        }

        @Override
        public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override
        protected double computePrefHeight(double ancho) {
            Insets i = getInsets();
            double dentro = ancho < 0 ? -1 : Math.max(0, ancho - i.getLeft() - i.getRight());
            return Math.ceil(i.getTop() + contenido.prefHeight(dentro) + i.getBottom());
        }

        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            Insets i = getInsets();
            contenido.resizeRelocate(i.getLeft(), i.getTop(), Math.max(0, getWidth() - i.getLeft() - i.getRight()),
                    Math.max(0, getHeight() - i.getTop() - i.getBottom()));
        }
    }
}
