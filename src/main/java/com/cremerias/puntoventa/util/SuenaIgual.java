package com.cremerias.puntoventa.util;

import java.util.Arrays;
import java.util.List;

/**
 * Reconoce un nombre mal escrito: como suena («chiguagua», «keso», «salchisa») o con una letra de más, de menos o
 * cambiada («oxaca», «machego»). Solo sirve para sugerir; lo que está bien escrito lo resuelve {@link Busqueda}.
 */
public final class SuenaIgual {

    private SuenaIgual() {
    }

    /** Si cada palabra escrita se parece a alguna del nombre. Los números tienen que estar tal cual. */
    public static boolean responde(String escrito, String nombre) {
        List<String> buscadas = palabras(escrito);
        List<String> tiene = palabras(nombre);
        return buscadas.stream().anyMatch(p -> p.length() >= 4 && !esNumero(p))
                && buscadas.stream().allMatch(p -> tiene.stream().anyMatch(t -> parecida(p, t)));
    }

    private static List<String> palabras(String texto) {
        return Arrays.stream(Busqueda.normalizar(texto).split("[^a-z0-9]+")).filter(p -> !p.isEmpty()).toList();
    }

    private static boolean esNumero(String palabra) {
        return Character.isDigit(palabra.charAt(0));
    }

    private static boolean parecida(String escrita, String real) {
        if (escrita.length() < 4 || esNumero(escrita)) {
            return real.startsWith(escrita);
        }
        String a = sonido(escrita);
        String b = sonido(real);
        return b.startsWith(a) || volteadas(escrita, real) || distancia(a, b) <= (a.length() >= 8 ? 2 : a.length() >= 4 ? 1 : 0);
    }

    /** «lehce»: dos letras seguidas cambiadas de lugar, lo más común al teclear rápido. */
    private static boolean volteadas(String escrita, String real) {
        for (int i = 0; i + 1 < escrita.length(); i++) {
            String derecha = escrita.substring(0, i) + escrita.charAt(i + 1) + escrita.charAt(i) + escrita.substring(i + 2);
            if (real.startsWith(derecha)) {
                return true;
            }
        }
        return false;
    }

    /** Las letras que en México suenan igual se vuelven una sola. */
    static String sonido(String palabra) {
        return palabra.replace("ch", "#").replaceAll("[gj](?=u[aei])", "").replace("h", "").replace("#", "ch")
                .replace("w", "u").replace("v", "b").replace("z", "s").replaceAll("c(?=[ei])", "s")
                .replace("qu", "k").replaceAll("c(?!h)", "k").replace("ll", "y").replaceAll("g(?=[ei])", "j")
                .replaceAll("(.)\\1+", "$1");
    }

    private static int distancia(String a, String b) {
        int[] fila = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            fila[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int diagonal = fila[0];
            fila[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int arriba = fila[j];
                fila[j] = Math.min(Math.min(fila[j], fila[j - 1]) + 1, diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                diagonal = arriba;
            }
        }
        return fila[b.length()];
    }
}
