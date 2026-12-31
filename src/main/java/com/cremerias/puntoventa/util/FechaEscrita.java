package com.cremerias.puntoventa.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Una fecha con su hora, dicha igual en todas las pantallas: «26 dic, 06:32», con el año solo si es de otro. */
public final class FechaEscrita {

    private static final Locale ES = Locale.forLanguageTag("es-MX");
    private static final DateTimeFormatter ESTE_ANIO = DateTimeFormatter.ofPattern("d MMM, HH:mm", ES);
    private static final DateTimeFormatter OTRO_ANIO = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", ES);

    private FechaEscrita() {
    }

    public static String conHora(Instant instante) {
        return instante == null ? "—" : conHora(instante.atZone(ZoneId.systemDefault()), LocalDate.now());
    }

    static String conHora(ZonedDateTime cuando, LocalDate hoy) {
        return (cuando.getYear() == hoy.getYear() ? ESTE_ANIO : OTRO_ANIO).format(cuando);
    }
}
