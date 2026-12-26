package com.cremerias.puntoventa.ui.componentes;

import com.cremerias.puntoventa.util.Busqueda;
import com.cremerias.puntoventa.util.EnPalabras;

import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;

/** Búsqueda sin acentos ni mayúsculas y orden alfabético en español. */
public final class Texto {

    private static final Locale ES = Locale.forLanguageTag("es-MX");
    private static final Collator COLLATOR = Collator.getInstance(ES);

    static {
        COLLATOR.setStrength(Collator.SECONDARY);
    }

    /** Orden alfabético en español: "Ácido" junto a "Aceite", sin distinguir mayúsculas. */
    public static final Comparator<String> ORDEN = (a, b) -> {
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : 1) : -1;
        }
        return COLLATOR.compare(a, b);
    };

    private Texto() {
    }

    /** "  Jamón  " → "jamon". */
    public static String normalizar(String texto) {
        return Busqueda.normalizar(texto);
    }

    /** La última búsqueda, ya separada en palabras: un filtro la pregunta una vez por renglón. */
    private static volatile Busqueda ultima = Busqueda.de("");

    /**
     * ¿Alguno de los datos de un renglón responde a la búsqueda? Con las palabras en cualquier orden y
     * aunque cada una esté en un dato distinto (ver {@link Busqueda}).
     */
    public static boolean contiene(String busquedaNormalizada, String... campos) {
        Busqueda b = ultima;
        if (!b.frase().equals(busquedaNormalizada)) {
            b = Busqueda.de(busquedaNormalizada);
            ultima = b;
        }
        return b.en(campos);
    }

    /** ¿El campo empieza con la búsqueda (para claves y códigos)? */
    public static boolean empieza(String campo, String busquedaNormalizada) {
        return busquedaNormalizada.isEmpty() || (campo != null && normalizar(campo).startsWith(busquedaNormalizada));
    }

    public static String capitalizar(String texto) {
        return texto == null || texto.isEmpty() ? texto : texto.substring(0, 1).toUpperCase(ES) + texto.substring(1);
    }

    /** "1,278": los conteos grandes se leen mejor con el separador de miles. */
    public static String numero(long n) {
        return EnPalabras.numero(n);
    }

    /** "1 producto" / "3 productos". */
    public static String plural(long n, String singular, String plural) {
        return EnPalabras.plural(n, singular, plural);
    }
}
