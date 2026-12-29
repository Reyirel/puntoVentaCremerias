package com.cremerias.puntoventa.util;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HoraConfiableTest {

    private static final Instant NUEVE = Instant.parse("2026-12-28T15:00:00Z");
    private long nanos = 5_000;
    private final HoraConfiable hora = new HoraConfiable(() -> nanos);

    private void pasan(int minutos) {
        nanos += Duration.ofMinutes(minutos).toNanos();
    }

    private static Instant a(int minutos) {
        return NUEVE.plus(Duration.ofMinutes(minutos));
    }

    @Test
    void sinHaberHabladoConLaNubeNoSeInventaNada() {
        assertEquals(Duration.ZERO, hora.desfase(Instant.EPOCH));
        assertTrue(hora.alMenos().isEmpty());
        assertEquals(NUEVE, hora.corregido(Clock.fixed(NUEVE, ZoneOffset.UTC)).instant());
    }

    @Test
    void siAlguienAtrasaLaHoraSinInternetSeSabeAlMomento() {
        hora.confirmar(NUEVE, NUEVE);
        pasan(40);
        assertEquals(Duration.ZERO, hora.desfase(a(40)));
        assertEquals(Duration.ofMinutes(-45), hora.desfase(a(-5)));
        assertEquals(a(40), hora.corregido(Clock.fixed(a(-5), ZoneOffset.UTC)).instant());
    }

    @Test
    void trasApagarlaUnaHoraYaPasadaEstaMalYUnaPosteriorSeCree() {
        hora.recordar(a(40));
        assertEquals(Duration.ofMinutes(-45), hora.desfase(a(-5)));
        assertEquals(Duration.ZERO, hora.desfase(a(37)), "unos minutos no importan");
        assertEquals(Duration.ZERO, hora.desfase(a(60 * 14)), "abrió al otro día");
        hora.confirmar(NUEVE, NUEVE);
        hora.recordar(a(500));
        assertEquals(Duration.ZERO, hora.desfase(NUEVE), "lo que dice la nube manda sobre lo guardado");
    }

    @Test
    void adelantadaSoloLoDiceLaNubeYAlCorregirlaElAvisoSeQuitaSinInternet() {
        hora.confirmar(NUEVE, a(120));
        pasan(10);
        assertEquals(Duration.ofMinutes(120), hora.desfase(a(130)));
        assertEquals(Duration.ZERO, hora.desfase(a(10)), "ya la corrigieron");
    }

    @Test
    void alDespertarLaComputadoraNoSeCreeAdelantada() {
        hora.confirmar(NUEVE, NUEVE);
        pasan(1); // durmió ocho horas y el reloj interno no las contó
        assertEquals(Duration.ZERO, hora.desfase(a(8 * 60)));
        hora.confirmar(NUEVE, a(120));
        assertEquals(Duration.ofMinutes(120), hora.desfase(a(10 * 60)), "nunca más de lo que dijo la nube");
    }
}
