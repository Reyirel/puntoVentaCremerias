package com.cremerias.puntoventa.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FechaEscritaTest {

    @Test
    void elAnioSaleSoloSiEsDeOtro() {
        var navidad = LocalDateTime.of(2026, 12, 26, 6, 32).atZone(ZoneId.systemDefault());
        assertEquals("26 dic, 06:32", FechaEscrita.conHora(navidad, LocalDate.of(2026, 12, 31)));
        assertEquals("26 dic 2026, 06:32", FechaEscrita.conHora(navidad, LocalDate.of(2027, 1, 1)));
        assertEquals("—", FechaEscrita.conHora((Instant) null));
    }
}
