package com.cremerias.puntoventa.ui.componentes;

import javafx.scene.shape.ClosePath;
import javafx.scene.shape.CubicCurveTo;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IconoDibujadoTest {

    @Test
    void elTrazoMideElContornoCompletoYPorEsoNoQuedaCortado() {
        Path cuadro = new Path(new MoveTo(2, 2), new LineTo(12, 2), new LineTo(12, 12), new LineTo(2, 12), new ClosePath());
        assertEquals(40, IconoDibujado.largo(cuadro), 0.001);
        // Un cuarto de círculo de radio 10
        Path arco = new Path(new MoveTo(10, 0), new CubicCurveTo(10, 5.523, 5.523, 10, 0, 10));
        assertEquals(Math.PI * 5, IconoDibujado.largo(arco), 0.05);
    }
}
