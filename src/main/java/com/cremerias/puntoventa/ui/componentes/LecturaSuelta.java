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
        String codigo = leido.toString();
        boolean delLector = codigo.length() >= LARGO_MINIMO && ahora - ultima <= HASTA_ENTER_MS;
        leido.setLength(0);
        return delLector ? codigo : null;
    }
}
