package com.cremerias.puntoventa.model;

import java.time.Instant;

/**
 * Turno ya cerrado, para el historial de cortes.
 *
 * @param llegoDespues efectivo del turno que esta base conoció cuando el corte ya estaba hecho (la caja no tenía internet):
 *                     lo esperado y la diferencia se quedan como se guardaron, pero hay que revisarlos
 */
public record CorteRealizado(
        Turno turno,
        Instant cerradoEn,
        int numeroVentas,
        long totalVendido,
        long efectivoEsperado,
        long efectivoContado,
        long diferencia,
        long llegoDespues,
        String cerradoPor,
        String notas
) {
}
