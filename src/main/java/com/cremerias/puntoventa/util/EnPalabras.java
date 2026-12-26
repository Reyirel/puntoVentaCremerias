package com.cremerias.puntoventa.util;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Conteos y fechas como se dicen, para lo que se lee en pantalla y en el Historial. */
public final class EnPalabras {

    private static final Locale ES = Locale.forLanguageTag("es-MX");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("d MMM yyyy", ES);
    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("MMMM 'de' yyyy", ES);

    private EnPalabras() {
    }

    /** "1,278": los conteos grandes se leen mejor con el separador de miles. */
    public static String numero(long n) {
        return String.format(ES, "%,d", n);
    }

    /** "1 producto" / "3 productos". */
    public static String plural(long n, String singular, String plural) {
        return numero(n) + " " + (n == 1 ? singular : plural);
    }

    /** "25 dic 2026". */
    public static String fecha(LocalDate fecha) {
        return FECHA.format(fecha);
    }

    /** "diciembre de 2026". */
    public static String mes(int anio, int mes) {
        return MES.format(YearMonth.of(anio, mes));
    }
}
