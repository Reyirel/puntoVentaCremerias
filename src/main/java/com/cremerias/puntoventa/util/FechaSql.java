package com.cremerias.puntoventa.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * El día de México dentro de una consulta. El programa ya trabaja siempre con esa hora, pero {@code 'localtime'} de SQLite
 * usa la zona de Windows: si está mal puesta, lo que caduca hoy contaba como caducado antes de tiempo.
 */
public final class FechaSql {

    private FechaSql() {
    }

    /** La fecha de hoy, lista para comparar: {@code '2026-12-28'}. */
    public static String hoy() {
        return "'" + LocalDate.now() + "'";
    }

    /** El día en que cayó esa fecha guardada. */
    public static String dia(String columna) {
        int segundos = ZoneId.systemDefault().getRules().getOffset(Instant.now()).getTotalSeconds();
        return "date(" + columna + ", '" + segundos + " seconds')";
    }
}
