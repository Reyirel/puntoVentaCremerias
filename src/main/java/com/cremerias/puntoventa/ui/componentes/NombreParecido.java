package com.cremerias.puntoventa.ui.componentes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.animation.PauseTransition;
import javafx.scene.control.TextField;
import javafx.util.Duration;

/**
 * Avisa, mientras se escribe, que ya hay uno con un nombre muy parecido: «¿Es «Leche Entera 1L»?».
 *
 * <p>Dar de alta dos veces lo mismo parte el inventario (o la persona) en dos y nadie se da cuenta hasta el
 * conteo. Solo sugiere: nunca impide guardar, porque puede ser otra marca u otra persona con el mismo nombre.
 * Reconoce lo mismo escrito distinto: mayúsculas, acentos, espacios, «1 Lt» contra «1L», palabras en otro
 * orden y una o dos letras cambiadas.
 */
public final class NombreParecido {

    /** Unidades que se escriben de muchas formas. */
    private static final Map<String, String> UNIDADES = Map.ofEntries(
            Map.entry("lt", "l"), Map.entry("lts", "l"), Map.entry("litro", "l"), Map.entry("litros", "l"),
            Map.entry("ml", "ml"), Map.entry("mililitros", "ml"),
            Map.entry("kg", "kg"), Map.entry("kgs", "kg"), Map.entry("kilo", "kg"), Map.entry("kilos", "kg"),
            Map.entry("gr", "g"), Map.entry("grs", "g"), Map.entry("gramos", "g"),
            Map.entry("pza", "pz"), Map.entry("pzas", "pz"), Map.entry("pieza", "pz"), Map.entry("piezas", "pz"));

    private NombreParecido() {
    }

    /** El nombre existente más parecido a lo escrito, si se parece lo suficiente para preguntar. */
    public static Optional<String> buscar(String escrito, Collection<String> existentes) {
        List<String> palabras = palabras(escrito);
        String clave = String.join("", palabras);
        if (clave.length() < 3) {
            return Optional.empty();
        }
        String ordenada = ordenadas(palabras);
        String mejor = null;
        int mejorDistancia = Integer.MAX_VALUE;
        for (String otro : existentes) {
            if (otro == null || otro.isBlank()) {
                continue;
            }
            List<String> p = palabras(otro);
            String k = String.join("", p);
            int d;
            if (k.equals(clave) || ordenadas(p).equals(ordenada)) {
                d = 0;
            } else {
                int tope = clave.length() >= 10 ? 2 : clave.length() >= 5 ? 1 : 0;
                d = distancia(clave, k, tope);
                if (d > tope) {
                    continue;
                }
            }
            if (d < mejorDistancia) {
                mejor = otro;
                mejorDistancia = d;
            }
        }
        return Optional.ofNullable(mejor);
    }

    /**
     * Vigila el campo y pone el aviso como ayuda debajo de él; al dejar de parecerse vuelve la ayuda original.
     *
     * @param nombres los nombres que ya existen (se piden una vez, al abrir)
     * @param actual  el nombre de lo que se está editando, para no compararlo consigo mismo (nulo si es nuevo)
     * @param que     cómo se dice, con artículo: «un producto», «una sucursal», «alguien»
     */
    public static void vigilar(TextField campo, Formulario.Campo ayuda, Supplier<Collection<String>> nombres,
                               String actual, String que) {
        String ayudaOriginal = ayuda.textoAyuda();
        List<String> existentes = new ArrayList<>();
        PauseTransition espera = new PauseTransition(Duration.millis(250));
        espera.setOnFinished(e -> {
            Optional<String> parecido = buscar(campo.getText(), existentes);
            ayuda.ayuda(parecido.map(n -> "¿Es «" + n + "»? Ya tienes " + que + " con un nombre muy parecido. "
                    + "Si es el mismo, edita ese en vez de crear otro.").orElse(ayudaOriginal));
            ayuda.marcarAviso(parecido.isPresent());
        });
        campo.textProperty().addListener((o, a, b) -> espera.playFromStart());
        Cargador.ejecutar(() -> {
            List<String> lista = new ArrayList<>(nombres.get());
            if (actual != null) {
                lista.removeIf(n -> n != null && n.strip().equalsIgnoreCase(actual.strip()));
            }
            return lista;
        }, lista -> {
            existentes.addAll(lista);
            if (campo.getText() != null && !campo.getText().isBlank()) {
                espera.playFromStart();
            }
        }, e -> { });
    }

    static List<String> palabras(String texto) {
        String limpio = Texto.normalizar(texto)
                // «1L» → «1 l», «500gr» → «500 gr»: el número y su unidad se comparan por separado.
                .replaceAll("(\\d)([a-z])", "$1 $2")
                .replaceAll("[^a-z0-9]+", " ").strip();
        if (limpio.isEmpty()) {
            return List.of();
        }
        List<String> r = new ArrayList<>();
        for (String p : limpio.split(" ")) {
            r.add(UNIDADES.getOrDefault(p, p));
        }
        return r;
    }

    private static String ordenadas(List<String> palabras) {
        String[] a = palabras.toArray(String[]::new);
        Arrays.sort(a);
        return String.join(" ", a);
    }

    /** Letras que hay que cambiar para pasar de una a otra; corta en cuanto pasa del tope. */
    static int distancia(String a, String b, int tope) {
        if (Math.abs(a.length() - b.length()) > tope) {
            return tope + 1;
        }
        int[] previo = new int[b.length() + 1];
        int[] actual = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previo[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            actual[0] = i;
            int minimoFila = actual[0];
            for (int j = 1; j <= b.length(); j++) {
                int costo = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                actual[j] = Math.min(Math.min(actual[j - 1] + 1, previo[j] + 1), previo[j - 1] + costo);
                minimoFila = Math.min(minimoFila, actual[j]);
            }
            if (minimoFila > tope) {
                return tope + 1;
            }
            int[] t = previo;
            previo = actual;
            actual = t;
        }
        return previo[b.length()];
    }
}
