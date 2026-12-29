package com.cremerias.puntoventa.ui.componentes;

/**
 * Reconoce un código del lector que cayó fuera del campo del escáner (en una cantidad o sobre un botón): el lector
 * escribe todos los números casi de golpe y termina con Enter. Sin esto el código quedaba como si fuera la cantidad.
 */
public final class LecturaSuelta {

    private static final long ENTRE_TECLAS_MS = 80;
    private static final long HASTA_ENTER_MS = 400;
    private static final int LARGO_MINIMO = 6;

    private final StringBuilder leido = new StringBuilder();
    private long ultima;

    /** @return si con esta tecla empieza una lectura nueva */
    public boolean tecla(String caracter, long ahora) {
        if (caracter == null || caracter.isEmpty() || Character.isISOControl(caracter.charAt(0))) {
            return false;
        }
        boolean empieza = leido.isEmpty() || ahora - ultima > ENTRE_TECLAS_MS;
        if (empieza) {
            leido.setLength(0);
        }
        leido.append(caracter);
        ultima = ahora;
        return empieza;
    }

    /**
     * Lo que se busca cuando el lector escribió después de un texto que ya estaba («oaxaca7501234000116»): solo su
     * código. Lo que se tecleó a mano queda igual.
     *
     * @param codigo lo que regresó {@link #tomar}, o nulo
     */
    public static String sinLoAnterior(String texto, String codigo) {
        return codigo != null && codigo.matches("\\d+") && texto.endsWith(codigo) ? codigo : texto;
    }

    /** Al llegar el Enter: el código si lo escribió el lector, o nulo si lo tecleó una persona. */
    public String tomar(long ahora) {
        return tomar(ahora, c -> false);
    }

    /** @param conocido si es el código de un producto: así también se reconocen los de menos de 6 números */
    public String tomar(long ahora, java.util.function.Predicate<String> conocido) {
        String codigo = leido.toString();
        boolean delLector = ahora - ultima <= HASTA_ENTER_MS
                && (codigo.length() >= LARGO_MINIMO || codigo.length() >= 3 && conocido.test(codigo));
        leido.setLength(0);
        return delLector ? codigo : null;
    }
}
