package com.cremerias.puntoventa.util;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Lo que alguien escribió en un buscador y si un texto le responde. La misma regla en todo el sistema:
 * sin acentos ni mayúsculas y con las palabras en cualquier orden («oaxaca queso», «crema 1l»).
 *
 * <p>Responde lo que tiene lo escrito tal cual, o todas sus palabras. Las palabras de una o dos letras y los
 * números solo cuentan donde empieza una palabra: «leche 1 l» no trae todo lo que tenga un 1 o una l.
 */
public final class Busqueda {

    /** Se dicen sin que cambien lo que se busca: «dulce de leche» es «dulce leche». */
    private static final Set<String> SOBRAN =
            Set.of("de", "del", "la", "las", "el", "los", "y", "en", "con", "para", "por");

    private static final Pattern ACENTOS = Pattern.compile("\\p{M}+");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");
    /** También parte «500g» en «500» y «g», para que encuentre «500 g». */
    private static final Pattern SEPARADORES =
            Pattern.compile("[\\s,;]+|(?<=[0-9])(?=[a-z])|(?<=[a-z])(?=[0-9])");

    private final String frase;
    private final List<String> palabras;

    private Busqueda(String escrito) {
        frase = ESPACIOS.matcher(normalizar(escrito)).replaceAll(" ");
        palabras = SEPARADORES.splitAsStream(frase).filter(p -> !p.isEmpty() && !SOBRAN.contains(p)).toList();
    }

    public static Busqueda de(String escrito) {
        return new Busqueda(escrito);
    }

    /** No se escribió nada: todo responde. */
    public boolean vacia() {
        return frase.isEmpty();
    }

    /** Lo escrito, sin acentos ni mayúsculas. */
    public String frase() {
        return frase;
    }

    /** ¿Responden estos datos (los de un mismo renglón)? Cada palabra puede estar en uno distinto. */
    public boolean en(String... campos) {
        if (vacia()) {
            return true;
        }
        StringBuilder junto = new StringBuilder();
        for (String c : campos) {
            if (c != null && !c.isBlank()) {
                junto.append(junto.isEmpty() ? "" : "\n").append(c);
            }
        }
        return enNormalizado(normalizar(junto.toString()));
    }

    /** Igual que {@link #en}, con un texto que ya pasó por {@link #normalizar}. */
    public boolean enNormalizado(String texto) {
        return texto.contains(frase) || !palabras.isEmpty() && palabras.stream().allMatch(p -> tiene(texto, p));
    }

    private static boolean tiene(String texto, String palabra) {
        boolean alInicio = palabra.length() <= 2 || clase(palabra.charAt(0)) == 1;
        for (int i = texto.indexOf(palabra); i >= 0; i = texto.indexOf(palabra, i + 1)) {
            if (!alInicio || i == 0 || clase(texto.charAt(i - 1)) != clase(palabra.charAt(0))) {
                return true;
            }
        }
        return false;
    }

    /** 1 si es un dígito, 2 si es una letra, 0 si separa palabras. */
    private static int clase(char c) {
        return Character.isDigit(c) ? 1 : Character.isLetter(c) ? 2 : 0;
    }

    /** "  Jamón  " → "jamon". */
    public static String normalizar(String texto) {
        return texto == null ? ""
                : ACENTOS.matcher(Normalizer.normalize(texto, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT).strip();
    }
}
