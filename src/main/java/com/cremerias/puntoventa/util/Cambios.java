package com.cremerias.puntoventa.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Lo que cambió al editar algo, para el Historial: «clave 401 → 402, se puso marca Lala». */
public final class Cambios {

    private final List<String> hechos = new ArrayList<>();

    /** Anota el dato solo si cambió. Vacío y nulo son lo mismo: que no tenía. */
    public Cambios dato(String que, String antes, String ahora) {
        String viejo = limpio(antes);
        String nuevo = limpio(ahora);
        if (!Objects.equals(viejo, nuevo)) {
            hechos.add(viejo == null ? "se puso " + que + " " + nuevo
                    : nuevo == null ? "se quitó " + que + " " + viejo : que + " " + viejo + " → " + nuevo);
        }
        return this;
    }

    /** Algo que se dice con sus propias palabras, si pasó. */
    public Cambios si(boolean paso, String como) {
        if (paso) {
            hechos.add(como);
        }
        return this;
    }

    public boolean hay() {
        return !hechos.isEmpty();
    }

    /** «clave 401 → 402, categoría Quesos → Cremas»; si no cambió nada, lo dice. */
    public String texto() {
        return hechos.isEmpty() ? "se guardó sin cambios" : String.join(", ", hechos);
    }

    private static String limpio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}
