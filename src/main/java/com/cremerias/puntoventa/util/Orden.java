package com.cremerias.puntoventa.util;

import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;

/** Cómo se ordenan los nombres en las listas. */
public final class Orden {

    private static final Collator COLLATOR = Collator.getInstance(Locale.of("es", "MX"));
    /** Los números más largos (códigos de barras, folios) ya vienen parejos: no hace falta emparejarlos. */
    private static final int CIFRAS = 9;

    static {
        COLLATOR.setStrength(Collator.SECONDARY);
    }

    /**
     * Alfabético en español («Ácido» junto a «Aceite», sin distinguir mayúsculas) y con los números como los lee una
     * persona: «Ruta 2» va antes que «Ruta 10».
     */
    public static final Comparator<String> NOMBRES = (a, b) -> {
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : 1) : -1;
        }
        return COLLATOR.compare(emparejar(a), emparejar(b));
    };

    private Orden() {
    }

    /** «Ruta 2» → «Ruta 000000002». */
    private static String emparejar(String s) {
        StringBuilder b = null;
        int copiado = 0;
        for (int i = 0; i < s.length(); i++) {
            if (!cifra(s.charAt(i))) {
                continue;
            }
            int fin = i;
            while (fin < s.length() && cifra(s.charAt(fin))) {
                fin++;
            }
            if (fin - i < CIFRAS) {
                b = b == null ? new StringBuilder(s.length() + CIFRAS) : b;
                b.append(s, copiado, i).append("0".repeat(CIFRAS - (fin - i)));
                copiado = i;
            }
            i = fin;
        }
        return b == null ? s : b.append(s, copiado, s.length()).toString();
    }

    private static boolean cifra(char c) {
        return c >= '0' && c <= '9';
    }
}
