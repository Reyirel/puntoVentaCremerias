package com.cremerias.puntoventa.ui.componentes;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RitmoYPeriodosTest {

    @Test
    void laMetaSeComparaConLosDiasQueVan() {
        // Meta de $1,000 al día: con 12 días y $12,000 va justo, aunque falte más de medio mes.
        assertEquals(100.0, IndicadoresVista.ritmoDeMeta(1_200_000, 100_000, 12), 0.01);
        assertEquals(50.0, IndicadoresVista.ritmoDeMeta(600_000, 100_000, 12), 0.01);
    }

    @Test
    void losPeriodosSalenDelDiaQueSeUsan() {
        var p = AtajosPeriodo.periodos(LocalDate.of(2026, 3, 1));
        assertArrayEquals(new LocalDate[]{LocalDate.of(2026, 2, 28), LocalDate.of(2026, 2, 28)}, p.get("Ayer"));
        assertArrayEquals(new LocalDate[]{LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28)}, p.get("Mes pasado"));
    }
}
