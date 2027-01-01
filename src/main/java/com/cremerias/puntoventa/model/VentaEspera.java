package com.cremerias.puntoventa.model;

import java.time.Instant;
import java.util.List;

/** @param productos lo que lleva, en el orden en que se agregó */
public record VentaEspera(String id, String nota, Instant creadoEn, int renglones, long totalCentavos, String cambioId,
                          List<String> productos) {

    /** Las de antes llevaban de nota su primer producto: eso no es una nota. */
    public boolean conNota() {
        return nota != null && !nota.isBlank() && !productos.contains(nota);
    }

    /** Cómo se reconoce: por su nota o, si no le pusieron, por lo que lleva. */
    public String comoSeReconoce() {
        return conNota() ? nota : productos.isEmpty() ? "Venta en espera" : productos.size() <= 3 ? String.join(", ", productos)
                : String.join(", ", productos.subList(0, 3)) + " y " + (productos.size() - 3) + " más";
    }
}
