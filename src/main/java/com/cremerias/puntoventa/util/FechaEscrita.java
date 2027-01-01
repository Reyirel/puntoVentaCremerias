package com.cremerias.puntoventa.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Una fecha con su hora, dicha igual en todas las pantallas: «26 dic, 06:32», con el año solo si fue hace mucho. */
public final class FechaEscrita {

    private static final Locale ES = Locale.forLanguageTag("es-MX");
    private static final DateTimeFormatter ESTE_ANIO = DateTimeFormatter.ofPattern("d MMM, HH:mm", ES);
    private static final DateTimeFormatter OTRO_ANIO = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", ES);

    private static final DateTimeFormatter DIA_Y_ANIO = DateTimeFormatter.ofPattern("d MMM yyyy", ES);

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm", ES);

    private FechaEscrita() {
    }

    public static String conHora(Instant instante) {
        return instante == null ? "—" : conHora(instante.atZone(ZoneId.systemDefault()), LocalDate.now());
    }

    static String conHora(ZonedDateTime cuando, LocalDate hoy) {
        return (reciente(cuando, hoy) ? ESTE_ANIO : OTRO_ANIO).format(cuando);
    }

    /** Para las columnas de fecha: lo de hace mucho lleva el año en lugar de la hora, que ya no cabe. */
    public static String corta(Instant instante) {
        return instante == null ? "—" : corta(instante.atZone(ZoneId.systemDefault()), LocalDate.now());
    }

    static String corta(ZonedDateTime cuando, LocalDate hoy) {
        return (reciente(cuando, hoy) ? ESTE_ANIO : DIA_Y_ANIO).format(cuando);
    }

    /** Solo la hora si fue ese mismo día; si no, también el día: un turno puede pasar de la medianoche. */
    public static String horaODia(Instant instante, LocalDate dia) {
        ZonedDateTime cuando = instante.atZone(ZoneId.systemDefault());
        return cuando.toLocalDate().equals(dia) ? HORA.format(cuando) : conHora(instante);
    }

    /** El 1 de enero «31 dic» es ayer y no hace falta decir el año; lo de hace más de medio año sí se podría confundir. */
    private static boolean reciente(ZonedDateTime cuando, LocalDate hoy) {
        LocalDate dia = cuando.toLocalDate();
        return !dia.isBefore(hoy.minusMonths(6)) && !dia.isAfter(hoy.plusMonths(6));
    }
}
