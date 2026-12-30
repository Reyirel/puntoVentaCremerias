package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColumnasTest {

    @Test
    void elAltoQueSeApartaEsElQueSeUsa() {
        for (double ancho = 250; ancho < 1700; ancho += 0.8) { // de a 0.8: los anchos que salen con Windows al 125 %
            Columnas c = new Columnas(300, 480, 16);
            for (int i = 0; i < 4; i++) {
                Region r = new Region();
                r.setPrefHeight(100 + i);
                r.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
                c.getChildren().add(r);
            }
            double alto = c.prefHeight(ancho);
            c.resize(ancho, alto);
            c.layout();
            for (var n : c.getChildren()) {
                assertTrue(n.getBoundsInParent().getMaxY() <= alto, "se sale por abajo con " + ancho);
                assertTrue(ancho < 300 || n.getBoundsInParent().getMaxX() <= ancho, "se sale a la derecha con " + ancho);
            }
        }
    }

    @Test
    void nuncaMenosDeUnaNiMasDeLasQueHay() {
        assertEquals(1, Columnas.caben(200, 3, 300, 16));
        assertEquals(3, Columnas.caben(1236, 3, 300, 16));
        assertEquals(3, Columnas.caben(5000, 3, 300, 16));
    }
}
