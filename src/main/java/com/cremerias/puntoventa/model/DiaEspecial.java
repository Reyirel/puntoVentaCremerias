package com.cremerias.puntoventa.model;

import java.time.LocalDate;

/** Un día distinto al horario de siempre: libre, vacaciones, festivo u otras horas. */
public record DiaEspecial(String id, String empleadoId, LocalDate fecha, HorarioDia horario, String motivo) {
}
