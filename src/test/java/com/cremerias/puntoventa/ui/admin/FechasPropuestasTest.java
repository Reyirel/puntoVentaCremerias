package com.cremerias.puntoventa.ui.admin;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FechasPropuestasTest {

    private static final LocalDate HOY = LocalDate.of(2026, 1, 2);

    @Test
    void elGastoNuevoCaeEnElMesQueSeEstaViendo() {
        assertEquals(HOY, GastosPagina.fechaPara(YearMonth.of(2026, 1), null, HOY));
        assertEquals(LocalDate.of(2025, 11, 30), GastosPagina.fechaPara(YearMonth.of(2025, 11), null, HOY));
        assertEquals(LocalDate.of(2025, 11, 8),
                GastosPagina.fechaPara(YearMonth.of(2025, 11), LocalDate.of(2025, 11, 8), HOY));
        assertEquals(HOY, GastosPagina.fechaPara(YearMonth.of(2026, 1), LocalDate.of(2025, 11, 8), HOY));
    }

    @Test
    void laNominaAbreEnElMesDondeEmpezoLaSemana() {
        assertEquals(YearMonth.of(2025, 12), NominaPagina.mesDeLaSemana(HOY));
        assertEquals(YearMonth.of(2026, 1), NominaPagina.mesDeLaSemana(LocalDate.of(2026, 1, 5)));
    }
}
