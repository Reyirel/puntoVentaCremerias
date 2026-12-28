package com.cremerias.puntoventa.model;

import com.cremerias.puntoventa.util.Busqueda;

/** Retiro de caja con el que la tienda le paga al almacén. Se reconoce por su concepto; la sede confirma que lo recibió. */
public final class PagoAlmacen {

    public static final String CONCEPTO = "Pago al almacén";

    /** Lo mismo que {@link #es}, para lo ya guardado: {@code m} es el movimiento de caja. */
    public static final String ES_SQL =
            "REPLACE(REPLACE(LOWER(TRIM(m.concepto)), 'é', 'e'), 'É', 'e') = 'pago al almacen'";

    private PagoAlmacen() {
    }

    /** También si lo escribieron a mano, sin acento o con mayúsculas: si no, el dinero sale y la sede no se entera. */
    public static boolean es(String concepto) {
        return concepto != null && Busqueda.normalizar(concepto).replaceAll("\\s+", " ").equals("pago al almacen");
    }
}
