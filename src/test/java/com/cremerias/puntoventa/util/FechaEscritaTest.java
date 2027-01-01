package com.cremerias.puntoventa.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FechaEscritaTest {

    @Test
    void elAnioSaleSoloSiFueHaceMucho() {
        var navidad = LocalDateTime.of(2026, 12, 26, 6, 32).atZone(ZoneId.systemDefault());
        assertEquals("26 dic, 06:32", FechaEscrita.conHora(navidad, LocalDate.of(2026, 12, 31)));
        assertEquals("26 dic, 06:32", FechaEscrita.conHora(navidad, LocalDate.of(2027, 1, 1)), "el 1 de enero fue hace unos días");
        assertEquals("26 dic 2026, 06:32", FechaEscrita.conHora(navidad, LocalDate.of(2027, 7, 1)));
        assertEquals("26 dic, 06:32", FechaEscrita.corta(navidad, LocalDate.of(2027, 1, 1)));
        assertEquals("26 dic 2026", FechaEscrita.corta(navidad, LocalDate.of(2027, 7, 1)));
        assertEquals("—", FechaEscrita.conHora((Instant) null));
    }

    @org.junit.jupiter.api.Test
    void laHoraDiceElDiaSiFueOtro() {
        java.time.ZonedDateTime anoche = java.time.LocalDate.now().minusDays(1).atTime(20, 49)
                .atZone(java.time.ZoneId.systemDefault());
        org.junit.jupiter.api.Assertions.assertEquals("20:49",
                FechaEscrita.horaODia(anoche.toInstant(), anoche.toLocalDate()));
        org.junit.jupiter.api.Assertions.assertEquals(FechaEscrita.conHora(anoche.toInstant()),
                FechaEscrita.horaODia(anoche.toInstant(), java.time.LocalDate.now()));
    }
}
