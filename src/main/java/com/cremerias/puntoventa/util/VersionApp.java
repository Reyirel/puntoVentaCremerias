package com.cremerias.puntoventa.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Versión de la app (la del pom), para que el administrador sepa qué caja está sin actualizar. */
public final class VersionApp {

    private static final String ACTUAL = leer();

    private VersionApp() {
    }

    public static String actual() {
        return ACTUAL;
    }

    private static String leer() {
        try (InputStream in = VersionApp.class.getResourceAsStream("/com/cremerias/puntoventa/version.properties")) {
            if (in == null) {
                return "desconocida";
            }
            Properties p = new Properties();
            p.load(in);
            String v = p.getProperty("version", "").trim();
            return v.isEmpty() || v.startsWith("$") ? "desconocida" : v;
        } catch (IOException e) {
            return "desconocida";
        }
    }

    /** Una versión que se puede comparar: números separados por puntos y, si acaso, "-algo" al final. */
    public static boolean esValida(String v) {
        return v != null && v.matches("\\d+(\\.\\d+)*(-[0-9A-Za-z.]+)?");
    }

    /**
     * Compara dos versiones válidas "1.2.10" número por número; con los mismos números, la que trae
     * "-algo" (p. ej. -SNAPSHOT, de prueba) es más vieja que la versión final. Negativo si {@code a}
     * es más vieja que {@code b}. Las versiones no válidas siempre quedan como las más viejas.
     */
    public static int comparar(String a, String b) {
        boolean va = esValida(a);
        boolean vb = esValida(b);
        if (!va || !vb) {
            return va == vb ? 0 : va ? 1 : -1;
        }
        String[] pa = a.split("-", 2);
        String[] pb = b.split("-", 2);
        String[] x = pa[0].split("\\.");
        String[] y = pb[0].split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long nx = i < x.length ? Long.parseLong(x[i]) : 0;
            long ny = i < y.length ? Long.parseLong(y[i]) : 0;
            if (nx != ny) {
                return Long.compare(nx, ny);
            }
        }
        boolean ca = pa.length > 1;
        boolean cb = pb.length > 1;
        if (ca != cb) {
            return ca ? -1 : 1;
        }
        return ca ? pa[1].compareTo(pb[1]) : 0;
    }
}
